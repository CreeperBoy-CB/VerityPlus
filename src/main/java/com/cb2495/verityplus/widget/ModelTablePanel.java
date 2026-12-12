package com.cb2495.verityplus.widget;

import com.cb2495.verityplus.config.AiModelInfo;
import com.cb2495.verityplus.config.ModelCatalog;
import com.cb2495.verityplus.config.ModelRow;
import com.cb2495.verityplus.config.ModelPresets;
import com.cb2495.verityplus.guide.GuideTexts;
import com.cb2495.verityplus.util.Lang;
import com.cb2495.verityplus.util.Log;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 第 3 步的主体：搜索框 + 一边的搜索按钮 + 一张可排序的模型表。
 *
 * <h3>为什么是自绘面板而不是一堆控件</h3>
 * 表格的内容全是静态文字，只有表头可点、行可点、一格悬停要出 tooltip；
 * 做成几十个 {@code Button} 既重又难对齐（列宽、滚动、悬停高亮都得自己算一遍）。
 * 所以这里把「表头 / 行 / 滚动条 / tooltip」都放进一个组件里自绘，
 * 只让屏幕那边放搜索框、搜索按钮、主按钮和两个自绘链接。
 *
 * <h3>表的固定结构</h3>
 * <pre>
 *   ┌ 表头 ────────────────────────────────────────────────┐
 *   │ 模型名称▲ │ 常见名称 │ 工具调用 │ 深度思考 │ 价格 ▲   │
 *   ├──────────────────────────────────────────────────────┤
 *   │ （请选择）                                            │   ← 第 0 行，不随排序移动
 *   │ deepseek-flash  │ DeepSeek V4.1 Flash │ ✅ │ ✅ │ 2/8/0.04 │
 *   │ …                                                     │
 *   │ 自定义          │ [输入你的模型……]                      │   ← 最后一行
 *   └──────────────────────────────────────────────────────┘
 *   注1：✅代表支持，❌代表不支持，未知代表不知道
 *   注2：价格信息为手动收集……格式：输入/输出/命中
 * </pre>
 * 两行注解在表格<b>外侧左下角</b>，所以表格本身要先把这两行让出来。
 *
 * <h3>列宽比例</h3>
 * 取附件 1.xlsx 的列宽（{@code A..E} = 20.2 / 19.5 / 9.1 / 9.0 / 14.8），
 * 换算成百分比后按可用宽度分配；最后两列各自吃掉余量的一半，
 * 合计永远是 100%，不会在右边留一条缝。
 */
public class ModelTablePanel {

    // ---------- 列 ----------
    /** 五列，顺序与附件表一致。 */
    private static final ModelRow.SortColumn[] COLUMNS = {
            ModelRow.SortColumn.MODEL, ModelRow.SortColumn.COMMON,
            ModelRow.SortColumn.TOOL, ModelRow.SortColumn.THINKING,
            ModelRow.SortColumn.PRICE
    };
    /** 附件里的列宽（字符数），只用来定比例。 */
    private static final double[] WEIGHT = {20.208, 19.517, 9.125, 9.0, 14.783};

    // ---------- 尺寸 ----------
    /** 表头高度。 */
    private static final int HEADER_HEIGHT = 16;
    /** 每行高度。 */
    private static final int ROW_HEIGHT = 16;
    /**
     * 表格至少要有这么多行可点。
     * <p>屏幕那边给注解留高度之前会用它与这里对一下：让完之后连这个数都不够，
     * 就宁可不画注解，也不能把能点选的行挤没。
     */
    public static final int MIN_BODY_ROWS = 2;
    /** 每行高度的对外只读拷贝（屏幕那边算「至少留几行」时要用）。 */
    public static int rowHeight() {
        return ROW_HEIGHT;
    }
    /** 单元格文字与列边框的内边距。 */
    private static final int CELL_PAD = 4;
    /** 排序箭头在单元格里预留的固定宽度：表头永远给箭头留着位置，切换时文字不跟着跳。 */
    private static final int ARROW_SLOT = 10;
    /** 滚动条宽度。 */
    private static final int SCROLL_WIDTH = 4;
    /** 搜索框高度与搜索按钮尺寸。 */
    private static final int SEARCH_HEIGHT = 20;
    private static final int SEARCH_BUTTON_SIZE = 20;
    private static final int SEARCH_GAP = 4;

    // ---------- 颜色 ----------
    private static final int COLOR_SURFACE = 0xC0000000;
    private static final int COLOR_HEADER_BG = 0xFF2A2A2A;
    private static final int COLOR_BORDER = 0xFFAAAAAA;
    private static final int COLOR_ROW_ALT = 0xFF1A1A1A;
    private static final int COLOR_ROW_HOVER = 0xFF2E2E2E;
    private static final int COLOR_ROW_SELECTED = 0xFF335533;
    private static final int COLOR_TEXT = 0xFFDDDDDD;
    private static final int COLOR_TEXT_DIM = 0xFF9A9A9A;
    private static final int COLOR_TEXT_FOCUS = 0xFFFFFFFF;
    private static final int COLOR_ACCENT = 0xFF4CAF50;
    private static final int COLOR_OK = 0xFF55FF55;
    private static final int COLOR_BAD = 0xFFFF5555;
    private static final int COLOR_NOTE = 0xFF888888;
    /** 注解读行之间的额外空隙。 */
    private static final int NOTE_LINE_GAP = 1;
    /** 注解与表格底边之间的空隙：贴太紧会看起来像表格的一部分。 */
    private static final int NOTE_TOP_GAP = 3;
    /** 注解相对表格左边缘的内缩。 */
    private static final int NOTE_INSET = 1;
    private static final int COLOR_ARROW = 0xFFFFD700;
    private static final int COLOR_SCROLL_TRACK = 0xFF3A3A3A;
    private static final int COLOR_SCROLL_THUMB = 0xFFCCCCCC;
    /** 自定义输入框的边框：比行选中色亮一档，方便一眼看出那是能打字的地方。 */
    private static final int COLOR_INPUT_BORDER = 0xFF55AA55;

    // ---------- 文案 ----------
    /** 第 0 行：「还没选」的占位，与第 1 步的下拉框同一措辞。 */
    
    /** 最后一行。 */
    
    /** 自定义输入框的提示。 */
    
    /** 搜索框的提示。 */
    
    /** 搜索按钮上的字。用字体里现成的符号，不依赖彩色 emoji。 */
    public static final String SEARCH_SYMBOL = GuideTexts.SEARCH_SYMBOL;

    /** 表格下方外侧的两行注解。 */
    

    /** 能力三态在格子里的字。 */
    private static final String MARK_YES = "✅";
    private static final String MARK_NO = "❌";

    /**
     * 表格下方外侧的两行注解。
     * <p>改成方法是必需的：注解文字现在来自 lang，而 lang 在类加载时还没就绪，
     * 写进静态数组会被永久钉在键名上。每次绘制现取。
     */
    private static java.util.List<String> notes() {
        return java.util.List.of(
                GuideTexts.noteCapability().getString(),
                GuideTexts.notePrice().getString());
    }
    private static final String MARK_UNKNOWN_KEY = "model.unknown_mark";
    /** 没有价格时的字。 */
    private static final String PRICE_UNKNOWN_KEY = "model.unknown_mark";

    private final Minecraft minecraft;
    private final Font font;

    // ---------- 状态 ----------
    private List<ModelRow.Row> allRows = List.of();
    /** 经过搜索与排序之后真正画出来的行（不含第 0 行与自定义行）。 */
    private List<ModelRow.Row> viewRows = List.of();
    private ModelRow.SortSpec sortSpec = ModelRow.SortSpec.defaults();
    private String query = "";
    /** 当前选中的模型标识；{@code null} 表示还没选。 */
    private String selectedModel = null;
    /** 是否选中了「自定义」。 */
    private boolean customSelected = false;
    /** 自定义输入框里已经确认的模型名（失焦 / 打字停下之后）。 */
    private String customValue = "";

    /** 表格区域的滚动偏移，以及当前最大的滚动偏移。 */
    private int scroll = 0;
    private int maxScroll = 0;

    /** 搜索框与搜索按钮。它们是真的控件（要打字、要点击），由面板建与持有。 */
    private EditBox searchBox;
    private SearchButton searchButton;
    private CustomModelEditBox customBox;
    /** 把自定义输入框的聚焦状态报给屏幕用（见 {@link #setFocusedCustom}）。 */
    private java.util.function.Consumer<AbstractWidget> focusSink;

    // ---------- 布局（每帧调用 layout 更新） ----------
    private int left;
    private int right;
    private int tableTop;
    private int tableBottom;
    /** 表格外侧注解可用的宽度；{@code 0} 表示这次不吃注解。 */
    private int notesWidth;
    /** 没有清单时提示行的起点（由屏幕设成标题下一行）。 */
    private int hintAnchorY;

    /**
     * 高级模式：{@code true} 才显示完整表格（全部模型 + 搜索 + 注1注2）。
     * <p>默认关闭，此时只显示「快速 / 专家」两行预设——玩家要做的事只是二选一，
     * 给一个能搜索、能排序的几十行大表反而增加负担。
     */
    private boolean advancedMode = false;

    /**
     * 是否把 {@link #advancedMode} 钉死在 {@code true}，不允许切回基础模式。
     * <p>给「自定义」提供商用的：那种情况下没有可选的预设，
     * 基础模式那两行画不出来，玩家只能在表里挑或手填模型标识。
     */
    private boolean advancedModeLocked = false;
    /** 基础模式下那两行预设；由 {@link #setPresets} 灌入。 */
    private List<ModelPresets.Preset> presets = List.of();
    /** 基础模式下显示的价格（与 {@link #presets} 一一对应，可能为 {@code null}）。 */
    private List<AiModelInfo.Price> presetPrices = List.of();
    /** 提供商标识，查价格用。 */
    private String provider = "";
    /** 基础模式下选中了哪一档；{@code null} 表示没选。 */
    private ModelPresets.Tier presetSelected = null;

