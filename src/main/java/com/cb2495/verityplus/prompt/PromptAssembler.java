package com.cb2495.verityplus.prompt;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把 Verity 的原生提示词和本模组的 {@code verity.md} 拼成最终交给模型的那一份。
 *
 * <h3>为什么要「拼」而不是「换」</h3>
 * 最初的想法是直接把整个系统提示词换成自己的。真去看 Verity 的字节码才发现
 * 它发给模型的东西分成两半：
 * <ol>
 *   <li><b>模板</b> {@code prompts/verity.xml}——11KB 的英文 XML，本身是死的；</li>
 *   <li><b>填进去的东西</b>——玩家名字、当前好感度、恶魔是否脱困、
 *       允许的表情、世界感知块、长期记忆……全部由 {@code AiAPI.getSystemPrompt}
 *       和 {@code PromptBuilder} 在运行时产生，<b>不是模板的一部分</b>。</li>
 * </ol>
 * 直接把返回值换掉，等于把第 2 部分一起丢了：模型就不知道玩家怎么称呼、
 * 也不知道周围有没有怪。所以本模组只替换第 1 部分，
 * 第 2 部分原封不动从 Verity 的返回值里<b>抠出来</b>再填回去。
 *
 * <h3>怎么抠：两类锚点</h3>
 * <b>围栏类</b>——Verity 的返回值里有两块带写死围栏的运行时数据，
 * 围栏常量见 {@link VerityPromptChunks}：
 * <pre>
 *   === SENSORY PERCEPTION &amp; SITUATIONAL AWARENESS ===   ← WORLD_CONTEXT
 *   ...
 *   ==================================================
 *
 *   === ESTABLISHED MEMORIES &amp; FACTS ===                  ← PERMANENT_MEMORIES
 *   ...
 *   ====================================
 * </pre>
 * <b>XML 标签类</b>——剩下几个占位符在 {@code verity.xml} 里本来就是包在标签里的，
 * Verity 只替换标签之间的内容、标签本身留着，于是可以直接按标签取：
 * {@code <name>}、{@code <main_personality>}、{@code <main_personality_addition>}、
 * {@code <allowed_faces>}、{@code <date>}、{@code <current_karma>}、{@code <status>}。
 * <p>一开始想按「形如 {@code Karma: 7/20} 的文本」这种样式去猜，结果
 * {@code /20 (relationship health)} 在 {@code <karma_scale>} 里也出现，
 * 一猜就猜到了 {@code 0-20}。改用标签之后一次就对了——
 * <b>能按结构取就不要按样式猜。</b>
 *
 * <h3>{@code MESSAGE_LENGTH} 为什么只能从 {@code verity.xml} 取</h3>
 * 它由 {@code AiAPI} 硬填成 {@code "1-2 punchy spoken sentences only."}，
 * xml 里直接就是 {@code {MESSAGE_LENGTH}} 这个占位符，填完之后成品提示词里
 * <b>只剩这六个字本身</b>，没有任何锚点能还原它。
 * 唯一能证明它存在的痕迹是那条 {@code <rule>After the face tag: 1-2 punchy ...}。
 * 所以从那条规则的正文里截：截不到就用本模组自己的默认值——
 * 这一句只是篇幅要求，退化了也只是回答可能长一点。
 *
 * <h3>任何一个必需值拿不到时</h3>
 * 直接<b>放弃替换</b>、原样返回 Verity 的提示词，行为退化成没装这个功能。
 * 宁可没用，不能把给模型的提示搞坏。
 *
 * <h3>双语规则</h3>
 * {@code verity.md} 里的 {@code {LANG_RULE}} 由本类按玩家的显示语言填：
 * 中文界面下模型才被要求「中文 ||| English」。玩家玩英文界面时不该收到中文指令。
 *
 * <h3>线程</h3>
 * {@code getSystemPrompt} 在服务端主线程上被调用，纯字符串处理，不开线程、不加锁。
 */
public final class PromptAssembler {

    private PromptAssembler() {}

    private static final String TAG = "[VerityPlus][PROMPT] ";

    /** 本模组自己占的占位符，不是 Verity 的。 */
    static final String LANG_RULE_KEY = "LANG_RULE";

    /**
     * 中文界面下插进模板的语言规则。
     * <p>为什么必须把「CJK」说死：只写「中文 ||| English」时，
     * 模型偶尔会把第二段也写成中文，或者中英混在一段里。
     */
    static final String LANG_RULE_ZH =
            "**语言**：玩家用中文说话时，第一段必须是简体中文，第二段必须是纯英文翻译；"
                    + "玩家用英文说话时只回英文、不出现 `|||`。";

    /**
     * 非中文界面下的语言规则。
     * <p>刻意写得接近「什么都不做」：非中文玩家没有双语需求，
     * {@code verity.md} 里那几条 {@code |||} 的例子本身已经说明了格式，
     * 再叠一条强规则只会让模型更爱输出分隔符。
     */
    static final String LANG_RULE_OTHER =
            "**Language**: reply in the player's language. Use the `|||` form only when the player wrote in Chinese.";

