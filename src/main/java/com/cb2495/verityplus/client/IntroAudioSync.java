package com.cb2495.verityplus.client;

import com.cb2495.verityplus.VerityPlus;
import com.cb2495.verityplus.client.intro.IntroAudioStart;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundSourceEvent;
import net.minecraftforge.client.event.sound.PlayStreamingSourceEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 监听 Forge 的“声音真正开始播放”事件（静态音效用 {@link PlaySoundSourceEvent}，
 * 流式音效用 {@link PlayStreamingSourceEvent}），交给 {@link IntroAudioStart}
 * 记录开场音效实际出声的时刻；开场 Mixin 用它来对齐视频时间轴。
 */
@Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT)
public final class IntroAudioSync {
    private IntroAudioSync() {
    }

    @SubscribeEvent
    public static void onSoundSource(PlaySoundSourceEvent event) {
        IntroAudioStart.onStarted(event.getSound());
    }

    @SubscribeEvent
    public static void onStreamingSource(PlayStreamingSourceEvent event) {
        IntroAudioStart.onStarted(event.getSound());
    }
}
