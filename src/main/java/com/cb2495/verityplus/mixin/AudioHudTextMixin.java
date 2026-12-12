package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.client.AudioHudText;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * 把左下角录音提示的 {@code ● RECORDING} 换成中文。
 *
 * <h3>为什么要用 Mixin 而不是聊天栏那套</h3>
 * 这句话不是 {@link Component}，也不进聊天栏——它在
 * {@code varmite.verity.client.AudioHudRenderer} 里直接调
 * {@code GuiGraphics.m_280056_} 画在 HUD 上，整条链路没有任何字符串会变成
 * 可以事后替换的消息。所以只能改字节码。
 *
 * <h3>原文的那几行</h3>
 * <pre>
 * String statusText = "● RECORDING";
 * int textWidth = mc.f_91062_.m_92895_(statusText);        // Font.width
 * int textX = (screenWidth - textWidth) / 2;               // 水平居中
 * graphics.m_280056_(mc.f_91062_, statusText, ..., 阴影色, false);
 * graphics.m_280056_(mc.f_91062_, statusText, ..., 主色, false);
 * </pre>
 *
 * <h3>为什么是 {@code @ModifyArg} 而不是 {@code @ModifyVariable}</h3>
 * 那个 {@code ● RECORDING} 在字节码里是一条 {@code ldc} 常量，
 * 紧跟着 {@code STORE} 进局部变量槽。{@code @ModifyVariable} 挂在
 * {@code STORE} 上拿不到「常量还没存进去」的时机，能拿到的只有存好之后的值，
 * 而那时 {@code textWidth} 已经按英文算完了。
 * <p>反过来，两次画字调用都把这个字符串当第 2 个参数传进来，
 * {@code @ModifyArg} 正好吃这个参数。两处都要挂：只挂一条的话阴影是英文、
 * 主体是中文，两层字会错开。
 *
 * <h3>为什么还要改 {@code Font.width}</h3>
 * 光换文字会<b>偏左</b>：{@code textX} 是按英文宽度（约 66px）算的居中位置，
 * 换成中文后实际宽度只有 39~51px，文字从原位置左边开始画，整句就偏到中心左侧。
 * 所以把那次 {@code m_92895_} 的返回值也按中文宽度重算。
 * <p>这里用 {@code @ModifyReturnValue} 而不是 {@code @Inject}：
 * {@code @Inject} 改不了返回值（见本项目 mixin 类注释里那条踩过三次的教训）。
 *
 * <h3>只认这一句，别的宽度计算一概不碰</h3>
 * {@code Font.m_92895_} 是全游戏共用的，绝不能按「输入是什么就改什么」处理。
 * {@link AudioHudText#translate} 只对 {@code "● RECORDING"} 这一条返回不同的值，
 * 其余输入原样返回；宽度那条再用 {@link AudioHudText#widthOf} 判一次
 * （对非目标字符串返回 {@code -1}），双重确认，任何别的字符串都按原宽度返回。
 *
 * <h3>失败时不致命 —— 但只对「匹配不到」成立</h3>
 * 三条注入都写了 {@code require = 0}（{@code verityplus.mixins.json} 里
 * {@code defaultRequire} 也是 0）。Verity 或 Minecraft 改名导致<b>匹配不到</b>时，
 * 游戏<b>正常启动</b>，只是这条提示保持英文。
 *
 * <h3>{@code require = 0} 挡不住 static 不一致（本轮踩过）</h3>
 * 本类第一版把三个处理器写成了<b>实例方法</b>，而 {@code onRenderOverlay}
 * 是 {@code public static void}，启动时直接抛：
 * <pre>
 * InvalidInjectionException: non-static callback method
 * AudioHudRenderer::verityplus$statusShadow targets a static method which is not supported
 * [PREINJECT Applicator Phase ... -> Prepare]
 * </pre>
 * <b>这时 {@code require = 0} 完全不起作用</b>：它管的是「匹配到几处调用」，
 * 而修饰符不一致是在更早的 sanityCheck 里抛的硬错误，整个模组加载失败、
 * 游戏起不来。
 * <p>所以动手第一件事：<b>{@code javap -p} 看目标方法是不是 {@code static}，
 * 处理器照着写。</b>本项目在这一点上已经错过四次。
 * <p>当时确实查了 {@code javap -c}，但只看<b>方法体内的调用指令</b>，
 * 没看方法本身的修饰符——「查过了」不等于「查全了」。
 */
@Mixin(targets = "varmite.verity.client.AudioHudRenderer")
public class AudioHudTextMixin {

    /**
     * 阴影那一层的文字。
     * <p>{@code index = 1} 是 {@code m_280056_} 的第二个参数
     * （{@code Font, String, int, int, int, boolean} 里的 {@code String}）。
     * {@code ordinal = 0} 取第一次调用（阴影），{@code 1} 取第二次（主体）。
     *
     * @param original 原文 {@code "● RECORDING"}
     * @return 中文；不是这句话时原样返回
     */
    @ModifyArg(
            method = "onRenderOverlay",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;m_280056_"
                            + "(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I",
                    ordinal = 0),
            index = 1,
            require = 0,
            remap = false)
    private static String verityplus$statusShadow(String original) {
        return AudioHudText.translate(original);
    }

    /**
     * 主体那一层的文字。与阴影那条只差 {@code ordinal = 1}。
     */
    @ModifyArg(
            method = "onRenderOverlay",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;m_280056_"
                            + "(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I",
                    ordinal = 1),
            index = 1,
            require = 0,
            remap = false)
    private static String verityplus$statusMain(String original) {
        return AudioHudText.translate(original);
    }

    /**
     * 让居中的计算用中文宽度。
     *
     * <h3>为什么改的是 {@code Font.width} 那一次调用</h3>
     * {@code textX = (screenWidth - textWidth) / 2} 里的 {@code textWidth} 来自
     * {@code Font.m_92895_(statusText)}。文字换成中文后实际更窄，
     * 若还按英文宽度居中，整句会偏到中心左侧。
     *
     * <h3>为什么是 {@code @WrapOperation} 而不是 {@code @ModifyReturnValue}</h3>
     * 这是本轮踩的第二个坑。第一版写成了 {@code @ModifyReturnValue} 并指向
     * {@code INVOKE}，启动时抛：
     * <pre>
     * @ModifyReturnValue annotation is targeting an invalid insn in
     * AudioHudRenderer::onRenderOverlay ... verityplus$recenterWidth
     * [INJECT Applicator Phase ... -> Inject]
     * </pre>
     * 原因：{@code @ModifyReturnValue} 改的是<b>本方法自己的</b>返回值，
     * 它的 {@code at} 只能落在 {@code RETURN} 这类返回指令上。
     * 注解上<b>有</b> {@code at} 字段只说明「可以选择注入位置」，
     * 不代表「可以选任意指令」——当时按「有 at 就能挂 INVOKE」去推，推错了。
     * <p>要改<b>子调用</b>的返回值，正确工具是 {@code @WrapOperation}：
     * 它把那次调用包起来，由处理器决定要不要调、调完再加工。
     *
     * <h3>签名：<b>实例方法</b>要带接收者</h3>
     * 按 {@code F:\refs\MixinExtras.wiki\WrapOperation.md} 的对照表：
     * <blockquote>
     * Non-static method call →
     * {@code private ReturnType yourHandlerMethod(OwnerType instance, <arguments>, Operation<ReturnType> original)}
     * </blockquote>
     * {@code Font.m_92895_} 在字节码里是 {@code invokevirtual}（实例方法），
     * 所以处理器<b>第一个参数必须是 {@code Font}</b>——那是接收者，不是实参。
     * 漏掉它会被判签名不匹配。
     * <p>第三个坑就出在这里：第一版按「static 方法调用」那行的规则写了
     * {@code (String, Operation<Integer>)}，少了接收者。
     * <p><b>判断依据是 {@code javap -c} 里那条指令是 {@code invokevirtual}
     * 还是 {@code invokestatic}</b>——这两行规则只差一个接收者参数，
     * 看错了就是一个启动崩溃。
     *
     * @param font     接收者（原调用里的 {@code mc.f_91062_}）
     * @param text     传给 {@code Font.width} 的字符串
     * @param original 原始的 {@code Font.width} 调用
     * @return 中文宽度；不是这句话时按原文算
     */
    @WrapOperation(
            method = "onRenderOverlay",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/Font;m_92895_(Ljava/lang/String;)I"),
            require = 0,
            remap = false)
    private static int verityplus$recenterWidth(Font font, String text, Operation<Integer> original) {
        int measured = AudioHudText.widthOf(text);
        // 不是目标字符串时照原样调用，保持原行为。
        // original.call 要把接收者和实参按顺序传回去
        return measured < 0 ? original.call(font, text) : measured;
    }
}
