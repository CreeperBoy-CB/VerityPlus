package com.cb2495.verityplus.prompt;

import com.cb2495.verityplus.config.ModConfig;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * 把聊天记忆里 Verity 的双语回复压成只留英文段。
 *
 * <h3>要解决的问题</h3>
 * {@code verity.md} 要求中文输入时回复「中文 ||| English」，两段各写一遍内容。
 * 这些回复会进聊天记忆，而记忆是<b>滚动窗口</b>（{@code MessageWindowChatMemory}），
 * 每一轮的完整历史都会被重新发给模型。双语回复在历史里要占两份长度，
 * 聊得越久浪费越多。实测 7 条双语回复能省 262 字符（约 22%）。
 *
 * <h3>为什么在写入时压，而不是事后清理</h3>
 * 事后清理要玩家退出存档、手动点一次，之后新产生的回复又会变回双语。
 * 挂在写入入口（见 {@code ChatMemoryCompactMixin}）之后，
 * 进记忆的<b>永远</b>是压缩过的，不需要任何手动操作。
 *
 * <h3>保留什么</h3>
 * <ul>
 *   <li>表情标签 {@code [neutral]} 等<b>保留在句首</b>：它是 Verity 状态的标记，
 *       丢掉会让它对「刚才是什么表情」失去记忆；</li>
 *   <li>声音标签 {@code [sound:...]} <b>无论出现在哪都保留，放到句末</b>：
 *       它是「当时确实出了声」的唯一痕迹，不能跟中文段一起丢掉。
 *       放句末而不是句首，是因为它本来是插入语，提到开头会读成
 *       {@code [neutral] [sound:...] Fine, listen.}——标签堆在前面很难看；</li>
 *   <li>{@code |||} 之后那段才是真正的说话内容。</li>
 * </ul>
 *
 * <h3>怎么切</h3>
 * 用<b>最后一个</b> {@code |||}。理论上一条回复里只会有一个，
 * 但正文里出现同样的三个竖线时，取最后一个才能保证切的是真正的分隔符。
 *
 * <h3>绝不碰的东西</h3>
 * <ul>
 *   <li>USER / SYSTEM / 工具结果消息；</li>
 *   <li><b>带 {@code toolExecutionRequests} 的 AI 消息</b>——
 *       改坏这类的结构会让 Verity 解析工具调用失败；</li>
 *   <li>{@code thinking}：它和 {@code text} 是分开的字段，
 *       用 {@code toBuilder()} 重建时会被完整带过去。</li>
 * </ul>
 *
 * <h3>开关</h3>
 * 由配置界面「AI 增强」页的「精简双语聊天记忆」控制（{@code CompactMemory}）。
 * 关掉之后新记忆保持原文。已经压缩过的不会还原——那需要重新生成，做不到。
 */
public final class MemoryCompactor {

    private MemoryCompactor() {}

    private static final String SEPARATOR = "|||";

    private static final String TAG = "[VerityPlus][MEMORY] ";

    /** 只打一次摘要，避免每轮刷屏。 */
    private static final java.util.concurrent.atomic.AtomicBoolean REPORTED =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * 压缩一份消息列表。
     *
     * @param messages 即将写入记忆的列表
     * @return 压缩后的新列表；没有改动或出任何问题时返回<b>原对象</b>
     */
    public static List<ChatMessage> compact(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) return messages;
        if (!enabled()) return messages;

