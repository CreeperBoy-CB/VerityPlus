package com.cb2495.verityplus.client;

import com.cb2495.verityplus.VerityPlus;
import com.cb2495.verityplus.util.Lang;
import com.cb2495.verityplus.util.Log;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Field;
import java.util.List;

/**
 * 把主界面上的「Mod by Varmite」按钮拆成两枚：作者署名 + 汉化署名。
 *
 * <p><b>为什么要拆。</b>原按钮是 Verity 的版权署名，点击跳转作者的 YouTube 频道。
 * 汉化版之前在它后面追加了「翻译 CB2495」，于是整枚按钮承担了两个身份，
 * 点击却只通向作者——汉化者没有自己的入口。拆成两枚之后，各自跳各自的主页。
 *
 * <p><b>尺寸怎么分。</b>原按钮固定在 {@code x = width/2 - 100, y = height/4 + 48 + 72,
 * 宽 200, 高 20}（见 Verity 的 {@code TitleScreenMixin.addVarmiteButton}）。
 * 拆成两枚各占一半，中间留 4 像素间隔：
 * <pre>
 * 左：[width/2-100, width/2-2)          右：[width/2+2, width/2+100)
 * </pre>
 * 两枚合计仍然占满原来那 200 像素的横向范围。
 *
 * <p><b>为什么不靠聊天/界面翻译那套机制：</b>按钮绘制走的是
 * {@code AbstractWidget#renderScrollingString}，拿到 {@code Component} 后直接按
 * {@code FormattedCharSequence} 分段画，<b>全程不调用 {@code getString()}</b>，
 * 所以包 {@code getString()} 那种做法在这里根本不生效，只能直接换掉组件的文字。
 *
 * <p><b>左半边改文字、宽度与点击回调</b>：Verity 原来的回调是直接打开浏览器，
 * 这里换成和右半边一致的确认页（地址取自 Verity 原按钮）。<b>右半边是我们自己 new 的按钮。</b>
 */
@Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT)
public final class TitleButtonTranslator {

    private TitleButtonTranslator() {}

    /** 原文，用于认出那个按钮。 */
    private static final String EN_SIGNATURE = "Mod by Varmite";
    /** 左半边的新文字：只剩作者署名。键名不含 {@link Lang#PREFIX}。 */
    private static final String AUTHOR_KEY = "title.author";
    /** 右半边的新文字：汉化署名。键名不含 {@link Lang#PREFIX}。 */
    private static final String TRANSLATOR_KEY = "title.translator";
    /** 作者按钮的悬停提示：说明点击后会去哪里。 */
    private static final String AUTHOR_TOOLTIP_KEY = "title.author.tooltip";
    /** 汉化者按钮的悬停提示：说明点击后会去哪里。 */
    private static final String TRANSLATOR_TOOLTIP_KEY = "title.translator.tooltip";

    /** 汉化者的主页。 */
    private static final String TRANSLATOR_URL = "https://v.douyin.com/dPBYSn3elb0/";
    /** 作者的主页，与 Verity 原「Mod by Varmite」按钮打开的地址一致。 */
    private static final String AUTHOR_URL = "https://www.youtube.com/@varmite";

    /** 两枚按钮之间的间隔。 */
    private static final int GAP = 4;

    /**
     * 原署名按钮的原始宽度。
     *
     * <p>拆完之后左按钮自己只剩一半，如果每帧都拿它的宽度去算「一半的一半」，
     * 会一路缩到看不见。所以第一次见到时记下真实宽度，之后都用这个值。
     * <p>用 {@code Integer} 而不是 {@code int}：{@code null} 表示「这个界面还没见过」。
     */
    private static Integer originalWidth;

    private static boolean warned;
    private static boolean clickWarned;
    private static boolean logged;
    /** 控件清单只在第一次扫描时打一次。 */
    private static boolean dumped;
    /** 已经换过点击回调的作者按钮；弱引用，界面回收后自动清理。 */
    private static final java.util.Map<Button, Boolean> AUTHOR_CLICK_PATCHED = new java.util.WeakHashMap<>();

