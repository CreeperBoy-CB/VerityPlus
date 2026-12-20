package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.config.EndingChanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 用 AI 自己的路由键拦下写删，不修改别的记忆，也不更改工具签名。 */
@Mixin(targets = "varmite.verity.entity.llm.actions.Tools", remap = false)
public final class RouteMemoryGuardMixin {
    @ModifyVariable(method = "add_to_memory", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0, remap = false)
    private String verityplus$guardRouteWrite(String key) {
        return EndingChanges.guardKeyword(key);
    }

    @ModifyVariable(method = "remove_from_memory", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0, remap = false)
    private String verityplus$guardRouteDelete(String key) {
        return EndingChanges.guardKeyword(key);
    }
}
