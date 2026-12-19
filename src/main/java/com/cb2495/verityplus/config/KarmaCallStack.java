package com.cb2495.verityplus.config;

import net.minecraft.server.level.ServerLevel;
import varmite.verity.event.WorldSpawnData;

/** 不在被 Mixin 所有的包内声明任何辅助类；调用状态存普通业务包。 */
public final class KarmaCallStack {
    private KarmaCallStack() {}
    private record Before(ServerLevel level, WorldSpawnData data, float value, Before outer) {}
    private record Bound(ServerLevel level, Bound outer) {}

    private static final ThreadLocal<Before> BEFORE = new ThreadLocal<>();
    private static final ThreadLocal<Bound> BOUND = new ThreadLocal<>();

    public static void enterWrite(ServerLevel level) {
        Before previous = BEFORE.get();
        if (level == null || level.isClientSide()) return;
        WorldSpawnData data = WorldSpawnData.get(level);
        BEFORE.set(new Before(level, data, data.verityKarma, previous));
    }

    public static void leaveWrite(ServerLevel level, float change, boolean increment) {
        Before previous = BEFORE.get();
        if (previous == null || previous.level != level) return;
        if (previous.outer == null) BEFORE.remove(); else BEFORE.set(previous.outer);
        VerityPlusWorldData.recordKarmaWrite(level, previous.data, previous.value,
                WorldSpawnData.get(level).verityKarma, change, increment);
    }

    public static void enterDefeat(ServerLevel level) {
        Bound previous = BOUND.get();
        if (level == null || level.isClientSide()) return;
        BOUND.set(new Bound(level, previous));
        VerityPlusWorldData.bindDefeatLevel(level);
    }

    public static void leaveDefeat() {
        Bound previous = BOUND.get();
        if (previous == null) return;
        if (previous.outer == null) BOUND.remove(); else BOUND.set(previous.outer);
        if (previous.outer == null) VerityPlusWorldData.clearDefeatLevel();
        else VerityPlusWorldData.bindDefeatLevel(previous.outer.level);
    }
}
