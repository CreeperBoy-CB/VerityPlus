package com.cb2495.verityplus.prompt;

import com.cb2495.verityplus.VerityPlus;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 本模组自带的提示词模板 {@code assets/verityplus/prompts/verity.md} 的读取与缓存。
 *
 * <h3>为什么不用 Verity 那个读法</h3>
 * Verity 用 {@code PromptBuilder.class.getResourceAsStream("/prompts/verity.xml")}——
 * 那是<b>它自己的 classloader</b> 范围，别的模组放同名文件读不到，
 * 所以「资源覆盖」这条路本身就走不通（这一点踩过，别回头再试）。
 * 本模组直接用自己的路径自己的 classloader 读，与 Verity 完全隔离。
 *
 * <h3>为什么带一个 Java 里的备份</h3>
 * 模组打不开自己的资源有几种现实原因：有人拿了解包后的目录版、
 * 有人把 jar 里的资源删了、资源过滤配置被改坏。这时候如果提示词读不到，
 * 整个 AI 都会不可用——那比「提示词退回内置」严重得多。
 * 所以读不到资源时用 {@link #FALLBACK}，并打一行警告说明退化了。
 * <p>{@link #FALLBACK} 是 {@code verity.md} 的<b>较早版本</b>，
 * 不是当前版本的副本：它只要「能用」就够了，
 * 维护两份同步的东西迟早会不一致。
 */
public final class PromptTemplate {

    private PromptTemplate() {}

    /** 资源路径。相对 classpath 根，带前导斜杠，和 Verity 的写法保持同一风格。 */
    public static final String RESOURCE_PATH = "/assets/verityplus/prompts/verity.md";

    private static final String TAG = "[VerityPlus][PROMPT] ";

    /**
     * 资源读不到时的兜底模板。
     * <p>刻意写得很短：它的作用是让 AI 还能跑，不是替代 {@code verity.md}。
     * 只保留 Verity 运行时<b>必须</b>被填上的 11 个占位符，
     * 少一个都不会崩——{@code PromptBuilder} 是逐个 {@code replace}，
     * 没出现的占位符只是不替换而已；反过来说，写了一个没人填的占位符，
     * 模型就会看到字面上的 {@code {FOO}}，那才是真问题。
     */
    static final String FALLBACK = String.join("\n",
            "# ROLE & IDENTITY",
            "- You are {NAME}, a sentient, indestructible yellow ball (50cm). {NAME} is the only name you use or answer to; do not reveal any other name as yours or as a secret.",
            "- Neutral gender: In English use \"it/its\"; in Chinese use \"它/TA\". NEVER use he/she or 他/她.",
            "- Personality: {RELATIONSHIP}. Addition: {CUSTOM_PERSONALITY}.",
            "",
            "# DYNAMIC STATE",
            "- Input: `[HH:mm:ss] <PLAYER_NAME> message`",
            "- Karma: {KARMA}/20 | Demon Loose: {DEMON_LOOSE} | Date: {current_formatted_date}",
            "- Faces: {EXPRESSIONS}",
            "- Context: {WORLD_CONTEXT} (Use these facts; do not invent surroundings).",
            "",
            "# MEMORY",
            "<user_memory>",
            "{PERMANENT_MEMORIES}",
            "</user_memory>",
            "",
            "# OUTPUT FORMAT (CRITICAL)",
            "Start with exactly one face tag from: {EXPRESSIONS}.",
            "- English input: reply in English only.",
            "- Non-English input: reply `[FACE] 用户语言 ||| English`.",
            "  FIRST segment: display. SECOND segment: TTS, a faithful translation of the first.",
            "- {MESSAGE_LENGTH} No markdown, no lists, no line breaks.",
            "",
            "# TOOL RULES",
            "Actions happen ONLY via tools. If asked for something a tool does, call it first.",
            "");

    /** 读成功的模板；{@code null} 表示还没读过。 */
    private static volatile String cached;

    /**
     * 取模板正文。
     * <p>正文里只有给 Verity 填的占位符，没有本模组自己的占位符——
     * 原来那个 {@code {LANG_RULE}} 在 2026-12-18 随语言规则机制一起移除了。
     *
     * @return 模板正文；资源缺失时返回 {@link #FALLBACK}
     */
    public static String body() {
        String body = cached;
        if (body != null) return body;
        synchronized (PromptTemplate.class) {
            if (cached != null) return cached;
            String loaded = readResource();
            if (loaded == null || loaded.isBlank()) {
                System.out.println(TAG + "WARN " + RESOURCE_PATH + " not found in the mod jar, "
                        + "falling back to the built-in short template. "
                        + "The AI still works, but the custom prompt is lost.");
                loaded = FALLBACK;
            }
            cached = loaded;
            return loaded;
        }
    }

    /** 仅供测试与诊断：清掉缓存，下次重新读。 */
    static void resetCache() {
        cached = null;
    }

    private static String readResource() {
        // 锚在 VerityPlus 类上，这样拿到的就是本模组自己的 classloader，
        // 不会读到别人 jar 里的同名文件
        try (InputStream in = VerityPlus.class.getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream(8 * 1024);
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            System.out.println(TAG + "WARN failed to read " + RESOURCE_PATH + ": " + e);
            return null;
        }
    }
}
