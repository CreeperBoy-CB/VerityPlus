package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.config.KarmaCallStack;
import com.cb2495.verityplus.config.VerityPlusWorldData;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import varmite.verity.entity.demon.VerityDemonEntity;
import varmite.verity.event.ModEvents;

/**
 * 原死亡事件中临时绑定本次触发的服务器世界。
 * 不在此 Mixin 包中声明任何辅助类型：配置 pkg 里的子类若被 JVM 直接加载会遭 Mixin 拒绝。
 */
@Mixin(value = ModEvents.class, remap = false)
public abstract class KarmaDefeatContextMixin {
    @Inject(method = "onDeath(Lnet/minecraftforge/event/entity/living/LivingDeathEvent;)V",
            at = @At("HEAD"), require = 0, remap = false)
    private static void verityplus$bindDefeat(LivingDeathEvent event, CallbackInfo ci) {
        if (event.getEntity() instanceof VerityDemonEntity && event.getEntity().level() instanceof ServerLevel level) {
            KarmaCallStack.enterDefeat(level);
            if (event.getEntity().isDeadOrDying()) {
                VerityPlusWorldData.settleDemonDefeat(level, event.getEntity().getUUID());
            }
        }
    }

    @Inject(method = "onDeath(Lnet/minecraftforge/event/entity/living/LivingDeathEvent;)V",
            at = @At("RETURN"), require = 0, remap = false)
    private static void verityplus$clearDefeat(LivingDeathEvent event, CallbackInfo ci) {
        KarmaCallStack.leaveDefeat();
    }
}
