package com.cb2495.verityplus.client;

import com.cb2495.verityplus.VerityPlus;
import com.cb2495.verityplus.prompt.PromptOverride;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 聊天栏的统一入口：把 Verity 发来的消息换成中文。
 *
 * <h3>为什么在这里做，而不是去改 {@code Component}</h3>
 * 以前是把 {@code Component.getString()} 全局换掉，等于给整个游戏装一层补丁。
 * 那条路依赖 {@code getUnformattedText} 这个方法名，而它在正式环境里叫 {@code m_1543_}，
 * 初始化时就抛 {@code NoSuchMethodException}，整条翻译静默失效——聊天栏一直是英文。
 * <p>现在只在 {@link ClientChatReceivedEvent} 里处理这一条消息：
 * 取成纯文本 → 查词表 → 命中就整体换成一个新 {@link Component}。
 * 不认识的句子一律不碰，所以别的模组、玩家发言、AI 回答都保持原样。
 *
 * <h3>引导类消息不在这里处理</h3>
 * 「Need help setting up this mod?」「AI Setup issue? Tutorial:」这些与翻译无关，
 * 属于帮助/引导功能，由 Modpack Helper 的 {@code ChatGuideFilter} 处理。
 * 本类只保留一条<b>必须知道翻译状态</b>的判断：译文生效时，
 * 「Setup Tutorial」这条链接交给词表翻译，不该在这里直接丢掉。
 *
 * <h3>优先级</h3>
 * {@link EventPriority#HIGHEST}：{@link ErrorChatHandler} 要在 NORMAL 里读
 * {@code ERROR: {json}} 那段原始 JSON。那个 JSON 在 {@code ERROR: } 之后，
 * 这里只把前面的固定前缀换成中文，两者互不影响。
 *
 * <h3>双语回复（{@code |||}）</h3>
 * 自定义提示词要求模型回 {@code [FACE] 中文 ||| English}：前半段给聊天栏看，
 * 后半段给 TTS 念。Verity 自己不分——它把<b>同一个</b>字符串既播成语音、
 * 又发进聊天栏，于是玩家会看到一句中文后面跟着 {@code |||} 和一段英文。
 * 这里负责把显示侧收拾干净：只留前半段、剥掉残留的 {@code [tag]}。
 * <p>{@link #splitBilingual} 的注释里写清楚了为什么<b>读</b>的那一半修不了。
 */
@Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT)
public class ChatFilter {

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onClientChatReceived(ClientChatReceivedEvent event) {
        Component message = event.getMessage();
        if (message == null) return;

        String text = message.getString();

        // 双语截断排在翻译<b>之前</b>：它改的是"这句话该显示成什么样"，
        // 与"这句话要不要换成中文"是两件事。顺序反了的话，后半段英文会先
        // 被当成正文送去查词表（查不到，无害），但万一哪天词表里出现了
        // 带 ||| 的整句，截断就永远轮不到了。
        //
        // 这一条<b>不</b>看 isUserEnabled()：关掉中文翻译时聊天栏回到 Verity
        // 原文，但"把 ||| 后面那半段英文塞进聊天栏"从来就不是玩家想要的原文。
        // 它只在消息<b>确实</b>带分隔符时才动手，其余消息一个字节都不碰。
        //
        // 为什么不用 event 的 chat type 去排除 actionbar：1.20.1 的
        // ClientChatReceivedEvent 只暴露 message / boundChatType / sender / isSystem()，
        // actionbar 与聊天共用同一个事件，分流信息在<b>包里</b>（ClientboundSystemChatPacket
        // 的 overlay 标志），事件拿不到。而 isSystem() 只判断 sender 是否等于
        // Util.NIL_UUID，区分不出两者。所以这里按"消息自己有没有 |||"判断——
        // 无论如何都是一条模型回复才会带的标记，比猜 chat type 可靠。
        String display = splitBilingual(text);
        if (!display.equals(text)) {
            event.setMessage(styled(display, message));
            // 截断之后继续往下走，这里<b>不能</b> return。
            // Verity 的 "ERROR: {json}" 报错也走这个事件，
            // 提前 return 会让排在 NORMAL 的 ErrorChatHandler 收不到，
            // 「余额不足」「Key 无效」「记忆文件坏了」这几条提示会全部失效。
            // 后面的流程按新的文本重新取一次，与截断后的内容保持一致。
            message = event.getMessage();
            text = display;
        }

        // 玩家在 VerityPlus 配置界面里关掉了聊天翻译：整条链路不碰，
        // 连下面那条「没有译文时丢掉 Setup Tutorial」也一并跳过——
        // 那条判断的存在意义是「译文没生效」，而现在是我们主动要求不翻
        if (!ChatTranslator.isUserEnabled()) return;

        // 首次生成时 Verity 会紧跟教程推销发一条可点击的 "Setup Tutorial"（链接）。
        // 推销那句与 AI 报错链接由 Modpack Helper 拦掉；这里只剩翻译链路：
        // 只有译文<b>没</b>生效时才需要把这条链接也丢掉，否则词表里
        // 「设置教程」本来就是用来替换它的。
        if (!ChatTranslator.isEnabled() && text.contains("Setup Tutorial")) {
            event.setCanceled(true);
            return;
        }

        // 只替换 Verity 的消息；其它来源原样放过
        if (!ChatTranslator.isVerity(text)) return;

        String chinese = ChatTranslator.translate(text);
        if (!chinese.equals(text)) {
            event.setMessage(styled(chinese, message));
            return;
        }

        // 整句没命中：消息可能是「样式片段 + 正文」拼起来的（<Verity> 名字带颜色），
        // 这时只换最后一段正文，前面的名字与颜色原样保留
        Component body = replaceBody(message);
        if (body != message) event.setMessage(body);
    }

    /**
     * 把译文包成组件，并沿用原消息的样式。
     * <p>{@code Local AI: ...} 那条是 {@code ChatFormatting.GRAY} 发的，换字时如果丢掉样式
     * 就会变成默认白色，看起来和别的消息不一样。
     * <p>颜色有三个来源，按可靠程度依次尝试：
     * <ol>
     *   <li>消息自己的样式（{@code withStyle(GRAY)} 那种）；</li>
     *   <li>文本开头的颜色码（Verity 有几句把 {@code §4} 直接写在字符串里）；</li>
     *   <li>第一个子组件带颜色的。</li>
     * </ol>
     */
    private static Component styled(String chinese, Component original) {
        var style = original.getStyle();

        if (style.getColor() == null) {
            String raw = original.getString();
            // 只认紧跟开头的那一个颜色码；别处出现的不算，免得把正文里的颜色当整条的颜色
            if (raw.length() >= 2 && raw.charAt(0) == '\u00a7') {
                ChatFormatting format = ChatFormatting.getByCode(raw.charAt(1));
                if (format != null) style = style.withColor(format);
            }
        }

        if (style.getColor() == null) {
            for (Component child : original.getSiblings()) {
                var childColor = child.getStyle().getColor();
                if (childColor != null) {
                    style = style.withColor(childColor);
                    break;
                }
            }
        }

        return Component.literal(chinese).setStyle(style);
    }

    /**
     * 只替换最后一段正文。
     * <p>例：{@code §6<Verity> §fWhere were you...?} 前半段是带颜色的名字，
     * 后半段才是句子；句子本身在词表里。
     */
    private static Component replaceBody(Component message) {
        var children = message.getSiblings();
        if (children.isEmpty()) return message;

        Component last = children.get(children.size() - 1);
        String body = last.getString();
        String chinese = ChatTranslator.translate(body);
        if (chinese.equals(body)) return message;

        MutableComponent head = Component.empty().setStyle(message.getStyle());
        for (int i = 0; i < children.size() - 1; i++) head.append(children.get(i));
        head.append(Component.literal(chinese).setStyle(last.getStyle()));
        return head;
    }

    // ============================================================
    // 双语回复：只留前半段
    // ============================================================

    /**
     * 声音标签：{@code [sound:minecraft:entity.witch.ambient]}。
     * <p>与 {@code AiAPI.SOUND_TAG} 等价——但那段代码在服务端、
     * 我们碰不到，所以这边得有一份自己的。
     */
    private static final java.util.regex.Pattern SOUND_TAG =
            java.util.regex.Pattern.compile("\\[sound:\\s*[^\\]]*]",
                    java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * 表情标签：{@code [neutral]}、{@code [SMILE]}。
     * <p>和原版 {@code AiAPI.EXPRESSION_TAG} 有一处不同：那边只认
     * {@code VerityEntity.VALID_VARIANTS} 里登记过的名字，这里认得宽一些。
     * <p>宽一点是<b>有意的</b>：模型偶尔会写一个不存在表情名（{@code [angry]}），
     * 原版不会执行它，于是玩家就会在聊天栏里看到这个方括号。宁可多剥掉一个
     * 玩家看不懂的标记，也不要让它露在聊天栏里。
     * <p>代价是：模型在正文里写一个中括号英文词会被吃掉。提示词明确要求
     * 「不要 markdown、不要列表、不要方括号」，所以这个代价可以接受。
     */
    private static final java.util.regex.Pattern FACE_TAG =
            java.util.regex.Pattern.compile("\\[[A-Za-z_]+]");

    /**
     * 连续空白。提示词要求「不要换行」，但模型偶尔照写，压平了再显示。
     * <p>只管这一小段，不去动整条消息里的其他空白。
     */
    private static final java.util.regex.Pattern WHITESPACE =
            java.util.regex.Pattern.compile("\\s+");

    /**
     * 把带 {@code |||} 的回复截成只剩前半段，并剥掉其中的表情与声音标签。
     *
     * <h3>为什么是<b>读</b>侧的事</h3>
     * Verity 的 {@code AiManager.queryAI} 把一个字符串既发给 TTS
     * （{@code PlayTtsPayload}）、又发进聊天栏，两者是同一个值。
     * 这里能改的只有聊天栏那一份，<b>TTS 念的仍然是整句</b>。
     * 那个包由 Verity 自己的 {@code PlayTtsPayload.handle} 处理，
     * Forge 没有任何客户端事件能看到它，本模组也拿不到它的解包逻辑——
     * 详见 {@link PromptOverride} 顶部关于「为什么只做到这一步」的说明。
     * <p>换句话说：这个方法的目的是<b>不要在聊天栏里露出英文</b>，
     * 不是修好语音。
     *
     * <h3>三种输入</h3>
     * <ol>
     *   <li>没有 {@code |||}：原样返回，一个字符都不改；</li>
     *   <li>有 {@code |||}：取前半段，剥标签、压平空白；</li>
     *   <li>有 {@code |||} 但前半段被剥空了：返回 {@code ...}。
     *       聊天栏宁可显示一个省略号，也不要留一条只剩标签的怪消息。</li>
     * </ol>
     *
     * @param text 消息的纯文本
     * @return 该显示到聊天栏的文本
     */
    static String splitBilingual(String text) {
        if (text == null || text.isEmpty()) return text;
        int cut = text.indexOf(PromptOverride.SEPARATOR);
        if (cut < 0) return text;

        String display = text.substring(0, cut);
        display = SOUND_TAG.matcher(display).replaceAll("");
        display = FACE_TAG.matcher(display).replaceAll("");
        display = WHITESPACE.matcher(display).replaceAll(" ").strip();
        return display.isEmpty() ? "..." : display;
    }
}
