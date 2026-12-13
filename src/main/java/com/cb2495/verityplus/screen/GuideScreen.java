package com.cb2495.verityplus.screen;

import com.cb2495.verityplus.client.config.VerityConfigScreenFactory;
import com.cb2495.verityplus.client.ModpackHelperBridge;
import com.cb2495.verityplus.client.ollama.OllamaSetupScreenZh;
import com.cb2495.verityplus.config.AiModelInfo;
import com.cb2495.verityplus.config.GameState;
import com.cb2495.verityplus.config.ModConfig;
import com.cb2495.verityplus.config.ModelCatalog;
import com.cb2495.verityplus.config.ModelPresets;
import com.cb2495.verityplus.config.Providers;
import com.cb2495.verityplus.config.ProxyConfig;
import com.cb2495.verityplus.config.VerityConfigManager;
import com.cb2495.verityplus.guide.GuideTexts;
import com.cb2495.verityplus.util.Lang;
import com.cb2495.verityplus.util.Log;
import com.cb2495.verityplus.widget.ModelTablePanel;
import com.cb2495.verityplus.widget.ProxyPanel;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.List;

/**
 * 引导教程界面。
 *
 * <h3>页序</h3>
 * <pre>
 * 欢迎页 → [测试版提醒页] → 第 1 步 → … → 第 3 步 → 结束页
 * </pre>
 * 欢迎页已有真实文案（见 {@link #renderStartText}）；三步是真实内容（选提供商、
 * 填 API Key、选模型），走完第 3 步直接进结束页。
 * <p>方括号里的测试版提醒页<b>只在装了 Modpack Helper 时</b>出现（见
 * {@link #betaNoticeNeeded()}）：没装那个模组就只是个单独的模组，
 * 谈不上「整合包版本在测试」。这一页不占 {@code GameState.STEPS} 的名额，
 * 往回翻一步是欢迎页，往前一步是第 1 步。
 * <p>思考深度、语音、语言等后续主题还没做，等做的时候把 {@code GameState.STEPS}
 * 调大、再给新步号补内容即可，进度条与页码都跟着 {@code STEPS} 走。
 *
 * <h3>按钮</h3>
 * <ul>
 *   <li>左上角「←」—— 每一页都显示，回到上一页。欢迎页上等同「跳过」；</li>
 *   <li>主按钮 —— 欢迎页是「开始」，测试版提醒页是「确定」，中间步骤是「继续」，
 *       结束页是「完成」；</li>
 *   <li>「跳过」—— 只在欢迎页显示，放在主按钮下方；</li>
 *   <li>「导入旧存档」—— 只在欢迎页、且装了 Modpack Helper 时显示，
 *       放在「跳过」下方，打开那边的旧存档导入界面。</li>
 * </ul>
 *
 * <h3>与状态文件的关系</h3>
 * 每进入一页就写一次 {@link GameState}，所以玩家在任意一页关掉游戏，
 * 下次启动都会从他停下那页问「是否继续」。结束页点「完成」
 * （或欢迎页点「跳过」）则 {@link GameState#finishGuide()} 置为 normal。
 */
public class GuideScreen extends Screen {

    // ---------- 布局 ----------
    private static final int BUTTON_WIDTH = 90;
    private static final int BUTTON_HEIGHT = 20;
    /**
     * 结束页并排两个按钮时，每个按钮的宽度。
     * <p>「进入Verity JE配置页面」实测约 108px（ASCII 按原版字体最多 6px/字符），
     * 120 留给它左右各 6px，不至于贴边。
     */
    private static final int FINISH_BUTTON_WIDTH = 120;
    /** 相邻按钮之间的间隙。 */
    private static final int BUTTON_GAP = 5;
    /** 按钮行距离屏幕底部的边距。 */
    private static final int BUTTON_BOTTOM_MARGIN = 40;

    // ---------- 欢迎页正文 ----------
    /** 正文块里每行之间的间隙（在 {@code font.lineHeight} 之上额外加的空隙）。 */
    private static final int TEXT_LINE_GAP = 4;
    /** 正文按窗口宽度折行时，左右两边保留的空白。 */
    private static final int TEXT_SIDE_MARGIN = 40;

    /** 欢迎语的金色。 */
    private static final int COLOR_HEADING = 0xFFFFD700;
    /** 正文主句的白色。 */
    private static final int COLOR_BODY = 0xFFFFFFFF;
    /** 次要说明（导入旧存档、跳过按钮）的灰色。 */
    private static final int COLOR_HINT = 0xFFAAAAAA;

    /** 左上角小返回按钮的尺寸，比普通按钮矮一些，不抢视觉重心。 */
    private static final int BACK_BUTTON_WIDTH = 20;
    private static final int BACK_BUTTON_HEIGHT = 20;
    /** 小返回按钮与屏幕左边缘、上边缘的距离。 */
    private static final int BACK_BUTTON_MARGIN = 6;

    /** 标题与「←」按钮之间的水平间隙。 */
    private static final int TITLE_GAP = 6;

    // ---------- 进度条 ----------
    /** 进度条高度。 */
    private static final int BAR_HEIGHT = 4;
    /** 进度条右端与屏幕右边缘的留白。 */
    private static final int BAR_RIGHT_MARGIN = 16;
    /** 标题文字与进度条之间的水平间隙。 */
    private static final int BAR_TITLE_GAP = 8;
    /** 每步分成几份；9 份 ÷ 3 步 = 每步 3 份。 */
    private static final int SUB_STEPS = 3;
    /** 步骤细条：宽 1px、高 6px，比进度条上下各多出 1px 更醒目。 */
    private static final int TICK_WIDTH = 1;
    private static final int TICK_HEIGHT = 6;
    /** 细条标签与「2/5」共用的字号缩放。 */
    private static final float TICK_LABEL_SCALE = 0.75f;
    /** 标签行与标题行之间的垂直间隙。 */
    private static final int TICK_LABEL_GAP = 2;

    // 颜色
    /** 进度条底槽（深灰）。 */
    private static final int COLOR_TRACK = 0xFF333333;
    /** 已完成的填充（绿色）。 */
    private static final int COLOR_FILL = 0xFF4CAF50;
    /** 还没到的步骤（淡灰）。 */
    private static final int COLOR_TODO = 0xFF777777;
    /** 当前步骤（绿色，与填充同色）。 */
    private static final int COLOR_CURRENT = 0xFF4CAF50;
    /** 已完成的步骤（金色）。 */
    private static final int COLOR_DONE = 0xFFFFC107;

    /** 「2/5」的颜色（灰色）。 */
    private static final int PROGRESS_COLOR = 0xFF888888;

    /** 页面位置：欢迎页、测试版提醒页、中间的第 1..STEPS 步、结束页。 */
    private enum Position {
        /** 欢迎页。 */
        START,
        /**
         * 测试版提醒页：欢迎页与第 1 步之间的中间页。
         * <p>只在装了 Modpack Helper 时出现（装了整个整合包才有「版本」可选），
         * 内容是提醒玩家当前整合包版本仍在测试中、与视频教程可能不符。
         * <p>它<b>不是</b>正式步骤：不占 {@link GameState#STEPS} 的名额，
         * 进度条在这一页仍处于「未展开」，往回翻一步是欢迎页。
         */
        BETA_NOTICE,
        /** 正式步骤。 */
        STEP,
        /** 结束页。 */
        FINISH
    }

    private final Position position;
    /** {@link Position#STEP} 时有效，取值 1..{@link GameState#STEPS}。 */
    private final int step;

    /**
     * 第 1 步（选提供商）当前选中的下拉框文字，{@code null} 表示还是「（请选择）」。
     * <p>做成静态：下拉框的选择要能跨页保存——玩家往下翻再翻回来、
     * 或者去了 Ollama 配置页再回来，都不该回到「（请选择）」。
     * 静态值只在文件末尾的 setter 里写，和进度条那组动画状态是同一套做法。
     */
    private static String pickedProvider = null;

    /**
     * 第 1 步「自定义」填的 Endpoint。同样是静态，理由同上，
     * 而且比选中项更需要保住：那是一段手打出来的地址。
     */
    private static String customEndpoint = "";

    /**
     * 第 2 步填的 API Key。同样做成静态：这一步翻到第 3 步再翻回来，
     * 刚填的 Key 不该被清掉。
     * <p>只在内存里保存，落盘由「验证通过」或「点继续」触发。
     */
    private static String apiKeyText = "";

    /**
     * 第 2 步的校验结论。
     * <p>做成静态而不只跟着界面实例走：翻页会重建界面，若结论跟着实例，
     * 从第 3 步翻回第 2 步时边框颜色和结论行会一片空白，
     * 玩家得再等两秒才知道这个 Key 到底行不行。
     */
    private static ApiKeyValidator.Result apiKeyCheck = null;

    /**
     * Key 上一次被接受时的内容。
     * <p>用来判断「结论还能不能代表现在输入框里的内容」：
     * 玩家在绿了之后又删掉几个字符，那份绿色的结论就该失效，
     * 不能继续拿它当权限放行「继续」。
     */
    private static String checkedApiKey = null;

    /**
     * 第 2 步的 API Key 输入框。
     * <p>它只在第 2 步存在，其余页恒为 {@code null}。
     */
    private EditBox apiKeyBox;

    /**
     * 第 2 步里玩家是否已经点过「获取！」打开过开放平台。
     * <p>做成静态：进度条往前走的效果翻页回来还得认账。
     */
    private static boolean registerLinkOpened = false;

    /** 第 2 步输入框右边的功能按钮（📋 粘贴 / × 清空）的引用。 */
    private Button keyActionButton;

    /** 第 2 步的代理配置面板。 */
    private ProxyPanel proxyPanel;

    /**
     * 本轮引导是否已经从 Verity 配置里补过各步骤的选择。
     * <p>只补一次：补完之后玩家在同一轮里的改动必须保持权威，
     * 不能被配置里的旧值反复盖回去。
     */
    private static boolean stepAnswersRestored = false;

    /**
     * 正在把清洗后的 Key 写回输入框。
     * <p>{@link EditBox#setValue} 会同步回调 responder，不清掉的话会在
     * {@link #onApiKeyEdited} 里递归一圈。
     */
    private boolean sanitizingApiKey = false;

    /** 主按钮（开始 / 确认 / 继续 / 完成）的引用：第 2 步要按 Key 的结论置灰。 */
    private GuideButton mainButton;

    /**
     * 入场位移用的控件基准位置。
     * <p>键是控件对象本身，值是它在布局里的最终 (x, y)。每帧按入场进度
     * 给控件设置「基准 + 偏移」，所以必须记住基准，不能就地累加。
     * <p>只收中部按钮与左上角元素；其它控件（输入框、表格等）不参与位移。
     */
    private final java.util.Map<net.minecraft.client.gui.components.AbstractWidget, int[]> introBase =
            new java.util.IdentityHashMap<>();

    // ================= 第 3 步：选模型 =================

    /**
     * 第 3 步的模型表。
     * <p>做成静态：翻到第 3 步再翻回来，玩家刚选好的模型与排序方式不该被清掉。
     * 只在 {@link #resetStepAnswers()} 里重建。
     */
    private static ModelTablePanel modelPanel = null;

    /** 第 3 步右上角的「高级模式」勾选框。 */
    private AdvancedCheckbox advancedCheckbox = null;

    /**
     * 第 3 步已经写进配置的那个模型值。
     * <p>用来判断「玩家的选择变了没有」：变了就立刻写，没变就什么都不做。
     * {@code null} 表示这一步里还没写过任何东西。
     */
    private String appliedModel = null;

    /** 与 {@link #appliedModel} 配套的 {@code useCustomAiModel} 值。 */
    private boolean appliedCustomModel = false;

    /** 正在等待防抖的模型值（自定义输入框打字时用）；{@code null} 表示没有在等。 */
    private String pendingModel = null;
    private boolean pendingCustomModel = false;
    /** 上面那个值最后一次变化的时间戳。 */
    private long modelEditAtMs = 0L;

    /**
     * 第 3 步的模型清单。{@code null} 表示还没加载过。
     * <p>清单来自第 2 步验 Key 时落盘的 {@code .cache/verity_plus/ai_models.json}，
     * 每次到达这一步还会再拉一次（见 {@link #refreshModelEntries()}）。
     */
    private static List<ModelCatalog.Entry> modelEntries = null;

    /**
     * 模型清单的刷新状态。
     * <p>到达第 3 步时会重新拉一次清单，拉到之前先用磁盘上那份顶上。
     * 只有「正在拉」与「拉失败但还剩旧数据」需要让玩家知道——
     * 否则他会以为自己看到的就是最新的。
     */
    private enum ModelRefreshState {
        /** 还没发起过。 */
        IDLE,
        /** 正在请求。 */
        LOADING,
        /** 拿到了新清单。 */
        READY,
        /** 请求失败，仍在用磁盘上的旧清单。 */
        FAILED,
        /** 没条件刷新（缺 Key 或 Base URL），直接用磁盘上的。 */
        SKIPPED
    }

    /** 当前的刷新状态；静态，翻页回来时保持。 */
    private static ModelRefreshState modelRefreshState = ModelRefreshState.IDLE;

    /** 第 3 步的顶部正文。 */
    


    /** 等到点要发起的 Key 校验的时间戳；{@code <= 0} 表示当前没有排队的校验。 */
    private long pendingKeyCheckAt = 0L;
    /** 排队那次校验的代号，用于丢弃过期结果。 */
    private int pendingKeyGeneration = -1;
    /** 排队那次校验要用的 Base URL。 */
    private String pendingKeyBaseUrl = "";
    /** 排队那次校验要用的 Key。 */
    private String pendingKeyValue = "";
    /** 排队那次校验是否走 Gemini 的 {@code ?key=} 鉴权。 */
    private boolean pendingKeyGemini = false;

    /**
     * 第 2 步里几个「[点击此处]」的可点区域。
     * <p>每帧渲染时重算，点击时按顺序比对；没有画出来的链接区域是空的，
     * 所以不会出现「看不见却点得到」的情况。
     */
    private int[] keyStatusLink = new int[4];
    private int[] keyRegisterLink = new int[4];

    /**
     * 结束引导后要做的事（回到来处）；为 {@code null} 表示直接关掉回游戏。
     * <p>用回调而不是直接引用 Verity 的配置界面：让依赖保持单向
     * {@code client → screen}，{@code GuideScreen} 不必知道配置界面怎么构造。
     */
    private final Runnable onFinished;

    // ---------- 进度条运行时状态 ----------

    /** 进度条是否已经展开（点了「开始」之后为 true）。 */
    private boolean barExpanded = false;

    /**
     * 进度条<b>当前实际显示</b>的份数，由 {@link #tickBarAnimation()} 逐帧算出。
     * <p>故意做成静态：翻页会重建 {@link GuideScreen} 实例，若跟着实例走，
     * 每翻一页都会从目标值重新开始，看起来像「瞬移 + 重放」。
     * 放在类级别就能跨页面连续动画。
     */
    private static float shownSubSteps = 0.0f;
    /** 上一帧的时间戳。 */
    private static long lastAnimFrameMs = 0L;

    // 补间状态：从 animFrom 缓出到 animTo
    private static float animFrom = 0.0f;
    private static float animTo = 0.0f;
    private static long animStartMs = 0L;
    private static boolean animating = false;

    /** 出现动画的起始时间：点「开始」后首次绘制时记下。 */
    private static long appearStartMs = 0L;

    /**
     * 入场遮罩的起始时间；0 表示本轮不播（或还没开始计时）。
     * <p>与 {@link #appearStartMs} 分开存：进度条的出现动画每翻一页都会重播
     * （那是它的设计），而遮罩只在整个引导的入口处播一次。
     */
    private static long fadeInStartMs = 0L;

    /**
     * 已请求淡入、但还没画出第一帧。
     * <p>置位在 {@link #beginFadeIn()}（init 里），清在 {@link #fadeInAlpha()} 的
     * 第一次调用——那一帧才记 {@link #fadeInStartMs}。
     *
     * <p><b>为什么不能一请求就计时：</b>实测日志显示 init() 到引导第一帧之间
     * 隔了整整一秒多（Verity 开场动画收尾 + 界面切换），若在 init 里就用
     * {@code System.currentTimeMillis()} 起算，等界面真正画出来时动画已经播完，
     * 表现就是「完全没有淡入」。
     */
    private static boolean fadePending = false;

    /** 遮罩淡出的时长。包级可见：{@code ResumePrompt} 的确认框要按它算延迟。 */
    static final long FADE_IN_MS = 1000L;

    /**
     * 本轮引导里<b>到达过</b>的最高步号（1..STEPS），0 表示还没进过任何一步。
     * <p>与「当前是第几步」区分开：玩家可以点金色细条往回翻，
     * 回去之后后面那些步依然算「到达过」，颜色不该褪掉。
     * <p>同样做成静态，跟随整轮引导存活；{@link #resetBarAnimation()} 会清零。
     */
    private static int maxReachedStep = 0;

    /**
     * 进度条<b>展开</b>动画的时长（毫秒）。
     * <p>这条动画只在第一次显示进度条时播一次，节奏可以慢一些、更有「铺开」的仪式感，
     * 所以用 1000ms 配 {@code LinearOutSlowIn}（先匀速后减速，Material 的标准进场曲线）。
     */
    private static final long BAR_APPEAR_MS = 1000L;

    /**
     * 进度条<b>前进 / 后退</b>动画的时长（毫秒）。
     * <p>用指数缓出：开头极快、末尾极缓，翻页时数字变化立刻可见，尾巴又不会显得生硬。
     */
    private static final long BAR_MOVE_MS = 600L;

    // ---------- 构造 ----------

    /**
     * 本次启动是否还允许播放入场遮罩。
     * <p>遮罩只服务于一个场景：Verity 的 intro 播完、它的黑屏结尾接上引导的淡入。
     * 那只发生在游戏启动后<b>第一次</b>进引导。
     *
     * <p>所以这是个「一次性」开关：默认 {@code true}（本次启动还没播过），
     * 播放后立刻置 {@code false}，之后无论是
     * <ul>
     *   <li>从配置界面的「配置引导」进来，</li>
     *   <li>在 ResumePrompt 里选「继续」或「从头开始」，</li>
     *   <li>引导内部翻页、窗口缩放重建</li>
     * </ul>
     * 都不再播放。
     */
    private static boolean fadeInAvailable = true;

    private GuideScreen(Position position, int step, Runnable onFinished) {
        super(Lang.text("guide.title"));
        this.position = position;
        this.step = Math.max(1, Math.min(GameState.STEPS, step));
        this.onFinished = onFinished;
        // 每个入口（欢迎页 / 续做 / 跳页）都会经过这里，在这里补一次最省事。
        // 必须在构造时就补：init() 里要用 pickedProvider 决定放哪些控件
        restoreAnswersFromConfig();
    }

    /**
     * 欢迎页。
     * <p>每次从欢迎页开始都视为「新的一轮引导」，把进度动画的静态状态清空，
     * 这样再点「开始」时进度条会重新播放出现动画。
     */
    public static GuideScreen start(Runnable onFinished) {
        resetBarAnimation();
        resetStepAnswers();
        return new GuideScreen(Position.START, 1, onFinished);
    }

    /**
     * 从 Verity 的配置里恢复各步骤的选择。
     *
     * <p>这些选择原本只存在静态字段里，重启游戏就全没了：第 1 步退回
     * 「（请选择）」，第 2 步因为拿不到 Base URL 而永远报「无法判断该 API Key
     * 的可用性」。配置本身是落盘的，所以在这里倒推回来。
     *
     * <p>只<b>补空</b>，不覆盖本轮已经选好的值：玩家在同一轮里改过的东西
     * 比配置里的旧值更权威。所以每次补完都把 {@link #stepAnswersRestored} 置上，
     * 一轮里只补一次。
     */
    private static void restoreAnswersFromConfig() {
        if (stepAnswersRestored) return;
        stepAnswersRestored = true;

        VerityConfigManager.ConfigData data = VerityConfigManager.loadVerityConfig();
        if (pickedProvider == null) {
            String label = Providers.inferPickedLabel(data.provider, data.endpoint);
            if (label != null) {
                pickedProvider = label;
                Log.info("[Guide] ANSWERS_RESTORED | LABEL=" + label
                        + " | aiProvider=" + data.provider + " | aiEndpoint=" + data.endpoint);
            }
        }
        // 自定义模式下把上次填的地址也带回来，否则第 2 步照样没有 Base URL
        if (customEndpoint.isEmpty() && Providers.CUSTOM_LABEL.equals(pickedProvider)) {
            customEndpoint = data.endpoint == null ? "" : data.endpoint;
        }
        // Key 也带回来：玩家重启后通常不想再粘一次
        if (apiKeyText.isEmpty() && data.apiKey != null && !data.apiKey.isBlank()) {
            apiKeyText = data.apiKey.trim();
        }
    }

    /** 清空进度条的所有动画状态，让下一轮引导从头播放。 */
    private static void resetBarAnimation() {
        shownSubSteps = 0.0f;
        lastAnimFrameMs = 0L;
        animFrom = 0.0f;
        animTo = 0.0f;
        animStartMs = 0L;
        animating = false;
        appearStartMs = 0L;
        maxReachedStep = 0;
    }

    /**
     * 欢迎页，但<b>保留</b>各步骤已经填好的内容。
     * <p>用于第 1 步按「←」退回欢迎页：进度条动画重来一遍没什么损失，
     * 但玩家刚选的提供商不该被抹掉。他再点「开始」时还是原来那一项。
     */
    private static GuideScreen startKeepingAnswers(Runnable onFinished) {
        resetBarAnimation();
        return new GuideScreen(Position.START, 1, onFinished);
    }

    /**
     * 清空各步骤自己记住的填写结果（第 1 步的下拉框与自定义地址）。
     * <p>只在<b>新一轮</b>引导开始时调用：从第 N 步按「←」退回第 N-1 步不算新一轮，
     * 那时玩家的选择必须还在。
     */
    private static void resetStepAnswers() {
        pickedProvider = null;
        customEndpoint = "";
        apiKeyText = "";
        apiKeyCheck = null;
        checkedApiKey = null;
        registerLinkOpened = false;
        // 第 3 步：旧的模型表与选中项都作废，重新加载清单
        modelPanel = null;
        modelEntries = null;
        modelRefreshState = ModelRefreshState.IDLE;
        // 新一轮：允许再从配置里补一次
        stepAnswersRestored = false;
    }
    /**
     * 「从头开始」：清掉所有跨页存活的答案，连「从配置回填」也一并关掉。
     *
     * <p>光调 {@link #resetStepAnswers()} 不够：那只清内存，下一次进入任一步时
     * {@code restoreAnswersFromConfig()} 又会把<b>配置文件里的旧值</b>读回来，
     * 于是玩家每走一步看到的都是上次填好的东西。
     * 所以这里在清内存的同时，把 {@code stepAnswersRestored} 置上，
     * 让这一轮不再从配置回填——真正的「空白开始」。
     *
     * <p>配置文件本身由 {@code VerityConfigManager.resetAiAndVoiceSettings()} 清。
     */
    public static void resetAnswersForFreshStart() {
        resetStepAnswers();
        // 这一轮不许回填：配置已经被清空，剩下的只有玩家新填的
        stepAnswersRestored = true;
        // 进度条动画也回到起点，否则会从上次的进度开始播
        resetBarAnimation();
        Log.info("[Guide] FRESH_START | ANSWERS_CLEARED");
    }

    /** 第 {@code step} 步（1 起算）。 */
    public static GuideScreen step(int step, Runnable onFinished) {
        return new GuideScreen(Position.STEP, step, onFinished);
    }

    /**
     * 第 1 步：选提供商。
     * <p>从别的界面（Ollama 配置页、导入旧存档）回来时用这个，
     * 它<b>不</b>清空已选中的提供商——玩家回来看的就是他刚才选的那一项。
     */
    public static void openStep1(Runnable onFinished) {
        Minecraft.getInstance().setScreen(step(1, onFinished));
    }

    /** 结束页。 */
    public static GuideScreen finish(Runnable onFinished) {
        return new GuideScreen(Position.FINISH, 1, onFinished);
    }

    // ---------- 入口 ----------

    /**
     * 从欢迎页开始，用于首次启动。
     * <p>不传 {@code onFinished}：首次启动进来的引导，退出时回<b>游戏主界面</b>，
     * 不该跳到配置页面。只有从配置界面点「配置引导」进来的那条路
     * （{@link #openFrom}）才会把配置界面作为来处。
     */
    public static void openFromStart() {
        Minecraft.getInstance().setScreen(start(null));
    }

    /**
     * 请求播放一次入场遮罩淡出，并把「本次启动已用掉」记上。
     * <p>只该由 {@link #init()} 在 {@link #fadeInAvailable} 为真时调用。
     * <p><b>这里不记起始时间</b>，只置 {@link #fadePending}：真正的计时在
     * 第一帧渲染时才开始（原因见该字段的注释）。
     */
    private static void beginFadeIn() {
        fadePending = true;
        fadeInStartMs = 0L;
        fadeInAvailable = false;
    }

    /**
     * 关闭本次启动剩余的入场遮罩。
     * <p>从配置界面或 ResumePrompt 进引导时调用：那两种情况玩家已经在游戏里、
     * 界面之间是正常切换，再挡一层黑幕属于多余动效。
     */
    public static void suppressFadeIn() {
        fadeInAvailable = false;
        fadePending = false;
        fadeInStartMs = 0L;
    }

    /** 反射调 {@code VerityConfigScreenFactory.create(null)}；失败返回 {@code null} 表示回游戏。 */
    private static Screen buildVerityConfig() {
        try {
            Class<?> factory = Class.forName("com.cb2495.verityplus.client.config.VerityConfigScreenFactory");
            Object built = factory.getMethod("create", Screen.class).invoke(null, (Object) null);
            return built instanceof Screen screen ? screen : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.warn("[Guide] OPEN_CONFIG_FAILED | ERROR=" + e);
            return null;
        }
    }

    /**
     * 用状态文件里记录的页打开，用于「上次的配置未完成」。
     * <p>状态里记的是 {@code guide_step_N}，这里还原成对应的页面对象。
     */
    public static void openResume() {
        Minecraft.getInstance().setScreen(fromCurrentPage(null));
    }

