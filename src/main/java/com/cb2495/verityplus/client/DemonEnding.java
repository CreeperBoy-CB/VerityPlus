package com.cb2495.verityplus.client;

import com.cb2495.verityplus.VerityPlus;
import com.cb2495.verityplus.config.ModConfig;
import com.cb2495.verityplus.config.VerityPlusWorldData;
import com.cb2495.verityplus.util.Lang;
import com.cb2495.verityplus.util.Log;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import varmite.verity.entity.demon.VerityDemonEntity;

/**
 * demon 消失后 10 tick，在聊天栏说一句「Verity 原版内容到此为止」。
 *
 * <h3>demon 有多少种「没了」的方式</h3>
 * 这一条比看上去麻烦，实际的代码里 demon 离开有<b>三条</b>路，而且都会走到
 * {@link #onDemonDead(LivingDeathEvent)}：
 * <ol>
 *   <li><b>被 {@code transform_to_normal} 收回</b> —— LLM 的工具方法，内部是
 *       {@code demon.discard()}。{@code discard()} 等价于
 *       {@code remove(RemovalReason.KILLED)}，所以<b>会</b>触发
 *       {@code LivingDeathEvent}，Verity 自己那句「The darkness... it's gone. Thank you.」
 *       就是从这里出来的；</li>
 *   <li><b>被玩家真的打死</b> —— 走同一条 {@code LivingDeathEvent}；</li>
 *   <li><b>区块卸载 / 维度切换</b> —— 不触发死亡事件，只能靠
 *       {@link #onLevelUnload(LevelEvent.Unload)} 兜底。</li>
 * </ol>
 * 前两条是「剧情意义上的结束」，第三条只是玩家走开了，<b>不该</b>报「内容到此为止」。
 *
 * <h3>为什么延迟 10 tick 而不是立刻发</h3>
 * Verity 在 {@code LivingDeathEvent} 里会同步往聊天栏推一句
 * 「The darkness... it's gone. Thank you.」。同一 tick 再推一句「内容到此为止」，
 * 两行会挤在一起、看不出先后。等 10 tick（半秒）正好让那句表情话先落地，
 * 这一句再接在后面，读起来像收尾。<b>延迟是玩家可感知的，这是刻意的。</b>
 *
 * <h3>为什么要记账，且记账记在存档里</h3>
 * 一个存档里 demon 本来只会自然触发一次，但 {@code transform_to_normal} 是 LLM
 * 随时能调的，玩家把 demon 重新放出来再收回去也能再来一遍。所以「说过没有」
 * 必须记下来，否则同一场 demon 会被打断好几次。
 *
 * <p><b>记在本存档，而不是全局状态文件。</b> 第一版记在
 * {@code .cache/verity_plus/game_state} 的 {@code demon_ending=1}，那是
 * <b>跨存档、跨进程</b>的——在一个存档里看过一次，换个存档也不再提示。
 * 实测（2026-12-13）就撞上了：同一个存档里反复测 demon，第二次起聊天栏
 * 什么都不发，而玩家眼里那明明是「新的一场 demon」。
 * <p>现在改用 {@link VerityPlusWorldData}，它是标准的 {@code SavedData}，
 * 存在存档目录的 {@code data/verityplus_world.dat} 里：
 * <ul>
 *   <li>同一个存档里只提示一次，不会每次都打断玩家；</li>
 *   <li>换个存档就会重新提示，符合「每个世界有自己的剧情进度」；</li>
 *   <li>想把当前存档的提示恢复，删掉那个 {@code .dat} 即可。</li>
 * </ul>
 *
 * <h3>为什么受 ShowSponsor 开关管辖</h3>
 * 和 {@code LaunchMilestone} 完全一致：这一句的实质是赞助与 Star 邀请，
 * 玩家关掉「显示赞助入口」就是不想被打扰。判断放在<b>发送层</b>——
 * 欠着的邀请留在内存里，开关打开之后还能补发。
 */
@Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT)
public final class DemonEnding {

    private DemonEnding() {}

    /** 作者仓库的地址，与里程碑提示用的是同一个。 */
    private static final String REPO_URL = "https://github.com/CreeperBoy-CB/VerityPlus";

    /** 收到 demon 消失之后再等多少 tick 才发。理由见类注释。 */
    private static final int DELAY_TICKS = 10;

    /**
     * 是否有一条欠着的提示要发。
     *
     * <h3>为什么不用「{@code countdown > 0}」兼作「有没有」</h3>
     * 倒计时会一路减到 0，而「0」既是「该发了」也是「还没开始」的合法值，
     * 拿负数当「没有」也不行——{@code --countdown} 减过头就是负数，
     * 正好和哨兵撞上。2026-12-13 的探针复现过这个 bug：
     * 关掉赞助开关时倒计时继续减到 -1，那条邀请被<b>永久吞掉</b>。
     * <p>所以拆成两个字段：这个布尔说「有没有」，{@link #countdown} 只说「还有几 tick」。
     */
    private static boolean pendingEnding = false;

    /**
     * 距离发送还剩多少 tick；只在 {@link #pendingEnding} 为真时有意义。
     * <p>降到 0 及其以下的那一 tick 就该发。
     */
    private static int countdown = 0;

