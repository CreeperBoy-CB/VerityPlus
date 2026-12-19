package com.cb2495.verityplus.config;

import com.cb2495.verityplus.util.Log;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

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

    /**
     * 结局路线。
     * <ul>
     *   <li>{@link #ROUTE_UNSET} —— 还没选；demon 消失时按「未选」处理，行为等同原版；</li>
     *   <li>{@link #ROUTE_CALM} —— 感化：Verity 基本恢复原样，之后被激怒仍可再召唤 demon；</li>
     *   <li>{@link #ROUTE_FIGHT} —— 击败：Karma 保留原值、禁止再次召唤、低好感时表现畏惧。</li>
     * </ul>
     * <p><b>以玩家指令为准</b>：即使选了感化之后又把 demon 打死，也仍算感化。
     * 理由见 {@code EndingRoute} 的类注释——「慌乱中打中 demon」不该被当成击败。
     */
    public int endingRoute = ROUTE_UNSET;

    /** 路线是否已结算（demon 已经消失过一次）。结算后不允许再改。 */
    public boolean endingRouteLocked = false;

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

    // ---------- 保存与载入 ----------

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean(KEY_DEMON_ENDING, demonEndingShown);
        tag.putInt(KEY_ROUTE, endingRoute);
        tag.putBoolean(KEY_ROUTE_LOCKED, endingRouteLocked);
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
        data.setDirty();
        Log.info("[VerityPlus] world data reset");
    }

    // ---------- 结局路线 ----------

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
        if (data.endingRouteLocked) return;
        data.endingRouteLocked = true;
        data.setDirty();
        Log.info("[Route] ENDING_ROUTE_LOCKED | ROUTE=" + name(data.endingRoute));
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
        return data.endingRouteLocked && data.endingRoute == ROUTE_FIGHT;
    }
}
