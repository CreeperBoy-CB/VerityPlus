package com.cb2495.verityplus.client.config;

import com.cb2495.verityplus.client.OriginalConfigBackHook;
import com.cb2495.verityplus.client.ollama.OllamaSetupScreenZh;
import com.cb2495.verityplus.config.VeritySpec;
import com.cb2495.verityplus.screen.GuideScreen;
import com.cb2495.verityplus.util.Lang;
import com.cb2495.verityplus.util.Log;

import dev.isxander.yacl3.api.ButtonOption;
import dev.isxander.yacl3.api.ConfigCategory;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionDescription;
import dev.isxander.yacl3.api.OptionEventListener;
import dev.isxander.yacl3.api.YetAnotherConfigLib;
import dev.isxander.yacl3.api.controller.ControllerBuilder;
import dev.isxander.yacl3.api.controller.DropdownStringControllerBuilder;
import dev.isxander.yacl3.api.controller.EnumControllerBuilder;
import dev.isxander.yacl3.api.controller.IntegerFieldControllerBuilder;
import dev.isxander.yacl3.api.controller.IntegerSliderControllerBuilder;
import dev.isxander.yacl3.api.controller.StringControllerBuilder;
import dev.isxander.yacl3.api.controller.TickBoxControllerBuilder;
import dev.isxander.yacl3.gui.YACLScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;
import net.minecraftforge.common.ForgeConfigSpec;

