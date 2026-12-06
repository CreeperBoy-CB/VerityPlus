package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.prompt.PromptOverride;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import varmite.verity.entity.verity.VerityEntity;

/**
 * 往 Verity 的 AI 管线里插两个观察点。
 *
 * <h3>已验证的结论（来自实机日志，不是推演）</h3>
 * 这份 mixin 在 Forge 1.20.1 上确实会被加载并执行。日志里出现过：
 * <pre>
 * [STDOUT/]: [varmite.verity.entity.llm.AiAPI:handler$bob000$verityplus$probeSystemPrompt:635]:
 * [VerityPlus] getSystemPrompt 拦截 | 提示词长度=8708 | day=0 | karma=4.0 | demon=false
 * </pre>
 * 在那之前，本项目一直以为「普通模组的 mixin 配置在 ModLauncher 下没人读」——
 * 依据是 {@code MixinPlatformAgentMinecraftForge.getMixinContainers()} 返回 null。
 * 实测推翻了这个判断：只要 jar 的 {@code MANIFEST.MF} 里有 {@code MixinConfigs}，
 * 配置就会被读到。<b>教训是别再拿源码推演当结论。</b>
 *
 * <h3>三个已经踩过的坑</h3>
 * <ol>
 *   <li><b>编译期</b>：{@code @Mixin(targets = "varmite...")} 会让注解处理器去校验目标
 *       是否存在，找不到就<b>编译失败</b>。那个校验只在 IDE 环境降级成警告，
 *       Gradle 的 JAVAC 下是实打实的 error。本模块因此不加 annotationProcessor，
 *       并靠 {@code remap = false} 直写线上名，不依赖 refmap。</li>
 *   <li><b>static</b>：目标方法是 {@code private static}，处理方法也必须 static，
 *       否则注入期报 {@code 'static' modifier of handler method does not match}。</li>
 *   <li><b>参数类型</b>：处理方法的前几个参数必须和目标方法的描述符<b>逐个一致</b>，
 *       写成 {@code Object} 会被判 {@code Invalid descriptor}。
 *       所以本模块编��期依赖 Verity 的 jar（见 build.gradle 的 verity_jar_path）。</li>
 * </ol>
 *
 * <h3>关于 require</h3>
 * 全部用 {@code require = 0}：这是<b>观察点</b>，不是功能。任何一处注入点对不上，
 * 我们要的是「静默失效」而不是「玩家启动即崩」。真正做成功能时必须回头
 * 确认这些注入有没有匹配上——见 {@link PromptOverride} 里的诊断开关。
 */
@Mixin(targets = "varmite.verity.entity.llm.AiAPI", remap = false)
public class AiApiPromptMixin {

    /**
     * 提示词出口：{@code AiAPI.getSystemPrompt}。
     * <p>目前<b>只观察，不修改</b>。要真正替换提示词时，把这里改成
     * {@code cir.setReturnValue(...)} 即可——但那是下一步的事，
     * 破坏性比观察大得多，单独做。
     *
     * @param player      请求方
     * @param verity      Verity 实体；可能为 null（它在玩家背包里时）
     * @param level       所在维度；可能为 null
     * @param currentDay  游戏内第几天
     * @param currentKarma 好感度 0-20
     * @param demonLoose  恶魔是否脱困
     * @param cir         返回值回调
     */
    @Inject(
            method = "getSystemPrompt("
                    + "Lnet/minecraft/server/level/ServerPlayer;"
                    + "Lvarmite/verity/entity/verity/VerityEntity;"
                    + "Lnet/minecraft/server/level/ServerLevel;"
                    + "JFZ"
                    + ")Ljava/lang/String;",
            at = @At("RETURN"),
            require = 0,
            remap = false)
    private static void verityplus$observeSystemPrompt(ServerPlayer player, VerityEntity verity, ServerLevel level,
                                                       long currentDay, float currentKarma, boolean demonLoose,
                                                       CallbackInfoReturnable<String> cir) {
        PromptOverride.onSystemPromptBuilt(cir.getReturnValue(), currentDay, currentKarma, demonLoose);
    }

    /**
     * 回复后处理出口：{@code AiAPI.processInlineTags}。
     *
     * <h3>为什么这里<b>不</b>截断</h3>
     * 曾经在这里用 {@code @ModifyReturnValue} 把双语切成只剩中文，结果是
     * <b>TTS 也只剩中文</b>。原因：{@code AiManager.queryAI} 拿到的就是这里
     * 的返回值，然后<b>同一个字符串</b>既送去 TTS、又发进聊天栏。
     * <p>所以现在这里只观察。真正的分流挪到了 {@link MixinSupport}：
     * 在 {@code PlayTtsPayload} 构造时取英文段、在广播时取中文段。
     *
     * <h3>保留观察的理由</h3>
     * 这一层是模型输出的原始样子。以后排查「为什么聊天栏里还有英文」这类问题时，
     * 先看这里的长度和分隔符状态，能最快区分是「模型没输出双语」还是
     * 「后面的分流没生效」。
     *
     * @param text  Verity 处理过的文本（已剥表情和声音标签）
     * @param cir   不用取
     * @return 原样返回
     */
    @ModifyReturnValue(
            method = "processInlineTags("
                    + "Ljava/lang/String;"
                    + "Lvarmite/verity/entity/verity/VerityEntity;"
                    + "Lnet/minecraft/server/level/ServerPlayer;"
                    + "Lnet/minecraft/server/level/ServerLevel;"
                    + ")Ljava/lang/String;",
            at = @At("RETURN"),
            remap = false)
    private static String verityplus$observeInlineTags(String text) {
        PromptOverride.onInlineTagsProcessed(text, text);
        return text;
    }
}
