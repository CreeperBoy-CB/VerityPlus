package com.cb2495.verityplus.util;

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
 *   <li>{@code verityplus.config.tab.general} —— 配置页的「常规」标签</li>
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
     * @param key 不含前缀的键，例如 {@code "config.tab.general"}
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
