package com.cb2495.verityplus.config;

import com.cb2495.verityplus.util.Log;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URL;
import java.net.URLConnection;
import java.util.Locale;

/**
 * 引导流程里可选的网络代理。
 *
 * <h3>为什么需要它</h3>
 * 有些服务商在国内直连不通（GROQ 的 403、Mistral 的 DNS 污染），
 * 玩家手上有代理时希望能先用代理把 Key 验通。这里只管<b>本模组自己发的请求</b>：
 * <ul>
 *   <li>第 1 步的自定义 Endpoint 探活；</li>
 *   <li>第 2 步的 API Key 校验；</li>
 *   <li>第 3 步的模型清单刷新。</li>
 * </ul>
 * <b>不影响 Verity 本体</b>：它调用 AI 走的是自己的 langchain4j 客户端，
 * 那部分代码不在我们手里。所以玩家可能遇到「这里显示可用、进游戏却连不上」，
 * 面板上必须写清楚这一点。
 *
 * <h3>为什么不用全局 {@code System.setProperty}</h3>
 * 全局代理会连带影响游戏里所有走 {@code URLConnection} 的代码（包括 Forge、认证、
 * 其它模组），一旦填错就把整个游戏搞成断网。这里改成<b>逐连接</b>应用：
 * 调用方拿到 {@link #openConnection(URL)} 得到的连接，只有它走代理。
 *
 * <h3>协议</h3>
 * <ul>
 *   <li>{@code HTTP} —— {@link Proxy.Type#HTTP}，CONNECT 隧道，所有厂家的客户端都支持；</li>
 *   <li>{@code SOCKS5} —— {@link Proxy.Type#SOCKS}，JDK 内置支持。</li>
 * </ul>
 */
public final class ProxyConfig {

    private ProxyConfig() {}

    /** 支持的协议。 */
    public enum Type {
        HTTP("HTTP/HTTPS"),
        SOCKS5("SOCKS5");

        private final String label;

        Type(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** 在 HTTP 与 SOCKS5 之间循环（点一下换一个）。 */
        public Type next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /**
     * 把配置里的字符串解析成协议。认不出的一律按 {@link Type#HTTP}——
     * 玩家手写 {@code "socks"}、大小写写错都不该让整份设置失效。
     */
    public static Type parseType(String raw) {
        if (raw == null) return Type.HTTP;
        String value = raw.trim().toLowerCase(Locale.ROOT);
        return value.startsWith("socks") ? Type.SOCKS5 : Type.HTTP;
    }

    /**
     * 一份代理设置。
     *
     * @param enabled 是否启用
     * @param type    协议
     * @param host    地址
     * @param port    端口；非法或未填时为 {@code 0}
     */
    public record Settings(boolean enabled, Type type, String host, int port) {

        /** 默认：不启用。 */
        public static Settings disabled() {
            return new Settings(false, Type.HTTP, "127.0.0.1", 7890);
        }

        /**
         * 用配置里读到的零散值拼一份设置，缺哪项就用默认值补哪项。
         *
         * <p>为什么不是「有一项缺就整份作废」：玩家手工编辑 TOML 时很可能只改了
         * 端口、或者干脆把 {@code [Proxy]} 段删了一半。整份作废的话，
         * 他会得到一个静默变回「不启用」的代理，却看不出是自己少写一行。
         * 这里逐项兜底，读取方拿到的永远是完整可用的对象。
         */
        public static Settings merge(Boolean enabled, Type type, String host, Integer port) {
            Settings base = disabled();
            return new Settings(
                    enabled != null && enabled,
                    type != null ? type : base.type(),
                    host != null ? host : base.host(),
                    port != null ? port : base.port());
        }

        /** 这份设置能不能真正拿来建连接。 */
        public boolean usable() {
            return enabled && port > 0 && port <= 65535 && host != null && !host.isBlank();
        }

        /** 不能用的原因；能用时返回 {@code null}。 */
        public String problem() {
            if (!enabled) return null;
            if (host == null || host.isBlank()) return "请填入代理地址";
            if (port <= 0 || port > 65535) return "端口不正确（1-65535）";
            return null;
        }

        /** 日志与界面用的简短描述，例如 {@code HTTP/HTTPS @ 127.0.0.1:7890}。 */
        public String describe() {
            return type.label() + " @ " + host + ":" + port;
        }
    }

    // ---------- 当前设置 ----------

    private static volatile Settings current = Settings.disabled();

    public static Settings get() {
        return current;
    }

    /** 换个设置；传入 {@code null} 等于关掉。 */
    public static void set(Settings settings) {
        current = settings == null ? Settings.disabled() : settings;
        Log.info("[Proxy] APPLIED | " + (current.enabled()
                ? current.describe() : "DISABLED"));
    }

    // ---------- 建连接 ----------

    /**
     * 按当前设置打开一个连接。
     * <p>没启用代理时就是普通的 {@link URL#openConnection()}，行为与以前完全一致。
     *
     * @param url 目标地址
     * @return 已配置好代理的连接
     */
    public static URLConnection openConnection(URL url) throws IOException {
        Settings settings = current;
        if (!settings.usable()) {
            return url.openConnection();
        }
        Proxy proxy = new Proxy(
                settings.type() == Type.SOCKS5 ? Proxy.Type.SOCKS : Proxy.Type.HTTP,
                new InetSocketAddress(settings.host(), settings.port()));
        return url.openConnection(proxy);
    }

    /**
     * 用一个临时的设置打开连接，用于「应用」按下时<b>先试这一份</b>。
     * <p>不读 {@link #current}：失败时不该把全局设置改成一份错的。
     *
     * @param url      目标地址
     * @param settings 要试的设置
     */
    public static URLConnection openConnection(URL url, Settings settings) throws IOException {
        if (settings == null || !settings.usable()) {
            return url.openConnection();
        }
        Proxy proxy = new Proxy(
                settings.type() == Type.SOCKS5 ? Proxy.Type.SOCKS : Proxy.Type.HTTP,
                new InetSocketAddress(settings.host(), settings.port()));
        return url.openConnection(proxy);
    }

    // ---------- 自检 ----------

    /**
     * 只用 TCP 探一次代理端口通不通。
     * <p>比发一个完整 HTTPS 请求快得多，用来区分「代理端口没开」和「代理开了但目标站不通」——
     * 这两种情况玩家该做的事完全不同。
     *
     * @return 连上返回 {@code null}，否则返回一句给人看的原因
     */
    public static String probePort(Settings settings) {
        if (settings == null || !settings.usable()) return "代理未启用或参数不完整";
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(settings.host(), settings.port()), 3000);
            return null;
        } catch (IOException e) {
            return "连不上代理 " + settings.host() + ":" + settings.port()
                    + "（" + shortMessage(e) + "）";
        }
    }

