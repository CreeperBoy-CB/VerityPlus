package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.client.DemonTickFallback;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 每世界 tick 在实体处理完后核对本存档 active demon；不用其他实体作触发条件。
 * 正常 Killed/Discarded 事件漏掉时，在原死亡事件以外补显示、黎明和原版 Karma 写回。
 * 只对当前服务的真实主世界运行，不对取消的卸载/换维度触发。
 */
@Mixin(ServerLevel.class)
public abstract class DemonTickRecoveryMixin {
    @Shadow public abstract net.minecraft.server.MinecraftServer m_7654_();

    @Inject(method = "m_8793_(Ljava/util/function/BooleanSupplier;)V", at = @At("RETURN"), require = 0)
    private void verityplus$afterWorldTick(java.util.function.BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        var server = this.m_7654_();
        ServerLevel level = (ServerLevel) (Object) this;
        if (server == null || server.overworld() != level) return;
        DemonTickFallback.checkActiveDemonState(level);
    }
}
