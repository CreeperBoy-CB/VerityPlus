package com.cb2495.verityplus.client;

import com.cb2495.verityplus.config.ModConfig;
import com.cb2495.verityplus.util.Log;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;

/**
 * 左下角录音提示的中文文本与宽度。
 *
 * <p>这个类只服务于 {@code AudioHudTextMixin}，不订阅任何事件，也不画任何东西。
 * 之所以单独拆出来：mixin 类里不写逻辑是项目惯例（mixin 只做转发，
 * 逻辑放在普通类里，出问题时可以单独检查）。
 *
 * <h3>这句话的来源</h3>
 * {@code varmite.verity.client.AudioHudRenderer} 里：
 * <pre>
 * String statusText = "● RECORDING";
 * </pre>
 * 它画在屏幕底部中间、快捷栏上方 10px 处，只在按住语音键录音时出现。
 *
 * <h3>宽度为什么要单独算</h3>
 * 原文用 {@code Font.width("● RECORDING")} 算居中位置。换成中文后字更窄，
 * 若沿用英文宽度，文字会从偏左的位置起笔。所以这里提供一个
 * {@link #widthOf(String)}，由 mixin 在 {@code Font.width} 的调用点替换返回值。
 *
 * <h3>为什么 {@link #widthOf} 收到的是英文</h3>
 * 字节码里量宽度那条 {@code Font.m_92895_} 在两次画字之前执行，
 * 那时 {@code statusText} 局部变量里还是原始的英文常量——中文替换发生在
 * 更晚的 {@code m_280056_} 调用点。所以这里按<b>英文</b>识别、返回中文宽度。
 */
public final class AudioHudText {

    private AudioHudText() {}

    /**
     * Verity 的原文。
     * <p>照抄 {@code hardcode_ts.txt} 与反编译源码，{@code \u25cf} 是那个实心圆。
     */
    private static final String EN = "\u25cf RECORDING";

    /**
     * 中文译文。
     * <p>「说些什么……」取自 {@code hardcode_ts.txt} 的对照表，是作者已经定过的译法。
     * 保留开头的实心圆：它是录音状态指示，不是文字的一部分，去掉会少一层视觉提示。
     */
    private static final String ZH = "\u25cf 说些什么\u2026\u2026";

    /** 只记一次日志，避免每帧刷屏。 */
    private static boolean logged;

    /**
     * 把 Verity 的录音提示换成中文。
     *
     * @param text 原始文本（可能是 {@code null}）
     * @return 替换后的文本；不是那句话时<b>原样返回同一个引用</b>
     */
    public static String translate(String text) {
        if (text == null || !EN.equals(text)) return text;

        // 中文只在游戏语言是简体中文时生效，与聊天栏翻译同一套口径
        if (!isChinese()) return text;

        // 跟「聊天栏中文翻译」共用开关：关掉它表示玩家想看 Verity 原文，
        // 这一句也是 Verity 的原文，应当一起回到英文
        if (!ModConfig.isTranslateChat()) return text;

        if (!logged) {
            logged = true;
            Log.info("已接管录音提示文本: " + EN + " -> " + ZH);
        }
        return ZH;
    }

    /**
     * 这句话在屏幕上应该占多宽。
     * <p>由 mixin 在 {@code Font.width} 的调用点接管返回值，
     * 让 {@code textX = (screenWidth - textWidth) / 2} 按中文宽度居中。
     *
     * @param text 传给 {@code Font.width} 的字符串
     * @return 中文的实际宽度；不该接管时返回 {@code -1}
     */
    public static int widthOf(String text) {
        if (text == null || !EN.equals(text)) return -1;
        if (!isChinese()) return -1;
        if (!ModConfig.isTranslateChat()) return -1;
        Font font = Minecraft.getInstance().font;
        // 字体没准备好时让调用方用原值，不要在这一帧炸出 NPE
        if (font == null) return -1;
        return font.width(ZH);
    }

    /**
     * 界面语言是不是中文（简体或繁体都算）。
     * <p>与 {@code ChatTranslator} 同一套判断，不跟着系统语言走。
     * <p>用前缀判断而不是只认 {@code zh_cn}：繁体玩家也在看中文，
     * 不该让录音提示退回英文。见 {@code ChatTranslator#isChinese} 的说明。
     */
    private static boolean isChinese() {
        try {
            String code = Minecraft.getInstance().getLanguageManager().getSelected();
            return code != null && code.startsWith("zh");
        } catch (RuntimeException e) {
            return false;
        }
    }
}
