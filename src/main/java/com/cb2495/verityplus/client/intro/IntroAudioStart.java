package com.cb2495.verityplus.client.intro;

import net.minecraft.client.resources.sounds.SoundInstance;

/**
 * 记录开场音效“真正开始播放”的时刻（由 Forge 的 PlaySoundSourceEvent /
 * PlayStreamingSourceEvent 在 channel.play() 之后触发），供开场 Mixin 把视频时间轴
 * 对齐到音效实际出声的时刻，而不是播放请求发出、缓冲区还在加载的时刻。
 *
 * <p>只跟踪一个“当前等待中的”声音实例；事件可能在声音线程上回调，所以所有方法
 * 都在类锁上同步。
 */
public final class IntroAudioStart {
    private static SoundInstance pending;
    private static boolean started;
    private static long startedAtNanos;

    private IntroAudioStart() {
    }

    /** 在调用 SoundManager.play 之前登记：之后该实例（或同 id 的开场音效）开始播放就算匹配。 */
    public static synchronized void expect(SoundInstance sound) {
        pending = sound;
        started = false;
        startedAtNanos = 0L;
    }

    /** Forge 声音事件回调：匹配到等待中的开场音效就记下开始时刻。 */
    public static synchronized void onStarted(SoundInstance sound) {
        if (pending == null || started || sound == null) return;
        if (sound == pending || pending.getLocation().equals(sound.getLocation())) {
            started = true;
            startedAtNanos = System.nanoTime();
        }
    }

    /** 已真正开始则返回其 nanoTime，否则返回 0。 */
    public static synchronized long startedAtNanos() {
        return started ? startedAtNanos : 0L;
    }

    /** 跳过/结束时清空，避免影响下一次开场。 */
    public static synchronized void clear() {
        pending = null;
        started = false;
        startedAtNanos = 0L;
    }
}