    /** {@code verity.xml} 里那些会被 Verity 原地替换、标签留下来的锚点。 */
    private static final String[] ANCHORED = {
            "name", "main_personality", "main_personality_addition", "allowed_faces",
            "date", "current_karma", "status",
    };

    /** {@code <allowed_faces>} 里合法内容的形状：小写、下划线、逗号、空格。 */
    private static final Pattern FACES_SHAPE = Pattern.compile("[a-z0-9_, ]+");

    /** 模板里剩下的、本该由 Verity 填的占位符：拼完还有它们说明模板写错了。 */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z_]+)}");

    /** {@code MESSAGE_LENGTH} 的默认值，与 {@code AiAPI} 硬填的一致。 */
    static final String DEFAULT_MESSAGE_LENGTH = "1-2 punchy spoken sentences only.";

    /**
     * 拼一次并返回结果。<b>不抛异常</b>：任何环节出问题都退回 {@code builtin}。
     *
     * @param builtin   Verity 自己产生、已经填好全部占位符的提示词；
     *                  {@code null} 或空时无从下手，原样返回
     * @param template  {@link PromptTemplate#body()}，含 {@code {LANG_RULE}}
     * @param chineseUi 玩家界面是不是中文
     * @return 最终交给模型的提示词
     */
    public static String assemble(String builtin, String template, boolean chineseUi) {
        if (builtin == null || builtin.isEmpty()) return builtin;
        if (template == null || template.isBlank()) return builtin;

        try {
            Map<String, String> dynamic = extractDynamic(builtin);
            String body = template.replace("{" + LANG_RULE_KEY + "}",
                    chineseUi ? LANG_RULE_ZH : LANG_RULE_OTHER);

            // 用 Verity 自己的填值规则填：证明这套占位符语法与它是同一套
            String filled = fill(body, dynamic);

            warnLeftoverPlaceholders(filled);
            return filled;
        } catch (Throwable t) {
            // 这一步出错的后果是「提示词没换成」，绝不能是「游戏不能用」
            System.out.println(TAG + "WARN assemble failed, keeping Verity's prompt: " + t);
            return builtin;
        }
    }

    /**
     * 从成品提示词里还原出那 11 个占位符的值。
     *
     * @param builtin Verity 已经填好的提示词
     * @return 占位符 -> 值，顺序无所谓（逐个 replace）
     * @throws IllegalStateException 少任何一个必需的值时——调用方会退回 Verity 的原提示词
     */
    static Map<String, String> extractDynamic(String builtin) {
        Map<String, String> out = new LinkedHashMap<>();

        // ---- 围栏类：世界感知块、记忆块 ----
        String world = fenced(builtin, VerityPromptChunks.WORLD_CONTEXT_HEADER,
                VerityPromptChunks.WORLD_CONTEXT_FOOTER);
        if (world == null) {
            throw new IllegalStateException("world context block not found; "
                    + "PromptBuilder.buildWorldContext probably changed");
        }
        out.put("WORLD_CONTEXT", world);

        // 没有围栏是<b>正常情况</b>：玩家还没存过任何记忆时
        // buildMemoriesContext 返回空串，AiAPI 把占位符填成 "(nothing saved yet)"。
        String memories = fenced(builtin, VerityPromptChunks.MEMORIES_HEADER,
                VerityPromptChunks.MEMORIES_FOOTER);
        out.put("PERMANENT_MEMORIES", memories != null ? memories : "(nothing saved yet)");

        // ---- XML 标签类 ----
        String name = tag(builtin, "name");
        out.put("NAME", name == null || name.isBlank() ? VerityPromptChunks.DEFAULT_NAME : name.strip());

        String relationship = tag(builtin, "main_personality");
        if (relationship == null || relationship.isBlank()) {
            throw new IllegalStateException("main_personality not found in Verity's prompt");
        }
        out.put("RELATIONSHIP", relationship.strip());

        out.put("CUSTOM_PERSONALITY", extractCustomPersonality(tag(builtin, "main_personality_addition")));

        String faces = extractExpressions(tag(builtin, "allowed_faces"));
        if (faces.isEmpty()) {
            throw new IllegalStateException("allowed_faces not recognised; "
                    + "check that <allowed_faces> still holds a comma separated face list");
        }
        out.put("EXPRESSIONS", faces);
        out.put("FIRST_FACE", firstFace(faces));

        out.put("KARMA", orEmpty(tag(builtin, "current_karma")).strip());
        out.put("DEMON_LOOSE", orEmpty(tag(builtin, "status")).strip());
        out.put("current_formatted_date", orEmpty(tag(builtin, "date")).strip());

        out.put("MESSAGE_LENGTH", extractMessageLength(builtin));

        return out;
    }

    /**
     * 从 {@code <main_personality_addition>} 里剥出玩家自己写的那段备注。
     * <p>Verity 填的是 {@code "ADDITIONAL PERSONALITY NOTE: " + 备注 + "\n\n" + antiAiRules}。
     * 前缀和尾部规则都剥掉；尾部那条匹配不上时（Verity 改了措辞）
     * 退一步只砍到它的第一行标题——多留一段规则不致命，丢玩家的备注才致命。
     *
     * @param raw 标签之间的内容；{@code null} 表示没有这个标签
     */
    static String extractCustomPersonality(String raw) {
        if (raw == null) return "";
        String s = raw;
        if (s.startsWith(VerityPromptChunks.CUSTOM_PERSONALITY_PREFIX)) {
            s = s.substring(VerityPromptChunks.CUSTOM_PERSONALITY_PREFIX.length());
        }
        int cut = s.indexOf(VerityPromptChunks.ANTI_AI_RULES);
        if (cut >= 0) {
            s = s.substring(0, cut);
        } else if (s.contains(VerityPromptChunks.ANTI_AI_RULES_HEADING)) {
            s = s.substring(0, s.indexOf(VerityPromptChunks.ANTI_AI_RULES_HEADING));
        }
        return s.strip();
    }

    /**
     * 校验 {@code <allowed_faces>} 里那段确实是表情列表。
     * <p>不校验形状就直接当值填，会在模板被别的东西改过之后
     * 把一整行无关内容塞进 {@code {EXPRESSIONS}}，而且不会报错。
     */
    static String extractExpressions(String raw) {
        if (raw == null) return "";
        String s = raw.strip();
        if (!FACES_SHAPE.matcher(s).matches() || !s.contains(",")) return "";
        return s;
    }

    /** 第一个表情，给 {@code {FIRST_FACE}}。 */
    static String firstFace(String expressions) {
        if (expressions == null || expressions.isBlank()) return "neutral";
        return expressions.split(",")[0].strip();
    }

    /**
     * 反推 {@code {MESSAGE_LENGTH}}。
     * <p>成品里唯一的结构痕迹是 {@code <rule>After the face tag: 1-2 punchy spoken sentences only. Plain spoken text only.</rule>}，
     * 其中后半截 {@code Plain spoken text only.} 是 xml 自带的固定文字。
     * 截掉它剩下的就是 {@code MESSAGE_LENGTH} 的值；截不出来就用默认值。
     */
    static String extractMessageLength(String builtin) {
        int at = builtin.indexOf("After the face tag: ");
        if (at >= 0) {
            int from = at + "After the face tag: ".length();
            int end = builtin.indexOf(" Plain spoken text only.", from);
            if (end > from) {
                String s = builtin.substring(from, end).strip();
                if (!s.isEmpty()) return s;
            }
        }
        return DEFAULT_MESSAGE_LENGTH;
    }

    /**
     * 按 Verity 的规则填占位符：{@code {KEY}} 逐个 {@code replace}，值 {@code null} 当空串。
     * <p>和 {@code PromptBuilder.loadAndFillXml} 完全一致——本模组不重新发明一套语法，
     * 否则模组里这份模板和 Verity 那份的行为会在边角上分叉。
     */
    static String fill(String body, Map<String, String> values) {
        String out = body;
        for (Map.Entry<String, String> e : values.entrySet()) {
            out = out.replace("{" + e.getKey() + "}", e.getValue() != null ? e.getValue() : "");
        }
        return out;
    }

    private static void warnLeftoverPlaceholders(String filled) {
        Matcher m = PLACEHOLDER.matcher(filled);
        StringBuilder left = new StringBuilder();
        while (m.find()) {
            String group = m.group();
            if (left.indexOf(group) >= 0) continue;
            if (left.length() > 0) left.append(' ');
            left.append(group);
        }
        if (left.length() > 0) {
            System.out.println(TAG + "WARN verity.md has placeholders Verity will not fill: " + left);
        }
    }

    // ============================================================
    // 小工具
    // ============================================================

    /** {@code start} 之后、{@code end} 之前的那段；任一缺失返回 {@code null}。 */
    static String between(String text, String start, String end) {
        if (text == null || start == null || end == null) return null;
        int a = text.indexOf(start);
        if (a < 0) return null;
        a += start.length();
        int b = text.indexOf(end, a);
        if (b < 0) return null;
        return text.substring(a, b);
    }

    /**
     * 取一块<b>带围栏</b>的内容，围栏本身也算在内。
     * <p>为什么要连围栏一起要：这些围栏是 {@code PromptBuilder} 拼上去的，
     * 它们本身也在告诉模型「下面这段是环境事实，不是玩家说的话」。
     * 只取中间那一截会让提示词少一层提示。
     */
    static String fenced(String text, String header, String footer) {
        int a = text.indexOf(header);
        if (a < 0) return null;
        int b = text.indexOf(footer, a + header.length());
        if (b < 0) return null;
        return text.substring(a, b + footer.length());
    }

    /** {@code <tag>...</tag>} 之间的内容；没有这个标签返回 {@code null}。 */
    static String tag(String text, String tagName) {
        return between(text, "<" + tagName + ">", "</" + tagName + ">");
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }
}