    /** 正在左右滚动的那一格（鼠标停在上面时）；没有则为 {@code null}。 */
    private ScrollingCell scrollingCell = null;

    /** 是否正在拖动右侧滚动条。 */
    private boolean draggingScroll = false;

    /** 悬停提示的颜色。 */
    private static final int TOOLTIP_GRAY = 0xFFAAAAAA;

    public ModelTablePanel(Minecraft minecraft) {
        this.minecraft = minecraft;
        this.font = minecraft.font;
    }

    /** 一格正在横向滚动的文字。 */
    private record ScrollingCell(int rowIndex, int column, int overflow, long hoveredAt) {}

    // ================= 数据 =================

    /**
     * 换一批模型。
     *
     * @param provider   Verity 侧提供商标识，用来查人工信息与推荐顺序
     * @param aggregator 接的是不是中转站（OpenRouter），决定价格能不能借用同名模型的参考价
     * @param entries    {@code /models} 解析结果
     */
    public void setModels(String provider, boolean aggregator, List<ModelCatalog.Entry> entries) {
        this.provider = provider == null ? "" : provider;
        this.allRows = ModelRow.buildRows(provider, entries, aggregator);
        Log.info("[ModelTable] ROWS_BUILT | PROVIDER=" + provider + " | " + ModelRow.describe(allRows));
        // 换了提供商：原来的选中项可能已经不存在了
        if (selectedModel != null && findRow(selectedModel) == null) {
            selectedModel = null;
        }
        scroll = 0;
        refreshView();
    }

    // ================= 基础模式的预设 =================

    /**
     * 设定基础模式下要显示的两行预设（快速 / 专家）。
     *
     * <p>预设是 Verity 自己的概念，与 {@code /models} 返回的清单无关：
     * 就算一个模型都拉不到，这两行照样能选——它们只是要写进配置的模型标识。
     *
     * @param provider 提供商标识，查价格用
     * @param picked   第 1 步选的显示名（{@code DeepSeek} / {@code 智谱} / …），
     *                 用来决定信息表里的键前缀
     * @param presets  两档预设；空表示这家没有预设（例如 Ollama）
     */
    public void setPresets(String provider, String picked, List<ModelPresets.Preset> presets) {
        this.provider = provider == null ? "" : provider;
        this.presets = presets == null ? List.of() : presets;
        // 智谱的条目在信息表里带「智谱/」前缀；DeepSeek 与其余提供商用自己的名字
        // （DeepSeek 走 OPENAI，但条目是裸键，所以不能加 OpenAI/ 前缀）
        String keyProvider = "OPENAI".equalsIgnoreCase(this.provider) && "智谱".equals(picked)
                ? "智谱" : this.provider;
        List<AiModelInfo.Price> prices = new java.util.ArrayList<>();
        for (ModelPresets.Preset preset : this.presets) {
            AiModelInfo.Model info = AiModelInfo.lookup(keyProvider, preset.id());
            prices.add(info == null ? null : info.price());
        }
        this.presetPrices = prices;
        // 选中的那档如果不在了，清掉
        if (presetSelected != null && findPreset(presetSelected) == null) {
            presetSelected = null;
        }
        // 钉住高级模式时必把当前模式对齐：这里不能走 setAdvancedMode(true) 的
        // 「有变化才处理」分支——advancedMode 可能已经是 true，但 presetSelected
        // 是上一家提供商留下的，得一起清掉
        if (advancedModeLocked) {
            this.advancedMode = true;
            this.scrollingCell = null;
            this.scroll = 0;
            this.presetSelected = null;
        }
        Log.info("[ModelTable] PRESETS_SET | PROVIDER=" + this.provider
                + " | PICKED=" + picked + " | COUNT=" + this.presets.size());
    }

    /** 这家提供商有没有预设可用（没有就只能用高级模式手填）。 */
    public boolean hasPresets() {
        return !presets.isEmpty();
    }

    private ModelPresets.Preset findPreset(ModelPresets.Tier tier) {
        for (ModelPresets.Preset preset : presets) {
            if (preset.tier() == tier) return preset;
        }
        return null;
    }

    /** 当前是不是高级模式。 */
    public boolean isAdvancedMode() {
        return advancedMode;
    }

    /** 是不是「基础模式且这家有预设」——此时画面只有两行，没有搜索框与完整表格。 */
    public boolean isBasicMode() {
        return !advancedMode && hasPresets();
    }

    /** 切换高级模式。切走时把另一边的选中状态清掉，免得两处都亮着。 */
    public void setAdvancedMode(boolean advanced) {
        // 被钉住时只接受「去高级模式」：切回基础模式会让面板落到
        // 「没有预设行、也没有切换开关」的空档里
        if (advancedModeLocked) advanced = true;
        if (this.advancedMode == advanced) return;
        this.advancedMode = advanced;
        this.scrollingCell = null;
        this.scroll = 0;
        if (advanced) {
            // 去高级模式：基础模式选的那档让位给表格选择
            presetSelected = null;
        } else {
            // 回基础模式：表格里的选择让位
            selectedModel = null;
            customSelected = false;
            setFocusedCustom(false);
        }
        Log.info("[ModelTable] MODE_CHANGED | ADVANCED=" + advanced);
    }

    /** 基础模式当前选中的档位；没选返回 {@code null}。 */
    public ModelPresets.Tier selectedPreset() {
        return presetSelected;
    }

    /**
     * 把面板钉在高级模式（或解除钉住）。
     * <p>钉住时立刻切成高级模式；解除后回到它自己的状态，由玩家用开关切换。
     */
    public void setAdvancedModeLocked(boolean locked) {
        this.advancedModeLocked = locked;
        if (locked) {
            this.advancedMode = true;
            this.scrollingCell = null;
            this.scroll = 0;
            // 基础模式选的那档让位给表格选择
            this.presetSelected = null;
        }
        Log.info("[ModelTable] MODE_LOCKED | LOCKED=" + locked
                + " | ADVANCED=" + this.advancedMode);
    }

    /** 高级模式是不是被钉住了（钉住时界面不该显示切换开关）。 */
    public boolean isAdvancedModeLocked() {
        return advancedModeLocked;
    }

    /** 按档位选中（基础模式点行用）。 */
    private void selectPreset(ModelPresets.Tier tier) {
        this.presetSelected = tier;
    }

    /** 基础模式最终要写进 {@code aiModel} 的值。 */
    private String presetModelId() {
        ModelPresets.Preset preset = presetSelected == null ? null : findPreset(presetSelected);
        return preset == null ? null : preset.id();
    }

    /** 按当前搜索结果与排序方式重算要画的行。 */
    private void refreshView() {
        this.viewRows = ModelRow.sort(ModelRow.filter(allRows, query), sortSpec);
        this.scrollingCell = null;
    }

    /** 表里所有模型（不受搜索影响）。 */
    public List<ModelRow.Row> allRows() {
        return allRows;
    }

    private ModelRow.Row findRow(String id) {
        for (ModelRow.Row row : allRows) {
            if (row.id().equals(id)) return row;
        }
        return null;
    }

    public boolean isEmpty() {
        return allRows.isEmpty();
    }

    // ================= 选择 =================

    /** 选中的是表里的哪一行；选了「自定义」或没选时返回 {@code null}。 */
    public String selectedModel() {
        return selectedModel;
    }

    /** 最终要写进 {@code aiModel} 的值；没有任何有效选择时返回 {@code null}。 */
    public String effectiveModel() {
        // 基础模式：选的是「快速 / 专家」，写的是它对应的模型标识
        if (!advancedMode) {
            return presetModelId();
        }
        if (customSelected) {
            String value = customValue.trim();
            return value.isEmpty() ? null : value;
        }
        return selectedModel;
    }

    /** 是不是选了「自定义」并且输入框里有内容。 */
    public boolean isCustomReady() {
        return customSelected && !customValue.trim().isEmpty();
    }

    /**
     * 当前是不是选中了「自定义」那一行（不管里面有没有内容）。
     * <p>进度条那边要用：选了自定义但还没填，也算「已经做了这一步的一部分」。
     */
    public boolean isCustomSelected() {
        return customSelected;
    }

    /** 选中表里的某个模型（点行）。 */
    private void selectModel(String id) {
        this.selectedModel = id;
        this.customSelected = false;
        setFocusedCustom(false);
    }

    /** 选中「自定义」并把焦点交给输入框。 */
    private void selectCustom() {
        this.customSelected = true;
        setFocusedCustom(true);
    }

    /** 自定义输入框的内容变了。 */
    private void onCustomEdited(String text) {
        this.customValue = text;
        // 一开始打字就当作「已经转投自定义」：否则玩家在输入框里敲字、
        // 表里那一行的绿框还亮着，看不出到底以哪个为准
        if (!customSelected) {
            this.customSelected = true;
        }
    }

    /**
     * 把焦点交给（或收回）自定义输入框。
     *
     * <p><b>光调 {@code customBox.setFocused} 不够。</b> 这个输入框不在屏幕的
     * {@code children} 里，屏幕根本不知道它在聚焦；而
     * {@code AbstractContainerEventHandler.charTyped / keyPressed} 是派发给
     * {@code this.getFocused()} 的——那个槽位还是 {@code null}，
     * 于是按键拿到了、字却没人接，表现就是「输入框有光标但打不了字」。
     * 所以这里同时把状态报给屏幕，由屏幕调自己的 {@code setFocused}。
     */
    private void setFocusedCustom(boolean focused) {
        if (customBox == null) return;
        customBox.setFocused(focused);
        if (focusSink != null) focusSink.accept(focused ? customBox : null);
    }

    /** 通知屏幕「自定义输入框的聚焦状态变了」。 */
    public void setFocusSink(java.util.function.Consumer<AbstractWidget> sink) {
        this.focusSink = sink;
    }

    // ================= 控件 =================