    /**
     * 从配置界面主动进入引导，结束后执行 {@code onFinished} 回到来处。
     * <p>用于 AI 设置里的「配置引导」按钮。
     * <p>参数 {@code caller} 只是为了与 YACL 的回调签名对齐，实际不使用——
     * 它给的那个界面实例在关闭后无法复用，调用方应传一个重建界面的动作进来。
     * <p>从欢迎页开始：玩家是主动选择「重新配一遍」。
     */
    public static void openFrom(Screen caller, Runnable onFinished) {
        // 从配置界面的「配置引导」进来：玩家已经在游戏里，界面间是正常切换，
        // 不该再挡一层黑幕
        suppressFadeIn();
        Minecraft.getInstance().setScreen(start(onFinished));
    }

    /**
     * 按当前记录的状态还原页面。
     * <p>顺序必须与 {@link #init()} 里写状态的那段对应，否则会写串。
     */
    public static GuideScreen fromCurrentPage(Runnable onFinished) {
        if (GameState.atStartPage()) return start(onFinished);
        if (GameState.atFinishPage()) return finish(onFinished);
        return step(GameState.step(), onFinished);
    }

    // ---------- 初始化 ----------

    @Override
    protected void init() {
        super.init();

        // 入场遮罩的触发点放在这里，而不是各个 openXxx 入口里：
        // init() 是每条进入路径都会经过的唯一位置，放这里不会漏。
        //
        // fadeInAvailable 是「本次启动还没播过」的一次性开关（见它的注释）。
        // 播放后立刻置 false，所以：
        //   - 引导内部翻页、窗口缩放重建（init 会重跑）→ 不再播；
        //   - 从配置界面或 ResumePrompt 进引导 → 入口已 suppressFadeIn，不播；
        //   - 只有游戏启动后第一次进引导才会播。
        if (fadeInAvailable) {
            beginFadeIn();
        }

        // 进入本页就落盘：玩家在这里直接关游戏也能正确记住进度。
        // 这段决定了状态文件里写什么，改动时要与 fromCurrentPage 同步。
        // 测试版提醒页与欢迎页写同一种状态（原因见那个 case 的注释），
        // 所以 fromCurrentPage 读回来时它就是欢迎页，不需要单独的入口。
        switch (position) {
            case START -> GameState.enterStart();
            // 测试版提醒页不是正式步骤：记成「还在欢迎页」，玩家在这一页关掉游戏，
            // 下次启动直接重进欢迎页，不会被问「是否继续」（那一页本来就没填任何东西）
            case BETA_NOTICE -> GameState.enterStart();
            case STEP -> GameState.enterStep(step);
            case FINISH -> GameState.enterFinish();
        }

        int buttonY = this.height - BUTTON_BOTTOM_MARGIN;

        // 左上角「←」：每一页都有。欢迎页上它没有上一页，等同「跳过」。
        // 从左边缘滑入：记下最终位置，每帧按入场进度加偏移。
        // 测试版提醒页的上一页是欢迎页，所以它的 tooltip 与第 1 步一样写「上一步」，
        // 不需要为它单开一个分支
        registerIntroWidget(this.addRenderableWidget(Button.builder(Component.literal("←"), btn -> prev())
                .pos(BACK_BUTTON_MARGIN, BACK_BUTTON_MARGIN)
                .size(BACK_BUTTON_WIDTH, BACK_BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.literal(
                        position == Position.START ? Lang.text("guide.back.skip").getString() : Lang.text("guide.back.prev").getString())))
                .build()), true);
        // 主按钮文案随页面变化：
        //   欢迎页「开始」→ 测试版提醒页「确定」→ 中间各步「继续」→ 结束页「完成」
        Component mainLabel = switch (position) {
            case START -> Lang.text("guide.button.start");
            case BETA_NOTICE -> Lang.text("guide.button.ok");
            case STEP -> step == STEP_PROVIDER ? Lang.text("guide.button.confirm") : Lang.text("guide.button.next");
            case FINISH -> Lang.text("guide.button.finish");
        };

        int centerX = (this.width - BUTTON_WIDTH) / 2;
        // 欢迎页的按钮竖排成一列（从上到下：开始 → 跳过 → 导入旧存档），
        // 整列以 buttonY 为底向上排，这样按钮增删都不会让这一组跑偏
        boolean showSkip = position == Position.START;
        boolean showImport = position == Position.START && canImportLegacy();

        // 欢迎页的按钮竖排成一列（自上而下：开始 → 跳过 → 导入旧存档）。
        // 用固定的三行坐标，而不是互相减来减去：
        // 导入旧存档在最底行，跳过在它上面一行，开始在再上面。
        // 这样按钮增删时只需改一个常量，不会再出现两个按钮算到同一个 y。
        int importY = buttonY;
        int skipY = buttonY - (BUTTON_HEIGHT + BUTTON_GAP);
        int startY = buttonY - (BUTTON_HEIGHT + BUTTON_GAP) * 2;

        // 没装 Modpack Helper 时最底下没有「导入旧存档」，整列往上补一行，
        // 让「跳过」落到最底行、「开始」落在它上面
        if (showSkip && !showImport) {
            skipY = buttonY;
            startY = buttonY - (BUTTON_HEIGHT + BUTTON_GAP);
        }

        // 结束页：「完成」与副按钮「进入 Verity JE 配置页面」左右并排，整组居中。
        // 主按钮占左半边，于是它的 x 不再是屏幕中线居中。
        boolean showOpenConfig = position == Position.FINISH;
        int finishLeftX = showOpenConfig
                ? this.width / 2 - (FINISH_BUTTON_WIDTH * 2 + BUTTON_GAP) / 2
                : centerX;

        int mainY = showSkip ? startY : buttonY;

        // 主按钮用自定义子类：它能在「条件不满足」时画成灰的、悬停给出原因，
        // 同时仍然接收点击（原版的 active=false 会让按钮完全不响应鼠标，
        // 玩家点了没反应、也说不清为什么）
        this.mainButton = new GuideButton(finishLeftX, mainY, showOpenConfig ? FINISH_BUTTON_WIDTH : BUTTON_WIDTH,
                BUTTON_HEIGHT, mainLabel, btn -> next());
        // 从下边缘浮出
        registerIntroWidget(this.addRenderableWidget(this.mainButton), false);

        if (showOpenConfig) {
            registerIntroWidget(this.addRenderableWidget(Button.builder(
                            Lang.mutable("guide.button.open_config").withStyle(ChatFormatting.WHITE),
                            btn -> openVerityConfig())
                    .pos(finishLeftX + FINISH_BUTTON_WIDTH + BUTTON_GAP, mainY)
                    .size(FINISH_BUTTON_WIDTH, BUTTON_HEIGHT).build()), false);
        }

        if (showSkip) {
            // 原版按钮本身就是灰底，这里把文字改成白色
            registerIntroWidget(this.addRenderableWidget(Button.builder(
                            Lang.mutable("guide.button.skip").withStyle(ChatFormatting.WHITE), btn -> skip())
                    .pos(centerX, skipY)
                    .size(BUTTON_WIDTH, BUTTON_HEIGHT).build()), false);
        }

        // 「导入旧存档」由 Modpack Helper 提供；没装那个模组时这一项连文案都不该出现
        if (showImport) {
            registerIntroWidget(this.addRenderableWidget(Button.builder(
                            Lang.mutable("guide.button.import_legacy").withStyle(ChatFormatting.GRAY), btn -> importLegacy())
                    .pos(centerX, importY).size(BUTTON_WIDTH, BUTTON_HEIGHT).build()), false);
        }

        // 第 1 步自己的控件：提供商下拉框、Ollama 入口、自定义 Endpoint 输入框
        if (position == Position.STEP && step == STEP_PROVIDER) {
            initProviderPicker();
        }

        // 第 2 步自己的控件：API Key 输入框、右侧的「粘贴 / 清空」按钮
        if (position == Position.STEP && step == STEP_API_KEY) {
            initApiKeyStep(buttonY);
        }

        // 第 3 步自己的控件：搜索框、搜索按钮、表格里的自定义输入框
        if (position == Position.STEP && step == STEP_MODEL) {
            initModelStep();
        }

        // 进度条要等点了「开始」才出现；欢迎页上它一直处于未展开状态。
        // 出现动画只在真正第一次显示时播一次（appearStartMs 由 appearProgress 首帧设置），
        // 之后翻页走的是绿条推进动画，不会再「重新长一遍」。
        barExpanded = position != Position.START && position != Position.BETA_NOTICE;

