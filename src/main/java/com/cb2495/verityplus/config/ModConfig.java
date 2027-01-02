package com.cb2495.verityplus.config;

import com.cb2495.verityplus.util.ConfigIO;
import com.cb2495.verityplus.util.Log;

import net.minecraft.client.Minecraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 本模组自身配置（{@code config/verityplus-common.toml}）的读写。
 * <p>与 Verity JE 的 {@code verity-common.toml} 分开存放：
 * 这里的选项属于配置界面自身的外观，不应混进被配置模组的配置里。
 * <p>值在内存里缓存：读取不再碰磁盘（配置界面的 {@code init()} 会读它，
 * 而 {@code init()} 在窗口缩放时会被反复调用），写入交给 {@link ConfigIO}
 * 在后台线程做。
 */
public final class ModConfig {

    private ModConfig() {}

    private static final String SECTION = "[General]";
    private static final String SHOW_SPONSOR = "ShowSponsor";
    private static final String SHOW_DEEPSEEK_HINT = "ShowDeepSeekHint";
    private static final String PRICING_HINT_INTRODUCED = "PricingHintIntroduced";
    private static final String TRANSLATE_CHAT = "TranslateChat";
    private static final String ANALYZE_ERRORS = "AnalyzeErrors";
    private static final String SHOW_FEEDBACK_REMINDER = "ShowFeedbackReminder";
    private static final String INTRO_OPTIMIZE = "IntroOptimize";

    /**
     * AI 提示词增强所在的段落。
     * <p>和 {@code [General]} 分开：那一组是界面外观，这一项会<b>改变模型收到的内容</b>，
     * 出问题时排查方向完全不同。
     */
    private static final String PROMPT_SECTION = "[Prompt]";
    private static final String PROMPT_ENHANCED = "PromptEnhanced";
    private static final String COMPACT_MEMORY = "CompactMemory";

    /** 代理设置所在的段落：与界面外观类开关分开，玩家一眼能看出这是一组。 */
    private static final String PROXY_SECTION = "[Proxy]";
    private static final String PROXY_ENABLED = "ProxyEnabled";
    private static final String PROXY_TYPE = "ProxyType";
    private static final String PROXY_HOST = "ProxyHost";
    private static final String PROXY_PORT = "ProxyPort";

    /** 赞助码显示开关的默认值。 */
    private static final boolean DEFAULT_SHOW_SPONSOR = true;

    /** DeepSeek 峰谷时段提示的默认值。 */
    private static final boolean DEFAULT_SHOW_DEEPSEEK_HINT = true;

    /** 是否已在首次启动时说明过峰谷提示可关闭。 */
    private static final boolean DEFAULT_PRICING_HINT_INTRODUCED = false;

    /** 聊天栏中文翻译开关的默认值。 */
    private static final boolean DEFAULT_TRANSLATE_CHAT = true;

    /**
     * 报错分析与提示的默认值。
     * <p>默认<b>开</b>：Verity 自己只会甩一句 {@code ERROR: {json}} 或 {@code null}，
     * 本模组把它翻成人话（Key 无效、余额不足、网络不通……）并给出下一步该做什么。
     * 关掉之后这些全都不发，聊天栏只剩 Verity 的原文。
     */
    private static final boolean DEFAULT_ANALYZE_ERRORS = true;

    /**
     * 反馈入口提示的默认值。
     * <p>默认<b>开</b>：只在报错之后补一句，不是周期性打扰，
     * 而且那时玩家正需要知道去哪反馈。
     * <p><b>受 {@link #DEFAULT_ANALYZE_ERRORS} 管辖</b>：那个总开关关掉时，
     * 这一条也不会出现——它本来就是报错分析的一部分。
     */
    private static final boolean DEFAULT_SHOW_FEEDBACK_REMINDER = true;

    /**
     * 开场动画优化的默认值。
     * <p>默认<b>开</b>：本模组接管开场视频的加载与时间轴（异步解码、滑窗缓存、音画对齐等）。
     * 关掉后恢复 Verity 原始的加载/播放方式，但播完仍会卸载本次注册的全部开场纹理。
     */
    private static final boolean DEFAULT_INTRO_OPTIMIZE = true;

