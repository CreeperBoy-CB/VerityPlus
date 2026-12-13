package com.cb2495.verityplus.client;

import com.cb2495.verityplus.VerityPlus;
import com.cb2495.verityplus.config.GameState;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 在线计时：算玩家这一场「真的在存档里玩」玩了多久，够了就发放一次有效启动。
 *
 * <h3>完全在后台</h3>
 * 这个类<b>不显示任何东西</b>：没有 HUD、没有聊天栏提示、没有界面。
 * 玩家在游戏里看不到它的存在，唯一可见的结果是状态文件里 {@code launches}
 * 涨了一。日志里也只在 {@code grantLaunch()} 那一处打一行。
 *
 * <h3>为什么挂在渲染事件上，而不是客户端 tick</h3>
 * <p>{@code Minecraft.runTick} 里 tick 那一整段（{@code if (p_91384_) {... this.tick(); }}）
 * <b>完全不受暂停影响</b>，所以 {@code ClientTickEvent} 在暂停界面里照样每秒发 20 次，
 * 拿它计时分不出「在玩」和「在暂停」。真正的暂停判定发生在同一帧更靠后的位置：
 * <pre>
 * boolean flag1 = hasSingleplayerServer() &amp;&amp; (screen 是暂停界面 || overlay 是暂停界面) &amp;&amp; !server.isPublished();
 * if (pause != flag1) { ... pause = flag1; }
 * </pre>
 * 也就是说 {@code mc.isPaused()} 反映的是<b>上一帧</b>的状态。而
 * {@code RenderTickEvent} 发在这一帧的 {@code gameRenderer.render()} 之前，
 * 正是「刚刚画出来那一帧」的时刻——玩家一按 Esc，下一帧起这里就不再累计。
 *
 * <h3>计时口径</h3>
 * 只有同时满足下面三条才累计：
 * <ul>
 *   <li>{@code mc.level != null} —— 在存档里（单人或服务器）；</li>
 *   <li>{@code mc.player != null} —— 没在卸载存档；</li>
 *   <li>{@code !mc.isPaused()} —— 没按 Esc。</li>
 * </ul>
 * <b>打开背包、箱子、菜单都继续算</b>：那是「在处理事情」，不是暂停，
 * 而且玩家很可能正拿着物品栏界面在看配方。
 *
 * <p>主菜单、开场动画、世界加载都不在存档里，自然不累计。
 * 唯一会误算的是「按 Esc 打开菜单再挂机」，但那与「暂停游戏」在 Minecraft 里是同一件事。
 *
 * <h3>为什么用墙钟而不是数帧</h3>
 * 帧率可以从 30 到 300 不等，数帧出来的「一分钟」完全没法比。
 * 这里取相邻两帧的 {@code System.nanoTime()} 之差，并把单帧上限压到
 * {@link #MAX_FRAME_NANOS}：切出游戏、最小化窗口、卡顿读条都会让这一帧长得离谱，
 * 不压的话「在后台挂了一夜回来」会被算进一分钟里。
 */
@Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT)
public final class PlaytimeTimer {

    private PlaytimeTimer() {}

    /** 累计多少毫秒算一次有效启动。 */
    public static final long THRESHOLD_MILLIS = 60_000L;

    /**
     * 单帧最多计入多少。
     * <p>必须大于角色卡的 50 毫秒（20 tick/秒）——用 250 会是一个陷阱：
     * 那一帧其实是 4 个 tick 的时长，被削成 250 就只算一半，
     * 于是「游戏正常跑但掉到 4 FPS」会被当成玩家挂机。
     * 取 1 秒：正常最低的 1 FPS 也算数，只有切出窗口、读条、系统卡死这种
     * 真正的「不在一帧之内」才被削掉。
     */
    private static final long MAX_FRAME_NANOS = 1_000_000_000L;

    /** 本次进程累计的在线毫秒数。 */
    private static volatile long sessionMillis = 0L;

    /** 上一帧的时间戳；0 表示还没开始，本帧只用来记起点。 */
    private static long lastFrameNanos = 0L;

    /**
     * 每帧调用一次。
     * <p>{@code phase} 取 START：{@code Minecraft} 在这一帧渲染<b>之前</b>
     * 触发 START，此时 {@code isPaused()} 已经是玩家看到的那一帧的状态。
     */
    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        long now = System.nanoTime();
        long previous = lastFrameNanos;
        lastFrameNanos = now;

        // 第一帧没有参照，只记起点
        if (previous == 0L) return;
        if (!isPlaying()) return;

        long delta = now - previous;
        // 时钟回拨或负数：丢掉这一帧，不要减
        if (delta <= 0L) return;
        if (delta > MAX_FRAME_NANOS) delta = MAX_FRAME_NANOS;

        long total = sessionMillis + delta / 1_000_000L;
        sessionMillis = total;

        // 满一分钟就发放。GameState 那边有闸门，保证一场游戏只加一次；
        // 这里不再重复判断，免得多一处状态要维护。
        // 没到点就别调：那一行日志会跟着每次写盘刷出来。
        if (total >= THRESHOLD_MILLIS) {
            // 真正加到一之后才检查里程碑：
            // 早先在 tick 里「扫到空就锁死」的写法漏掉了计时达标的这一刻
            if (GameState.grantLaunch() > 0) {
                LaunchMilestone.onLaunchesChanged();
            }
        }
    }

    /** 玩家现在是不是「在存档里、没暂停」。 */
    private static boolean isPlaying() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        LocalPlayer player = mc.player;
        if (player == null) return false;
        if (mc.isPaused()) return false;
        // 单人存档按 Esc 是暂停；多人服务器上 isPaused() 恒为 false，
        // 那时候躲到菜单里服务器仍在跑，算在线也说得过去
        return true;
    }

}
