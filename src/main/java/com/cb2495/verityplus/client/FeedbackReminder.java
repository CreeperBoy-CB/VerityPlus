package com.cb2495.verityplus.client;

import com.cb2495.verityplus.config.ModConfig;
import com.cb2495.verityplus.util.Log;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

/**
 * Verity 报错之后，往聊天栏补一条「出了这事该去哪说」。
 *
 * <h3>为什么挂在报错上</h3>
 * 报错的当下是玩家<b>最可能真的去反馈</b>的时刻，而且他手里正好有一份
 * 具体的、值得贴出去的东西。早先还做过一条按游玩时长定时提醒的路径，
 * 那个和「刚出了问题」没有因果关系，已经整条删掉了。
 *
 * <h3>装了 Modpack Helper 时换一套文案</h3>
 * 装了的话玩家大概率来自整合包，有交流群可用，所以先给群、再给 issue：
 * <pre>
 * 遇到问题？进入 QQ 交流群@群主/管理 询问
 * 也可以[点击此处]前往作者仓库提交 issue！
 * </pre>
 * 没装就只给 issue 那一行。群号不写死——它的正常获取途径就只在粉丝群里。
 *
 * <p><b>那个链接不依赖 Modpack Helper</b>：用的是原版 {@code OPEN_URL}
 * （见 {@link ChatLinks#openUrl}），所以只装 Verity + VerityPlus 的玩家也点得动。
 * Modpack Helper 只决定<b>多不多第一行群号</b>。
 *
 * <h3>为什么要防刷屏</h3>
 * 每一条报错都会走到这里，而连不上网、Key 过期这类问题会<b>连续报很多次</b>
 * （玩家每说一句报一次）。这里按 tick 记一个 30 秒的冷却，
 * 避免两行提示把聊天记录顶掉。
 *
 * <h3>为什么要延迟几 tick 再发</h3>
 * 报错本身的提示要等 2 tick 才发（{@link ErrorChatHandler} 的队列），
 * 这里排在它<b>后面</b>，玩家先看到原因、再看到去哪反馈。
 */
public final class FeedbackReminder {

    private FeedbackReminder() {}

    /** 各类问题统一去这里提交。 */
    private static final String ISSUES_URL = "https://github.com/CreeperBoy-CB/VerityPlus/issues";

    /** 两次提示之间至少隔 30 秒（600 tick）。 */
    private static final int COOLDOWN_TICKS = 30 * 20;

    /** 剩余冷却。 */
    private static int cooldown = 0;

    /** 排队中的提示还要等几个 tick；0 表示没有。 */
    private static int pendingTicks = 0;

    /**
     * 收到一条 Verity 的 AI 报错、并且已经由 {@link ErrorChatHandler} 处理完之后调用。
     *
     * <p><b>受两个开关管辖</b>：{@code AnalyzeErrors} 是总开关（关掉等于本模组不再对报错插嘴），
     * {@code ShowFeedbackReminder} 只关这一条。两者都开才发。
     * <p>这里自己再判一次总开关，而不是只靠 {@link ErrorChatHandler} 那边的提前 return：
     * 调用点以后可能增加，把判断写在「真正要发」的这一层才不会漏。
     *
     * @param delayTicks 延迟多少 tick 再发；报错本身要等 2 tick，
     *                   这里排在它<b>后面</b>
     */
    public static void showAfterError(int delayTicks) {
        if (!enabled()) return;
        if (cooldown > 0) return;
        cooldown = COOLDOWN_TICKS;
        pendingTicks = delayTicks;
    }

    /**
     * 没有认出来的报错：这条反馈提示<b>本身就是</b>这次的全部提示，
     * 所以立即发，不等 {@link ErrorChatHandler} 那个 2 tick 的队列
     * （那里这次什么都没排）。
     * <p>冷却照旧，避免连不上的时候每句报错都刷两行。
     */
    public static void showNow() {
        if (!enabled()) return;
        if (cooldown > 0) return;
        cooldown = COOLDOWN_TICKS;
        deliver();
    }

    /** 总开关与这一条自己的开关都开着才发。 */
    private static boolean enabled() {
        return ModConfig.isAnalyzeErrors() && ModConfig.isShowFeedbackReminder();
    }

    /**
     * 冷却与排队的推进，由 {@link ErrorChatHandler} 每 tick 调用一次。
     * <p>放在 tick 里而不是 {@code Minecraft.getInstance().execute()}：
     * 后者当帧就执行，排不到报错提示后面去。
     */
    public static void tick() {
        if (cooldown > 0) cooldown--;
        if (pendingTicks <= 0) return;
        if (--pendingTicks > 0) return;
        deliver();
    }

    private static void deliver() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        // 第一行只在装了 Modpack Helper 时发：群号是整合包玩家的交流渠道，
        // 单装本模组的玩家没有那个群可去
        if (ModpackHelperBridge.isAvailable()) {
            Component first = Component.literal("[VerityPlus] ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal("遇到问题？").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal("进入 QQ 交流群").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal("@群主/管理").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(" 询问").withStyle(ChatFormatting.WHITE));
            player.displayClientMessage(first, false);

            Component second = Component.literal("[VerityPlus] ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal("也可以").withStyle(ChatFormatting.WHITE))
                    .append(issueLink())
                    .append(Component.literal("前往作者仓库提交 issue！").withStyle(ChatFormatting.WHITE));
            player.displayClientMessage(second, false);
        } else {
            Component line = Component.literal("[VerityPlus] ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal("遇到问题？").withStyle(ChatFormatting.WHITE))
                    .append(issueLink())
                    .append(Component.literal("前往作者仓库提交 issue！").withStyle(ChatFormatting.WHITE));
            player.displayClientMessage(line, false);
        }

        Log.debug("已发送报错后的反馈入口");
    }

    /**
     * 那个「[点击此处]」。
     * <p>走原版 {@code OPEN_URL}：自带协议校验与确认框，并且尊重玩家的
     * 「聊天栏链接」开关。早先反射调 Modpack Helper 的实现，没装那个模组时
     * 会退化成一段不可点的文字——报错提示里最想让人点的东西反而不见了。
     */
    private static Component issueLink() {
        return ChatLinks.openUrl("[点击此处]", ISSUES_URL, "点击进入 GitHub 提交 issue");
    }
}
