package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.prompt.PromptOverride;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import varmite.verity.entity.llm.AiManager;
import varmite.verity.network.PlayTtsPayload;

/**
 * 让 TTS 只念英文段。
 *
 * <h3>为什么挂在 {@code AiManager} 上而不是 {@code PlayTtsPayload} 上</h3>
 * 第一版把 mixin 挂在 {@code PlayTtsPayload} 自己身上，用
 * {@code @ModifyArg(at = @At(INVOKE, target = "...PlayTtsPayload.<init>"))}。
 * 结果注入点匹配不到——因为 {@code @ModifyArg} 要找的是「<b>这个方法体里</b>
 * 对目标方法的一次调用」，而 {@code PlayTtsPayload} 的构造器内部并不会调用
 * 它自己的构造器。所以那一版从未生效，日志里一条 {@code speechOnly} 都没有。
 * <p>要改的是<b>调用方</b>，也就是 {@code AiManager}。
 *
 * <h3>为什么不指定具体方法名</h3>
 * 四个 {@code new PlayTtsPayload(...)} 全在 {@code lambda$queryAI$7} 里。
 * 那是编译器给 lambda 起的名字，Verity 改一行代码就会变成
 * {@code lambda$queryAI$9} 之类。写死它等于给未来埋一个静默失效的雷。
 * <p>{@code @WrapOperation} 的 {@code method} 不写具体名字时，
 * 会匹配类里<b>所有</b>方法，只要方法体里有 {@code PlayTtsPayload} 的构造调用就包住它。
 * 这正好覆盖全部四个点，而且不受 lambda 改名影响。
 *
 * <h3>为什么用 {@code @WrapOperation} 而不是 {@code @Redirect}</h3>
 * MixinExtras 的 {@code WrapOperation.md}：{@code @WrapOperation} 在多模组并存时
 * <b>链式叠加</b>，{@code @Redirect} 会互相覆盖。这里换的是 TTS 文本，
 * 如果别的模组也想动，链式才合理。
 *
 * <h3>为什么不会误伤</h3>
 * {@link PlayTtsPayload} 是 Verity 自己的类，别的模组不会构造它。
 * Verity 硬编码的台词（「Ouch」「IT BURNS」「The darkness... it's gone.」）
 * 都不含 {@code |||}，会被 {@link PromptOverride#speechOnly} 原样放过。
 */
@Mixin(value = AiManager.class, remap = false)
public class AiManagerTtsMixin {

    /**
     * 包住每一次 {@code new PlayTtsPayload(entityId, text)}，把文本换成英文段。
     *
     * <p>签名按 {@code WrapOperation.md} 的对照表：
     * 「Object instantiation」→ {@code private ObjectType yourHandlerMethod(<构造参数>, Operation<ObjectType> original)}。
     * 所以是两个入参（{@code int entityId, String text}）加一个 {@code Operation}。
     *
     * <h3>为什么 method 写的是 lambda 名</h3>
     * {@code @WrapOperation} 的 {@code method} 没有默认值，必须给。
     * 四个构造点全在 {@code lambda$queryAI$7} 里，所以只能写它。
     * <p><b>这是本类唯一的脆弱点</b>：那是编译器生成的 lambda 名，
     * Verity 改一行代码就可能变成 {@code lambda$queryAI$9}。届时注入会
     * 静默失效（{@code defaultRequire: 0} 不会崩），表现是「TTS 又开始念双语」。
     * 真出现这种情况，用 {@code javap -p} 查一下 {@code AiManager} 的
     * {@code lambda$queryAI$N} 列表就能找到新名字。
     * <p>本来想不写 method 来匹配所有方法，但注解不支持——{@code method} 是必填项。
     *
     * @param entityId 说话实体 id，原样传回
     * @param text     原文本，可能含 {@code |||}
     * @param original 原构造器调用
     * @return 新的 {@code PlayTtsPayload}
     */
    @WrapOperation(
            method = "lambda$queryAI$7",
            at = @At(value = "NEW",
                    target = "(ILjava/lang/String;)Lvarmite/verity/network/PlayTtsPayload;"),
            remap = false)
    private static PlayTtsPayload verityplus$speechOnly(int entityId, String text,
                                                        Operation<PlayTtsPayload> original) {
        return original.call(entityId, PromptOverride.speechOnly(text));
    }
}