        // 记录到达过的最远步骤：金色细条据此上色，往回翻也不会褪色
        if (position == Position.STEP) {
            maxReachedStep = Math.max(maxReachedStep, step);
        } else if (position == Position.FINISH) {
            maxReachedStep = GameState.STEPS;
        }
    }

    // ---------- 流程 ----------

    private void prev() {
        Minecraft mc = Minecraft.getInstance();
        switch (position) {
            case START -> {
                // 欢迎页没有上一页：等同「跳过」
                skip();
                return;
            }
            case BETA_NOTICE -> {
                // 上一页是欢迎页。与第 1 步退回欢迎页同理，不能走 start()：
                // 那个工厂会清空各步骤的填写结果
                mc.setScreen(GuideScreen.startKeepingAnswers(onFinished));
                return;
            }
            case STEP -> {
                if (step > 1) {
                    mc.setScreen(GuideScreen.step(step - 1, onFinished));
                } else {
                    // 第 1 步的上一页是欢迎页。
                    // 这里不能走 start()：那个工厂会清空各步骤的填写结果，
                    // 玩家只是退回欢迎页看一眼，再点「开始」时选择必须还在。
                    mc.setScreen(GuideScreen.startKeepingAnswers(onFinished));
                }
                return;
            }
            case FINISH -> {
                mc.setScreen(GuideScreen.step(GameState.STEPS, onFinished));
                return;
            }
        }
    }

    private void next() {
        Minecraft mc = Minecraft.getInstance();
        switch (position) {
            // 欢迎页点「开始」：装了 Modpack Helper 就先过一遍测试版提醒，
            // 否则直接进第 1 步（见 betaNoticeNeeded 的说明）
            case START -> mc.setScreen(betaNoticeNeeded()
                    ? new GuideScreen(Position.BETA_NOTICE, 1, onFinished)
                    : GuideScreen.step(1, onFinished));
            case BETA_NOTICE -> mc.setScreen(GuideScreen.step(1, onFinished));
            case STEP -> {
                if (step == STEP_PROVIDER) {
                    // 条件不满足时按钮本来就画成灰的、悬停有 tooltip 说明原因。
                    // 这里再拦一次是防御：玩家可能用键盘回车之类别的路子触发
                    String reason = providerStepBlockReason();
                    if (reason != null) {
                        Log.debug("[Guide] CONFIRM_BLOCKED | BY=PROVIDER_STEP | REASON=" + reason);
                        showProviderHint(reason, COLOR_WARN);
                        return;
                    }
                    if (!commitProviderChoice()) return;
                }
                if (step == STEP_API_KEY && !commitApiKey()) return;
                if (step == STEP_MODEL) {
                    String reason = modelBlockReason();
                    if (reason != null) {
                        Log.debug("[Guide] CONFIRM_BLOCKED | BY=MODEL_STEP | REASON=" + reason);
                        return;
                    }
                    if (!commitModel()) return;
                }
                if (step >= GameState.STEPS) {
                    mc.setScreen(GuideScreen.finish(onFinished));
                } else {
                    mc.setScreen(GuideScreen.step(step + 1, onFinished));
                }
            }
            case FINISH -> finish();
        }
    }

    private void skip() {
        finish();
    }

    // ================= 第 1 步：选提供商 =================

    /** 第 1 步的步号。 */
    private static final int STEP_PROVIDER = 1;

    /** 第 2 步的步号：填 API Key。 */
    private static final int STEP_API_KEY = 2;

    /** 第 3 步的步号：选模型。 */
    private static final int STEP_MODEL = 3;

    /** 第 1 步 Endpoint 输入框的提示文字（原版提示与聚焦时补画的那份共用）。 */
    

    /** 第 1 步的标题。 */
    

    /**
     * 列表左右两侧与屏幕边缘的留白。
     * <p>置 0：表格横跨整个屏幕宽度，只留 1px 给边框不掉出屏幕。
     */
    private static final int PICKER_SIDE_MARGIN = 1;
    /** 左列（提供商名）占的宽度，右列从这条竖线之后开始。 */
    private static final int PICKER_NAME_WIDTH = 90;
    /** 表头高度。 */
    private static final int PICKER_HEADER_HEIGHT = 14;
    /** 一项（一个「块」）的内容行高，不含块与块之间的空隙。 */
    private static final int PICKER_ROW_HEIGHT = 16;
    /** 块与块之间的空隙：每项独立成框，靠空隙拉开距离。 */
    private static final int PICKER_ROW_GAP = 3;
    /** 左列文字距左边缘的内边距。 */
    private static final int PICKER_TEXT_INSET = 4;
    /** 滚动条宽度。 */
    private static final int PICKER_SCROLL_WIDTH = 4;

    /** 一项占的总高度：内容 + 下方空隙。 */
    private static final int PICKER_ITEM_HEIGHT = PICKER_ROW_HEIGHT + PICKER_ROW_GAP;

    /** 提示文字的颜色：正常（中性）、警告（红）、成功（绿）。 */
    private static final int COLOR_NEUTRAL = 0xFFAAAAAA;
    private static final int COLOR_WARN = 0xFFFF5555;
    private static final int COLOR_OK = 0xFF55FF55;

    /** 表格底色、边框与项底色。 */
    private static final int COLOR_LIST_BG = 0xC0000000;
    private static final int COLOR_LIST_BORDER = 0xFFAAAAAA;
    private static final int COLOR_ITEM_BG = 0xFF1E1E1E;
    private static final int COLOR_ITEM_BORDER = 0xFF777777;
    private static final int COLOR_ROW_SELECTED = 0xFF4CAF50;

    // ---------- 自定义网址校验的配色 ----------
    /** 通过：绿。 */
    private static final int COLOR_CHECK_OK = 0xFF55FF55;
    /** 格式错 / 404 / 403：红。 */
    private static final int COLOR_CHECK_ERROR = 0xFFFF5555;
    /** 只是提醒：橙。 */
    private static final int COLOR_CHECK_WARN = 0xFFFFAA00;
    /** 正在验证：黄。 */
    private static final int COLOR_CHECK_PENDING = 0xFFFFFF55;
    /** 「点击此处」超链接：青色。 */
    private static final int COLOR_RETRY_LINK = 0xFF55FFFF;

    /** 校验图标与后面文字的间隙。图标宽度由字体实测，不再写死。 */
    private static final int CHECK_ICON_GAP = 3;

    /** 「自定义」的 Endpoint 输入框，渲染与按键判断都要用。 */
    private EditBox endpointBox;

    /**
     * 第 1 步当前要显示的提示文字与颜色。
     * <p>没有提示时它就是一条空的占位，占据同一行高度——
     * 否则提示一出现就会把下面的按钮往下顶，点「确认」时按钮会在脚下跳走。
     */
    private String providerHint = "";
    private int providerHintColor = COLOR_NEUTRAL;

    /** 列表滚动偏移（像素）。 */
    private int pickerScroll = 0;

    /** 是否正在拖动第 1 步列表的滚动条。 */
    private boolean pickerDraggingScroll = false;

    /** 「点击此处」链接在屏幕上的区域，render 时更新，点击时读取。 */
    private int ollamaLinkLeft = 0;
    private int ollamaLinkRight = 0;
    private int ollamaLinkTop = 0;
    private int ollamaLinkBottom = 0;

    /** 当前是「自定义」：右侧说明换成了 Endpoint 输入框。 */
    private boolean customMode() {
        return Providers.CUSTOM_LABEL.equals(pickedProvider);
    }

    // ---------- 自定义 Endpoint 的校验状态 ----------

    /**
     * 校验结论的图标。
     * <p>直接用字体里现成的符号（{@code √ × ●}），不手画像素。
     * 这三个字符都在原版中文字体里，渲染出来清晰且大小自动跟随字号。
     */
    private enum Mark {
        /** 绿钩。 */
        CHECK("√"),
        /** 红叉。 */
        CROSS("×"),
        /** 橙点。 */
        DOT_WARN("●"),
        /** 黄点。 */
        DOT_PENDING("●");

        /** 显示的符号。 */
        private final String symbol;

        Mark(String symbol) {
            this.symbol = symbol;
        }

        String symbol() {
            return symbol;
        }
    }

    /** 校验当前状态；{@code null} 表示还没开始检查（或不需要检查）。 */
    private EndpointValidator.Result endpointCheck = null;

    /** 上一次输入的时间戳，用于「停止输入 2 秒后再探活」的防抖。 */
    private long lastEndpointEditMs = 0L;

    /** 到点要发起的探活时间戳；{@code <= 0} 表示当前没有排队的探活。 */
    private long pendingProbeAt = 0L;
    /** 排队那次探活的代号，用于丢弃过期结果。 */
    private int pendingProbeGeneration = -1;
    /** 排队那次探活要查的地址。 */
    private String pendingProbeEndpoint = "";

    /**
     * 结论里「[点击此处]重新尝试」的可点区域，渲染时更新、点击时读取。
     * <p>四个元素依次是 {@code left, right, top, bottom}，与第 2 步的几个链接同一套存法。
     */
    private final int[] retryLink = new int[4];

    /**
     * 重新安排一次校验。
     * <p>先做格式判断（瞬时），格式对了才进入「等输入停止 → 后台探活」的流程。
     * <p>每次调用都会作废在途请求，避免先发的慢请求盖掉新结果。
     */
    private void scheduleEndpointCheck() {
        lastEndpointEditMs = System.currentTimeMillis();
        // 作废在途请求：序号一变，旧结果回来时会被丢掉
        int generation = EndpointValidator.invalidate();

        String text = endpointBox != null ? endpointBox.getValue().trim() : customEndpoint.trim();
        EndpointValidator.Result formatProblem = EndpointValidator.checkFormat(text);
        if (formatProblem != null) {
            // 格式就不对，不必发请求
            endpointCheck = formatProblem;
            return;
        }
        if (text.isEmpty()) {
            // 空地址：不报错也不探活
            endpointCheck = null;
            return;
        }
        // 格式没问题：先挂上「正在验证」，等 2 秒后再真正发请求
        endpointCheck = new EndpointValidator.Result(
                EndpointValidator.Level.PENDING, Lang.text("guide.endpoint.pending"), false);
        pendingProbeAt = lastEndpointEditMs + EndpointValidator.DEBOUNCE_MS;
        pendingProbeGeneration = generation;
        pendingProbeEndpoint = text;
    }

    /**
     * 防抖到点后发起后台探活。
     * <p>放在 {@code tick()} 里而不是用定时器线程：界面关闭后不该再发请求，
     * 挂在界面的 tick 上天然具备这个生命周期。
     */
    private void tickEndpointCheck() {
        if (pendingProbeAt <= 0L) return;
        if (System.currentTimeMillis() < pendingProbeAt) return;

        int gen = pendingProbeGeneration;
        String endpoint = pendingProbeEndpoint;
        pendingProbeAt = 0L;
        pendingProbeGeneration = -1;
        pendingProbeEndpoint = "";

        // 期间又输入过：这次探活已经作废
        if (gen != EndpointValidator.currentGeneration()) return;

        EndpointValidator.probeAsync(endpoint, gen, result -> endpointCheck = result);
    }

    /** 立刻重试（点「[点击此处]重新尝试」）。 */
    private void retryEndpointCheck() {
        scheduleEndpointCheck();
        // 跳过 2 秒防抖：玩家已经明确要求重试，不该再等
        pendingProbeAt = System.currentTimeMillis();
    }

    /**
     * 第 1 步现在为什么不能继续；能继续时返回 {@code null}。
     *
     * <p>这个字符串同时驱动两处：按钮画成灰的、以及悬停时 tooltip 的内容。
     * 两处共用一个来源，就不会出现「按钮是灰的但 tooltip 说不出原因」
     * 或者「tooltip 说的和实际拦人的条件不一致」。
     *
     * <p>不再提供 Ctrl 强制通过：按钮一灰，玩家就没有「绕过去」这个选项了，
     * 明确拦住、讲清原因比留一条隐蔽的后路更好。
     */
    private String providerStepBlockReason() {
        if (!providerChosen()) {
            return Lang.text("guide.block.no_provider").getString();
        }
        if (!customMode()) return null;

        String endpoint = endpointBox != null ? endpointBox.getValue().trim() : customEndpoint.trim();
        if (endpoint.isEmpty()) {
            return Lang.text("guide.block.no_endpoint").getString();
        }
        if (endpointCheck == null) return null;
        return switch (endpointCheck.level()) {
            case PENDING -> Lang.text("guide.block.endpoint_pending").getString();
            case ERROR -> Lang.text("guide.endpoint.failed_prefix").getString()
                    + endpointCheck.message().getString();
            // WARN / OK 都放行：橙色的「说不准」不该把玩家卡死在这一页
            default -> null;
        };
    }

    /** 点击是否落在「[点击此处]重新尝试」上。 */
    private boolean retryLinkClicked(double mouseX, double mouseY) {
        return linkHit(retryLink, mouseX, mouseY);
    }

    /** 已经选好了提供商（「（请选择）」不算）。 */
    private boolean providerChosen() {
        return pickedProvider != null && !Providers.PICKER_PLACEHOLDER.equals(pickedProvider);
    }

    /**
     * 第 1 步的控件布局。
     * <p>表格是自绘的（见 {@link #renderProviderList}），这里只放真正需要
     * 事件系统的控件：自定义模式的 Endpoint 输入框。
     * <p>「确认」不在这里建——它由 {@code init()} 统一创建为主按钮，
     * 这样条件不满足时才能变灰并给出说明（见 {@link GuideButton}）。
     * <p>原来那个 240px 宽的下拉框铺不满屏幕，换成了一整块两列的滚动表格。
     */
    private void initProviderPicker() {
        // 自定义模式：输入框<b>盖住「自定义」那一项的介绍文字</b>，
        // 位置和长度都与右列完全一致，看起来像那一行的介绍变成了输入框
        if (customMode()) {
            // 左缘给 descX：保持 bordered 为 true，文字自带 4px 内边距，
            // 所以控件左缘比文字起点再左 4px，正好与其它行的介绍对齐
            int boxLeft = pickerDescX() - 4;
            int boxRight = pickerRowRight() - 1;
            int boxWidth = Math.max(40, boxRight - boxLeft);
            // 自带边框换成绿色的变体：原版的白框压在绿色选中框里会像「框中框」
            EditBox box = new GreenBorderedEditBox(this.font, boxLeft, customBoxY(), boxWidth,
                    PICKER_ROW_HEIGHT, Component.literal("AI Endpoint"));
            box.setMaxLength(512);
            box.setValue(customEndpoint);
            box.setHint(Lang.mutable("guide.endpoint.hint")
                    .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
            // 聚焦且为空时由 GreenBorderedEditBox 补画同一句（原版只在未聚焦时画提示）
            GreenBorderedEditBox.setFocusedHint(Lang.mutable("guide.endpoint.hint").getString());
            box.setResponder(this::onCustomEndpointEdited);
            this.endpointBox = box;
            this.addRenderableWidget(box);
        } else {
            this.endpointBox = null;
        }

        // 注意：这里<b>不要</b>再建一个「确认」按钮。
        // init() 里已经建好主按钮（GuideButton），位置就是这一行；
        // 再建一个会把那个能变灰、带说明的按钮完全盖住——
        // 玩家看到的是这个普通按钮，条件不满足时它当然不会变灰。
    }

    /**
     * 自定义模式下输入框的 Y：与「自定义」那一项的介绍文字同高。
     * <p>输入框把这行介绍覆盖掉，所以它的 Y 就是那一项的内容行起点。
     * <p>滚动时「自定义」可能被滚出可视区，那时把 Y 夹到表格内，
     * 免得输入框跑到表格外面的标题或按钮上——它是个真控件，
     * 藏起来会变成一个看不见却还能聚焦的幽灵。
     */
    private int customBoxY() {
        int rows = pickerItems().size();
        int rowTop = pickerRowsTop() + (rows - 1) * PICKER_ITEM_HEIGHT - pickerScroll;
        int minY = pickerRowsTop();
        int maxY = pickerListBottom() - 1 - PICKER_ROW_HEIGHT;
        return Math.max(minY, Math.min(maxY, rowTop));
    }

    /**
     * 界面语言是不是中文（简体或繁体都算）。
     *
     * <h3>为什么繁体也算</h3>
     * 这个判断只用来决定「国内用不了的那几家排后面」这个顺序。
     * 繁体玩家的处境与简体玩家完全一样——他们也在找能直接用的提供商，
     * 按英文环境给原始顺序反而更差。
     * <p>用前缀判断，不参与任何配置写入。
     */
    private static boolean isChineseUi() {
        String code = Minecraft.getInstance().getLanguageManager().getSelected();
        return code != null && code.startsWith("zh");
    }

    /** 当前语言下列表里要显示的全部项目。 */
    private static List<Providers.PickerOption> pickerItems() {
        return Providers.pickerOptions(isChineseUi());
    }

    /** 第 1 步的问题行 Y。 */
    private int providerQuestionY() {
        return titleRowY() + this.font.lineHeight + 24;
    }

    /** 表格左边缘：左右各留 {@link #PICKER_SIDE_MARGIN}，铺满大半个屏幕。 */
    private int pickerLeft() {
        return PICKER_SIDE_MARGIN;
    }

    /** 表格右边缘。 */
    private int pickerRight() {
        return this.width - PICKER_SIDE_MARGIN;
    }

    /** 左列文字的起点（也是整行的左内边距）。 */
    private int pickerNameX() {
        return pickerLeft() + PICKER_TEXT_INSET;
    }

    /** 右列文字的起点：左列宽度之后。 */
    private int pickerDescX() {
        return pickerLeft() + PICKER_TEXT_INSET + PICKER_NAME_WIDTH;
    }

    /** 表格内容区（不含滚动条）的右边界。 */
    private int pickerRowRight() {
        return pickerRight() - PICKER_SCROLL_WIDTH - 1;
    }

    /** 表格顶端。 */
    private int pickerTop() {
        return providerQuestionY() + this.font.lineHeight + 12;
    }

    /**
     * 表格可视高度。
     * <p>铺满「表头下方 ~ 按钮上方」之间的空间：这一页只有这一块内容，
     * 固定高度会在底部留一大片空白。
     * <p>块数取整后把不足一块的余数也算进来，否则表格底边会比可用空间
     * 短一截、露出一条背景色。滚动与命中判定用的都是「整块」，
     * 这里多出来的零点几块只会表现为最后一项下方的一小段空白。
     * <p>自定义模式的输入框是<b>盖在</b>「自定义」那一项上的，不额外占高度。
     */
    private int pickerVisibleHeight() {
        int available = pickerBottomMax() - pickerRowsTop();
        // 至少容得下 3 块；正常窗口下 available 远大于此
        return Math.max(3 * PICKER_ITEM_HEIGHT, available);
    }

    /**
     * 表格可用的底端。
     * <p>表格一直铺到「确认」按钮上方，中间只留出 Ollama 链接那一行：
     * 链接已经挪到按钮正上方，提示行在按钮下方，表格下方不再需要预留。
     * <p>多留 4px 是给链接的悬停提示与表格底边框之间的呼吸，
     * 不留的话表格最后一行的边框会与链接文字贴死。
     */
    private int pickerBottomMax() {
        // 下方只有：Ollama 链接一行 + 它到按钮之间的一点空隙
        int below = this.font.lineHeight + 8 + 4;
        return this.height - BUTTON_BOTTOM_MARGIN - below;
    }

    /** 表头下沿：各块从这里开始排。 */
    private int pickerRowsTop() {
        return pickerTop() + PICKER_HEADER_HEIGHT;
    }

    /** 表格底端（含边框）。 */
    private int pickerListBottom() {
        return pickerRowsTop() + pickerVisibleHeight();
    }

    /** 表格内可滚动的最大偏移。 */
    private int pickerMaxScroll() {
        int content = pickerItems().size() * PICKER_ITEM_HEIGHT;
        return Math.max(0, content - pickerVisibleHeight());
    }

    // ---------- 第 1 步滚动条的几何 ----------
    // 绘制、命中判定、拖动三处共用这三个方法。原先绘制那段是就地算的，
    // 命中判定再算一遍的话，两边迟早会对不上（滑块看着在 A 处、点到的却是 B 处）。

    /** 滚动条轨道的左边缘。 */
    private int pickerScrollTrackX() {
        return pickerRight() - PICKER_SCROLL_WIDTH - 1;
    }

    /** 滑块高度。 */
    private int pickerScrollThumbHeight(int trackHeight) {
        int content = pickerItems().size() * PICKER_ITEM_HEIGHT;
        return Math.max(16, trackHeight * pickerVisibleHeight() / Math.max(1, content));
    }

    /** 滑块顶端相对轨道顶部的偏移。 */
    private int pickerScrollThumbOffset(int trackHeight, int thumbHeight, int scroll) {
        int maxScroll = pickerMaxScroll();
        if (maxScroll <= 0) return 0;
        return (int) ((long) (trackHeight - thumbHeight) * scroll / maxScroll);
    }

    /** 鼠标是否落在滚动条轨道上（含滑块与空白处）。 */
    private boolean isPickerScrollTrackHit(double mouseX, double mouseY) {
        if (pickerMaxScroll() <= 0) return false;
        int trackX = pickerScrollTrackX();
        return mouseX >= trackX && mouseX < trackX + PICKER_SCROLL_WIDTH
                && mouseY >= pickerRowsTop() && mouseY < pickerListBottom() - 1;
    }

    /**
     * 按鼠标位置换算出滚动偏移。
     * <p>不要求指针正好压在滑块上，只要还在轨道里就跟手走——
     * 这与原版滚动条的手感一致：按下之后滑块黏在指针上。
     */
    private void pickerScrollFromMouseY(double mouseY) {
        int trackTop = pickerRowsTop();
        int trackHeight = pickerListBottom() - 1 - trackTop;
        int thumbHeight = pickerScrollThumbHeight(trackHeight);
        int travel = trackHeight - thumbHeight;
        if (travel <= 0) return;
        double relative = mouseY - trackTop - thumbHeight / 2.0;
        double ratio = Math.max(0.0, Math.min(1.0, relative / travel));
        int before = pickerScroll;
        pickerScroll = (int) Math.round(ratio * pickerMaxScroll());
        // 输入框钉在「自定义」那一块上，块随滚动移动，输入框也得跟着走
        if (endpointBox != null && pickerScroll != before) {
            endpointBox.setY(customBoxY());
        }
    }

    /** 选中了一项：只记下来，右侧列随之刷新。 */
    private void onProviderPicked(String label) {
        pickedProvider = label;
        showProviderHint("", COLOR_NEUTRAL);
        // 立即重建控件，让「自定义」的输入框当场出现/消失。
        // 不能用 Screen.rebuildWidgets()：反编译 1.20.1 看，它只是排了一次
        // 无障碍朗读（见 m_169380_），并不会真的重建控件；真正重建由 resize() 触发。
        // 所以这里自己 clearWidgets() + init()。
        // clearWidgets() 不会重置 focused，切走时要先手动清掉，
        // 否则 focused 会一直指着一个已经不在控件表里的对象。
        this.setFocused(null);
        this.clearWidgets();
        this.init();
        // 选中「自定义」后把焦点交给新输入框，玩家不必再点一次就能直接打字
        if (customMode() && endpointBox != null) {
            this.setFocused(endpointBox);
            // 进来时先把已有内容校验一遍：玩家可能是改完又切回来的
            scheduleEndpointCheck();
        } else {
            // 切走了：清掉校验状态，别让红字留在界面上
            endpointCheck = null;
            pendingProbeAt = 0L;
            resetRetryLink();
        }
    }

    /** 玩家改了自定义 Endpoint。 */
    private void onCustomEndpointEdited(String text) {
        customEndpoint = text;
        showProviderHint("", COLOR_NEUTRAL);
        // 每敲一个字都重来一遍校验：作废在途请求、重新计时
        scheduleEndpointCheck();
    }

    /** 换一条提示；传空串表示清掉提示。 */
    private void showProviderHint(String text, int color) {
        this.providerHint = text;
        this.providerHintColor = color;
    }

    /**
     * 把这一步的选择写进 Verity 的配置。
     * <p>只写 {@code aiProvider} 与 {@code aiEndpoint}，不碰 API Key、模型与语音设置：
     * 那些是后面几步的事，这里提前写会把玩家原有配置改掉。
     *
     * @return {@code true} 表示确实写入了配置
     */
    private boolean commitProviderChoice() {
        Providers.PickerOption option = Providers.pickerOption(pickedProvider);
        if (option == null) return false;

        VerityConfigManager.ConfigData data = VerityConfigManager.loadVerityConfig();
        if (option.isCustom()) {
            String endpoint = endpointBox != null ? endpointBox.getValue().trim() : customEndpoint.trim();
            if (endpoint.isEmpty()) {
                showProviderHint(Lang.text("guide.hint.endpoint_openai_format").getString(), COLOR_WARN);
                return false;
            }
            customEndpoint = endpoint;
            data.provider = Providers.OPENAI;
            data.endpoint = endpoint;
        } else {
            // 「（请选择）」的 provider 为 null，走不到这里（next() 已经拦住了）
            if (option.provider() != null) data.provider = option.provider();
            // endpoint 为 null 的两类情况，处理方式不同：
            //   - 「自定义」以外、Verity 不读 endpoint 的（Gemini / GROQ / OpenRouter / Mistral）：
            //     必须<b>清空</b>。沿用上一轮残留的地址会让配置里躺着一个
            //     不属于当前提供商的 URL，玩家切到 Gemini 后配置里还写着 DeepSeek 的地址。
            //   - ChatGPT 走 OPENAI 路径，它是有值的，正常写入。
            data.endpoint = option.endpoint() == null ? "" : option.endpoint();
        }
        // 异步落盘 + 让 Verity 自己重载，不必重启
        VerityConfigManager.saveAll(data, data.provider);
        Log.info("[Guide] PROVIDER_COMMITTED | LABEL=" + pickedProvider
                + " | aiProvider=" + data.provider + " | aiEndpoint=" + data.endpoint);
        return true;
    }

    /** 打开 Verity 的 Ollama 配置页；回来时回到本步，已选中的提供商不会被清掉。 */
    private void openOllama() {
        Screen ollama = OllamaSetupScreenZh.create(this);
        if (ollama == null) {
            showProviderHint(Lang.text("guide.hint.no_verity").getString(), COLOR_WARN);
            return;
        }
        Minecraft.getInstance().setScreen(ollama);
    }

    // ---------- 第 1 步的绘制 ----------

    /** 画第 1 步：问题、铺满的表格、底部 Ollama 链接、提示行。 */
    private void renderProviderStep(GuiGraphics graphics, int mouseX, int mouseY) {
        int centerX = this.width / 2;

        centeredText(graphics, GuideTexts.providerQuestion(), centerX, providerQuestionY(), COLOR_BODY);

        renderProviderList(graphics, mouseX, mouseY);
        renderOllamaLink(graphics, mouseX, mouseY);

        // 自定义模式下，把校验结论显示在输入框下方（也就是表格底部再往下一点）
        if (customMode()) {
            renderEndpointCheck(graphics, mouseX, mouseY);
        }

        if (!providerHint.isEmpty()) {
            centeredText(graphics, Component.literal(providerHint), centerX, providerHintY(), providerHintColor);
        }
    }

    /**
     * 第 1 步里需要补画在控件之上的部分。
     * <p>自定义 Endpoint 输入框聚焦且为空时的提示文字，原本由输入框自己画，
     * 但那样会在控件绘制中途调用 {@code drawString}、触发批次提前提交，
     * 把其余文字挤到错的图层里（与第 2 步同一个坑）。改到这里补。
     */
    private void renderProviderOverlay(GuiGraphics graphics) {
        if (endpointBox instanceof GreenBorderedEditBox box) {
            box.drawFocusedHint(graphics);
        }
    }

    /** 校验结论那一行（图标 + 文字 + 可选的重试链接）。 */
    private void renderEndpointCheck(GuiGraphics graphics, int mouseX, int mouseY) {
        if (endpointCheck == null) {
            resetRetryLink();
            return;
        }

        // 显示在「自定义」那一项的正下方，而不是屏幕底部的提示行：
        // 玩家刚填完地址，视线就在那一行上，报错紧跟其后最容易被看到
        int y = endpointCheckY();
        drawStatusLine(graphics, pickerLeft(), y,
                iconFor(endpointCheck), checkColor(endpointCheck), endpointCheck.message().getString(),
                endpointCheck.retryable() ? Lang.text("guide.endpoint.retry").getString() : null, retryLink);
    }

    /**
     * 校验结论那一行的 Y：紧贴在「自定义」那一项的正下方。
     * <p>「自定义」是列表最后一项，按当前滚动位置反推它的底边即可。
     * <p>表格已经铺到接近按钮，所以结论行可能落在表格外面——
     * 这是有意的：表格内每行都有文字，塞进去反而会挤。
     */
    private int endpointCheckY() {
        int rows = pickerItems().size();
        int rowTop = pickerRowsTop() + (rows - 1) * PICKER_ITEM_HEIGHT - pickerScroll;
        return rowTop + PICKER_ROW_HEIGHT + 4;
    }

    /** 把重试链接的区域清空，避免上一帧的坐标残留导致误点。 */
    private void resetRetryLink() {
        clearLink(retryLink);
    }

    // ================= 第 2 步：填 API Key =================

    /** 第 2 步的标题正文：不折行的前提下放在标题行下方，与第 1 步的问题行同一高度。 */
    

    /** 第 2 步「填入 API Key」的输入框占位提示。 */
    

    /** 输入框宽度占屏幕宽度的比例：两侧留白由它反算。 */
    private static final float API_KEY_BOX_WIDTH_RATIO = 0.6f;
    /** 输入框的最小宽度与最大宽度。 */
    private static final int API_KEY_BOX_MIN_WIDTH = 200;
    private static final int API_KEY_BOX_MAX_WIDTH = 640;
    /** 输入框高度。比表格里那行高一点，Key 一般很长，横向舒服更重要。 */
    private static final int API_KEY_BOX_HEIGHT = 20;

    /** 输入框右侧那个功能按钮的宽高。 */
    private static final int KEY_ACTION_SIZE = 20;
    /** 输入框与功能按钮之间的间隙。 */
    private static final int KEY_ACTION_GAP = 4;

    /** 功能按钮的两个状态的文字。用字体里现成的符号，不依赖彩色 emoji。 */
    private static final String KEY_ACTION_PASTE = "📋";
    private static final String KEY_ACTION_CLEAR = "×";

    /**
     * 剪贴板读取器。
     * <p>{@link com.mojang.blaze3d.platform.ClipboardManager} 没有实例状态
     * （只有一个可复用的临时缓冲），自己 new 一个就能用，
     * 不必去碰 {@code KeyboardHandler} 里那份私有的。
     */
    private static final com.mojang.blaze3d.platform.ClipboardManager CLIPBOARD =
            new com.mojang.blaze3d.platform.ClipboardManager();

    /**
     * 第 2 步的控件布局。
     * <p>只有两个控件：输入框与它的功能按钮。其余（标题、结论行、注册链接）
     * 都是自绘的，不需要事件系统。
     */
    private void initApiKeyStep(int buttonY) {
        int boxWidth = apiKeyBoxWidth();
        int boxLeft = apiKeyBoxLeft();
        int boxTop = apiKeyBoxY();

        ApiKeyEditBox box = new ApiKeyEditBox(this.font, boxLeft, boxTop, boxWidth,
                API_KEY_BOX_HEIGHT, Component.literal("API Key"));
        // Key 一般几十个字符，留到 512 足够放下任何一家
        box.setMaxLength(512);
        box.setValue(apiKeyText);
        box.setHint(Lang.mutable("guide.key.hint")
                .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        GreenBorderedEditBox.setFocusedHint(Lang.mutable("guide.key.hint").getString());
        box.setResponder(this::onApiKeyEdited);
        this.apiKeyBox = box;
        this.addRenderableWidget(box);

        // 输入框右边的功能按钮：空时是「粘贴」，有内容时是「清空」。
        // 用原版 Button 而不是自绘，这样 tooltip 与按下反馈都是现成的
        Button action = Button.builder(actionLabel(),
                        btn -> onKeyActionPressed())
                .pos(boxLeft + boxWidth + KEY_ACTION_GAP, boxTop)
                .size(KEY_ACTION_SIZE, API_KEY_BOX_HEIGHT)
                .tooltip(Tooltip.create(actionTooltip()))
                .build();
        this.keyActionButton = action;
        this.addRenderableWidget(action);

        // 代理面板：紧跟输入框，收起时只占一行
        this.proxyPanel = new ProxyPanel(Minecraft.getInstance(), this::onProxyApplied);
        proxyPanel.layout(proxyPanelLeft(), proxyPanelY(), proxyPanelWidth());
        proxyPanel.initWidgets(this::addRenderableWidget);

        // 进页面直接聚焦，玩家不用先点一下才能打字
        this.setFocused(box);
    }

    /** 代理面板的左边缘：与输入框对齐。 */
    private int proxyPanelLeft() {
        return apiKeyBoxLeft();
    }

    /** 代理面板的宽度：与「输入框 + 功能按钮」整块同宽，视觉上是一体的。 */
    private int proxyPanelWidth() {
        return apiKeyBoxWidth() + KEY_ACTION_GAP + KEY_ACTION_SIZE;
    }

    /** 代理面板的 Y：输入框正下方。 */
    private int proxyPanelY() {
        return apiKeyBoxY() + API_KEY_BOX_HEIGHT + apiKeyLineGap();
    }

    /** 代理面板底边：结论行从它下面开始。 */
    private int proxyPanelBottom() {
        return proxyPanel == null ? proxyPanelY() : proxyPanel.bottom();
    }

    /**
     * 代理设置被「应用」了：立刻重跑一次 Key 校验。
     * <p>玩家刚改完代理，最想确认的就是「现在通不通」，不该再等 2 秒防抖。
     */
    private void onProxyApplied(ProxyConfig.Settings settings) {
        Log.info("[Guide] PROXY_APPLIED | " + (settings.enabled() ? settings.describe() : "DISABLED"));
        if (apiKeyText.trim().isEmpty()) return;
        // 换一次代号，作废在途的旧请求
        scheduleApiKeyCheck(true);
    }

    /**
     * 输入框宽度：屏幕宽度的 {@link #API_KEY_BOX_WIDTH_RATIO}，
     * 但夹在最小与最大宽度之间——超宽屏上不该拉成一条长条，
     * 窄窗口上也不该挤到看不见内容。
     * <p>右侧留给功能按钮的那一格已经算在里面：按钮画在输入框外面，
     * 所以整块控件比输入框再宽一点。
     */
    private int apiKeyBoxWidth() {
        int raw = Math.round(this.width * API_KEY_BOX_WIDTH_RATIO);
        int clamped = Math.max(API_KEY_BOX_MIN_WIDTH, Math.min(API_KEY_BOX_MAX_WIDTH, raw));
        // 不能宽到把功能按钮挤出屏幕
        int usable = this.width - 2 * TEXT_SIDE_MARGIN - KEY_ACTION_SIZE - KEY_ACTION_GAP;
        return Math.max(60, Math.min(clamped, usable));
    }

    /** 输入框左缘：把「输入框 + 功能按钮」看成一个整体再居中，视觉重心才在屏幕中线上。 */
    private int apiKeyBoxLeft() {
        int blockWidth = apiKeyBoxWidth() + KEY_ACTION_GAP + KEY_ACTION_SIZE;
        return Math.max(0, (this.width - blockWidth) / 2);
    }

    /**
     * 第 2 步输入框的 Y：与第 1、3 步的输入框同一高度，翻页时标题不跳。
     */
    private int apiKeyBoxY() {
        return providerQuestionY() + this.font.lineHeight + 12;
    }

    /**
     * 结论行与「还没有API Key？」之间的间距：1/4 行高。
     * <p>行高 9px 时是 2px，行高 10px 时是 2px，行高 12px 时是 3px——
     * 用整数除法而不是四舍五入，宁可略紧也不要吃掉下一行的空间。
     */
    private int apiKeyLineGap() {
        return this.font.lineHeight / 4;
    }

    /** 结论行的 Y：紧贴代理面板下方。 */
    private int apiKeyStatusY() {
        return proxyPanelBottom() + apiKeyLineGap();
    }

    /** 「还没有API Key？」那行的 Y：紧贴结论行下方。 */
    private int apiKeyRegisterY() {
        return apiKeyStatusY() + this.font.lineHeight + apiKeyLineGap();
    }

    /** 功能按钮该显示哪个字：输入框为空时「粘贴」，否则「清空」。 */
    private String keyActionKey() {
        return apiKeyText.isEmpty() ? KEY_ACTION_PASTE : KEY_ACTION_CLEAR;
    }

    private Component actionLabel() {
        return Component.literal(keyActionKey());
    }

    private Component actionTooltip() {
        return apiKeyText.isEmpty() ? Lang.text("guide.key.paste") : Lang.text("guide.key.clear");
    }

    /**
     * 按了一下功能按钮：空时从剪贴板粘贴，有内容时清空。
     * <p>粘贴走 {@link com.mojang.blaze3d.platform.ClipboardManager#getClipboard}
     * 而不是裸的 {@code GLFW.glfwGetClipboardString}：前者会先做一遍字符清洗
     * （去掉控制字符、替换掉坏掉的代理对），剪贴板里带着换行的 Key
     * 也不会把输入框搞坏。它本身没有状态（只有一个可复用的缓冲），
     * 自己 new 一个就行。
     */
    private void onKeyActionPressed() {
        Minecraft mc = Minecraft.getInstance();
        if (apiKeyText.isEmpty()) {
            String raw = CLIPBOARD.getClipboard(mc.getWindow().getWindow(), null);
            // 从复制界面粘过来的 Key 常常带着换行或前后空格
            String clip = raw == null ? "" : raw.trim();
            if (clip.isEmpty()) {
                // 剪贴板空的：什么都不做，但把焦点交回输入框，方便直接手打
                if (apiKeyBox != null) this.setFocused(apiKeyBox);
                if (keyActionButton != null) {
                    keyActionButton.setTooltip(Tooltip.create(Component.literal(
                            Lang.text("guide.key.clipboard_empty").getString())));
                }
                return;
            }
            setApiKeyText(clip);
            if (apiKeyBox != null) this.setFocused(apiKeyBox);
            // 粘贴之后就当作「玩家已经填完」：跳过 2 秒防抖，立刻校验。
            // setValue 已经同步触发过一次带防抖的调度，这里的 immediate
            // 版本会把那次覆盖掉（两者都先 invalidate 再排新的）
            scheduleApiKeyCheck(true);
            return;
        }
        setApiKeyText("");
        if (apiKeyBox != null) this.setFocused(apiKeyBox);
    }

    /**
     * 把文字写进输入框（同时更新缓存与右侧按钮的字）。
     * <p>注意 {@link EditBox#setValue} 会<b>同步</b>回调 responder，
     * 也就是{@link #onApiKeyEdited} 会再进来一次；先写缓存再 setValue，
     * 让它里面读到的是新值。
     */
    private void setApiKeyText(String text) {
        apiKeyText = text;
        if (apiKeyBox != null && !apiKeyBox.getValue().equals(text)) {
            apiKeyBox.setValue(text);
        }
        if (keyActionButton != null) {
            keyActionButton.setMessage(actionLabel());
            keyActionButton.setTooltip(Tooltip.create(actionTooltip()));
        }
    }

    /**
     * 玩家改了 Key。
     * <p>这里会把换行、回车这类控制字符<b>就地剔掉</b>：
     * 玩家从网页或聊天记录里复制时经常会带上换行，而 {@code EditBox} 允许
     * 粘贴多行（它只过滤掉 {@code < 0x20} 之外的东西），于是一段多行文字就
     * 能进到 Key 里。带换行的 Key 会让 HTTP 头非法、请求根本发不出去，
     * 与其事后报错，不如在进输入框的那一刻就当成「用户并不想要这些字符」。
     */
    private void onApiKeyEdited(String text) {
        String cleaned = ApiKeyValidator.sanitize(text);
        if (!cleaned.equals(text)) {
            // 含控制字符：把清洗后的结果写回去，输入框当场变干净。
            // setValue 会同步回调进来，用标志挡住重入，否则 cleaned 再被清洗一次
            // （第二次是等价的，只是白白多跑一轮）
            if (!sanitizingApiKey) {
                sanitizingApiKey = true;
                try {
                    if (apiKeyBox != null) apiKeyBox.setValue(cleaned);
                } finally {
                    sanitizingApiKey = false;
                }
            }
            text = cleaned;
        }
        apiKeyText = text;
        // 换了 Key 之后，内存里那份清单就不再代表「这个账号能调什么」。
        // 不清掉的话，第 3 步会拿上一把 Key 的清单铺表，而且因为「缓存命中」
        // 连补拉的请求都不会发——玩家看到的就是别的账号的模型列表
        if (!text.trim().equals(checkedApiKey)) {
            invalidateModelCache();
        }
        // 右侧按钮的字要跟着在「📋」与「×」之间切
        if (keyActionButton != null) {
            keyActionButton.setMessage(actionLabel());
            keyActionButton.setTooltip(Tooltip.create(actionTooltip()));
        }
        if (text.trim().isEmpty()) {
            // 清空了：结论与「检查中……」都该消失
            apiKeyCheck = null;
            checkedApiKey = null;
            pendingKeyCheckAt = 0L;
            ApiKeyValidator.invalidate();
            return;
        }
        scheduleApiKeyCheck(false);
    }

    /**
     * 安排一次 Key 校验。
     *
     * @param immediate 跳过 2 秒防抖（粘贴之后用：玩家已经明确填完了）
     */
    private void scheduleApiKeyCheck(boolean immediate) {
        String key = apiKeyText.trim();
        if (key.isEmpty()) {
            apiKeyCheck = null;
            ApiKeyValidator.invalidate();
            return;
        }
        // 「检查中……」要在打字期间一直挂着，所以这里先把它设上
        apiKeyCheck = new ApiKeyValidator.Result(ApiKeyValidator.Level.PENDING, Lang.text("guide.key.checking").getString(), ApiKeyValidator.LinkTarget.NONE, null);
        String baseUrl = ApiKeyValidator.baseUrlFor(pickedProvider, customEndpoint);

        int generation = ApiKeyValidator.invalidate();
        long delay = immediate ? 0L : ApiKeyValidator.DEBOUNCE_MS;
        pendingKeyCheckAt = System.currentTimeMillis() + delay;
        pendingKeyGeneration = generation;
        pendingKeyBaseUrl = baseUrl;
        pendingKeyValue = key;
        pendingKeyGemini = ApiKeyValidator.isGemini(pickedProvider);
    }

    /** 防抖到点后发起后台校验。与第 1 步的探活同一套做法。 */
    private void tickApiKeyCheck() {
        if (pendingKeyCheckAt <= 0L) return;
        if (System.currentTimeMillis() < pendingKeyCheckAt) return;

        int gen = pendingKeyGeneration;
        String baseUrl = pendingKeyBaseUrl;
        String key = pendingKeyValue;
        boolean gemini = pendingKeyGemini;
        String providerId = apiKeyProviderId();
        pendingKeyCheckAt = 0L;
        pendingKeyGeneration = -1;
        pendingKeyBaseUrl = "";
        pendingKeyValue = "";

        // 期间又输入过：这次校验已经作废
        if (gen != ApiKeyValidator.currentGeneration()) return;
        if (baseUrl.isEmpty()) {
            // 走到这里说明没拿到 Base URL，多半是第 1 步的提供商没恢复出来。
            // 以前这里给的是「无法判断」，把真正的原因藏了起来——玩家会以为
            // 是自己的 Key 有问题，实际上该回第 1 步重选提供商
            Log.info("[Guide] API_KEY_CHECK_SKIPPED | REASON=NO_BASE_URL"
                    + " | LABEL=" + pickedProvider);
            apiKeyCheck = new ApiKeyValidator.Result(ApiKeyValidator.Level.ERROR,
                    Lang.text("guide.key.no_endpoint").getString(),
                    ApiKeyValidator.LinkTarget.NONE, null);
            return;
        }

        ApiKeyValidator.checkAsync(baseUrl, key, providerId, gemini, gen, result -> {
            // 回来的结论必须对得上「当前」输入框里的内容：
            // 玩家可能在这几秒里又改了字样，旧结论挂上去会误导。
            // 计时器那边已作废（代号变了），这里再按内容兜一次底
            if (!key.equals(apiKeyText.trim())) return;
            apiKeyCheck = result;
            // 只有绿了才记下「这份结论代表的就是这段 Key」
            checkedApiKey = result.level() == ApiKeyValidator.Level.OK ? key : null;
            if (result.level() == ApiKeyValidator.Level.OK) {
                // 验证通过：立刻写进配置，玩家后面就算跳过几步也已经配好了
                writeApiKeyToConfig(key);
            }
        }, savedPath -> {
            Log.info("[Guide] MODELS_FILE_READY | PATH=" + savedPath);
            // 验 Key 顺带把 /models 的响应写盘了，这就是第 3 步要用的那份清单。
            // 立刻读进内存：等玩家到第 3 步时直接铺表，不用再发一次请求
            if (savedPath != null) {
                loadModelEntriesFromCache();
            }
        });
    }

    /**
     * 立刻重试（点「[点击此处]重新尝试」）。
     * <p>不改 Key，只是跳过防抖重发一次。
     */
    private void retryApiKeyCheck() {
        scheduleApiKeyCheck(true);
    }

    /**
     * 当前结论是否还代表输入框里的内容。
     * <p>玩家绿了之后又改了几个字符，那份绿色结论就不该再当数——
     * 否则他能在「Key 明明已经改坏了」的状态下靠旧的绿点继续。
     */
    private ApiKeyValidator.Result currentApiKeyCheck() {
        if (apiKeyCheck == null) return null;
        String key = apiKeyText.trim();
        if (apiKeyCheck.level() == ApiKeyValidator.Level.OK && !key.equals(checkedApiKey)) {
            return null;
        }
        return apiKeyCheck;
    }

    /** 结论对应的边框颜色：没有结论时是中性绿（选中态）。 */
    private int apiKeyBorderColor() {
        ApiKeyValidator.Result result = currentApiKeyCheck();
        if (result == null) return COLOR_ROW_SELECTED;
        return switch (result.level()) {
            case OK -> COLOR_CHECK_OK;
            case ERROR -> COLOR_CHECK_ERROR;
            case WARN -> COLOR_CHECK_WARN;
            case PENDING -> COLOR_CHECK_PENDING;
        };
    }

    /** 结论对应的图标。 */
    private static Mark apiKeyMark(ApiKeyValidator.Result result) {
        return switch (result.level()) {
            case OK -> Mark.CHECK;
            case ERROR -> Mark.CROSS;
            case WARN -> Mark.DOT_WARN;
            case PENDING -> Mark.DOT_PENDING;
        };
    }

    /** 当前选中项对应的 Verity 提供商标识（{@code OPENAI} / {@code GEMINI} / {@code GROQ}…）。 */
    private static String apiKeyProviderId() {
        Providers.PickerOption option = Providers.pickerOption(pickedProvider);
        return option == null || option.provider() == null ? "" : option.provider();
    }

    /**
     * 点「继续」时把 Key 写进配置。
     *
     * @return {@code false} 表示被拦下，不该翻页
     */
    private boolean commitApiKey() {
        String key = apiKeyText.trim();
        if (key.isEmpty()) {
            // 兜底：按钮此时是灰的，正常点不到；回车键那条路仍会到这里。
            // 原因已经通过按钮的 tooltip 在说了，这里只记一条日志
            Log.info("[Guide] API_KEY_MISSING | STEP=" + step);
            return false;
        }
        ApiKeyValidator.Result result = currentApiKeyCheck();
        // 黄（还在检查）与红（Key 无效）都不许往下走；
        // 橙色（欠费 / 繁忙 / 说不准 / 连不上）放行——玩家可能就是在那种状态下想先配完
        if (result != null && result.blocksNext()) {
            Log.info("[Guide] CONFIRM_BLOCKED | BY=API_KEY_CHECK | VERDICT=" + result.level());
            return false;
        }
        writeApiKeyToConfig(key);
        return true;
    }

    /** 把 Key 写进 Verity 的配置（顺带同步给翻译模组那边）。 */
    private void writeApiKeyToConfig(String key) {
        VerityConfigManager.ConfigData data = VerityConfigManager.loadVerityConfig();
        if (key.equals(data.apiKey)) {
            // 已经是这个值，不必再写一次盘
            return;
        }
        data.apiKey = key;
        VerityConfigManager.saveAll(data, data.provider);
        Log.info("[Guide] API_KEY_COMMITTED | aiProvider=" + data.provider
                + " | LENGTH=" + key.length());
    }

    /** 上一次记过日志的拦截原因，避免每帧刷屏。 */
    private String lastLoggedBlockReason = null;

    /**
     * 第 2 步现在为什么不能继续；能继续时返回 {@code null}。
     * <p>与 {@link #providerStepBlockReason()} 同一套用法：按钮灰态与 tooltip 共用。
     */
    private String apiKeyBlockReason() {
        // 空着时「继续」变灰，原因交给 tooltip 说明。
        // 原来这里是「空着不拦、点一下弹红字」，但按钮一旦变灰就收不到点击，
        // 那句红字永远不会出现——所以改成和其余条件一样，用灰按钮 + 悬停提示。
        if (apiKeyText.trim().isEmpty()) {
            return Lang.text("guide.block.no_api_key").getString();
        }
        ApiKeyValidator.Result result = currentApiKeyCheck();
        if (result == null) return null;
        return switch (result.level()) {
            case ERROR -> Lang.text("guide.block.key_invalid").getString();
            case PENDING -> Lang.text("guide.block.key_pending").getString();
            default -> null;
        };
    }

    /**
     * 打开一个网址；先弹原版的链接确认页，玩家点「打开」才真的交给浏览器。
     *
     * <h3>为什么不再直接 {@code openUri}</h3>
     * 引导里这几个链接（充值页、注册页、作者仓库）都是<b>玩家点了一下就弹浏览器</b>的，
     * 而这一页面上同时有输入框和一堆按钮——误触的代价是把浏览器拉到前台、
     * 游戏被切到后台。聊天栏里的链接早就走原版 {@code OPEN_URL} 了，
     * 那条分支自带确认框；自绘界面里没有可点文本机制，所以这里直接调原版同一个确认页，
     * 两边的行为就一致了。
     *
     * <p>用 {@code ConfirmLinkScreen.confirmLinkNow} 还有一个好处：确认页上的
     * 「复制链接」按钮、{@code chat.link.warning} 提示都是原版自带的，
     * 而且取消之后会<b>回到当前这个引导页</b>，不会把玩家扔出去。
     *
     * @param url 目标地址；为 {@code null} 或空白时什么都不做
     */
    private void openUrl(String url) {
        if (url == null || url.isBlank()) return;
        net.minecraft.client.gui.screens.ConfirmLinkScreen.confirmLinkNow(url, this, false);
    }

    /** 第 2 步点「[点击此处]」时该去哪里。 */
    private void onApiKeyStatusLink() {
        ApiKeyValidator.Result result = currentApiKeyCheck();
        if (result == null) return;
        // 就重试：不改 Key，跳过一次防抖重发
        if (result.linkTarget() == ApiKeyValidator.LinkTarget.RETRY) {
            retryApiKeyCheck();
            return;
        }
        // 其余两种都要去该提供商的平台页面，地址按第 1 步选的那家取
        Providers.PickerOption option = Providers.selectedOption(pickedProvider);
        if (option == null) return;
        switch (result.linkTarget()) {
            case NEW_KEY -> openUrl(option.newKeyUrl());
            case TOP_UP -> openUrl(option.topUpUrl());
            default -> { }
        }
    }

    // ---------- 第 2 步的绘制 ----------

    /**
     * 画第 2 步的标题。
     *
     * <p>结论行与「还没有API Key？」曾经也在这里画，但它们位于输入框下方，
     * 会被控件盖住，试过几轮都没能稳定解决。现在这两行改由
     * {@link #renderApiKeyOverlay} 在控件<b>之后</b>补画：
     * 无论「被盖住」的真正机制是哪一种，晚画都一定画在上面。
     */
    private void renderApiKeyStep(GuiGraphics graphics, int mouseX, int mouseY) {
        int centerX = this.width / 2;
        centeredText(graphics, GuideTexts.apiKeyQuestion(), centerX, providerQuestionY(), COLOR_BODY);
    }

    /**
     * 第 2 步里位于输入框下方的两行，以及输入框自己的聚焦提示。
     * <p>由 {@code render} 在 {@code super.render} 之后调用——见 {@link #renderApiKeyStep}。
     *
     * <h3>代理面板只画文字</h3>
     * 面板的底板由 {@link #renderApiKeyBackground} 在控件<b>之前</b>画好。
     * 这里如果再画一次底板，会把按钮纹理盖掉——这正是 2026-12-12 修掉的那个 bug。
     */
    private void renderApiKeyOverlay(GuiGraphics graphics) {
        int centerX = this.width / 2;

        // 输入框聚焦且为空时的提示文字。它必须画在控件之后，
        // 否则会被输入框自己的黑色底盖掉
        if (apiKeyBox instanceof GreenBorderedEditBox box) {
            box.drawFocusedHint(graphics);
        }

        // 代理面板：位置随展开状态变化，每帧重新摆一次；这里只补文字
        if (proxyPanel != null) {
            proxyPanel.layout(proxyPanelLeft(), proxyPanelY(), proxyPanelWidth());
            proxyPanel.renderText(graphics);
        }

        renderApiKeyStatus(graphics);

        // 「还没有API Key？[点击此处]获取！」只有预置提供商才有——
        // 选「自定义」时没有对应的开放平台可跳
        Providers.PickerOption option = Providers.selectedOption(pickedProvider);
        if (option != null) {
            renderApiKeyRegisterLink(graphics, centerX);
        } else {
            clearLink(keyRegisterLink);
        }
    }

    /**
     * 第 2 步的底板：代理面板的底色与边框。
     *
     * <h3>为什么要在控件之前画</h3>
     * 面板里的按钮与输入框是真控件，由 {@code super.render()} 绘制。
     * 底板如果画在它们之后，就会把按钮纹理整个盖住，按钮看起来只剩边框。
     * <p>所以底板提前画、文字留到 {@link #renderApiKeyOverlay} 补——
     * 「底板在下、控件在中、文字在上」是唯一能同时看清三者的顺序。
     */
    private void renderApiKeyBackground(GuiGraphics graphics) {
        if (proxyPanel != null) {
            proxyPanel.layout(proxyPanelLeft(), proxyPanelY(), proxyPanelWidth());
            proxyPanel.renderBackground(graphics);
        }
    }

    /** 留空内那行结论：图标 + 文字 + 可选的「[点击此处]」。 */
    private void renderApiKeyStatus(GuiGraphics graphics) {
        ApiKeyValidator.Result result = currentApiKeyCheck();
        if (result == null) {
            clearLink(keyStatusLink);
            return;
        }
        int color = switch (result.level()) {
            case OK -> COLOR_CHECK_OK;
            case ERROR -> COLOR_CHECK_ERROR;
            case WARN -> COLOR_CHECK_WARN;
            case PENDING -> COLOR_CHECK_PENDING;
        };

        // 只有「就地重试」在哪家提供商都成立，才保留成链接；
        // 剩下两种（新建 API Key / 充值）都是去开放平台，自定义提供商没有那个平台，
        // 只能显示成一句纯文字建议——见 ApiKeyValidator.Result#textOnly()
        ApiKeyValidator.Result shown = result;
        if (result.hasLink() && customMode() && !result.retry()) {
            shown = result.textOnly();
        }

        drawStatusLine(graphics, apiKeyBoxLeft(), apiKeyStatusY(),
                apiKeyMark(shown), color, shown.message(),
                shown.hasLink() ? shown.tailText() : null, keyStatusLink);
    }

    /** 「还没有API Key？[点击此处]获取！」链接。 */
    private void renderApiKeyRegisterLink(GuiGraphics graphics, int centerX) {
        String lead = Lang.text("guide.key.no_key_lead").getString();
        String action = Lang.text("guide.link.click_here").getString();
        String tail = Lang.text("guide.key.no_key_tail").getString();
        int leadW = this.font.width(lead);
        int actionW = this.font.width(action);
        int tailW = this.font.width(tail);
        int x = centerX - (leadW + actionW + tailW) / 2;
        int y = apiKeyRegisterY();

        text(graphics, lead, x, y, COLOR_BODY);
        text(graphics, action, x + leadW, y, COLOR_RETRY_LINK);
        text(graphics, tail, x + leadW + actionW, y, COLOR_BODY);

        keyRegisterLink[0] = x + leadW;
        keyRegisterLink[1] = x + leadW + actionW;
        keyRegisterLink[2] = y;
        keyRegisterLink[3] = y + this.font.lineHeight;
    }

    // ================= 第 3 步：选模型 =================

    /**
     * 第 3 步的控件布局。
     * <p>搜索框与搜索按钮是真的控件；表格、注解、悬停提示都是自绘的，
     * 由 {@link ModelTablePanel} 负责，这里只把可用区域算给它。
     */
    private void initModelStep() {
        // 先用磁盘上已有的清单把表铺出来（可能为空），免得白等一次网络
        loadModelEntriesFromDisk();

        ModelTablePanel panel = modelPanel();
        // 基础模式那两行预设：与 /models 清单无关，先灌进去。
        // 带上第 1 步选的显示名：DeepSeek 与智谱在 Verity 侧都是 OPENAI，
        // 只看 provider 分不出是哪一家
        panel.setPresets(apiKeyProviderId(), pickedProvider,
                ModelPresets.forProvider(apiKeyProviderId(), pickedProvider));
        // 「自定义」提供商没有可用的预设：把面板钉死在高级模式，
        // 否则面板会因为 hasPresets() 为空而落到一个既没有预设行、
        // 也没有切换开关的中间态
        panel.setAdvancedModeLocked(customProviderForcesAdvanced());
        panel.initWidgets(this::addRenderableWidget,
                modelTableLeft(), modelTableRight(), modelSearchY());
        // initWidgets 里有 setValue 会回调 responder，但此时表格还没有数据；
        // 再刷一次视图，保证搜索框恢复出来的关键字立刻生效
        panel.layout(modelTableLeft(), modelTableRight(), modelTableTop(), modelTableBottom(),
                modelNotesFit() ? modelNotesWidth() : 0);
        initAdvancedModeCheckbox();

        this.setFocused(null);

        // 第 2 步验 Key 时已经把 /models 的响应写进 ai_models.json 了，
        // 这里直接读它，不再重复请求一次
        loadModelEntriesFromCache();
    }

    /**
     * 「高级模式」勾选框：画在表格右上角外侧。
     * <p>用自绘的方块而不是原版 Checkbox 控件：原版那个带一整行文字与背景，
     * 摆在右上角会把标题那一行挤歪。这里只要一个方块 + 一行字，点击区域另算。
     * <p>选了「自定义」提供商时不创建这个勾选框：那种情况下只能手填模型标识，
     * 没有基础模式可选（见 {@link #customProviderForcesAdvanced()}）。
     */
    private void initAdvancedModeCheckbox() {
        if (customProviderForcesAdvanced()) {
            this.advancedCheckbox = null;
            return;
        }
        this.advancedCheckbox = new AdvancedCheckbox(
                advancedCheckboxX(), advancedCheckboxY(),
                () -> modelPanel().isAdvancedMode(),
                value -> {
                    modelPanel().setAdvancedMode(value);
                    // 切到高级模式后要重新布局：表格顶端会往下让出搜索框那一行
                    modelTableLayoutChanged();
                });
    }

    /** 模式切换后重排：表格区域变了，注解是否放得下也要重算。 */
    private void modelTableLayoutChanged() {
        ModelTablePanel panel = modelPanel();
        panel.layout(modelTableLeft(), modelTableRight(), modelTableTop(), modelTableBottom(),
                modelNotesFit() ? modelNotesWidth() : 0);
    }

    /**
     * 选了「自定义」提供商时，第 3 步只能用手填模型的高级模式。
     * <p>理由：自定义提供商没有一个确定的开放平台，我们既拉不到可靠的模型清单，
     * 也说不出「快速 / 专家」该对应哪个模型标识——那两档预设是按具体厂商的表配的。
     * 所以这时不给基础模式，也不给切换开关，直接把面板钉在高级模式上，
     * 让玩家自己填模型 ID。
     */
    private boolean customProviderForcesAdvanced() {
        return customMode();
    }

    /** 「高级模式」勾选框的位置：表格右上角外侧、标题右边。 */
    private int advancedCheckboxX() {
        return modelTableRight() - AdvancedCheckbox.TOTAL_WIDTH;
    }

    private int advancedCheckboxY() {
        return providerQuestionY() - 3;
    }

    /**
     * 没有可用缓存时（比如玩家跳过了第 2 步）才去补拉一次。
     * <p>放在渲染时按需调用，而不是 init 里无条件发：缓存命中时应当一次请求都不发。
     */
    private void maybeFetchModels() {
        if (!modelEntries.isEmpty()) return;
        if (modelRefreshState == ModelRefreshState.LOADING) return;
        Log.info("[Guide] MODELS_CACHE_MISS | FETCHING=1");
        refreshModelEntries();
    }

    /**
     * 从磁盘读一次清单。
     * <p>第 2 步验 Key 成功时已经把 {@code /models} 的原始响应写进
     * {@code .cache/verity_plus/ai_models.json}。这里只负责「先有个东西可看」，
     * 真正的刷新由 {@link #refreshModelEntries()} 在后台另做。
     * <p>读不到时仍给一张空表：界面不能因为少一个缓存文件就白屏。
     */
    private static void loadModelEntriesFromDisk() {
        modelEntries = ModelCatalog.loadCached();
        Log.info("[Guide] MODELS_LOADED | COUNT=" + modelEntries.size()
                + " | FILE=" + ModelCatalog.modelsCacheFile());
    }

    /**
     * 丢掉内存里的清单（不动磁盘）。
     * <p>什么时候用：Key 变了，现有清单不再代表当前账号；
     * 或者刚刚铺完缓存，要让在途的旧刷新结果作废。
     */
    private void invalidateModelCache() {
        modelRefreshGeneration++;
        modelEntries = List.of();
        modelRefreshState = ModelRefreshState.IDLE;
        if (modelPanel != null) {
            modelPanel.setModels(apiKeyProviderId(),
                    AiModelInfo.isAggregator(apiKeyBaseUrl()), List.of());
        }
    }

    /**
     * 用磁盘上那份清单刷新表，<b>不再发请求</b>。
     *
     * <p>为什么不用再拉一次：第 2 步验 Key 时，{@code ApiKeyValidator.checkAsync}
     * 已经把那一次 {@code /models} 的响应体原样写进了 {@code ai_models.json}
     * （见 {@code saveModels}），用的就是同一个 Base URL。
     * 也就是说「验完 Key 走到第 3 步」这个时刻，磁盘上的清单就是刚验过的那把 Key
     * 对应的那一份——再发一次请求拿到的只会是同一份数据。
     *
     * <p>以前每次到达都重拉，代价是这一步必然卡一下「正在刷新模型列表……」，
     * 而且那一下网络抖动就换来一个失败提示。
     *
     * <p>真正会「缺」缓存的情况：玩家跳过第 2 步直接点上来、Key 根本没验过。
     * 那种情况由 {@link #maybeFetchModels()} 补拉一次。
     */
    private void loadModelEntriesFromCache() {
        modelRefreshState = ModelRefreshState.IDLE;
        loadModelEntriesFromDisk();
        modelRefreshState = modelEntries.isEmpty()
                ? ModelRefreshState.IDLE : ModelRefreshState.READY;
        if (modelPanel != null) {
            modelPanel.setModels(apiKeyProviderId(), AiModelInfo.isAggregator(apiKeyBaseUrl()),
                    modelEntries);
        }
        Log.info("[Guide] MODELS_FROM_CACHE | COUNT=" + modelEntries.size()
                + " | PANEL_SYNCED=" + (modelPanel != null));
    }

    /**
     * 后台重新拉一次模型清单，拿到后换掉表里的数据。
     *
     * <p>这条路只在<b>没有可用缓存</b>时走（见 {@link #loadModelEntriesFromCache()}）：
     * 玩家跳过了第 2 步、或者 Key 从没验通过过。
     *
     * <p>失败时保留磁盘上那份旧清单，不清空表格：网络抖一下不该让玩家重新选一遍模型。
     */
    private void refreshModelEntries() {
        String key = apiKeyText.trim();
        String baseUrl = apiKeyBaseUrl();
        if (key.isEmpty() || baseUrl.isEmpty()) {
            Log.info("[Guide] MODELS_REFRESH_SKIPPED | REASON=NOT_CONFIGURED"
                    + " | HAS_KEY=" + !key.isEmpty() + " | BASE_URL=" + baseUrl);
            modelRefreshState = ModelRefreshState.SKIPPED;
            return;
        }
        final int generation = ++modelRefreshGeneration;
        modelRefreshState = ModelRefreshState.LOADING;
        ApiKeyValidator.refreshModelsAsync(baseUrl, key, apiKeyProviderId(),
                ApiKeyValidator.isGemini(pickedProvider),
                body -> onModelsRefreshed(generation, body));
    }

    /**
     * 第 3 步发起的模型刷新的代号。
     * <p>到达这一步时缓存命中，代号要 +1 让在途的旧请求作废，
     * 否则它晚一步回来会把刚铺好的缓存表盖掉。
     */
    private static int modelRefreshGeneration;

    /** 刷新请求回来了（在主线程）。 */
    private void onModelsRefreshed(int generation, String body) {
        if (generation != modelRefreshGeneration) {
            Log.info("[Guide] MODELS_REFRESH_STALE | DROPPED=1");
            return;
        }
        List<ModelCatalog.Entry> fresh = body == null ? List.of() : ModelCatalog.parse(body);
        if (fresh.isEmpty()) {
            // 表单把空列表当成「解析失败」：保留旧数据，只在界面上提示一下
            Log.info("[Guide] MODELS_REFRESH_EMPTY | KEEPING_CACHED_COUNT="
                    + (modelEntries == null ? 0 : modelEntries.size()));
            modelRefreshState = ModelRefreshState.FAILED;
            return;
        }
        modelEntries = fresh;
        modelRefreshState = ModelRefreshState.READY;
        if (modelPanel != null) {
            modelPanel.setModels(apiKeyProviderId(), AiModelInfo.isAggregator(baseUrlOfModelRefresh()),
                    fresh);
        }
        Log.info("[Guide] MODELS_REFRESHED | COUNT=" + fresh.size());
    }

    /** 刷新模型清单时用的 Base URL（与第 2 步一致）。 */
    private static String baseUrlOfModelRefresh() {
        return ApiKeyValidator.baseUrlFor(pickedProvider, customEndpoint);
    }

    /** 拿到（必要时创建）第 3 步的表格面板，并按当前提供商灌一次数据。 */
    private ModelTablePanel modelPanel() {
        if (modelPanel == null) {
            modelPanel = new ModelTablePanel(Minecraft.getInstance());
            // 自定义输入框不在 renderables 里，屏幕的键盘派发会找不到它；
            // 让它把聚焦状态报过来，屏幕据此调自己的 setFocused
            modelPanel.setFocusSink(this::setFocused);
            boolean aggregator = AiModelInfo.isAggregator(apiKeyBaseUrl());
            modelPanel.setModels(apiKeyProviderId(), aggregator,
                    modelEntries == null ? List.of() : modelEntries);
        }
        return modelPanel;
    }

    /** 第 2 步验 Key 时用的那个 Base URL；第 3 步靠它判断连的是不是中转站。 */
    private static String apiKeyBaseUrl() {
        return ApiKeyValidator.baseUrlFor(pickedProvider, customEndpoint);
    }

    /** 搜索框那一行的 Y：与第 1、2 步的输入框同一高度，翻页时标题不跳。 */
    private int modelSearchY() {
        return providerQuestionY() + this.font.lineHeight + 12;
    }

    /** 表格左边缘，与第 1 步的列表对齐。 */
    private int modelTableLeft() {
        return PICKER_SIDE_MARGIN;
    }

    /** 表格右边缘。 */
    private int modelTableRight() {
        return this.width - PICKER_SIDE_MARGIN;
    }

    /** 表格顶端：搜索框那一行下面。 */
    private int modelTableTop() {
        // 基础模式没有搜索框那一行，内容直接顶到标题下面
        if (modelPanel().isBasicMode()) {
            return modelSearchY();
        }
        return modelSearchY() + ModelTablePanel.searchRowHeight();
    }

    /**
     * 表格下方两行注解可以用的宽度。
     * <p>与表格同宽：注解的换行按这个宽度算，换出来几行就占几行高度。
     */
    private int modelNotesWidth() {
        return this.width - PICKER_SIDE_MARGIN * 2;
    }

    /**
     * 表格底端：铺到「继续」按钮上方，<b>并把外侧那两行注解的高度让出来</b>。
     *
     * <p>注解挪到了表格外面，高度不再固定：宽度不够时它会自动换行，
     * 注2 一行可能变成两三行。所以这里先按「最少高度」估，再用估出来的底端
     * 反算实际宽度，直到两者稳定——宽度是常数不参与迭代，
     * 一两轮就收敛，不会来回抖。
     *
     * <p>表格矮到连一行模型都放不下时（极端小窗口），不再为注解让位：
     * 注解可以看不到，可点选的行不能没有。
     */
    private int modelTableBottom() {
        if (!modelNotesFit()) return modelTableLimit();
        return modelTableLimit() - ModelTablePanel.notesHeight(this.font, modelNotesWidth());
    }

    /** 表格底端的硬上限：再往下就压到「继续」按钮了。 */
    private int modelTableLimit() {
        return this.height - BUTTON_BOTTOM_MARGIN - NOTE_BUTTON_GAP;
    }

    /** 这次的窗口高度够不够在表格外面再放注解。 */
    private boolean modelNotesFit() {
        int room = modelTableLimit() - modelTableTop();
        int need = ModelTablePanel.notesHeight(this.font, modelNotesWidth())
                + ModelTablePanel.rowHeight() * ModelTablePanel.MIN_BODY_ROWS;
        return room >= need;
    }

    /** 表格底边与「继续」按钮之间的间隙。 */
    private static final int NOTE_BUTTON_GAP = 6;

    /**
     * 第 3 步的绘制。
     * <p>正文、搜索框那一行的提示、表格、两行注解都由面板画；
     * 这里只补标题与「读不到清单」时的说明。
     */
    private void renderModelStep(GuiGraphics graphics, int mouseX, int mouseY) {
        int centerX = this.width / 2;
        centeredText(graphics, GuideTexts.modelQuestion(), centerX, providerQuestionY(), COLOR_BODY);

        ModelTablePanel panel = modelPanel();
        panel.layout(modelTableLeft(), modelTableRight(), modelTableTop(), modelTableBottom(),
                modelNotesFit() ? modelNotesWidth() : 0);

        // 缓存里空着（跳过了第 2 步之类）：这种时候才真的去拉一次
        maybeFetchModels();

        // 没有清单：不画搜索框与表格，只在标题下给一行说明 + 一个自定义输入框。
        // 但基础模式有预设可用，不适用这一套——那种情况走下面的正常渲染。
        if (panel.isEmpty() && !panel.isBasicMode()) {
            panel.setHintAnchorY(providerQuestionY() + this.font.lineHeight + 10);
            centeredText(graphics, Lang.text(MODEL_LIST_MISSING_KEY), centerX, panel.noModelsHintY(), COLOR_CHECK_WARN);
            panel.render(graphics, mouseX, mouseY);
            // 「数据为空」时刷新中的提示仍然有用（是在等它回来，还不算失败）
            drawModelNoListStatus(graphics, centerX);
            return;
        }

        panel.render(graphics, mouseX, mouseY);
        // 基础模式那两行不依赖 /models 清单，所以不在上面的 isEmpty 分支里返回：
        // 没有清单也照样能选「快速 / 专家」
        if (!panel.isEmpty()) {
            drawModelRefreshStatus(graphics, centerX);
        }
    }

    /** 拿不到清单时，在输入框下方说明「还在拉」还是「暂时没有」。 */
    private void drawModelNoListStatus(GuiGraphics graphics, int centerX) {
        String text;
        int color;
        switch (modelRefreshState) {
            case LOADING -> {
                text = Lang.text("guide.model.refetching").getString();
                color = COLOR_CHECK_PENDING;
            }
            case FAILED -> {
                text = Lang.text("guide.model.refetch_failed").getString();
                color = COLOR_NEUTRAL;
            }
            default -> {
                return;
            }
        }
        centeredText(graphics, Component.literal(text), centerX, modelPanel().noModelsStatusY(), color);
    }

    /**
     * 表格非空时，在表格正中偏下一行提示「正在刷新」或「刷新失败」。
     * <p>贴在表格底部而不是正中：盖住内容会让正在看的人读不下去，
     * 而这里只要「能看到有这么一句」就够了。
     */
    private void drawModelRefreshStatus(GuiGraphics graphics, int centerX) {
        String text;
        int color;
        switch (modelRefreshState) {
            case LOADING -> {
                text = Lang.text("guide.model.refreshing").getString();
                color = COLOR_CHECK_PENDING;
            }
            case FAILED -> {
                text = Lang.text("guide.model.refresh_failed_cached").getString();
                color = COLOR_CHECK_WARN;
            }
            default -> {
                return;
            }
        }
        centeredText(graphics, Component.literal(text), centerX, modelTableBottom() - this.font.lineHeight - 2, color);
    }

    /** 拿不到模型清单时，标题下那行说明。 */
    private static final String MODEL_LIST_MISSING_KEY = "guide.model.list_missing";

    /**
     * 第 3 步现在为什么不能继续；能继续时返回 {@code null}。
     * <p>与其它两步同一套用法：按钮灰态与 tooltip 共用同一份原因。
     * <p>条件是「选了一个模型，或在自定义里填了模型标识」——两处都空就拦住。
     */
    private String modelBlockReason() {
        ModelTablePanel panel = modelPanel();
        String model = panel.effectiveModel();
        if (model == null || model.isBlank()) {
            if (panel.isBasicMode()) {
                return Lang.text("guide.block.no_model").getString();
            }
            if (panel.isCustomReady()) return Lang.text("guide.block.custom_model_loading").getString();
            return Lang.text("guide.block.choose_model").getString();
        }
        return null;
    }

    /**
     * 点「继续」时把模型写进 Verity 的配置。
     *
     * @return {@code false} 表示被拦下，不该翻页
     */
    private boolean commitModel() {
        String model = modelPanel().effectiveModel();
        if (model == null || model.isBlank()) {
            Log.info("[Guide] MODEL_MISSING | STEP=" + step);
            return false;
        }
        VerityConfigManager.ConfigData data = VerityConfigManager.loadVerityConfig();
        boolean custom = shouldUseCustomModel();
        if (model.equals(data.model) && custom == data.useCustomModel) return true;
        data.model = model;
        data.useCustomModel = custom;
        VerityConfigManager.saveAll(data, data.provider);
        Log.info("[Guide] MODEL_COMMITTED | aiModel=" + model
                + " | useCustomAiModel=" + custom
                + " | aiProvider=" + data.provider);
        return true;
    }

    /**
     * 这次选的模型要不要把 {@code useCustomAiModel} 置 true。
     *
     * <p>Verity 的取值逻辑是
     * <pre>
     *   resolve(provider, preset, useCustomModel, customModel)
     *     → provider == OLLAMA || useCustomModel ? customModel : preset.getModel(provider)
     * </pre>
     * 只有 true 才会用我们写的 {@code aiModel}，否则一律退回
     * Verity 自带的预设表。所以规则是：
     *
     * <ul>
     *   <li><b>DeepSeek / 智谱：恒为 true</b>。这两家 Verity 的预设表里根本没有
     *       （它们都走 OPENAI，预设表给的是 gpt-5.4-*），必须靠自定义模型才有意义。
     *       基础模式给它们选的那两档也是我们自己定的，同样得走自定义这条路；</li>
     *   <li><b>其余提供商的高级模式：true</b>（玩家在表里挑了具体模型）；</li>
     *   <li><b>其余提供商的基础模式：false</b>（用的是 Verity 自己那套预设）。</li>
     * </ul>
     */
    private boolean shouldUseCustomModel() {
        if (isDeepSeekOrZhipu()) return true;
        return !modelPanel().isBasicMode();
    }

    /** 第 1 步选的是不是 DeepSeek 或智谱。 */
    private boolean isDeepSeekOrZhipu() {
        return "DeepSeek".equals(pickedProvider) || "智谱".equals(pickedProvider);
    }

    /**
     * 第 3 步的每帧推进：同步主按钮的禁用原因，并<b>在玩家做出选择后立刻写配置</b>。
     *
     * <p>为什么不等「继续」：选模型是这一步唯一要做的事，做完就该落地。
     * 玩家选完就把窗口关了（或直接按 Esc 退出引导）也应该是配好的，
     * 而不是「看起来选了，其实没写进去」。
     *
     * <p>「继续」里的 {@link #commitModel()} 仍然保留，作为兜底：
     * 一帧都没跑过就点继续（极端情况），或者写盘在后台还没落完时，
     * 那一次会再确认一遍——它是幂等的，值相同就直接返回，不会多写。
     */
    private void tickModelStep() {
        if (mainButton != null) {
            mainButton.setBlockedReason(modelBlockReason());
        }
        applyModelIfChanged();
    }

    /**
     * 玩家当前的选择与配置里记的不一致时，立刻写进配置。
     *
     * <p>分两种情形：
     * <ul>
     *   <li><b>点选类</b>（基础模式点预设、高级模式点整行）：一下就能定下来，立即写；</li>
     *   <li><b>打字</b>（自定义输入框）：每敲一个字都写盘太浪费，停手
     *       {@link #MODEL_APPLY_DEBOUNCE_MS} 毫秒后再写。</li>
     * </ul>
     * <p>用「上一次已经写过的值」做比较，而不是每帧都读盘。
     */
    private void applyModelIfChanged() {
        String model = modelPanel().effectiveModel();
        if (model == null || model.isBlank()) {
            // 还没选：清掉待写状态，等玩家选了再说
            appliedModel = null;
            pendingModel = null;
            return;
        }
        boolean custom = shouldUseCustomModel();

        // 已经是这个值了，不用再写
        if (model.equals(appliedModel) && custom == appliedCustomModel) {
            pendingModel = null;
            return;
        }

        // 只有「高级模式里自己敲模型名」才需要防抖。
        // DeepSeek/智谱的基础模式恒为 custom=true，但那两行是点选、不是打字，
        // 所以这里看的是「玩家是不是真的在输入框里敲字」，不能直接用 custom。
        boolean typing = modelPanel().isCustomReady() && !modelPanel().isBasicMode();
        if (typing) {
            long now = System.currentTimeMillis();
            // 值又变了：重新计时
            if (!model.equals(pendingModel) || custom != pendingCustomModel) {
                pendingModel = model;
                pendingCustomModel = custom;
                modelEditAtMs = now;
                return;
            }
            // 同一个值但还没停手够久：再等等
            if (now - modelEditAtMs < MODEL_APPLY_DEBOUNCE_MS) return;
        }

        // 点选类，或者打字已经停手：写
        if (commitModel()) {
            appliedModel = model;
            appliedCustomModel = custom;
            pendingModel = null;
            Log.info("[Guide] MODEL_APPLIED_EARLY | aiModel=" + model
                    + " | useCustomAiModel=" + custom
                    + " | TYPING=" + typing);
        }
    }

    /** 自定义输入框的写盘防抖窗口。 */
    private static final long MODEL_APPLY_DEBOUNCE_MS = 800L;

    /**
     * 第 3 步当前该显示的份数（0..{@link #SUB_STEPS}）。
     *
     * <ul>
     *   <li>基础模式：选了一个预设（快速/专家）→ 2，没选 → 0；</li>
     *   <li>高级模式：选了表里某个模型 → 2；选「自定义」有内容 → 2、空着 → 1；
     *       什么都没选 → 0。</li>
     * </ul>
     *
     * <p>「自定义」以前按「停手满 1 秒」才升到 2，于是玩家填完字、立刻按「继续」时
     * 进度条还停在 1，看起来像是没生效。现在只要内容不为空就是 2。
     */
    private int modelStepSubSteps() {
        ModelTablePanel panel = modelPanel();
        // 基础模式：只要选了一个预设（快速/专家）就是 +2——预设本身就是完整的选择，
        // 没有「填了一半」的中间态
        if (panel.isBasicMode()) {
            return panel.selectedPreset() != null ? 2 : 0;
        }
        // 选了表里某一行：直接 +2
        if (panel.selectedModel() != null) {
            return 2;
        }
        // 选了「自定义」：有内容 +2，空着 +1
        if (panel.isCustomSelected()) {
            return panel.isCustomReady() ? 2 : 1;
        }
        return 0;
    }

    // ---------- 校验结论行的通用画法 ----------
    /**
     * 画一行「图标 + 正文 + 可选链接」，并记下链接的可点区域。
     *
     * <p>第 1 步（网址校验）与第 2 步（Key 校验）的结论行长得一样，
     * 只有链接后面的措辞不同，所以共用这一份：两处各画一遍的话，
     * 改一次颜色或间距就得记得改两处。
     *
     * <p>链接的配色规则：只有方括号里的「[点击此处]」是青色（可点），
     * 前面那个空格和后面那段说明跟正文同色——整段一起上色的话，
     * 玩家分不清点哪儿才有用。
     *
     * @param tail 链接后面紧跟的文字；{@code null} 表示没有
     * @param link 长度为 4 的 int 数组，按 {@code left, right, top, bottom} 写入可点区域
     */
    private void drawStatusLine(GuiGraphics graphics, int x, int y,
                                Mark mark, int color, String message,
                                String tail, int[] link) {
        // 图标
        String symbol = mark.symbol();
        text(graphics, symbol, x, y, color);
        int textX = x + this.font.width(symbol) + CHECK_ICON_GAP;
        text(graphics, message, textX, y, color);

        if (tail == null) {
            clearLink(link);
            return;
        }

        String space = " ";
        String action = Lang.text("guide.link.click_here").getString();
        int afterText = textX + this.font.width(message);
        text(graphics, space, afterText, y, color);
        int actionX = afterText + this.font.width(space);
        text(graphics, action, actionX, y, COLOR_RETRY_LINK);
        text(graphics, tail, actionX + this.font.width(action), y, color);

        // 可点区域只覆盖「[点击此处]」本身
        link[0] = actionX;
        link[1] = actionX + this.font.width(action);
        link[2] = y;
        link[3] = y + this.font.lineHeight;
    }

    /** 把一个链接区域清空。 */
    private static void clearLink(int[] link) {
        link[0] = 0;
        link[1] = 0;
        link[2] = 0;
        link[3] = 0;
    }

    /** 点击是否落在某个链接区域内。 */
    private static boolean linkHit(int[] link, double mouseX, double mouseY) {
        return link[1] > link[0]
                && mouseX >= link[0] && mouseX < link[1]
                && mouseY >= link[2] && mouseY < link[3];
    }

    /** 结论对应的颜色。 */
    private static int checkColor(EndpointValidator.Result result) {
        return switch (result.level()) {
            case OK -> COLOR_CHECK_OK;
            case ERROR -> COLOR_CHECK_ERROR;
            case WARN -> COLOR_CHECK_WARN;
            case PENDING -> COLOR_CHECK_PENDING;
        };
    }

    /** 按结论挑图标形状。 */
    private static Mark iconFor(EndpointValidator.Result result) {
        return switch (result.level()) {
            case OK -> Mark.CHECK;
            case ERROR -> Mark.CROSS;
            case WARN -> Mark.DOT_WARN;
            case PENDING -> Mark.DOT_PENDING;
        };
    }

    /**
     * 整页唯一的那块滚动表格：顶部一行表头，下面每一项都是一个独立的框。
     * <p>每项单独画边框、彼此留空隙，读起来像一条一条的条目而不是一张密排的表。
     * 选中项边框变绿；「自定义」选中后它下方单独补一个输入框（见 {@link #initProviderPicker}）。
     */
    private void renderProviderList(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = pickerLeft();
        int top = pickerTop();
        int right = pickerRight();
        int bottom = pickerListBottom();
        int width = right - left;

        // 外层容器
        fill(graphics, left, top, right, bottom, COLOR_LIST_BG);
        graphics.renderOutline(left, top, width, bottom - top, COLOR_LIST_BORDER);

        // 表头：与项同宽，左列「提供商」、右列「介绍」，中间一条竖线
        int rowsTop = pickerRowsTop();
        fill(graphics, left + 1, top + 1, right - 1, rowsTop, 0xFF2A2A2A);
        int headerTextY = top + 1 + (PICKER_HEADER_HEIGHT - this.font.lineHeight) / 2;
        text(graphics, Lang.text("guide.table.header_provider").getString(), pickerNameX(), headerTextY, 0xFFFFFFFF);
        text(graphics, Lang.text("guide.table.header_desc").getString(), pickerDescX(), headerTextY, 0xFFFFFFFF);
        // 表头与各块之间的分隔线
        fill(graphics, left + 1, rowsTop - 1, right - 1, rowsTop, COLOR_LIST_BORDER);

        List<Providers.PickerOption> items = pickerItems();
        int scroll = Math.max(0, Math.min(pickerMaxScroll(), pickerScroll));
        pickerScroll = scroll;

        // 只画落在可视区里的块：滚动偏移可能停在半个块上，首块用 -scroll % ITEM 对齐
        int first = scroll / PICKER_ITEM_HEIGHT;
        int offset = scroll % PICKER_ITEM_HEIGHT;

        int rowRight = pickerRowRight();
        graphics.enableScissor(left + 1, rowsTop, rowRight, bottom - 1);
        for (int i = first; i < items.size(); i++) {
            int rowTop = rowsTop + (i - first) * PICKER_ITEM_HEIGHT - offset;
            if (rowTop >= bottom - 1) break;
            int rowBottom = rowTop + PICKER_ROW_HEIGHT;
            if (rowBottom <= rowsTop) continue;

            Providers.PickerOption item = items.get(i);
            // 还没选的时候「（请选择）」显示成选中态，与实际配置一致
            boolean selected = item.isPlaceholder()
                    ? !providerChosen()
                    : item.label().equals(pickedProvider);

            boolean hovered = mouseX >= left + 1 && mouseX < rowRight
                    && mouseY >= rowTop && mouseY < rowBottom;

            // 每一块：自己的底 + 自己的边框，块之间靠 PICKER_ROW_GAP 隔开
            // 「自定义」校验失败/警告时，这一块的底色与边框跟着变色，
            // 让玩家一眼看出红字说的是哪一项
            boolean tinted = item.isCustom() && customMode() && endpointCheck != null
                    && endpointCheck.level() != EndpointValidator.Level.OK;
            int itemBorderColor = selected
                    ? (tinted ? checkColor(endpointCheck) : COLOR_ROW_SELECTED)
                    : hovered ? 0xFFFFFFFF : COLOR_ITEM_BORDER;
            int itemBg = tinted
                    ? (endpointCheck.level() == EndpointValidator.Level.ERROR
                            ? 0x55FF0000   // 半透明红
                            : 0x55FFAA00)  // 半透明橙/黄共用的暖色
                    : selected ? 0x55336644 : hovered ? 0xFF2E2E2E : COLOR_ITEM_BG;

            fill(graphics, left + 1, rowTop, rowRight, rowBottom, itemBg);
            graphics.renderOutline(left + 1, rowTop, rowRight - left - 1, PICKER_ROW_HEIGHT,
                    itemBorderColor);

            int textY = rowTop + (PICKER_ROW_HEIGHT - this.font.lineHeight) / 2;

            // 左列：提供商名
            int nameColor = selected ? COLOR_ROW_SELECTED : hovered ? 0xFFFFFFFF : 0xFFDDDDDD;
            text(graphics, item.label(), pickerNameX(), textY, nameColor);

            // 右列：介绍。
            // 选中「自定义」时这一行的介绍位置被输入框盖住，这里就不必画了——
            // 画了也会被输入框的实心底色挡住，白白多一次绘制
            if (!item.desc().isEmpty() && !(item.isCustom() && customMode())) {
                int descColor = selected ? 0xFFE8E8E8 : hovered ? 0xFFE0E0E0 : 0xFF9A9A9A;
                // 超出右列宽度就截断加省略号，绝不越出这一块
                int maxWidth = rowRight - pickerDescX() - 4;
                text(graphics, trimToWidth(item.desc(), maxWidth), pickerDescX(), textY, descColor);
            }
        }
        graphics.disableScissor();

        // 右侧滚动条：内容装得下时不画
        int maxScroll = pickerMaxScroll();
        if (maxScroll > 0) {
            int trackTop = rowsTop;
            int trackHeight = bottom - 1 - trackTop;
            int thumbHeight = pickerScrollThumbHeight(trackHeight);
            int thumbY = trackTop + pickerScrollThumbOffset(trackHeight, thumbHeight, scroll);
            int trackX = pickerScrollTrackX();
            fill(graphics, trackX, trackTop, trackX + PICKER_SCROLL_WIDTH, bottom - 1, 0xFF3A3A3A);
            fill(graphics, trackX, thumbY, trackX + PICKER_SCROLL_WIDTH, thumbY + thumbHeight, 0xFFCCCCCC);
        }
    }

    /**
     * 把文字截到指定像素宽度内，超出部分换成省略号。
     * <p>中文按像素量宽，字符数不等于显示宽度，只能逐字累加。
     */
    private String trimToWidth(String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (this.font.width(text) <= maxWidth) return text;
        String ellipsis = "…";
        int budget = maxWidth - this.font.width(ellipsis);
        if (budget <= 0) return "";
        StringBuilder sb = new StringBuilder();
        int used = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int w = this.font.width(String.valueOf(c));
            if (used + w > budget) break;
            sb.append(c);
            used += w;
        }
        return sb + ellipsis;
    }

    /**
     * 「不想为 API 付费？」链接，放在「确认」按钮正上方。
     * <p>内容：普通文字 + 可点的绿色方括号，悬停出提示。
     */
    private void renderOllamaLink(GuiGraphics graphics, int mouseX, int mouseY) {
        // 有校验结论要显示时把这一行藏起来：结论行就落在它附近，
        // 两行叠在一起会互相压字
        if (endpointCheck != null) {
            resetOllamaLink();
            return;
        }

        int centerX = this.width / 2;
        int y = ollamaLinkY();

        String lead = Lang.text("guide.provider.free_lead").getString();
        String action = Lang.text("guide.link.click_here").getString();
        String tail = Lang.text("guide.provider.free_tail").getString();
        int leadW = this.font.width(lead);
        int actionW = this.font.width(action);
        int tailW = this.font.width(tail);
        int x = centerX - (leadW + actionW + tailW) / 2;

        text(graphics, lead, x, y, COLOR_NEUTRAL);
        text(graphics, action, x + leadW, y, COLOR_OK);
        text(graphics, tail, x + leadW + actionW, y, COLOR_NEUTRAL);

        // 记下可点区域，点击与悬停都用它
        this.ollamaLinkLeft = x + leadW;
        this.ollamaLinkRight = x + leadW + actionW;
        this.ollamaLinkTop = y;
        this.ollamaLinkBottom = y + this.font.lineHeight;

        if (ollamaLinkHovered(mouseX, mouseY)) {
            graphics.renderTooltip(this.font,
                    Lang.text("guide.ollama.tooltip"),
                    mouseX, mouseY);
        }
    }

    /** 清空 Ollama 链接的可点区域（隐藏它时要一并清掉，否则会留下看不见的可点区）。 */
    private void resetOllamaLink() {
        this.ollamaLinkLeft = 0;
        this.ollamaLinkRight = 0;
        this.ollamaLinkTop = 0;
        this.ollamaLinkBottom = 0;
    }

    /** 鼠标是否停在「点击此处」上。 */
    private boolean ollamaLinkHovered(int mouseX, int mouseY) {
        return mouseX >= ollamaLinkLeft && mouseX < ollamaLinkRight
                && mouseY >= ollamaLinkTop && mouseY < ollamaLinkBottom;
    }

    /**
     * Ollama 链接的 Y：紧贴在「确认」按钮上方。
     * <p>它的位置只由按钮决定，不跟表格高度走：表格最高只到它的上沿，
     * 所以窗口怎么变，这行小字都稳稳落在按钮正上方。
     */
    private int ollamaLinkY() {
        return this.height - BUTTON_BOTTOM_MARGIN - this.font.lineHeight - 8;
    }

    /** 提示行的 Y：按钮下方，不挤占表格。 */
    private int providerHintY() {
        return this.height - BUTTON_BOTTOM_MARGIN + BUTTON_HEIGHT + 6;
    }

    /**
     * 点击是否落在「自定义」那一行的 Endpoint 输入框上。
     * <p>那块区域在表格内部，但视觉上已经是输入框；不把它从「点选行」里
     * 摘出来，点击会被列表逻辑吃掉，输入框永远拿不到焦点。
     */
    private boolean isEndpointBoxHit(double mouseX, double mouseY) {
        return endpointBox != null
                && mouseX >= endpointBox.getX() && mouseX < endpointBox.getX() + endpointBox.getWidth()
                && mouseY >= endpointBox.getY() && mouseY < endpointBox.getY() + endpointBox.getHeight();
    }

    /**
     * 鼠标位置落在表格的哪一行上；不在表格内时返回 {@code null}。
     * <p>换算方式与 {@link #renderProviderList} 的绘制保持一致：
     * 先算行号，再用同一个滚动偏移反推这一行的屏幕位置。
     */
    private String pickerRowAt(double mouseX, double mouseY) {
        int left = pickerLeft();
        int right = pickerRight();
        int bottom = pickerListBottom();
        // 表头区域不算在内：它不是可选项
        if (mouseX < left + 1 || mouseX >= right
                || mouseY < pickerRowsTop() || mouseY >= bottom - 1) {
            return null;
        }

        List<Providers.PickerOption> items = pickerItems();
        int scroll = Math.max(0, Math.min(pickerMaxScroll(), pickerScroll));
        int first = scroll / PICKER_ITEM_HEIGHT;
        int offset = scroll % PICKER_ITEM_HEIGHT;

        for (int i = first; i < items.size(); i++) {
            int rowTop = pickerRowsTop() + (i - first) * PICKER_ITEM_HEIGHT - offset;
            if (mouseY >= rowTop && mouseY < rowTop + PICKER_ROW_HEIGHT) {
                return items.get(i).label();
            }
            if (rowTop >= bottom) break;
        }
        return null;
    }

    /**
     * 自绘列表/表格的滚动条拖动。
     * <p>第 1 步的提供商列表与第 3 步的模型表都是自绘的、不是控件，
     * 所以「按下滚动条 → 划动 → 松开」这一整条链都必须由界面自己转交；
     * 否则事件落到 {@code super} 就断了，滑块会停在原地不动。
     */
    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (position == Position.STEP && step == STEP_PROVIDER) {
            if (pickerDraggingScroll && button == 0) {
                pickerScrollFromMouseY(mouseY);
                return true;
            }
        }
        if (position == Position.STEP && step == STEP_MODEL) {
            if (modelPanel().mouseDragged(mouseX, mouseY, button, dragX, dragY)) {
                return true;
            }
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    /** 松开鼠标：结束滚动条的拖动。 */
    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && pickerDraggingScroll) {
            pickerDraggingScroll = false;
        }
        if (position == Position.STEP && step == STEP_MODEL) {
            // 拖动结束后仍然交给 super：控件（搜索框等）可能也记着自己的拖动状态
            modelPanel().mouseReleased(mouseX, mouseY, button);
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    /**
     * 第 1 步的列表滚轮、第 3 步的模型表滚轮。
     * <p>先于 {@code super} 处理：表格是自绘的，交给控件链的话会被当成「没人要」的事件。
     */
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (position == Position.STEP && step == STEP_PROVIDER) {
            if (mouseX >= pickerLeft() && mouseX < pickerRight()
                    && mouseY >= pickerTop() && mouseY < pickerListBottom()
                    && pickerMaxScroll() > 0) {
                int before = pickerScroll;
                // 一次滚一块，半块滚动会让列表看起来在抖
                pickerScroll = Math.max(0, Math.min(pickerMaxScroll(),
                        pickerScroll - (int) Math.round(delta) * PICKER_ITEM_HEIGHT));
                // 输入框钉在「自定义」那一块下方，块随滚动移动，输入框也得跟着走
                if (endpointBox != null && pickerScroll != before) {
                    endpointBox.setY(customBoxY());
                }
                return true;
            }
        }
        // 第 3 步的表格同样是自绘的，滚轮必须在这里转交给它，
        // 否则表格里的控件（搜索框、自定义输入框、搜索按钮）都不吃滚轮，
        // 事件一路落到 super 就被丢掉了——表现为「滚动条完全没反应」
        if (position == Position.STEP && step == STEP_MODEL) {
            if (modelPanel().mouseScrolled(mouseX, mouseY, delta)) {
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    /**
     * 打开 Modpack Helper 的旧存档导入界面。
     * <p>「跳过，直接开始配置」之后回到<b>本页</b>而不是直接开始：玩家是在引导途中
     * 顺路导存档，引导的进度不该因此丢掉。
     * <p>调用失败（没装 / 版本对不上）时什么都不做，按钮的悬停提示已经说清楚了。
     */
    private void importLegacy() {
        ModpackHelperBridge.openLegacySaveImport(this, () ->
                Minecraft.getInstance().setScreen(GuideScreen.startKeepingAnswers(onFinished)));
    }

    /**
     * 结束引导：状态置为 normal，然后回到<b>来处</b>。
     * <p>从配置界面点进来的（{@code onFinished} 非空）就回配置界面；
     * 首次启动进来的（{@code onFinished} 为空）回主界面。
     * <p>「跳过」「完成」都走这里，所以它们的行为是「哪来回哪」，
     * 不会平白跳到配置界面。
     */
    private void finish() {
        // 引导结束：把残留的遮罩时间清掉（一次性开关不在这里恢复——
        // 本次启动已经用过了，之后从任何入口进来都不再播）
        fadeInStartMs = 0L;
        GameState.finishGuide();
        if (onFinished != null) {
            onFinished.run();
            return;
        }
        Minecraft.getInstance().setScreen(titleScreenWithFadeIn());
    }

    /**
     * 新建一个<b>会淡入</b>的主界面。
     *
     * <h3>为什么不能直接 setScreen(null)</h3>
     * {@code Minecraft.setScreen(null)} 在「没有存档在跑」时会自己造一个主界面：
     * <pre>
     *   if (screen == null &amp;&amp; this.level == null) {
     *       screen = new TitleScreen();     // 无参构造 = fadeIn false
     *   }
     * </pre>
     * 而原版的淡入由 {@code fadeIn} 这个构造参数决定
     * （{@code TitleScreen(boolean)} 存进字段后，{@code render()} 里
     * 用 {@code (millis - start) / 1000f} 算淡入系数）。
     * 启动时 {@code Minecraft} 用的是 {@code new TitleScreen(true)}，所以只有
     * 启动后第一次能看到淡入；之后任何一次回主菜单走 {@code setScreen(null)}
     * 拿到的都是不带淡入的那个。
     *
     * <p>所以这里干脆自己造一个 {@code new TitleScreen(true)} 传进去：
     * 引导退出回到主界面时，也能重新看到一次淡入，与启动时一致。
     * 这样既不需要反射改字段，也不需要拦截界面切换事件
     * （{@code ScreenEvent.Opening} 在 1.20.1 的 Forge 里根本没有被触发）。
     *
     * <p>成本可以忽略：创建筑界面就是建几个按钮，原版自己每次回主菜单也这么干。
     */
    private static Screen titleScreenWithFadeIn() {
        return new net.minecraft.client.gui.screens.TitleScreen(true);
    }

    /**
     * 结束页的「进入Verity JE配置页面」：先把引导收尾，再打开配置界面。
     * <p>必须是玩家<b>主动点这个按钮</b>才会打开配置界面——这是它与
     * {@link #finish()} 的唯一区别。之前把它实现成「调 finish()，配置界面由
     * {@code onFinished} 建」，结果首次启动那条路的 {@code onFinished}
     * 也被设成了「打开配置界面」，于是点「跳过」和点「完成」都会莫名其妙
     * 跳到配置页。现在两者彻底分开：
     * <ul>
     *   <li>{@code finish()} —— 哪来回哪；</li>
     *   <li>这个方法 —— 无论来处，一律打开配置界面。</li>
     * </ul>
     *
     * <p>收尾动作（{@link GameState#finishGuide()} 与清遮罩）复用 {@link #finish()}
     * 里那一段：玩家点了这个按钮就算走完了引导，下次启动不该再问「是否继续」。
     */
    private void openVerityConfig() {
        finishAndThen(() -> Minecraft.getInstance().setScreen(buildVerityConfig()));
    }

    /**
     * 收尾并把「接下来去哪」交给调用方决定。
     * <p>不直接复用 {@link #finish()} 是因为它末尾会按 {@code onFinished} 跳转，
     * 而这里要的是「收尾 + 我自己指定目的地」。
     */
    private void finishAndThen(Runnable destination) {
        fadeInStartMs = 0L;
        GameState.finishGuide();
        destination.run();
    }

    // ---------- 渲染 ----------

    // ================= 进度条 =================

    /** 标题左边缘，也是整块标题区的起点。 */
    private static int titleLeft() {
        return BACK_BUTTON_MARGIN + BACK_BUTTON_WIDTH + TITLE_GAP;
    }

    /** 进度条左端：紧跟在标题文字右侧。 */
    private int barLeft() {
        return titleLeft() + this.font.width(this.title) + BAR_TITLE_GAP;
    }

    /** 进度条右端：屏幕右边缘留 {@link #BAR_RIGHT_MARGIN}。 */
    private int barRight(int screenWidth) {
        return screenWidth - BAR_RIGHT_MARGIN;
    }

    /**
     * 标题行的 Y。
     * <p>「标题 + 下方一行标签」作为整块，相对「←」按钮垂直居中。
     * 进度条与标题同一行，标签与「2/5」同一行，都从这两个 Y 派生。
     */
    private int titleRowY() {
        int labelHeight = Math.round(this.font.lineHeight * TICK_LABEL_SCALE);
        int blockHeight = this.font.lineHeight + TICK_LABEL_GAP + labelHeight;
        int buttonCenterY = BACK_BUTTON_MARGIN + BACK_BUTTON_HEIGHT / 2;
        // 四舍五入而不是整数除法：块高为奇数时不会稳定偏上 0.5px
        return buttonCenterY - Math.round(blockHeight / 2.0f);
    }

    /** 标签行的 Y：细条下方的小字与「2/5」共用这条基线。 */
    private int labelRowY() {
        return titleRowY() + this.font.lineHeight + TICK_LABEL_GAP;
    }

    /** 进度条的 Y：与标题同一行、垂直居中。 */
    private int barY() {
        return titleRowY() + (this.font.lineHeight - BAR_HEIGHT) / 2;
    }

    /** 进度条总宽。 */
    private int barFullWidth() {
        return barRight(this.width) - barLeft();
    }

    /** 「完成」标记在进度条上的 x：最右端，与绿色填充的终点对齐。 */
    private int finishTickX() {
        return barLeft() + barFullWidth();
    }

    /**
     * 「完成」标记（进度条最右端）的颜色。
     * <p>走到结束页就是金色；否则与其它未到达的步骤一样是淡灰。
     * <p>它没有「当前」状态——结束页本身就是终点，不需要再用绿色区分。
     */
    private int finishTickColor() {
        return position == Position.FINISH ? COLOR_DONE : COLOR_TODO;
    }

    /** 「完成」标记是否可点：只有已经到达过（结束页）才可点。 */
    private boolean isFinishClickable() {
        return position == Position.FINISH;
    }

    /**
     * 推进进度条动画：从上一位置平滑过渡到目标位置。
     *
     * <p>做法是「补间」而不是「匀速追赶」：记录起点值、终点值和起始时间，
     * 每帧把 0..1 的时间经缓动曲线映射成 0..1 的位移比例。
     *
     * <p>这里只管<b>前进 / 后退</b>（翻页、切换提供商）：
     * 曲线是指数缓出，时长 {@link #BAR_MOVE_MS}。
     * 进度条的<b>展开</b>是另一条独立的动画，见 {@link #appearProgress()}。
     */
    private void tickBarAnimation() {
        int target = targetSubSteps();
        long now = System.currentTimeMillis();

        // 首次绘制：不做动画，直接对齐目标（冷启动不该看到进度条自己爬）。
        // 欢迎页上进度条不显示，这里对没意义。
        if (lastAnimFrameMs == 0L) {
            lastAnimFrameMs = now;
            shownSubSteps = target;
            animFrom = target;
            animTo = target;
            animStartMs = now;
            animating = false;
            return;
        }

        // 目标变了：以当前显示值为起点，开一段新的缓出过渡
        if (target != animTo) {
            animFrom = shownSubSteps;
            animTo = target;
            animStartMs = now;
            animating = true;
        }

        if (!animating) {
            shownSubSteps = target;
            return;
        }

        float t = (now - animStartMs) / (float) BAR_MOVE_MS;
        if (t >= 1.0f) {
            shownSubSteps = animTo;
            animating = false;
        } else {
            // 指数缓出：开头极快、末尾极缓
            float eased = easeOutExpo(t);
            shownSubSteps = animFrom + (animTo - animFrom) * eased;
        }
        lastAnimFrameMs = now;
    }

    /**
     * 指数缓出曲线：{@code t=1} 时为 1，其余时刻为 {@code 1 - 2^(-10t)}。
     * <p>开头推进得极快（前 10% 的时间就走过约一半），后面无限趋缓。
     * 纯指数在 t=0 处会从 0 跳到 0.00098，肉眼看不出来；t=1 处收不到 1，
     * 所以显式特判，避免最后一帧留下千分之一的残余。
     */
    private static float easeOutExpo(float t) {
        if (t >= 1.0f) return 1.0f;
        return 1.0f - (float) Math.pow(2.0, -10.0 * t);
    }

    /**
     * {@code LinearOutSlowIn} 曲线（Material Design 的标准进场缓动）。
     * <p>标准写法是一条以 {@code (0.35, 0)} 与 {@code (0.25, 1)} 为控制点的立方贝塞尔。
     * 这里用二分法反解「给定时间比例 t，位移比例是多少」——
     * 贝塞尔是参数曲线，直接取 t 当参数会得到错误的时序。
     */
    private static float linearOutSlowIn(float t) {
        if (t <= 0.0f) return 0.0f;
        if (t >= 1.0f) return 1.0f;

        // 三次贝塞尔的控制点：P0=(0,0) P1=(0.35,0) P2=(0.25,1) P3=(1,1)
        final double x1 = 0.35, x2 = 0.25;
        final double y1 = 0.0, y2 = 1.0;

        // 先在参数 u 上二分，找到使 x(u) == t 的那个 u
        double lo = 0.0, hi = 1.0;
        for (int i = 0; i < 20; i++) {
            double u = (lo + hi) * 0.5;
            if (bezier(u, x1, x2) < t) {
                lo = u;
            } else {
                hi = u;
            }
        }
        return (float) bezier((lo + hi) * 0.5, y1, y2);
    }

    /** 三次贝塞尔曲线在一个轴上的取值（端点固定为 0 与 1）。 */
    private static double bezier(double u, double p1, double p2) {
        double inv = 1.0 - u;
        // 3(1-u)²u·p1 + 3(1-u)u²·p2 + u³
        return 3 * inv * inv * u * p1 + 3 * inv * u * u * p2 + u * u * u;
    }

    /**
     * 入场遮罩的不透明度 0..1；1 是全黑，0 是已经消失。
     * <p>返回 0 表示本轮不播，调用方直接跳过绘制。
     * <p><b>曲线选的是 {@code linearOutSlowIn}，不是 {@code easeOutExpo}。</b>
     * 指数缓出乍看合理，实测 100ms 就掉到 31%、150ms 已接近不可见——
     * 等于有效淡出只有前 150ms，后面是黑幕「啪」地消失。
     * LinearOutSlowIn 是 Material 的标准进场曲线，前段平缓、后段收敛，
     * 整段都看得见在散开，更接近视频淡出。
     */
    private float fadeInAlpha() {
        // 首帧才开始计时：init() 与真正渲染之间可能隔一秒多，
        // 提前计时会让动画在看不见的时候就播完（见 fadePending 的注释）。
        if (fadePending) {
            fadePending = false;
            fadeInStartMs = System.currentTimeMillis();
        }
        float alpha = fadeAlphaAt(fadeInStartMs);
        if (alpha <= 0.0f && isFadeFinished(fadeInStartMs)) {
            // 播完清掉，之后每帧都走早退，不再算时间。
            //
            // 清零前必须把登记过的控件放回基准位置：applyIntroOffsets()
            // 见到 fadeInStartMs == 0 就提前返回，若控件还停在偏移处，
            // 就会永远歪着——按钮停在屏幕外、或者「←」错位在左边。
            restoreIntroBase();
            fadeInStartMs = 0L;
        }
        return alpha;
    }

    /** 本界面用的入场遮罩；起点取 {@link #fadeInStartMs}。 */
    private void renderFadeInMask(GuiGraphics graphics) {
        renderFadeInMask(graphics, this, fadeInStartMs);
    }

    /**
     * 画一层盖住整个屏幕的黑幕。供其它界面复用（{@code ResumePrompt} 的确认框）。
     *
     * <h3>已知限制：盖得住背景与控件底纹，盖不住文字</h3>
     * 文字走 {@code RenderType.text*()}，黑幕走 {@code RenderType.gui()}，
     * 两者在 {@code MultiBufferSource.BufferSource} 里是两个独立批次，
     * 而 {@code endBatch()} 按内部 HashMap 的 keySet 顺序提交——
     * 这个顺序由 RenderType 的 hash 决定，与绘制先后无关。
     *
     * <h3>为什么「整体着色」这条路也走不通</h3>
     * 试过用 {@code RenderSystem.setShaderColor(1,1,1,alpha)} 包住整帧，
     * 期望方块与文字一起变暗。日志证明数值完全正确
     * （overlay 从 0.9999 平滑降到 0.44），但画面上<b>毫无变化</b>。
     * 原因是文字颜色被<b>烘焙进顶点</b>：{@code BakedGlyph.render(...)} 直接
     * 接收一个 {@code int} 颜色参数写进顶点数据，不读 shader 的 ColorModulator。
     * 所以 setShaderColor 对文字无效。
     *
     * <p><b>试过但都无效的做法</b>（避免以后重复踩）：
     * <ul>
     *   <li>{@code fill} 后加 {@code flush()}；</li>
     *   <li>{@code flush} → {@code fill} → {@code flush} 两段式；</li>
     *   <li>直接往 {@code gui()} 批次写顶点；</li>
     *   <li>手动 {@code endBatch(RenderType.text(...))} 先提交文字再提交 gui()；</li>
     *   <li>{@code RenderSystem.setShaderColor} 整体着色。</li>
     * </ul>
     *
     * <p>结论：要让文字也淡化，只能逐个改文字的绘制方式（把 alpha 乘进每个
     * drawString 的颜色里），改动面覆盖整个界面，暂不做。
     * 当前保持最简实现：背景与控件底纹能被压暗，淡出观感基本成立。
     */
    static boolean renderFadeInMask(GuiGraphics graphics, net.minecraft.client.gui.screens.Screen screen,
                                    long startMs) {
        float overlay = fadeAlphaAt(startMs);
        if (overlay <= 0.0f) return isFadeFinished(startMs);
        int a = Math.round(overlay * 255.0f);
        if (a <= 0) return true;
        graphics.fill(0, 0, screen.width, screen.height, a << 24);
        return false;
    }

    /** 给定起始时间，算出当前不透明度（0 表示没有遮罩应该显示）。 */
    static float fadeAlphaAt(long startMs) {
        if (startMs == 0L) return 0.0f;
        long elapsed = System.currentTimeMillis() - startMs;
        if (elapsed >= FADE_IN_MS) return 0.0f;
        return 1.0f - linearOutSlowIn(elapsed / (float) FADE_IN_MS);
    }

    /** 动画是不是已经播完。 */
    private static boolean isFadeFinished(long startMs) {
        return startMs != 0L && System.currentTimeMillis() - startMs >= FADE_IN_MS;
    }

    /**
     * 出现动画的进度 0..1：点「开始」后底槽从左侧拉出。
     * <p>用 {@code LinearOutSlowIn} + 1000ms，与绿条的推进（指数缓出 600ms）各自独立。
     * <p>若起始时间尚未设置（正常不会发生），就地补一个，避免进度条永远不出现。
     */
    private float appearProgress() {
        if (appearStartMs == 0L) {
            appearStartMs = System.currentTimeMillis();
        }
        long elapsed = System.currentTimeMillis() - appearStartMs;
        if (elapsed >= BAR_APPEAR_MS) return 1.0f;
        return linearOutSlowIn(elapsed / (float) BAR_APPEAR_MS);
    }

    /**
     * 绘制进度条整体：底槽、绿色填充、步骤细条与标签。
     *
     * <p>布局：9 份 = 3 步 × 3 份。3 个步骤细条画在每步的<b>起点</b>，
     * 即第 0、3、6 份的边界；最后一步走完时绿条贴到最右端。
     *
     * <p><b>动画：</b>绿条长度由 {@link #shownSubSteps} 决定，它是一个
     * 跨页面存活的静态值，每帧向 {@link #targetSubSteps()} 靠近，
     * 所以翻页都是平滑推进而不是瞬间跳变。
     */
    private void renderBar(GuiGraphics graphics) {
        if (!barExpanded) return;

        int left = barLeft();
        int fullWidth = barFullWidth();
        int totalSubSteps = GameState.STEPS * SUB_STEPS;
        int y = barY();

        // 出现动画：底槽与内容都按这个比例从左侧拉出。
        // 用「可见宽度」而不是逐个元素淡入：整条像是被「拉」出来，更连贯。
        float appear = appearProgress();
        if (appear <= 0.0f) return;
        int visibleWidth = Math.round(fullWidth * appear);

        // 进度条整块属于「步骤指示」，按需求<b>不参与淡化</b>：
        // 下面一律用 graphics 的原始调用，不走带 alpha 的 fill()/drawScaled()。
        // 1. 底槽：深灰，按出现进度铺开
        graphics.fill(left, y, left + visibleWidth, y + BAR_HEIGHT, COLOR_TRACK);

        // 2. 绿色填充：按平滑后的份数算长，再乘出现进度
        int fillWidth = Math.round(shownSubSteps / totalSubSteps * fullWidth * appear);
        if (fillWidth > 0) {
            graphics.fill(left, y, left + fillWidth, y + BAR_HEIGHT, COLOR_FILL);
        }

        // 3. 步骤细条与标签：当前位置还没被「拉」到的先不画，
        //    这样它们会随着进度条的铺开依次出现，而不是提前悬在空处
        for (int i = 0; i < GameState.STEPS; i++) {
            int tickX = left + Math.round((float) (i * SUB_STEPS) / totalSubSteps * fullWidth);
            if (tickX > left + visibleWidth) continue;

            int color = tickColor(i);
            // 细条比槽上下各多出 1px，形成突出的小刻度
            int tickTop = y - (TICK_HEIGHT - BAR_HEIGHT) / 2;
            graphics.fill(tickX, tickTop, tickX + TICK_WIDTH, tickTop + TICK_HEIGHT, color);

            // 标签：与「2/5」同一基线、同一字号，左边缘对齐细条
            drawScaledSolid(graphics, tickLabel(i), tickX, labelRowY(), TICK_LABEL_SCALE, color);
        }

        // 4. 「完成」标记：进度条最右端，表示整轮引导的终点
        if (visibleWidth >= fullWidth) {
            int fx = finishTickX();
            int fColor = finishTickColor();
            int tickTop = y - (TICK_HEIGHT - BAR_HEIGHT) / 2;
            graphics.fill(fx - TICK_WIDTH, tickTop, fx, tickTop + TICK_HEIGHT, fColor);
            // 标签右对齐到进度条末端，避免文字超出屏幕
            String label = finishLabel();
            int labelWidth = Math.round(this.font.width(label) * TICK_LABEL_SCALE);
            drawScaledSolid(graphics, label, fx - labelWidth, labelRowY(), TICK_LABEL_SCALE, fColor);
        }
    }

    /** 在标签行下方画一条金色细线，表示这一段可点。 */
    private void drawHoverUnderline(GuiGraphics graphics, int x0, int x1) {
        int lineY = labelRowY() + Math.round(this.font.lineHeight * TICK_LABEL_SCALE) + 1;
        fill(graphics, x0, lineY, x1, lineY + 1, COLOR_DONE);
    }

    /** 以左上角为基准缩放绘制一段文字。 */
    private void drawScaled(GuiGraphics graphics, String content,
                            int x, int y, float scale, int color) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1.0f);
        text(graphics, content, 0, 0, color);
        graphics.pose().popPose();
    }

    // ================= 入场淡入：内容自身按 alpha 绘制 =================
    //
    // 为什么逐个乘 alpha，而不是盖黑幕或整体着色：
    //   - 盖黑幕（fill）走 gui() 批次，文字走 text() 批次，
    //     两者提交顺序由 HashMap 决定，黑幕压不住文字；
    //   - RenderSystem.setShaderColor 是全局乘数，但文字颜色被烘焙进顶点
    //     （BakedGlyph.render 直接收 int 颜色），所以对文字无效。
    // 结论：只有把 alpha 乘进每个绘制调用自己的颜色里才可靠。
    // 下面这几个封装就是统一入口，绘制尽量都走它们。

    /**
     * 本帧缓存的淡入保留比例，{@code NaN} 表示本帧还没算过。
     * <p><b>为什么需要缓存：</b>每次 {@link #faded(int)} 都会走一遍
     * {@code fadeRetained()} → {@code fadeInAlpha()}，而后者要取
     * {@code System.currentTimeMillis()} 并做分支判断。一次渲染里
     * 有几十个颜色要乘 alpha（正文、按钮标签、进度条、注解……），
     * 每帧就会重复几十次相同的计算，纯属浪费。
     */
    private float fadeRetainedCache = Float.NaN;

    /** 本帧的淡入不透明度：0 = 全透明（刚出现），1 = 完全不透明（播完）。 */
    private float fadeRetained() {
        if (Float.isNaN(fadeRetainedCache)) {
            fadeRetainedCache = 1.0f - fadeInAlpha();
        }
        return fadeRetainedCache;
    }

    // ---------- 入场位移：按钮「丝滑浮出」 ----------
    //
    // 淡入改动只覆盖了本类自己画的文字与方块。原版 Button 的底纹与文字
    // 由父类 ButtonRenderer 绘制，改不了它的 alpha；所以按钮改用<b>位移</b>
    // 参与入场：屏幕下方的按钮从下边缘浮上来，左上角的「←」从左边缘滑进来。

    /**
     * 中部按钮的起始位移量（像素，GUI 坐标）。
     * <p>取一个足够大的值，让按钮一开始<b>整个在屏幕下沿之外</b>，
     * 而不是只从正文下沿往上挪一点（28px 时看着就像从正文底部冒出来）。
     * 按钮本身在 {@code height - 40} 处，再往下 60 就完全出屏了。
     */
    private static final float RISE_DISTANCE = 62.0f;
    /** 左上角按钮从左边缘滑入的原始位移量。 */
    private static final float SLIDE_DISTANCE = 30.0f;

    // ---------- 缓动 ----------

    /**
     * 带轻微回弹的缓出（easeOutBack），用于入场位移。
     *
     * <p>公式 {@code 1 + c3*(t-1)^3 + c1*(t-1)^2}，其中
     * {@code c1 = 1.70158}、{@code c3 = c1 + 1}。
     * 它在 {@code t} 接近 1 时会<b>略微冲过 1</b>（最大约 1.1），再回落到 1，
     * 这就是「弹一下」的来源。
     *
     * <h3>为什么不用 fadeInAlpha 那条 linearOutSlowIn</h3>
     * 那条是单调的，只减速不超调，做不出回弹。两者分工：
     * <ul>
     *   <li>文字的 alpha 用 {@code linearOutSlowIn}——透明度不该冲过 1（会闪）；</li>
     *   <li>按钮的位移用 {@code easeOutBack}——位置可以轻微过冲再回来。</li>
     * </ul>
     *
     * @param t 0..1 的时间进度
     * @return 位移完成度，峰值略大于 1
     */
    static float easeOutBack(float t) {
        if (t <= 0.0f) return 0.0f;
        if (t >= 1.0f) return 1.0f;
        final float c1 = 1.70158f;
        final float c3 = c1 + 1.0f;
        float u = t - 1.0f;
        return 1.0f + c3 * u * u * u + c1 * u * u;
    }

    /**
     * 入场位移的时长，比文字淡入短。
     *
     * <h3>为什么位移要更短</h3>
     * 与文字共用 {@link #FADE_IN_MS}（1000ms）时，按钮在 500ms 之后每帧
     * 只挪不到 0.5px，要持续 500 多毫秒——低于肉眼能分辨的位移量，
     * 看起来就是「动画卡住了半秒」，其实是缓动尾部太缓。
     * 实测（60fps 逐帧）：连续 32 帧位移 < 0.5px。
     *
     * <p>600ms 能让整个回弹在大多数人的耐心范围内收完，尾部也不至于
     * 拖出「静止」的错觉。文字仍用 1000ms，两者由不同进度驱动。
     */
    private static final long INTRO_MOVE_MS = 600L;
    /**
     * 本帧入场位移的原始时间进度 0..1（未经缓动）。
     * <p>起点与文字淡入共用 {@link #fadeInStartMs}，但时长用
     * {@link #INTRO_MOVE_MS}——位移比淡入先结束。
     */
    private float introTimeProgress() {
        if (fadeInStartMs == 0L) return 1.0f;      // 没有正在播的入场 → 直接就位
        long elapsed = System.currentTimeMillis() - fadeInStartMs;
        if (elapsed >= INTRO_MOVE_MS) return 1.0f;
        if (elapsed <= 0L) return 0.0f;
        return elapsed / (float) INTRO_MOVE_MS;
    }

    /**
     * 中部按钮的纵向位移（未就位时在下方，就位为 0）。
     *
     * <h3>符号：MC 的 y 轴向下增大</h3>
     * 要让按钮从<b>屏幕下边缘外</b>往上浮，起点必须比最终位置<b>更靠下</b>，
     * 也就是 {@code y} 更大。所以未就位时返回<b>正</b>偏移。
     * 上一版写成了负值，等于一开始把按钮挪到上方再往下滑，
     * 观感就是「从上面掉下来」——方向整个反了。
     *
     * <p>回弹阶段 {@code e} 略大于 1，{@code (1-e)} 为负，
     * 于是按钮会略微越过目标位置（再往上一点）然后落回，正是要的效果。
     */
    private int riseOffset() {
        float e = easeOutBack(introTimeProgress());
        return Math.round((1.0f - e) * RISE_DISTANCE);
    }

    /** 左上角元素当前的纵向/横向位移；x 轴向右为正，未就位时在左侧（负）。 */
    private int slideOffset() {
        float e = easeOutBack(introTimeProgress());
        return -Math.round((1.0f - e) * SLIDE_DISTANCE);
    }

    /**
     * 以左上角为基准缩放绘制一段文字，<b>不参与淡入</b>。
     * <p>给标题、页码、进度条标签这类「步骤指示」用：它们要一直清晰地告诉
     * 玩家「现在在第几步」，跟着入场一起淡掉反而丢了信息。
     */
    private void drawScaledSolid(GuiGraphics graphics, String content,
                                 int x, int y, float scale, int color) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1.0f);
        graphics.drawString(this.font, content, 0, 0, color, false);
        graphics.pose().popPose();
    }

    /**
     * 登记一个参与入场位移的控件，记下它布局上的最终位置。
     *
     * @param widget 已经设好最终 pos 的控件
     * @param slide  {@code true} 从左边缘滑入（左上角「←」）；
     *               {@code false} 从下边缘浮出（屏幕下方的按钮）
     */
    private <T extends net.minecraft.client.gui.components.AbstractWidget> T registerIntroWidget(
            T widget, boolean slide) {
        if (widget != null) {
            introBase.put(widget, new int[]{widget.getX(), widget.getY(), slide ? 1 : 0});
        }
        return widget;
    }

    /** 把所有登记的控件放回布局的基准位置（入场结束时调用一次）。 */
    private void restoreIntroBase() {
        if (introBase.isEmpty()) return;
        for (var e : introBase.entrySet()) {
            int[] base = e.getValue();
            e.getKey().setX(base[0]);
            e.getKey().setY(base[1]);
        }
    }

    /**
     * 每帧把入场偏移施加到登记的控件上。
     * <p>偏移是「绝对」的：每次都用基准位置重新算，绝不在当前位置上累加，
     * 否则一帧一帧会飘走。
     * <p>入场播完后所有偏移都是 0，等于把控件放回基准位置，可以放心每帧调用。
     */
    private void applyIntroOffsets() {
        if (introBase.isEmpty()) return;
        // 入场已经播完：偏移恒为 0，且控件上一帧就被放回了基准位置。
        // 直接返回，省掉每帧两次取时间 + 两次缓动计算。
        if (fadeInStartMs == 0L) return;
        int rise = riseOffset();
        int slide = slideOffset();
        for (var e : introBase.entrySet()) {
            var widget = e.getKey();
            int[] base = e.getValue();
            widget.setX(base[0] + (base[2] == 1 ? slide : 0));
            widget.setY(base[1] + (base[2] == 1 ? 0 : rise));
        }
    }

    /** 把当前淡入进度乘进一个 ARGB 颜色。 */
    private int faded(int color) {
        float retained = fadeRetained();
        if (retained >= 1.0f) return color;
        int a = (color >>> 24) & 0xFF;
        if (a == 0) a = 0xFF;                       // 0xRRGGBB 这种省略 alpha 的写法按不透明处理
        int na = Math.round(a * Math.max(0.0f, retained));
        return (na << 24) | (color & 0x00FFFFFF);
    }

    /** 画字符串，颜色随淡入变淡。 */
    private int text(GuiGraphics graphics, String s, int x, int y, int color) {
        return graphics.drawString(this.font, s, x, y, faded(color), false);
    }

    /** 画 Component，颜色随淡入变淡。 */
    private int text(GuiGraphics graphics, Component c, int x, int y, int color) {
        return graphics.drawString(this.font, c, x, y, faded(color));
    }

    /** 画居中字符串，颜色随淡入变淡。 */
    private void centeredText(GuiGraphics graphics, Component c, int x, int y, int color) {
        graphics.drawCenteredString(this.font, c, x, y, faded(color));
    }

    /** 画居中的富文本行（欢迎页折行后的每一段），颜色随淡入变淡。 */
    private void centeredText(GuiGraphics graphics, FormattedCharSequence line, int x, int y, int color) {
        graphics.drawCenteredString(this.font, line, x, y, faded(color));
    }

    /** 画实心矩形，颜色随淡入变淡。 */
    private void fill(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color) {
        graphics.fill(x1, y1, x2, y2, faded(color));
    }

    /**
     * 当前应该显示的份数（0..9），即动画的<b>目标值</b>。
     * <p>实际绘制用的是 {@link #shownSubSteps}，它逐帧向这里靠近。
     */
    private int targetSubSteps() {
        int done = switch (position) {
            case START -> 0;
            // 测试版提醒页还没进正式步骤，进度条也没展开：份数就是 0
            case BETA_NOTICE -> 0;
            case STEP -> (step - 1) * SUB_STEPS
                    + (step == STEP_PROVIDER ? providerStepSubSteps()
                    : step == STEP_API_KEY ? apiKeyStepSubSteps()
                    : modelStepSubSteps());
            case FINISH -> GameState.STEPS * SUB_STEPS;
        };
        int total = GameState.STEPS * SUB_STEPS;
        return Math.max(0, Math.min(total, done));
    }

    /**
     * 第 2 步当前该显示的份数（0..{@link #SUB_STEPS}）。
     * <ul>
     *   <li>什么都没做 → 0；</li>
     *   <li>点过「还没有API Key？」里的「[点击此处]」去了开放平台 → 1 份；</li>
     *   <li>Key 验证通过（绿）→ 2 份。</li>
     * </ul>
     * <p>与第 1 步一样，最多给到 2 份：这一步真正走完时才该填满。
     */
    private int apiKeyStepSubSteps() {
        ApiKeyValidator.Result result = currentApiKeyCheck();
        if (result != null && result.level() == ApiKeyValidator.Level.OK) return 2;
        return registerLinkOpened ? 1 : 0;
    }

    /**
     * 第 1 步当前该显示的份数（0..{@link #SUB_STEPS}）。
     * <ul>
     *   <li>还没选（「（请选择）」）→ 0；</li>
     *   <li>选了预置提供商 → 2 份；</li>
     *   <li>选了「自定义」→ 1 份，网址校验通过后升到 2 份。</li>
     * </ul>
     * <p>用 {@code 2} 而不是满格 {@code 3}：这一步真正结束时才该填满，
     * 选了提供商只是「填了一半」，进度条不该提前跑到底。
     */
    private int providerStepSubSteps() {
        if (!providerChosen()) return 0;
        if (!customMode()) return 2;
        // 自定义：填了地址算 1 份，地址验证通过再升到 2 份
        boolean hasText = !(endpointBox != null ? endpointBox.getValue() : customEndpoint).trim().isEmpty();
        if (!hasText) return 1;
        return endpointCheck != null && endpointCheck.level() == EndpointValidator.Level.OK ? 2 : 1;
    }

    /**
     * 第 {@code index} 个步骤（0 起算）细条与标签的颜色。
     * <p>规则只有「到达过 / 没到达过」两种，外加当前页用绿色区分：
     * <ul>
     *   <li>当前页 → 绿色；</li>
     *   <li>到达过（含走回来的）→ 金色，可点击跳转；</li>
     *   <li>没到过 → 淡灰。</li>
     * </ul>
     * <p>用 {@link #maxReachedStep} 而不是「第几步之前」判断：
     * 玩家点金色细条回到第 2 步后，第 3 步仍然是到达过的，不该褪回灰色。
     */
    private int tickColor(int index) {
        int stepNo = index + 1;

        // 当前页
        if (position == Position.STEP && stepNo == step) return COLOR_CURRENT;

        // 到达过的
        if (stepNo <= maxReachedStep) return COLOR_DONE;

        return COLOR_TODO;
    }

    /**
     * 第 {@code index} 个步骤能否点击跳转。
     * <p>只有「到达过、且不是当前页」的步骤可点。
     */
    private boolean isStepClickable(int index) {
        int stepNo = index + 1;
        if (stepNo > maxReachedStep) return false;
        return !(position == Position.STEP && stepNo == step);
    }

    /** 跳到第 {@code stepNo} 步（1 起算）。 */
    private void jumpToStep(int stepNo) {
        Minecraft.getInstance().setScreen(GuideScreen.step(stepNo, onFinished));
    }

    /** 跳到结束页。 */
    private void jumpToFinish() {
        Minecraft.getInstance().setScreen(GuideScreen.finish(onFinished));
    }

    /**
     * 把屏幕坐标换算成进度条上的目标：0..STEPS-1 是第几步，
     * {@link #HIT_FINISH} 表示末端的「完成」标记，-1 表示没命中。
     */
    private int hitTestStep(double mouseX, double mouseY) {
        if (!barExpanded) return -1;

        // 纵向至少覆盖细条所在的一小段（含上下各 1px 的突出部分），
        // 横向覆盖细条右侧到下一个细条之前的区域，避免必须精确点在 1px 上
        int y = barY();
        int tickTop = y - (TICK_HEIGHT - BAR_HEIGHT) / 2;
        int labelBottom = labelRowY() + Math.round(this.font.lineHeight * TICK_LABEL_SCALE);
        if (mouseY < tickTop || mouseY > labelBottom) return -1;

        int left = barLeft();
        int fullWidth = barFullWidth();
        int totalSubSteps = GameState.STEPS * SUB_STEPS;

        // 「完成」标记独占最右端一小段：它的标签是右对齐的，
        // 用「标签宽度」作为判定区，避免和最后一个步骤的区段重叠。
        int finishLeft = finishTickX() - Math.round(this.font.width(finishLabel()) * TICK_LABEL_SCALE);
        if (mouseX >= finishLeft) return HIT_FINISH;

        // 每个细条负责从自己到「下一个细条之前」这一段
        for (int i = GameState.STEPS - 1; i >= 0; i--) {
            int tickX = left + Math.round((float) (i * SUB_STEPS) / totalSubSteps * fullWidth);
            if (mouseX >= tickX) return i;
        }
        return -1;
    }

    /** {@link #hitTestStep} 表示命中「完成」标记的返回值。 */
    private static final int HIT_FINISH = -2;

    /**
     * 第 {@code index} 个步骤（0 起算）在进度条上的标签文字。
     * <p>每一步都有真实内容，用各自的主题名；将来加了还没填内容的新步骤，
     * 会落到最后的兜底分支继续显示「第 x 步」。
     */
    private static String tickLabel(int index) {
        if (index + 1 == STEP_PROVIDER) return Lang.text("guide.step.provider").getString();
        if (index + 1 == STEP_API_KEY) return Lang.text("guide.step.api_key").getString();
        if (index + 1 == STEP_MODEL) return Lang.text("guide.step.model").getString();
        return Lang.textOrArgs("guide.step.nth", index + 1);
    }

    /**
     * 兜底正文。
     * <p>欢迎页、三步、结束页现在都有各自专属的绘制，这个方法只剩「将来新加的、
     * 还没填内容的步骤」会用到——那时它会显示「这是引导教程第 x 步」。
     */
    private String bodyText() {
        return switch (position) {
            case START -> "";
            // 测试版提醒页有自己的绘制（renderBetaNoticeText），走不到这里
            case BETA_NOTICE -> "";
            case STEP -> Lang.textOrArgs("guide.body.step", step);
            case FINISH -> Lang.text("guide.body.finish").getString();
        };
    }

    // ---------- 欢迎页正文 ----------

    /**
     * 「导入旧存档」是不是该出现。
     * <p>这条提示与按钮都只属于欢迎页，而且需要 Modpack Helper 提供导入界面。
     */
    private static boolean canImportLegacy() {
        return ModpackHelperBridge.isAvailable();
    }

    /**
     * 欢迎语：报「装的是什么」。
     * <ul>
     *   <li>装了 Modpack Helper —— 玩家装的是整个整合包，报整合包的版本号；</li>
     *   <li>没装 —— 只装了这个模组，报本模组的版本号与作者。</li>
     * </ul>
     * 版本号从 mods.toml 现取，不写死在代码里。
     */
    private static String welcomeLine() {
        ModList mods = ModList.get();
        if (ModpackHelperBridge.isAvailable()) {
            return Lang.text("guide.welcome.pack",
                    modVersion(mods, ModpackHelperBridge.MODID)).getString();
        }
        return Lang.text("guide.welcome.plus",
                modVersion(mods, com.cb2495.verityplus.VerityPlus.MODID)).getString();
    }

    /** 取某个模组的版本号；取不到时给一个不会误导人的占位。 */
    private static String modVersion(ModList mods, String modId) {
        return mods.getModContainerById(modId)
                .map(container -> container.getModInfo().getVersion().toString())
                .orElse("?");
    }

    /**
     * 欢迎页正文的一行：文字 + 颜色。
     *
     * @param text  这一行的原文（可能被折成多行显示）
     * @param color ARGB 颜色
     */
    private record BodyLine(String text, int color) {}

    /**
     * 欢迎页正文的每一行。
     * <p>第一行是欢迎语（金色），后面是这个页面的说明；
     * 讲「导入旧存档」的那行只在装了 Modpack Helper 时才有，
     * 讲「跳过」的那行什么时候都在。
     */
    private List<BodyLine> startBodyLines() {
        List<BodyLine> lines = new ArrayList<>();
        lines.add(new BodyLine(welcomeLine(), COLOR_HEADING));
        lines.add(new BodyLine(Lang.text("guide.start.tagline").getString(), COLOR_BODY));
        if (canImportLegacy()) {
            lines.add(new BodyLine(Lang.text("guide.start.import_hint").getString(), COLOR_HINT));
        }
        lines.add(new BodyLine(Lang.text("guide.start.skip_hint").getString(), COLOR_HINT));
        return lines;
    }

    /**
     * 画欢迎页正文（全部同一字号，欢迎语用金色区分），整块在
     * 「进度条下方 ~ 按钮上方」这段空白里垂直居中，而不是死钉在屏幕正中——
     * 这样按钮多了几行也不会把文字压住。
     */
    private void renderStartText(GuiGraphics graphics) {
        int centerX = this.width / 2;
        int wrapWidth = Math.max(40, this.width - TEXT_SIDE_MARGIN * 2);

        // 先把所有行折好，才知道整块有多高；颜色跟着行走进来，折出来的几段共用
        List<Integer> colors = new ArrayList<>();
        List<FormattedCharSequence> rows = new ArrayList<>();
        for (BodyLine line : startBodyLines()) {
            for (FormattedCharSequence piece : this.font.split(Component.literal(line.text()), wrapWidth)) {
                rows.add(piece);
                colors.add(line.color());
            }
        }

        int blockHeight = rows.isEmpty()
                ? 0
                : rows.size() * this.font.lineHeight + (rows.size() - 1) * TEXT_LINE_GAP;

        // 上边界：欢迎页进度条不展开，从标题行下方算起；
        // 下边界：三行按钮列的顶端（与 init 里的排法一致，这里是同一条公式）
        int top = titleRowY() + this.font.lineHeight + 16;
        int bottom = this.height - BUTTON_BOTTOM_MARGIN - (BUTTON_HEIGHT + BUTTON_GAP) * 3;
        int y = Math.max(top, top + (bottom - top - blockHeight) / 2);

        for (int i = 0; i < rows.size(); i++) {
            centeredText(graphics, rows.get(i), centerX, y, colors.get(i));
            y += this.font.lineHeight + TEXT_LINE_GAP;
        }
    }

    // ---------- 测试版提醒页 ----------

    /**
     * 测试版提醒页要不要出现。
     * <p>只在装了 Modpack Helper 时出现：那说明玩家装的是整个<b>整合包</b>，
     * 「当前版本是测试版」「群文件里有稳定版」这些说法才成立。
     * 只装了 Verity Plus 的玩家没有版本可挑，给他看这一页只会莫名其妙。
     */
    private static boolean betaNoticeNeeded() {
        return ModpackHelperBridge.isAvailable();
    }

    /** 测试版提醒页的正文：顶部一行提示，中间四行说明。 */
    private List<BodyLine> betaNoticeLines() {
        List<BodyLine> lines = new ArrayList<>();
        lines.add(new BodyLine(Lang.text("guide.beta.title").getString(), COLOR_HEADING));
        lines.add(new BodyLine(Lang.text("guide.beta.line1").getString(), COLOR_BODY));
        lines.add(new BodyLine(Lang.text("guide.beta.line2").getString(), COLOR_BODY));
        lines.add(new BodyLine(Lang.text("guide.beta.line3").getString(), COLOR_BODY));
        lines.add(new BodyLine(Lang.text("guide.beta.line4").getString(), COLOR_HINT));
        return lines;
    }

    /**
     * 画测试版提醒页的正文。
     * <p>与欢迎页同一套排法：整块在「标题行下方 ~ 按钮上方」这段空白里垂直居中，
     * 折行宽度也一样。只是这一页底下只有一行按钮，所以下边界按一行算，
     * 否则整块会往上挤。
     * <p>第一行是顶部提示（金色），第二行起是居中正文。
     */
    private void renderBetaNoticeText(GuiGraphics graphics) {
        int centerX = this.width / 2;
        int wrapWidth = Math.max(40, this.width - TEXT_SIDE_MARGIN * 2);

        List<Integer> colors = new ArrayList<>();
        List<FormattedCharSequence> rows = new ArrayList<>();
        for (BodyLine line : betaNoticeLines()) {
            for (FormattedCharSequence piece : this.font.split(Component.literal(line.text()), wrapWidth)) {
                rows.add(piece);
                colors.add(line.color());
            }
        }

        int blockHeight = rows.isEmpty()
                ? 0
                : rows.size() * this.font.lineHeight + (rows.size() - 1) * TEXT_LINE_GAP;

        int top = titleRowY() + this.font.lineHeight + 16;
        // 下边界：这一页只有一行按钮（主按钮就是最底行）
        int bottom = this.height - BUTTON_BOTTOM_MARGIN;
        int y = Math.max(top, top + (bottom - top - blockHeight) / 2);

        for (int i = 0; i < rows.size(); i++) {
            centeredText(graphics, rows.get(i), centerX, y, colors.get(i));
            y += this.font.lineHeight + TEXT_LINE_GAP;
        }
    }

    /** 结束页上两个「[点击此处]」式的链接区域，由 {@link #renderFinishText} 每帧重算。 */
    private int[] sponsorLink = new int[4];
    private int[] repoLink = new int[4];

    /** 结束页链接的地址。 */
    private static final String REPO_URL = "https://github.com/CreeperBoy-CB/VerityPlus";

    /**
     * 结束页的一行字：分段上色的富文本。
     * <p>整行居中，但其中若干段要单独上色并且可点（「[点击此处]」「[我的Github仓库]」），
     * 所以按段存、由 {@link #renderFinishText} 依次画出来。
     *
     * @param segments 按顺序画的分段
     * @param linkHit  该行可点的那一段的下标；{@code -1} 表示整行都不可点
     * @param linkSlot 这一行的可点区域写到哪个数组里（{@link #sponsorLink} / {@link #repoLink}）
     */
    private record FinishLine(List<FinishSegment> segments, int linkHit, int[] linkSlot) {}

    /** 结束页一行里的一段文字。 */
    private record FinishSegment(String text, int color, boolean clickable) {}

    /** 结束页正文：金色主标题 + 一行白色说明 + 两行灰色的赞助/仓库邀请。 */
    private List<FinishLine> finishBodyLines() {
        List<FinishLine> lines = new ArrayList<>();
        lines.add(new FinishLine(List.of(
                new FinishSegment(Lang.text("guide.finish.done").getString(), COLOR_HEADING, false)),
                -1, null));
        lines.add(new FinishLine(List.of(
                new FinishSegment(Lang.text("guide.finish.tip").getString(), COLOR_BODY, false)),
                -1, null));
        // 赞助那一行受 VerityPlus 配置界面的「显示赞助入口」控制；
        // 关掉时整行不出现，可点区域也随之为空（点击判定读的就是这个数组）
        if (ModConfig.isShowSponsor()) {
            lines.add(new FinishLine(List.of(
                    new FinishSegment(Lang.text("guide.finish.sponsor_lead").getString(), COLOR_HINT, false),
                    new FinishSegment(Lang.text("guide.link.click_here").getString(), COLOR_RETRY_LINK, true),
                    new FinishSegment(Lang.text("guide.finish.sponsor_tail").getString(), COLOR_HINT, false)),
                    1, sponsorLink));
        }
        lines.add(new FinishLine(List.of(
                new FinishSegment(Lang.text("guide.finish.repo_lead").getString(), COLOR_HINT, false),
                new FinishSegment(Lang.text("guide.finish.repo_link").getString(), COLOR_RETRY_LINK, true),
                new FinishSegment(Lang.text("guide.finish.repo_tail").getString(), COLOR_HINT, false)),
                1, repoLink));
        return lines;
    }

    /**
     * 画结束页正文，整块在「标题行下方 ~ 按钮行上方」这段空白里垂直居中。
     * <p>与欢迎页不同，这里的几行是<b>固定短句</b>、不折行也不缩字号：
     * 折行会让金句断在半句话上，缩字号会让结束页的字比引导其它页小一号。
     * 四行最宽约 261px，按原版字体度量要到 GUI 宽 341px 以下才可能放不下，
     * 那种窗口下超出的部分直接裁掉——比缩小字号更可接受。
     */
    private void renderFinishText(GuiGraphics graphics) {
        // 先无条件清空两个可点区域：赞助那一行可能在配置里被关掉而不进 lines，
        // 那样它对应的数组就没人清理，点击判定会按上一帧的旧坐标继续生效
        clearLink(sponsorLink);
        clearLink(repoLink);

        List<FinishLine> lines = finishBodyLines();
        int lineStep = this.font.lineHeight + TEXT_LINE_GAP;
        int lineHeight = this.font.lineHeight;

        int blockHeight = lines.size() * lineHeight + (lines.size() - 1) * TEXT_LINE_GAP;

        int top = titleRowY() + this.font.lineHeight + 16;
        // 下边界：结束页的按钮行是并排的一行，比欢迎页少两行
        int bottom = this.height - BUTTON_BOTTOM_MARGIN;
        int y = Math.max(top, top + (bottom - top - blockHeight) / 2);

        int centerX = this.width / 2;

        for (FinishLine line : lines) {
            int lineWidth = 0;
            for (FinishSegment segment : line.segments()) lineWidth += this.font.width(segment.text());
            int x = centerX - lineWidth / 2;

            int cursor = x;
            int[] hitBox = line.linkSlot();
            if (hitBox != null) clearLink(hitBox);
            for (int i = 0; i < line.segments().size(); i++) {
                FinishSegment segment = line.segments().get(i);
                text(graphics, segment.text(), cursor, y, segment.color());
                int next = cursor + this.font.width(segment.text());
                if (i == line.linkHit() && hitBox != null) {
                    // 可点区域只覆盖那一段；坐标已经是屏幕坐标，不需要换算
                    hitBox[0] = cursor;
                    hitBox[1] = next;
                    hitBox[2] = y;
                    hitBox[3] = y + lineHeight;
                }
                cursor = next;
            }

            y += lineStep;
        }
    }

    /** 进度条最右端那个终点标签（「完成」），也是各处量宽度用的同一份文字。 */
    private static String finishLabel() {
        return Lang.text("guide.progress.finish").getString();
    }

    /** 右下角的页序指示；欢迎页、测试版提醒页与结束页没有「第几步」的概念，按位置显示。 */
    private String progressText() {
        return switch (position) {
            case START -> Lang.text("guide.progress.start").getString();
            // 还没进入正式步骤，页码上仍算「开始」
            case BETA_NOTICE -> Lang.text("guide.progress.start").getString();
            case STEP -> step + " / " + GameState.STEPS;
            case FINISH -> finishLabel();
        };
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // 每帧开始清掉上一帧缓存的淡入比例，本帧第一次用到时再重算。
        fadeRetainedCache = Float.NaN;

        // 先把淡入的不透明度算一次：fadeInAlpha 负责「首帧才开始计时」，
        // 不能等到最后才调，否则第一帧会被跳过。
        fadeInAlpha();
        // 输入框的边框是控件自己画的，拿不到本类的 faded()，通过静态字段传过去
        GreenBorderedEditBox.setFadeRetained(fadeRetained());
        // 中部按钮从下边缘浮出、左上角「←」从左边缘滑入。
        // 必须在 super.render 之前施加，否则这一帧控件已经按旧位置画完了。
        applyIntroOffsets();

        this.renderBackground(graphics);

        int centerX = this.width / 2;

        // 标题与「←」按钮同一行，左边缘对齐到按钮右侧。
        // 标题与下方进度条属于「步骤指示」，按需求<b>不参与淡化</b>：
        // 直接调 graphics，而不是走带 alpha 的 text()。
        int titleX = titleLeft();
        int titleY = titleRowY();
        graphics.drawString(this.font, this.title, titleX, titleY, 0xFFFFFF, false);

        // 「2/5」与细条标签同一行、同一字号，左边缘对齐标题（同样不淡化）
        drawScaledSolid(graphics, progressText(), titleX, labelRowY(),
                TICK_LABEL_SCALE, PROGRESS_COLOR);

        // 进度条：与标题同一行，紧跟在标题文字后面
        tickBarAnimation();
        renderBar(graphics);

        // 鼠标悬在可跳转的金色标记上时，在下划线做提示
        int hovered = hitTestStep(mouseX, mouseY);
        if (hovered == HIT_FINISH && isFinishClickable()) {
            drawHoverUnderline(graphics, finishTickX() - Math.round(this.font.width(finishLabel()) * TICK_LABEL_SCALE),
                    finishTickX());
        } else if (hovered >= 0 && isStepClickable(hovered)) {
            int left = barLeft();
            int fullWidth = barFullWidth();
            int totalSubSteps = GameState.STEPS * SUB_STEPS;
            int x0 = left + Math.round((float) (hovered * SUB_STEPS) / totalSubSteps * fullWidth);
            // 段尾：下一个细条位置；最后一段到「完成」标记之前
            int x1 = hovered + 1 >= GameState.STEPS
                    ? finishTickX() - Math.round(this.font.width(finishLabel()) * TICK_LABEL_SCALE)
                    : left + Math.round((float) ((hovered + 1) * SUB_STEPS) / totalSubSteps * fullWidth);
            drawHoverUnderline(graphics, x0, x1);
        }

        // 正文：三页都有真实内容（提供商 / API Key / 模型）。
        // 这里的 else 分支只在出现新的 Position 时才走到，留着兜底
        if (position == Position.START) {
            renderStartText(graphics);
        } else if (position == Position.BETA_NOTICE) {
            renderBetaNoticeText(graphics);
        } else if (position == Position.STEP && step == STEP_PROVIDER) {
            // 输入框的边框颜色跟着校验状态走：没有结论时是选中绿
            GreenBorderedEditBox.setBorderColor(
                    endpointCheck != null && customMode()
                            ? checkColor(endpointCheck) : COLOR_ROW_SELECTED);
            renderProviderStep(graphics, mouseX, mouseY);
        } else if (position == Position.STEP && step == STEP_API_KEY) {
            // 边框颜色：绿/红/橙/黄取决于 Key 的校验结论
            GreenBorderedEditBox.setBorderColor(apiKeyBorderColor());
            renderApiKeyStep(graphics, mouseX, mouseY);
            // 代理面板的底板必须在控件之前画，否则会盖住按钮纹理
            renderApiKeyBackground(graphics);
        } else if (position == Position.STEP && step == STEP_MODEL) {
            renderModelStep(graphics, mouseX, mouseY);
        } else if (position == Position.FINISH) {
            renderFinishText(graphics);
        } else {
            centeredText(graphics, Component.literal(bodyText()), centerX, this.height / 2 - 20, COLOR_HEADING);
        }

        super.render(graphics, mouseX, mouseY, partialTick);

        // 第 2 步输入框下方的两行必须在控件之后补画，否则会被输入框盖住
        if (position == Position.STEP && step == STEP_API_KEY) {
            renderApiKeyOverlay(graphics);
        }
        // 第 1 步的聚焦提示同理
        if (position == Position.STEP && step == STEP_PROVIDER) {
            renderProviderOverlay(graphics);
        }
        // 「高级模式」的文字在控件之后补画，理由见 AdvancedCheckbox 的类注释
        if (position == Position.STEP && step == STEP_MODEL && advancedCheckbox != null) {
            advancedCheckbox.draw(graphics, mouseX, mouseY, fadeRetained());
            advancedCheckbox.drawLabel(this.font, graphics, fadeRetained());
        }
        // 第 3 步两个输入框（搜索框、自定义模型名）的提示同理：
        // 它们是真控件，由上面的 super.render() 画完；提示必须排在其后，
        // 否则被输入框的黑底盖住
        if (position == Position.STEP && step == STEP_MODEL) {
            modelPanel().drawInputHints(graphics);
        }

        // 这里不再画黑幕：本页所有内容（文字、方块、边框）都已经按 fadeRetained()
        // 自己的 alpha 淡入，再叠一层黑幕等于把淡入做两遍。
    }

    /**
     * 驱动输入框的光标闪烁。
     *
     * <p>{@link EditBox} 的光标显隐条件是
     * {@code isFocused() && 闪烁计时 / 6 % 2 == 0}，而那个计时器只在
     * {@code EditBox.tick()} 里自增。它是普通的 {@code AbstractWidget}，
     * 没有自动的 tick 回调，不手动调用的话计时器永远停在 0，
     * 光标就一直亮着、不闪。
     *
     * <p>必须放在 {@code tick()} 而不是 {@code render()} 里：
     * 原版的闪烁节奏是按 <b>tick</b>（固定 20/秒）算的，跟着帧率走的话
     * 高帧率下会闪得只剩一片虚影。
     */
    @Override
    public void tick() {
        super.tick();
        if (endpointBox != null) {
            endpointBox.tick();
        }
        if (apiKeyBox != null) {
            apiKeyBox.tick();
        }
        if (position == Position.STEP && step == STEP_MODEL) {
            modelPanel().tickWidgets();
        }
        // 停止输入满 2 秒就发起探活
        if (position == Position.STEP && step == STEP_PROVIDER) {
            tickEndpointCheck();
            // 第 1 步的「确认」：条件不满足时画成灰的 + 悬停说明原因。
            // 放在 tick 里每帧对一次，异步的网址校验结论一变就能跟上
            if (mainButton != null) {
                String reason = providerStepBlockReason();
                if (!java.util.Objects.equals(reason, lastLoggedBlockReason)) {
                    lastLoggedBlockReason = reason;
                    if (reason != null) {
                        Log.info("[Guide] BUTTON_BLOCKED | REASON=" + reason
                                + " | picked=" + pickedProvider);
                    }
                }
                mainButton.setBlockedReason(reason);
            }
        }
        if (position == Position.STEP && step == STEP_API_KEY) {
            tickApiKeyCheck();
            // 代理面板展开时输入框的光标要闪
            if (proxyPanel != null) proxyPanel.tick();
            // 校验结论会在异步回调里变，按钮跟着它走
            if (mainButton != null) {
                mainButton.setBlockedReason(apiKeyBlockReason());
            }
            // 「正在请求服务器」的那段时间把 Key 打码：此刻输入框里是一个
            // 真实可用的凭证，不该整段露在外面。等待防抖（还没发请求）也算在内——
            // 那正是玩家刚填完、最可能截图或被人看到的一刻。
            ApiKeyEditBox.setMasking(apiKeyShouldMask());
        }
        if (position == Position.STEP && step == STEP_MODEL) {
            tickModelStep();
        }
    }

    /**
     * 输入框现在要不要打码。
     *
     * <p>规则：<b>除了防抖等待那 2 秒，其余时间一律打码</b>。
     * 打码显示成「前 4 位 + *** + 后 2 位」，玩家仍能认出这是不是自己那把 Key，
     * 但旁边的人或截图拿到的是不完整的内容。
     *
     * <p>防抖窗口之所以例外，是因为那是玩家刚敲完、正在核对输入的瞬间，
     * 遮起来等于让他没法确认自己填对了没有。
     */
    private boolean apiKeyShouldMask() {
        // 还没有任何内容：不打码（空输入框打不打都一样，省得来回切）
        if (apiKeyText.trim().isEmpty()) return false;
        // 防抖窗口：明文
        if (pendingKeyCheckAt > 0L && System.currentTimeMillis() < pendingKeyCheckAt) {
            return false;
        }
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    /**
     * 点击进度条上「到达过」的金色标记可跳回去：步骤跳回那一步，
     * 末端的「完成」跳到结束页。
     * <p>先判断自己接不接这个点击，再交给控件处理，
     * 避免和主按钮、返回按钮抢事件。
     */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            // 第 1 步的列表与「点击此处」是自绘的，没有控件来接管点击，先在这里判
            if (position == Position.STEP && step == STEP_PROVIDER) {
                if (ollamaLinkHovered((int) mouseX, (int) mouseY)) {
                    openOllama();
                    return true;
                }
                // 校验失败后的「[点击此处]重新尝试」
                if (customMode() && retryLinkClicked(mouseX, mouseY)) {
                    retryEndpointCheck();
                    return true;
                }
                // 滚动条：它在最右侧一条窄带里，要排在「点某一行」之前，
                // 否则按下滑块会被当成选中了旁边那一项
                if (isPickerScrollTrackHit(mouseX, mouseY)) {
                    pickerDraggingScroll = true;
                    pickerScrollFromMouseY(mouseY);
                    return true;
                }
                String picked = pickerRowAt(mouseX, mouseY);
                if (picked != null) {
                    // 「自定义」被选中后，这一行的右列已经被输入框占据。
                    // 点击落在那块区域要交给输入框（否则它永远拿不到焦点、
                    // 打不了字），只有点在左列名字上才算「重新选这一项」。
                    if (isEndpointBoxHit(mouseX, mouseY)) {
                        return super.mouseClicked(mouseX, mouseY, button);
                    }
                    onProviderPicked(picked);
                    return true;
                }
            }

            // 第 2 步的结论链接与注册链接也是自绘的
            if (position == Position.STEP && step == STEP_API_KEY) {
                // 代理面板的标题行是自绘的（整行可点开/收起）；
                // 展开区里的控件由 Minecraft 自己派发，所以先让它试
                if (proxyPanel != null && proxyPanel.isTitleHit(mouseX, mouseY)) {
                    proxyPanel.mouseClicked(mouseX, mouseY, button);
                    return true;
                }
                if (linkHit(keyStatusLink, mouseX, mouseY)) {
                    onApiKeyStatusLink();
                    return true;
                }
                if (linkHit(keyRegisterLink, mouseX, mouseY)) {
                    Providers.PickerOption option = Providers.selectedOption(pickedProvider);
                    if (option != null) {
                        openUrl(option.registerUrl());
                        // 去过开放平台了：进度 +1（之后 Key 一旦变绿就升到 +2）
                        registerLinkOpened = true;
                    }
                    return true;
                }
            }

            // 结束页的两个链接也是自绘的
            if (position == Position.FINISH) {
                if (linkHit(sponsorLink, mouseX, mouseY)) {
                    Minecraft.getInstance().setScreen(new SponsorScreen(this));
                    return true;
                }
                if (linkHit(repoLink, mouseX, mouseY)) {
                    openUrl(REPO_URL);
                    return true;
                }
            }

            // 第 3 步的表格、表头排序、自定义输入框都是自绘的
            if (position == Position.STEP && step == STEP_MODEL) {
                // 「高级模式」勾选框排在最前：它在表格外侧，不与表格区域重叠，
                // 但先判可以让它不受表格其它命中逻辑的影响
                if (advancedCheckbox != null
                        && advancedCheckbox.mouseClicked(mouseX, mouseY, button)) {
                    return true;
                }
                ModelTablePanel panel = modelPanel();
                if (panel.mouseClicked(mouseX, mouseY, button)) {
                    // 表格把点击吃掉了：把焦点从搜索框上收回来，
                    // 否则玩家点完行再按 Esc 会被当成「清空搜索」。
                    //
                    // 但焦点刚落到自定义输入框上的那一下不能收回：
                    // 点了「自定义」那一行的左列（或右侧空白）时，
                    // 表格内部已经把焦点交给输入框，而 isCustomBoxHit 只认
                    // 输入框本身的矩形、不认这一行的其它位置。只看 hit 的话，
                    // 这里会紧接着把刚给的焦点摘掉——表现就是「点了自定义、
                    // 光标也在，但打字没反应」。
                    // 所以判据是「点完之后焦点还在不在自定义输入框上」。
                    //
                    // 搜索框同理：它是通过 addRenderableWidget 挂到屏幕上的真控件，
                    // 点击由屏幕自己分发、屏幕自己设焦点。这里若紧跟着
                    // setFocused(null)，就会把刚给的焦点摘掉——
                    // 表现是「搜索框点进去能闪一下光标，但打不了字」，
                    // 而且它的 isFocused() 恒为 false，聚焦时的提示也画不出来。
                    if (!panel.isCustomFocused() && !panel.isSearchFocused()) {
                        this.setFocused(null);
                    }
                    return true;
                }
            }

            int hit = hitTestStep(mouseX, mouseY);
            if (hit == HIT_FINISH) {
                if (isFinishClickable()) {
                    jumpToFinish();
                    return true;
                }
            } else if (hit >= 0 && isStepClickable(hit)) {
                jumpToStep(hit + 1);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /**
     * Esc 的行为与左上角「←」完全一致：
     * <ul>
     *   <li>欢迎页：等同「跳过」，结束引导；</li>
     *   <li>其它页：回到上一页。</li>
     * </ul>
     */
    @Override
    public void onClose() {
        prev();
    }

    /**
     * 第 1 步的输入框里按回车 = 点「确认」。
     * <p>原版输入框不吃回车，不给这条路径的话玩家填完地址还得去够鼠标。
     * <p>第 3 步同理：搜索框与自定义输入框里按回车 = 点「继续」
     * （搜索是边打边筛的，不需要再按一次回车才生效）。
     */
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (position == Position.STEP && step == STEP_PROVIDER
                && endpointBox != null && endpointBox.isFocused()
                && (keyCode == 257 || keyCode == 335)) {
            next();
            return true;
        }
        if (position == Position.STEP && step == STEP_API_KEY
                && apiKeyBox != null && apiKeyBox.isFocused()
                && (keyCode == 257 || keyCode == 335)) {
            next();
            return true;
        }
        if (position == Position.STEP && step == STEP_MODEL
                && (keyCode == 257 || keyCode == 335)) {
            ModelTablePanel panel = modelPanel();
            if (panel.isSearchFocused() || panel.isCustomFocused()) {
                next();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }


    /**
     * 主按钮。
     *
     * <p>比原版 {@link Button} 多一个「因为条件不满足而不可点」的状态。它和
     * {@code active = false} 的区别很重要：
     * <ul>
     *   <li>{@code active = false} 会让按钮<b>完全不响应鼠标</b>——点了没反应，
     *       玩家不知道是自己点错了还是有别的原因；</li>
     *   <li>这个状态只把外观画成灰的，点击照收，由 {@code next()} 给出说明。</li>
     * </ul>
     *
     * <p><b>tooltip 必须能显示。</b> 原版 {@code AbstractWidget} 渲染 tooltip 的条件是
     * {@code isHovered() || isFocused()}，与 {@code active} 无关；所以置灰后
     * 悬停提示仍然会出来——这正是「灰按钮 + 说明原因」能同时成立的原因。
     * 若改用 {@code active = false}，tooltip 同样能显示，但按钮就点不动了。
     */
    private static final class GuideButton extends Button {

        /** 当前不能继续的原因；{@code null} 表示可以继续。 */
        private String blockedReason = null;

        GuideButton(int x, int y, int width, int height, Component message, OnPress onPress) {
            super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        }

        /**
         * 每帧按当前条件刷新。
         *
         * @param reason 不能继续的原因；{@code null} 表示可以继续
         */
        void setBlockedReason(String reason) {
            if (java.util.Objects.equals(this.blockedReason, reason)) return;
            this.blockedReason = reason;
            this.setTooltip(reason == null ? null : Tooltip.create(Component.literal(reason)));
            // 直接改 active：这才是原版禁用的正经开关，
            // 贴图换成行 0 的灰皮、文字换成 0xA0A0A0，和游戏里其它不可点的按钮一致。
            //
            // 之所以敢直接改（而不是在 renderWidget 里临时改再还原）：
            // active=false 只影响两件事——绘制时贴图/文字变灰，以及 mouseClicked
            // 直接返回 false。后一条我们不需要：按钮被拦住时本来就不该触发下一步，
            // 而"为什么不能继续"是通过 tooltip 说明的，tooltip 只看 isHovered()、
            // 与 active 无关，所以照样会显示。
            this.active = reason == null;
        }

        /** 当前是否处于「条件不满足」的灰态。 */
        boolean isBlocked() {
            return blockedReason != null;
        }
    }

    /**
     * API Key 输入框（第 2 步专用）。
     *
     * <p>平时<b>明文显示</b>——玩家需要能看清自己填了什么、粘错了没有。
     * 只有「正在拿这个 Key 去请求服务器」的那段时间才打码成
     * {@code 前4位 + *** + 后2位}：那时输入框里躺着一个真实可用的凭证，
     * 万一被旁人看到、或者玩家自己截了图，暴露的就是完整 Key。
     *
     * <p>打码靠 {@link EditBox#setFormatter}：它在绘制前把要画的文字交给回调，
     * 由回调决定最终画什么。注意回调拿到的是<b>从滚动位置开始的可见片段</b>，
     * 第二个参数 {@code displayPos} 就是那个起点，所以要按它换算下标。
     */
    private static final class ApiKeyEditBox extends GreenBorderedEditBox {

        /** 是否处于「请求中」的掩码状态。由 {@link GuideScreen} 每帧设置。 */
        private static boolean masking = false;

        /** 掩码时保留明文的头部长度。 */
        private static final int PREFIX_KEEP = 4;
        /** 掩码时保留明文的尾部长度。 */
        private static final int SUFFIX_KEEP = 2;

        static void setMasking(boolean value) {
            masking = value;
        }

        ApiKeyEditBox(net.minecraft.client.gui.Font font, int x, int y, int width, int height,
                      Component message) {
            super(font, x, y, width, height, message);
            setFormatter(this::format);
        }

        /**
         * 把{@code text}按当前状态转换成要显示的内容。
         *
         * @param text       要从 {@code displayPos} 开始显示的那一段原文
         * @param displayPos 这一段在完整文本里的起始下标
         */
        private FormattedCharSequence format(String text, int displayPos) {
            if (!masking) {
                // 明文：原样返回，与没装格式化器时完全一致
                return FormattedCharSequence.forward(text, Style.EMPTY);
            }
            return FormattedCharSequence.forward(mask(text, displayPos), Style.EMPTY);
        }

        /**
         * 按「前 4 后 2」规则把可见片段打成星号。
         * <p>尾部按<b>完整文本长度</b>锚定：玩家把光标拖到中间时，
         * 可见片段可能已经不含结尾，但最后两位仍然应该可见。
         */
        private String mask(String visible, int displayPos) {
            int total = getValue().length();
            StringBuilder sb = new StringBuilder(visible.length());
            for (int i = 0; i < visible.length(); i++) {
                int index = displayPos + i;
                boolean keep = index < PREFIX_KEEP || index >= total - SUFFIX_KEEP;
                sb.append(keep ? visible.charAt(i) : '*');
            }
            return sb.toString();
        }
    }

    /**
     * 「高级模式」勾选框：一个方块 + 一行字，整体可点。
     *
     * <p>不用原版 {@code Checkbox}：那个控件自带一整行文字与背景，
     * 摆在标题那一行的右边会把标题挤歪。这里完全自绘。
     *
     * <p><b>也不继承 {@code AbstractWidget}</b>：这个模组里其余自绘控件
     * （例如第 3 步的表格、第 1 步的列表）都是这个路子——由屏幕在
     * {@code mouseClicked} 里先判命中、再把绘制写在 {@code render} 里。
     * 少一层父类就少一批要对的签名，也不会因为父类的
     * {@code isHovered}/{@code active} 语义与这里不一致而出现「点了没反应」。
     *
     * <p><b>不在控件内部调 {@code drawString}</b>：1.20.1 的
     * {@code GuiGraphics.drawString} 末尾会 {@code flushIfUnmanaged()}，
     * 在别处排队的填充会被提前提交，颜色与图层都可能错位。
     * 所以方块用 {@code fill} 画，字由 {@link #drawAdvancedModeLabel} 单独补。
     */
    private static final class AdvancedCheckbox {

        /** 方块边长。 */
        private static final int BOX = 11;
        /** 方块与文字之间的间隙。 */
        private static final int LABEL_GAP = 4;
        /** 整个可点区域的宽度。 */
        static final int TOTAL_WIDTH = 72;

        private final int x;
        private final int y;
        private final java.util.function.BooleanSupplier getter;
        private final java.util.function.Consumer<Boolean> setter;

        AdvancedCheckbox(int x, int y, java.util.function.BooleanSupplier getter,
                         java.util.function.Consumer<Boolean> setter) {
            this.x = x;
            this.y = y;
            this.getter = getter;
            this.setter = setter;
        }

        /**
         * 画方框与勾。
         *
         * @param retained 入场淡入的保留比例 0..1；1 表示不淡化。
         *                 这个类是 static 的，拿不到外层的 faded()，
         *                 所以由调用方把比例传进来，内部统一乘进颜色。
         */
        void draw(GuiGraphics graphics, int mouseX, int mouseY, float retained) {
            boolean on = getter.getAsBoolean();
            boolean hovered = mouseX >= x && mouseX < x + TOTAL_WIDTH
                    && mouseY >= y && mouseY < y + BOX;

            int boxColor = hovered ? 0xFFFFFFFF : 0xFFAAAAAA;
            box(graphics, x, y, x + BOX, y + BOX, 0xFF1E1E1E, retained);
            // 描边
            box(graphics, x, y, x + BOX, y + 1, boxColor, retained);
            box(graphics, x, y + BOX - 1, x + BOX, y + BOX, boxColor, retained);
            box(graphics, x, y, x + 1, y + BOX, boxColor, retained);
            box(graphics, x + BOX - 1, y, x + BOX, y + BOX, boxColor, retained);

            if (on) {
                // 勾：两条斜线，用 fill 拼，不依赖字体里有没有 ✓
                for (int i = 0; i < 3; i++) {
                    box(graphics, x + 3 + i, y + 5 + i, x + 4 + i, y + 6 + i,
                            GuideScreen.COLOR_CHECK_OK, retained);
                }
                for (int i = 0; i < 5; i++) {
                    box(graphics, x + 5 + i, y + 7 - i, x + 6 + i, y + 8 - i,
                            GuideScreen.COLOR_CHECK_OK, retained);
                }
            }
        }

        /** 按淡入比例画一个实心矩形（这个类是 static，所以要自己乘 alpha）。 */
        private static void box(GuiGraphics graphics, int x1, int y1, int x2, int y2,
                                int color, float retained) {
            if (retained >= 1.0f) {
                graphics.fill(x1, y1, x2, y2, color);
                return;
            }
            int a = (color >>> 24) & 0xFF;
            if (a == 0) a = 0xFF;
            int na = Math.round(a * Math.max(0.0f, retained));
            graphics.fill(x1, y1, x2, y2, (na << 24) | (color & 0x00FFFFFF));
        }

        /**
         * 文字单独补画（理由见类注释）。
         *
         * @param retained 淡入保留比例，同 {@link #draw}
         */
        void drawLabel(net.minecraft.client.gui.Font font, GuiGraphics graphics, float retained) {
            boolean on = getter.getAsBoolean();
            int color = on ? GuideScreen.COLOR_CHECK_OK : GuideScreen.COLOR_NEUTRAL;
            int a = (color >>> 24) & 0xFF;
            int na = Math.round(a * Math.max(0.0f, retained));
            graphics.drawString(font, Lang.text("guide.model.advanced").getString(),
                    x + BOX + LABEL_GAP, y + (BOX - font.lineHeight) / 2 + 1,
                    (na << 24) | (color & 0x00FFFFFF), false);
        }

        /** 点击是否落在勾选框上；是的话切换并返回 {@code true}。 */
        boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (button != 0) return false;
            if (mouseX < x || mouseX >= x + TOTAL_WIDTH) return false;
            if (mouseY < y || mouseY >= y + BOX) return false;
            setter.accept(!getter.getAsBoolean());
            return true;
        }
    }

    /**
     * 边框颜色由外部指定的输入框。
     *
     * <p>它被塞进「自定义」那一项的选中框里（第 1 步）或独占一行（第 2 步），
     * 原版的白色边框套在彩色框里会像「框中框」，所以要自己画边框。
     *
     * <p><b>但不能关掉 {@code setBordered(false)}。</b> 反编译 1.20.1 的
     * {@code EditBox.renderWidget} 可以看到 bordered 同时决定两件事：
     * <ul>
     *   <li>文字 Y：{@code bordered ? y + (height - 8) / 2 : y} —— 关掉后文字
     *       从垂直居中变成贴顶，会整体上移 4px；</li>
     *   <li>提示文字的绘制条件：{@code hint != null && value.isEmpty() && !isFocused()}
     *       —— 与 bordered 无关，但关掉后背景也不画了，白底会透出来。</li>
     * </ul>
     * 所以这里<b>保持 bordered 为 true</b>，只在自己画的彩色框之前先让父类画一遍，
     * 用纯黑底盖住原版的白框与浅色底，最后再把彩色框补在最上层。
     */
    private static class GreenBorderedEditBox extends EditBox {

        /**
         * 边框颜色。
         * <p>做成静态可变字段：本类是 {@code static} 嵌套类，拿不到外部实例的校验状态；
         * 而同一时刻界面上最多只有一个这样的输入框，用静态字段传色最简单。
         * 外部在每次 {@code render} 之前按校验结果设置它。
         */
        private static int borderColor = COLOR_ROW_SELECTED;

        /**
         * 空且聚焦时要补画的提示文字；{@code null} 表示不补。
         * <p>它<b>不在</b> {@link #renderWidget} 里画——见下方那段说明。
         */
        private static String focusedHint;

        /** 本帧是否已经画完；外部据此决定要不要补画提示。 */
        private boolean renderedThisFrame = false;

        /** 由外部按校验结果设置边框颜色。 */
        static void setBorderColor(int color) {
            borderColor = color;
        }

        /** 入场淡入的保留比例，由 GuideScreen 每帧写入；1 表示不淡化。 */
        private static float fadeRetained = 1.0f;

        /** 由外部设置本帧的淡入比例。 */
        static void setFadeRetained(float retained) {
            fadeRetained = retained;
        }

        /** 由外部设置「聚焦且为空时」要补画的提示文字。 */
        static void setFocusedHint(String hint) {
            focusedHint = hint;
        }

        GreenBorderedEditBox(net.minecraft.client.gui.Font font, int x, int y, int width, int height,
                             Component message) {
            super(font, x, y, width, height, message);
        }

        /** 现在是否需要补画提示文字（聚焦、为空、且设了提示）。 */
        boolean needsFocusedHint() {
            return getValue().isEmpty() && isFocused() && focusedHint != null;
        }

        /**
         * 在输入框<b>外部</b>补画那行提示文字。
         * <p>由 {@code GuideScreen} 在 {@code super.render} 之后调用，不在本类里自画。
         */
        void drawFocusedHint(GuiGraphics graphics) {
            if (!needsFocusedHint()) return;
            int base = 0xFF777777;
            int a = (base >>> 24) & 0xFF;
            int na = Math.round(a * Math.max(0.0f, fadeRetained));
            graphics.drawString(Minecraft.getInstance().font,
                    Component.literal(focusedHint).withStyle(ChatFormatting.ITALIC),
                    getX() + 4, getY() + (getHeight() - 8) / 2,
                    (na << 24) | (base & 0x00FFFFFF), false);
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            // 父类会按顺序画：外扩 1px 的边框（聚焦白/否则灰）→ 纯黑底 →
            // 文字与光标 → 提示文字。全部交给它，本类只改边框颜色。
            super.renderWidget(graphics, mouseX, mouseY, partialTick);

            int x = getX();
            int y = getY();
            int w = getWidth();
            int h = getHeight();

            // 把父类那一圈边框涂成当前状态色。
            // 只涂边框（外扩 1px 的四条 1px 线），不碰内部，
            // 否则会把刚画好的文字和光标一起擦掉。
            // 颜色随入场淡入变淡（本类是 static，alpha 由 GuideScreen 每帧写进
            // fadeRetained；父类画的黑底与文字不归我们管，所以只有边框会淡）。
            int bc = borderColor;
            if (fadeRetained < 1.0f) {
                int a = (bc >>> 24) & 0xFF;
                if (a == 0) a = 0xFF;
                int na = Math.round(a * Math.max(0.0f, fadeRetained));
                bc = (na << 24) | (bc & 0x00FFFFFF);
            }
            graphics.fill(x - 1, y - 1, x + w + 1, y, bc);            // 上
            graphics.fill(x - 1, y + h, x + w + 1, y + h + 1, bc);    // 下
            graphics.fill(x - 1, y, x, y + h, bc);                    // 左
            graphics.fill(x + w, y, x + w + 1, y + h, bc);            // 右

            // 提示文字<b>不在这里画</b>。
            // 原因是 1.20.1 的 GuiGraphics.drawString 末尾会调 flushIfUnmanaged()，
            // 在非 managed 模式下会立刻 endBatch() 把之前排队的绘制<b>提前提交</b>。
            // 输入框是在 super.render 的控件循环里画的，一旦在它里面调 drawString，
            // 本页其余还在排队的文字（结论行、「还没有API Key？」）就会被挤到错的批次里，
            // 表现为「提示行被输入框盖住」——那其实是批次被切碎导致的顺序错乱。
            // 所以提示交给外部用 drawFocusedHint 在控件全部画完之后补。
            renderedThisFrame = true;
        }
    }
}
