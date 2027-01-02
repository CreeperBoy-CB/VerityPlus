package com.cb2495.verityplus.util;

import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * 界面文案的翻译键与取用入口。
 *
 * <h3>为什么要有这一层</h3>
 * 界面里直接写 {@code Component.literal("常规")} 的话，这句话跟代码绑死：
 * 想改文案得重新编译，想加英文也无处可放。
 * 抽成 {@code assets/verityplus/lang/<语言>.json} 里的键之后，
 * 资源包就能覆盖它，也不需要动代码。
 *
 * <h3>为什么不直接用 {@code Component.translatable}</h3>
 * 要用。本类只是把 {@link #PREFIX} 和「键不存在时的退路」收在一处，
 * 避免每个调用点各写一遍字面量。
 *
 * <h3>缺键时的表现</h3>
 * Minecraft 找不到键时会**原样显示键名**（{@code verityplus.general}）。
 * 这对玩家不友好，但对开发者是有用的信号——所以不在这里做兜底，
 * 让缺键一眼可见。{@code zh_cn.json} 与代码必须同步增删。
 *
 * <h3>命名规则</h3>
 * <pre>
 * verityplus.&lt;区域&gt;.&lt;用途&gt;[.&lt;具体名&gt;]
 * </pre>
 * 例如：
 * <ul>
 *   <li>{@code verityplus.config.tab.character} —— 配置页的「角色」标签</li>
 *   <li>{@code verityplus.option.CAN_CRASH.label} —— 选项名</li>
 *   <li>{@code verityplus.option.CAN_CRASH.desc} —— 选项说明</li>
 * </ul>
 * 选项名直接用 Verity 的配置字段名（大写），这样「代码里哪个字段」与
 * 「lang 里哪个键」一眼对得上，Verity 新增字段时也好找。
 */
public final class Lang {

    private Lang() {}

    /** 所有键的公共前缀。 */
    public static final String PREFIX = "verityplus.";

    /**
     * 按完整键拿一个可翻译组件。
     *
     * @param key 不含前缀的键，例如 {@code "config.tab.character"}
     * @return 可翻译组件；调用方直接用它当 {@code Component}
     */
    public static Component text(String key) {
        return Component.translatable(PREFIX + key);
    }

    /**
     * 按完整键拿一个可翻译组件，并带上格式参数。
     * <p>参数在 lang 里写作 {@code %s} / {@code %1$s}。
     *
     * @param key  不含前缀的键
     * @param args 替换参数
     * @return 可翻译组件
     */
    public static Component text(String key, Object... args) {
        return Component.translatable(PREFIX + key, args);
    }

    /**
     * 取一段带参数的纯文本；<b>缺译文时把参数拼在键名后面</b>。
     *
     * <h3>解决什么问题</h3>
     * {@link Component#translatable} 找不到译文时返回<b>键名本身</b>，
     * 而 {@code %s} 是写在译文里的，于是参数整个丢失。
     * 界面上就只剩 {@code verityplus.model.will_use}，
     * 看不到「将使用哪个模型」「价格是多少」——数据明明在，却被翻译层吃掉了。
     *
     * <h3>现在的行为</h3>
     * <ul>
     *   <li>有译文：正常做参数替换；</li>
     *   <li>没译文：返回 {@code "verityplus.model.will_use: qwen3"}，
     *       既看得出缺哪条译文，又不丢数据。</li>
     * </ul>
     * <p>这正是排查漏翻时需要的效果：键名一眼可辨，同时能确认传进来的值对不对。
     *
     * @param key  不含前缀的键
     * @param args 替换参数
     * @return 译文，或「键名 + 参数」
     */
    public static String textOrArgs(String key, Object... args) {
        String full = PREFIX + key;
        try {
            if (I18n.exists(full)) {
                return Component.translatable(full, args).getString();
            }
        } catch (RuntimeException | LinkageError e) {
            // 语言表未就绪：往下走，退回带参数的键名
        }
        // 没有译文：键名 + 参数，让数据仍然可见
        StringBuilder sb = new StringBuilder(full);
        for (Object arg : args) {
            sb.append(": ").append(arg);
        }
        return sb.toString();
    }

    /**
     * 同 {@link #text(String)}，但返回 {@link MutableComponent}，可以直接链式
     * {@code .withStyle(...)}。
     * <p>为什么需要这个：{@code Component} 是只读接口，上面<b>没有</b>
     * {@code withStyle}；要改样式必须拿到 {@code MutableComponent}。
     * {@code Component.translatable} 的返回类型本来就是它，这里只是把类型收窄。
     *
     * @param key 不含前缀的键
     * @return 可翻译、可改样式的组件
     */
    public static MutableComponent mutable(String key) {
        return Component.translatable(PREFIX + key);
    }

    /**
     * 当前语言里有没有这条译文。
     *
     * <p>用来在「必须带参数」的场合先探一下：{@link Component#translatable} 找不到译文时
     * 只回键名，写在译文里的 {@code %s} 根本不会展开，参数就跟着丢了。
     * 调用方可以据此换成一条不依赖译文的退路（见 {@code LaunchMilestone}）。
     *
     * <p>和 {@link #enumText} 一样兜住异常：{@code I18n.exists} 在语言表尚未就绪时
     * 可能抛空指针，而这类调用点有些正好落在类加载路径上。
     *
     * @param key 不含前缀的键
     * @return 有译文返回 {@code true}；语言表未就绪或键不存在返回 {@code false}
     */
    public static boolean missing(String key) {
        try {
            return !I18n.exists(PREFIX + key);
        } catch (RuntimeException | LinkageError e) {
            return true;
        }
    }

    /**
     * 枚举常量的显示名：{@code verityplus.<group>.<常量名>}。
     *
     * <h3>查不到时退回常量名，而不是显示键名</h3>
     * 枚举值经常被用在表格、下拉框里，显示 {@code verityplus.column.MODEL}
     * 比显示 {@code MODEL} 难看得多。所以先查有没有这条译文，
     * 没有就用常量名本身。
     *
     * <h3>为什么要 try-catch</h3>
     * {@code I18n.exists} 在语言表尚未初始化时可能抛空指针。
     * 这类调用点有些会落在<b>类加载</b>路径上，一旦抛异常就是
     * {@code ExceptionInInitializerError}，整个类永久不可用——
     * 2026-12-12 因此让配置引导打不开过一次。所以这里兜住所有异常。
     *
     * @param group 分组，如 {@code "tier"} / {@code "column"}
     * @param name  枚举常量名
     * @return 当前语言下的显示名；没有译文或语言表未就绪时返回常量名
     */
    public static String enumText(String group, String name) {
        try {
            String full = PREFIX + group + "." + name;
            return I18n.exists(full) ? I18n.get(full) : name;
        } catch (RuntimeException | LinkageError e) {
            return name;
        }
    }

    /**
     * 选项名：{@code verityplus.option.<字段名>.label}。
     *
     * @param name Verity 的配置字段名，如 {@code "CAN_CRASH"}
     * @return 可翻译组件
     */
    public static Component optionLabel(String name) {
        return text("option." + name + ".label");
    }

    /**
     * 选项说明：{@code verityplus.option.<字段名>.desc}。
     *
     * @param name Verity 的配置字段名
     * @return 可翻译组件
     */
    public static Component optionDesc(String name) {
        return text("option." + name + ".desc");
    }
}