    /**
     * 提示词增强的默认值。
     * <p>默认<b>开</b>：本模组的提示词就是它存在的理由之一，
     * 关掉它等于把「双语分流」的前提也一起拆了——没有 {@code |||} 约定，
     * 聊天栏与 TTS 就没得分。想要 Verity 原版的人可以自己关。
     */
    private static final boolean DEFAULT_PROMPT_ENHANCED = true;

    /**
     * 精简双语聊天记忆的默认值。
     * <p>默认<b>开</b>：双语回复在滚动记忆里要占两份长度，
     * 而每一轮都会把完整历史重发一次。关掉之后新记忆保留原文。
     */
    private static final boolean DEFAULT_COMPACT_MEMORY = true;

    /**
     * 各项的默认值，供配置界面的「重置」使用。
     * <p>YACL 的 {@code binding(default, getter, setter)} 第一个参数就是
     * {@code defaultValue()}，点「重置」会回到它。那里<b>不能</b>填当前值——
     * 填当前值等于重置到「现在」，按钮点了没有任何反应。
     */
    public static final class Defaults {
        private Defaults() {}

        public static final boolean SHOW_SPONSOR = DEFAULT_SHOW_SPONSOR;
        public static final boolean SHOW_DEEPSEEK_HINT = DEFAULT_SHOW_DEEPSEEK_HINT;
        public static final boolean TRANSLATE_CHAT = DEFAULT_TRANSLATE_CHAT;
        public static final boolean ANALYZE_ERRORS = DEFAULT_ANALYZE_ERRORS;
        public static final boolean SHOW_FEEDBACK_REMINDER = DEFAULT_SHOW_FEEDBACK_REMINDER;
        public static final boolean INTRO_OPTIMIZE = DEFAULT_INTRO_OPTIMIZE;
        public static final boolean PROMPT_ENHANCED = DEFAULT_PROMPT_ENHANCED;
        public static final boolean COMPACT_MEMORY = DEFAULT_COMPACT_MEMORY;
    }

    /** 本模组的配置文件名。 */
    private static final String FILE_NAME = "verityplus-common.toml";

    /**
     * 旧版本（modid 还叫 {@code verityconfig} 时）使用的配置文件名。
     * <p>改名是破坏性变更：不迁移的话，老玩家的赞助码开关与峰谷提示开关
     * 会悄悄变回默认值，而他们并不知道文件已经换了名字。
     */
    private static final String LEGACY_FILE_NAME = "verityconfig-common.toml";

