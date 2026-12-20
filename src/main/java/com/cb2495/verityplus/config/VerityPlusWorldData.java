package com.cb2495.verityplus.config;

import com.cb2495.verityplus.util.Log;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.nbt.Tag;
import varmite.verity.event.WorldSpawnData;
import varmite.verity.entity.llm.store.memory.VerityMemoryManager;

import java.util.Map;
import java.util.UUID;

/**
 * 存档级的 VerityPlus 状态，随存档一起保存。
 *
 * <h3>为什么需要这个，而不是继续用 {@code .cache/verity_plus/game_state}</h3>
 * 那份状态文件是<b>全局的</b>：一个玩家换了存档还是同一份。
 * 最初「demon 结束提示只播一次」就记在那里（{@code demon_ending=1}），
 * 结果在同一个存档里反复测 demon 时，第二次起再也看不到提示——
 * 而玩家眼里那是「新的一场 demon」，理应再提示一次。
 * <p>把「已播报」挪进存档之后：
 * <ul>
 *   <li>同一个存档里只提示一次，不会每次都打断玩家；</li>
 *   <li><b>换一个存档就重新可以播</b>，符合「每个世界有自己的剧情进度」；</li>
 *   <li>删掉存档里的数据文件也能重置，和原版「删 level.dat」一个思路。</li>
 * </ul>
 *
 * <h3>怎么挂到存档上</h3>
 * 用 1.20.1 原版的 {@link SavedData}：
 * <pre>
 * server.overworld().getDataStorage()
 *       .computeIfAbsent(load, new, "verityplus_world")
 * </pre>
 * 数据落在存档目录的 {@code data/verityplus_world.dat}，随存档打包、备份、
 * 迁移，不需要我们管生命周期。Verity 自己的 {@code WorldSpawnData}
 * 用的就是这套机制（{@code data/verity_world_data.dat}）。
 *
 * <h3>为什么不存客户端数据</h3>
 * 「播没播过」是<b>玩家体验</b>的事，本该在客户端。之所以放在服务端存档里，
 * 是因为单人存档的客户端只有 {@code ClientLevel}，它不会持久化任何自定义数据；
 * 而 {@code ServerLevel} 的 SavedData 会被真正写进磁盘。
 * 客户端通过 {@link #shouldShowEnding(ServerLevel)} 询问它即可。
 */
public class VerityPlusWorldData extends SavedData {

    /** 存档数据文件名（不含 {@code .dat}）。 */
    public static final String DATA_NAME = "verityplus_world";

    /** NBT 键：demon 结束提示是否已经播报过。 */
    private static final String KEY_DEMON_ENDING = "demonEndingShown";

    /** NBT 键：玩家选的结局路线（0 未选 / 1 感化 / 2 击败）。 */
    private static final String KEY_ROUTE = "endingRoute";

    /** NBT 键：路线是否已经结算（demon 已经消失并被记下）。 */
    private static final String KEY_ROUTE_LOCKED = "endingRouteLocked";

    /** NBT 键：本存档已成功对 demon 结束执行过一次黎明恢复。 */
    private static final String KEY_DAYLIGHT_RESTORED = "daylightRestoredForEnding";

    /**
     * 结局路线。
     * <ul>
     *   <li>{@link #ROUTE_UNSET} —— 还没选；demon 消失时按「未选」处理，行为等同原版；</li>
     *   <li>{@link #ROUTE_CALM} —— 感化：禁止再次变形为 demon；若 demon 被击杀，结算直接改为击败；</li>
     *   <li>{@link #ROUTE_FIGHT} —— 击败：Karma 保留原值、禁止再次召唤、低好感时表现畏惧。</li>
     * </ul>
     * <p><b>以玩家指令为准</b>：即使选了感化之后又把 demon 打死，也仍算感化。
     * 理由见 {@code EndingRoute} 的类注释——「慌乱中打中 demon」不该被当成击败。
     */
    public int endingRoute = ROUTE_UNSET;

    /** 路线是否已结算（demon 已经消失过一次）。结算后不允许再改。 */
    public boolean endingRouteLocked = false;

    /** 最近一次路线结算的本机毫秒；重入结算不刷新。 */
    long endingSettledAt = -1L;
    /** 只读的每玩家最近结算：记录键、时间和当时名字。 */
    long routeStamp;
    String routeStampPlayer = "";

