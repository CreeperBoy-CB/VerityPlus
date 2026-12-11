package com.cb2495.verityplus.client;

import com.cb2495.verityplus.client.chat.ChatTranslator;
import com.cb2495.verityplus.config.ModConfig;
import com.cb2495.verityplus.config.VerityConfigManager;
import com.cb2495.verityplus.VerityPlus;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT)
public class ErrorChatHandler {

    // 待发送消息队列与 2 tick 延迟
    private static final List<Component> pendingComponents = new ArrayList<>();
    private static int pendingTicks = 0;

    @SubscribeEvent
    public static void onClientChatReceived(ClientChatReceivedEvent event) {
        Component message = event.getMessage();
        if (message == null) return;

        String text = message.getString();

        // 报错分析的总开关。关掉之后本类<b>一句都不发</b>，
        // Verity 的原始报错照常在聊天栏显示，本模组不插一句嘴。
        // 放在最前面而不是各个发送点上分别判断：发送点有七八个，
        // 漏掉一处的表现就是「关了还是有提示」，玩家会以为是 bug。
        if (!ModConfig.isAnalyzeErrors()) return;

        // 先认「连不上」这一类。它们没有统一的写法，见 isConnectionError 的说明，
        // 而且其中一部分根本不含 "ERROR"，所以必须排在下面的前缀判断之前。
        if (isConnectionError(text)) {
            sendConnectionHint();
            return;
        }

        // "ERROR: " 会被 ChatFilter 翻成「错误：」。正常情况下 ChatFilter 的优先级更高、
        // 这里拿到的还是原文；但那份先后关系只靠注解维持，哪天改了优先级就会静默失效，
        // 所以两种前缀都认。
        // <b>「错误」后面不要求冒号</b>：请求失败时那条实测是 {@code <Verity> 错误null}，
        // Verity 把异常对象直接拼在中文前缀后面，中间什么都没有。
        // 以前这里要求「错误：」，于是这条最常见的故障被整条跳过。
        if (!text.contains("ERROR") && !text.contains(TRANSLATED_ERROR)) return;

        // 提取 JSON
        String jsonPart = extractJson(text);
        // 没有 JSON 也有两种情况：
        // <ul>
        //   <li>给玩家看的整句说明（「Ollama is not installed. ...」等），
        //       ChatFilter 已经翻成中文了，不需要再补什么；</li>
        //   <li>请求失败时 Verity 直接把异常对象打出来，最终显示成 {@code null}
        //       或者一句看不懂的 Java 异常。这类<b>必须</b>给玩家一个去处。</li>
        // </ul>
        // 以前这里一律 return，于是断网、地址写错这类最常见的故障
        // 只显示一句 "null"，什么提示都没有。
        if (jsonPart == null) {
            if (isOpaqueFailure(text)) {
                FeedbackReminder.showNow();
            }
            return;
        }

        JsonObject json = parseJson(jsonPart);
        if (json == null) return;

        // 通用错误：记忆文件错误（所有 AI 通用）
        // 这类报错的 code 一律是 invalid_request_error，无法区分具体原因，
        // 只能靠 message 中的关键词判断。
        // 认出来的错误自带可执行的建议，就不再补「去哪反馈」——
        // 玩家要的是解决眼前这个问题，不是现在去提 issue。
        if (isMemoryBrokenError(getMessage(json))) {
            sendMemoryRestoreHint();
            return;
        }

        String provider = VerityConfigManager.getCurrentProvider();
        boolean recognised;
        if ("DeepSeek".equals(provider)) {
            recognised = handleDeepSeekError(json);
        } else if ("智谱 (GLM)".equals(provider)) {
            recognised = handleZhipuError(json);
        } else {
            recognised = false;
        }

        // 没认出来的错误不给「请查看报错内容中的 message 段落」这种空话：
        // 玩家看不懂那段 JSON，说了也帮不上忙。直接把反馈入口当作提示发出去，
        // 顺序就是「原因 → 可以去哪说」，不再叠一句无关的。
        if (!recognised) {
            FeedbackReminder.showNow();
        }
    }

    // ---------- JSON 提取与解析 ----------

