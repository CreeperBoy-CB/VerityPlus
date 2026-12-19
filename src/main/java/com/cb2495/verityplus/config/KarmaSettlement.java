package com.cb2495.verityplus.config;

import java.util.UUID;

/**
 * 击败恢复的判定。原版在死亡事件中先清除 demon ID，再写 20；
 * 当前 ID 为空只说明原版清除了身份，不能要求它与快照 ID 相等。
 * 但仍须已有这场的快照，而且不得把旧快照用到下一场。
 */
final class KarmaSettlement {
    private KarmaSettlement() {}

    static boolean acceptsSettlement(KarmaCache snapshot, UUID activeDemon) {
        return snapshot != null && matches(snapshot, activeDemon) && !snapshot.isRestoring();
    }

    static boolean matches(KarmaCache snapshot, UUID activeDemon) {
        if (snapshot == null || !snapshot.hasObservedDemon() || !snapshot.isLocked()) return false;
        // activeDemon 为 null 是原版清除身份的正常状态；有不同 ID 时则明确不是本场。
        return activeDemon == null || snapshot.belongsTo(activeDemon);
    }

    static boolean isRetry(KarmaCache pending, UUID previousOwner, float previousValue) {
        return pending.isLocked() && pending.hasObservedDemon() && previousOwner != null
                && Float.compare(pending.desired(), previousValue) == 0
                && pending.belongsTo(previousOwner);
    }

    static boolean isPreviousSameDemon(KarmaCache pending, UUID currentDemon, float previousValue) {
        return currentDemon != null && pending != null && pending.isLocked()
                && pending.belongsTo(currentDemon) && Float.compare(pending.desired(), previousValue) == 0;
    }

    /** 原版会把任意输入限制到 0..20；同时视为“先清 ID、再写原始值、屏蔽完成回调”的边界。 */
    static float sanitizedOriginalKarma(float original) {
        return Float.isNaN(original) ? 0f : Math.max(0f, Math.min(20f, original));
    }

    static boolean shouldPreserve(KarmaCache snapshot, UUID currentDemon, float nativeValue) {
        return snapshot != null && snapshot.isLocked() && snapshot.hasObservedDemon()
                && Float.isFinite(snapshot.desired())
                && (currentDemon == null || snapshot.belongsTo(currentDemon))
                && Float.compare(snapshot.desired(), sanitizedOriginalKarma(nativeValue)) != 0;
    }
}
