package com.cb2495.verityplus.client;

import com.cb2495.verityplus.screen.SponsorScreen;
import com.cb2495.verityplus.util.Log;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/**
 * 聊天栏里的可点文字。
 *
 * <h3>为什么不用 {@code ClickEvent.Action.RUN_COMMAND}</h3>
 * 这条路本机走过一次、失败了：点 {@code [点击此处]} 之后聊天栏回
 * <b>「未知或不完整的命令」</b>。整条链路是：
 * <pre>
 * 点击 → Screen.handleComponentClicked
 *      → connection.sendUnsignedCommand("vc sponsor")
 *      → ClientPacketListener.sendCommand
 *      → ClientCommandHandler.runCommand("vc sponsor")
 *      → commandDispatcher.execute(new StringReader(...), clientSource)
 * </pre>
 * 最后一步是 Brigadier 的 <b>execute</b>，不是「找命令」。
 * {@code /vc} 下面挂着 {@code cs} / {@code help} / {@code verity …} 这些子命令节点，
 * 而 {@code vc} 节点本身<b>没有 executes</b>，于是抛 {@code CommandSyntaxException}，
 * 玩家看到的就是那句「未知或不完整的命令」。
 *
 * <p>换成更具体的 {@code /vc sponsor} 同样不保险：同一个根节点下混着
 * 只有客户端才有的子命令，通用写法总有踩中的可能。所以<b>整条指令链路都绕开</b>。
 *
 * <h3>现在只用两种点击类型</h3>
 * <ul>
 *   <li>{@code COPY_TO_CLIPBOARD} —— 只调 {@code keyboardHandler.setClipboard}，
 *       不经过任何命令解析，是 {@code handleComponentClicked} 里最不可能出岔子的一条；</li>
 *   <li>{@code OPEN_URL} —— 原版自己的实现，会先弹确认框，玩家能把聊天栏链接关掉。</li>
 * </ul>
 * 两者都不需要服务端、不需要命令树、不需要 {@code mc.player}。
 */
public final class ChatLinks {

    private ChatLinks() {}

    /**
     * 赞助入口要填进聊天框的指令。
     * <p>{@code SUGGEST_COMMAND} 的 {@code value} <b>必须带斜杠</b>：
     * 它被原样塞进输入框，玩家按回车时 {@code ChatScreen.handleChatInput}
     * 会检查 {@code startsWith("/")} 来决定走指令还是走聊天。
     */
    public static final String SPONSOR_COMMAND = "/vc sponsor";

    /**
     * 一段青色可点文字，点击后把 {@link #SPONSOR_COMMAND} <b>填进聊天框</b>，
     * 玩家再按一次回车就打开赞赏码界面。
     *
     * <h3>为什么不能用 {@code RUN_COMMAND}</h3>
     * 试过了，<b>1.20.1 里点击事件打不开任何客户端指令</b>。原因在
     * {@code Screen.handleComponentClicked}：它把 {@code RUN_COMMAND} 交给
     * {@code connection.sendUnsignedCommand(...)}，而那个方法<b>从不经过
     * {@code ClientCommandHandler}</b>——它直接把 {@code ServerboundChatCommandPacket}
     * 发给服务端。服务端没有 {@code /vc}，于是回一句「未知或不完整的命令」。
     *
     * <p>对比一下两条路：
     * <pre>
     * 手动输入/按回车 → ChatScreen.handleChatInput → connection.sendCommand(...)
     *                                            └→ 先 ClientCommandHandler.runCommand(...)  ✓
     * 点击 RUN_COMMAND → connection.sendUnsignedCommand(...)
     *                                            └→ 直接发服务端                      ✗
     * </pre>
     * {@code sendUnsignedCommand} 里没有 Forge 插入的那次客户端指令尝试，
     * 这就是「手动输能用、点击不能用」的全部原因。
     *
     * <h3>为什么 {@code SUGGEST_COMMAND} 可以</h3>
     * 它只调 {@code insertText(值, true)}，把文字填进聊天框，<b>不执行任何东西</b>。
     * 真正执行发生在玩家按回车那一刻，走的是 {@code handleChatInput}——上面那条带
     * {@code ClientCommandHandler} 的路。多按一次回车换来的是<b>一定能用</b>，
     * 而且和模组里其它蓝字（{@code /vc help} 那种「点击填入命令」）行为一致。
     *
     * @param text  显示的文本
     * @param hover 悬停说明
     */
    public static MutableComponent suggestSponsorCommand(String text, String hover) {
        return Component.literal(text).withStyle(ChatFormatting.AQUA)
                .withStyle(style -> style
                        .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, SPONSOR_COMMAND))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                Component.literal(hover).withStyle(ChatFormatting.GRAY))));
    }

    /**
     * 一段青色可点文字，点击后由原版打开这个网址。
     *
     * <h3>为什么用原版的 {@code OPEN_URL}</h3>
     * 原版 {@code Screen.handleComponentClicked} 里这条路已经把事情办全了：
     * <ul>
     *   <li>尊重玩家的「聊天栏链接」总开关（{@code options.chatLinks}），关掉就什么都不做；</li>
     *   <li>按白名单校验协议（http/https），非法地址只写日志、不弹任何东西；</li>
     *   <li>「链接确认」选项开着时（默认开）先弹 {@code ConfirmLinkScreen}，
     *       确认之后才交给系统浏览器。</li>
     * </ul>
     *
     * <p>所以<b>不需要</b>额外依赖 Modpack Helper：那层反射拿不到时会退化成一段
     * 不可点的文字，而这条提示对只装 Verity + VerityPlus 的玩家也应该能点。
     *
     * @param text  显示的文本
     * @param url   要打开的地址（必须带 http/https 协议）
     * @param hover 悬停说明
     */
    public static MutableComponent openUrl(String text, String url, String hover) {
        return Component.literal(text).withStyle(ChatFormatting.AQUA)
                .withStyle(style -> style
                        .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                Component.literal(hover).withStyle(ChatFormatting.GRAY))));
    }

    /** 打开赞赏码界面；主界面与引导结束页走的是这里，不经过聊天栏。 */
    public static void openSponsor() {
        // 这行日志是「到底执行到了没有」的唯一直接证据：
        // 点击后日志里有它 → 指令链路通了；没有 → 根本没走到这一步
        Log.info("[ChatLinks] SPONSOR_OPENED");
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new SponsorScreen(mc.screen));
    }
}
