package com.cb2495.verityplus.client.config;

import com.cb2495.verityplus.client.OriginalConfigBackHook;
import com.cb2495.verityplus.client.ollama.OllamaSetupScreenZh;
import com.cb2495.verityplus.config.VeritySpec;
import com.cb2495.verityplus.screen.GuideScreen;
import com.cb2495.verityplus.util.Lang;
import com.cb2495.verityplus.util.Log;

import dev.isxander.yacl3.api.ButtonOption;
import dev.isxander.yacl3.api.ConfigCategory;
import dev.isxander.yacl3.api.LabelOption;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionDescription;
import dev.isxander.yacl3.api.OptionEventListener;
import dev.isxander.yacl3.api.YetAnotherConfigLib;
import dev.isxander.yacl3.api.controller.BooleanControllerBuilder;
import dev.isxander.yacl3.api.controller.ControllerBuilder;
import dev.isxander.yacl3.api.controller.EnumControllerBuilder;
import dev.isxander.yacl3.api.controller.IntegerFieldControllerBuilder;
import dev.isxander.yacl3.api.controller.IntegerSliderControllerBuilder;
import dev.isxander.yacl3.api.controller.StringControllerBuilder;
import dev.isxander.yacl3.api.utils.OptionUtils;
import dev.isxander.yacl3.gui.YACLScreen;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;
import net.minecraftforge.common.ForgeConfigSpec;