    /** 把异常化简成一句能放进界面的短语。 */
    private static String shortMessage(Exception e) {
        String name = e.getClass().getSimpleName();
        String message = e.getMessage();
        if (message == null || message.isBlank()) return name;
        // 只留第一行，异常消息常常带一长串节点路径
        int newline = message.indexOf('\n');
        if (newline > 0) message = message.substring(0, newline);
        return message.length() > 60 ? message.substring(0, 60) + "…" : message;
    }

    // ---------- 持久化 ----------
    //
    // 存在 config/verityplus-common.toml 的 [Proxy] 段里，由 ModConfig 统一读写。
    // 以前存在 .cache/verity_plus/proxy：那是本模组的隐藏缓存目录，
    // 玩家想看一眼或手工改一下都找不到，删掉整个 .cache 还会静默丢设置。
    // 设置本来就该是玩家的，放进 config/ 才符合直觉。

    /** 从配置读一次。缺项按默认值处理（默认关闭）。 */
    public static void load() {
        Settings loaded = ModConfig.proxy();
        if (loaded != null) current = loaded;
        // 旧版本把代理存在自己的小文件里，搬一次过来，别让玩家的设置凭空消失
        Settings legacy = readLegacyFile();
        if (legacy != null && legacy.enabled()) {
            current = legacy;
            ModConfig.setProxy(legacy);
            Log.info("[Proxy] MIGRATED_FROM_CACHE | " + legacy.describe());
        }
        Log.info("[Proxy] LOADED | " + (current.enabled() ? current.describe() : "DISABLED"));
    }

    /**
     * 读旧版 {@code .cache/verity_plus/proxy}（{@code key=value} 格式）。
     * <p>只有在玩家<b>还没在 TOML 里配过代理</b>时才用来迁移：
     * 否则他在新配置里改过之后，每次启动又会被旧文件覆盖回去。
     *
     * @return 旧文件存在且可读时返回其中的设置；否则返回 {@code null}
     */
    private static Settings readLegacyFile() {
        // 新配置里已经有代理段：说明玩家已经在新位置配过了，旧文件不该再插手
        if (ModConfig.proxy().enabled()) return null;
        java.nio.file.Path file = net.minecraft.client.Minecraft.getInstance()
                .gameDirectory.toPath().resolve(".cache/verity_plus/proxy");
        if (!java.nio.file.Files.isRegularFile(file)) return null;
        try {
            String text = java.nio.file.Files.readString(file, java.nio.charset.StandardCharsets.UTF_8);
            Boolean enabled = null;
            Type type = null;
            String host = null;
            Integer port = null;
            for (String raw : text.split("\\R")) {
                String line = raw.trim();
                if (line.isEmpty() || line.charAt(0) == '#') continue;
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String key = line.substring(0, eq).trim();
                String value = line.substring(eq + 1).trim();
                switch (key) {
                    case "enabled" -> enabled = Boolean.parseBoolean(value);
                    case "type" -> type = parseType(value);
                    case "host" -> host = value;
                    case "port" -> {
                        try {
                            port = Integer.parseInt(value);
                        } catch (NumberFormatException e) {
                            port = 0;
                        }
                    }
                    default -> { }
                }
            }
            Settings migrated = Settings.merge(enabled, type, host, port);
            Log.info("[Proxy] LEGACY_FILE_FOUND | " + migrated.describe());
            return migrated;
        } catch (IOException | RuntimeException e) {
            Log.warn("[Proxy] LEGACY_READ_FAILED | FILE=" + file + " | ERROR=" + e);
            return null;
        }
    }

    /** 把当前设置写回配置（后台线程）。 */
    public static void save() {
        ModConfig.setProxy(current);
    }
}