    /** 配置文件路径，运行时解析（字段初始化早于 Screen 构造，不能提前取实例）。 */
    private static Path configFile() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config/" + FILE_NAME);
    }

    /**
     * 把旧版配置改名成新版。
     * <p>只在「新文件不存在且旧文件存在」时动手，两个都在就听新文件的；
     * 路径要等 {@code gameDirectory} 可用才能算，所以由启动流程调用，
     * 且必须排在 {@link #createDefaultIfMissing()} 之前。
     */
    public static void migrateLegacyConfig() {
        try {
            Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("config");
            Path legacy = dir.resolve(LEGACY_FILE_NAME);
            Path current = dir.resolve(FILE_NAME);
            if (Files.exists(current) || !Files.exists(legacy)) return;
            Files.move(legacy, current);
            Log.info("已将旧配置 " + LEGACY_FILE_NAME + " 重命名为 " + FILE_NAME);
        } catch (Exception e) {
            // 迁移失败不影响启动：createDefaultIfMissing 会补一份默认配置
            Log.warn("迁移旧配置文件失败: " + e);
        }
    }

    // ---------- 缓存 ----------

    /**
     * 各配置项的当前值。
     * <p>整体替换而不是就地改字段：{@link #values} 是 volatile 的，
     * 换成新对象能保证读线程立刻看到完整的一次更新，而不是改了一半的状态。
     */
    private static final class Values {
        boolean showSponsor = DEFAULT_SHOW_SPONSOR;
        boolean showDeepSeekHint = DEFAULT_SHOW_DEEPSEEK_HINT;
        boolean pricingHintIntroduced = DEFAULT_PRICING_HINT_INTRODUCED;
        boolean translateChat = DEFAULT_TRANSLATE_CHAT;
        boolean analyzeErrors = DEFAULT_ANALYZE_ERRORS;
        boolean showFeedbackReminder = DEFAULT_SHOW_FEEDBACK_REMINDER;
        boolean introOptimize = DEFAULT_INTRO_OPTIMIZE;
        boolean promptEnhanced = DEFAULT_PROMPT_ENHANCED;
        boolean compactMemory = DEFAULT_COMPACT_MEMORY;
        // 代理：字段类型直接用 ProxyConfig.Settings，避免两处各存一份同样的四个值
        ProxyConfig.Settings proxy = ProxyConfig.Settings.disabled();

        /** 深拷贝。整体替换 volatile 字段时用，保证读线程看到完整的一次更新。 */
        Values copy() {
            Values out = new Values();
            out.showSponsor = this.showSponsor;
            out.showDeepSeekHint = this.showDeepSeekHint;
            out.pricingHintIntroduced = this.pricingHintIntroduced;
            out.translateChat = this.translateChat;
            out.analyzeErrors = this.analyzeErrors;
            out.showFeedbackReminder = this.showFeedbackReminder;
            out.introOptimize = this.introOptimize;
            out.promptEnhanced = this.promptEnhanced;
            out.compactMemory = this.compactMemory;
            out.proxy = this.proxy;
            return out;
        }
    }

    private static volatile Values values = null;
    private static final Object LOAD_LOCK = new Object();

    /** 取当前值；首次访问时读一次磁盘，之后都走内存。 */
    private static Values values() {
        Values current = values;
        if (current != null) return current;
        synchronized (LOAD_LOCK) {
            if (values == null) {
                values = readFromDisk();
            }
            return values;
        }
    }

    /**
     * 配置文件不存在时创建并写入默认值，供客户端启动时调用。
     * <p>已存在则只读取，不做任何改动，避免覆盖玩家设置。
     */
    public static void createDefaultIfMissing() {
        if (Files.exists(configFile())) {
            values();
            return;
        }
        Values defaults = new Values();
        values = defaults;
        ConfigIO.run(() -> writeToDisk(defaults));
    }

    // ---------- 赞助码开关 ----------

    /**
     * 是否允许显示赞助码。默认 {@code true}。
     * <p>配置项缺失或读取失败时返回默认值。
     */
    public static boolean isShowSponsor() {
        return values().showSponsor;
    }

    /** 写入 ShowSponsor；文件或段落不存在时自动创建。 */
    public static void setShowSponsor(boolean value) {
        Values updated = values().copy();
        updated.showSponsor = value;
        values = updated;
        ConfigIO.run(() -> writeToDisk(updated));
    }

    // ---------- DeepSeek 峰谷提示开关 ----------

    /**
     * 是否显示 DeepSeek 峰谷时段提示。默认 {@code true}。
     * <p>配置项缺失或读取失败时返回默认值。
     */
    public static boolean isShowDeepSeekHint() {
        return values().showDeepSeekHint;
    }

    /** 写入 ShowDeepSeekHint；文件或段落不存在时自动创建。 */
    public static void setShowDeepSeekHint(boolean value) {
        Values updated = values().copy();
        updated.showDeepSeekHint = value;
        values = updated;
        ConfigIO.run(() -> writeToDisk(updated));
    }

    // ---------- 峰谷提示首次说明 ----------

    /**
     * 是否已在首次启动时说明过「峰谷提示可用 /vc dshint off 关闭」。默认 {@code false}。
     * <p>只用于「说过一次就不再啰嗦」，不影响提示本身的开关。
     */
    public static boolean isPricingHintIntroduced() {
        return values().pricingHintIntroduced;
    }

    /** 写入 PricingHintIntroduced；文件或段落不存在时自动创建。 */
    public static void setPricingHintIntroduced(boolean value) {
        Values updated = values().copy();
        updated.pricingHintIntroduced = value;
        values = updated;
        ConfigIO.run(() -> writeToDisk(updated));
    }

    // ---------- 聊天栏翻译开关 ----------

    /**
     * 是否把 Verity 发来的聊天消息换成中文。默认 {@code true}。
     * <p>关掉之后聊天栏回到 Verity 原文（英文），界面与下拉框不受影响。
     */
    public static boolean isTranslateChat() {
        return values().translateChat;
    }

    /** 写入 TranslateChat；文件或段落不存在时自动创建。 */
    public static void setTranslateChat(boolean value) {
        Values updated = values().copy();
        updated.translateChat = value;
        values = updated;
        ConfigIO.run(() -> writeToDisk(updated));
    }

    // ---------- 报错分析与提示 ----------

    /**
     * 是否把 Verity 的报错翻成人话并给出下一步。默认  + "	rue" + @".
     * <p>管的是 {@link com.cb2495.verityplus.client.ErrorChatHandler} 发出的<b>全部</b>提示：
     * API Key 无效、余额不足、智谱限速、记忆文件损坏、网络不通，
     * 以及由它带出来的反馈入口。
     * <p>关掉之后 Verity 的原始报错照常显示在聊天栏，
     * 本模组<b>一句都不加</b>——不会出现「请检查网络连接是否正常」，
     * 也不会出现「遇到问题？……」。想要干净原版体验的玩家用这个开关。
     */
    public static boolean isAnalyzeErrors() {
        return values().analyzeErrors;
    }

    /** 写入 AnalyzeErrors；文件或段落不存在时自动创建。 */
    public static void setAnalyzeErrors(boolean value) {
        Values updated = values().copy();
        updated.analyzeErrors = value;
        values = updated;
        ConfigIO.run(() -> writeToDisk(updated));
    }

    // ---------- 反馈入口提示 ----------

    /**
     * 是否在 Verity 报错之后，往聊天栏补一句反馈入口。默认 {@code true}。
     * <p>见 {@code FeedbackReminder}：同一个错误连刷时 30 秒内只提示一次。
     * <p>关掉之后报错照常显示，只是不再追加这一条。
     */
    public static boolean isShowFeedbackReminder() {
        return values().showFeedbackReminder;
    }

    /** 写入 ShowFeedbackReminder；文件或段落不存在时自动创建。 */
    public static void setShowFeedbackReminder(boolean value) {
        Values updated = values().copy();
        updated.showFeedbackReminder = value;
        values = updated;
        ConfigIO.run(() -> writeToDisk(updated));
    }

    // ---------- 提示词增强开关 ----------

    /**
     * 是否用本模组的 {@code verity.md} 替换 Verity 自带的 {@code verity.xml}。默认 {@code true}。
     * <p>关掉之后 Verity 收到的是它原版的提示词，本模组对此不做任何改动。
     * <p><b>关掉会影响双语分流</b>：中文回复靠的是提示词里「中文 ||| English」的约定，
     * 没有这个约定，模型不会主动输出分隔符，聊天栏与 TTS 也就没得分——
     * 那两处逻辑仍然在，只是永远匹配不到东西（不会报错，也不会把消息改坏）。
     *
     * <p><b>每轮现读，不缓存。</b>这一项必须让玩家在界面里改完立刻生效，
     * 而不能等到下次启动；读的只是内存里的 volatile 快照，代价可以忽略。
     */
    public static boolean isPromptEnhanced() {
        return values().promptEnhanced;
    }

    /** 写入 PromptEnhanced；文件或段落不存在时自动创建 {@code [Prompt]} 段。 */
    public static void setPromptEnhanced(boolean value) {
        Values updated = values().copy();
        updated.promptEnhanced = value;
        values = updated;
        ConfigIO.run(() -> writeToDisk(updated));
    }

    // ---------- 精简双语聊天记忆 ----------

    /**
     * 是否在写入聊天记忆时把 AI 的双语回复压成只留英文段。默认 {@code true}。
     * <p>见 {@link com.cb2495.verityplus.prompt.MemoryCompactor}。
     * <p>每轮现读，改完立刻生效。
     */
    public static boolean isCompactMemory() {
        return values().compactMemory;
    }

    /** 写入 CompactMemory；与 {@code PromptEnhanced} 同在 {@code [Prompt]} 段。 */
    public static void setCompactMemory(boolean value) {
        Values updated = values().copy();
        updated.compactMemory = value;
        values = updated;
        ConfigIO.run(() -> writeToDisk(updated));
    }

    // ---------- 开场动画优化开关 ----------

    /**
     * 是否启用开场动画优化。默认 {@code true}。
     * <p>开：异步解码、滑窗缓存、音效对齐、标题延后到 6.95 秒等全套优化；
     * 关：恢复 Verity 原始播放，仅在播完后卸载注册过的全部开场纹理。
     * 配置项缺失或读取失败时返回默认值。
     */
    public static boolean isIntroOptimize() {
        return values().introOptimize;
    }

    /** 写入 IntroOptimize；文件或段落不存在时自动创建。 */
    public static void setIntroOptimize(boolean value) {
        Values updated = values().copy();
        updated.introOptimize = value;
        values = updated;
        ConfigIO.run(() -> writeToDisk(updated));
    }

    // ---------- 代理设置 ----------

    /**
     * 当前的代理设置。默认「不启用」。
     * <p>配置项缺失或读不懂时按默认值处理，不会因为少一行就让引导流程发不出请求。
     */
    public static ProxyConfig.Settings proxy() {
        return values().proxy;
    }

    /** 写入代理设置；文件或段落不存在时自动创建 {@code [Proxy]} 段。 */
    public static void setProxy(ProxyConfig.Settings settings) {
        Values updated = values().copy();
        updated.proxy = settings == null ? ProxyConfig.Settings.disabled() : settings;
        values = updated;
        ConfigIO.run(() -> writeToDisk(updated));
    }

    // ---------- 磁盘读写 ----------

    private static Values readFromDisk() {
        Values result = new Values();
        Path file = configFile();
        if (!Files.exists(file)) return result;
        try {
            List<String> lines = Files.readAllLines(file);
            // 代理的四个键分散在各行，先各自收集，读完再拼成一份 Settings
            Boolean proxyEnabled = null;
            ProxyConfig.Type proxyType = null;
            String proxyHost = null;
            Integer proxyPort = null;
            for (String line : lines) {
                if (ConfigFileUtils.lineMatchesKey(line, SHOW_SPONSOR)) {
                    result.showSponsor = ConfigFileUtils.parseBoolean(line);
                } else if (ConfigFileUtils.lineMatchesKey(line, SHOW_DEEPSEEK_HINT)) {
                    result.showDeepSeekHint = ConfigFileUtils.parseBoolean(line);
                } else if (ConfigFileUtils.lineMatchesKey(line, PRICING_HINT_INTRODUCED)) {
                    result.pricingHintIntroduced = ConfigFileUtils.parseBoolean(line);
                } else if (ConfigFileUtils.lineMatchesKey(line, TRANSLATE_CHAT)) {
                    result.translateChat = ConfigFileUtils.parseBoolean(line);
                } else if (ConfigFileUtils.lineMatchesKey(line, ANALYZE_ERRORS)) {
                    result.analyzeErrors = ConfigFileUtils.parseBoolean(line);
                } else if (ConfigFileUtils.lineMatchesKey(line, SHOW_FEEDBACK_REMINDER)) {
                    result.showFeedbackReminder = ConfigFileUtils.parseBoolean(line);
                } else if (ConfigFileUtils.lineMatchesKey(line, INTRO_OPTIMIZE)) {
                    result.introOptimize = ConfigFileUtils.parseBoolean(line);
                } else if (ConfigFileUtils.lineMatchesKey(line, PROMPT_ENHANCED)) {
                    result.promptEnhanced = ConfigFileUtils.parseBoolean(line);
                } else if (ConfigFileUtils.lineMatchesKey(line, COMPACT_MEMORY)) {
                    result.compactMemory = ConfigFileUtils.parseBoolean(line);
                } else if (ConfigFileUtils.lineMatchesKey(line, PROXY_ENABLED)) {
                    proxyEnabled = ConfigFileUtils.parseBoolean(line);
                } else if (ConfigFileUtils.lineMatchesKey(line, PROXY_TYPE)) {
                    proxyType = ProxyConfig.parseType(
                            ConfigFileUtils.extractStringValue(line));
                } else if (ConfigFileUtils.lineMatchesKey(line, PROXY_HOST)) {
                    proxyHost = ConfigFileUtils.extractStringValue(line);
                } else if (ConfigFileUtils.lineMatchesKey(line, PROXY_PORT)) {
                    proxyPort = ConfigFileUtils.parseInt(line, 0);
                }
            }
            result.proxy = ProxyConfig.Settings.merge(
                    proxyEnabled, proxyType, proxyHost, proxyPort);
        } catch (Exception e) {
            Log.warn("读取 " + file + " 失败: " + e.getMessage());
        }
        return result;
    }

    private static void writeToDisk(Values snapshot) {
        Path file = configFile();
        List<String> lines = ConfigFileUtils.readLines(file);
        // 首次写入时文件为空，ConfigFileUtils 找不到目标段落会写成裸键，
        // 这里先补上段落头，保证生成的文件是规范的 TOML
        boolean hasSection = lines.stream().anyMatch(l -> l.trim().equals(SECTION));
        if (!hasSection) {
            if (!lines.isEmpty()) lines.add("");
            lines.add(SECTION);
        }
        ConfigFileUtils.replaceOrAddRaw(lines, SHOW_SPONSOR, String.valueOf(snapshot.showSponsor), SECTION);
        ConfigFileUtils.replaceOrAddRaw(lines, SHOW_DEEPSEEK_HINT, String.valueOf(snapshot.showDeepSeekHint), SECTION);
        ConfigFileUtils.replaceOrAddRaw(lines, PRICING_HINT_INTRODUCED, String.valueOf(snapshot.pricingHintIntroduced), SECTION);
        ConfigFileUtils.replaceOrAddRaw(lines, TRANSLATE_CHAT, String.valueOf(snapshot.translateChat), SECTION);
        ConfigFileUtils.replaceOrAddRaw(lines, ANALYZE_ERRORS,
                String.valueOf(snapshot.analyzeErrors), SECTION);
        ConfigFileUtils.replaceOrAddRaw(lines, SHOW_FEEDBACK_REMINDER,
                String.valueOf(snapshot.showFeedbackReminder), SECTION);
        ConfigFileUtils.replaceOrAddRaw(lines, INTRO_OPTIMIZE,
                String.valueOf(snapshot.introOptimize), SECTION);

        // 提示词增强单独一段：它改变的是「模型收到什么」，与界面开关不是一类
        if (lines.stream().noneMatch(l -> l.trim().equals(PROMPT_SECTION))) {
            if (!lines.isEmpty() && !lines.get(lines.size() - 1).trim().isEmpty()) lines.add("");
            lines.add(PROMPT_SECTION);
        }
        ConfigFileUtils.replaceOrAddRaw(lines, PROMPT_ENHANCED,
                String.valueOf(snapshot.promptEnhanced), PROMPT_SECTION);
        ConfigFileUtils.replaceOrAddRaw(lines, COMPACT_MEMORY,
                String.valueOf(snapshot.compactMemory), PROMPT_SECTION);

        // 代理单独一段：这四项是「本模组自己的请求怎么联网」，与上面几个界面开关不是一类
        if (lines.stream().noneMatch(l -> l.trim().equals(PROXY_SECTION))) {
            if (!lines.isEmpty() && !lines.get(lines.size() - 1).trim().isEmpty()) lines.add("");
            lines.add(PROXY_SECTION);
        }
        ProxyConfig.Settings proxy = snapshot.proxy;
        ConfigFileUtils.replaceOrAddRaw(lines, PROXY_ENABLED,
                String.valueOf(proxy.enabled()), PROXY_SECTION);
        ConfigFileUtils.replaceOrAddString(lines, PROXY_TYPE,
                proxy.type().name().toLowerCase(java.util.Locale.ROOT), PROXY_SECTION);
        ConfigFileUtils.replaceOrAddString(lines, PROXY_HOST,
                escapeToml(proxy.host()), PROXY_SECTION);
        ConfigFileUtils.replaceOrAddRaw(lines, PROXY_PORT,
                String.valueOf(proxy.port()), PROXY_SECTION);
        ConfigFileUtils.writeLines(file, lines);
    }

    /** TOML 字符串里的反斜杠与双引号要转义，否则写出来的行不是合法 TOML。 */
    private static String escapeToml(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
