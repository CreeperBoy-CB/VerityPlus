package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.prompt.PromptOverride;
import com.cb2495.verityplus.prompt.AiCallContext;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import varmite.verity.entity.verity.VerityEntity;

/**
 * 接管 Verity 的提示词，并观察回复后处理。
 *
 * <h3>接管点：{@code AiAPI.getSystemPrompt} 的返回值</h3>
 * 用 {@code @ModifyReturnValue} 把 Verity 的成品提示词换成本模组的那一份，
 * 日志里原始长度和替换后长度并排打出来，一眼能看出这一轮用的是哪一份。
 * <p>这里只改「模板」那一半，运行时数据由 {@link com.cb2495.verityplus.prompt.PromptAssembler}
 * 从原始返回值里抠出来再填回去——原因写在那个类的注释里。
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
 *       所以本模块编译期依赖 Verity 的 jar（见 build.gradle 的 {@code verityJar}）。</li>
 * </ol>
 *
 * <h3>关于 require</h3>
 * 全部用 {@code require = 0}：注入点对不上时，我们要的是「静默失效」
 * 而不是「玩家启动即崩」。{@code MixinSelfCheck} 负责在启动时把对不上的名字报出来，
 * 所以静默不等于没人知道。
 */
@Mixin(targets = "varmite.verity.entity.llm.AiAPI", remap = false)
public class AiApiPromptMixin {

    /**
     * 进入 {@code AiAPI.ask} 时记下本次请求的玩家名与所在世界。
     * <p>6.1.0 起 {@code getSystemPrompt} 只剩 {@code (long, float, boolean, String)}
     * 四个参数，提示词替换需要用的玩家名/世界从这里取。
     */
    @Inject(
            method = "ask("
                    + "Lvarmite/verity/entity/verity/VerityEntity;"
                    + "Lnet/minecraft/server/level/ServerPlayer;"
                    + "Ljava/lang/String;"
                    + "JFZLjava/lang/String;"
                    + ")Ljava/lang/String;",
            at = @At("HEAD"),
            require = 0,
            remap = false)
    private static void verityplus$captureAskContext(VerityEntity verity, ServerPlayer player,
                                                     String prompt, long currentDay, float currentKarma,
                                                     boolean demonLoose, String worldContext,
                                                     CallbackInfoReturnable<String> cir) {
        AiCallContext.beginAsk(player, verity);
    }

    /**
     * {@code AiAPI.ask} 正常返回时清掉本线程的上下文。
     * <p>工作线程是复用的，不清会一直持有上一次请求的世界与玩家引用。
     */
    @Inject(
            method = "ask("
                    + "Lvarmite/verity/entity/verity/VerityEntity;"
                    + "Lnet/minecraft/server/level/ServerPlayer;"
                    + "Ljava/lang/String;"
                    + "JFZLjava/lang/String;"
                    + ")Ljava/lang/String;",
            at = @At("RETURN"),
            require = 0,
            remap = false)
    private static void verityplus$clearAskContext(VerityEntity verity, ServerPlayer player,
                                                    String prompt, long currentDay, float currentKarma,
                                                    boolean demonLoose, String worldContext,
                                                    CallbackInfoReturnable<String> cir) {
        AiCallContext.clear();
    }

    /**
     * 提示词出口：{@code AiAPI.getSystemPrompt}。
     * <p>拿到 Verity 已经填好全部占位符的成品，交给
     * {@link PromptOverride#buildSystemPrompt} 换成以 {@code verity.md} 为骨架的版本。
     * <p>替换失败时返回的就是原值（{@code PromptOverride} 内部兜底），
     * 不会制造 {@code null}——Verity 的调用方虽然能容忍 null，但没必要用这种局面去考验它。
     *
     * <h3>为什么是 {@code @ModifyReturnValue} 而不是 {@code @Inject} + {@code setReturnValue}</h3>
     * 这里踩过一次：{@code @Inject} 的 {@code cancellable} 默认是 {@code false}，
     * 在这种注入点上调用 {@code cir.setReturnValue(...)} 会直接抛
     * <pre>java.lang.UnsupportedOperationException: The Call getSystemPrompt is not cancellable.</pre>
     * 而且 {@code RETURN} 是方法末尾，把 {@code cancellable} 强行设成 {@code true} 也解决不了
     * （末尾无处可跳，Mixin 会另行报错）。{@code @ModifyReturnValue} 才是为「换返回值」设计的：
     * 它把 {@code return X} 改写成 {@code return handler(X, ...)}，与可取消性无关。
     * <p>顺带的好处：多个模组同时改这个返回值时会<b>链式</b>叠加，而
     * {@code @Inject} + {@code setReturnValue} 的写法是后写的覆盖先写的。
     *
     * @param builtin      Verity 原始返回值，已经填好全部占位符
     * @param player       请求方
     * @param verity       Verity 实体；可能为 null（它在玩家背包里时）
     * @param level        所在维度；可能为 null
     * @param currentDay   游戏内第几天
     * @param currentKarma 好感度 0-20
     * @param demonLoose   恶魔是否脱困
     * @return 替换后的提示词
     */
    @ModifyReturnValue(
            method = "getSystemPrompt("
                    + "JFZLjava/lang/String;"
                    + ")Ljava/lang/String;",
            at = @At("RETURN"),
            require = 0,
            remap = false)
    private static String verityplus$replaceSystemPrompt(String builtin,
                                                         long currentDay, float currentKarma, boolean demonLoose,
                                                         String worldContext) {
        String prompt = PromptOverride.buildSystemPrompt(builtin, builtin, currentDay, currentKarma, demonLoose);
        String name = AiCallContext.playerName();
        return name == null ? prompt : PromptOverride.readableLogoutMemories(prompt, name);
    }

    /**
     * 回复后处理出口：{@code AiAPI.processInlineTags}。
     *
     * <h3>为什么这里<b>不</b>截断</h3>
     * 曾经在这里用 {@code @ModifyReturnValue} 把双语切成只剩中文，结果是
     * <b>TTS 也只剩中文</b>。原因：{@code AiManager.queryAI} 拿到的就是这里
     * 的返回值，然后<b>同一个字符串</b>既送去 TTS、又发进聊天栏。
     * <p>所以现在这里只观察。真正的分流在别处：
     * {@link AiManagerTtsMixin} 在 {@code PlayTtsPayload} 构造时取英文段、
     * {@link PlayerListChatMixin} 在广播时取中文段。
     *
     * <h3>保留观察的理由</h3>
     * 这一层是模型输出的原始样子。以后排查「为什么聊天栏里还有英文」这类问题时，
     * 先看这里的长度和分隔符状态，能最快区分是「模型没输出双语」还是
     * 「后面的分流没生效」。
     *
     * @param text Verity 处理过的文本（已剥表情和声音标签）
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