    /**
     * 界面初始化完成后扫一遍它的子控件。
     * <p>主界面每次打开（包括从游戏里返回）都会重新 init，
     * 所以这个钩子每次都能重新接上。
     */
    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!(screen instanceof TitleScreen)) return;
        try {
            // 界面重建时 Verity 会重新 new 一个完整宽度的按钮，这里跟着重置记忆
            originalWidth = null;
            splitSignature(screen);
        } catch (RuntimeException e) {
            warn(e);
        }
    }

    /**
     * 绘制前再扫一遍。
     * <p><b>为什么光靠 Init 不够：</b>Verity 用 Mixin 注入 {@code init()} 的末尾来添加这枚按钮，
     * 而 Forge 的 {@code ScreenEvent.Init.Post} 与它谁先执行取决于两者的注入顺序，
     * 实测我们的替换会被它之后创建的按钮盖回去。这里在每帧绘制前补一次。
     * <p>只在标题界面跑，两枚按钮都就位后就不再改动，开销可以忽略。
     */
    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        if (!(screen instanceof TitleScreen)) return;
        try {
            splitSignature(screen);
        } catch (RuntimeException e) {
            warn(e);
        }
    }

    private static void warn(RuntimeException e) {
        if (warned) return;
        warned = true;
        Log.warn("拆分主界面署名按钮时出错: " + e);
    }

    /** 遍历控件，把署名按钮拆成两枚；返回这一轮做了改动的数量。 */
    private static int splitSignature(Screen screen) {
        List<? extends GuiEventListener> children = screen.children();
        if (children == null || children.isEmpty()) return 0;

        // 首次扫描时把控件文字记下来，确认这枚按钮到底在不在里面
        if (!dumped) {
            dumped = true;
            StringBuilder sb = new StringBuilder("主界面控件文字: ");
            for (GuiEventListener c : children) {
                if (c instanceof AbstractWidget w) {
                    sb.append('[').append(w.getMessage().getString()).append(']');
                }
            }
            Log.info(sb.toString());
        }

        // 先找原按钮：可能还是英文原文，也可能是上一轮已经改过的左半边
        Button author = null;
        boolean translatorPresent = false;
        for (GuiEventListener child : children) {
            if (!(child instanceof Button button)) continue;
            Component message = button.getMessage();
            if (EN_SIGNATURE.equals(message.getString()) || isOurKey(message, AUTHOR_KEY)) {
                author = button;
            } else if (isOurKey(message, TRANSLATOR_KEY)) {
                translatorPresent = true;
            }
        }
        if (author == null) return 0;

        int changed = 0;

        // 原按钮的完整宽度：一旦拆过，左按钮自身的宽度就只剩一半，
        // 所以这里不能拿 author.getWidth() 反复算（会越算越窄），要记住最初那 200。
        Integer worked = originalWidth;
        if (worked == null || worked <= 0) {
            worked = author.getWidth();
            originalWidth = worked;
        }
        int fullX = author.getX();
        int halfWidth = (worked - GAP) / 2;

        // 右半边先挂上去——挂成功了才动左半边。
        //
        // 顺序不能反：如果先把左按钮压成一半、右按钮却因为反射失败没挂上，
        // 玩家看到的就是一枚孤零零的窄按钮，文字被挤在中间，右边空一大块。
        // （上一版就是这样，日志里一串 NoSuchFieldException: children。）
        if (!translatorPresent) {
            Button translator = Button.builder(
                            Lang.mutable(TRANSLATOR_KEY).withStyle(ChatFormatting.BOLD),
                            b -> openTranslatorLink(screen))
                    .bounds(fullX + halfWidth + GAP, author.getY(), halfWidth, author.getHeight())
                    .tooltip(Tooltip.create(Lang.text(TRANSLATOR_TOOLTIP_KEY)))
                    .build();
            if (!addWidget(screen, translator)) {
                // 加不上就原样保留：宁可看到一根完整长度的英文按钮，也不要半个空的
                return changed;
            }
            changed++;
            if (!logged) {
                logged = true;
                Log.info("已把主界面的署名按钮拆成「" + Lang.textOrArgs(AUTHOR_KEY)
                        + "」与「" + Lang.textOrArgs(TRANSLATOR_KEY) + "」");
            }
        }

        // 左半边：换文字、缩宽度。
        if (!isOurKey(author.getMessage(), AUTHOR_KEY)
                || author.getWidth() != halfWidth) {
            author.setMessage(Lang.mutable(AUTHOR_KEY).withStyle(ChatFormatting.BOLD));
            author.setWidth(halfWidth);
            author.setTooltip(Tooltip.create(Lang.text(AUTHOR_TOOLTIP_KEY)));
            changed++;
        }

        // 左半边的点击回调：Verity 原来直接打开浏览器，这里也换成确认页。
        // 只换一次；界面重建时 Verity 会 new 新按钮，新按钮不在表里，会重新换。
        if (!AUTHOR_CLICK_PATCHED.containsKey(author)) {
            AUTHOR_CLICK_PATCHED.put(author, Boolean.TRUE);
            if (setOnPress(author, b -> openAuthorLink(screen))) {
                changed++;
            }
        }

        return changed;
    }

    /**
     * 换掉按钮的点击回调。
     *
     * <p>{@code onPress} 是 {@code protected final} 字段，没有 setter，
     * 所以用反射写入。字段名同样要兼容两套：开发环境是 {@code onPress}，
     * 正式发行时是 SRG 名 {@code f_93717_}。{@code final} 对普通实例字段
     * 在 {@code setAccessible(true)} 后可以写入。
     *
     * <p>换失败不致命：按钮仍按 Verity 原回调直接打开浏览器，只是少了确认页。
     * 警告只打一次，避免每帧重试刷日志。
     *
     * @return 是否换成功
     */
    private static boolean setOnPress(Button button, Button.OnPress press) {
        try {
            field(Button.class, "onPress", "f_93717_").set(button, press);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!clickWarned) {
                clickWarned = true;
                Log.warn("替换作者按钮点击回调失败: " + e);
            }
            return false;
        }
    }

    /**
     * 这个组件的文字是否正好来自本模组的一条翻译键。
     *
     * <p>按「键名」认，而不是按当前语言渲染出来的字符串认：玩家在游戏里
     * 切换语言时，同一个按钮显示的文字会变，但键名不变，不会被误当成
     * Verity 的原始按钮再拆一次，也不会重复创建右半边按钮。
     *
     * @param message 按钮当前的文字
     * @param key     不含 {@link Lang#PREFIX} 的键
     */
    private static boolean isOurKey(Component message, String key) {
        ComponentContents contents = message.getContents();
        return contents instanceof TranslatableContents translatable
                && (Lang.PREFIX + key).equals(translatable.getKey());
    }

    /**
     * 点「CB2495 译者」时打开译者的链接。
     *
     * <h3>为什么先弹确认页</h3>
     * 这枚按钮就在主界面上，紧挨着「单人游戏」「多人游戏」——
     * 误点的代价是浏览器被拉到前台、游戏切到后台。
     * 聊天栏里的链接走原版 {@code OPEN_URL}，那条分支自带确认框；
     * 这里是按钮回调，没有可点文本，所以直接调原版同一个确认页，
     * 两边行为一致，也顺便拿到了原版自带的「复制链接」与撤销选项。
     *
     * <p>确认页的 {@code parent} 传进来的是<b>这个主界面</b>：
     * 取消之后回到原处，而不是把玩家扔到别的地方。
     *
     * @param screen 当前主界面
     */
    private static void openTranslatorLink(Screen screen) {
        ConfirmLinkScreen.confirmLinkNow(TRANSLATOR_URL, screen, false);
    }

    /**
     * 点「制作 Varmite」时先弹确认页，再打开作者的频道。
     *
     * <p>与 {@link #openTranslatorLink(Screen)} 用同一个确认页：按钮紧挨着主菜单
     * 的常用按钮，误点会把浏览器拉到前台、游戏切后台，所以两边都先确认。
     *
     * @param screen 当前主界面
     */
    private static void openAuthorLink(Screen screen) {
        ConfirmLinkScreen.confirmLinkNow(AUTHOR_URL, screen, false);
    }

    /**
     * 把控件挂到界面上。
     *
     * <p>{@link Screen} 的 {@code addRenderableWidget} / {@code addWidget} 都是
     * {@code protected}，外部类调不到，所以这里按它内部的顺序自己写一遍：
     * <ol>
     *   <li>{@code renderables}——绘制走的是这个列表；</li>
     *   <li>{@code children}——鼠标拾取、焦点、键盘事件走这个；</li>
     *   <li>{@code narratables}——朗读（无障碍）走这个。</li>
     * </ol>
     * 三个都填上，新按钮才会既画得出来、点得动、读屏也读得到。
     *
     * <p><b>字段名要两套都试。</b>Minecraft 的类在两个环境下名字不一样：
     * <ul>
     *   <li>开发环境（{@code runClient}）经 {@code fg.deobf} 重映射，是 official 名
     *       ——{@code children}、{@code narratables}、{@code renderables}；</li>
     *   <li>正式发行时游戏里跑的是 SRG 名——{@code f_96540_}、{@code f_169368_}、
     *       {@code f_169369_}。</li>
     * </ul>
     * 只写一套的话，另一套环境下就是 {@code NoSuchFieldException}，
     * 按钮干脆加不进去（既不显示也点不动）。所以这里按「official 名 → SRG 名」的顺序试。
     * 注意 {@code renderables}（{@code f_169369_}）是 public 的，直接访问即可。
     */
    @SuppressWarnings("unchecked")
    private static boolean addWidget(Screen screen, Button widget) {
        try {
            ((List<Object>) list(screen, "renderables", "f_169369_")).add(widget);
            ((List<Object>) list(screen, "children", "f_96540_")).add(widget);
            ((List<Object>) list(screen, "narratables", "f_169368_")).add(widget);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.warn("往主界面添加汉化署名按钮失败: " + e);
            return false;
        }
    }

    /** 缓存反射到的字段，避免每帧都去 {@code getDeclaredField}。 */
    private static final java.util.Map<String, Field> FIELDS = new java.util.HashMap<>();

    /**
     * 按「official 名 → SRG 名」的顺序找字段，返回它的值。
     *
     * @param official 开发环境下的字段名
     * @param srg      正式发行时游戏里跑的字段名
     */
    private static Object list(Screen screen, String official, String srg)
            throws ReflectiveOperationException {
        Field field = field(Screen.class, official, srg);
        return field.get(screen);
    }

    /** 取指定类的字段，两种命名都试，取到就缓存。 */
    private static Field field(Class<?> owner, String official, String srg)
            throws NoSuchFieldException {
        String cacheKey = owner.getName() + "|" + official + "|" + srg;
        Field cached = FIELDS.get(cacheKey);
        if (cached != null) return cached;

        Field field;
        try {
            field = owner.getDeclaredField(official);
        } catch (NoSuchFieldException notOfficial) {
            // 正式发行环境：只有 SRG 名
            field = owner.getDeclaredField(srg);
        }
        field.setAccessible(true);
        FIELDS.put(cacheKey, field);
        return field;
    }
}