    /**
     * 建好搜索框与搜索按钮，并挂到屏幕上。
     *
     * @param adder 屏幕的 {@code addRenderableWidget}
     */
    public void initWidgets(java.util.function.Function<AbstractWidget, AbstractWidget> adder,
                            int boxLeft, int boxRight, int boxY) {
        int buttonX = boxRight - SEARCH_BUTTON_SIZE;
        int boxWidth = Math.max(60, buttonX - SEARCH_GAP - boxLeft);

        EditBox box = new SearchEditBox(this.font, boxLeft, boxY, boxWidth, SEARCH_HEIGHT,
                GuideTexts.searchHint());
        box.setMaxLength(128);
        box.setValue(query);
        box.setHint(GuideTexts.searchHint()
                .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        box.setResponder(text -> {
            if (Objects.equals(this.query, text)) return;
            this.query = text;
            this.scroll = 0;
            refreshView();
        });
        this.searchBox = box;
        adder.apply(box);

        SearchButton button = new SearchButton(buttonX, boxY, SEARCH_BUTTON_SIZE, SEARCH_HEIGHT,
                Component.literal(SEARCH_SYMBOL), btn -> applySearch());
        button.setTooltip(Tooltip.create(Lang.text("model.search")));
        this.searchButton = button;
        adder.apply(button);

        // 自定义输入框：位置随滚动变化，由 layout() 每帧校正
        //
        // 每次 init 都会 new 一个新的，并覆盖字段。屏幕那边的 focused 槽位
        // 可能还指着上一个（已经被丢弃、不再渲染、也收不到点击的）实例——
        // 于是 charTyped 继续派发给那个旧对象，玩家看到的就是
        // 「输入框还在、光标也亮，但打字没反应」。所以重建时要把焦点接过来：
        // 先记下旧的是不是聚焦着，建好新的之后再补回去。
        boolean wasCustomFocused = customBox != null && customBox.isFocused();
        CustomModelEditBox custom = new CustomModelEditBox(this.font, 0, 0, 40, ROW_HEIGHT,
                Component.literal(GuideTexts.customLabel()));
        custom.setMaxLength(128);
        custom.setValue(customValue);
        custom.setHint(GuideTexts.customHint()
                .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        custom.setResponder(this::onCustomEdited);
        this.customBox = custom;
        adder.apply(custom);
        if (wasCustomFocused) {
            // 旧实例上的人已经走不到，焦点挪到新实例并同步给屏幕
            custom.setFocused(true);
            if (focusSink != null) focusSink.accept(custom);
        }

        // 到达这一步时可能已经知道「没有清单」：先把搜索控件藏起来，
        // 免得第一帧闪一下再被 tick 收掉
        boolean hideSearch = noModelsMode();
        box.visible = !hideSearch;
        button.visible = !hideSearch;
    }
    /**
     * 点搜索按钮。
     * <p>搜索本身是<b>边打边筛</b>的（responder 里就刷新了），所以这个按钮的实际作用是
     * 「执行一次筛选并把焦点交回输入框」：玩家敲完字点它，不该没有任何反应。
     */
    private void applySearch() {
        this.query = searchBox == null ? "" : searchBox.getValue();
        this.scroll = 0;
        refreshView();
        if (searchBox != null) {
            setFocusedSearch(true);
        }
        Log.debug("[ModelTable] SEARCH | QUERY=" + this.query + " | HITS=" + viewRows.size());
    }

    /**
     * 把焦点交给（或收回）搜索框。
     *
     * <p><b>与 {@link #setFocusedCustom} 同样的道理：光调
     * {@code searchBox.setFocused} 不够。</b>
     * {@code AbstractContainerEventHandler.charTyped / keyPressed} 派发给
     * {@code this.getFocused()}，而那个槽位要由屏幕的 {@code setFocused}
     * 去填。只改控件自己的 {@code focused} 布尔值，屏幕那边还是 {@code null}，
     * 表现就是「看起来聚焦了、但打字没反应」。
     * <p>之前这里少了同步，所以搜索框的 {@code needsHint()} 也永远为
     * {@code false}（它要求 {@code isFocused()}），提示自然画不出来。
     *
     * @param focused 是否要聚焦
     */
    private void setFocusedSearch(boolean focused) {
        if (searchBox == null) return;
        searchBox.setFocused(focused);
        if (focusSink != null) focusSink.accept(focused ? searchBox : null);
    }

    /** 焦点是否在搜索框上（屏幕那边据此决定 Esc 是清空搜索还是回上一步）。 */
    public boolean isSearchFocused() {
        return searchBox != null && searchBox.isFocused();
    }

    /** 焦点是否在自定义输入框上。 */
    public boolean isCustomFocused() {
        return customBox != null && customBox.isFocused();
    }

    public void tickWidgets() {
        // 基础模式没有搜索框；没有清单时也没有。两种情况都不该继续吃键盘
        boolean hideSearch = noModelsMode() || (!advancedMode && hasPresets());
        if (searchBox != null) {
            searchBox.visible = !hideSearch;
            // 隐藏时必须连屏幕侧的焦点一起收掉：只改 visible 的话，
            // 键盘输入还会被派发给这个看不见的控件
            if (hideSearch && searchBox.isFocused()) {
                setFocusedSearch(false);
            }
            searchBox.tick();
        }
        if (searchButton != null) {
            searchButton.visible = !hideSearch;
        }
        if (customBox != null) {
            // 基础模式不画自定义输入框，就必须把它一并藏掉。
            //
            // 它是通过 addRenderableWidget 挂到屏幕上的独立控件，屏幕自己会把它画出来；
            // render() 里那个「基础模式直接 return」只挡住了本面板自己的绘制，
            // 挡不住屏幕。少了这一句，关掉高级模式之后输入框会孤零零留在表格位置上
            // （而且还能聚焦、还能打字）。
            //
            // 「没有清单」那一屏反而是要显示它的，所以只在基础模式藏。
            customBox.visible = !(!advancedMode && hasPresets());
            if (!customBox.visible && customBox.isFocused()) {
                setFocusedCustom(false);
            }
            customBox.tick();
        }
    }

    /** 清空搜索框。 */
    public void clearSearch() {
        if (searchBox != null && !searchBox.getValue().isEmpty()) {
            searchBox.setValue("");
        }
        this.query = "";
        this.scroll = 0;
        refreshView();
    }

    // ================= 布局 =================

    /** 搜索框那一行的高度（含与表格之间的间隙）。 */
    public static int searchRowHeight() {
        return SEARCH_HEIGHT + 8;
    }

    /**
     * 表格<b>外侧</b>下方两行注解占的高度。
     *
     * <p>注解会按可用宽度自动换行（见 {@link #drawNotes}），所以高度不再是一个常数：
     * 屏幕那边要在 {@code init()} 里先用这个值把表格底端往上收，
     * 再把收完之后的宽度传回来算行数——两边必须用同一份排版逻辑，
     * 否则算出来的高度和实际画出来的不一样，表格要么压住注解、要么白空一块。
     *
     * @param font            字体（估算字宽用）
     * @param availableWidth  注解可以用的像素宽度
     */
    public static int notesHeight(Font font, int availableWidth) {
        if (availableWidth <= 0) return 0;
        int lines = 0;
        for (String note : notes()) {
            lines += wrapText(font, note, availableWidth).size();
        }
        if (lines == 0) return 0;
        // 与 drawNotes 逐像素对齐：先是表格底边与第一行之间的空隙，
        // 再是每一行的 行高 + 行距。少算 NOTE_TOP_GAP 的话，注2 的最后一行
        // 会落到预留区下面、压到「继续」按钮上
        return NOTE_TOP_GAP + lines * (font.lineHeight + NOTE_LINE_GAP);
    }

    /**
     * 按像素宽度把一段文字拆成多行。
     *
     * <p>断行规则分两种：
     * <ul>
     *   <li><b>英文单词不可再分</b>：{@code gpt-oss-120b} 劈开之后读起来像两个东西，
     *       所以遇到单词先看它整块能不能塞进当前行，塞不下就整个挪到下一行；</li>
     *   <li><b>中文逐字断</b>：一个汉字、一个全角标点本身就是合法的断行点，
     *       要一直是「还塞得下就继续塞」，而不是退化成「放不下就整段换行」。</li>
     * </ul>
     *
     * <p>旧实现把「连续一段非 ASCII 字符」当成一个不可分割的 token，
     * 于是 {@code API提供商文档查询，格式：输入/输出/命中} 这半句反复进出
     * {@link #appendToken} 之后攒成了一个 400 多像素的巨块，塞不进第一行剩下的
     * 一点空隙就整块挪走，第一行因此空出一大截、第二行只剩几个字。
     * 现在中文永远逐字接，不会再出现这种「旁边明明还有空间却换行」。
     */
    private static List<String> wrapText(Font font, String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty() || maxWidth <= 0) return lines;

        StringBuilder current = new StringBuilder();
        // 攒一个英文单词（连续的非空格 ASCII）：它可能跨过 '-' '.' 这类符号，
        // 但不含中文，因此不会和下面的逐字逻辑混淆
        StringBuilder word = new StringBuilder();

        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            boolean asciiWordChar = ch < 128 && ch != ' ';

            if (asciiWordChar) {
                word.append(ch);
                continue;
            }

            // 单词结束：整块接上去（接不下就整块换行，单词本身不拆）
            if (word.length() > 0) {
                appendWord(font, lines, current, word.toString(), maxWidth);
                word.setLength(0);
            }
            if (ch == ' ') {
                // 空格是「断行点」，但仍要真的占一个位：
                // 全靠丢掉的话，英文就粘成 gpt-oss-120bisaverylongmodel 了。
                // 放得下就带上，放不下就当作断行点丢掉（行尾不该留空格）
                if (font.width(current.toString() + ' ') <= maxWidth) {
                    current.append(' ');
                } else if (current.length() > 0) {
                    lines.add(current.toString());
                    current.setLength(0);
                }
                continue;
            }

            // 中文（含全角标点）：逐字贪心，放得下就继续放
            appendChar(font, lines, current, ch, maxWidth);
        }

        if (word.length() > 0) {
            appendWord(font, lines, current, word.toString(), maxWidth);
        }
        if (current.length() > 0) lines.add(current.toString());
        // 行尾不留空格：空格只用来分隔单词，画在行尾会让文字看起来没对齐
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int end = line.length();
            while (end > 0 && line.charAt(end - 1) == ' ') end--;
            lines.set(i, line.substring(0, end));
        }
        return lines;
    }

    /** 接一个完整的英文单词：当前行放得下就放，否则整块挪到下一行。 */
    private static void appendWord(Font font, List<String> lines, StringBuilder current,
                                   String word, int maxWidth) {
        if (font.width(current.toString() + word) <= maxWidth) {
            current.append(word);
            return;
        }
        if (current.length() > 0) {
            lines.add(current.toString());
            current.setLength(0);
        }
        // 单词自己就比整行还宽（很长的一串标识符）：只能硬切，否则它会捅出屏幕
        if (font.width(word) <= maxWidth) {
            current.append(word);
        } else {
            for (int i = 0; i < word.length(); i++) {
                appendChar(font, lines, current, word.charAt(i), maxWidth);
            }
        }
    }

    /**
     * 接一个字符（中文按字断行用）：放得下就接，放不下才换行。
     *
     * <p>避头点不能靠「强行塞进去」实现——那样这一行会超出可用宽度，
     * 在窄窗口下直接捅出表格右边缘。正确做法是把<b>前一个字一起挪到下一行</b>，
     * 让标点跟着它走。
     */
    private static void appendChar(Font font, List<String> lines, StringBuilder current,
                                   char ch, int maxWidth) {
        if (font.width(current.toString() + ch) <= maxWidth) {
            current.append(ch);
            return;
        }
        // 放不下；且这是个不该出现在行首的标点，而本行还有别的字：
        // 把最后一个字一起带到下一行，标点就不会孤零零地开头
        if (isClinging(ch) && current.length() > 1) {
            char carry = current.charAt(current.length() - 1);
            current.setLength(current.length() - 1);
            lines.add(current.toString());
            current.setLength(0);
            current.append(carry).append(ch);
            return;
        }
        if (current.length() > 0) {
            lines.add(current.toString());
            current.setLength(0);
        }
        current.append(ch);
    }

    /** 不该出现在行首的标点（避头点）。 */
    private static boolean isClinging(char ch) {
        return "，。、；：？！）】》」』%".indexOf(ch) >= 0;
    }

    /**
     * 设定表格可用区域。
     * <p>由屏幕在 {@code init()} 里算好：上边界在搜索框下面，下边界已经让开了
     * 外侧的注解与按钮。
     *
     * @param notesWidth 表格下方注解可以用的宽度；{@code 0} 表示这次的区域里不用留注解
     */
    public void layout(int left, int right, int top, int bottom, int notesWidth) {
        this.left = left;
        this.right = right;
        this.tableTop = top;
        this.tableBottom = bottom;
        this.notesWidth = Math.max(0, notesWidth);
    }

    /** 内容行的可视高度。 */
    private int bodyHeight() {
        return Math.max(ROW_HEIGHT, tableBottom - tableTop - HEADER_HEIGHT);
    }

    /** 表头下沿。 */
    private int bodyTop() {
        return tableTop + HEADER_HEIGHT;
    }

    /** 表格内容的右边界（不含滚动条）。 */
    private int contentRight() {
        return right - SCROLL_WIDTH - 1;
    }

    /** 表格底边（含边框）。 */
    private int tableBottomEdge() {
        return bodyTop() + bodyHeight();
    }

    /** 需要画笔的固定行数：第 0 行的「（请选择）」与最后一行的「自定义」。 */
    private static int fixedRowCount() {
        return 2;
    }

    /** 全部行数（含两个固定行）。 */
    private int totalRowCount() {
        return fixedRowCount() + viewRows.size();
    }

    /** 内容总高度。 */
    private int contentHeight() {
        return totalRowCount() * ROW_HEIGHT;
    }

    /**
     * 可滚动的内容区高度。
     *
     * <p>注解已经挪到表格<b>外面</b>，表格自身的区域里没有任何东西压着内容，
     * 所以这里就是可视高度本身。<b>仍然向下取整到整行</b>：
     * 否则「内容高 − 有效高」不是整行数，滚动偏移会停在半行上，
     * 滚到底时最后一行只露出半截。
     */
    private int effectiveBodyHeight() {
        return Math.max(ROW_HEIGHT, bodyHeight() / ROW_HEIGHT * ROW_HEIGHT);
    }

    private int maxScrollNow() {
        return Math.max(0, contentHeight() - effectiveBodyHeight());
    }

    /** 第 {@code index} 行（0 = 占位行）在内容坐标系里的上沿。 */
    private static int rowTopInContent(int index) {
        return index * ROW_HEIGHT;
    }

    /** 某一列在屏幕上的左右边界。 */
    private int columnLeft(int column) {
        int usable = contentRight() - (left + 1);
        double total = 0;
        for (double w : WEIGHT) total += w;
        int x = left + 1;
        for (int i = 0; i < column; i++) {
            x += Math.round((float) (usable * WEIGHT[i] / total));
        }
        return x;
    }

    private int columnWidth(int column) {
        int usable = contentRight() - (left + 1);
        double total = 0;
        for (double w : WEIGHT) total += w;
        return Math.round((float) (usable * WEIGHT[column] / total));
    }

    private int columnRight(int column) {
        if (column == COLUMNS.length - 1) return contentRight();
        return columnLeft(column) + columnWidth(column);
    }

    // ================= 绘制 =================

    /**
     * 画整个面板。
     *
     * @param mouseX 鼠标 X
     * @param mouseY 鼠标 Y
     */
    public void render(GuiGraphics graphics, int mouseX, int mouseY) {
        // 基础模式：只画两行预设 + 价格注，不画搜索框与完整表格
        if (!advancedMode && hasPresets()) {
            renderPresets(graphics, mouseX, mouseY);
            return;
        }
        // 没有清单时整个面板只剩一个输入框，表格与搜索框都不出现
        if (noModelsMode()) {
            renderNoModels(graphics, mouseX, mouseY);
            return;
        }

        this.maxScroll = maxScrollNow();
        this.scroll = Math.max(0, Math.min(this.maxScroll, this.scroll));

        drawTable(graphics, mouseX, mouseY);
        // 注解画在表格<b>外侧</b>下方，不占表格自己的可视区
        drawNotes(graphics);
        drawCustomBoxOverlay(graphics, mouseX, mouseY);
        // 搜索框的提示<b>不在这里</b>画。
        // 搜索框是 addRenderableWidget 挂到屏幕上的真控件，由 super.render() 绘制；
        // 而本方法在 super.render() 之前调用，画在这里的文字会被输入框的底盖住。
        // 由 GuideScreen 在 super.render() 之后调 drawInputHints()。

        // 先把表格自身的东西全部提交，再画 tooltip。
        //
        // 这一步是为「覆盖层变透明」准备的：tooltip 会被模组（例如 ModernUI 的现代
        // tooltip）接管、用自己的一套半透明样式重建批次。如果边框、滚动条这类填充
        // 还排在 tooltip 之后的批次里，就会跟着那一次重建一起变淡。
        // 在这里主动 flush 一次，表格的线条与文字就已经落到屏幕上了，
        // 后面无论谁接管 tooltip 都影响不到它们。
        graphics.flush();

        drawTooltip(graphics, mouseX, mouseY);
    }

    /**
     * 在控件<b>全部画完</b>之后补画搜索框与自定义输入框的提示。
     *
     * <h3>为什么必须由屏幕在 super.render() 之后调</h3>
     * 这两个输入框都是 {@code addRenderableWidget} 挂到屏幕 {@code children} 里的
     * 真控件，由 {@code Screen.render()} 内部统一绘制。而 {@link #render} 在
     * {@code super.render()} <b>之前</b>被调用——画在那里等于画在输入框底下，
     * 会被它的黑底完全盖住，屏幕上一个字也看不到。
     *
     * <h3>为什么输入框自己不再手动 render</h3>
     * 早先 {@code drawCustomBoxOverlay} 里手动调了一次
     * {@code customBox.render(...)}，而它又挂在 children 里——
     * 结果框里的字被画两遍，看起来比别处粗一圈。现在只画边框，
     * 输入框本体交给 {@code super.render()} 画一次。
     *
     * <h3>提示必须自己判 visible</h3>
     * 本类这个方法是<b>主动调用</b>的，不受控件 {@code visible} 约束。
     * 切回基础模式时 {@code tickWidgets} 会把两个输入框都藏掉，
     * 若这里不判，那两行灰字会留在原地。各自 {@code needsHint()} 里
     * 已经带了 {@code visible} 条件，这里再显式挡一次，免得以后新增输入框时漏掉。
     *
     * @param graphics 绘制上下文
     */
    public void drawInputHints(GuiGraphics graphics) {
        if (searchBox instanceof SearchEditBox search && search.visible) {
            search.drawHint(graphics);
        }
        // 自定义框的提示不启用裁剪：两种布局下它的位置不同
        // （表格底部那一行 vs 无清单时的整行宽输入框），
        // 而 drawHint 自己只在框为空时才画，本来就不会溢出到别处。
        if (customBox != null && customBox.visible) {
            customBox.drawHint(graphics);
        }
    }

    // ================= 基础模式：两行预设 =================

    /** 基础模式下每行的高度（比表格行高一些：内容更长，要能放下）。 */
    private static final int PRESET_ROW_HEIGHT = 20;
    /** 基础模式下的左侧档位列宽度，以及数值列的内边距。 */
    private static final int PRESET_LABEL_WIDTH = 46;
    private static final int PRESET_CELL_PAD = 6;

    /**
     * 基础模式：两行预设（快速 / 专家）+ 下方价格说明。
     *
     * <p>每行三列：{@code 档位 | 将使用模型：xxx | 价格：输入/输出/命中}。
     * 中间那列显示的是「Verity 实际会用的模型」——预设模式下它由 Verity 自己决定，
     * 所以这里显示的是<b>它将使用的那个模型</b>，而不是玩家随便挑的名字。
     */
    private void renderPresets(GuiGraphics graphics, int mouseX, int mouseY) {
        int top = tableTop;
        int bottom = top + presets.size() * PRESET_ROW_HEIGHT;
        int noteY = bottom + 6;

        // 外框
        graphics.fill(left, top, right, bottom, COLOR_SURFACE);
        graphics.renderOutline(left, top, right - left, bottom - top, COLOR_BORDER);

        int labelRight = left + PRESET_LABEL_WIDTH;

        for (int i = 0; i < presets.size(); i++) {
            ModelPresets.Preset preset = presets.get(i);
            int y = top + i * PRESET_ROW_HEIGHT;
            boolean hovered = mouseX >= left && mouseX < right
                    && mouseY >= y && mouseY < y + PRESET_ROW_HEIGHT;
            boolean selected = presetSelected == preset.tier();

            int bg;
            if (selected) bg = COLOR_ROW_SELECTED;
            else if (hovered) bg = COLOR_ROW_HOVER;
            else bg = i % 2 == 0 ? COLOR_SURFACE : COLOR_ROW_ALT;
            graphics.fill(left + 1, y + 1, right - 1, y + PRESET_ROW_HEIGHT - 1, bg);

            // 选中行在左侧画一条亮边，和高级模式的选中观感一致
            if (selected) {
                graphics.fill(left + 1, y + 1, left + 3, y + PRESET_ROW_HEIGHT - 1,
                        COLOR_ACCENT);
            }

            int textY = y + (PRESET_ROW_HEIGHT - this.font.lineHeight) / 2;

            // 1. 档位名
            graphics.drawString(this.font, preset.tier().label(),
                    left + PRESET_CELL_PAD + 4, textY,
                    selected ? COLOR_ACCENT : COLOR_TEXT, false);

            // 2. 将使用模型：xxx
            String modelText = Lang.textOrArgs("model.will_use", preset.display());
            int modelX = labelRight + PRESET_CELL_PAD;
            graphics.drawString(this.font, trimToWidth(modelText,
                            presetPriceX() - modelX - PRESET_CELL_PAD),
                    modelX, textY, selected ? COLOR_TEXT_FOCUS : COLOR_TEXT, false);

            // 3. 价格
            AiModelInfo.Price price = i < presetPrices.size() ? presetPrices.get(i) : null;
            graphics.drawString(this.font, presetPriceText(i),
                    presetPriceX(), textY,
                    price == null ? COLOR_TEXT_DIM : COLOR_TEXT, false);

            // 竖分隔线
            graphics.fill(labelRight, y + 1, labelRight + 1, y + PRESET_ROW_HEIGHT - 1,
                    0xFF3F3F3F);
        }

        // 行与行之间的横线
        for (int i = 1; i < presets.size(); i++) {
            int y = top + i * PRESET_ROW_HEIGHT;
            graphics.fill(left + 1, y, right - 1, y + 1, 0xFF3F3F3F);
        }

        // 下方说明：只有价格这一条（基础模式没有能力列）。
        // 用「注：」而不是「注2：」——这一屏没有注1，编号会让人以为漏了一行
        int noteWidth = right - left - 8;
        for (String line : wrapText(this.font, GuideTexts.notePriceBasic().getString(), noteWidth)) {
            graphics.drawString(this.font, Component.literal(line), left + 4, noteY,
                    COLOR_NOTE, false);
            noteY += this.font.lineHeight + NOTE_LINE_GAP;
        }
    }

    /**
     * 价格列的左边缘。
     *
     * <p>不用固定比例：价格文本长度差别很大（「免费」45px，
     * 「价格：5.4/32.4/0.54 元/百万Token」170px 以上），按 58% 切会出现
     * 长价格压到右边界、短价格浪费半列。这里取「本屏最长的那条价格文本」
     * 反推起点，既保证不溢出，又把剩下的宽度全留给模型名。
     */
    private int presetPriceX() {
        int longest = 0;
        for (int i = 0; i < presets.size(); i++) {
            longest = Math.max(longest, this.font.width(presetPriceText(i)));
        }
        int priceLeft = right - PRESET_CELL_PAD - longest;
        // 保底：给模型名留至少 60px，否则宁可压价格列也不让模型名消失
        int minForModel = left + PRESET_LABEL_WIDTH + 60;
        return Math.max(minForModel, Math.min(priceLeft, right - 40));
    }

    /**
     * 第 {@code index} 行的价格文本（不含绘制）。
     *
     * <h3>为什么价格单位是「RMB + 键」拼起来的</h3>
     * 表格里已经有 {@code 5.4/32.4/0.54} 这样三个数字叠在一起，
     * 单位必须短。{@code RMB} 是货币代码，各语言都这么写，
     * 直接硬编码既省一条键又不会翻歪；
     * 只有「百万Token」是真正的词，走 {@code model.price.unit}。
     * <p>拼出来的形状是 {@code 价格：5.4/32.4/0.54 RMB/百万Token}。
     */
    private String presetPriceText(int index) {
        AiModelInfo.Price price = index < presetPrices.size() ? presetPrices.get(index) : null;
        if (price == null) return Lang.text("model.price.unknown").getString();
        // 免费的不加单位：那串单位对 0 元没有意义，还会让单元格变挤
        if (price.isFree()) return Lang.text("model.price.free").getString();
        // 「RMB」硬编码，只有「/百万Token」走键——见方法注释
        return Lang.textOrArgs("model.price.paid", price.compact(), unit());
    }

    /**
     * 价格单位：{@code RMB/百万Token}。
     * <p>货币代码 {@code RMB} 不翻译，硬编码拼在前面；
     * 只有「/百万Token」走 {@code model.price.unit}。
     * <p>缺译文时退回中文原文而不是露出键名——单位露成
     * {@code RMB/verityplus.model.price.unit} 比不翻还难看。
     *
     * @return 价格单位
     */
    private static String unit() {
        String full = "verityplus.model.price.unit";
        try {
            if (net.minecraft.client.resources.language.I18n.exists(full)) {
                return "RMB/" + net.minecraft.client.resources.language.I18n.get(full);
            }
        } catch (RuntimeException | LinkageError e) {
            // 语言表未就绪：退到下面的原文
        }
        return "RMB/百万Token";
    }

    /**
     * 把文字截到指定像素宽度内，超出部分换成省略号。
     * <p>基础模式下中间那列是「将使用模型：xxx」，模型名可能很长，
     * 不截会直接压到右边的价格列上。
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
            char ch = text.charAt(i);
            int w = this.font.width(String.valueOf(ch));
            if (used + w > budget) break;
            sb.append(ch);
            used += w;
        }
        return sb + ellipsis;
    }

    /** 基础模式下 `(x, y)` 落在第几行；不在任何一行上返回 {@code -1}。 */
    private int presetRowAt(double mouseX, double mouseY) {
        if (mouseX < left || mouseX >= right) return -1;
        int top = tableTop;
        if (mouseY < top) return -1;
        int index = (int) ((mouseY - top) / PRESET_ROW_HEIGHT);
        return index >= 0 && index < presets.size() ? index : -1;
    }

    // ================= 没有清单：只显示一个输入框 =================

    /**
     * 当前是不是「拿不到模型清单」的状态。
     * <p>此时搜索框与表格全部不画：一张空表既不能搜也不能选，
     * 留着只会让人以为「在加载」或「该有个模型却没出来」。
     */
    private boolean noModelsMode() {
        return allRows.isEmpty();
    }

    /**
     * 没有清单时的布局：标题下那行提示，再下面一个自定义模型输入框。
     * <p>输入框摆在提示下方的固定位置，宽度与搜索框那一行对齐。
     */
    private void renderNoModels(GuiGraphics graphics, int mouseX, int mouseY) {
        if (customBox == null) return;

        int x0 = noModelsBoxLeft();
        int width = noModelsBoxWidth();
        int y = noModelsBoxY();

        customBox.setX(x0);
        customBox.setY(y);
        customBox.setWidth(width);
        customBox.setVisible(true);
        // 这个状态下唯一的输入途径就是它，没有「表内模型」可选，
        // 所以始终当作已选中「自定义」，不必等玩家先点一下。
        // <p>注意：这里每帧写一次只是为了让「无清单」这一屏自洽，
        // 一旦清单回来、走回 drawCustomBoxOverlay，这个值仍然有效
        // （它本来就该是 true，因为玩家在这个状态下只能填自定义模型名）。
        customSelected = true;

        // 输入框本体不在这里画：它挂在屏幕 children 里，由 super.render() 画一次。
        // 早先这里手动 render 了一次，导致框里的字被画两遍（略粗一圈）。
        // 提示同样挪到 super.render() 之后，见 drawInputHints。
        graphics.renderOutline(x0 - 1, y, width + 2, ROW_HEIGHT, COLOR_INPUT_BORDER);
    }

    /**
     * 没有清单时那行说明文字的 Y。
     *
     * <p>贴着标题下面开始，而不是从 {@link #tableTop} 起算——那个位置是给
     * 「搜索框那一行」留的，这个状态下搜索框不画，从那里起算会凭空空出一整行，
     * 看上去像有块东西加载失败没显示。
     */
    public int noModelsHintY() {
        return hintAnchorY;
    }

    /**
     * 告诉面板「没有清单时的内容从哪里开始」。
     * <p>屏幕知道标题画到哪一行，这里只管把提示与输入框接在它下面。
     */
    public void setHintAnchorY(int y) {
        this.hintAnchorY = y;
    }

    /** 没有清单时输入框的顶端。 */
    private int noModelsBoxY() {
        return noModelsHintY() + this.font.lineHeight + NO_MODELS_GAP;
    }

    /** 没有清单时输入框下方那行状态文字的 Y（紧接在输入框下面）。 */
    public int noModelsStatusY() {
        return noModelsBoxY() + ROW_HEIGHT + NO_MODELS_STATUS_GAP;
    }

    /** 没有清单时输入框的左边缘：与正常状态下的搜索框对齐。 */
    private int noModelsBoxLeft() {
        return left;
    }

    /** 没有清单时输入框的宽度：铺满整行。 */
    private int noModelsBoxWidth() {
        return Math.max(80, right - left);
    }

    /** 提示文字与输入框之间的空隙。 */
    private static final int NO_MODELS_GAP = 10;
    /** 输入框与下方状态文字之间的空隙。 */
    private static final int NO_MODELS_STATUS_GAP = 6;

    /**
     * 表格外框、表头、内容行、滚动条。
     */
    private void drawTable(GuiGraphics graphics, int mouseX, int mouseY) {
        int bottom = tableBottomEdge();

        graphics.fill(left, tableTop, right, bottom, COLOR_SURFACE);
        graphics.renderOutline(left, tableTop, right - left, bottom - tableTop, COLOR_BORDER);

        drawHeader(graphics, mouseX, mouseY);

        // 内容区：只画落在可视范围内的行
        int bodyTop = bodyTop();
        graphics.enableScissor(left + 1, bodyTop, contentRight(), bottom - 1);
        int firstIndex = scroll / ROW_HEIGHT;
        int offset = scroll % ROW_HEIGHT;
        for (int i = firstIndex; i < totalRowCount(); i++) {
            int y = bodyTop + rowTopInContent(i) - scroll;
            if (y >= bottom - 1) break;
            if (y + ROW_HEIGHT <= bodyTop) continue;
            drawRow(graphics, i, y, mouseX, mouseY);
        }
        graphics.disableScissor();

        drawScrollBar(graphics, bottom);
    }

    /** 表头：五列标题 + 排序列右侧的箭头 + 竖分隔线。 */
    private void drawHeader(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(left + 1, tableTop + 1, right - 1, bodyTop(), COLOR_HEADER_BG);

        int textY = tableTop + 1 + (HEADER_HEIGHT - this.font.lineHeight) / 2;
        for (int c = 0; c < COLUMNS.length; c++) {
            ModelRow.SortColumn column = COLUMNS[c];
            boolean hovered = mouseX >= columnLeft(c) && mouseX < columnRight(c)
                    && mouseY >= tableTop + 1 && mouseY < bodyTop();

            String label = column.label();
            int labelX = columnLeft(c) + CELL_PAD;
            graphics.drawString(this.font, label, labelX, textY,
                    hovered ? COLOR_TEXT_FOCUS : COLOR_TEXT, false);

            // 箭头：始终占着同一个固定位置（紧跟在标题文字之后），
            // 亮不亮取决于当前排序列，所以切换时其它列的文字不会挪位
            String arrow = arrowFor(column);
            if (arrow != null) {
                graphics.drawString(this.font, arrow, labelX + this.font.width(label) + 2, textY,
                        COLOR_ARROW, false);
            }
        }

        // 竖线：画在列与列之间，表头与内容都靠它分隔
        for (int c = 1; c < COLUMNS.length; c++) {
            int x = columnLeft(c);
            graphics.fill(x, tableTop + 1, x + 1, tableBottomEdge() - 1, 0xFF3F3F3F);
        }
        // 表头与内容之间的横线
        graphics.fill(left + 1, bodyTop() - 1, right - 1, bodyTop(), COLOR_BORDER);
    }

    /** 某一列现在该显示哪个箭头；不是排序列时返回 {@code null}。 */
    private String arrowFor(ModelRow.SortColumn column) {
        if (sortSpec.isDefault() || sortSpec.column() != column) return null;
        return sortSpec.direction() == ModelRow.Direction.ASC ? "▲" : "▼";
    }

    /** 画一行（第 0 行、模型行、自定义行）。 */
    private void drawRow(GuiGraphics graphics, int index, int y, int mouseX, int mouseY) {
        boolean hovered = mouseX >= left + 1 && mouseX < contentRight()
                && mouseY >= y && mouseY < y + ROW_HEIGHT;
        int rowBottom = y + ROW_HEIGHT;

        int bg;
        if (index == 0) {
            // 「（请选择）」：它同时也是「什么都没选」时的选中态，与第 1 步一致
            bg = selectedModel == null && !customSelected && !hovered ? COLOR_ROW_SELECTED : COLOR_ROW_ALT;
            if (hovered) bg = COLOR_ROW_HOVER;
        } else if (index == totalRowCount() - 1) {
            bg = customSelected ? COLOR_ROW_SELECTED : hovered ? COLOR_ROW_HOVER : COLOR_ROW_ALT;
        } else {
            ModelRow.Row row = viewRows.get(index - 1);
            boolean selected = !customSelected && row.id().equals(selectedModel);
            bg = selected ? COLOR_ROW_SELECTED : hovered ? COLOR_ROW_HOVER
                    : (index % 2 == 0 ? COLOR_ROW_ALT : COLOR_SURFACE);
        }
        graphics.fill(left + 1, y, contentRight(), rowBottom, bg);

        int textY = y + (ROW_HEIGHT - this.font.lineHeight) / 2;

        if (index == 0) {
            drawCell(graphics, 0, GuideTexts.placeholderLabel(), textY,
                    selectedModel == null && !customSelected ? COLOR_ACCENT : COLOR_TEXT_DIM);
            return;
        }
        if (index == totalRowCount() - 1) {
            // 自定义行：右列是输入框，由 drawCustomBoxOverlay 盖上去，这里只画左列
            drawCell(graphics, 0, GuideTexts.customLabel(), textY,
                    customSelected ? COLOR_ACCENT : COLOR_TEXT);
            return;
        }

        ModelRow.Row row = viewRows.get(index - 1);
        boolean selected = !customSelected && row.id().equals(selectedModel);

        // 1. 模型名称
        drawScrollingCell(graphics, index, 0, row.id(), textY,
                selected ? COLOR_ACCENT : hovered ? COLOR_TEXT_FOCUS : COLOR_TEXT,
                mouseX, mouseY, y);

        // 2. 常见名称
        drawScrollingCell(graphics, index, 1, row.commonCell(), textY,
                row.common() == null ? COLOR_TEXT_DIM : hovered ? COLOR_TEXT_FOCUS : COLOR_TEXT,
                mouseX, mouseY, y);

        // 3. 工具调用 / 4. 深度思考
        drawCapability(graphics, index, 2, row.tool(), textY, mouseX, mouseY, y);
        drawCapability(graphics, index, 3, row.thinking(), textY, mouseX, mouseY, y);

        // 5. 价格
        drawScrollingCell(graphics, index, 4,
                row.hasPrice() ? row.price().compact() : Lang.text(PRICE_UNKNOWN_KEY).getString(), textY,
                row.hasPrice() ? hovered ? COLOR_TEXT_FOCUS : COLOR_TEXT : COLOR_TEXT_DIM,
                mouseX, mouseY, y);
    }

    /** 画一列能力：✅ / ❌ / 未知，居中。 */
    private void drawCapability(GuiGraphics graphics, int rowIndex, int column,
                                ModelCatalog.Capability capability, int textY,
                                int mouseX, int mouseY, int rowTop) {
        String text = switch (capability) {
            case SUPPORTED -> MARK_YES;
            case UNSUPPORTED -> MARK_NO;
            case UNKNOWN -> Lang.text(MARK_UNKNOWN_KEY).getString();
        };
        int color = switch (capability) {
            case SUPPORTED -> COLOR_OK;
            case UNSUPPORTED -> COLOR_BAD;
            case UNKNOWN -> COLOR_TEXT_DIM;
        };
        int x = columnLeft(column) + (columnWidth(column) - this.font.width(text)) / 2;
        boolean hovered = mouseX >= columnLeft(column) && mouseX < columnRight(column)
                && mouseY >= rowTop && mouseY < rowTop + ROW_HEIGHT;
        graphics.drawString(this.font, text, x, textY,
                hovered && capability != ModelCatalog.Capability.UNKNOWN ? color : color, false);
        // 这个格子不需要横向滚动：内容是固定的几个字
        if (hovered) this.scrollingCell = null;
    }

    /** 画一个左对齐、超宽时可横向滚动的单元格。 */
    private void drawScrollingCell(GuiGraphics graphics, int rowIndex, int column, String text,
                                   int textY, int color, int mouseX, int mouseY, int rowTop) {
        int x0 = columnLeft(column) + CELL_PAD;
        int avail = columnWidth(column) - CELL_PAD * 2;
        int textWidth = this.font.width(text);
        int overflow = textWidth - avail;

        boolean hovered = mouseX >= columnLeft(column) && mouseX < columnRight(column)
                && mouseY >= rowTop && mouseY < rowTop + ROW_HEIGHT;

        int shift = 0;
        if (overflow > 0 && hovered) {
            // 鼠标停在这一格上：文字左右往复，把超出的部分露出来
            shift = Math.round(overflow * pingPong(System.currentTimeMillis())) ;
            if (scrollingCell == null || scrollingCell.rowIndex() != rowIndex
                    || scrollingCell.column() != column) {
                scrollingCell = new ScrollingCell(rowIndex, column, overflow, System.currentTimeMillis());
            }
        }
        drawCell(graphics, column, text, textY, color, shift);
    }

    /** 画一列的文字（带裁剪，绝不越出本列）。 */
    private void drawCell(GuiGraphics graphics, int column, String text, int textY, int color) {
        drawCell(graphics, column, text, textY, color, 0);
    }

    private void drawCell(GuiGraphics graphics, int column, String text, int textY, int color, int shift) {
        int x0 = columnLeft(column) + CELL_PAD;
        int x1 = columnRight(column) - CELL_PAD;
        graphics.enableScissor(x0, tableTop + HEADER_HEIGHT, x1, tableBottomEdge() - 1);
        graphics.drawString(this.font, text, x0 - shift, textY, color, false);
        graphics.disableScissor();
    }

    /**
     * 往复曲线 0..1：一个来回 {@link #SCROLL_PING_PONG_MS} 毫秒，两端各停顿一下。
     * <p>用余弦而不是三角波，两端速度自然为 0，看起来像「推过去又拉回来」。
     */
    private static final long SCROLL_PING_PONG_MS = 4000L;

    private static float pingPong(long now) {
        double phase = (now % SCROLL_PING_PONG_MS) / (double) SCROLL_PING_PONG_MS;
        return (float) ((1 - Math.cos(phase * Math.PI * 2)) / 2);
    }

    /**
     * 表格<b>外面</b>、正下方两行灰色注解。
     *
     * <p>以前是压在表格左下角的内容之上：那会遮住最后几行，还要在算滚动上限时
     * 硬让出一块高度，滚到底时末行永远被衬底压住一条边。现在挪到表格外侧，
     * 表格自己的可视区完全交给内容，不必再让任何高度。
     *
     * <p>宽度不够时按 {@link #wrapText} 的规则自动换行，不再截断成省略号——
     * 「注2」里有汇率换算、格式说明这些玩家真会去读的信息，截掉就白写了。
     */
    private void drawNotes(GuiGraphics graphics) {
        if (notesWidth <= 0) return;
        int y = tableBottomEdge() + NOTE_TOP_GAP;
        for (String note : notes()) {
            for (String line : wrapText(this.font, note, notesWidth)) {
                graphics.drawString(this.font, Component.literal(line), left + NOTE_INSET, y,
                        COLOR_NOTE, false);
                y += this.font.lineHeight + NOTE_LINE_GAP;
            }
        }
    }

    /**
     * 自定义输入框：盖在「自定义」那一行的右四列上。
     * <p>它是个真控件（要打字），位置随滚动走，所以每帧重算 Y。
     */
    private void drawCustomBoxOverlay(GuiGraphics graphics, int mouseX, int mouseY) {
        if (customBox == null) return;
        int rowIndex = totalRowCount() - 1;
        int y = bodyTop() + rowTopInContent(rowIndex) - scroll;

        int x0 = columnLeft(1);
        int x1 = contentRight() - 2;
        int width = Math.max(40, x1 - x0);
        // 只在落在可视区里时才摆出来；滚出去时挪到表格外并禁用，免得变成看不见还能聚焦的幽灵
        boolean visible = y >= bodyTop() && y + ROW_HEIGHT <= tableBottomEdge();
        customBox.setX(x0);
        customBox.setY(visible ? y : tableBottomEdge() + 200);
        customBox.setWidth(width);
        customBox.setVisible(visible);
        // editable 只管「能不能打字」，它不挡点击——所以下面 mouseClicked 里
        // 还得先判一次命中，否则玩家点进输入框时会先被当成「选中自定义行」，
        // 焦点被抢走、光标落不到想点的位置上
        if (!visible && customBox.isFocused()) {
            customBox.setFocused(false);
        }
        if (!visible) return;

        // 输入框自身与边框都不在这里画：
        // 位置与可见性已在上面设好，输入框由 super.render() 统一绘制。
        // 这里只画提示——但提示<b>也不能在这里画</b>：本方法在 super.render()
        // 之前运行，文字会被输入框的黑底盖住。由 GuideScreen 在 super.render()
        // 之后调 drawInputHints()。见那个方法的说明。
        graphics.enableScissor(x0, bodyTop(), contentRight(), tableBottomEdge() - 1);
        graphics.renderOutline(x0 - 1, y, width + 2, ROW_HEIGHT,
                customSelected ? COLOR_INPUT_BORDER : 0xFF555555);
        graphics.disableScissor();
    }

    /** 悬停提示：价格明细、常见名称全称、能力说明。 */
    private void drawTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (mouseY < bodyTop() || mouseY >= tableBottomEdge()) return;
        if (mouseX < left + 1 || mouseX >= contentRight()) return;

        int rowIndex = (int) ((mouseY - bodyTop() + scroll) / ROW_HEIGHT);
        int firstModelRow = 1;
        int lastModelRow = totalRowCount() - 2;
        if (rowIndex < firstModelRow || rowIndex > lastModelRow) return;

        ModelRow.Row row = viewRows.get(rowIndex - firstModelRow);
        int column = columnAt(mouseX);
        if (column < 0) return;

        List<Component> lines = tooltipFor(row, column);
        if (lines.isEmpty()) return;
        graphics.renderTooltip(this.font, lines, java.util.Optional.empty(), mouseX, mouseY);
    }

    /** 鼠标落在第几列；不在任何列里时返回 {@code -1}。 */
    private int columnAt(int mouseX) {
        for (int c = 0; c < COLUMNS.length; c++) {
            if (mouseX >= columnLeft(c) && mouseX < columnRight(c)) return c;
        }
        return -1;
    }

    /**
     * 某一格该出什么提示。
     * <p>价格那格按需求给三行明细；分时计费再补一行说明是哪一档。
     */
    private static List<Component> tooltipFor(ModelRow.Row row, int column) {
        List<Component> lines = new ArrayList<>();
        if (column == 4) {
            AiModelInfo.Price price = row.price();
            if (price == null) {
                lines.add(Lang.mutable("model.price.unknown").withStyle(ChatFormatting.GRAY));
                return lines;
            }
            // 免费模型不必逐项列 0：那三行读起来像「数据缺失」
            if (price.isFree()) {
                lines.add(Lang.mutable("model.price.free").withStyle(ChatFormatting.WHITE));
                return lines;
            }
            lines.add(Component.literal(Lang.textOrArgs("model.price.input", value(price.input()), unit()))
                    .withStyle(ChatFormatting.WHITE));
            lines.add(Component.literal(Lang.textOrArgs("model.price.output", value(price.output()), unit()))
                    .withStyle(ChatFormatting.WHITE));
            if (price.cache() != null) {
                lines.add(Component.literal(Lang.textOrArgs("model.price.cache", value(price.cache()), unit()))
                        .withStyle(ChatFormatting.WHITE));
            }
            if (row.peak() != null && row.peak().price() != null) {
                lines.add(Component.literal(Lang.textOrArgs("model.price.offpeak", row.peak().price().compact(), unit()))
                        .withStyle(ChatFormatting.GRAY));
                if (row.peak().note() != null) {
                    lines.add(Component.literal(row.peak().note()).withStyle(ChatFormatting.GRAY));
                }
            }
            return lines;
        }

        if (column == 1 && row.common() != null) {
            String text = row.common();
            if (Minecraft.getInstance().font.width(text) > 0) {
                lines.add(Component.literal(text).withStyle(ChatFormatting.WHITE));
            }
            return lines;
        }

        if (column == 2 || column == 3) {
            ModelCatalog.Capability capability = column == 2 ? row.tool() : row.thinking();
            String what = column == 2 ? Lang.text("model.cap.tools").getString() : Lang.text("model.cap.think").getString();
            String value = switch (capability) {
                case SUPPORTED -> Lang.text("model.cap.supported").getString();
                case UNSUPPORTED -> Lang.text("model.cap.unsupported").getString();
                case UNKNOWN -> Lang.text("model.cap.unknown").getString();
            };
            lines.add(Component.literal(what + "：" + value).withStyle(TOOLTIP_GRAY_COLOR));
            return lines;
        }
        return lines;
    }

    private static final ChatFormatting TOOLTIP_GRAY_COLOR = ChatFormatting.GRAY;

    private static String value(Double v) {
        return v == null ? "?" : AiModelInfo.format(v);
    }

    /** 滚动条：内容装得下时不画。 */
    private void drawScrollBar(GuiGraphics graphics, int bottom) {
        if (maxScroll <= 0) return;
        int trackTop = bodyTop();
        int trackHeight = bottom - 1 - trackTop;
        int thumbHeight = scrollThumbHeight(trackHeight);
        int thumbY = trackTop + scrollThumbOffset(trackTop, trackHeight, thumbHeight);
        int trackX = scrollTrackX();
        graphics.fill(trackX, trackTop, trackX + SCROLL_WIDTH, bottom - 1, COLOR_SCROLL_TRACK);
        graphics.fill(trackX, thumbY, trackX + SCROLL_WIDTH, thumbY + thumbHeight, COLOR_SCROLL_THUMB);
    }

    /** 滚动条轨道的左边缘。 */
    private int scrollTrackX() {
        return right - SCROLL_WIDTH - 1;
    }

    /** 滑块高度，与 {@link #drawScrollBar} 的算法一致。 */
    private int scrollThumbHeight(int trackHeight) {
        return Math.max(16, trackHeight * effectiveBodyHeight() / Math.max(1, contentHeight()));
    }

    /** 滑块顶端相对轨道顶部的偏移。 */
    private int scrollThumbOffset(int trackTop, int trackHeight, int thumbHeight) {
        if (maxScroll <= 0) return 0;
        return (int) ((long) (trackHeight - thumbHeight) * scroll / maxScroll);
    }

    /** 鼠标是否落在滚动条轨道上（含滑块与空白处）。 */
    private boolean isScrollTrackHit(double mouseX, double mouseY) {
        if (maxScroll <= 0) return false;
        int trackX = scrollTrackX();
        return mouseX >= trackX && mouseX < trackX + SCROLL_WIDTH
                && mouseY >= bodyTop() && mouseY < tableBottomEdge() - 1;
    }

    /**
     * 按鼠标位置换算出滚动偏移（拖动滑块 / 点轨道空白处用）。
     * <p>拖动时不要求鼠标正好在滑块上，只要还在轨道里就跟手走——
     * 这与原版滚动条的手感一致：按下之后滑块黏在指针上。
     */
    private void scrollFromMouseY(double mouseY) {
        int trackTop = bodyTop();
        int trackHeight = tableBottomEdge() - 1 - trackTop;
        int thumbHeight = scrollThumbHeight(trackHeight);
        int travel = trackHeight - thumbHeight;
        if (travel <= 0) return;
        // 让滑块中心对齐指针
        double relative = mouseY - trackTop - thumbHeight / 2.0;
        double ratio = relative / travel;
        ratio = Math.max(0.0, Math.min(1.0, ratio));
        scroll = (int) Math.round(ratio * maxScrollNow());
    }

    // ================= 交互 =================

    /**
     * 处理一次左键点击。
     *
     * @return {@code true} 表示这一下点被表格吃掉了
     */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 && button != 1) return false;

        // 基础模式：只有两行预设可点
        if (!advancedMode && hasPresets()) {
            if (button != 0) return false;
            int row = presetRowAt(mouseX, mouseY);
            if (row < 0) return false;
            selectPreset(presets.get(row).tier());
            Log.info("[ModelTable] PRESET_PICKED | TIER=" + presets.get(row).tier()
                    + " | MODEL=" + presets.get(row).id());
            return true;
        }

        // 没有清单时只有一个输入框，点击只认它
        if (noModelsMode()) {
            if (button != 0 || customBox == null) return false;
            if (!isCustomBoxHit(mouseX, mouseY)) return false;
            setFocusedCustom(true);
            return customBox.mouseClicked(mouseX, mouseY, button);
        }

        if (mouseX < left || mouseX >= right) return false;

        // 滚动条优先：它在最右侧一条窄带里，不该被当成「点了某一行」
        if (button == 0 && isScrollTrackHit(mouseX, mouseY)) {
            draggingScroll = true;
            scrollFromMouseY(mouseY);
            return true;
        }
        draggingScroll = false;

        // 表头：左键切排序；右键只对「价格」列有意义（换排序依据）
        if (mouseY >= tableTop && mouseY < bodyTop()) {
            int column = columnAt((int) mouseX);
            if (column < 0) return true;
            ModelRow.SortColumn target = COLUMNS[column];
            if (button == 1) {
                if (target == ModelRow.SortColumn.PRICE) {
                    sortSpec = sortSpec.cyclePriceField();
                    // 右键换依据时如果还没按价格排，顺手把它排上——
                    // 否则玩家点完看不出任何变化，会以为没生效
                    if (sortSpec.isDefault()) {
                        sortSpec = new ModelRow.SortSpec(ModelRow.SortColumn.PRICE,
                                ModelRow.Direction.ASC, ModelRow.SortSpec.defaults().priceField());
                    }
                    refreshView();
                }
                return true;
            }
            sortSpec = sortSpec.toggle(target);
            scroll = 0;
            refreshView();
            Log.debug("[ModelTable] SORT | COLUMN=" + target + " | SPEC=" + sortSpec);
            return true;
        }

        if (mouseY < bodyTop() || mouseY >= tableBottomEdge()) return false;

        int rowIndex = (int) ((mouseY - bodyTop() + scroll) / ROW_HEIGHT);
        if (rowIndex == 0) {
            // 「（请选择）」：清空选择
            selectedModel = null;
            customSelected = false;
            setFocusedCustom(false);
            return true;
        }
        if (rowIndex == totalRowCount() - 1) {
            // 先判「点在输入框上」：那时应该只是移动光标，不该把整行重新选一遍
            if (customSelected && isCustomBoxHit(mouseX, mouseY)) {
                // 必须在这里显式给焦点。
                // EditBox 的 mouseClicked 只管挪光标，<b>不会</b>把自己设为聚焦——
                // 在正常的控件树里这件事由 Screen 的 setFocused 完成，
                // 而这个输入框既不在 renderables 也不在 children 里（它是随滚动
                // 每帧被自绘并重摆位置的），整条点击链上没有任何一环会替它做。
                // 少了这一句，点击只挪一个看不见的光标，打字则完全没反应
                // （charTyped 只派发给持有焦点的控件）。
                setFocusedCustom(true);
                return customBox.mouseClicked(mouseX, mouseY, button);
            }
            selectCustom();
            // 点左列或右边的空白：把焦点交给输入框，玩家可以直接开始打字
            setFocusedCustom(true);
            return customBox != null && customBox.mouseClicked(
                    customBox.getX() + 2, customBox.getY() + customBox.getHeight() / 2, button);
        }
        if (rowIndex > viewRows.size()) return true;

        ModelRow.Row row = viewRows.get(rowIndex - 1);
        if (button == 0) {
            selectModel(row.id());
            Log.debug("[ModelTable] MODEL_PICKED | ID=" + row.id());
        }
        return true;
    }

    /** 滚轮：一次滚一行。 */
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (mouseX < left || mouseX >= right) return false;
        // 基础模式与「没有清单」都没有可滚的内容
        if (!advancedMode && hasPresets()) return false;
        if (noModelsMode()) return false;
        if (mouseY < tableTop || mouseY >= tableBottomEdge()) return false;
        if (maxScrollNow() <= 0) return false;
        int before = scroll;
        scroll = Math.max(0, Math.min(maxScrollNow(),
                scroll - (int) Math.round(delta) * ROW_HEIGHT));
        return scroll != before;
    }

    /**
     * 拖动滚动条。
     * <p>只有按下时确实落在轨道上才生效（{@link #draggingScroll}），
     * 否则从表头按下再划到右边也会莫名其妙地滚动。
     */
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!draggingScroll || button != 0) return false;
        scrollFromMouseY(mouseY);
        return true;
    }

    /** 松开：结束拖动。 */
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && draggingScroll) {
            draggingScroll = false;
            return true;
        }
        return false;
    }

    /** 是否正在拖滚动条（屏幕那边据此避免把拖动也算成点击）。 */
    public boolean isDraggingScroll() {
        return draggingScroll;
    }

    /** 点击是否落在任一面板区域上（用于把焦点从输入框上摘下来）。 */
    public boolean contains(double mouseX, double mouseY) {
        return mouseX >= left && mouseX < right && mouseY >= tableTop && mouseY < tableBottomEdge();
    }

    /**
     * 点击是否落在自定义输入框本身（不是它所在的那一行）上。
     * <p>屏幕那边<b>不再</b>用它判「要不要收焦点」了：点「自定义」那一行的
     * 左列时焦点也已经交给输入框，但这里判不到。现在屏幕只看
     * {@link #isCustomFocused()}。这个方法留给「点在输入框本体上」的其它判断用。
     */
    public boolean isCustomBoxHit(double mouseX, double mouseY) {
        if (customBox == null || !customBox.visible) return false;
        return mouseX >= customBox.getX()
                && mouseX < customBox.getX() + customBox.getWidth()
                && mouseY >= customBox.getY()
                && mouseY < customBox.getY() + customBox.getHeight();
    }

    // ================= 内部控件 =================

    /**
     * 搜索按钮。
     * <p>只是为了让「🔍」有个能点、能出 tooltip 的落点；
     * 文字用字体里的符号，不依赖彩色 emoji 字体。
     */
    private static final class SearchButton extends net.minecraft.client.gui.components.Button {

        SearchButton(int x, int y, int width, int height, Component message, OnPress onPress) {
            super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        }
    }

    /**
     * 自定义模型名的输入框。
     * <p>原版 {@link EditBox} 的白框压在表格里会显得很跳，这里自己描一圈暗绿边框，
     * 与「自定义」行的选中色呼应。
     */
    private static final class CustomModelEditBox extends EditBox {

        CustomModelEditBox(Font font, int x, int y, int width, int height, Component message) {
            super(font, x, y, width, height, message);
        }

        /**
         * 框里是空的、并且<b>可见</b>时才显示提示。
         * <p>{@code visible} 这一条不能少：从高级模式切回基础模式时，
         * {@code tickWidgets} 会把输入框的 {@code visible} 置 false
         * （它挂在屏幕 children 里，屏幕不会再画它），
         * 而提示是本类在 {@code super.render()} 之后自己补画的，
         * 不受 {@code visible} 约束——少了这个判断，
         * 关掉高级模式后那行灰字会孤零零留在表格位置上。
         */
        boolean needsHint() {
            return getValue().isEmpty() && visible;
        }

        /**
         * 在控件<b>外部</b>补画那行提示。
         * <p>不能写在 {@link #renderWidget} 里：1.20.1 的 {@code GuiGraphics.drawString}
         * 末尾会调 {@code flushIfUnmanaged()}，在控件绘制中途调用会把之前排队的绘制
         * <b>提前提交</b>，导致本页其余文字落到错的图层。
         * 由 {@link #drawCustomBoxOverlay} 在渲染完输入框之后补。
         */
        void drawHint(GuiGraphics graphics) {
            if (!needsHint()) return;
            graphics.drawString(Minecraft.getInstance().font,
                    GuideTexts.customHint().copy().withStyle(ChatFormatting.ITALIC),
                    getX() + 4, getY() + (getHeight() - 8) / 2, 0xFF777777, false);
        }
    }

    /**
     * 搜索框，自带一行「搜索模型……」提示。
     *
     * <h3>为什么不靠原版 {@code EditBox} 的 {@code setHint}</h3>
     * 原版只在<b>未聚焦且为空</b>时画 hint。看上去刚好覆盖「刚进这一页」的状态，
     * 实践中却看不到——因为屏幕一刷新、控件重建，这一帧可能还没走到那一支，
     * 而且聚焦后再失焦也不会重画。
     * <p>所以和 {@link CustomModelEditBox} 一样自己控制绘制时机：
     * <b>只要框是空的就画</b>，不管聚没聚焦。
     * 玩家正在打字时框里已经有内容，提示自然不出现；
     * 清空之后又会出现，正好告诉他还剩一个空框。
     *
     * <h3>为什么不写在 renderWidget 里</h3>
     * 1.20.1 的 {@code GuiGraphics.drawString} 末尾会调 {@code flushIfUnmanaged()}，
     * 在控件绘制中途调用会把之前排队的绘制提前提交，导致本页其余文字落到错的图层。
     */
    private static final class SearchEditBox extends EditBox {


        SearchEditBox(Font font, int x, int y, int width, int height, Component message) {
            super(font, x, y, width, height, message);
        }

        /** 框里是空的就该显示提示——与是否聚焦无关。 */
        boolean needsHint() {
            return getValue().isEmpty() && visible;
        }

        /** 在控件<b>外部</b>补画那行提示。 */
        void drawHint(GuiGraphics graphics) {
            if (!needsHint()) return;
            graphics.drawString(Minecraft.getInstance().font,
                    GuideTexts.searchHint().copy().withStyle(ChatFormatting.ITALIC),
                    getX() + 4, getY() + (getHeight() - 8) / 2, 0xFF777777, false);
        }
    }
}
