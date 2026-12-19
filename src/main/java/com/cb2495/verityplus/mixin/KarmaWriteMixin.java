package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.config.KarmaCallStack;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import varmite.verity.event.ModEvents;

/** 在原版两个好感写入方法前后记录实际数值，不动原版逻辑；记录栈保存在非 Mixin 包。 */
@Mixin(value = ModEvents.class, remap = false)
public abstract class KarmaWriteMixin {
    @Inject(method = "setAndSyncKarma(Lnet/minecraft/server/level/ServerLevel;F)V",
            at = @At("HEAD"), require = 0, remap = false)
    private static void verityplus$beforeSet(ServerLevel level, float amount, CallbackInfo ci) {
        KarmaCallStack.enterWrite(level);
    }

    @Inject(method = "setAndSyncKarma(Lnet/minecraft/server/level/ServerLevel;F)V",
            at = @At("RETURN"), require = 0, remap = false)
    private static void verityplus$afterSet(ServerLevel level, float amount, CallbackInfo ci) {
        KarmaCallStack.leaveWrite(level, amount, false);
    }

    @Inject(method = "updateAndSyncKarma(Lnet/minecraft/server/level/ServerLevel;F)V",
            at = @At("HEAD"), require = 0, remap = false)
    private static void verityplus$beforeUpdate(ServerLevel level, float amount, CallbackInfo ci) {
        KarmaCallStack.enterWrite(level);
    }

    @Inject(method = "updateAndSyncKarma(Lnet/minecraft/server/level/ServerLevel;F)V",
            at = @At("RETURN"), require = 0, remap = false)
    private static void verityplus$afterUpdate(ServerLevel level, float amount, CallbackInfo ci) {
        KarmaCallStack.leaveWrite(level, amount, true);
    }
}
