package com.cb2495.verityplus.client;

import com.cb2495.verityplus.VerityPlus;
import com.cb2495.verityplus.config.GameState;
import com.cb2495.verityplus.config.ModConfig;
import com.cb2495.verityplus.util.Lang;
import com.cb2495.verityplus.util.Log;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 有效启动次数达到 5 / 10 / 20 / 100 / 500 时，在聊天栏说一句。
 *
 * <h3>什么时候能发</h3>
 * 计数是在<b>存档里</b>涨起来的（{@code PlaytimeTimer} 计满一分钟才加一），
 * 那时聊天栏一定在，所以不需要挑时机。但有两个例外要等：
 * <ul>
 *   <li>玩家把 {@code launches} <b>手改大</b>了，下次启动就达标——那时主界面还没有聊天栏；</li>
 *   <li>老文件升级上来，里程碑状态刚补写。</li>
 * </ul>
 * 所以这里不是「发放那一刻发一次」就够了，而是每 tick 看一眼有没有欠着的，
 * 有了且 {@code mc.player != null} 才发。发出去之后再记账，
 * 保证「没发成」的不丢、「发成了」的不重。
 *
 * <h3>为什么记账，而不是按「当前次数 ≥ 5」判断</h3>
 * 后者会让玩家<b>每次启动</b>都被同一句「你已经启动了 5 次」糊一脸。
 * 这里只记「说过哪些」，见 {@link GameState#pendingMilestones()}。
 *
 * <h3>为什么受 ShowSponsor 开关管辖</h3>
 * 这几句话的实质是赞助与 Star 邀请，和结束页那行赞助邀请是同一类东西。
 * 玩家关掉「显示赞助入口」就是不想被打扰，这里跟着一起闭嘴。
 * 判断放在<b>发送层</b>而不是记账层：关掉很久再打开时里程碑仍然完好，只是迟一点说。
 *
 * <h3>一处必须绕开的坑：点击里不能跑指令</h3>
 * 第一版把 {@code [点击此处]} 做成 {@code RUN_COMMAND} + 客户端指令，
 * 实测点下去聊天栏回「未知或不完整的命令」。原因和替代方案见 {@link ChatLinks} 的类注释。
 * 现在这一行里：
 * <ul>
 *   <li>{@code [点击此处]}（赞助）—— 点击<b>复制赞赏码的资源路径</b>；</li>
 *   <li>{@code [作者的Github仓库]} —— 点击原版 {@code OPEN_URL}，会先弹确认。</li>
 * </ul>
 * 两者都不经过命令链路，也不需要服务端配合，而且都不依赖 Modpack Helper。
 */
@Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT)
public final class LaunchMilestone {

    private LaunchMilestone() {}

    /** 作者仓库的地址，与结束页那一行用的是同一个。 */
    private static final String REPO_URL = "https://github.com/CreeperBoy-CB/VerityPlus";

    /**
     * 待播报的那一条；{@code 0} 表示没有。
     * <p>只存一个而不是一个队列：正常游玩时 {@code launches} 一次只加一，
     * 一次跨到一个里程碑；手改文件跳级的情况在 tick 里按顺序慢慢补即可。
     */
    private static int pending = 0;

    /**
     * 有效启动加了一之后立刻调一次。
     *
     * <h3>为什么由这里来触发，而不是每 tick 扫</h3>
     * 早先的实现是每 tick 扫一次「有没有欠账」，扫到空就把标志置成
     * {@code settled = true} 再也不看——结果<b>启动那一刻</b>计数还没涨，
     * 扫到空就锁死，之后真的涨到 10 也不弹了。
     * 改成「加完立刻看一眼」之后，判断发生在<b>计数刚变化的那一刻</b>，
     * 不存在「提前判空」的问题。
     *
     * <p><b>这里不直接发消息</b>：本方法可能在服务端线程被调用（见
     * {@code PlaytimeTimer}），而 {@code displayClientMessage} 要走渲染线程。
     * 所以只记下「该说第几档」，真正发送留给下一 tick 的 {@link #onClientTick}。
     */
    public static void onLaunchesChanged() {
        // 已经排着一条时先不覆盖：让它发完再说（正常也不会撞上）
        if (pending != 0) return;
        List<Integer> due = GameState.pendingMilestones();
        if (due.isEmpty()) return;
        pending = due.get(0);
        Log.info("[Playtime] MILESTONE_QUEUED | MARK=" + pending + " | LAUNCHES=" + GameState.launches());
    }

