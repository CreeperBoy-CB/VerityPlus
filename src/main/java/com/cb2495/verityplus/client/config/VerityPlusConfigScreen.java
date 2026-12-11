package com.cb2495.verityplus.client.config;

import com.cb2495.verityplus.client.ModpackHelperBridge;
import com.cb2495.verityplus.client.VerityMemoryManager;
import com.cb2495.verityplus.config.ModConfig;
import com.cb2495.verityplus.config.ProxyConfig;
import com.cb2495.verityplus.screen.GuideScreen;
import com.cb2495.verityplus.util.Log;

import dev.isxander.yacl3.api.ButtonOption;
import dev.isxander.yacl3.api.ConfigCategory;
import dev.isxander.yacl3.api.LabelOption;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionDescription;
import dev.isxander.yacl3.api.YetAnotherConfigLib;
import dev.isxander.yacl3.api.controller.EnumControllerBuilder;
import dev.isxander.yacl3.api.controller.IntegerFieldControllerBuilder;
import dev.isxander.yacl3.api.controller.StringControllerBuilder;
import dev.isxander.yacl3.api.controller.TickBoxControllerBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * VerityPlus 自己的配置界面（YACL）。
 *
 * <h3>与 {@link VerityConfigScreenFactory} 的区别</h3>
 * 那个界面配置的是 <b>Verity 的</b> {@code ForgeConfigSpec}，选项全部来自
 * {@code varmite.verity.VerityConfig}；这个界面配置的是<b>本模组自己的</b>
 * {@code config/verityplus-common.toml}，由 {@link ModConfig} 读写。
 * 两者不共用一份存储，也不互相覆盖。
 *
 * <h3>为什么用 YACL 而不是自绘</h3>
 * Verity 的配置界面就是 YACL 渲染的，本模组的入口又挂在它里面，
 * 玩家从那边点进来时控件外观应当保持一致——自绘一套会显得像另一个软件的界面。
 *
 * <h3>入口</h3>
 * 由 {@link VerityConfigScreenFactory} 在「常规」页末尾放一个按钮打开，
 * 见 {@code VerityConfigScreenFactory#general}。
 *
 * <h3>保存时机</h3>
 * <b>不</b>像 Verity 那边那样攒到「完成」再一次写盘：本模组的配置项很少，
 * 而且每项都立刻影响行为（翻译开关、赞助行、代理），攒着改反而让人不确定
 * 现在生效的是哪一份。所以每个选项的绑定直接写 {@link ModConfig}。
 */
public final class VerityPlusConfigScreen {

    private VerityPlusConfigScreen() {}

    /** 界面标题。 */
    private static final String TITLE = "VerityPlus 配置";

    /**
     * 构建界面。
     *
     * @param previous 关闭后回到的地方
     * @return 界面；构建失败时为 {@code null}
     */
    public static Screen create(Screen previous) {
        try {
            YetAnotherConfigLib.Builder builder = YetAnotherConfigLib.createBuilder()
                    .title(Component.literal(TITLE))
                    .category(general())
                    .category(ai())
                    .category(experience())
                    .category(advanced());
            // 刻意不调用 .save(...)：每一项都用 .instant(true) 即时写进 ModConfig，
            // 它再交给 ConfigIO 在后台线程落盘，不存在「攒着等点完成」的待生效改动。
            // YACL 的 Builder 自带一个空的 saveFunction 默认值，省略是安全的；
            // 点「完成」只会走它自己的 finish，不会覆盖掉已经写下去的值。
            return builder.build().generateScreen(previous);
        } catch (RuntimeException | LinkageError e) {
            Log.error("构建 VerityPlus 配置界面失败: " + e);
            return null;
        }
    }

    // ============================================================
    // 常规
    // ============================================================

    /**
     * 常规：日常会调整的开关。
     * <p>原来这里的两个 AI 相关开关单独占一页（「AI 增强」），但它们实际上是
     * 玩家最常动的两个开关，和一页一个「显示赞助入口」混不出主次，
     * 所以并到常规来。那一页暂时空着，留给以后的新选项。
     */
    private static ConfigCategory general() {
        ConfigCategory.Builder category = ConfigCategory.createBuilder()
                .name(Component.literal("常规"));

        category.option(Option.<Boolean>createBuilder()
                .name(Component.literal("显示赞助入口"))
                .description(OptionDescription.of(Component.literal(
                        "在配置引导最后一页显示「赞助作者」那一行。\n"
                                + "关掉之后那一行连同它的点击区域一起消失，"
                                + "Github 仓库那一行不受影响。")))
                .binding(ModConfig.Defaults.SHOW_SPONSOR,
                        ModConfig::isShowSponsor,
                        ModConfig::setShowSponsor)
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Boolean>createBuilder()
                .name(Component.literal("DeepSeek 峰谷时段提示"))
                .description(OptionDescription.of(Component.literal(
                        "在 DeepSeek 的错峰优惠时段开始时，在聊天栏提示一次。\n"
                                + "与指令 /vc dshint 是同一个开关。")))
                .binding(ModConfig.Defaults.SHOW_DEEPSEEK_HINT,
                        ModConfig::isShowDeepSeekHint,
                        value -> {
                            ModConfig.setShowDeepSeekHint(value);
                            // 那边为了避免每次 tick 读盘，自己缓存了开关状态，
                            // 改完必须通知它重读，否则要下次进游戏才生效
                            ModpackHelperBridge.refreshDeepSeekToggle();
                        })
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Boolean>createBuilder()
                .name(Component.literal("聊天栏中文翻译"))
                .description(OptionDescription.of(Component.literal(
                        "把 Verity 发到聊天栏的固定语句换成中文。\n\n"
                                + "只认词表里有的整句（含「Karma updated to 12.」这类"
                                + "固定前缀 + 数值），AI 自己生成的回答不会被替换。\n"
                                + "关掉后聊天栏回到 Verity 原文，界面上的中文不受影响。")))
                .binding(ModConfig.Defaults.TRANSLATE_CHAT,
                        ModConfig::isTranslateChat,
                        ModConfig::setTranslateChat)
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Boolean>createBuilder()
                .name(Component.literal("报错分析与提示"))
                .description(OptionDescription.of(Component.literal(
                        "Verity 报错时，本模组替你分析原因，并在聊天栏给出下一步该怎么做。\n\n"
                                + "认得的情况：API Key 无效、余额不足、智谱限速或需付费、"
                                + "聊天记忆文件损坏、网络连不上。\n"
                                + "认不出来的错误会提示去哪里反馈。\n\n"
                                + "关掉之后 Verity 的原始报错照常显示，"
                                + "本模组一句都不加——包括下面那条反馈入口。\n"
                                + "改完立刻生效。")))
                .binding(ModConfig.Defaults.ANALYZE_ERRORS,
                        ModConfig::isAnalyzeErrors,
                        ModConfig::setAnalyzeErrors)
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Boolean>createBuilder()
                .name(Component.literal("报错后提示反馈入口"))
                .description(OptionDescription.of(Component.literal(
                        "Verity 报错之后，在聊天栏补一句该去哪反馈。\n\n"
                                + "装了 Modpack Helper 时会先建议去 QQ 交流群，"
                                + "再给作者仓库的 issue 入口；没装就只给 issue 入口。\n"
                                + "连续报错时 30 秒内只提示一次，免得刷屏。\n\n"
                                + "上面的「报错分析与提示」关掉时，这一条也不会出现。")))
                .binding(ModConfig.Defaults.SHOW_FEEDBACK_REMINDER,
                        ModConfig::isShowFeedbackReminder,
                        ModConfig::setShowFeedbackReminder)
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        return category.build();
    }

    // ============================================================
    // 高级
    // ============================================================

    /**
     * 高级：网络代理。
     * <p>代理单独一页而不是留在常规里：它只在网络环境特殊时才需要动，
     * 填错了反而会让所有检测请求都连不上，和「显示赞助入口」那种随手开关
     * 不该混在一页里。
     * <p>这里放的是四个基础项，不是 {@code ProxyPanel} 那套带探活的折叠面板——
     * 那个面板是引导流程第二步的专用控件，塞进 YACL 的选项列表会与其滚动、
     * 布局互相打架。这里改完直接生效，探活仍然留在引导流程里做。
     */
    private static ConfigCategory advanced() {
        ConfigCategory.Builder category = ConfigCategory.createBuilder()
                .name(Component.literal("高级"));

        category.option(Option.<Boolean>createBuilder()
                .name(Component.literal("启用代理"))
                .description(OptionDescription.of(Component.literal(
                        "让本模组自己发出的检测请求走代理。\n\n"
                                + "只影响：引导里第 1 步的 Endpoint 探活、第 2 步的 API Key 校验、"
                                + "第 3 步的模型清单刷新。\n"
                                + "不影响 Verity 本体——它跟 AI 通信走的是它自己的客户端。")))
                .binding(ProxyConfig.Settings.disabled().enabled(),
                        () -> ModConfig.proxy().enabled(),
                        value -> setProxy(value, ModConfig.proxy().type(),
                                ModConfig.proxy().host(), ModConfig.proxy().port()))
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<ProxyConfig.Type>createBuilder()
                .name(Component.literal("代理协议"))
                .description(OptionDescription.of(Component.literal(
                        "HTTP/HTTPS：CONNECT 隧道，绝大多数代理软件都支持。\n"
                                + "SOCKS5：JDK 内置支持。")))
                .binding(ProxyConfig.Settings.disabled().type(),
                        () -> ModConfig.proxy().type(),
                        value -> setProxy(ModConfig.proxy().enabled(), value,
                                ModConfig.proxy().host(), ModConfig.proxy().port()))
                .controller(opt -> EnumControllerBuilder.create(opt)
                        .enumClass(ProxyConfig.Type.class)
                        .valueFormatter(value -> Component.literal(value.label())))
                .instant(true)
                .build());

        category.option(Option.<String>createBuilder()
                .name(Component.literal("代理地址"))
                .description(OptionDescription.of(Component.literal("例如 127.0.0.1。")))
                .binding(ProxyConfig.Settings.disabled().host(),
                        () -> ModConfig.proxy().host(),
                        value -> setProxy(ModConfig.proxy().enabled(), ModConfig.proxy().type(),
                                value, ModConfig.proxy().port()))
                .controller(StringControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Integer>createBuilder()
                .name(Component.literal("代理端口"))
                .description(OptionDescription.of(Component.literal("1-65535。")))
                .binding(ProxyConfig.Settings.disabled().port(),
                        () -> ModConfig.proxy().port(),
                        value -> setProxy(ModConfig.proxy().enabled(), ModConfig.proxy().type(),
                                ModConfig.proxy().host(), value))
                .controller(opt -> IntegerFieldControllerBuilder.create(opt)
                        .min(0)
                        .max(65535)
                        // 默认的 formatter 是 String.format("%,d", …)，
                        // 会按当前区域插入分组符（7890 → 7,890）。端口是一串
                        // 不该分组的数字，四位以上出现逗号既难看也让人以为能填进去。
                        // 这个 formatter 只用于显示：输入的解析走 NumberFieldController
                        // 自己那个静态 NumberFormat，与此无关，所以改它不影响取值。
                        .formatValue(value -> Component.literal(String.valueOf(value))))
                .instant(true)
                .build());

        return category.build();
    }

    /**
     * 把四个代理值拼成一份设置写下去。
     * <p>必须四合一写入：{@link ModConfig#setProxy} 收的是一整个
     * {@link ProxyConfig.Settings}，逐项写会互相覆盖——
     * 每个 setter 都是「拿当前值拷贝一份、改一个字段、整体替换」，
     * 但界面里同时编辑的四个控件读到的可能是不同时刻的快照。
     * <p>只走 {@link ProxyConfig#set} + {@link ProxyConfig#save()} 这一条路，
     * 不再另外调 {@link ModConfig#setProxy}：{@code save()} 内部就是
     * {@code ModConfig.setProxy(current)}，两条都写会让同一个值落两次盘。
     */
    private static void setProxy(boolean enabled, ProxyConfig.Type type, String host, int port) {
        ProxyConfig.Settings settings = new ProxyConfig.Settings(
                enabled,
                type == null ? ProxyConfig.Type.HTTP : type,
                host == null ? "" : host.trim(),
                port);
        // 内存里那份是网络层真正读的（ProxyConfig.current），必须一起更新，
        // 否则界面改了、这次游戏里却还在用启动时读到的那一份
        ProxyConfig.set(settings);
        ProxyConfig.save();
    }

    // ============================================================
    // AI 增强
    // ============================================================

    /**
     * AI 增强：会改变「模型收到什么」的选项。
     * <p>原来的两个开关（DeepSeek 峰谷提示、聊天栏中文翻译）已并入「常规」，
     * 那两项只影响本模组自己的提示与显示；这一页放的是真正动到 AI 行为的东西，
     * 出问题时排查方向不一样，所以分开放。
     */
    private static ConfigCategory ai() {
        ConfigCategory.Builder category = ConfigCategory.createBuilder()
                .name(Component.literal("AI 增强"));

        category.option(Option.<Boolean>createBuilder()
                .name(Component.literal("提示词优化"))
                .description(OptionDescription.of(Component.literal(
                        "用本模组自带的中文优化提示词替换 Verity 的原版提示词。\n\n"
                                + "开着时：Verity 收到的指令由 verity.md 改写，"
                                + "但玩家名字、好感度、世界状态、长期记忆等实时数据仍然照常用它自己的。\n"
                                + "关着时：Verity 完全用它原版的提示词，本模组不插手。\n\n"
                                + "关掉之后「聊天栏显示中文、语音只念英文」会跟着失效——"
                                + "那依赖提示词里约定的双语格式。\n"
                                + "改完立刻生效，不用重开游戏。")))
                .binding(ModConfig.Defaults.PROMPT_ENHANCED,
                        ModConfig::isPromptEnhanced,
                        ModConfig::setPromptEnhanced)
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Boolean>createBuilder()
                .name(Component.literal("精简双语聊天记忆"))
                .description(OptionDescription.of(Component.literal(
                        "把 Verity 写进记忆的双语回复（中文 ||| English）压成只留英文段。\n\n"
                                + "Verity 每轮都会把整段聊天记忆重新发给模型，"
                                + "双语回复等于同一句话占两次长度。"
                                + "压缩后省下的就是每轮都在重发的那些字符，聊得越久越明显。\n"
                                + "表情与声音标签会保留，工具调用不受影响。\n\n"
                                + "只影响之后写入的记忆，已经存下的不会变回去。\n"
                                + "关掉之后新记忆保持双语原文。")))
                .binding(ModConfig.Defaults.COMPACT_MEMORY,
                        ModConfig::isCompactMemory,
                        ModConfig::setCompactMemory)
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        return category.build();
    }

    // ============================================================
    // 增强功能
    // ============================================================

    /** 增强功能：一次性操作与工具入口，本身不产生配置值。 */
    private static ConfigCategory experience() {
        ConfigCategory.Builder category = ConfigCategory.createBuilder()
                .name(Component.literal("增强功能"));

        category.option(ButtonOption.createBuilder()
                .name(Component.literal("重新走一遍配置引导"))
                .text(Component.literal("打开"))
                .description(OptionDescription.of(Component.literal(
                        "重新走一遍首次启动的配置引导。\n"
                                + "适合忘了 API Key 在哪填、或想换个服务商时从零过一遍。\n"
                                + "做完后回到 Verity 的配置界面。")))
                .action((screen, option) -> GuideScreen.openFrom(screen,
                        () -> Minecraft.getInstance().setScreen(
                                VerityConfigScreenFactory.create(null))))
                .build());

        category.option(ButtonOption.createBuilder()
                .name(Component.literal("修复 Verity 聊天记忆"))
                .text(Component.literal("执行"))
                .description(OptionDescription.of(Component.literal(
                        "移除记忆文件里的空 AI 消息。\n"
                                + "Verity 偶尔会存下没有内容的消息，之后每次带上下文提问都会报错，"
                                + "修一下就好。\n与指令 /vc verity mfix 等价。")))
                .action((screen, option) -> {
                    VerityMemoryManager.fix();
                    // 执行结果由 VerityMemoryManager 自己发到聊天栏；
                    // 界面保持打开，方便连着做下一步
                })
                .build());

        category.option(ButtonOption.createBuilder()
                .name(Component.literal("删除 Verity 聊天记忆"))
                .text(Component.literal("执行"))
                .description(OptionDescription.of(Component.literal(
                        "删掉记忆文件，让 Verity 下次从头生成。\n"
                                + "不可撤销：删掉之后它会忘记之前聊过的内容。\n"
                                + "与指令 /vc verity mdel 等价。")))
                .action((screen, option) -> {
                    VerityMemoryManager.delete();
                })
                .build());

        return category.build();
    }
}
