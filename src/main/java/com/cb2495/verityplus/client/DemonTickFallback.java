package com.cb2495.verityplus.client;

import com.cb2495.verityplus.config.VerityPlusWorldData;
import com.cb2495.verityplus.util.Log;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import varmite.verity.entity.demon.VerityDemonEntity;
import varmite.verity.event.WorldSpawnData;

/**
 * demon 消失后的兜底结算。除了补足原版可能错过的死亡事件，还负责缓存、写回 Karma。
 * 仅在实体 tick 末尾检查当前存档的活跃 demon；所有实体在另一个维度或早已移除时返回。
 */
public final class DemonTickFallback {
    private DemonTickFallback() {}

    /** 已过本 tick 全部事件处理器；只补一条原版已清 demon 身份的击败结算。 */
    public static void restoreDefeatKarma(ServerLevel level) {
        if (level == null || level.isClientSide || level.getServer().overworld() != level) return;
        WorldSpawnData data = WorldSpawnData.get(level);
        // 同 tick 新 demon 到来时，不把上一次击败的旧值应用到新 demon。
        if (data.hasLiveDemon()) return;
        VerityPlusWorldData.restoreKarmaAfterVanished(level);
    }

    public static void checkAfterTick(net.minecraft.server.MinecraftServer server, Entity entity) {
        if (server == null) return;
        ServerLevel level = server.overworld();
        if (level == null) return;
        WorldSpawnData data = WorldSpawnData.get(level);
        VerityPlusWorldData.reconcileSavedSnapshot(level);
        if (!data.hasLiveDemon()) return;
        VerityPlusWorldData.ensureKarmaSnapshot(level);
        if (entity instanceof VerityDemonEntity && entity.level() == level
                && entity.getUUID().equals(data.activeDemon)) {
            if (!entity.isRemoved()) return;
            Entity.RemovalReason reason = entity.getRemovalReason();
            if (reason != Entity.RemovalReason.KILLED && reason != Entity.RemovalReason.DISCARDED) return;
            Log.info("[DemonEnding] DEMON_GONE_FALLBACK | REMOVED=" + reason.name());
        }
        settle(level, data);
    }

    private static void settle(ServerLevel level, WorldSpawnData data) {
        DemonEnding.onDemonGone(level, data.activeDemon);
        TimeCycleRestore.restoreAfterGone(level);
        VerityPlusWorldData.restoreKarmaAfterVanished(level);
    }

    /** 下一世界 tick 的兜底，避免只有原实体的事件丢失时其余实体无法补救。 */
    public static void checkActiveDemonState(ServerLevel level) {
        WorldSpawnData data = WorldSpawnData.get(level);
        VerityPlusWorldData.reconcileSavedSnapshot(level);
        if (!data.hasLiveDemon()) return;
        VerityPlusWorldData.ensureKarmaSnapshot(level);
        boolean alive = false;
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof VerityDemonEntity) || !entity.getUUID().equals(data.activeDemon)) continue;
            alive = !entity.isRemoved();
            if (alive) break;
        }
        if (alive) return;
        Log.info("[DemonEnding] DEMON_GONE_FALLBACK | TRACKED_ENTITY_UNAVAILABLE");
        settle(level, data);
    }
}
