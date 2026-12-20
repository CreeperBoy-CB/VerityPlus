package com.cb2495.verityplus.prompt;

import com.cb2495.verityplus.config.VeritySpec;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verity 的 AI 管线注入点的落地实现：提示词接管、双语分流。
 *
 * <h3>提示词接管</h3>
 * {@code AiApiPromptMixin} 在 {@code AiAPI.getSystemPrompt} 返回时把系统提示词换成
 * 以本模组 {@code verity.md} 为骨架的版本，见
 * {@link #buildSystemPrompt} 和 {@link PromptAssembler}。
 * <p>在那之前，替换提示词只能靠手动改 Verity 的 jar：资源覆盖这条路走不通，
 * 因为 {@code PromptBuilder.class.getResourceAsStream("/prompts/verity.xml")}
 * 只看 Verity 自己的 classloader，别的模组放同名文件读不到。
 * 改返回值这条路一直可行，只是当年缺的是
 * 「把 Verity 运行时填进去的东西保留下来」这一步——现在补上了。
 *
 * <h3>已验证的事实（实机日志，不是推演）</h3>
 * <ul>
 *   <li>Forge 1.20.1 <b>会</b>加载模组自带的 mixin：{@code verityplus.mixins.json}
 *       被读到、被应用，没有任何报错。</li>
 *   <li>{@code remap = false} 加手写描述符可以工作，不需要 refmap。
 *       （日志里那条 {@code Reference map 'verityplus.refmap.json' could not be read}
 *       是无害的：本来就没打算生成它。）</li>
 *   <li>{@code AiAPI.getSystemPrompt} 能被注入，实测提示词长度为 8708。
 *       对照：改后的 {@code verity.xml} 是 6873 字节，原版是 11049 字节，
 *       填进世界上下文和记忆后与 8708 吻合。</li>
 * </ul>
 *
 * <h3>曾经判断错的地方（留作教训）</h3>
 * 本项目一度断言「普通模组的 mixin 配置在 ModLauncher 下没有任何代码去读」，
 * 依据是 Mixin 0.8.5 源码里 {@code MixinPlatformAgentMinecraftForge.getMixinContainers()}
 * 直接 {@code return null}。这个推断是错的：真机上配置确实被加载了。
 * 读源码能排除可能性，但不能替代一次真实验证。
 */
public final class PromptOverride {

    private PromptOverride() {}

    /** 双语分隔符。自定义提示词要求：前半段显示、后半段朗读。 */
    public static final String SEPARATOR = "|||";

    /**
     * 日志前缀。
     * <p>全部用 ASCII，方便在日志里 {@code grep}——Windows 上日志文件是 GBK，
     * 搜中文经常搜不到，这个教训踩过好几次。
     */
    private static final String TAG = "[VerityPlus][AI] ";

    private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern ROUTE_EVENT = Pattern.compile(
            "^- (calm|fight)_([A-Za-z0-9_]{1,16})_[1-9][0-9]*: (\\d{4}-\\d{2}-\\d{2})$");
    private static final Pattern ROUTE_MEMORY = Pattern.compile("^- (.+?): (.*?)(\\r?)$");
    /**
     * 只在提示词的记忆块里把退出记录和路线事件的 UUID 换成玩家名，
     * 把毫秒数换成可读的本地日期。路线事件次数在键里，正文保留中文原句。
     * 原文件、占位符和聊天记忆不动，也不为这些记忆生成口头回复。
     */
    public static String readableLogoutMemories(String prompt, String playerName) {
        if (prompt == null || playerName == null || !PLAYER_NAME.matcher(playerName).matches()) return prompt;
        String open = VerityPromptChunks.MEMORIES_HEADER;
        String close = VerityPromptChunks.MEMORIES_FOOTER;
        int begin = prompt.indexOf(open);
        if (begin < 0) return prompt;
        int lineEnd = prompt.indexOf('\n', begin + open.length());
        if (lineEnd < 0) return prompt;
        int body = prompt.indexOf('\n', prompt.charAt(lineEnd + 1) == '\r' ? lineEnd + 2 : lineEnd + 1);
        int end = prompt.indexOf(close, body + 1);
        if (body < 0 || end < 0) return prompt;
        String memories = prompt.substring(body, end);
        String prefix = "- last_logout_";
        int start = memories.indexOf(prefix);
        if ((start < 0 || prefix.length() + 40 >= memories.length())
                && !ROUTE_EVENT.matcher(memories).find()) return prompt;
        DateTimeFormatter format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH);
        StringBuilder translated = new StringBuilder(memories.length() + 16);
        for (String line : memories.split("\n", -1)) {
            String item = line;
            if (item.startsWith(prefix) && item.length() > prefix.length() + 39) {
                int colon = prefix.length() + 36;
                String id = item.substring(prefix.length(), Math.max(prefix.length(), colon));
                String rest = item.substring(Math.min(item.length(), colon + 2));
                if (item.charAt(colon) == ':' && item.charAt(colon + 1) == ' ' && id.equals(java.util.UUID.fromString(id).toString())
                        && !rest.isEmpty() && rest.chars().allMatch(ch -> ch >= '0' && ch <= '9')) {
                    long at = Long.parseLong(rest);
                    item = "- last_logout_" + playerName + ": "
                            + format.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()));
                }
            } else {
                Matcher memory = ROUTE_MEMORY.matcher(item);
                if (memory.matches() && com.cb2495.verityplus.config.EndingChanges.CALM.equals(memory.group(1))) {
                    item = "- " + memory.group(1) + ": " + com.cb2495.verityplus.config.EndingChanges.text(playerName, com.cb2495.verityplus.config.VerityPlusWorldData.ROUTE_CALM);
                } else if (memory.matches() && com.cb2495.verityplus.config.EndingChanges.FIGHT.equals(memory.group(1))) {
                    item = "- " + memory.group(1) + ": " + com.cb2495.verityplus.config.EndingChanges.text(playerName, com.cb2495.verityplus.config.VerityPlusWorldData.ROUTE_FIGHT);
                }
                Matcher route = ROUTE_EVENT.matcher(item);
                if (route.matches()) {
                    item = "- " + route.group(1) + "_" + route.group(2) + ": " + route.group(3);
                }
            }
            translated.append(item).append('\n');
        }
        translated.setLength(translated.length() - 1);
        return prompt.substring(0, body) + translated + prompt.substring(end);
    }

    /**
     * 是否输出诊断日志。
     * <p>保持开启：这几行是排查「分流有没有生效」的唯一线索，
     * 而且一次对话只有两三行，不会刷屏。
     * <p>另外 {@code MixinSelfCheck} 会在长时间没有 {@code displayComponent} 命中时
     * 主动告警——那依赖这里的日志能够对上。
     */
    private static final boolean OBSERVE = true;

    /**
     * {@code AiAPI.getSystemPrompt} 的返回值出口。
     * <p>「提示词增强」开着时，把 Verity 的成品提示词、模板、语言开关一起交给
     * {@link PromptAssembler} 重拼一份；关着时<b>原样返回</b>，
     * Verity 收到的就是它自己那份 {@code verity.xml}。
     *
     * <h3>为什么开关在这里读，而不是在启动时读一次</h3>
     * 玩家在配置界面里改完就该立刻生效，不该要求重开游戏。
     * {@link ModConfig#isPromptEnhanced()} 读的是内存里的 volatile 快照，
     * 每次调用的代价就是一次字段读。
     *
     * @param builtin Verity 自己产生的完整提示词；{@code null} 时无从下手
     * @param prompt  最终交给模型的系统提示词；可能为 null
     * @param currentDay   游戏内第几天
     * @param currentKarma 好感度
     * @param demonLoose   恶魔是否脱困
     * @return 替换后的提示词；开关关闭或任何环节出问题时返回 {@code prompt} 原值
     */
    public static String buildSystemPrompt(String builtin, String prompt, long currentDay, float currentKarma,
                                           boolean demonLoose) {
        MixinSelfCheck.noteSystemPrompt();
        String assembled = builtin;
        if (isPromptEnhanced()) {
            // chineseUi 参数仍然传，但 PromptAssembler 已经不再用它：
            // 原来的 {LANG_RULE} 机制在 2026-12-18 移除，模板里不再有那个占位符
            assembled = PromptAssembler.assemble(builtin, PromptTemplate.body(), true);
        }
        if (OBSERVE) {
            try {
                // 打长度就够了：原版 11049 字节的 xml 填完约 12k 字符，
                // 换成 markdown 之后是 7k 左右。两边的差距不会被世界状态抹平，
                // 一眼能看出这一轮到底是哪一份在生效。
                // switched=false 表示玩家把增强关了，这一行同样是排查依据。
                System.out.println(TAG + "systemPrompt len=" + (assembled == null ? -1 : assembled.length())
                        + " (builtin=" + (builtin == null ? -1 : builtin.length()) + ")"
                        + " switched=" + (assembled != builtin)
                        + " day=" + currentDay
                        + " karma=" + currentKarma
                        + " demon=" + demonLoose);
            } catch (Throwable ignored) {
                // 日志出错绝不能影响提示词
            }
        }
        return assembled;
    }

    /**
     * 提示词增强开关的当前值。
     * <p>单独包一层并吞掉异常：{@code ModConfig} 依赖 {@code Minecraft.getInstance()}
     * 解析配置路径，而本方法跑在 AI 回复线程上。真取不到值时按「开启」处理——
     * 这是本模组的默认行为，也比静默退回原版更容易被发现（日志里多一行）。
     */
    private static boolean isPromptEnhanced() {
        try {
            return com.cb2495.verityplus.config.ModConfig.isPromptEnhanced();
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * {@code AiAPI.processInlineTags} 返回时的回调。
     * <p>想回答的问题是：二段式回复里的 {@code |||} 到这一层<b>还在不在</b>。
     * <ul>
     *   <li>输入有分隔符、输出也有 → 说明 Verity 不拆，最终靠本模组的
     *       {@code ChatFilter} 在客户端截断；</li>
     *   <li>输入有、输出没有 → 说明 Verity 自己就切掉了，那
     *       {@code ChatFilter} 那段是多余的（但无害）；</li>
     *   <li>输入输出都没有 → 模型这一轮本来就没输出双语。</li>
     * </ul>
     * 这个判断决定了后续要不要把截断搬到服务端来做。
     *
     * @param input  模型原始回复
     * @param output 处理后、即将进聊天栏的文本
     */
    public static void onInlineTagsProcessed(String input, String output) {
        if (!OBSERVE) return;
        try {
            boolean inHasSep = input != null && input.contains(SEPARATOR);
            boolean outHasSep = output != null && output.contains(SEPARATOR);
            System.out.println(TAG + "inlineTags in:" + describe(input)
                    + " out:" + describe(output)
                    + " sepIn=" + inHasSep + " sepOut=" + outHasSep);
        } catch (Throwable ignored) {
            // 同上
        }
    }

    /**
     * 只保留给聊天栏看的那一段，丢掉 TTS 段。
     *
     * <h3>它为什么是服务端的事</h3>
     * Verity 的 {@code AiManager.queryAI} 拿着<b>同一个</b>字符串分两路走：
     * 一路塞进 {@code PlayTtsPayload} 送给客户端念，一路广播成聊天栏消息。
     * 我们只能改后者的来源。
     * <p>改在 {@code processInlineTags} 而不是客户端，是因为那是模型输出之后的
     * 第一站，而且聊天栏消息由服务端广播——在这里切一次，所有客户端看到的都干净。
     *
     * <h3>已知的局限：TTS 仍然念整句</h3>
     * {@code PlayTtsPayload} 里的文本不受本方法影响，所以语音里还是
     * 「中文 ||| 英文」。要修那一半得拦 {@code AiManager} 或客户端的
     * {@code TTSHandler}，破坏性更大，单独做。
     *
     * <h3>三种输入</h3>
     * <ol>
     *   <li>没有 {@code |||}：原样返回，一个字符都不改；</li>
     *   <li>有 {@code |||}：取前半段，压平空白；</li>
     *   <li>前半段切完是空的：返回 {@code ...}，不要留一条空消息。</li>
     * </ol>
     * <p>表情与声音标签<b>不在这里删</b>：{@code processInlineTags} 做这件事
     * 比我们做得好——它认得 Verity 的真实表情变体，还会真的去切换表情、播声音。
     * 我们只在它返回之后切尾巴。
     *
     * @param text {@code processInlineTags} 的返回值
     * @return 裁掉 TTS 段之后的文本
     */
    public static String displayOnly(String text) {
        if (text == null || text.isEmpty()) return text;
        int cut = text.indexOf(SEPARATOR);
        if (cut < 0) return text;

        // 去掉分隔符前多出来的空白，避免聊天栏里留个尾随空格
        String display = text.substring(0, cut).strip();
        if (display.isEmpty()) return "...";

        if (OBSERVE) {
            try {
                System.out.println(TAG + "displayOnly len" + text.length() + " -> len" + display.length());
            } catch (Throwable ignored) {
                // 日志失败不影响返回
            }
        }
        return display;
    }

    // ============================================================
    // TTS 与聊天栏分开取值
    // ============================================================

    /**
     * 从双语文本里取给 TTS 念的那一段。
     *
     * <h3>为什么 TTS 要英文</h3>
     * {@code verity.xml} 的约定就是「第二段是纯英文，给 TTS」。
     * Verity 的 TTS 引擎（Groq 的 orpheus-v1-english、Kokoro、Cartesia）
     * 都是按英文调的；念中文要么串音要么直接失败。
     *
     * <h3>三种输入</h3>
     * <ol>
     *   <li>没有 {@code |||}：原样返回。这一条覆盖了 Verity 硬编码的台词
     *       （「Ouch」「IT BURNS」「The darkness... it's gone.」），
     *       它们本来就只有英文，不需要处理；</li>
     *   <li>有 {@code |||}：取后半段，并剥掉可能残留的方括号标签——
     *       模板明确要求 TTS 段不能有标签，但模型偶尔会写；</li>
     *   <li>后半段是空的：退回前半段。宁可念中文，也不要让 TTS 一言不发。</li>
     * </ol>
     *
     * @param text {@code PlayTtsPayload} 的原始文本
     * @return 交给 TTS 的文本
     */
    public static String speechOnly(String text) {
        MixinSelfCheck.noteSpeech();
        if (text == null || text.isEmpty()) return text;
        int cut = text.indexOf(SEPARATOR);
        if (cut < 0) return text;

        String speech = text.substring(cut + SEPARATOR.length()).strip();
        // TTS 段不该有标签，但模型偶尔会写，剥干净免得念出「sound」
        speech = speech.replaceAll("\\[[^\\]]*]", "").strip();
        if (speech.isEmpty()) speech = text.substring(0, cut).strip();
        if (speech.isEmpty()) return text;

        if (OBSERVE) {
            try {
                System.out.println(TAG + "speechOnly len" + text.length() + " -> len" + speech.length());
            } catch (Throwable ignored) {
                // 同上
            }
        }
        return speech;
    }

    /**
     * 聊天栏广播前的最后一道筛选：只处理 Verity 自己那句台词。
     *
     * <h3>为什么这里比 TTS 那边危险得多</h3>
     * 这是 {@code PlayerList.broadcastSystemMessage} 的入口，
     * <b>整个游戏</b>的系统消息都走它——别的模组、服务端提示、指令反馈。
     * 一个判断失误就会把别人的消息改坏。
     *
     * <h3>筛选规则（四条全中才动手）</h3>
     * <ol>
     *   <li>以 {@code <Verity名字>} 开头——名字<b>从 Verity 的配置里读</b>，
     *       不是硬编码的 "Verity"。玩家在配置里改了称呼之后，这里会跟着变；</li>
     *   <li>紧跟在名字后面的是一个空格（Verity 的拼接格式是
     *       {@code "<" + name + "> " + answer}）；</li>
     *   <li>文本里有 {@code |||}；</li>
     *   <li>分隔符<b>在名字之后</b>——防止把正文里的尖括号当成前缀。</li>
     * </ol>
     * 任何一条不满足就原样返回。
     * <p>读不到配置（Verity 没装、字段改名）时<b>不做任何处理</b>：
     * 宁可不截断，也不能因为认错了名字去改别人的消息。
     *
     * <h3>为什么用 Component 而不是 String</h3>
     * 参数类型是 {@code Component}，而且 Verity 的恶魔形态那条消息带样式
     * （红色斜体）。所以不是重建一个纯文本组件，而是保留原有样式：
     * 切成「前缀 + 截断后的正文」两部分再拼回去。
     *
     * @param message 原始广播消息
     * @return 截断后的消息；不该处理时原样返回
     */
    public static net.minecraft.network.chat.Component displayComponent(
            net.minecraft.network.chat.Component message) {
        MixinSelfCheck.noteDisplay();
        if (message == null) return null;
        try {
            String full = message.getString();
            if (full == null || full.isEmpty()) return message;

            // Verity 的说话前缀，形如 "<Verity> "。取不到就不处理
            String prefix = veritySpeakerPrefix();
            if (prefix == null || !full.startsWith(prefix)) return message;

            int cut = full.indexOf(SEPARATOR, prefix.length());
            if (cut < 0) return message;

            String kept = full.substring(0, cut).strip();
            if (kept.length() <= prefix.length()) return message;

            if (OBSERVE) {
                try {
                    System.out.println(TAG + "displayComponent len" + full.length()
                            + " -> len" + kept.length() + " prefix=" + prefix);
                } catch (Throwable ignored) {
                    // 日志失败不影响返回
                }
            }
            return truncate(message, kept.length());
        } catch (Throwable ignored) {
            // 这条路径上任何异常都必须让原消息通过，不能把游戏搞坏
            return message;
        }
    }

    /**
     * 按字符数截断一个组件树，<b>保留每个片段自己的样式</b>。
     *
     * <h3>为什么不能直接 {@code Component.literal(text).setStyle(rootStyle)}</h3>
     * Verity 的恶魔形态那条消息是<b>两层</b>的：
     * <pre>
     * 根组件  "&lt;Verity&gt; "   : DARK_RED + BOLD
     * └ 子组件 answer        : RED + ITALIC
     * </pre>
     * 如果把整条压成纯文本、再套根组件的样式，正文会从「红色斜体」变成
     * 「暗红加粗」——颜色和字形都错，而且只有恶魔形态才看得出来，
     * 平时测不出来。
     * <p>所以这里按深度优先遍历组件树，逐段累加字符数，
     * 截到目标长度为止；每个保留的片段都带上<b>它自己的</b>样式。
     *
     * <h3>为什么要按一个字符一个字符地加</h3>
     * 不用 {@code String.substring} 再用 {@code literal} 重建——那样又回到
     * 「样式归谁」的问题。这里直接按需切出子串，但样式取自它所在的那个组件。
     *
     * @param source 原始组件树
     * @param limit  要保留的字符数（按 {@link net.minecraft.network.chat.Component#getString()} 计）
     * @return 截断后的组件；截不出东西时返回 {@code "..."}
     */
    private static net.minecraft.network.chat.Component truncate(
            net.minecraft.network.chat.Component source, int limit) {
        net.minecraft.network.chat.MutableComponent result =
                net.minecraft.network.chat.Component.empty();
        int[] remaining = {limit};
        appendTruncated(source, result, remaining);
        if (result.getString().isEmpty()) {
            return net.minecraft.network.chat.Component.literal("...");
        }
        return result;
    }

    /** 深度优先：先取本段的自有文本，再补子组件，累计到用完 {@code remaining[0]} 为止。 */
    private static void appendTruncated(net.minecraft.network.chat.Component source,
                                        net.minecraft.network.chat.MutableComponent sink,
                                        int[] remaining) {
        if (remaining[0] <= 0) return;

        String own = ownText(source);
        if (!own.isEmpty()) {
            int take = Math.min(own.length(), remaining[0]);
            sink.append(net.minecraft.network.chat.Component
                    .literal(own.substring(0, take))
                    .setStyle(source.getStyle()));
            remaining[0] -= take;
            if (remaining[0] <= 0) return;
        }

        for (net.minecraft.network.chat.Component child : source.getSiblings()) {
            if (remaining[0] <= 0) return;
            appendTruncated(child, sink, remaining);
        }
    }

    /**
     * 一个组件<b>自己</b>的文本，不含子组件。
     * <p>没有公开 API 能直接拿这个，所以从 {@code getContents()} 里取。
     * <p><b>1.20.1 里这个类叫 {@code LiteralContents}</b>（record，取值方法
     * {@code text()}）。1.21 之后改名叫 {@code PlainTextContents}——
     * 写代码时别按新版本的记忆来，会编译不过。
     * <p>其它内容类型（可翻译文本、记分板引用、NBT 等）Verity 的消息都用不到。
     * 真遇到时返回空串，表示「这一段没有自有文本」，外层会继续处理子组件。
     */
    private static String ownText(net.minecraft.network.chat.Component component) {
        net.minecraft.network.chat.ComponentContents contents = component.getContents();
        if (contents instanceof net.minecraft.network.chat.contents.LiteralContents literal) {
            return literal.text();
        }
        return "";
    }

    /**
     * Verity 在聊天里的说话前缀，形如 {@code <Verity> }（带尾随空格）。
     * <p>名字来自 Verity 配置的 {@code VERITY_CUSTOM_NAME}：玩家改了称呼，
     * 聊天栏里的前缀也跟着变。空值或 {@code "null"} 时按默认名 {@code Verity} 处理，
     * 这与 {@code AiManager} 自己的兜底逻辑一致（它也是
     * {@code if (name == null || name.isBlank()) name = "Verity";}）。
     * <p>读不到配置时返回 {@code null}，调用方据此跳过整个处理。
     *
     * <h3>缓存与失效时机</h3>
     * 2026-12-18 实机发现：最初这里把结果缓存在启动期，但那时
     * Forge 尚未加载 COMMON 配置，拿到的是默认的 {@code Verity}。之后玩家改成
     * {@code Six-Seventy}，系统消息（含客户端聊天过滤）仍认旧名字，导致整句不截断。
     * 现在只在玩家聊天与 AI 广播这类实际命中处读取，并在本模组保存 Verity 配置时
     * 主动清缓存；{@code VeritySpec.save} 已经验证「保存后不保证发 Reloading 事件」。
     * 因此不会依赖总线上可能没发的信号做正确性判断。
     *
     * <h3>为什么用反射读</h3>
     * 本项目不 import Verity 的类，避免编译期绑定到某个版本。
     * {@code VeritySpec} 拉入客户端配置界面一整套类；服务端录制或广播不需要加载 UI，
     * 这里直接读 {@code ForgeConfigSpec.ConfigValue}，现场刷新供两个入口共用。
     * {@code AiManager} 发给玩家的是已构造好的纯文本，广播时线程并不固定，缓存用 volatile。
     */
    /**
     * 这条文本是不是 Verity 自己在说话（形如 {@code <Verity> ...}）。
     *
     * <h3>为什么需要这个判断</h3>
     * {@code |||} 只是三个竖线，<b>玩家也能打出来</b>。
     * 曾经在 {@code ChatFilter} 里只按「含不含 {@code |||}」决定要不要截断，
     * 结果玩家发一句含 {@code |||} 的话，后半句会被直接删掉：
     * 输入 {@code 你的|||前允许出现英文专有名词吗}，聊天栏只剩 {@code 你的}。
     * <p>所以凡是要动 {@code |||} 的地方，都必须先确认这条消息的发出者是 Verity。
     *
     * @param text 消息全文
     * @return 是 Verity 的消息返回 {@code true}；前缀读不到时返回 {@code false}
     */
    public static boolean looksLikeVerity(String text) {
        if (text == null || text.isEmpty()) return false;
        String prefix = veritySpeakerPrefix();
        return prefix != null && text.startsWith(prefix);
    }

    /**
     * 说话前缀的缓存，玩家聊天过滤与服务端广播共用。
     * 只在配置保存或重载后失效，不在回复热路径上反射。
     * {@code volatile}：{@code broadcastSystemMessage} 可能在多个线程上被调用。
     */
    private static volatile String speakerPrefixCache;

    /** Verity 的 COMMON 配置加载/重载：仅在这些事件到达时刷新前缀；不注册客户端配置 UI。 */
    public static void onVerityConfigReload(net.minecraftforge.fml.event.config.ModConfigEvent event) {
        if (!"verity".equals(event.getConfig().getModId())) return;
        // ModConfigEvent 的监听内容由独立的事件入口注册，这个类不依赖客户端注解。
        invalidateSpeakerCache();
    }

    /** 配置界面保存后调用；与自动 Reloading 事件重复调用只会多一次字符串拼接。 */
    public static void invalidateSpeakerCache() {
        speakerPrefixCache = null;
    }

    /**
     * 读取当前说话前缀。首次调用须在配置加载之后；手动保存后由 invalidate 保证下次刷新。
     * 也兼容绕过本模组界面直接改配置的热重载，只要 Forge 发出事件。
     */
    public static String currentVeritySpeakerPrefix() {
        return veritySpeakerPrefix();
    }

    private static String veritySpeakerPrefix() {
        String cached = speakerPrefixCache;
        if (cached != null) return cached;
        try {
            Class<?> configClass = Class.forName("varmite.verity.VerityConfig");
            java.lang.reflect.Field field = configClass.getDeclaredField("VERITY_CUSTOM_NAME");
            field.setAccessible(true);
            Object entry = field.get(null);
            String name = "";
            if (entry instanceof net.minecraftforge.common.ForgeConfigSpec.ConfigValue<?> value) {
                Object raw = value.get();
                name = raw == null ? "" : String.valueOf(raw).strip();
            }
            // 与 AiManager 的兜底保持一致
            if (name.isEmpty() || "null".equals(name)) name = "Verity";
            String prefix = "<" + name + "> ";
            speakerPrefixCache = prefix;
            return prefix;
        } catch (Throwable t) {
            // 读不到就不处理，宁可少截一次，也不能改错别人的消息
            if (OBSERVE) {
                try {
                    System.out.println(TAG + "cannot read VERITY_CUSTOM_NAME, chat truncation skipped: " + t);
                } catch (Throwable ignored) {
                    // 忽略
                }
            }
            return null;
        }
    }

    /** 把一段文本压成「长度 + 有没有分隔符」的可读形式。 */
    private static String describe(String text) {
        if (text == null) return "null";
        return "len" + text.length();
    }
}