    /** 还没选路线。 */
    public static final int ROUTE_UNSET = 0;
    /** 路线 1：感化。 */
    public static final int ROUTE_CALM = 1;
    /** 路线 2：击败。 */
    public static final int ROUTE_FIGHT = 2;

    /**
     * demon 结束提示是否已经在本存档里播报过。
     * <p>只有 {@code true} 会被写盘；没有这个键就是 {@code false}。
     */
    public boolean demonEndingShown = false;

    /** 只用作恢复一次性标记；旧的已结算存档未设置此键，升级后仍可补一次天时。 */
    public boolean daylightRestoredForEnding = false;

    // ---------- 保存与载入 ----------

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean(KEY_DEMON_ENDING, demonEndingShown);
        tag.putInt(KEY_ROUTE, endingRoute);
        tag.putBoolean(KEY_ROUTE_LOCKED, endingRouteLocked);
        tag.putBoolean(KEY_DAYLIGHT_RESTORED, daylightRestoredForEnding);
        tag.putLong("endingSettledAt", endingSettledAt);
        tag.putLong("routeStamp", routeStamp);
        if (!routeStampPlayer.isEmpty()) tag.putString("routeStampPlayer", routeStampPlayer);
        return tag;
    }

    /**
     * 从 NBT 还原。
     * <p>{@code getBoolean} 对缺失的键返回 {@code false}，正好是「没播过」，
     * 所以老存档（还没有这份数据）不需要额外处理。
     * <p>{@code endingRoute} 也做了同样的处理：缺失时是 {@link #ROUTE_UNSET}，
     * 老存档因此保持原版行为，不会被悄悄改掉。
     */
    public static VerityPlusWorldData load(CompoundTag tag) {
        VerityPlusWorldData data = new VerityPlusWorldData();
        data.demonEndingShown = tag.getBoolean(KEY_DEMON_ENDING);
        data.endingRoute = tag.getInt(KEY_ROUTE);
        data.endingRouteLocked = tag.getBoolean(KEY_ROUTE_LOCKED);
        data.daylightRestoredForEnding = tag.getBoolean(KEY_DAYLIGHT_RESTORED);
        data.endingSettledAt = tag.contains("endingSettledAt", Tag.TAG_LONG) ? tag.getLong("endingSettledAt") : -1L;
        data.routeStamp = tag.getLong("routeStamp");
        data.routeStampPlayer = tag.getString("routeStampPlayer");
        return data;
    }

    /**
     * 取（必要时创建）本存档的实例。
     *
     * @param level 任意一个服务端世界；数据存在主世界那一份里
     * @return 本存档的状态对象
     */
    public static VerityPlusWorldData get(ServerLevel level) {
        // 统一挂到主世界的数据仓库上：每个存档只有一份，
        // 从下界/末地调用也会拿到同一个实例
        ServerLevel overworld = level.getServer().overworld();
        return overworld.getDataStorage().computeIfAbsent(
                VerityPlusWorldData::load,
                VerityPlusWorldData::new,
                DATA_NAME);
    }

    /**
     * 本存档是否还需要播报 demon 结束提示。
     *
     * @param level 触发事件的那个服务端世界
     * @return 还没播过返回 {@code true}
     */
    public static boolean shouldShowEnding(ServerLevel level) {
        return !get(level).demonEndingShown;
    }

    /**
     * 记下「已经播报过」，并立刻标记脏数据。
     * <p>{@code setDirty()} 是 SavedData 的写盘信号：不调这一句，
     * 内存里改了也不会落盘，下次进存档又变成没播过。
     */
    public static void markEndingShown(ServerLevel level) {
        VerityPlusWorldData data = get(level);
        if (data.demonEndingShown) return;
        data.demonEndingShown = true;
        data.setDirty();
    }

    /** 调试用：把本存档的状态清空，让提示可以再播一次。 */
    public static void reset(ServerLevel level) {
        VerityPlusWorldData data = get(level);
        data.demonEndingShown = false;
        data.endingRoute = ROUTE_UNSET;
        data.endingRouteLocked = false;
        data.daylightRestoredForEnding = false;
        data.endingSettledAt = -1L;
        data.routeStamp = 0L;
        data.routeStampPlayer = "";
        KarmaCache cached = KARMA_CACHES.get(data);
        if (cached != null) cached.discard();
        data.setDirty();
        Log.info("[VerityPlus] world data reset");
    }

    // ---------- 结局路线 ----------

    /**
     * 旧的 NBT 快照实现从未成功写回，不沿用。
     * 新的缓存作为本存档 SavedData 的运行时成员，不跨存档共享，也不冒充持久化的击败前值。
     */
    private static final Map<VerityPlusWorldData, KarmaCache> KARMA_CACHES = new java.util.WeakHashMap<>();
    /** 一次存档内结算的原版 setter 也可能发起回调；只重入同一个缓存，之后完全释放。 */
    private static final ThreadLocal<KarmaCache> RESTORE_CACHE = new ThreadLocal<>();
    private record LastSettlement(VerityPlusWorldData data, UUID demon, float value) {}
    private static final ThreadLocal<LastSettlement> LAST_RECOVERY = new ThreadLocal<>();

    private static KarmaCache cache(ServerLevel level) {
        VerityPlusWorldData here = get(level);
        KarmaCache cached = KARMA_CACHES.get(here);
        if (cached == null) {
            cached = new KarmaCache();
            KARMA_CACHES.put(here, cached);
        }
        return cached;
    }

    private static WorldSpawnData spawn(ServerLevel level) {
        return WorldSpawnData.get(level.getServer().overworld());
    }

    /** 当 Verity 发布或更换本场 active demon 时开始读当前值；不同存档不去重，不覆盖此 demon 已建缓存。 */
    public static synchronized void ensureKarmaSnapshot(ServerLevel level) {
        KarmaCache cached = cache(level);
        WorldSpawnData current = spawn(level);
        UUID active = current.activeDemon;
        if (active == null) {
            if (cached.isRestored() || cached.isRestoring()) return;
            // 只在已选择击败、仍有快照时持有。未曾观察 demon 的新档不凭空建快照。
            if (keepsKarmaOnDefeat(level) && cached.hasObservedDemon()) cached.lockForDefeat();
            else cached.discard();
            return;
        }
        if (!cached.belongsTo(active)) cached.begin(active, current.verityKarma);
    }

    /** 仅写入成功后才刷新；校验是同一真实数据源，防复制的临时对象或其它维度改写。 */
    public static void recordKarmaWrite(ServerLevel level, WorldSpawnData beforeData, float before,
                                        float after, float change, boolean increment) {
        if (level == null || level.isClientSide) return;
        WorldSpawnData actual = spawn(level);
        if (actual == null || beforeData != actual || Float.compare(actual.verityKarma, after) != 0) return;
        UUID active = actual.activeDemon;
        KarmaCache cached = cache(level);
        if (active == null || !cached.belongsTo(active)) return;
        cached.written(before, after, change, increment);
    }

    /** 日志读回已锁定的击败前值，不再次加锁。 */
    public static float defeatKarmaIfKnown(ServerLevel level) {
        KarmaCache cached = KARMA_CACHES.get(get(level));
        if (cached == null || !cached.isLocked()) return Float.NaN;
        return cached.isRestored() ? spawn(level).verityKarma : cached.desired();
    }

    /** 等待原版 setter 写回快照；若漏掉死亡/被非标准删除，则经原版 setter 写回。 */
    public static synchronized void restoreKarmaAfterVanished(ServerLevel level) {
        if (level == null || level.isClientSide) return;
        KarmaCache cached = RESTORE_CACHE.get();
        boolean nested = cached != null;
        if (!nested) cached = KARMA_CACHES.get(get(level));
        if (cached == null) return;
        WorldSpawnData spawn = spawn(level);
        VerityPlusWorldData here = get(level);
        if (!keepsKarmaOnDefeat(level)) return;
        if (cached.isRestoring()) return;
        if (!KarmaSettlement.acceptsSettlement(cached, spawn.activeDemon)) return;
        LastSettlement prev = LAST_RECOVERY.get();
        boolean settled = prev != null && prev.data() == here
                && (spawn.activeDemon == null ? KarmaSettlement.isRetry(cached, prev.demon(), prev.value())
                        : KarmaSettlement.isPreviousSameDemon(cached, prev.demon(), prev.value()));
        if (settled) return;
        float desired = cached.desired();
        if (Float.compare(spawn.verityKarma, desired) == 0) {
            cached.markRestored(spawn.verityKarma);
            LAST_RECOVERY.remove();
            return;
        }
        if (nested) return;
        UUID owner = cached.observedDemon();
        float fallback = spawn.verityKarma;
        boolean verified = false;
        cached.beginRestore();
        RESTORE_CACHE.set(cached);
        try {
            varmite.verity.event.ModEvents.setAndSyncKarma(level, desired);
            fallback = WorldSpawnData.get(level).verityKarma;
            verified = Float.compare(fallback, desired) == 0;
        } finally {
            RESTORE_CACHE.remove();
            cached.endRestore();
            if (verified) LAST_RECOVERY.set(new LastSettlement(here, owner, desired));
        }
        cached.markRestored(fallback);
    }

    /** 在 ModEvents.onDeath 的 setter 实参上使用；调用现场（而非全局变量）确定是哪一个 ServerLevel。 */
    private static final ThreadLocal<ServerLevel> VERITYPLUS_KARMA_LEVEL = new ThreadLocal<>();

    /** 进入原版死亡处理之前，建立当前线程仅此一次的目标世界；无持久状态、无跨线程共享。 */
    public static void bindDefeatLevel(ServerLevel level) {
        if (level != null) VERITYPLUS_KARMA_LEVEL.set(level);
    }

    public static void clearDefeatLevel() {
        VERITYPLUS_KARMA_LEVEL.remove();
    }

    /** 供死亡调用点替换实参，读取进入该次死亡处理时记录的 ServerLevel。 */
    public static float restoreKarmaOnDefeatForSetter(float original) {
        ServerLevel level = VERITYPLUS_KARMA_LEVEL.get();
        if (level == null || level.getServer() == null) return original;
        return restoreKarmaOnDefeat(level, original);
    }

    /** 原版 setter 从 20 被改成快照值的这次调用，只用于路线 2 结算；本方法不改世界数据。 */
    public static float restoreKarmaOnDefeat(ServerLevel level, float original) {
        VerityPlusWorldData here = get(level);
        if (!here.endingRouteLocked || here.endingRoute != ROUTE_FIGHT) return original;
        ensureKarmaSnapshot(level);
        KarmaCache cached = cache(level);
        if (cached.isRestoring()) return original;
        if (!cached.lockForDefeat()) return original;
        float preserved = cached.desired();
        if (!KarmaSettlement.shouldPreserve(cached, spawn(level).activeDemon, original)) return original;
        Log.info("[Route] KARMA_WRITE_REPLACED | " + preserved + " | native=" + original);
        return KarmaSettlement.sanitizedOriginalKarma(original);
    }

    /** 当前选定的路线。 */
    public static int route(ServerLevel level) {
        return get(level).endingRoute;
    }

    /** 路线是否已经结算过（demon 消失后锁定）。 */
    public static boolean routeLocked(ServerLevel level) {
        return get(level).endingRouteLocked;
    }

    /**
     * 选定路线。
     *
     * <p>已经结算过就拒绝：路线一旦定下，中途改会让同一个存档的 Verity
     * 行为前后矛盾（比如先禁止召唤，又变成允许）。想重来只能
     * {@code /vc route reset}，而那个只在<b>尚未结算</b>时可用。
     *
     * @param level 任意服务端世界
     * @param value {@link #ROUTE_CALM} 或 {@link #ROUTE_FIGHT}
     * @return 是否设置成功；已锁定时返回 {@code false}
     */
    public static boolean setRoute(ServerLevel level, int value) {
        VerityPlusWorldData data = get(level);
        if (data.endingRouteLocked) return false;
        if (value != ROUTE_CALM && value != ROUTE_FIGHT) return false;
        if (data.endingRoute == value) return true;
        data.endingRoute = value;
        data.setDirty();
        Log.info("[Route] ENDING_ROUTE_SET | ROUTE=" + name(value));
        return true;
    }

    /** 本存档是否已经执行过 demon 结束的黎明时间恢复。 */
    public static boolean isDaylightRestoredForEnding(ServerLevel level) {
        return get(level).daylightRestoredForEnding;
    }

    /** 仅成功设置并确认规则为 true、且已经改写 dayTime 后调用。 */
    public static void markDaylightRestored(ServerLevel level) {
        VerityPlusWorldData data = get(level);
        if (data.daylightRestoredForEnding) return;
        data.daylightRestoredForEnding = true;
        data.setDirty();
    }

    /** 读档与开始战斗时调用，按本世界当前 activeDemon 重新建立缓存。 */
    public static void reconcileSavedSnapshot(ServerLevel level) {
        if (level.getServer().overworld() == level) ensureKarmaSnapshot(level);
    }

    /**
     * 是否由路线 2 接管 demon 死亡结算时的 Karma 重置。
     * 只使用已结算且为击败的路线，避免仅选了路线但 demon 尚未消失时拦到别处的写入。
     */
    public static boolean keepsKarmaOnDefeat(ServerLevel level) {
        VerityPlusWorldData data = get(level);
        return data.endingRouteLocked && data.endingRoute == ROUTE_FIGHT;
    }

    /** 清空路线选择（仅限尚未结算时）。 */
    public static boolean clearRoute(ServerLevel level) {
        VerityPlusWorldData data = get(level);
        if (data.endingRouteLocked) return false;
        if (data.endingRoute == ROUTE_UNSET) return true;
        data.endingRoute = ROUTE_UNSET;
        data.setDirty();
        Log.info("[Route] ENDING_ROUTE_CLEARED");
        return true;
    }

    /**
     * demon 消失时结算：把路线钉死。
     *
     * <p>调用后 {@link #routeLocked(ServerLevel)} 为真，{@link #setRoute} 会拒绝修改。
     * 注意「没选过」也会被锁——那样这次就按原版行为走，事后也不能再补选，
     * 免得玩家在 demon 结束后补一个「我其实是感化」来拿到额外好处。
     *
     * @param level 任意服务端世界
     */
    public static void lockRoute(ServerLevel level) {
        VerityPlusWorldData data = get(level);
        synchronized (data) { lockAndRecord(data, level); }
    }

    private static void lockAndRecord(VerityPlusWorldData data, ServerLevel level) {
        if (data.endingRouteLocked) return;
        data.endingRouteLocked = true;
        data.endingSettledAt = System.currentTimeMillis();
        data.setDirty();
        Log.info("[Route] ENDING_ROUTE_LOCKED | ROUTE=" + name(data.endingRoute));
        try {
            EndingChanges.settle(level, data);
        } catch (RuntimeException t) {
            Log.info("[RouteMemory] pending: " + t.getMessage());
        }
    }

    /** 路线名，日志和提示里用。 */
    public static String name(int value) {
        return switch (value) {
            case ROUTE_CALM -> "CALM";
            case ROUTE_FIGHT -> "FIGHT";
            default -> "UNSET";
        };
    }

    /** 是否禁止 Verity 再次召唤 demon（路线 2 专属）。 */
    public static boolean summonForbidden(ServerLevel level) {
        VerityPlusWorldData data = get(level);
        return data.endingRouteLocked && (data.endingRoute == ROUTE_FIGHT || data.endingRoute == ROUTE_CALM);
    }

    /** 感化结算后防止原生自然演出、现有排期或 Pleading 状态再进入怪形。 */
    public static boolean transformationForbidden(ServerLevel level) {
        VerityPlusWorldData data = get(level);
        return data.endingRouteLocked && data.endingRoute == ROUTE_CALM;
    }

    /** 击杀已经进入原版死亡处理的有效 demon，感化选择改为击败。 */
    public static void settleDemonDefeat(ServerLevel level, UUID demonId) {
        VerityPlusWorldData data = get(level);
        synchronized (data) {
            WorldSpawnData world = spawn(level);
            if (!demonId.equals(world.activeDemon) || world.verityKarma < 0) return;
            if (data.endingRouteLocked && data.endingRoute != ROUTE_FIGHT) {
                if (data.endingRoute == ROUTE_CALM) {
                    Log.info("[Route] DEFEAT_OVERRIDES_CALM");
                    data.endingRoute = ROUTE_FIGHT;
                    data.endingSettledAt = System.currentTimeMillis();
                    data.setDirty();
                    EndingChanges.settle(level, data);
                }
                return;
            }
            if (!data.endingRouteLocked) data.endingRoute = ROUTE_FIGHT;
            lockAndRecord(data, level);
        }
    }
}
