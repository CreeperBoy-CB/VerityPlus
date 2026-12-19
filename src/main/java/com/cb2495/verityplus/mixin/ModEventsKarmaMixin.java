package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.client.DemonTickFallback;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.TickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import varmite.verity.event.ModEvents;

/** 只处理路线 2 已锁定、但原版 demon 身份已经清除的这一场；其他情况不重置 Karma。 */
@Mixin(value = ModEvents.class, remap = false)
public class ModEventsKarmaMixin {
    @Inject(method = "onServerTick(Lnet/minecraftforge/event/TickEvent$ServerTickEvent;)V",
            at = @At("HEAD"), require = 0, remap = false)
    private static void verityplus$settleAfterServerEvents(TickEvent.ServerTickEvent event, CallbackInfo ci) {
        if (event.phase != TickEvent.Phase.END) return;
        var server = event.getServer();
        ServerLevel level = server == null ? null : server.overworld();
        if (level != null) DemonTickFallback.restoreDefeatKarma(level);
    }
}