    /**
     * demon 死亡：认定是「剧情结束」，开始 10 tick 倒计时。
     *
     * <p>只认 {@link VerityDemonEntity}，不认别的实体。这个事件是通用的，
     * 挂上去之后每只怪死都会进来一次，所以第一行就得挡掉。
     *
     * <h3>为什么必须排除客户端侧</h3>
     * {@code LivingDeathEvent} <b>两端都会触发</b>：单人存档里同时存在 {@code ServerLevel}
     * 和 {@code ClientLevel} 两份世界，每份都有 demon 实体，两边各发一次。
     * 日志实测（2026-12-13）：
     * <pre>
     * 18:59:03.808 [Server thread] DEMON_GONE | QUEUED_IN=10t
     * 18:59:03.824 [Render thread] DEMON_GONE | QUEUED_IN=10t
     * </pre>
     * 差了 16 毫秒（一个 tick），也就是同一件事被记了两遍。
     * <p>两遍写的是同一组 {@code static} 字段，而这两个线程是<b>并发</b>的——
     * 所以这还是一次实打实的数据竞争：{@code pendingEnding} 和 {@code countdown}
     * 没有同步，第二个线程可能把第一个刚设好的值覆盖掉。
     * <p>判据用 {@code level().isClientSide()}：服务端世界返回 {@code false}，
     * 客户端世界返回 {@code true}。这与 Verity 自己在 {@code onDeath} 里的写法一致。
     *
     * <p>服务端线程会触发它（单人存档里和服务端 tick 同线程）。这里<b>不发消息</b>，
     * 只记倒计时，发送留给 {@link #onClientTick(TickEvent.ClientTickEvent)}——
     * 理由和 {@code LaunchMilestone.onLaunchesChanged()} 一样：
     * {@code displayClientMessage} 要走渲染线程。
     */
    @SubscribeEvent
    public static void onDemonDead(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof VerityDemonEntity)) return;
        // 只认服务端：客户端也会发同一个事件，两边各记一次会让倒计时被重复排队
        if (!(event.getEntity().level() instanceof ServerLevel level)) return;

        // 正常击杀优先记击败；除此和其他 demon 消失一样，只锁定已有路线。
        onDemonGone(level, event.getEntity().getUUID());
    }

    /** 死亡事件和 tick 兜底都会到这里；锁定路线、发布结算结果，但排队播报只做一次。 */
    public static void onDemonGone(ServerLevel level, java.util.UUID demonId) {
        int previousRoute = VerityPlusWorldData.route(level);
        boolean wasLocked = VerityPlusWorldData.routeLocked(level);
        if (!wasLocked) {
            // 没有收到正常死亡事件时，仍未移除的实体不能作为结算依据（例如走开的 demon）。
            for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
                if (entity instanceof varmite.verity.entity.demon.VerityDemonEntity && !entity.isRemoved()) return;
            }
        }
        VerityPlusWorldData.settleDemonDefeat(level, demonId);
        if (VerityPlusWorldData.keepsKarmaOnDefeat(level)) {
            float restored = VerityPlusWorldData.defeatKarmaIfKnown(level);
            Log.info("[Route] DEFEAT_SETTLE | ROUTE=FIGHT | DEFEAT_KARMA=" + (Float.isNaN(restored) ? "UNKNOWN" : restored));
            // 原版先清 demon、再写 Karma，最后才发出结束通知；普通死亡无需到这里再写回。
            if (!wasLocked || previousRoute != VerityPlusWorldData.route(level)) {
                VerityPlusWorldData.restoreKarmaAfterVanished(level);
            }
        }

        // 本存档已经说过就别再排了。判断放在服务端，用的是存档里的数据
        if (!VerityPlusWorldData.shouldShowEnding(level)) return;
        Log.info("[DemonEnding] DEMON_GONE | QUEUED_IN=" + DELAY_TICKS + "t");
        pendingEnding = true;
        countdown = DELAY_TICKS;
    }

    /**
     * 存档卸载：<b>只</b>清掉倒计时，不推断「剧情结束」。
     * <p>区块卸载、切换维度、退回主菜单都会让 demon 离开视野，这些都不是结束。
     * 如果倒计时刚好在跑（玩家在最后半秒退出），那条邀请就<b>不补发</b>——
     * 下次 demon 消失时会重新排，比在退出瞬间糊一句话要好。
     */
    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) return;
        if (pendingEnding) {
            Log.info("[DemonEnding] DEMON_GONE_CANCELLED | LEVEL_UNLOAD");
        }
        pendingEnding = false;
        countdown = 0;
    }

    /**
     * 倒计时与发送。
     *
     * <p>三个闸门依次是：还没说过（存档里没记）、开关打开、聊天栏在。
     * 都不满足就<b>什么都不做</b>，欠账继续挂着；真正发出去之后才记账，
     * 保证「没发成」的不丢、「发成了」的不重。
     *
     * <h3>为什么是 {@code --countdown > 0} 而不是 {@code if (> 0) --}</h3>
     * {@code DELAY_TICKS = 10} 想表达的是「第 10 tick 发」。写成先判断再减，
     * 那一 tick 减到 0 之后直接 return，真正发送要等到<b>第 11 tick</b>——
     * 差一 tick 看不出来，但语义就错了。
     * 先减再判断，减到 0 的这一 tick 返回 {@code false}，落到下面的发送逻辑，
     * 正好是「收到事件后的第 10 次 tick」。
     *
     * <h3>为什么倒计时减到 0 还不发时不再继续减</h3>
     * 开关关着、聊天栏不在的时候，倒计时已经走过 10 tick 了。再往下减没有意义，
     * 只要不越过 0 就能让「该发了」这个状态一直保持，等到条件满足立刻发。
     * 用 {@code > 0} 判断正好卡在 0 处不再往负数走。
     */
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!pendingEnding) return;

        // 先减再判断：减到 0 的这一刻就往下走，不额外多占一 tick；
        // 已经到 0 就不再减，避免一路走到负数
        if (countdown > 0 && --countdown > 0) return;

        // 关掉「显示赞助入口」时整条线都不出声；欠账留着，打开之后还能补
        if (!ModConfig.isShowSponsor()) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;   // 屏幕上还没有聊天栏，等一等

        // 记账要写进「这个存档」的数据里，所以得拿到当前存档的服务端世界。
        // 单人存档一定有；多人服务器上客户端拿不到 ServerLevel，
        // 那时只能放弃记账——提示仍然会发，只是下次 demon 消失时还会再发一次。
        ServerLevel serverLevel = serverLevel(mc);

        pendingEnding = false;
        player.displayClientMessage(endingLine(), false);
        if (serverLevel != null) {
            VerityPlusWorldData.markEndingShown(serverLevel);
            Log.info("[DemonEnding] DEMON_ENDING_SHOWN | SAVED_TO_WORLD");
        } else {
            Log.info("[DemonEnding] DEMON_ENDING_SHOWN | NO_SERVER_LEVEL");
        }
    }

    /**
     * 当前单人存档的服务端主世界；拿不到就返回 {@code null}。
     *
     * <h3>为什么要绕这一圈</h3>
     * 发送发生在渲染线程，而 {@link VerityPlusWorldData} 挂在服务端的
     * {@code DimensionDataStorage} 上。渲染线程调它本身没问题——SavedData
     * 只是个内存对象，真正写盘在服务端的自动保存里——但我们必须先确认
     * 「现在确实在单人存档里」，否则会去碰一个不存在的服务端。
     *
     * <p>{@code getSingleplayerServer()} 在多人服务器上返回 {@code null}，
     * 正好用来区分这两种情况。
     */
    private static ServerLevel serverLevel(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null) return null;
        return server.overworld();
    }

    /**
     * 组装那一行提示。
     *
     * <h3>为什么只有一条译文</h3>
     * 第一版拆成了 {@code demon.end} 和 {@code demon.sponsor} 两个键，想的是
     * 「以后想分开改就改译文，不用动代码」。结果两个键写入的是<b>同一句话</b>，
     * 拼出来就印了两遍。实测日志（2026-12-13）：
     * <pre>
     * [CHAT] [VerityPlus] [VerityPlus] Verity 原版的内容到这里就结束了…可以 %1$s …
     *        \n[VerityPlus] Verity 原版的内容到这里就结束了…可以 [点击此处] …
     * </pre>
     * 第一行的占位符还是裸露的——{@code Lang.mutable("demon.end")} 没传参数，
     * 只有第二个 {@code Component.translatable} 传了。
     * <p>现在只留 {@code demon.end} 一个键，<b>一次拼接、一次展开</b>。
     * 真要分成两段，应该在这一行里用 {@code \n} 和两个互不重复的键，
     * 而不是复制同一句话。
     *
     * <h3>为什么拆成「文字段 + 两个可点段」再拼</h3>
     * 与 {@code LaunchMilestone.line} 同一套做法：译文里用 {@code %1$s} 放赞助入口、
     * {@code %2$s} 放仓库链接，由 {@code Component.translatable} 去展开。
     * 可点组件作为参数传进去，样式和点击事件都会保留——不同语言把链接放在
     * 句中的哪个位置都没关系。
     *
     * <h3>缺译文时</h3>
     * {@code Component.translatable} 找不到译文只会回键名，写在里面的 {@code %s}
     * 不会展开、参数整个丢掉。所以先探一下，缺了就退成「两个链接」，
     * 至少还能点。
     */
    private static Component endingLine() {
        MutableComponent prefix = Component.literal("[VerityPlus] ")
                .withStyle(ChatFormatting.YELLOW);

        Component sponsor = sponsorLink();
        Component repo = repoLink();

        if (Lang.missing("demon.end")) {
            return prefix.append(Component.literal("").append(sponsor)
                    .append(Component.literal("  ").withStyle(ChatFormatting.WHITE))
                    .append(repo).withStyle(ChatFormatting.WHITE));
        }

        // 一次拼接、一次展开：参数必须在这一次传齐，否则 %1$s 会裸露出来
        MutableComponent body = Component.translatable(Lang.PREFIX + "demon.end", sponsor, repo);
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
     * <p>自带协议校验、确认框，并尊重玩家的「聊天栏链接」开关。
     */
    private static Component repoLink() {
        String text = Lang.textOrArgs("milestone.repo_link");
        String hover = Lang.textOrArgs("milestone.repo_hover");
        return ChatLinks.openUrl(text, REPO_URL, hover);
    }
}