    /**
     * 把排着的那一条发出去。
     *
     * <p>两个入口合到这一个出口：{@link #onLaunchesChanged()} 排进来的，
     * 以及<b>启动时就已经达标</b>的（玩家手改 {@code launches} 后下次进游戏）。
     * 后者没有「刚加一」这个触发点，只能靠 tick 兜底，所以这里每 tick 也要
     * 主动查一次——但<b>查不到就什么都不记</b>，不像早先那样把标志锁死。
     */
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        if (pending == 0) {
            // 兜底：手改过 launches、或本次进程内还没触发过 onLaunchesChanged
            List<Integer> due = GameState.pendingMilestones();
            if (due.isEmpty()) return;
            pending = due.get(0);
        }

        // 关掉「显示赞助入口」时整条线都不出声；pending 留着，打开之后还能补
        if (!ModConfig.isShowSponsor()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;   // 屏幕上还没有聊天栏，等一等

        int mark = pending;
        pending = 0;
        player.displayClientMessage(line(mark), false);
        GameState.markMilestonesSeen(List.of(mark));
        Log.info("[Playtime] MILESTONE_SHOWN | MARK=" + mark + " | LAUNCHES=" + GameState.launches());
    }

    /**
     * 组装一行提示。
     *
     * <h3>为什么要拆成「文字段 + 两个可点段」再拼</h3>
     * 译文里用 {@code %1$s} 放次数、{@code %2$s} 放赞助入口、{@code %3$s} 放仓库链接，
     * 由 {@code Component.translatable} 去展开。可点组件作为参数传进去，
     * 样式和点击事件都会原样保留——不同语言把链接放在句中的哪个位置都没关系。
     *
     * <h3>缺译文时</h3>
     * {@code Component.translatable} 找不到译文只会回键名，写在里面的 {@code %s} 不会展开、
     * 参数整个丢掉。所以先探一下，缺了就退成「次数 + 两个链接」，至少还能用。
     */
    private static Component line(int mark) {
        MutableComponent prefix = Component.literal("[VerityPlus] ")
                .withStyle(mark >= 500 ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.YELLOW);

        Component sponsor = sponsorLink();
        Component repo = repoLink();

        String key = switch (mark) {
            case 100 -> "milestone.100";
            case 500 -> "milestone.500";
            default -> "milestone.small";
        };

        if (Lang.missing(key)) {
            return prefix.append(Component.literal("Launches: " + mark + "  ").withStyle(ChatFormatting.WHITE))
                    .append(sponsor)
                    .append(Component.literal("  ").withStyle(ChatFormatting.WHITE))
                    .append(repo);
        }

        MutableComponent body = Component.translatable(Lang.PREFIX + key,
                String.valueOf(mark), sponsor, repo);
        return prefix.append(body.withStyle(ChatFormatting.WHITE));
    }

    /**
     * 赞助入口：可点，把 {@code /vc sponsor} <b>填进聊天框</b>，玩家按回车打开赞赏码。
     * <p>不是点一下就执行——1.20.1 的 {@code RUN_COMMAND} 点击事件不走客户端指令处理，
     * 详见 {@link ChatLinks#suggestSponsorCommand}。
     */
    private static Component sponsorLink() {
        String text = Lang.textOrArgs("milestone.sponsor_link");
        String hover = Lang.textOrArgs("milestone.sponsor_hover");
        return ChatLinks.suggestSponsorCommand(text, hover);
    }

    /**
     * 仓库入口：可点，由原版 {@code OPEN_URL} 打开。
     * <p>走原版而不是反射 Modpack Helper：那个实现拿不到时会退化成一段
     * 不可点的文字，而这条提示对只装 Verity + VerityPlus 的玩家也应该能点。
     * 原版这条分支自带协议校验、确认框，并尊重玩家的「聊天栏链接」开关。
     */
    private static Component repoLink() {
        String text = Lang.textOrArgs("milestone.repo_link");
        String hover = Lang.textOrArgs("milestone.repo_hover");
        return ChatLinks.openUrl(text, REPO_URL, hover);
    }
}
