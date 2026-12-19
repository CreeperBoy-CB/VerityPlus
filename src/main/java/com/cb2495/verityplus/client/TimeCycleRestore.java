package com.cb2495.verityplus.client;

import com.cb2495.verityplus.VerityPlus;
import com.cb2495.verityplus.config.VerityPlusWorldData;
import com.cb2495.verityplus.util.Log;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import varmite.verity.entity.demon.VerityDemonEntity;
import varmite.verity.event.WorldSpawnData;

/**
 * demon 消失后，恢复昼夜循环，并把时间拨到下一天的黎明前夕。
 *
 * <h3>为什么要做这两件事</h3>
 * Verity 的 {@code transformIntoDemon()} 里做了两件事：
 * <pre>
 * if (gamerule(doDaylightCycle).get() &amp;&amp; !server.isDedicatedServer()) {
 *     gamerule(doDaylightCycle).set(false, server);        // 冻结时间
 * }
 * ...
 * serverLevel.setDayTime(currentDay * 24000L + 18000L);    // 拉到半夜
 * </pre>
 * 第一句只在<b>第一次</b>触发时有效（之后 {@code get()} 已经是 {@code false}，
 * 整句跳过），但<b>第二句没有任何条件</b>——只要 transform 成功，时间就被拽回 18000。
 * <p>结果是：世界卡在半夜，而且没有任何代码把它改回来。
 * 玩家得自己去敲 {@code /gamerule doDaylightCycle true}，绝大多数人不会想到这一步。
 * 实测日志里 {@code /gamerule doDaylightCycle} 返回 {@code false} 就是这个问题。
 *
 * <p><b>只恢复规则还不够</b>：时间点还停在 18000（半夜）。恢复之后虽然会自己往前走，
 * 但玩家得在黑暗里再等约 6000 tick（5 分钟）才迎来天亮。所以这里顺手把
 * 时间拨到「下一天的黎明前夕」，让玩家在 demon 被解决后不久就能看到日光。
 *
 * <h3>「下一天黎明前夕」是哪个 tick</h3>
 * {@code dayTime} 是<b>裸 long</b>（{@code PrimaryLevelData.dayTime}，{@code setDayTime}
 * 只赋值、不做取模），真正决定天色的是 {@code dayTime % 24000} 那一段。
 * 所以「下一天」可以通过加整天的偏移来表达，不必先把时间归零。
 *
 * <p>黎明前夕取 {@code 23500}：原版黎明在 0 附近，天色要更早开始转亮。
 * 按 {@code Level.updateSkyBrightness()} 的公式实测（见探针）：
 * <pre>
 *   23200 → skyDarken = 5
 *   23500 → skyDarken = 3   ← 从这里开始算「不再是黑夜」
 *   24000/0 → 更亮
 * </pre>
 * {@code Level.isDarkOutside()} 的判据是 {@code skyDarken < 4}，所以 23500 正好
 * 站在「天刚蒙蒙亮」的门槛上：天色已经能看见，但太阳还没出来。
 * 再往前拨到 23000 就还在黑暗里；拨到 0 就是直接白天，少了那点「熬到头了」的过渡。
 *
 * <h3>为什么是「下一天」而不是「今天」</h3>
 * 玩家是在第 6 天半夜打倒 demon 的。如果拨回<b>同一档</b>时间（23500 也属于第 6 天），
 * 等于让第 6 天重来一遍，天数计数会倒退。取下一天的做法是：
 * <pre>
 *   目标 = ((当前 dayTime / 24000) + 1) * 24000 + 23500
 * </pre>
 * 这样天数只会往前走，和「熬过这一夜，天亮了」的叙事对得上。
 *
 * <h3>什么时候恢复</h3>
 * 和 {@link DemonEnding} 挂在同一个事件上：{@code LivingDeathEvent} 且实体是
 * {@code VerityDemonEntity}。三条「demon 没了」的路里，被收回（{@code discard()}
 * 走 {@code RemovalReason.KILLED}）和被打死都走这里，覆盖了<b>剧情意义上的结束</b>。
 * <p>区块卸载<b>不</b>恢复：那时玩家只是走开了，demon 还在追，昼夜不该突然复活。
 *
 * <h3>为什么不判断「是不是我们关的」</h3>
 * 关掉它的代码在 Verity 里，没有留任何标记。可行的替代判断有两个，
 * 都不牢靠：
 * <ul>
 *   <li>判断 {@code doDaylightCycle == false} —— 玩家可能<b>自己</b>关掉了，
 *       它一恢复就等于我们擅自改了玩家的设置；</li>
 *   <li>判断 {@code dayTime == 18000} —— Verity 是在血量/伤害之后才设时间的，
 *       两者可能差上几秒，卡边界会漏。</li>
 * </ul>
 * 取一个更保守的做法：<b>只在「确实是 false 且玩家在单人存档里」时才动</b>，
 * 并且打一行日志说明是我们改的。玩家想保持黑夜时也关着
 * {@code doDaylightCycle} 的话，这里会把他的选择抹掉——这是本功能的已知取舍，
 * 换来的是「打完 demon 天会亮」这件大多数人都想要的默认行为。
 *
 * <h3>为什么在服务端线程改</h3>
 * {@code GameRules} 与关卡时间都是服务端状态，必须在服务端线程上改。
 * 这个事件本来就在服务端线程触发（单人存档里是同一个线程），
 * 所以直接改即可，不用 {@code server.execute}。
 *
 * <h3>为什么光靠「demon 死了」这一刻不够（2026-12-13 实测）</h3>
 * 第一版只在 {@code LivingDeathEvent} 里恢复一次。实测发现时间会<b>过一阵又冻住</b>，
 * 存档里 {@code doDaylightCycle} 又变回 {@code false}。查下来 demon 有<b>两条</b>
 * 触发路径，各自有独立的一次性标志：
 * <pre>
 * 自然路径  currentDay &gt;= DAY_COUNT        守卫 hasHostileDaySpawn
 * 挑衅路径  transformFollowingDay = true    守卫 hasProvokedSpawn
 * </pre>
 * 第一次自然触发后 {@code hasHostileDaySpawn} 置位，自然路径就封死了；
 * 但 LLM 还能调 {@code transform_next_day}（工具描述是「玩家严重背叛且 karma 很低时」），
 * 于是<b>挑衅路径</b>可以再触发一次，而它的守卫 {@code hasProvokedSpawn} 还是
 * {@code false}。两条路径都会在执行时把 {@code doDaylightCycle} 关掉、时间拽到半夜。
 * <p>所以「每次 demon 死了恢复一次」只是跟着屁股后面擦，只要 demon 再来一次就又被冻住。
 * 现在的做法是补一层<b>轮询兜底</b>：见 {@link #onServerTick}。
 */
@Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT)
public final class TimeCycleRestore {

    private TimeCycleRestore() {}

    /**
     * 「下一天黎明前夕」的目标时刻，单位 tick（一天 24000）。
     * <p>取 23500 的依据见类注释：{@code skyDarken} 到这时才降到 4 以下，
     * 天色刚蒙蒙亮，太阳还没出来。
     */
    private static final long DAWN_EVE = 23500L;

    /** 一天的 tick 数，计算「下一天」时用。 */
    private static final long TICKS_PER_DAY = 24000L;

    /**
     * demon 死了：恢复昼夜循环，并把时间拨到下一天的黎明前夕。
     *
     * <p>只处理 {@link VerityDemonEntity}，其它实体一律放过。
     *
     * <h3>为什么这里不怕「事件双端触发」</h3>
     * {@code LivingDeathEvent} 在服务端和客户端的世界里各发一次（见
     * {@code DemonEnding.onDemonDead} 的说明）。这里靠 {@code instanceof ServerLevel}
     * 把客户端那次挡在外面——{@code ClientLevel} 不是 {@code ServerLevel}，
     * 所以客户端根本进不来。
     * <p>即使两次真的都进来也无害：第一次执行后 {@code doDaylightCycle} 变成
     * {@code true}，第二次被下面的 {@code rule.get()} 直接挡住。
     * 这层幂等保护是<b>额外</b>的，主防线还是那个 {@code instanceof}。
     *
     * <p>服务器（{@code isDedicatedServer()}）上 Verity 根本不会关这条规则，
     * 也就没有恢复的必要，一并跳过。
     */
    @SubscribeEvent
    public static void onDemonDead(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof VerityDemonEntity)) return;
        if (!(event.getEntity().level() instanceof ServerLevel level)) return;

        restoreAfterGone(level);
    }

    /** 供原版事件和 demon 消失兜底共同调用；第二次只读存档标记，不重复拨动时间。 */
    public static void restoreAfterGone(ServerLevel level) {
        var server = level.getServer();
        if (server == null || server.isDedicatedServer()) return;

        GameRules.BooleanValue rule = level.getGameRules().getRule(GameRules.RULE_DAYLIGHT);
        // 实测规则为 true 时也可能没有恢复时间，不再用它决定是否执行。
        if (VerityPlusWorldData.isDaylightRestoredForEnding(level)) return;

        long before = level.getDayTime();
        long target = dawnEveAfter(before);

        boolean ruleBefore = rule.get();
        rule.set(true, server);
        if (!level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).get()) {
            Log.warn("[DemonEnding] DAYLIGHT_CYCLE_RULE_NOT_RESTORED | RULE_AFTER=false | DAY_TIME="
                    + before);
            return;
        }
        level.setDayTime(target);
        Log.info("[DemonEnding] DAYLIGHT_CYCLE_RESTORED | RULE_BEFORE=" + ruleBefore
                + " | RULE_AFTER=true | DAY_TIME=" + before + " -> " + level.getDayTime()
                + " (target=" + target + ", day " + (target / TICKS_PER_DAY) + ", +" + DAWN_EVE + ")");
        VerityPlusWorldData.markDaylightRestored(level);
    }

    /** 轮询间隔，单位 tick（5 秒）。太密没必要，太稀玩家会觉得「怎么又天黑了」。 */
    private static final int POLL_INTERVAL_TICKS = 100;

    /**
     * 兜底轮询：每 5 秒看一眼「时间冻着、但场上没有 demon」这个组合，命中就恢复。
     *
     * <h3>为什么需要轮询，而不是只靠 demon 死亡事件</h3>
     * demon 有两条独立的触发路径（自然 / 挑衅），每条都有自己的一次性标志，
     * 都能把 {@code doDaylightCycle} 关掉。只盯着「demon 死」这一个时刻，
     * 就挡不住「demon 被再次放出来、然后一直存在」这种局面。
     * 详见类注释里 2026-12-13 的实测。
     *
     * <h3>判据为什么是「没有活体 demon」</h3>
     * {@code doDaylightCycle == false} 本身不足以说明该恢复——<b>demon 正在追你的时候</b>
     * 时间当然该冻着，那是营造压迫感的一部分。真正该恢复的是
     * 「时间冻着，但 demon 已经不在了」这个矛盾状态。
     * <p>{@code WorldSpawnData.hasLiveDemon()} 就是 Verity 自己用来判断
     * 「场上有没有 demon」的那个字段：{@code activeDemon != null}。
     * demon 被收回或被打死时 {@code onDeath} 会调 {@code clearActiveDemon}，
     * 把它清成 {@code null}。用它的好处是<b>和 Verity 的判定完全一致</b>，
     * 不会出现「我们以为没了、Verity 以为还在」的分歧。
     *
     * <h3>时间只调一次</h3>
     * 轮询只负责<b>恢复规则</b>；若存档已经有路线结算、却没有成功恢复天时时标，也补一次。
     * 每次执行由存档级标记去重，避免每 5 秒都跳一天。正常死亡与显式兜底走同一份判定。
     *
     * <h3>玩家自己关掉的情况</h3>
     * 分不清「Verity 关的」和「玩家自己关的」。代价见类注释的已知取舍：
     * 玩家手动 {@code /gamerule doDaylightCycle false} 想永久黑夜时，
     * 只要场上没有 demon，这条规则就会被我们打开一次。
     * <p>缓解措施：<b>每次恢复都打一行日志</b>，玩家在日志里能看出是被谁改的。
     */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        var server = event.getServer();
        if (server == null || server.isDedicatedServer()) return;
        if (server.getTickCount() % POLL_INTERVAL_TICKS != 0) return;

        ServerLevel level = server.overworld();
        GameRules.BooleanValue rule = level.getGameRules().getRule(GameRules.RULE_DAYLIGHT);
        if (rule.get()) return;   // 时间在走，没事

        // 时间冻着，但 demon 已经不在 → 是残留，恢复
        if (WorldSpawnData.get(level).hasLiveDemon()) return;

        long before = level.getDayTime();
        rule.set(true, server);
        if (!rule.get()) return;
        boolean hasEnding = VerityPlusWorldData.routeLocked(level);
        long target = before;
        if (hasEnding && !VerityPlusWorldData.isDaylightRestoredForEnding(level)) {
            target = dawnEveAfter(before);
            level.setDayTime(target);
            VerityPlusWorldData.markDaylightRestored(level);
        }
        Log.info("[DemonEnding] DAYLIGHT_CYCLE_POLL_RESTORED | doDaylightCycle=true"
                + " | NO_LIVE_DEMON | DAY_TIME=" + before
                + (hasEnding ? " -> " + target : ""));
    }

    /**
     * 算出「{@code current} 之后最近的那个黎明前夕」。
     *
     * <p>先取当前所在这天的 0 点，往后推到下一天，再加上 {@link #DAWN_EVE}。
     * 这样得到的值一定<b>大于</b> {@code current}，天数只会往前走。
     *
     * <h3>为什么不用取模</h3>
     * 取模在 {@code current} 正好落在目标之后时会把时间往回拨一整天，
     * 天数计数倒退，月相也跟着乱。这里只做整天的加法，方向永远是向前。
     *
     * <h3>负数与越界</h3>
     * {@code dayTime} 在正常存档里不会为负（{@code tickTime} 只会加），
     * 但手改存档、别的模组/Datapack 都可能塞进奇怪的值。
     * 这里的加法和取整对负数同样是单调的（{@code current / 24000} 向零截断），
     * 结果仍然大于 {@code current}，不会把时间拨回去。
     *
     * @param current 当前 {@code dayTime}
     * @return 严格大于 {@code current}、且落在某个黎明前夕的目标值
     */
    static long dawnEveAfter(long current) {
        long day = Math.floorDiv(current, TICKS_PER_DAY);
        long next = (day + 1) * TICKS_PER_DAY + DAWN_EVE;
        // 兜底：负数输入时 floorDiv 可能让落点仍在 current 之前或等于 current
        // （例如 current = -24001，day = -2，next = -500 < current）。
        // 这种情况下再往前推一整天，保证严格前进且落点仍在黎明前夕。
        while (next <= current) {
            next += TICKS_PER_DAY;
        }
        return next;
    }
}
