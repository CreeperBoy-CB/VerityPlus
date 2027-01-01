package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.tools.VerityPlusTools;
import com.cb2495.verityplus.util.Log;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import dev.langchain4j.service.AiServices;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import varmite.verity.entity.llm.AiAPI;
import varmite.verity.entity.llm.actions.Tools;

import java.util.List;

/**
 * 在 Verity 把工具交给 LangChain4j 时，追加 VerityPlus 自己的工具。
 *
 * <p>Verity 的 {@code AiAPI.ask} 里只有一处
 * {@code services.tools(new Object[]{tools})}（位于构建 {@code AiServices} 的阶段）。
 * 这里用 {@code @WrapOperation} 包住它，在原数组后面追加
 * {@link VerityPlusTools}，再把两个工具对象一起交回给原调用。
 *
 * <p>Mixin 通过 MixinExtras 包装调用，不改变原版 {@code Tools} 类；
 * 运行时由 Forge 的 JarJar 提供 LangChain4j，不需要我们把 LangChain4j 打进 jar。
 */
@Mixin(value = AiAPI.class, remap = false)
public abstract class AiApiToolsMixin {
    private static boolean verityplus$specLogged;

    @WrapOperation(
            method = "ask",
            at = @At(value = "INVOKE",
                    target = "Ldev/langchain4j/service/AiServices;tools([Ljava/lang/Object;)Ldev/langchain4j/service/AiServices;"),
            require = 0)
    private static AiServices verityplus$appendVerityPlusTools(AiServices instance, Object[] tools,
                                                              Operation<AiServices> original) {
        VerityPlusTools extra = new VerityPlusTools();
        // 复用 Verity 自己 Tools 实例上的上下文；此时三个字段刚从 ask 的参数设置好。
        for (Object tool : tools) {
            if (tool instanceof Tools context) {
                extra.player = context.player;
                extra.level = context.level;
                extra.server = context.server;
                break;
            }
        }
        Object[] extended = new Object[tools.length + 1];
        System.arraycopy(tools, 0, extended, 0, tools.length);
        extended[tools.length] = extra;

        if (!verityplus$specLogged) {
            verityplus$specLogged = true;
            try {
                List<ToolSpecification> specs = ToolSpecifications.toolSpecificationsFrom(extra);
                for (ToolSpecification spec : specs) {
                    Log.info("[Tools] TOOL_SPEC_REGISTERED | name=" + spec.name());
                }
            } catch (Throwable t) {
                Log.error("[Tools] TOOL_SPEC_FAILED", t);
            }
        }
        return original.call(instance, (Object) extended);
    }
}