    /**
     * 这条消息是不是「连不上 AI」那一条。
     *
     * <h3>为什么有四种写法</h3>
     * 断开网络、地址填错、请求超时，这三件事在 Verity 那边走的是<b>不同的代码路径</b>，
     * 发出来的文本也不一样（都是实测过的）：
     * <ul>
     *   <li><b>请求超时</b>：一句固定的话 {@code I can't think right now... (Connection Error)}。
     *       {@link ChatFilter} 开着时换成「我现在无法思考...(连接错误)」。</li>
     *   <li><b>断网 / 地址不存在</b>：抛异常，Verity 没接住，直接把异常对象塞进消息里，
     *       {@code getString()} 出来就是 {@code null}（或一段 {@code java.net.UnknownHostException: …}）。
     *       见 {@link #isOpaqueFailure}。</li>
     * </ul>
     * <p>只匹配「我现在无法思考」这半句而不是整句：译文后面那个「...(连接错误)」
     * 是 ChatFilter 词表里的写法，改一版措辞就对不上了；前半句是原句的直译，稳定得多。
     * <p>大小写不敏感：这句是 Verity 硬编码的，但没理由赌它永远不变。
     */
    private static boolean isConnectionError(String text) {
        if (text == null) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains(CONNECTION_ERROR_EN) || text.contains(CONNECTION_ERROR_ZH)) return true;
        return isOpaqueFailure(text);
    }

    /** 原文里的固定部分。 */
    private static final String CONNECTION_ERROR_EN = "i can't think right now";

    /** ChatFilter 译文里的固定部分。 */
    private static final String CONNECTION_ERROR_ZH = "我现在无法思考";

    /**
     * 请求失败、Verity 又没把异常包装成 JSON 时，聊天栏里那点东西。
     *
     * <h3>实测形态（断网、地址填错）</h3>
     * <pre>
     * &lt;Verity&gt; 错误null
     * </pre>
     * 前面「错误」是 Verity 自己的前缀（英文原文是 {@code ERROR}），
     * 后面 {@code null} 是它把异常对象直接拼上去的结果——那个异常
     * （{@code UnresolvedModelServerException} → {@code UnresolvedAddressException}）
     * 没有 message，所以 {@code toString()} 之外什么都没有。
     * <p>所以判断不能只看整条等不等于 {@code null}：<b>去掉前缀之后是 null 才算</b>。
     *
     * <h3>为什么只认这几种</h3>
     * 这条消息同样来自聊天栏。认宽了会把玩家正常打的字当成报错
     * （玩家说一句「错误」也会命中前缀），所以前缀之后必须确实是空话。
     */
    private static boolean isOpaqueFailure(String text) {
        if (text == null) return true;

        // 剥掉可能存在的错误前缀，再看剩下的是不是空话
        String rest = text.strip();
        if (rest.startsWith(RAW_ERROR)) rest = rest.substring(RAW_ERROR.length());
        if (rest.startsWith(TRANSLATED_ERROR)) rest = rest.substring(TRANSLATED_ERROR.length());
        rest = rest.strip();
        // 前缀后面可能跟着冒号或空格
        while (!rest.isEmpty() && (rest.charAt(0) == ':' || rest.charAt(0) == '：')) {
            rest = rest.substring(1).strip();
        }

        // 剥完前缀还剩空串的<b>不算</b>：玩家只打一句「错误」也会剥成空串，
        // 那不是报错。真正的故障剥完剩下的一定是 "null" 或异常名。
        if (rest.equalsIgnoreCase("null")) return true;
        if (rest.isEmpty()) return false;

        String lower = rest.toLowerCase(Locale.ROOT);
        return lower.contains("unknownhost")
                || lower.contains("connectexception")
                || lower.contains("connection refused")
                || lower.contains("connection reset")
                || lower.contains("httptimeoutexception")
                || lower.contains("sockettimeout")
                || lower.contains("network is unreachable")
                || lower.contains("no route to host")
                || lower.contains("unresolvedaddress")
                || lower.contains("unresolvedmodelserver");
    }

    /** 连不上时给的唯一一句建议。 */
    private static void sendConnectionHint() {
        sendMessage("请检查网络连接是否正常");
    }

    /** Verity 原文的报错前缀。 */
    private static final String RAW_ERROR = "ERROR";

    /** 翻译后的报错前缀（ChatTranslator 把 {@code ERROR: } 换成它）。 */
    private static final String TRANSLATED_ERROR = "错误";

    private static String extractJson(String text) {
        // JSON 在报错前缀之后。两种前缀谁在前面用谁，都没有就从整段里找
        int raw = text.indexOf(RAW_ERROR);
        int translated = text.indexOf(TRANSLATED_ERROR);
        int errorIdx;
        if (raw < 0) {
            errorIdx = translated;
        } else if (translated < 0) {
            errorIdx = raw;
        } else {
            errorIdx = Math.min(raw, translated);
        }

        int start = text.indexOf('{', errorIdx >= 0 ? errorIdx : 0);
        int end = text.lastIndexOf('}');
        if (start != -1 && end > start) {
            return text.substring(start, end + 1);
        }
        return null;
    }

    private static JsonObject parseJson(String json) {
        try {
            return JsonParser.parseString(json).getAsJsonObject();
        } catch (Exception e) {
            return null;
        }
    }

    /** 兼容 {"error":{"code":...}} 嵌套结构与顶层结构 */
    private static String getCode(JsonObject json) {
        if (json.has("error") && json.get("error").isJsonObject()) {
            JsonObject error = json.getAsJsonObject("error");
            if (error.has("code")) return error.get("code").getAsString();
        }
        return json.has("code") ? json.get("code").getAsString() : "";
    }

    /** 兼容 {"error":{"message":...}} 嵌套结构与顶层结构 */
    private static String getMessage(JsonObject json) {
        if (json.has("error") && json.get("error").isJsonObject()) {
            JsonObject error = json.getAsJsonObject("error");
            if (error.has("message")) return error.get("message").getAsString();
        }
        return json.has("message") ? json.get("message").getAsString() : "";
    }

    /**
     * 判断是否为记忆文件损坏导致的请求结构错误。
     * <p>
     * 已经见过的两种说法（同一类问题的不同措辞）：
     * <ul>
     *   <li>An assistant message with 'tool_calls' must be followed by
     *       tool messages responding to each 'tool_call_id'.</li>
     *   <li>Invalid assistant message: content or tool_calls must be set</li>
     * </ul>
     * 两者都是「历史里存在一条既没有 content 也没有 tool_calls 的
     * assistant 消息」，也就是记忆文件坏掉。
     * <p>
     * 这类报错的 code 固定为 invalid_request_error，但同一个 code 也用于
     * 其他请求参数错误，因此必须靠 message 内容区分，否则会把无关错误
     * 误判成记忆损坏。判断条件写得宽一些：只要消息提到 assistant 且
     * 提到 content 或 tool_calls 缺失，就认为是这一类，避免对方再改
     * 措辞时又漏判。
     */
    private static boolean isMemoryBrokenError(String message) {
        if (message == null || message.isEmpty()) return false;

        // 全部转小写再比：对方改措辞时大小写也可能跟着变，不做这一步
        // 一旦写成 Invalid Assistant Message 就会漏判
        String lower = message.toLowerCase(Locale.ROOT);

        // 说法一：tool_calls 后面没跟对应的 tool 消息
        if (lower.contains("tool_calls")
                && lower.contains("must be followed by tool messages")) {
            return true;
        }

        // 说法二：assistant 消息的 content 与 tool_calls 都没设置
        if (lower.contains("assistant")
                && lower.contains("must be set")
                && (lower.contains("content") || lower.contains("tool_calls"))) {
            return true;
        }

        return false;
    }

    // ---------- 提供商处理 ----------
    /**
     * DeepSeek 的报错。
     *
     * @return 是否认出了这个错误并给出了具体建议；{@code false} 表示没匹配上
     */
    private static boolean handleDeepSeekError(JsonObject json) {
        String errorMessage = getMessage(json);

        // 401: Authentication Fails, Your api key: xxx is invalid
        if (errorMessage.contains("Authentication Fails, Your api key:") && errorMessage.contains("is invalid")) {
            sendApiKeyHint();
            return true;
        }
        // 402: Insufficient Balance
        if (errorMessage.contains("Insufficient Balance")) {
            sendMessageWithLink("账号余额不足，请", "点击此处",
                    "https://platform.deepseek.com/top_up",
                    "前往 DeepSeek 官网充值");
            return true;
        }
        return false;
    }

    /**
     * 智谱 (GLM) 的报错。
     *
     * @return 是否认出了这个错误并给出了具体建议；{@code false} 表示没匹配上
     */
    private static boolean handleZhipuError(JsonObject json) {
        String code = getCode(json);

        switch (code) {
            case "1113":
                sendMessageWithLink("如果你选择了付费模型，需要前往", "此处",
                        "https://open.bigmodel.cn/finance-center/finance/pay",
                        "给智谱账号充值，否则请输入 /vc cs 并将模型切换至免费模型");
                return true;
            case "1302":
                sendMessage("智谱限速较明显，建议切换至其他提供商或使用付费模型，如果不想切换可以等待一小段时间或输入 /vc cs 切换其他免费模型");
                return true;
            case "1305":
                sendMessage("智谱免费模型使用人数较多，可以尝试输入 /vc cs 切换至其他模型");
                return true;
            default:
                return false;
        }
    }

    // ---------- 提示发送 ----------

    private static void sendApiKeyHint() {
        pendingComponents.add(
                Component.literal("[VerityPlus] ").withStyle(ChatFormatting.YELLOW)
                        .append(Component.literal("填写了错误的 API Key，请输入 ").withStyle(ChatFormatting.WHITE))
                        .append(ModpackHelperBridge.suggestCmd("/vc cs", ModpackHelperBridge.CLICK_TO_FILL))
                        .append(Component.literal(" 并重新走一遍 AI 配置流程").withStyle(ChatFormatting.WHITE))
        );
        pendingTicks = 2;
    }

    private static void sendMemoryRestoreHint() {
        pendingComponents.add(
                Component.literal("[VerityPlus] ").withStyle(ChatFormatting.YELLOW)
                        .append(Component.literal("记忆文件错误，可以尝试 ").withStyle(ChatFormatting.WHITE))
                        .append(ModpackHelperBridge.suggestCmd("/vc verity mfix", ModpackHelperBridge.CLICK_TO_FILL))
                        .append(Component.literal(" 修复聊天记忆。").withStyle(ChatFormatting.WHITE))
        );
        pendingComponents.add(
                Component.literal("[VerityPlus] ").withStyle(ChatFormatting.YELLOW)
                        .append(Component.literal("如果仍不起作用，可使用 ").withStyle(ChatFormatting.WHITE))
                        .append(ModpackHelperBridge.suggestCmd("/vc verity mdel", ModpackHelperBridge.CLICK_TO_FILL))
                        .append(Component.literal(" 删除记忆文件让 Verity 重新生成。").withStyle(ChatFormatting.WHITE))
        );
        pendingTicks = 2;
    }

    private static void sendMessage(String text) {
        pendingComponents.add(
                Component.literal("[VerityPlus] ").withStyle(ChatFormatting.YELLOW)
                        .append(Component.literal(text).withStyle(ChatFormatting.WHITE))
        );
        pendingTicks = 2;
    }

    private static void sendMessageWithLink(String prefix, String linkText, String url, String suffix) {
        Component msg = Component.literal("[VerityPlus] ").withStyle(ChatFormatting.YELLOW)
                .append(Component.literal(prefix).withStyle(ChatFormatting.WHITE))
                .append(Component.literal(linkText)
                        .withStyle(style -> style
                                .withColor(ChatFormatting.AQUA)
                                .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url))
                                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("点击打开链接")))
                        ))
                .append(Component.literal(suffix).withStyle(ChatFormatting.WHITE));
        pendingComponents.add(msg);
        pendingTicks = 2;
    }

    // 「可点击填入指令」的组件构造已搬到 Modpack Helper 的 ChatLinks，这里经 ModpackHelperBridge 调用

    // ---------- 2 tick 延迟发送 ----------
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        // 报错之后那条「去哪反馈」也要在 tick 里推进，见 FeedbackReminder 的说明
        FeedbackReminder.tick();

        if (pendingTicks <= 0) return;
        pendingTicks--;
        if (pendingTicks == 0 && !pendingComponents.isEmpty()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                for (Component c : pendingComponents) {
                    mc.player.displayClientMessage(c, false);
                }
            }
            pendingComponents.clear();
        }
    }
}
