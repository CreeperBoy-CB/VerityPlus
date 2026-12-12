package com.cb2495.verityplus.guide;

import com.cb2495.verityplus.util.Lang;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * 引导流程里的固定文案。
 *
 * <h3>为什么单独放一处</h3>
 * 同一句话在界面与面板之间有两份拷贝时，改一边忘另一边会以「只在某一步是旧文案」
 * 这种很难发现的方式出错——第 3 步的表格注解就踩过这个坑
 * （屏幕那边写了一份、面板里又写了一份）。这里集中一处，
 * 需要跨包使用的就是 {@code public}。
 *
 * <h3>为什么从常量改成了方法</h3>
 * 常量在<b>类加载时</b>求值。若在字段初始化里就调 {@code Lang.text(...)}，
 * 那会发生在语言表加载之前，拿到的永远是键名。
 * 改成方法后每次调用都现取，语言切换后也能跟上。
 * <p>文案本身在 {@code assets/verityplus/lang/zh_cn.json}，改字不用动代码。
 */
public final class GuideTexts {

    private GuideTexts() {}

    /** 第 1 步正文：选提供商。 */
    public static Component providerQuestion() {
        return Lang.text("guide.question.provider");
    }

    /** 第 2 步正文：填 API Key。 */
    public static Component apiKeyQuestion() {
        return Lang.text("guide.question.api_key");
    }

    /** 第 3 步正文：选模型。 */
    public static Component modelQuestion() {
        return Lang.text("guide.question.model");
    }

    // ---------- 第 3 步表格的固定文案 ----------

    /** 表格第 0 行：还没选。 */
    public static String placeholderLabel() {
        return Lang.text("guide.table.placeholder").getString();
    }

    /** 表格最后一行。 */
    public static String customLabel() {
        return Lang.text("guide.table.custom").getString();
    }

    /** 自定义输入框的提示。 */
    public static MutableComponent customHint() {
        return Lang.mutable("guide.table.custom_hint");
    }

    /** 搜索框的提示。 */
    public static MutableComponent searchHint() {
        return Lang.mutable("guide.table.search_hint");
    }

    /** 搜索按钮上的字。放大镜符号不翻译，各语言通用。 */
    public static final String SEARCH_SYMBOL = "\uD83D\uDD0D";

    /** 表格左下角外侧的第一行注解。 */
    public static Component noteCapability() {
        return Lang.text("guide.table.note_capability");
    }

    /** 表格左下角外侧的第二行注解。 */
    public static Component notePrice() {
        return Lang.text("guide.table.note_price");
    }

    /**
     * 基础模式（两行预设）下方的注解。
     * <p>与 {@link #notePrice()} 相比只差开头：基础模式没有注1，写成「注2」会让人
     * 以为上面还有一条注1没显示出来。
     */
    public static Component notePriceBasic() {
        return Lang.text("guide.table.note_price_basic");
    }
}
