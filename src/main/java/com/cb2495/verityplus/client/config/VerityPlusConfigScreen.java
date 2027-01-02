package com.cb2495.verityplus.client.config;

import com.cb2495.verityplus.client.ModpackHelperBridge;
import com.cb2495.verityplus.client.VerityMemoryManager;
import com.cb2495.verityplus.config.ModConfig;
import com.cb2495.verityplus.config.ProxyConfig;
import com.cb2495.verityplus.screen.GuideScreen;
import com.cb2495.verityplus.util.Lang;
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

    /** 界面标题的翻译键。 */
    private static final String TITLE_KEY = "plus.config.title";

    /**
     * 构建界面。
     *
     * @param previous 关闭后回到的地方
     * @return 界面；构建失败时为 {@code null}
     */
    public static Screen create(Screen previous) {
        try {
            YetAnotherConfigLib.Builder builder = YetAnotherConfigLib.createBuilder()
                    .title(Lang.text(TITLE_KEY))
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
                .name(Lang.text("plus.tab.general"));

        category.option(Option.<Boolean>createBuilder()
                .name(Lang.text("plus.option.show_sponsor.label"))
                .description(OptionDescription.of(Lang.text("plus.option.show_sponsor.desc")))
                .binding(ModConfig.Defaults.SHOW_SPONSOR,
                        ModConfig::isShowSponsor,
                        ModConfig::setShowSponsor)
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Boolean>createBuilder()
                .name(Lang.text("plus.option.dsh_hint.label"))
                .description(OptionDescription.of(Lang.text("plus.option.dsh_hint.desc")))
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
                .name(Lang.text("plus.option.translate_chat.label"))
                .description(OptionDescription.of(Lang.text("plus.option.translate_chat.desc")))
                .binding(ModConfig.Defaults.TRANSLATE_CHAT,
                        ModConfig::isTranslateChat,
                        ModConfig::setTranslateChat)
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Boolean>createBuilder()
                .name(Lang.text("plus.option.analyze_errors.label"))
                .description(OptionDescription.of(Lang.text("plus.option.analyze_errors.desc")))
                .binding(ModConfig.Defaults.ANALYZE_ERRORS,
                        ModConfig::isAnalyzeErrors,
                        ModConfig::setAnalyzeErrors)
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Boolean>createBuilder()
                .name(Lang.text("plus.option.feedback_reminder.label"))
                .description(OptionDescription.of(Lang.text("plus.option.feedback_reminder.desc")))
                .binding(ModConfig.Defaults.SHOW_FEEDBACK_REMINDER,
                        ModConfig::isShowFeedbackReminder,
                        ModConfig::setShowFeedbackReminder)
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Boolean>createBuilder()
                .name(Lang.text("plus.option.intro_optimize.label"))
                .description(OptionDescription.of(Lang.text("plus.option.intro_optimize.desc")))
                .binding(ModConfig.Defaults.INTRO_OPTIMIZE,
                        ModConfig::isIntroOptimize,
                        ModConfig::setIntroOptimize)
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
                .name(Lang.text("plus.tab.advanced"));

        category.option(Option.<Boolean>createBuilder()
                .name(Lang.text("plus.option.proxy_enabled.label"))
                .description(OptionDescription.of(Lang.text("plus.option.proxy_enabled.desc")))
                .binding(ProxyConfig.Settings.disabled().enabled(),
                        () -> ModConfig.proxy().enabled(),
                        value -> setProxy(value, ModConfig.proxy().type(),
                                ModConfig.proxy().host(), ModConfig.proxy().port()))
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<ProxyConfig.Type>createBuilder()
                .name(Lang.text("plus.option.proxy_type.label"))
                .description(OptionDescription.of(Lang.text("plus.option.proxy_type.desc")))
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
                .name(Lang.text("plus.option.proxy_host.label"))
                .description(OptionDescription.of(Lang.text("plus.option.proxy_host.desc")))
                .binding(ProxyConfig.Settings.disabled().host(),
                        () -> ModConfig.proxy().host(),
                        value -> setProxy(ModConfig.proxy().enabled(), ModConfig.proxy().type(),
                                value, ModConfig.proxy().port()))
                .controller(StringControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Integer>createBuilder()
                .name(Lang.text("plus.option.proxy_port.label"))
                .description(OptionDescription.of(Lang.text("plus.option.proxy_port.desc")))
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
                .name(Lang.text("plus.tab.ai"));

        category.option(Option.<Boolean>createBuilder()
                .name(Lang.text("plus.option.prompt.label"))
                .description(OptionDescription.of(Lang.text("plus.option.prompt.desc")))
                .binding(ModConfig.Defaults.PROMPT_ENHANCED,
                        ModConfig::isPromptEnhanced,
                        ModConfig::setPromptEnhanced)
                .controller(TickBoxControllerBuilder::create)
                .instant(true)
                .build());

        category.option(Option.<Boolean>createBuilder()
                .name(Lang.text("plus.option.memory.label"))
                .description(OptionDescription.of(Lang.text("plus.option.memory.desc")))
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
                .name(Lang.text("plus.tab.enhance"));

        category.option(ButtonOption.createBuilder()
                .name(Lang.text("plus.entry.guide.label"))
                .text(Lang.text("plus.action.open"))
                .description(OptionDescription.of(Lang.text("plus.entry.guide.desc")))
                .action((screen, option) -> GuideScreen.openFrom(screen,
                        () -> Minecraft.getInstance().setScreen(
                                VerityConfigScreenFactory.create(null))))
                .build());

        category.option(ButtonOption.createBuilder()
                .name(Lang.text("plus.entry.memory_fix.label"))
                .text(Lang.text("plus.action.run"))
                .description(OptionDescription.of(Lang.text("plus.entry.memory_fix.desc")))
                .action((screen, option) -> {
                    VerityMemoryManager.fix();
                    // 执行结果由 VerityMemoryManager 自己发到聊天栏；
                    // 界面保持打开，方便连着做下一步
                })
                .build());

        category.option(ButtonOption.createBuilder()
                .name(Lang.text("plus.entry.memory_delete.label"))
                .text(Lang.text("plus.action.run"))
                .description(OptionDescription.of(Lang.text("plus.entry.memory_delete.desc")))
                .action((screen, option) -> {
                    VerityMemoryManager.delete();
                })
                .build());

        return category.build();
    }
}