import varmite.verity.client.VerityPreviewTexture;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * 用中文重建 Verity 的配置界面，交给 YACL 渲染。
 * <p><b>结构严格照 Verity 原界面：</b>六个标签页
 * （常规 / AI 设置 / 语音设置 / 语音识别 / 个性化 / 高级），每个标签页里的选项、
 * 顺序、控件类型都与 {@code VerityConfigUI} 一致。译文取自
 * {@code hardcode_ts.txt} 中 {@code VerityConfigUI.java} 那段对照表，不自行改写。
 * <p><b>为什么仍然用 YACL：</b>之前卡住的从来不是 YACL 本身，而是 Verity 把一串
 * 写死的英文字符串直接交给了它，界面建好之后文字已经复制进控件，事后替换
 * {@code config} 对象不会再被读取。这里反过来——文字从一开始就是中文。
 * <p><b>配置项仍然来自 Verity 自己的 {@code ForgeConfigSpec}：</b>读写、默认值、
 * 取值范围都由它负责，本模组不解析 toml，也不自己存一份配置。
 * <p>Verity 没装时 {@link #create(Screen)} 返回 {@code null}，调用方退回原界面。
 */
public final class VerityConfigScreenFactory {

    private VerityConfigScreenFactory() {}

    // ============================================================
    // 构建
    // ============================================================

    /**
     * 构建中文配置界面。
     *
     * @param previous 关闭界面后回到的地方
     * @return 界面；Verity 未安装（取不到 {@code SPEC}）时为 {@code null}
     */
    public static Screen create(Screen previous) {
        return create(previous, null);
    }

    /**
     * 构建中文配置界面，并尽量停在指定的标签页。
     * <p>重建界面后 YACL 总是回到第一个标签页，所以把原来那一页的标题传进来，
     * 建好后自动切回去。
     *
     * @param previous 关闭界面后回到的地方
     * @param keepTab  想停留的标签页标题；{@code null} 表示用默认的第一页
     * @return 界面；Verity 未安装（取不到 {@code SPEC}）时为 {@code null}
     */
    public static Screen create(Screen previous, String keepTab) {
        ForgeConfigSpec spec = VeritySpec.spec();
        if (spec == null) return null;
        try {
            YetAnotherConfigLib.Builder builder = YetAnotherConfigLib.createBuilder()
                    .title(Lang.text("config.title"))
                    .category(general(spec))
                    .category(ai(previous))
                    .category(voice())
                    .category(speech())
                    .category(personalisation())
                    .category(advanced(previous));
            // 点「完成」时由 YACL 调用：写盘后 Verity 自己会重载配置，无需重启
            builder.save(() -> VeritySpec.save(spec));
            if (keepTab != null) {
                builder.screenInit(screen -> selectTab(screen, keepTab));
            }
            return builder.build().generateScreen(previous);
        } catch (RuntimeException | LinkageError e) {
            Log.error("构建中文配置界面失败，退回 Verity 原界面: " + e);
            return null;
        }
    }

    // ============================================================
    // 标签页保持
    // ============================================================

    /**
     * 读当前所在的标签页标题；读不到时返回 {@code null}。
     * <p>{@code TabManager#getCurrentTab()} 返回的是 {@code CategoryTab}，
     * 它的 {@code getTabTitle()} 就是分组名（「常规」「AI 设置」……）。
     * <p>注意这里用的是 official 方法名，不是生产 jar 里看到的
     * {@code m_267695_}、{@code m_267600_} 这类 SRG 名：依赖经过
     * {@code fg.deobf} 重映射，开发环境下只有 official 名存在。
     */
    static String currentTab(YACLScreen screen) {
        try {
            if (screen == null || screen.tabNavigationBar == null) return null;
            var tab = screen.tabNavigationBar.getTabManager().getCurrentTab();
            if (!(tab instanceof YACLScreen.CategoryTab categoryTab)) return null;
            return categoryTab.getTabTitle().getString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 切到指定标题的标签页。
     * <p>索引必须从 {@code getTabs()} 里查：YACL 的 {@code init()} 自己也是用
     * {@code getTabs().indexOf(currentTab)} 算的，两边用同一个顺序才对得上。
     * <p>这个回调在界面初始化阶段执行，导航栏可能还没建好，所以推迟到下一帧。
     */
    private static void selectTab(YACLScreen screen, String title) {
        Minecraft.getInstance().execute(() -> {
            try {
                if (screen.tabNavigationBar == null) return;
                var tabs = screen.tabNavigationBar.getTabs();
                for (int i = 0; i < tabs.size(); i++) {
                    if (tabs.get(i) instanceof YACLScreen.CategoryTab categoryTab
                            && title.equals(categoryTab.getTabTitle().getString())) {
                        screen.tabNavigationBar.selectTab(i, false);
                        return;
                    }
                }
            } catch (RuntimeException e) {
                Log.warn("切回标签页失败: " + e);
            }
        });
    }

    // ============================================================
    // 常规
    // ============================================================

    private static ConfigCategory general(ForgeConfigSpec spec) {
        ConfigCategory.Builder category = ConfigCategory.createBuilder().name(Lang.text("config.tab.general"));

        tickBox(category, "CAN_CRASH");
        tickBox(category, "PLAY_VIDEO");
        tickBox(category, "REQUIRE_VERITY");
        tickBox(category, "TRUE_DARKNESS");
        tickBox(category, "KILL_ENTITIES");
        tickBox(category, "KILL_WILDLIFE");
        tickBox(category, "KILL_VILLAGERS");
        tickBox(category, "IMMERSIVE_MODE");
        // 原文用输入框（1~100），不是滑块
        integerField(category, "DAY_COUNT", 1, 100);

        // Verity 以后新增的开关自动出现在这里，不会被漏掉
        for (Field field : VeritySpec.extraBooleans(spec, LISTED_BOOLEANS)) {
            tickBox(category, field.getName());
        }

        // VerityPlus 自己的配置入口。放在最后一行：上面都是 Verity 的选项，
        // 这一行属于本模组，混在中间会让人分不清它改的是谁的配置。
        category.option(ButtonOption.createBuilder()
                .name(Lang.text("config.entry.verityplus.label"))
                .text(Lang.text("config.action.open"))
                .description(OptionDescription.of(Lang.text("config.entry.verityplus.desc")))
                .action((screen, option) -> openVerityPlusConfig())
                .build());
        return category.build();
    }

    /**
     * 打开 VerityPlus 自己的配置界面。
     * <p>关掉之后要回到<b>Verity 的配置界面</b>：玩家是从「常规」页点进来的，
     * 关掉就掉回主菜单会让人以为走错了地方。
     * <p>但落点不能直接用当前那个 YACL 实例：YACL 在关闭时会释放内部状态，
     * 把旧实例重新 {@code setScreen} 回去只会得到一页空白（同 {@link #recreate}
     * 的说明）。所以落点交给 {@link OriginalConfigBackHook.HopScreen}——
     * 它在真正显示时现场重建一份新的 Verity 配置界面，并停回「常规」页。
     */
    private static void openVerityPlusConfig() {
        Minecraft minecraft = Minecraft.getInstance();
        // 标签页要在换界面之前读：换完就只剩新界面了
        String keepTab = minecraft.screen instanceof YACLScreen current ? currentTab(current) : null;
        Screen back = new OriginalConfigBackHook.HopScreen(null, keepTab);
        Screen target = VerityPlusConfigScreen.create(back);
        if (target != null) {
            minecraft.setScreen(target);
        }
    }

    // ============================================================
    // AI 设置
    // ============================================================

    private static ConfigCategory ai(Screen previous) {
        ConfigCategory.Builder category = ConfigCategory.createBuilder().name(Lang.text("config.tab.ai"));

        boolean ollama = isEnum("AI_PROVIDER", "OLLAMA");
        boolean customModel = ollama || VeritySpec.bool("USE_CUSTOM_AI_MODEL");

        // 换服务商要重建界面：下面几行的控件类型会跟着变
        enumOption(category, "AI_PROVIDER", previous);
        if (ollama) {
            category.option(ButtonOption.createBuilder()
                    .name(Lang.text("config.entry.ollama.label"))
                    .text(Lang.text("config.action.open"))
                    .description(OptionDescription.of(Lang.text("config.entry.ollama.desc")))
                    .action((screen, option) -> openOllamaSetup(previous))
                    .build());
        }
        string(category, "API_KEY");
        if (!ollama) {
            // 勾选后重建界面：模型那一行要跟着换控件类型
            tickBoxChangingLayout(category, "USE_CUSTOM_AI_MODEL", previous);
        }
        if (ollama) {
            ollamaModel(category);
        } else if (customModel) {
            // 非 Ollama 时这一项是「自定义 AI 模型」，说明也不同
            string(category, "AI_MODEL", "custom_model");
        } else {
            enumOption(category, "AI_MODEL_PRESET", null);
        }
        tickBox(category, "AI_THINK");

        // 引导配置：重新走一遍引导流程。放在最后一行，
        // 因为它是本模组提供的入口，不是 Verity 自己的选项。
        category.option(ButtonOption.createBuilder()
                .name(Lang.text("config.entry.guide.label"))
                .text(Lang.text("config.action.open"))
                .description(OptionDescription.of(Lang.text("config.entry.guide.desc")))
                // 回到这里时重建一个新的配置界面：旧的 YACL 实例在关闭时
                // 已释放内部状态，复用只会得到空白页
                .action((screen, option) -> GuideScreen.openFrom(screen, () -> {
                    Screen rebuilt = create(null);
                    Minecraft.getInstance().setScreen(rebuilt);
                }))
                .build());

        return category.build();
    }

    /** Ollama 模型：可手填，也可从本机已装模型里挑。 */
    private static void ollamaModel(ConfigCategory.Builder category) {
        if (!VeritySpec.available("AI_MODEL")) return;
        List<String> detected = ollamaModels();
        // 三段拼起来：没有模型时的提示 / 已检测到的列表 / 末尾那句通用说明。
        // 用 translatable 而不是 literal，是为了让每段在各个语言下都能单独翻。
        // 列表本身是模型名，不翻译，用 Component.literal 原样插在中间。
        Component note;
        if (detected.isEmpty()) {
            note = Lang.text("config.ollama.none");
        } else {
            note = Component.empty()
                    .append(Lang.text("config.ollama.detected"))
                    .append(Component.literal("\n" + String.join("\n", detected)));
        }
        note = Component.empty()
                .append(note)
                .append(Component.literal("\n\n"))
                .append(Lang.text("config.ollama.hint"));
        category.option(Option.<String>createBuilder()
                .name(Lang.optionLabel("OLLAMA_MODEL_PICKER"))
                .description(OptionDescription.of(note))
                .binding(binding("AI_MODEL"))
                .controller(opt -> DropdownStringControllerBuilder.create(opt)
                        .values(detected)
                        .allowAnyValue(true)
                        .allowEmptyValue(true))
                .build());
    }

    // ============================================================
    // 语音设置
    // ============================================================

    private static ConfigCategory voice() {
        ConfigCategory.Builder category = ConfigCategory.createBuilder().name(Lang.text("config.tab.voice"));

        tickBox(category, "USE_TTS");
        enumOption(category, "TTS_PROVIDER", null);
        voiceEnum(category);
        string(category, "TTS_API_KEY");
        enumOption(category, "TTS_LANGUAGE", null);
        string(category, "ENDPOINT_VOICE");
        return category.build();
    }

    /**
     * 音色。
     * <p>原界面的「Voice」是 {@code VerityVoice} 枚举，但配置里存的是字符串，
     * 所以要用 {@code VOICE} 的字符串值做双向转换：读时字符串转枚举，
     * 写时枚举转字符串。直接当普通文本框会让人填出枚举里没有的名字。
     */
    private static void voiceEnum(ConfigCategory.Builder category) {
        if (!VeritySpec.available("VOICE")) return;
        Object sample = enumSample("varmite.verity.types.VerityVoice");
        if (!(sample instanceof Enum<?> sampleEnum)) return;

        @SuppressWarnings({"unchecked", "rawtypes"})
        Class<? extends Enum> enumClass = (Class<? extends Enum>) sampleEnum.getDeclaringClass();
        Enum<?> current = readVoice(enumClass);

        category.option(Option.<Object>createBuilder()
                .name(Lang.optionLabel("VOICE"))
                .description(OptionDescription.of(Lang.optionDesc("VOICE")))
                .binding(current,
                        () -> {
                            Enum<?> now = readVoice(enumClass);
                            return now == null ? current : now;
                        },
                        value -> {
                            if (value instanceof Enum<?> e) {
                                VeritySpec.set("VOICE", e.name());
                            }
                        })
                .controller(opt -> enumController(opt, sampleEnum, "VOICE"))
                .build());
    }

    /** 读 {@code VOICE} 字符串并转成枚举；无法解析时退回第一个常量。 */
    private static Enum<?> readVoice(Class<? extends Enum> enumClass) {
        Object raw = VeritySpec.get("VOICE");
        String text = raw == null ? "" : String.valueOf(raw).trim();
        Enum<?>[] constants = enumClass.getEnumConstants();
        if (constants == null || constants.length == 0) return null;
        for (Enum<?> constant : constants) {
            if (constant.name().equalsIgnoreCase(text)) return constant;
        }
        return constants[0];
    }

    // ============================================================
    // 语音识别
    // ============================================================

    private static ConfigCategory speech() {
        ConfigCategory.Builder category = ConfigCategory.createBuilder().name(Lang.text("config.tab.speech"));
        enumOption(category, "STT_PROVIDER", null);
        string(category, "GROQ_KEY");
        // 原版还有这一项，之前的界面漏了；只有本地/Whisper 那类自建服务才用得上
        string(category, "STT_MODEL");
        return category.build();
    }

    // ============================================================
    // 个性化
    // ============================================================

    private static ConfigCategory personalisation() {
        ConfigCategory.Builder category = ConfigCategory.createBuilder().name(Lang.text("config.tab.personalisation"));
        huelPicker(category);
        string(category, "VERITY_CUSTOM_NAME");
        string(category, "PERSONALITY");
        return category.build();
    }

    /** 自定义颜色：0 表示原始颜色，1~360 是色相偏移。 */
    private static void huelPicker(ConfigCategory.Builder category) {
        if (!VeritySpec.available("COLOR")) return;
        category.option(Option.<Integer>createBuilder()
                .name(Lang.optionLabel("COLOR"))
                .description(OptionDescription.createBuilder()
                        // 与 Verity 原界面一致：选中本项时左侧详情栏显示 Verity 的脸，
                        // 贴图由 Verity 的 VerityPreviewTexture 按当前色相实时重着色
                        .text(Lang.optionDesc("COLOR"))
                        .image(VerityPreviewTexture.id(), 100, 100)
                        .build())
                .binding(binding("COLOR"))
                .controller(opt -> IntegerSliderControllerBuilder.create(opt)
                        .range(0, 360)
                        .step(1)
                        .valueFormatter(VerityConfigScreenFactory::hueLabel))
                .build());
    }

    /**
     * 色相值的显示文案，并顺带刷新左侧预览。
     *
     * <p>与 Verity 原界面的 {@code formatValue} 保持一致：
     * <ul>
     *   <li>每次格式化都把色相交给 {@link VerityPreviewTexture#applyHue(int)}，
     *       拖动滑块时左侧的 Verity 脸会跟着变色；</li>
     *   <li>0 显示默认颜色文案；</li>
     *   <li>1~360 在数值前画两个用色相着色的全角实心块（{@code ██}，
     *       即原版使用的 U+2588），两个字符紧挨着连成一个长方形；颜色由
     *       {@link Mth#hsvToRgb} 按色相算出。</li>
     * </ul>
     */
    private static Component hueLabel(Integer value) {
        int hue = value == null ? 0 : value;
        VerityPreviewTexture.applyHue(hue);
        if (hue == 0) return Lang.text("config.color.default");
        // 360° 与 0° 同为红色，但 Mth.hsvToRgb(1.0f, 1, 1) 会算出 f = 6，
        // 绿通道被钳到 255，显示成黄色；先对 360 取模绕回 0。
        int rgb = Mth.hsvToRgb((hue % 360) / 360.0f, 1.0f, 1.0f);
        return Component.literal("\u2588\u2588 " + hue).withStyle(Style.EMPTY.withColor(rgb));
    }

    // ============================================================
    // 高级
    // ============================================================

    private static ConfigCategory advanced(Screen previous) {
        ConfigCategory.Builder category = ConfigCategory.createBuilder().name(Lang.text("config.tab.advanced"));
        tickBox(category, "DEV_MODE");
        string(category, "AI_ENDPOINT");
        string(category, "TTS_ENDPOINT");
        string(category, "STT_ENDPOINT");
        string(category, "KOKORO_MODEL");
        category.option(ButtonOption.createBuilder()
                .name(Lang.text("config.entry.original.label"))
                .text(Lang.text("config.action.open"))
                .description(OptionDescription.of(Lang.text("config.entry.original.desc")))
                .action((screen, option) -> openOriginal(previous))
                .build());
        return category.build();
    }

    /**
     * 打开 Verity 自带的英文配置界面，并让它的关闭落点回到本模组的中文界面。
     *
     * <p>原版界面的三个出口都走 {@code onClose()} → {@code setScreen(parent)}，
     * 所以只要把它的 {@code parent} 改成一个中转界面，完成/取消/Esc 就都会
     * 落到中文界面（原理见 {@link OriginalConfigBackHook}）。
     */
    private static void openOriginal(Screen previous) {
        Screen original = originalScreen(null);
        if (original == null) return;
        var hop = new OriginalConfigBackHook.HopScreen(previous);
        // 改不动就照原样显示：玩家关掉后会回主菜单，只是绕远，不会卡死
        OriginalConfigBackHook.redirectClose(original, hop);
        Minecraft.getInstance().setScreen(original);
    }

    /**
     * 调 Verity 自己的界面工厂，不抛异常的版本。
     *
     * @param previous 原版界面的「上一页」；{@code null} 表示主菜单
     * @return 原版界面；Verity 没装或者类名变了时为 {@code null}
     */
    public static Screen originalScreen(Screen previous) {
        try {
            Class<?> clazz = Class.forName("varmite.verity.VerityConfigUI");
            var method = clazz.getMethod("createYACLScreen", Screen.class);
            Object built = method.invoke(null, previous);
            return built instanceof Screen screen ? screen : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.warn("打开 Verity 原配置界面失败: " + e);
            return null;
        }
    }

    // ============================================================
    // 选项构造
    // ============================================================

    /**
     * 已单独列过的布尔项。
     * <p>其余布尔项由 {@link VeritySpec#extraBooleans} 自动补到「常规」里。
     */
    private static final List<String> LISTED_BOOLEANS = List.of(
            "CAN_CRASH", "PLAY_VIDEO", "REQUIRE_VERITY", "TRUE_DARKNESS",
            "KILL_ENTITIES", "KILL_WILDLIFE", "KILL_VILLAGERS", "IMMERSIVE_MODE",
            "USE_CUSTOM_AI_MODEL", "AI_THINK", "USE_TTS", "DEV_MODE");

    /** 布尔项 -> 勾选框。 */
    private static void tickBox(ConfigCategory.Builder category, String name) {
        if (!VeritySpec.available(name)) return;
        category.option(Option.<Boolean>createBuilder()
                .name(label(name))
                .description(OptionDescription.of(hint(name)))
                .binding(binding(name))
                .controller(TickBoxControllerBuilder::create)
                .build());
    }

    /**
     * 布尔项 -> 勾选框，状态真的变了就重建整个界面。
     * <p>只给「这一项决定了后面还有哪些行」的开关用。
     */
    private static void tickBoxChangingLayout(ConfigCategory.Builder category, String name, Screen previous) {
        if (!VeritySpec.available(name)) return;
        category.option(Option.<Boolean>createBuilder()
                .name(label(name))
                .description(OptionDescription.of(hint(name)))
                .binding(binding(name))
                .controller(TickBoxControllerBuilder::create)
                .addListener((option, event) -> {
                    if (event == OptionEventListener.Event.STATE_CHANGE) {
                        commitThenRecreate(option, previous);
                    }
                })
                .build());
    }

    /** 字符串项 -> 输入框。 */
    private static void string(ConfigCategory.Builder category, String name) {
        if (!VeritySpec.available(name)) return;
        category.option(Option.<String>createBuilder()
                .name(label(name))
                .description(OptionDescription.of(hint(name)))
                .binding(binding(name))
                .controller(StringControllerBuilder::create)
                .build());
    }

    /**
     * 字符串项 -> 输入框，标题与说明改用<b>另一组</b>翻译键。
     * <p>同一个配置项在不同情况下叫法不同：{@code AI_MODEL} 选 Ollama 时是
     * 「Ollama 模型」，选了别的服务商并开启自定义模型时是「自定义 AI 模型」。
     * 所以调用方传进来的是<b>键后缀</b>（如 {@code "custom_model"}），
     * 拼成 {@code verityplus.option.custom_model.label} / {@code .desc}。
     *
     * @param keySuffix 键后缀，不是文案本身——文案在 lang 文件里
     */
    private static void string(ConfigCategory.Builder category, String name, String keySuffix) {
        if (!VeritySpec.available(name)) return;
        category.option(Option.<String>createBuilder()
                .name(Lang.text("option." + keySuffix + ".label"))
                .description(OptionDescription.of(Lang.text("option." + keySuffix + ".desc")))
                .binding(binding(name))
                .controller(StringControllerBuilder::create)
                .build());
    }

    /** 整数项 -> 数字输入框（原文的「敌对天数阈值」就是这个控件）。 */
    private static void integerField(ConfigCategory.Builder category, String name, int min, int max) {
        if (!VeritySpec.available(name)) return;
        category.option(Option.<Integer>createBuilder()
                .name(label(name))
                .description(OptionDescription.of(hint(name)))
                .binding(binding(name))
                .controller(opt -> IntegerFieldControllerBuilder.create(opt).min(min).max(max))
                .build());
    }

    /** 枚举项 -> 循环切换按钮，显示中文名，存回去的仍是原枚举常量。 */
    private static void enumOption(ConfigCategory.Builder category, String name, Screen previous) {
        if (!VeritySpec.available(name)) return;
        Object current = VeritySpec.get(name);
        if (!(current instanceof Enum<?> currentEnum)) return;
        // 没有任何可选值的枚举会变成一个点不动的按钮
        Enum<?>[] constants = currentEnum.getDeclaringClass().getEnumConstants();
        if (constants == null || constants.length == 0) return;

        Option.Builder<Object> builder = Option.<Object>createBuilder()
                .name(label(name))
                .description(OptionDescription.of(hint(name)))
                .binding(enumBinding(name, current))
                .controller(opt -> enumController(opt, currentEnum, name));
        if (previous != null) {
            // 这一项决定了后面显示哪些行：改了就把界面整个重建一遍
            builder.addListener((option, event) -> {
                if (event == OptionEventListener.Event.STATE_CHANGE) {
                    commitThenRecreate(option, previous);
                }
            });
        }
        category.option(builder.build());
    }

    /**
     * 枚举项的控制器。
     * <p>{@link EnumControllerBuilder#create} 要求 {@code Option<T>} 且
     * {@code T extends Enum<T>}，而配置值在编译期只有 {@code Object}，
     * 泛型上限对不上。这里把 {@code Option<Object>} 宽转成原始类型 {@code Option}
     * 来满足约束——实际类型来自枚举常量本身，强转是安全的。
     * <p>返回类型必须写成 {@code ControllerBuilder<Object>}：泛型槽位的类型不能丢，
     * 否则 {@code .controller(...)} 的 lambda 返回类型对不上。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ControllerBuilder<Object> enumController(Option<Object> option, Enum<?> sample, String name) {
        Option rawOption = option;
        return EnumControllerBuilder.create(rawOption)
                .enumClass((Class) sample.getDeclaringClass())
                .valueFormatter(value -> enumLabel(name, value));
    }

    // ============================================================
    // 绑定
    // ============================================================

    /**
     * 把一个配置项接到 YACL 上。
     * <p><b>默认值取内置模板，而不是 Verity 代码里写死的值。</b>两者并不相同：
     * 模板里 {@code useCustomAiModel = true}、{@code aiThink = false}，
     * 而 Verity 的 {@code define(...)} 给的是 {@code false} / {@code true}。
     * 玩家点「重置」时应当回到我们铺给它的那份配置。
     * <p>模板里没有这一项时退回 Verity 自己的默认值。
     */
    private static <T> dev.isxander.yacl3.api.Binding<T> binding(String name) {
        return new ConfigBinding<>(name);
    }

    /**
     * 直接连到 {@code ConfigValue} 的 YACL 绑定。
     * <p>当前值实时读配置；默认值读内置模板，读不到时退回 Verity 的默认值，
     * 再读不到才用当前值兜底——保证永远不返回 {@code null}。
     */
    private static final class ConfigBinding<T> implements dev.isxander.yacl3.api.Binding<T> {
        private final String name;

        ConfigBinding(String name) {
            this.name = name;
        }

        @SuppressWarnings("unchecked")
        @Override
        public T getValue() {
            return (T) VeritySpec.get(name);
        }

        @SuppressWarnings("unchecked")
        @Override
        public T defaultValue() {
            Object fromTemplate = VeritySpec.templateDefault(name);
            if (fromTemplate != null) return (T) fromTemplate;
            return (T) VeritySpec.get(name);
        }

        @Override
        public void setValue(T value) {
            VeritySpec.set(name, value);
        }
    }

    /** 枚举项的绑定：读回来的是枚举常量本身。 */
    /**
     * 枚举项的绑定：读回来的是枚举常量本身。
     * <p>{@code Binding.generic} 的第一个参数就是它的 {@code defaultValue()}，
     * 所以这里传模板里的枚举值；模板里没有这一项（或值对不上枚举常量）时
     * 才用传进来的 {@code verityFallback}。
     */
    private static dev.isxander.yacl3.api.Binding<Object> enumBinding(String name, Object verityFallback) {
        Object fromTemplate = VeritySpec.templateDefault(name);
        Object def = fromTemplate != null ? fromTemplate : verityFallback;
        return dev.isxander.yacl3.api.Binding.generic(
                def,
                () -> {
                    Object now = VeritySpec.get(name);
                    return now == null ? verityFallback : now;
                },
                value -> VeritySpec.set(name, value));
    }

    private static boolean isEnum(String name, String expected) {
        Object value = VeritySpec.get(name);
        return value instanceof Enum<?> e && expected.equals(e.name());
    }

    // ============================================================
    // 重建 / 跳转
    // ============================================================

    /**
     * 先把这个选项的待生效值写进配置，再重建界面。
     * <p><b>这一步不能省。</b>YACL 的 {@code SimpleStateManager} 在构造时就把
     * {@code binding.getValue()} 取进一个内部字段，之后显示和操作的都是这个快照，
     * 只有 {@code apply()} 才会写回绑定。而 {@code STATE_CHANGE} 事件触发时
     * 值还在快照里没写出去——此时若直接重建，新界面重新读配置拿到的还是旧值，
     * 界面就弹回去，表现为「这一项点不动」。
     */
    private static void commitThenRecreate(Option<?> option, Screen previous) {
        try {
            option.applyValue();
        } catch (RuntimeException e) {
            Log.warn("应用选项 " + option.name().getString() + " 时出错: " + e);
        }
        recreate(previous);
    }

    /**
     * 重建配置界面。
     * <p>有些选项决定了后面还有哪些行（是否使用自定义模型、选了哪个 AI 服务商），
     * 改完必须整个重建一遍，否则旧行会留在屏幕上、新行出不来。
     * <p>重建后要停回原来那一页，否则每点一次就被弹回第一个标签页。
     * <p>不能在监听器里直接换界面：YACL 正在往旧选项列表里写数据，
     * 换了之后它会继续操作已经没人看的对象。推迟到下一帧再换。
     */
    private static void recreate(Screen previous) {
        Minecraft minecraft = Minecraft.getInstance();
        // 当前标签页要在换界面之前读——换完就只剩新界面了
        String keepTab = minecraft.screen instanceof YACLScreen current ? currentTab(current) : null;
        minecraft.execute(() -> {
            Screen rebuilt = create(previous, keepTab);
            if (rebuilt != null) {
                minecraft.setScreen(rebuilt);
            }
        });
    }

    /**
     * 打开 Verity 自己的本地 AI 管理界面。
     * <p>下载模型、列出本机已装模型是一整套流程，不适合抄一遍；只在选了 Ollama
     * 之后才用得到，所以这里按类名反射打开，Verity 没装或者改了类名时只是这一步失效。
     */
    /**
     * 打开「本地 AI 设置」。
     * <p>用本模组自己画的 {@link OllamaSetupScreenZh}：布局与 Verity 原版一致，
     * 但文字从一开始就是中文，不依赖运行时去改别人的界面。
     * Verity 没装时 {@code create} 返回 null，此时退回原版界面。
     */
    private static void openOllamaSetup(Screen previous) {
        Screen target = OllamaSetupScreenZh.create(previous);
        if (target != null) {
            Minecraft.getInstance().setScreen(target);
            return;
        }
        try {
            Class<?> screenClass = Class.forName("varmite.verity.client.gui.OllamaSetupScreen");
            var constructor = screenClass.getConstructor(Supplier.class);
            Screen fallback = (Screen) constructor.newInstance((Supplier<Screen>) () -> create(previous));
            Minecraft.getInstance().setScreen(fallback);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.warn("打不开本地 AI 设置界面: " + e);
        }
    }

    /**
     * 本机已装、能对话的 Ollama 模型名。
     * <p>只读 Verity 缓存下来的那份清单（{@code lastKnown}），不联网——
     * 构建界面时不能卡住渲染线程。
     */
    private static List<String> ollamaModels() {
        try {
            Class<?> manager = Class.forName("varmite.verity.ollama.OllamaSetupManager");
            Object endpoint = manager.getMethod("endpoint").invoke(null);
            Class<?> models = Class.forName("varmite.verity.ollama.OllamaModels");
            Object list = models.getMethod("lastKnown", String.class).invoke(null, endpoint);
            if (!(list instanceof List<?> rawList)) return List.of();
            List<String> names = new ArrayList<>();
            for (Object item : rawList) {
                if (item == null) continue;
                Object name = item.getClass().getMethod("name").invoke(item);
                if (name == null) continue;
                String text = String.valueOf(name);
                // 向量模型不能对话，列出来只会让人选错
                if (text.toLowerCase(Locale.ROOT).contains("embed")) continue;
                names.add(text);
            }
            return names;
        } catch (ReflectiveOperationException | RuntimeException e) {
            // Ollama 管理类不在（Verity 版本不同）：下拉框退化成普通输入框
            return List.of();
        }
    }

    /** 取某个枚举类型的第一个常量，用来拿到类型本身；取不到时返回 null。 */
    private static Object enumSample(String enumClassName) {
        try {
            Class<?> clazz = Class.forName(enumClassName);
            Object[] constants = clazz.getEnumConstants();
            return constants != null && constants.length > 0 ? constants[0] : null;
        } catch (ClassNotFoundException | RuntimeException e) {
            return null;
        }
    }

    // ============================================================
    // 文案表
    // ============================================================

    /**
     * 选项名的翻译键后缀。
     * <p>键的完整形式是 {@code verityplus.option.<字段名>.label}，
     * 由 {@link Lang#optionLabel} 拼出来；这里只回答「有没有这一条」。
     * <p>返回 {@code null} 表示词表里没有——Verity 以后新增了开关，
     * 界面上会显示字段名本身，但不会整行消失或者报错。
     * <p><b>文案本身在 {@code assets/verityplus/lang/zh_cn.json} 里</b>，
     * 改文案不用动代码。
     */
    private static Component label(String name) {
        return Lang.optionLabel(name);
    }

    /**
     * 选项说明的翻译键。
     * <p>与 {@link #label} 同源，键是 {@code verityplus.option.<字段名>.desc}。
     * <p>没有这条说明时 lang 里就没有对应的键，Minecraft 会显示键名本身。
     * 为了不出现「verityplus.option.X.desc」这种字样，{@link Lang#optionDesc}
     * 的键在 lang 里<b>必须</b>每条都与 {@code .label} 成对出现。
     */
    private static Component hint(String name) {
        return Lang.optionDesc(name);
    }

    /**
     * 枚举项的显示名。
     *
     * <h3>哪些翻译、哪些不翻</h3>
     * 厂商名与产品名（{@code Gemini}、{@code Groq}、{@code OpenAI}、{@code Kokoro}）
     * 是<b>专有名词</b>，在各语言下写法都一样，所以直接返回常量名，不进 lang。
     * 只有需要译的东西才查键：
     * <ul>
     *   <li>{@code OLLAMA} → {@code Ollama（本地）}——「（本地）」要译</li>
     *   <li>{@code SMART} / {@code FAST} → {@code 智能} / {@code 快速}</li>
     *   <li>{@code NATIVE} → {@code 系统原生} / {@code 本地（离线）}</li>
     *   <li>{@code English} / {@code German} → {@code 英语} / {@code 德语}</li>
     * </ul>
     *
     * <h3>缺键时怎么办</h3>
     * 不走 {@code Component.translatable} 的「显示键名」行为，而是
     * <b>先查 lang 里有没有这个键</b>，没有就直接用常量名。这样 Verity
     * 以后新增了枚举常量，界面上显示的是它自己的名字，而不是
     * {@code verityplus.enum.AI_PROVIDER.NEWONE} 这种怪东西。
     *
     * @param key  配置字段名，如 {@code "AI_PROVIDER"}
     * @param raw  当前的枚举值
     * @return 显示用的组件
     */
    private static Component enumLabel(String key, Object raw) {
        if (!(raw instanceof Enum<?> value)) return Component.literal(String.valueOf(raw));
        String name = value.name();
        String langKey = "enum." + key + "." + name;
        // 键存在就用译文，不存在就退回常量名本身
        if (hasTranslation(Lang.PREFIX + langKey)) {
            return Lang.text(langKey);
        }
        return Component.literal(name);
    }

    /**
     * 判断某个翻译键在当前语言下是否存在。
     * <p>用 {@code I18n.exists}：它查的是已加载的语言表，
     * 不需要自己解析 json，也不会把「键名当文案」这种情况误判成有。
     *
     * @param fullKey 含 {@code verityplus.} 前缀的完整键
     * @return 存在返回 {@code true}
     */
    private static boolean hasTranslation(String fullKey) {
        try {
            return net.minecraft.client.resources.language.I18n.exists(fullKey);
        } catch (RuntimeException e) {
            // 语言表还没初始化（理论上不会发生）：当作没有，退回常量名
            return false;
        }
    }
}
