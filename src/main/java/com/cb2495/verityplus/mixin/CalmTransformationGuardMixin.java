package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.config.VerityPlusWorldData;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import varmite.verity.entity.VerityState;
import varmite.verity.entity.verity.VerityEntity;

/** 感化结算后关掉自然变形和已排期路径；未解锁的选项不会被结算误判为感化。 */
@Mixin(value = VerityEntity.class, remap = false)
public abstract class CalmTransformationGuardMixin {
    @Inject(method = "m_8119_", at = @At("HEAD"), require = 0)
    private void verityplus$cancelCalmSchedule(CallbackInfo ci) {
        VerityEntity self = (VerityEntity) (Object) this;
        if (self.level() instanceof ServerLevel level && VerityPlusWorldData.transformationForbidden(level)) {
            VerityState.transformFollowingDay = false;
            VerityState.timeWillSpawn = 0L;
        }
    }

    @ModifyExpressionValue(method = "transformIntoDemon(Lnet/minecraft/world/entity/player/Player;Z)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;m_46468_()J"), require = 0)
    private long verityplus$blockCalm(final long day) {
        VerityEntity self = (VerityEntity) (Object) this;
        if (self.level() instanceof ServerLevel level && VerityPlusWorldData.transformationForbidden(level)) {
            // 原版先判自然变形，再判排期；这里只拦感化已锁定的存档。
            if (day >= 5L) VerityState.timeWillSpawn = Long.MAX_VALUE;
            return -1L;
        }
        return day;
    }
}
