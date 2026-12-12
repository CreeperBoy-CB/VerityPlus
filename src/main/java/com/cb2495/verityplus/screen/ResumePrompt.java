package com.cb2495.verityplus.screen;

import com.cb2495.verityplus.config.GameState;
import com.cb2495.verityplus.config.VerityConfigManager;
import com.cb2495.verityplus.util.Lang;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 「上次的配置未完成，是否继续？」确认框。
 * <p>玩家在引导中途关掉游戏后，下次启动会先看到这个。
 *
 * <h3>两个按钮的去向</h3>
 * <ul>
 *   <li>继续 —— 跳回上次停下的那<b>页</b>接着做（可能是欢迎页、某一步或结束页）；</li>
 *   <li>从头开始 —— <b>回到欢迎页</b>重新开始。</li>
 * </ul>
 * 取消不直接回主界面，是因为「取消」最常见的含义是「别接上次的，重来」，
 * 而不是「我不想配置了」。真的不想配置的玩家，在欢迎页点「跳过」即可，
 * 那条路本来就在。
 * <p>状态不在这里改：进到 {@link GuideScreen} 的 {@code init()} 时会
 * 自动写成对应页。
 */
public final class ResumePrompt {

    private ResumePrompt() {}

    /** 弹出确认框。 */
    public static void ask() {
        String where = describeCurrentPage();
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new FadingConfirmScreen(
                resume -> {
                    // 从本确认框进入引导：不播入场遮罩。
                    // 遮罩只服务于「Verity intro 的黑屏接上引导淡入」这一个场景，
                    // 而这里玩家已经在游戏里、正对着这个框做选择，再挡一层黑幕
                    // 只会让人觉得界面闪了一下。
                    GuideScreen.suppressFadeIn();
                    if (resume) {
                        // 跳回上次那一页继续。不传 onFinished：从确认框进来的引导，
                        // 退出时回游戏主界面，不跳配置页面。
                        mc.setScreen(GuideScreen.fromCurrentPage(null));
                    } else {
                        // 从头开始：先把上次的 AI 与语音配置清回模板默认，再回欢迎页。
                        //
                        // 不清的话「从头开始」只是重画了界面：每一步的回填都来自
                        // restoreAnswersFromConfig()，它从配置文件倒推，
                        // 于是每一步显示的都是上次填好的值，等于没重来。
                        VerityConfigManager.resetAiAndVoiceSettings();
                        GuideScreen.resetAnswersForFreshStart();
                        mc.setScreen(GuideScreen.start(null));
                    }
                },
                Lang.text("resume.title"),
                Component.literal(Lang.textOrArgs("resume.message", where)),
                // 默认的「是 / 否」读不出差异，换成明确动词
                Lang.text("resume.continue"),
                Lang.text("resume.restart")));
    }

    /** 用玩家看得懂的说法描述停在哪一页。 */
    private static String describeCurrentPage() {
        if (GameState.atStartPage()) return Lang.text("resume.page.start").getString();
        if (GameState.atFinishPage()) return Lang.text("resume.page.finish").getString();
        return Lang.textOrArgs("resume.page.step", GameState.step());
    }

    /**
     * 带入场的确认框。
     *
     * <h3>动画分两部分</h3>
     * <ul>
     *   <li><b>按钮</b>：从屏幕下边缘外浮出，带轻微回弹——用的是与引导页
     *       完全相同的参数（{@code GuideScreen.easeOutBack} 与同样的距离）。
     *       原版 {@code Button} 的底纹与文字由父类绘制，改不了 alpha，
     *       所以只能用位移。</li>
     *   <li><b>背景</b>：保留一层黑幕淡出。这个框出现在启动后，接在 Verity
     *       开场的黑屏之后，需要一个遮挡避免硬切。</li>
     * </ul>
     *
     * <p>确认框的标题与正文是原版 {@code ConfirmScreen} 画的，改不了它们的
     * alpha，所以黑幕仍然压不住那几行字（与引导页同一个已知限制）。
     * 按钮用位移参与入场，不受这个限制影响。
     */
    private static final class FadingConfirmScreen extends ConfirmScreen {

        /**
         * 按钮浮出的时长。
         * <p>与引导页的 {@code INTRO_MOVE_MS} 保持一致，都取 600ms：
         * 若用 1000ms，缓动尾部会有 500 多毫秒每帧位移不到 0.5px，
         * 看起来像「卡住了半秒」——那不是掉帧，是尾部太缓。
         */
        private static final long INTRO_MS = 600L;
        /**
         * 遮罩播完后再等多久，按钮才开始浮出。
         * <p>按需求：先让黑幕把整个界面遮着淡出（{@link GuideScreen#FADE_IN_MS}），
         * 其后静置半秒，再让按钮从下方进来。
         */
        private static final long RISE_DELAY_MS = 200L;

        /** 自己的起始时间。不共用 GuideScreen 那份静态值：两者生命周期不同。 */
        private long fadeStartMs;
        private boolean started;
        /** 按钮的基准位置，按控件对象记，每帧据此重新算偏移。 */
        private final java.util.Map<net.minecraft.client.gui.components.AbstractWidget, int[]> buttonBase =
                new java.util.IdentityHashMap<>();

        FadingConfirmScreen(java.util.function.Consumer<Boolean> callback, Component title,
                            Component message, Component yes, Component no) {
            super(callback::accept, title, message, yes, no);
        }

        /**
         * 记下每个按钮的最终位置。
         * <p>在 {@code init()} 里调用：原版 {@code ConfirmScreen} 就是在
         * {@code init()} 里建好那两个按钮的，此时它们的 pos 已经是最终值。
         *
         * <p>重置 {@code started} 是因为 {@code init()} 也会在窗口缩放时重跑。
         * 但缩放时不该重播——所以只有「这次 init 之前从没播过」才重置。
         */
        @Override
        protected void init() {
            super.init();
            buttonBase.clear();
            for (var child : this.children()) {
                if (child instanceof net.minecraft.client.gui.components.AbstractWidget w) {
                    buttonBase.put(w, new int[]{w.getX(), w.getY()});
                }
            }
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            // 首帧才开始计时：init() 到真正画出来之间可能隔一会儿，
            // 提前计时会让动画在看不见的时候就播完（与引导页同样的问题）。
            if (!started) {
                started = true;
                fadeStartMs = System.currentTimeMillis();
            }

            applyRise();

            super.render(graphics, mouseX, mouseY, partialTick);

            // 黑幕放最后补画，盖住确认框已画好的内容
            GuideScreen.renderFadeInMask(graphics, this, fadeStartMs);
        }

        /**
         * 按入场进度把按钮往上移，起点在屏幕下边缘之外。
         *
         * <h3>时序</h3>
         * <ol>
         *   <li>{@code 0 .. GuideScreen.FADE_IN_MS}：黑幕盖着整个界面淡出，
         *       此时按钮<b>停在屏幕外不动</b>；</li>
         *   <li>再静置 {@link #RISE_DELAY_MS}（半秒）；</li>
         *   <li>{@code INTRO_MS} 内按钮从下沿浮上来，带轻微回弹。</li>
         * </ol>
         * 也就是说按钮的位移从「遮罩播完 + 0.5s」那一刻才开始计时。
         *
         * <h3>为什么位移量要按屏幕算，不能用固定值</h3>
         * 确认框的按钮不像引导页那样贴着屏幕底部——原版
         * {@code ConfirmScreen} 把按钮放在大约垂直 0.75 的位置
         * （480x270 下 y=157，离下沿还有 93px）。
         * 固定 62px 的话起点 y 只有 219、底部 239，仍在屏幕内。
         */
        private void applyRise() {
            if (buttonBase.isEmpty()) return;

            // 按钮的位移计时从「遮罩播完 + 延迟」开始
            long riseStartMs = fadeStartMs + GuideScreen.FADE_IN_MS + RISE_DELAY_MS;
            long elapsed = System.currentTimeMillis() - riseStartMs;
            // 还没到起播时刻：t 保持 0，按钮停在屏幕外的起始位置
            float t = elapsed <= 0L ? 0.0f
                    : (elapsed >= INTRO_MS ? 1.0f : elapsed / (float) INTRO_MS);
            float e = GuideScreen.easeOutBack(t);

            for (var entry : buttonBase.entrySet()) {
                var w = entry.getKey();
                int[] base = entry.getValue();
                // 让按钮**顶边**从屏幕下沿之外一点开始：起点 y = height + 8，
                // 整个按钮都在屏幕外。若按底部算（height - bottom + 8），
                // 起点只是底部出屏，按钮本体仍露在外面，看起来还是「从中间滑」。
                int distance = Math.max(0, this.height - base[1] + 8);
                // y 轴向下为正：未就位时 offset 为正（在下方），就位为 0。
                int offset = Math.round((1.0f - e) * distance);
                w.setY(base[1] + offset);
            }
        }
    }
}
