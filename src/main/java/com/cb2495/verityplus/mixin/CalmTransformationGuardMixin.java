package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.config.VerityPlusWorldData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import varmite.verity.entity.verity.VerityEntity;
import varmite.verity.event.WorldSpawnData;

/** 感化结算后关掉自然变形和已排期路径；未解锁的选项不会被结算误判为感化。 */
@Mixin(value = VerityEntity.class, remap = false)
public abstract class CalmTransformationGuardMixin {
    @Inject(method = "m_8119_", at = @At("HEAD"), require = 0)
    private void verityplus$cancelCalmSchedule(CallbackInfo ci) {
        VerityEntity self = (VerityEntity) (Object) this;
        if (self.level() instanceof ServerLevel level && VerityPlusWorldData.transformationForbidden(level)) {
            WorldSpawnData data = WorldSpawnData.get(level);
            if (data.transformFollowingDay || data.timeWillSpawn != 0L) {
                data.transformFollowingDay = false;
                data.timeWillSpawn = 0L;
                data.setDirty();
            }
        }
    }

    @Inject(method = "transformIntoDemon(Lnet/minecraft/world/entity/player/Player;Z)Z",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void verityplus$blockCalm(Player player, boolean provoked, CallbackInfoReturnable<Boolean> cir) {
        VerityEntity self = (VerityEntity) (Object) this;
        if (self.level() instanceof ServerLevel level && VerityPlusWorldData.transformationForbidden(level)) {
            // 自然变形和排期变形最终都走 transformIntoDemon，感化已锁定的存档直接拒绝。
            WorldSpawnData data = WorldSpawnData.get(level);
            data.transformFollowingDay = false;
            data.timeWillSpawn = 0L;
            data.setDirty();
            cir.setReturnValue(false);
        }
    }
}