import varmite.verity.client.VerityPreviewTexture;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * 用中文重建 Verity 的配置界面，交给 YACL 渲染。
 * <p><b>结构照 Verity 6.1.0 原界面：</b>四个标签页
 * （角色 / AI 设置 / 语音 / 世界），每个标签页里的选项、顺序、分组和
 * 条件显示都与 {@code VerityConfigUI} 对齐。
 * <p><b>我们自己的入口：</b>「配置引导」放在 AI 设置页 Provider 组的最后，
 * 「原版配置界面」放在「高级」分组的 Developer Mode 上方；
 * 不再提供打开 VerityPlus 自己配置界面的按钮。
 * <p><b>为什么仍然用 YACL：</b>之前卡住的从来不是 YACL 本身，而是 Verity 把一串
 * 写死的英文字符串直接交给了它，界面建好之后文字已经复制进控件，事后替换
 * {@code config} 对象不会再被读取。这里反过来——文字从一开始就是中文。
 * <p><b>配置项仍然来自 Verity 自己的 {@code ForgeConfigSpec}：</b>读写、默认值、
 * 取值范围都由它负责，本模组不解析 toml，也不自己存一份配置。
 * <p>Verity 没装时 {@link #create(Screen)} 返回 {@code null}，调用方退回原界面。
 */
public final class VerityConfigScreenFactory {

    private VerityConfigScreenFactory() {}

    /**
     * 当前配置界面对应的 YACL 配置对象。
     * <p>条件显隐靠重建界面实现；重建前用 {@link OptionUtils} 把所有选项的
     * 待生效值写回绑定，避免只应用了触发重建的那一项、其余尚未保存的输入丢失。
     * 只在客户端渲染线程使用。
     */
    private static YetAnotherConfigLib currentConfig;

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
                    .category(character())
                    .category(ai(previous))
                    .category(voice(previous))
                    .category(world(previous));
            // 点「完成」时由 YACL 调用：写盘后 Verity 自己会重载配置，无需重启
            builder.save(() -> VeritySpec.save(spec));
            if (keepTab != null) {
                builder.screenInit(screen -> selectTab(screen, keepTab));
            }
            YetAnotherConfigLib built = builder.build();
            currentConfig = built;
            return built.generateScreen(previous);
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
     * 它的 {@code getTabTitle()} 就是分组名（「角色」「AI 设置」……）。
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
    // 角色
    // ============================================================

    private static ConfigCategory character() {
        ConfigCategory.Builder category = category("character");

        header(category, "config.header.personality", "config.header.personality.desc");
        string(category, "VERITY_CUSTOM_NAME");
        string(category, "PERSONALITY");
        header(category, "config.header.look", "config.header.look.desc");
        huelPicker(category);
        return category.build();
    }

    // ============================================================
    // AI 设置
    // ============================================================

    private static ConfigCategory ai(Screen previous) {
        ConfigCategory.Builder category = category("ai");

        boolean ollama = isEnum("AI_PROVIDER", "OLLAMA");
        boolean online = !ollama;
        boolean customModel = VeritySpec.bool("USE_CUSTOM_AI_MODEL");
        boolean mistral = isEnum("AI_PROVIDER", "MISTRAL");
        boolean hasServer = ollama || isEnum("AI_PROVIDER", "OPENAI");

        note(category, online ? "config.note.online" : "config.note.ollama");
        header(category, "config.header.provider", "config.header.provider.desc");
        // 换服务商要重建界面：下面几行是否出现会跟着变
        enumOptionChangingLayout(category, "AI_PROVIDER", previous);

        category.option(ButtonOption.createBuilder()
                .name(Lang.text("config.entry.ollama.label"))
                .text(Lang.text("config.action.open"))
                .description(OptionDescription.of(Lang.text("config.entry.ollama.desc")))
                .action((screen, option) -> {
                    applyPendingOptions();
                    openOllamaSetup(previous);
                })
                .build());

        if (online) {
            string(category, "API_KEY");
        }
        // 只有非 Ollama 且未勾选自定义模型时才显示智能 / 快速预设
        if (online && !customModel) {
            enumOption(category, "AI_MODEL_PRESET");
        }
        if (online) {
            // 勾选后重建界面：模型那一行和预设要跟着换
            tickBoxChangingLayout(category, "USE_CUSTOM_AI_MODEL", previous);
        }
        if (ollama || customModel) {
            modelNameField(category, ollama);
        }
        // 引导配置：本模组提供的入口，放在 Provider 这一组的最后一个
        guideEntry(category, previous);

        header(category, "config.header.advanced", "config.header.advanced.desc");
        if (!mistral) {
            tickBox(category, "AI_THINK");
        }
        if (hasServer) {
            string(category, "AI_ENDPOINT");
        }
        // VerityPlus 的「原版配置界面」入口：放在 Advanced 分组的
        // Developer Mode 上方，和 Verity 自己的选项区分开
        originalEntry(category, previous);
        tickBox(category, "DEV_MODE");
        return category.build();
    }

    /**
     * 模型名称。
     * <p>Ollama 与非 Ollama 的自定义模型共用这一行（6.1.0 原界面已合并）；
     * 当前是 Ollama 时在说明末尾列出本机已装模型，供玩家照抄。
     */
    private static void modelNameField(ConfigCategory.Builder category, boolean ollama) {
        if (!VeritySpec.available("AI_MODEL")) return;
        List<String> detected = ollama ? ollamaModels() : List.of();
        Component desc = Lang.optionDesc("AI_MODEL");
        if (!detected.isEmpty()) {
            desc = Component.empty()
                    .append(desc)
                    .append(Component.literal("\n\n"))
                    .append(Lang.text("config.ollama.detected"))
                    .append(Component.literal("\n" + String.join("\n", detected)));
        }
        category.option(Option.<String>createBuilder()
                .name(Lang.optionLabel("AI_MODEL"))
                .description(OptionDescription.of(desc))
                .binding(binding("AI_MODEL"))
                .controller(StringControllerBuilder::create)
                .build());
    }

    /** 「原版配置界面」入口：放在 Advanced 分组里、Developer Mode 上方。 */
    private static void originalEntry(ConfigCategory.Builder category, Screen previous) {
        category.option(ButtonOption.createBuilder()
                .name(Lang.text("config.entry.original.label"))
                .text(Lang.text("config.action.open"))
                .description(OptionDescription.of(Lang.text("config.entry.original.desc")))
                .action((screen, option) -> {
                    applyPendingOptions();
                    openOriginal(previous);
                })
                .build());
    }

    /** 「配置引导」入口：放在 AI 设置页 Provider 组的最后一行。 */
    private static void guideEntry(ConfigCategory.Builder category, Screen previous) {
        category.option(ButtonOption.createBuilder()
                .name(Lang.text("config.entry.guide.label"))
                .text(Lang.text("config.action.open"))
                .description(OptionDescription.of(Lang.text("config.entry.guide.desc")))
                // 回到这里时重建一个新的配置界面：旧的 YACL 实例在关闭时
                // 已释放内部状态，复用只会得到空白页
                .action((screen, option) -> {
                    applyPendingOptions();
                    GuideScreen.openFrom(screen, () -> {
                        Screen rebuilt = create(previous, aiTabTitle());
                        if (rebuilt != null) {
                            Minecraft.getInstance().setScreen(rebuilt);
                        }
                    });
                })
                .build());
    }

    // ============================================================
    // 语音
    // ============================================================

    private static ConfigCategory voice(Screen previous) {
        ConfigCategory.Builder category = category("voice");

        boolean speak = VeritySpec.bool("USE_TTS");
        String ttsProvider = enumName("TTS_PROVIDER");
        String sttProvider = enumName("STT_PROVIDER");
        boolean groqSpeaks = speak && "GROQ".equals(ttsProvider);
        boolean kokoroSpeaks = speak && "KOKORO".equals(ttsProvider);
        boolean cartesiaSpeaks = speak && "CARTESIA".equals(ttsProvider);
        boolean whisperListens = "WHISPER".equals(sttProvider);
        boolean usesGroq = groqSpeaks || "GROQ".equals(sttProvider);

        header(category, "config.header.speaking", "config.header.speaking.desc");
        tickBoxChangingLayout(category, "USE_TTS", previous);
        if (speak) {
            enumOptionChangingLayout(category, "TTS_PROVIDER", previous);
        }
        if (groqSpeaks) {
            voiceEnum(category);
        }
        if (kokoroSpeaks || cartesiaSpeaks) {
            string(category, "ENDPOINT_VOICE");
        }
        if (cartesiaSpeaks) {
            string(category, "TTS_API_KEY");
            enumOption(category, "TTS_LANGUAGE");
        }

        header(category, "config.header.listening", "config.header.listening.desc");
        enumOptionChangingLayout(category, "STT_PROVIDER", previous);
        if (usesGroq) {
            header(category, "config.header.groq_key", "config.header.groq_key.desc");
            string(category, "GROQ_KEY");
        }
        if (kokoroSpeaks || whisperListens) {
            header(category, "config.header.custom_servers", "config.header.custom_servers.desc");
            if (kokoroSpeaks) {
                string(category, "TTS_ENDPOINT");
                string(category, "KOKORO_MODEL");
            }
            if (whisperListens) {
                string(category, "STT_ENDPOINT");
                string(category, "STT_MODEL");
            }
        }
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
    // 世界
    // ============================================================

    private static ConfigCategory world(Screen previous) {
        ConfigCategory.Builder category = category("world");

        header(category, "config.header.story", "config.header.story.desc");
        // 原文用输入框（1~100），不是滑块
        integerField(category, "DAY_COUNT", 1, 100);
        tickBox(category, "CAN_CRASH");
        tickBox(category, "REQUIRE_VERITY");

        header(category, "config.header.mobs", "config.header.mobs.desc");
        tickBoxChangingLayout(category, "KILL_ENTITIES", previous);
        if (VeritySpec.bool("KILL_ENTITIES")) {
            tickBox(category, "KILL_WILDLIFE");
            tickBox(category, "KILL_VILLAGERS");
        }

        header(category, "config.header.atmosphere", "config.header.atmosphere.desc");
        tickBox(category, "TRUE_DARKNESS");
        tickBox(category, "IMMERSIVE_MODE");
        tickBox(category, "PLAY_VIDEO");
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
        // 入口在 AI 设置页的 Advanced 组里，关掉原版界面后回到这一页
        var hop = new OriginalConfigBackHook.HopScreen(previous, aiTabTitle());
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

    /** 标签页；名字与 tooltip 的键是 config.tab.&lt;name&gt; / config.tab.&lt;name&gt;.tooltip。 */
    private static ConfigCategory.Builder category(String name) {
        String base = "config.tab." + name;
        return ConfigCategory.createBuilder()
                .name(Lang.text(base))
                .tooltip(Lang.text(base + ".tooltip"));
    }

    /** 分组标题：黄色加粗标题 + 两个空格 + 灰色说明，与 Verity 6.1.0 一致。 */
    private static void header(ConfigCategory.Builder category, String labelKey, String descKey) {
        MutableComponent line = Lang.text(labelKey).copy()
                .withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD);
        line.append(Component.literal("  ").withStyle(ChatFormatting.GRAY));
        line.append(Lang.text(descKey).copy().withStyle(ChatFormatting.GRAY));
        category.option(LabelOption.create(line));
    }

    /** 灰色提示文字，与 Verity 6.1.0 的 note 一致。 */
    private static void note(ConfigCategory.Builder category, String key) {
        category.option(LabelOption.create(Lang.text(key).copy().withStyle(ChatFormatting.GRAY)));
    }

    /** 枚举配置项的当前常量名；取不到时返回空串。 */
    private static String enumName(String name) {
        Object value = VeritySpec.get(name);
        return value instanceof Enum<?> e ? e.name() : "";
    }

    /** 布尔项 -> on/off 开关。 */
    private static void tickBox(ConfigCategory.Builder category, String name) {
        if (!VeritySpec.available(name)) return;
        category.option(Option.<Boolean>createBuilder()
                .name(label(name))
                .description(OptionDescription.of(hint(name)))
                .binding(binding(name))
                .controller(opt -> BooleanControllerBuilder.create(opt).onOffFormatter().coloured(true))
                .build());
    }

    /**
     * 布尔项 -> on/off 开关，状态真的变了就重建整个界面。
     * <p>只给「这一项决定了后面还有哪些行」的开关用。
     */
    private static void tickBoxChangingLayout(ConfigCategory.Builder category, String name, Screen previous) {
        if (!VeritySpec.available(name)) return;
        category.option(Option.<Boolean>createBuilder()
                .name(label(name))
                .description(OptionDescription.of(hint(name)))
                .binding(binding(name))
                .controller(opt -> BooleanControllerBuilder.create(opt).onOffFormatter().coloured(true))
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
    private static void enumOption(ConfigCategory.Builder category, String name) {
        Option.Builder<Object> builder = enumOptionBuilder(name);
        if (builder != null) {
            category.option(builder.build());
        }
    }

    /** 枚举项 -> 循环切换按钮；状态真的变了就重建整个界面。 */
    private static void enumOptionChangingLayout(ConfigCategory.Builder category, String name, Screen previous) {
        Option.Builder<Object> builder = enumOptionBuilder(name);
        if (builder == null) return;
        builder.addListener((option, event) -> {
            if (event == OptionEventListener.Event.STATE_CHANGE) {
                commitThenRecreate(option, previous);
            }
        });
        category.option(builder.build());
    }

    private static Option.Builder<Object> enumOptionBuilder(String name) {
        if (!VeritySpec.available(name)) return null;
        Object current = VeritySpec.get(name);
        if (!(current instanceof Enum<?> currentEnum)) return null;
        // 没有任何可选值的枚举会变成一个点不动的按钮
        Enum<?>[] constants = currentEnum.getDeclaringClass().getEnumConstants();
        if (constants == null || constants.length == 0) return null;

        return Option.<Object>createBuilder()
                .name(label(name))
                .description(OptionDescription.of(hint(name)))
                .binding(enumBinding(name, current))
                .controller(opt -> enumController(opt, currentEnum, name));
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
        applyPendingOptions();
        recreate(previous);
    }

    /**
     * 把当前界面所有选项的待生效值写回绑定。
     * <p>条件显隐靠重建实现；重建或跳到别的界面前，如果只应用触发事件的那一项，
     * 其它已经改动但还没点「完成」的输入会丢。按钮类、标题类选项没有绑定，跳过。
     */
    private static void applyPendingOptions() {
        YetAnotherConfigLib config = currentConfig;
        if (config == null) return;
        try {
            OptionUtils.forEachOptions(config, option -> {
                if (option instanceof ButtonOption || option instanceof LabelOption) return;
                try {
                    option.applyValue();
                } catch (RuntimeException ignored) {
                    // 单个选项应用失败不应影响其它输入写回
                }
            });
        } catch (RuntimeException e) {
            Log.warn("应用配置界面待生效选项失败: " + e);
        }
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
        // 关闭后回到 AI 设置页：与 Verity 6.1.0 原界面的返回行为一致
        Screen target = OllamaSetupScreenZh.create(() -> create(previous, aiTabTitle()));
        if (target != null) {
            Minecraft.getInstance().setScreen(target);
            return;
        }
        try {
            Class<?> screenClass = Class.forName("varmite.verity.client.gui.OllamaSetupScreen");
            var constructor = screenClass.getConstructor(Supplier.class);
            Screen fallback = (Screen) constructor.newInstance(
                    (Supplier<Screen>) () -> create(previous, aiTabTitle()));
            Minecraft.getInstance().setScreen(fallback);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.warn("打不开本地 AI 设置界面: " + e);
        }
    }

    /** AI 设置页的标题文字，与 {@code config.tab.ai} 的译文一致。 */
    private static String aiTabTitle() {
        return Lang.text("config.tab.ai").getString();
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
            // Ollama 管理类不在（Verity 版本不同）：说明里就不列已装模型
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
     * 显示名以 Verity 6.1.0 原界面的规则为准，译文放在 lang 的
     * {@code enum.<字段>.<常量>} 键里（厂商名在各语言下写法相同，但也照常登记）：
     * <ul>
     *   <li>{@code OPENAI} → {@code OpenAI / compatible}</li>
     *   <li>{@code OLLAMA} → {@code Ollama（本地）}——「（本地）」要译</li>
     *   <li>{@code SMART} / {@code FAST} → {@code 智能} / {@code 快速}</li>
     *   <li>TTS 的 {@code NATIVE} → {@code 系统}；TTS 的 {@code LOCAL} /
     *       STT 的 {@code NATIVE} → {@code 内置}</li>
     *   <li>{@code English} / {@code German} → {@code 英语} / {@code 德语}</li>
     * </ul>
     *
     * <h3>缺键时怎么办</h3>
     * 不走 {@code Component.translatable} 的「显示键名」行为，而是
     * <b>先查 lang 里有没有这个键</b>，没有就按 Verity 的规则把常量名首字母大写。
     * 这样 Verity 以后新增了枚举常量，界面上显示的是它自己的名字，而不是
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
        return Component.literal(name.isEmpty()
                ? name
                : Character.toUpperCase(name.charAt(0)) + name.substring(1).toLowerCase(Locale.ROOT));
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
