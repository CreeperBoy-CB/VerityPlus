package com.cb2495.verityplus.config;

import com.cb2495.verityplus.util.Log;

import java.util.UUID;

/** 每个 demon 快照仅归属当前存档; 不用世界全局变量，不把击败后的 20 当击败前读数。 */
final class KarmaCache {
    private UUID demonId;
    private float karma;
    private boolean locked;
    private boolean restored;
    private boolean restoring;

    boolean hasObservedDemon() { return demonId != null; }
    UUID observedDemon() { return demonId; }
    boolean isRestoring() { return restoring; }
    void beginRestore() { restoring = true; }
    void endRestore() { restoring = false; }
    boolean belongsTo(UUID active) {
        return demonId != null && demonId.equals(active);
    }

    void begin(UUID active, float current) {
        demonId = active;
        karma = current;
        locked = false;
        restored = false;
        Log.info("[Route] KARMA_SNAPSHOT_CREATED | demon=" + active + " | karma=" + current);
    }

    void discard() {
        demonId = null;
        karma = Float.NaN;
        locked = false;
        restored = false;
    }

    /** 正常写入后以实际值刷新；同端点增量按差值更新，避免 19→20、20→20 丢失上一次更新。 */
    void written(float before, float after, float change, boolean increment) {
        if (locked || restoring || !Float.isFinite(after)) return;
        float next = after;
        if (increment && Float.isFinite(change) && before == after
                && ((after <= 0.0f && change < 0.0f) || (after >= 20.0f && change > 0.0f))) {
            next = Math.max(0.0f, Math.min(20.0f, karma + change));
        }
        if (Float.compare(next, karma) != 0) {
            Log.info("[Route] KARMA_SNAPSHOT_UPDATED | " + karma + " -> " + next
                    + " | " + (increment ? "UPDATE" : "SET"));
            karma = next;
        }
    }

    /** 在死亡事件替换实参前锁定，防止 setter 的完成回调把旧值再更新。 */
    boolean lockForDefeat() {
        if (!locked) {
            if (!Float.isFinite(karma)) return false;
            Log.info("[Route] DEFEAT_KARMA_PRESERVED | " + karma + " | ROUTE=FIGHT");
            locked = true;
        }
        return true;
    }

    boolean isLocked() { return locked; }
    boolean isRestored() { return restored; }

    float desired() {
        if (!Float.isFinite(karma)) return Float.NaN;
        return Math.max(0.0f, Math.min(20.0f, karma));
    }

    void markRestored(float actual) {
        if (hasObservedDemon() && Float.isFinite(karma) && Float.compare(actual, desired()) == 0) {
            restored = true;
            // 清除旧归属；后续同存档新 demon 不能复用已完成的快照。
            demonId = null;
        } else {
            restored = false;
        }
        if (restored) Log.info("[Route] DEFEAT_KARMA_RESTORED | " + actual);
    }

}