        try {
            List<ChatMessage> out = null;
            for (int i = 0; i < messages.size(); i++) {
                ChatMessage message = messages.get(i);
                ChatMessage replaced = compactOne(message);
                if (replaced == null) continue;

                if (out == null) {
                    // 第一次真的需要改时才复制，避免没改也做一次全量拷贝
                    out = new ArrayList<>(messages);
                }
                out.set(i, replaced);
            }
            if (out == null) return messages;

            if (REPORTED.compareAndSet(false, true)) {
                System.out.println(TAG + "bilingual replies compacted on write "
                        + "(history " + messages.size() + " messages); "
                        + "see AI Enhancements > Compact bilingual chat memory");
            }
            return out;
        } catch (Throwable t) {
            // 压缩是优化，出问题必须让原始记忆照常落盘
            return messages;
        }
    }

    /**
     * 单条消息的压缩。
     *
     * @return 替换后的消息；不需要替换时返回 {@code null}
     */
    private static ChatMessage compactOne(ChatMessage message) {
        if (!(message instanceof AiMessage ai)) return null;
        // 带工具调用的一律不动：结构复杂，改坏了 Verity 解析会失败
        if (ai.hasToolExecutionRequests()) return null;

        String text = ai.text();
        if (text == null || !text.contains(SEPARATOR)) return null;

        String compacted = englishOnly(text);
        if (compacted == null || compacted.equals(text)) return null;

        // toBuilder 保住 thinking / tools / attributes，只换 text
        return ai.toBuilder().text(compacted).build();
    }

    /**
     * {@code [face] 中文 ||| English} → {@code [face] English}。
     *
     * @param text 原始回复
     * @return 压缩后的文本；没有分隔符或英文段为空时返回 {@code null}
     */
    static String englishOnly(String text) {
        if (text == null) return null;
        int cut = text.lastIndexOf(SEPARATOR);
        if (cut < 0) return null;

        String head = text.substring(0, cut);
        String english = text.substring(cut + SEPARATOR.length()).strip();
        // 切开之后英文段是空的：宁可原样留着，也不要把这条回复变成空消息
        if (english.isEmpty()) return null;

        // 表情标签放前面（它本来就在句首），声音标签放后面（它本来是插入语）
        String faces = stripSoundTags(leadingTags(head));
        String sounds = soundTags(head);

        StringBuilder out = new StringBuilder();
        if (!faces.isEmpty()) out.append(faces).append(' ');
        out.append(english);
        if (!sounds.isEmpty()) out.append(' ').append(sounds);
        return out.toString();
    }

    /**
     * 取要保留的声音标签，<b>按原顺序</b>拼成空格分隔的串。
     *
     * <h3>为什么要单独扫</h3>
     * 表情标签（{@code [neutral]}）永远在句首，只认开头是对的。
     * <p>但声音标签<b>可以出现在句子中间</b>，提示词里就写着
     * {@code Optional: one sound tag mid-sentence}，例子也是
     * {@code [neutral] 听好了。 [sound:minecraft:entity.cow.ambient] ||| Listen carefully.}
     * <p>曾经这里只调 {@code leadingTags}，结果一条
     * {@code [neutral] 听好了。 [sound:...] ||| Listen up.} 被压成
     * {@code [neutral] Listen up.}——声音标签随中文段一起没了。
     * 玩家让它发个声，回头翻记忆却发现当时根本没出声。
     *
     * <h3>为什么不在开头排重</h3>
     * 句首的 {@code [sound:...]} 也会被 {@link #leadingTags} 收进表情标签里。
     * 但调用方已经把声音标签放到句末、表情标签放句首，
     * 所以这里只需要把结果里出现的 {@code [sound:...]} 剔掉，
     * 剩下的才是真正的表情标签。
     *
     * @param head 分隔符之前的那段
     * @return 空格分隔的声音标签；一个都没有时返回空串
     */
    static String soundTags(String head) {
        if (head == null) return "";
        java.util.regex.Matcher m = SOUND_TAG.matcher(head);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            if (out.length() > 0) out.append(' ');
            out.append(m.group());
        }
        return out.toString();
    }

    /**
     * 去掉字符串里所有 {@code [sound:...]}，只留表情标签。
     * <p>句首可能写成 {@code [sad] [sound:...] 正文}，
     * {@link #leadingTags} 会把两个都收下；声音标签要单独放到句末，
     * 所以这里把它剔掉，避免同一句里出现两次。
     */
    static String stripSoundTags(String labels) {
        if (labels == null || labels.isEmpty()) return "";
        return SOUND_TAG.matcher(labels).replaceAll("").replaceAll("\\s+", " ").strip();
    }

    /**
     * 声音标签的形状。
     * <p>{@code [sound:minecraft:entity.witch.ambient]}——方括号里以 {@code sound:} 开头。
     * 限定在单行内、长度有限，避免把正文里的方括号误认成标签。
     */
    private static final java.util.regex.Pattern SOUND_TAG =
            java.util.regex.Pattern.compile("\\[sound:[^\\]\\n]{1,80}]");

    /**
     * 取开头连续的方括号标签，例如 {@code [neutral_talking]} 或 {@code [sad] [sound:...]}。
     * <p>只认开头这一段：正文中间出现的方括号是内容的一部分，不能当标签剥掉。
     */
    static String leadingTags(String text) {
        if (text == null) return "";
        String s = text.stripLeading();
        int pos = 0;
        StringBuilder tags = new StringBuilder();
        while (pos < s.length() && s.charAt(pos) == '[') {
            int close = s.indexOf(']', pos);
            if (close < 0) break;
            String tag = s.substring(pos, close + 1);
            // 标签里不该有换行或过长的内容，否则是正文里的方括号
            if (tag.indexOf('\n') >= 0 || tag.length() > 64) break;
            if (tags.length() > 0) tags.append(' ');
            tags.append(tag);
            pos = close + 1;
            while (pos < s.length() && s.charAt(pos) == ' ') pos++;
        }
        return tags.toString();
    }

    /**
     * 读配置开关。
     * <p>包一层并吞掉异常：{@code ModConfig} 依赖 {@code Minecraft.getInstance()}
     * 解析配置路径，而本方法跑在 AI 回复线程上。
     */
    private static boolean enabled() {
        try {
            return ModConfig.isCompactMemory();
        } catch (Throwable t) {
            // 读不到就当作开启：这是默认行为
            return true;
        }
    }
}
