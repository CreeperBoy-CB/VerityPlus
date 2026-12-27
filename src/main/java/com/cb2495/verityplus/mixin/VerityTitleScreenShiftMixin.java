package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.util.Log;

import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 取消 Verity 自己把主界面下方控件统一再加 24 像素的下移。
 *
 * <h3>被拦的是哪一句</h3>
 * Verity 的 {@code varmite.verity.environment.mixins.TitleScreenMixin}
 * 注入到 {@code TitleScreen.init()V} 的末尾。它在英文/德文（Forge 的 Mods
 * 按钮文字正好是 {@code Mods}）会命中 {@code equalsIgnoreCase("mods")}，
 * 然后对每个 {@code y >= height/4 + 120} 的控件执行一次
 * {@code AbstractWidget.m_253211_(y + 24)}（{@code m_253211_} 是 {@code setY}）。
 * 这一下连 {@code Copyright Mojang AB.} 的 PlainTextButton（原版 y=height-10）
 * 都会被推到屏幕外。
 *
 * <h3>为什么挂在 AbstractWidget.setY，而不是 TitleScreen 的方法上</h3>
 * 前两版分别按 {@code addVarmiteButton} 和 {@code TitleScreen.init} 去挂，都没命中：
 * <ul>
 *   <li>{@code @Inject(RETURN)} 的循环代码并不内联进 init，而在 Mixin 生成的
 *       独立处理器方法里；</li>
 *   <li>这个处理器会被改名为 {@code handler$<类UID><方法UID>$addVarmiteButton}，
 *       名字带 {@code $}，而 Mixin 的方法选择器不接受通配/正则，挂不到它。</li>
 * </ul>
 * 所以改为挂在最终被调用的 {@code AbstractWidget.m_253211_(I)V} 上，
 * 用调用栈认出「这次是不是 Verity 的主界面下移循环」。
 *
 * <h3>怎么认，怎么避免误伤</h3>
 * 只有目标 y 正好等于当前 y + 24 时才查栈（其它 {@code setY} 立即放行，
 * 不产生栈遍历开销）。栈里必须出现
 * {@code net.minecraft.client.gui.screens.TitleScreen} 的
 * {@code …$addVarmiteButton} 方法，才取消这次赋值。
 * 因此主界面其它位置、其它界面以及别的模组的控件都不受影响。
 *
 * <h3>失败时不致命</h3>
 * 注入写 {@code require = 0}：Verity 将来改名导致匹配不到时正常启动，
 * 只会回到旧行为；{@code TitleBottomRowShift} 仍会在 {@code Init.Post}
 * 把底排按钮归一化，但版权行会再次被推出屏幕。
 */
@Mixin(AbstractWidget.class)
public abstract class VerityTitleScreenShiftMixin {

    /** 只打一次日志。 */
    private static boolean logOnce = true;

    /** 读取控件当前的 y（SRG 名 {@code getY}）。 */
    @Shadow
    public abstract int m_252907_();

    @Inject(
            method = "m_253211_(I)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0,
            remap = false)
    private void verityplus$cancelVerityShift(int y, CallbackInfo ci) {
        if (y != this.m_252907_() + 24) return;
        if (!calledFromVerityTitleShift()) return;

        ci.cancel();
        if (logOnce) {
            logOnce = false;
            Log.info("[Title] 已拦截 Verity 的主界面 +24 下移");
        }
    }

    /**
     * 调用栈里是否有 Verity 注入主界面的处理器。
     * <p>处理器在目标类里的名字形如 {@code handler$zzz000$addVarmiteButton}，
     * 所以按后缀匹配。只看前 12 层（setY → 处理器 → init → Screen.init …）。
     */
    private static boolean calledFromVerityTitleShift() {
        return StackWalker.getInstance().walk(frames -> frames.limit(12).anyMatch(frame ->
                "net.minecraft.client.gui.screens.TitleScreen".equals(frame.getClassName())
                        && frame.getMethodName().endsWith("$addVarmiteButton")));
    }
}
