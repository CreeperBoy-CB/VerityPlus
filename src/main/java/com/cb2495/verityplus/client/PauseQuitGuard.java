package com.cb2495.verityplus.client;

import com.cb2495.verityplus.VerityPlus;
import com.cb2495.verityplus.tools.VerityPlusTools;
import com.cb2495.verityplus.util.Lang;
import com.cb2495.verityplus.util.Log;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import varmite.verity.event.WorldSpawnData;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 拦截暂停界面里的「保存并退出到标题画面」按钮，按当前情况用 Verity 的口吻劝阻。
 *
 * <h3>怎么拦</h3>
 * 单人模式的暂停界面是原版 {@link PauseScreen}，底部那枚按钮的本地化键是
 * {@code menu.returnToMenu}。在 {@code ScreenEvent.Init.Post} 里找到它，把
 * {@code Button#onPress} 换成我们自己的回调（和主界面署名按钮同一套反射写法）。
 * 它和「退出到标题」的顺序是：原版回调会先置灰按钮、再走原版 {@code onDisconnect}；
 * 我们接管期间不调用原回调，所以不会退出、按钮也不会置灰。
 * 按钮闪避后会压到暂停界面的其他按钮上，所以还在鼠标按下前抢一层拦截：只要鼠标
 * 落在它当前矩形内，就由我们直接处理并取消事件，不会点到它下面的其他按钮。
 *
 * <h3>三种情况（demon 在场优先）</h3>
 * <ol>
 *   <li><b>情况 3</b>：当前有存活的 active demon；</li>
 *   <li><b>情况 1</b>：Karma &ge; 8；</li>
 *   <li><b>情况 2</b>：Karma &lt; 8。</li>
 * </ol>
 *
 * <h3>点击节奏</h3>
 * 同一个暂停界面里前三次点击依次播放该情况的三句文案（line1、line2、line3），
 * 之后每次点击都循环显示第四句（loop），并且不再放行退出。每次点击都会显示
 * 对应文案并从头计时 3.5 秒（前 1.5 秒是动画阶段，之后文案再保留 2 秒）。
 * <ul>
 *   <li><b>demon 在场（情况 3）</b>：按钮留在原地，闪红并抖动 1.5 秒；</li>
 *   <li><b>其余两种情况</b>：按钮不闪红也不抖动，而是沿远离鼠标的随机方向快速
 *       移动 70~150 像素（约 0.24 秒缓出），停在屏幕范围内。</li>
 * </ul>
 * 点击累计到各自的次数上限（情况 1 为 30 次、情况 2 为 20 次、情况 3 为 15 次）后，
 * 按钮在当前所在位置直接消失，原位置改为永久显示最终文案（情况 1 黄字、情况 2 红字、
 * 情况 3 加粗红字并轻微抖动）。消失瞬间文案就出现；原地还会绘制一个红框、半透明
 * 红底的临时按钮：先用 0.2 秒变亮，随后立即碎裂成一批随机形状和大小的红色碎块，
 * 各自以不同的加速度掉出屏幕；情况 3 另外在原来按钮的整块矩形内铺满
 * 缓慢移动的半透明红色血滴粒子。
 * <p>消失和碎裂的那一刻，最终文案、临时按钮、碎块、血滴都在按钮当时所在的位置；
 * 之后重新打开暂停界面时，最终文案与血滴改为显示在当前布局的原版退出按钮位置，
 * 不受记住的闪避位置影响。
 * <p>关闭暂停界面后会记住按钮最后的静止位置以及是否已经消失（含消失时的情况）；
 * 下次打开暂停界面时按记忆复原：位置照旧，消失的继续消失并显示最终文案/粒子，
 * 但点击次数不保留，未消失时从第 1 句重新计数。离开当前世界时清掉这些记忆。
 * 只有拿不到单人服务器数据时才放行原版回调（正常单人暂停界面不会出现）。
 * 另外，如果 Verity 调用了 {@code allow_player_to_leave} 工具授权某个玩家，
 * 该玩家在授权后的 1 分钟内点击这枚按钮会直接退出，不受劝阻拦截；这次授权
 * 用过一次就立即撤销（计时停止并回锁），玩家离开世界时也会清掉，不会带到别的存档。
 *
 * <h3>显示</h3>
 * 文案取自语言文件的
 * {@code verityplus.pause.quit_guard.<high|low|demon>.line1~3/loop}，不再附加
 * 任何测试编号。
 * <ul>
 *   <li><b>demon 在场（情况 3）</b>：沿用原行为——清空按钮原文，把红字画在按钮
 *       正中央，按钮矩形上叠加脉动的红色半透明填充和红边；3.5 秒后恢复按钮原文。</li>
 *   <li><b>其余两种情况</b>：按钮原文保持原样，文案显示在鼠标指针正上方的
 *       半透明黑色遮罩上；Karma &lt; 8 用红字，否则用白字；跟随鼠标，3.5 秒后消失。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT)
public final class PauseQuitGuard {

    private PauseQuitGuard() {}

    /** 单人模式下那枚按钮的本地化键（「保存并退出到标题画面」）。 */
    private static final String QUIT_KEY = "menu.returnToMenu";

    /** 每种情况前三句按点击次数取 line1~3，第 4 次起取 loop。 */
    private static final int LOOP_CLICK = 4;

    /** 每次点击后抖动 + 闪红的时长（毫秒）。 */
    private static final long SHAKE_MS = 1500L;

    /** 抖动结束后红字继续保留的时长（毫秒）；到点后恢复按钮原文。 */
    private static final long HOLD_MS = 2000L;

    /** 文案与动画的总时长：动画 1.5 秒 + 文案保留 2 秒。 */
    private static final long DISPLAY_MS = SHAKE_MS + HOLD_MS;

    /** 非 demon 情况下按钮闪避鼠标的滑动时长（毫秒）。 */
    private static final long DODGE_MS = 240L;

    /** 临时按钮先变亮的时长（毫秒）。 */
    private static final long GHOST_BRIGHTEN_MS = 200L;
    /** 临时按钮变亮结束后立即碎裂的时刻（毫秒）。 */
    private static final long SHATTER_MS = GHOST_BRIGHTEN_MS;

    /** 三种情况各自点满多少次后按钮消失。下标 = 情况号（1/2/3）。 */
    private static final int[] VANISH_CLICKS = {0, 30, 20, 15};

    /** 暂停界面的一次打开过程（同一个 Screen 实例，窗口缩放重建控件也保持计数）。 */
    private static final class Session {
        /** 当前被接管的按钮；null 表示还没接管成功。 */
        Button button;
        /** 原版按钮回调，第四次点击或不在阶段时放行用。 */
        Button.OnPress original;
        /** 已经点击过几次；达到 {@link #LOOP_CLICK} 后一直保持循环文案。 */
        int clicks;
        /** 最近一次点击时的情况号（1 Karma ≥ 8 / 2 Karma < 8 / 3 demon 在场）。 */
        int kind;
        /** 是否已经点满次数、按钮已消失并留下最终文案。 */
        boolean vanished;
        /** 按钮消失的时刻（毫秒），用于血滴粒子与红字抖动的时间基准。 */
        long vanishStart;
        /** 按钮消失时中心的 GUI 坐标；最终文案和粒子就留在这里。 */
        int vanishX;
        int vanishY;
        /** 按钮消失时的宽高，用来把血滴铺满原来那块矩形并绘制红框临时按钮。 */
        int vanishWidth;
        int vanishHeight;
        /** 碎裂后的碎块参数，在按钮消失时生成。 */
        Fragment[] fragments;
        /** 本次动画开始时刻（毫秒）；-1 表示没在动画。 */
        long animStart = -1L;
        /** 按钮原本的文字；demon 情况把文字画到按钮上之前先清空，显示结束后恢复。 */
        Component originalMessage;
        /** 最近一帧的鼠标位置（GUI 坐标），用于闪避方向和气泡定位。 */
        int mouseX;
        int mouseY;
        /** 按钮是否正在闪避；以及这次闪避的起止坐标与开始时刻。 */
        boolean dodgeActive;
        long dodgeStart;
        int dodgeFromX;
        int dodgeFromY;
        int dodgeToX;
        int dodgeToY;
        /** 按钮静止时的位置（闪避结束后的落点）；抖动只做临时偏移。 */
        int baseX;
        int baseY;
        /** 当前暂停界面布局里退出按钮原本的位置（左上角）；消失动画和最终文案固定在这里。 */
        int homeX;
        int homeY;
        boolean moved;
    }

    /** 按暂停界面实例记状态；界面关掉后弱引用自动清理。 */
    private static final Map<Screen, Session> SESSIONS = new WeakHashMap<>();

    /** 跨暂停界面记住的按钮静止位置（左上角 GUI 坐标）；{@link Integer#MIN_VALUE} 表示还没记过。 */
    private static int rememberedX = Integer.MIN_VALUE;
    private static int rememberedY = Integer.MIN_VALUE;
    /** 跨暂停界面记住的「按钮是否已经消失」以及消失时的情况号。 */
    private static boolean rememberedVanished;
    private static int rememberedKind;
    /** 已经处理过的授权序号；授权成功后会变化，需要把退出按钮还原到原版默认位置。 */
    private static long handledGrantSerial;

    /** 反射到的字段缓存：official 名 / SRG 名两套。 */
    private static final Map<String, Field> FIELDS = new HashMap<>();

    private static boolean warned;
    /** 只在每个存档第一次接管按钮时打一行日志。 */
    private static boolean hookedLogged;

    /** 暂停界面初始化后找到退出按钮并接管它的点击。 */
    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen screen)) return;
        try {
            ensureHooked(screen);
        } catch (RuntimeException e) {
            warn(e);
        }
    }

    /** 玩家断开当前存档/世界时，把尚未用完的离开授权清掉，避免带到别的存档。 */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        VerityPlusTools.revoke();
        // 离开世界后忘掉按钮位置与消失状态，新进入的世界重新开始。
        rememberedX = Integer.MIN_VALUE;
        rememberedY = Integer.MIN_VALUE;
        rememberedVanished = false;
        rememberedKind = 0;
    }

    /**
     * 鼠标按下前抢先拦截：鼠标落在「保存并退出」按钮当前矩形内时，直接交给我们的
     * 退出逻辑处理并取消原版事件。
     * <p>按钮闪避后可能压住暂停界面的其他按钮，而原版按控件添加顺序派发点击，
     * 不抢这一层的话玩家点到的可能是它下面的按钮。
     */
    @SubscribeEvent
    public static void onMouseButtonPressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != 0) return;
        if (!(event.getScreen() instanceof PauseScreen screen)) return;
        try {
            Session session = ensureHooked(screen);
            if (session == null || session.button == null) return;
            Button button = session.button;
            if (!button.active || !button.visible) return;
            int x = button.getX();
            int y = button.getY();
            int width = button.getWidth();
            int height = button.getHeight();
            double mouseX = event.getMouseX();
            double mouseY = event.getMouseY();
            if (mouseX < x || mouseX >= x + width || mouseY < y || mouseY >= y + height) return;

            // 取消原版派发，改由我们的退出拦截逻辑处理这次点击。
            event.setCanceled(true);
            handleQuit(screen, button);
        } catch (RuntimeException e) {
            warn(e);
        }
    }

    /** 绘制前：动画期间临时移动按钮坐标，同时保证按钮已经被接管。 */
    @SubscribeEvent
    public static void onScreenRenderPre(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof PauseScreen screen)) return;
        try {
            Session session = ensureHooked(screen);
            if (session == null) return;
            long now = System.currentTimeMillis();
            if (session.animStart >= 0 && now - session.animStart >= DISPLAY_MS) {
                // 显示结束：把按钮原本的文字恢复回去（非 demon 时本来就没改，设置一次也无妨）。
                if (session.originalMessage != null) {
                    session.button.setMessage(session.originalMessage);
                }
                session.animStart = -1L;
            }
            if (session.dodgeActive) {
                // 非 demon 情况：用缓出曲线快速滑到新落点，落点成为按钮新的静止位置。
                float progress = Math.min(1.0f, (float) (now - session.dodgeStart) / DODGE_MS);
                float eased = 1.0f - (float) Math.pow(1.0f - progress, 3.0);
                int x = Math.round(session.dodgeFromX
                        + (session.dodgeToX - session.dodgeFromX) * eased);
                int y = Math.round(session.dodgeFromY
                        + (session.dodgeToY - session.dodgeFromY) * eased);
                session.button.setX(x);
                session.button.setY(y);
                if (progress >= 1.0f) {
                    session.dodgeActive = false;
                    session.baseX = session.dodgeToX;
                    session.baseY = session.dodgeToY;
                    session.button.setX(session.baseX);
                    session.button.setY(session.baseY);
                    // 记住闪避后的静止位置，下次打开暂停界面时按钮停在这里。
                    rememberedX = session.baseX;
                    rememberedY = session.baseY;
                }
                session.moved = false;
                return;
            }
            long elapsed = session.animStart < 0 ? -1L : now - session.animStart;
            boolean shaking = session.kind == 3 && elapsed >= 0 && elapsed < SHAKE_MS;
            if (shaking) {
                float progress = (float) elapsed / SHAKE_MS;
                // 抖动幅度从 5 像素衰减到 0；大约 14 Hz，横向为主、纵向约为一半。
                float amplitude = 5.0f * (1.0f - progress * progress);
                double phase = elapsed / 1000.0 * Math.PI * 2.0 * 14.0;
                int dx = Math.round(amplitude * (float) Math.sin(phase));
                int dy = Math.round(amplitude * 0.5f * (float) Math.cos(phase * 1.7));
                session.button.setX(session.baseX + dx);
                session.button.setY(session.baseY + dy);
                session.moved = true;
            } else if (session.moved) {
                session.button.setX(session.baseX);
                session.button.setY(session.baseY);
                session.moved = false;
            }
        } catch (RuntimeException e) {
            warn(e);
        }
    }

    /** 绘制后：在鼠标上方显示黑底白字提示，demon 在场时叠加闪红，然后还原抖动坐标。 */
    @SubscribeEvent
    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof PauseScreen screen)) return;
        try {
            Session session = SESSIONS.get(screen);
            if (session == null || session.button == null) return;
            Button button = session.button;
            GuiGraphics graphics = event.getGuiGraphics();
            // 记住鼠标位置，供闪避方向与提示气泡定位使用。
            session.mouseX = event.getMouseX();
            session.mouseY = event.getMouseY();
            int x = button.getX();
            int y = button.getY();
            int width = button.getWidth();
            int height = button.getHeight();

            long elapsed = session.animStart < 0 ? -1L : System.currentTimeMillis() - session.animStart;
            boolean displaying = elapsed >= 0 && elapsed < DISPLAY_MS;
            // 只有 demon 在场（情况 3）的按钮才闪红；另外两种情况只闪避鼠标。
            if (displaying && session.kind == 3 && elapsed < SHAKE_MS) {
                // 约 6 Hz 的红色脉动：填充透明度 70~210，外加 1 像素红边。
                float pulse = 0.5f + 0.5f * (float) Math.sin(
                        elapsed / 1000.0 * Math.PI * 2.0 * 6.0);
                int alpha = (int) (70 + 140 * pulse);
                graphics.fill(x, y, x + width, y + height, (alpha << 24) | 0x00FF2020);
                graphics.renderOutline(x - 1, y - 1, width + 2, height + 2, 0xFFFF3030);
            }

            if (displaying && session.clicks > 0) {
                Component message = Lang.mutable(lineKey(session.kind, session.clicks));
                Font font = Minecraft.getInstance().font;
                if (session.kind == 3) {
                    // demon 在场：沿用原行为，红字直接显示在按钮正中央（按钮原文已被清空）。
                    int textY = y + (height - 8) / 2;
                    graphics.drawCenteredString(font, message, x + width / 2, textY, 0xFFFF4D4D);
                } else {
                    // 非 demon：提示跟着鼠标走，在指针正上方画半透明黑色遮罩；
                    // Karma < 8（情况 2）用红字，Karma ≥ 8（情况 1）用白字。
                    int boxWidth = font.width(message) + 8;
                    int boxHeight = 12;
                    int boxX = Mth.clamp(session.mouseX - boxWidth / 2, 2,
                            Math.max(2, screen.width - boxWidth - 2));
                    int boxY = Math.max(2, session.mouseY - 18);
                    graphics.fill(boxX, boxY, boxX + boxWidth, boxY + boxHeight, 0xA0000000);
                    int textColor = session.kind == 2 ? 0xFFFF4D4D : 0xFFFFFFFF;
                    graphics.drawCenteredString(font, message, boxX + boxWidth / 2, boxY + 2, textColor);
                }
            }

            if (session.vanished) {
                long now = System.currentTimeMillis();
                long since = now - session.vanishStart;
                if (session.kind == 3) {
                    drawBloodBlobs(graphics, session, now);
                }
                if (since < SHATTER_MS) {
                    drawGhostButton(graphics, session, since);
                } else {
                    drawShatterFragments(graphics, screen, session, since - SHATTER_MS);
                }
                drawFinalMessage(graphics, screen, session, now);
            }

            if (session.moved) {
                button.setX(session.baseX);
                button.setY(session.baseY);
                session.moved = false;
            }
        } catch (RuntimeException e) {
            warn(e);
        }
    }

    /**
     * 保证这个暂停界面的退出按钮已经被我们接管；返回当前会话。
     * <p>Init.Post 之后每一帧绘制前都会调用一次：正常情况下只是找到按钮、判断
     * 是不是同一实例后立刻返回；窗口缩放会重建按钮控件，这里会重新接管并保留点击计数。
     */
    private static Session ensureHooked(Screen screen) {
        // Verity 刚通过工具解锁了退出：忘掉记住的位置/消失状态，并把当前界面里的按钮
        // 也还原到原版默认位置、恢复显示和可点击。下次打开的暂停界面同样如此。
        long grantSerial = VerityPlusTools.grantSerial();
        if (grantSerial != handledGrantSerial) {
            handledGrantSerial = grantSerial;
            rememberedX = Integer.MIN_VALUE;
            rememberedY = Integer.MIN_VALUE;
            rememberedVanished = false;
            rememberedKind = 0;
            for (Session existing : SESSIONS.values()) {
                resetSessionToHome(existing);
            }
        }

        // 按钮被我们清空文字后就不再匹配 menu.returnToMenu，所以已经接管且还在
        // 界面控件里的那枚按钮直接按实例认，不能每帧重新按文案键去找。
        Session session = SESSIONS.get(screen);
        if (session != null && session.button != null && isChild(screen, session.button)) {
            return session;
        }

        Button quit = findQuitButton(screen);
        if (quit == null) return null;
        if (session == null) {
            session = new Session();
            SESSIONS.put(screen, session);
        }

        Button.OnPress original = readOnPress(quit);
        if (original == null) return session;
        if (!writeOnPress(quit, button -> handleQuit(screen, button))) return session;

        session.button = quit;
        session.original = original;
        session.originalMessage = quit.getMessage();
        session.moved = false;
        session.dodgeActive = false;

        // 原版布局位置固定记下来，消失后的文案/动画都留在这里。
        int homeX = quit.getX();
        int homeY = quit.getY();
        session.homeX = homeX;
        session.homeY = homeY;

        // 把控件放到记住的静止位置；第一次见到（或刚清过记忆）就用原版位置。
        int x = homeX;
        int y = homeY;
        if (rememberedX != Integer.MIN_VALUE) {
            x = Mth.clamp(rememberedX, 2, Math.max(2, screen.width - quit.getWidth() - 2));
            y = Mth.clamp(rememberedY, 2, Math.max(2, screen.height - quit.getHeight() - 2));
            rememberedX = x;
            rememberedY = y;
            quit.setX(x);
            quit.setY(y);
        }
        session.baseX = x;
        session.baseY = y;

        if (session.vanished) {
            // 同一次暂停界面里窗口缩放重建控件：保持消失，文案/动画仍留在按钮消失时的位置。
            quit.active = false;
            quit.visible = false;
        } else if (rememberedVanished) {
            // 上次关闭暂停界面时按钮已经消失：新开的暂停界面直接复原为消失状态，
            // 不恢复点击次数；最终文案与血滴固定显示在原版退出按钮的默认位置。
            session.vanished = true;
            session.kind = rememberedKind;
            session.clicks = 0;
            session.vanishX = homeX + quit.getWidth() / 2;
            session.vanishY = homeY + quit.getHeight() / 2;
            session.vanishWidth = quit.getWidth();
            session.vanishHeight = quit.getHeight();
            // 跳过临时按钮变亮/碎裂，直接显示最终状态。
            session.vanishStart = System.currentTimeMillis() - SHATTER_MS;
            session.fragments = null;
            session.animStart = -1L;
            quit.active = false;
            quit.visible = false;
        } else if (session.clicks > 0 && session.kind == 3 && session.animStart >= 0
                && System.currentTimeMillis() - session.animStart < DISPLAY_MS) {
            // demon 情况的按钮原文还在隐藏期时，把新控件也清空，继续由我们的红字显示。
            quit.setMessage(Component.empty());
        }
        if (!hookedLogged) {
            hookedLogged = true;
            Log.info("[PauseQuitGuard] QUIT_BUTTON_HOOKED");
        }
        return session;
    }

    /** 把一次暂停界面会话里的退出按钮恢复到原版默认位置、重新显示、可以点击。 */
    private static void resetSessionToHome(Session session) {
        if (session.button == null) return;
        session.vanished = false;
        session.clicks = 0;
        session.kind = 0;
        session.animStart = -1L;
        session.vanishStart = 0L;
        session.fragments = null;
        session.dodgeActive = false;
        session.moved = false;
        session.baseX = session.homeX;
        session.baseY = session.homeY;
        session.button.setX(session.homeX);
        session.button.setY(session.homeY);
        if (session.originalMessage != null) {
            session.button.setMessage(session.originalMessage);
        }
        session.button.active = true;
        session.button.visible = true;
    }

    /** 这个按钮还是不是当前界面的控件；窗口缩放重建控件后旧实例会不在列表里。 */
    private static boolean isChild(Screen screen, Button button) {
        var children = screen.children();
        if (children == null) return false;
        for (var child : children) {
            if (child == button) return true;
        }
        return false;
    }

    /** 找到暂停界面里文字键为 {@code menu.returnToMenu} 的按钮。 */
    private static Button findQuitButton(Screen screen) {
        var children = screen.children();
        if (children == null) return null;
        for (var child : children) {
            if (!(child instanceof Button button)) continue;
            Component message = button.getMessage();
            if (message == null) continue;
            ComponentContents contents = message.getContents();
            if (contents instanceof TranslatableContents translatable
                    && QUIT_KEY.equals(translatable.getKey())) {
                return button;
            }
        }
        return null;
    }

    /** 玩家点击了退出按钮。 */
    private static void handleQuit(Screen screen, Button button) {
        Session session = SESSIONS.get(screen);
        if (session == null || session.button != button || session.original == null) return;

        // Verity 通过工具临时放行：被授权的玩家在 1 分钟窗口内直接按原版逻辑退出。
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null
                && VerityPlusTools.mayLeave(minecraft.player.getGameProfile().getName())) {
            // 这次放行用过即作废，计时停止并回锁，不能带到下一个存档。
            VerityPlusTools.revoke();
            Log.info("[PauseQuitGuard] QUIT_ALLOWED | granted by tool | player="
                    + minecraft.player.getGameProfile().getName());
            session.original.onPress(button);
            return;
        }

        int kind = currentCase();
        if (kind <= 0) {
            // 拿不到单人存档数据（例如不是在本地存档里）：保持原版行为，直接退出。
            Log.info("[PauseQuitGuard] QUIT_ALLOWED | no local save data");
            session.original.onPress(button);
            return;
        }
        session.clicks++;
        session.kind = kind;
        long now = System.currentTimeMillis();
        if (session.clicks >= VANISH_CLICKS[kind]) {
            // 点满次数：按钮在当前所在位置消失，原地留下最终文案（demon 另有血滴粒子）。
            session.dodgeActive = false;
            session.baseX = button.getX();
            session.baseY = button.getY();
            // 消失和碎裂的那一刻，最终文案与动画留在按钮当时所在的位置。
            session.vanishX = button.getX() + button.getWidth() / 2;
            session.vanishY = button.getY() + button.getHeight() / 2;
            session.vanishWidth = button.getWidth();
            session.vanishHeight = button.getHeight();
            prepareFragments(session);
            session.vanished = true;
            session.vanishStart = now;
            session.animStart = -1L;
            session.moved = false;
            rememberedX = button.getX();
            rememberedY = button.getY();
            rememberedVanished = true;
            rememberedKind = kind;
            button.active = false;
            button.visible = false;
            Log.info("[PauseQuitGuard] QUIT_BUTTON_VANISHED | case=" + kind
                    + " | click=" + session.clicks);
            return;
        }
        session.animStart = now;
        if (kind == 3) {
            // demon 在场：沿用原行为，按钮留在原地，原文清空、红字画在按钮上，闪红抖动。
            // 若上一种情况的闪避正在进行，先停到目标位置。
            if (session.dodgeActive) {
                session.dodgeActive = false;
                session.baseX = session.dodgeToX;
                session.baseY = session.dodgeToY;
                session.button.setX(session.baseX);
                session.button.setY(session.baseY);
                rememberedX = session.baseX;
                rememberedY = session.baseY;
            }
            button.setMessage(Component.empty());
        } else {
            // demon 不在场：恢复按钮原文（若之前被 demon 情况清空过），
            // 不闪红不抖动，只让按钮朝远离鼠标的随机方向快速闪开。
            if (session.originalMessage != null) {
                button.setMessage(session.originalMessage);
            }
            startDodge(screen, session, button);
        }
        Log.info("[PauseQuitGuard] QUIT_BLOCKED | case=" + kind
                + " | click=" + session.clicks + (session.clicks >= LOOP_CLICK ? " (loop)" : ""));
    }

    /** 最终文案的键名（不含 {@link Lang#PREFIX}）。 */
    private static String finalKey(int kind) {
        String set = switch (kind) {
            case 3 -> "demon";
            case 2 -> "low";
            default -> "high";
        };
        return "pause.quit_guard." + set + ".final";
    }

    /** 按钮消失后留在原地的最终文案：情况 1 黄字、情况 2 红字、情况 3 加粗红字并轻微抖动。 */
    private static void drawFinalMessage(GuiGraphics graphics, Screen screen, Session session, long now) {
        MutableComponent message = Lang.mutable(finalKey(session.kind));
        int color;
        if (session.kind == 3) {
            message = message.withStyle(ChatFormatting.BOLD);
            color = 0xFFFF3B3B;
        } else if (session.kind == 2) {
            color = 0xFFFF4D4D;
        } else {
            color = 0xFFFFD54D;
        }
        Font font = Minecraft.getInstance().font;
        int textWidth = font.width(message);
        int centerX = Mth.clamp(session.vanishX, textWidth / 2 + 4,
                Math.max(textWidth / 2 + 4, screen.width - textWidth / 2 - 4));
        int topY = session.vanishY - 4;
        if (session.kind == 3) {
            // 轻微抖动：±1.5 像素，约 7/9 Hz。
            double t = (now - session.vanishStart) / 1000.0;
            centerX += (int) Math.round(1.5 * Math.sin(t * Math.PI * 2.0 * 7.0));
            topY += (int) Math.round(1.0 * Math.cos(t * Math.PI * 2.0 * 9.0));
        }
        graphics.drawCenteredString(font, message, centerX, topY, color);
    }

    /**
     * 按钮消失后原地绘制的红框临时按钮：红色边框 + 半透明红色填充。
     * 0.2 秒内变亮，然后由 {@link #drawShatterFragments} 接管碎裂动画。
     */
    private static void drawGhostButton(GuiGraphics graphics, Session session, long since) {
        // 0.2 秒内从 0.55 变亮到 1.0。
        float brightness = 0.55f + 0.45f * ((float) since / GHOST_BRIGHTEN_MS);
        int left = session.vanishX - session.vanishWidth / 2;
        int top = session.vanishY - session.vanishHeight / 2;
        int width = session.vanishWidth;
        int height = session.vanishHeight;

        int fillRed = Math.round(255 * brightness);
        int fillGreenBlue = Math.round(48 * brightness);
        int fillAlpha = 150;
        graphics.fill(left, top, left + width, top + height,
                (fillAlpha << 24) | (fillRed << 16) | (fillGreenBlue << 8) | fillGreenBlue);

        int borderRed = Math.round(255 * brightness);
        int borderGreenBlue = Math.round(90 * brightness);
        int borderColor = (255 << 24) | (borderRed << 16) | (borderGreenBlue << 8) | borderGreenBlue;
        graphics.renderOutline(left - 1, top - 1, width + 2, height + 2, borderColor);
    }

    /** 一块碎块的参数：矩形范围内的初始位置、大小、随机形状、颜色、初速度与加速度。 */
    private static final class Fragment {
        float x;
        float y;
        float width;
        float height;
        float velocityX;
        float velocityY;
        float acceleration;
        int color;
        int shape;
    }

    /** 在按钮消失（或窗口缩放重建）时，按原按钮矩形生成一批随机碎块。 */
    private static void prepareFragments(Session session) {
        Random random = new Random(0x5EED5EEDL ^ (session.kind * 31L)
                ^ ((long) session.vanishWidth << 16) ^ session.vanishHeight);
        int left = session.vanishX - session.vanishWidth / 2;
        int top = session.vanishY - session.vanishHeight / 2;
        int count = 30;
        Fragment[] fragments = new Fragment[count];
        for (int i = 0; i < count; i++) {
            Fragment fragment = new Fragment();
            fragment.width = 3.0f + random.nextFloat() * 11.0f;
            fragment.height = 2.0f + random.nextFloat() * 7.0f;
            fragment.x = left + random.nextFloat() * Math.max(0.0f, session.vanishWidth - fragment.width);
            fragment.y = top + random.nextFloat() * Math.max(0.0f, session.vanishHeight - fragment.height);

            // 初始冲量：方向从按钮中心指向碎块中心，初速度大小随距离变大；
            // 再叠加轻微的方向噪声（约 ±10°）和力度噪声（约 ±15%）。
            double dx = fragment.x + fragment.width / 2.0 - session.vanishX;
            double dy = fragment.y + fragment.height / 2.0 - session.vanishY;
            double distance = Math.hypot(dx, dy);
            double maxDistance = Math.max(1.0,
                    Math.hypot(session.vanishWidth / 2.0, session.vanishHeight / 2.0));
            double normalized = Math.min(1.0, distance / maxDistance);
            double angle = distance < 1.0e-3
                    ? random.nextDouble() * Math.PI * 2.0
                    : Math.atan2(dy, dx);
            angle += (random.nextDouble() * 2.0 - 1.0) * 0.18;
            double speed = (40.0 + 120.0 * normalized) * (0.85 + random.nextDouble() * 0.30);
            fragment.velocityX = (float) (Math.cos(angle) * speed);
            fragment.velocityY = (float) (Math.sin(angle) * speed);
            fragment.acceleration = 180.0f + random.nextFloat() * 320.0f;
            int red = 130 + random.nextInt(100);
            int greenBlue = 16 + random.nextInt(28);
            int alpha = 160 + random.nextInt(80);
            fragment.color = (alpha << 24) | (red << 16) | (greenBlue << 8) | greenBlue;
            fragment.shape = random.nextInt(4);
            fragments[i] = fragment;
        }
        session.fragments = fragments;
    }

    /** 碎裂后的碎块：按各自的初速度和加速度下落，直到掉出屏幕。 */
    private static void drawShatterFragments(GuiGraphics graphics, Screen screen, Session session,
                                             long sinceShatterMs) {
        Fragment[] fragments = session.fragments;
        if (fragments == null) return;
        double t = sinceShatterMs / 1000.0;
        for (Fragment fragment : fragments) {
            double x = fragment.x + fragment.velocityX * t;
            double y = fragment.y + fragment.velocityY * t + 0.5 * fragment.acceleration * t * t;
            if (y > screen.height + 16 || x > screen.width + 16
                    || x + fragment.width < -16) {
                continue;
            }
            drawFragment(graphics, (int) Math.round(x), (int) Math.round(y),
                    Math.max(2, Math.round(fragment.width)), Math.max(2, Math.round(fragment.height)),
                    fragment.shape, fragment.color);
        }
    }

    /** 随机形状的碎块：矩形、三角形、L 形或菱形。 */
    private static void drawFragment(GuiGraphics graphics, int x, int y, int width, int height,
                                     int shape, int color) {
        switch (shape) {
            case 1 -> {
                // 三角形
                for (int row = 0; row < height; row++) {
                    int w = Math.max(1, Math.round(width * (row + 1) / (float) height));
                    graphics.fill(x, y + row, x + w, y + row + 1, color);
                }
            }
            case 2 -> {
                // L 形
                int leftWidth = Math.max(1, Math.round(width * 0.55f));
                int topHeight = Math.max(1, Math.round(height * 0.55f));
                graphics.fill(x, y, x + leftWidth, y + height, color);
                graphics.fill(x + leftWidth, y, x + width, y + topHeight, color);
            }
            case 3 -> {
                // 菱形
                for (int row = 0; row < height; row++) {
                    double fraction = 1.0 - Math.abs((row + 0.5) / height * 2.0 - 1.0);
                    int w = Math.max(1, Math.round(width * (float) fraction));
                    int rx = x + (width - w) / 2;
                    graphics.fill(rx, y + row, rx + w, y + row + 1, color);
                }
            }
            default -> graphics.fill(x, y, x + width, y + height, color);
        }
    }

    /** demon 情况下按钮消失后，在原来按钮的矩形区域内铺满缓慢移动的半透明红色血滴粒子。 */
    private static void drawBloodBlobs(GuiGraphics graphics, Session session, long now) {
        double t = (now - session.vanishStart) / 1000.0;
        int left = session.vanishX - session.vanishWidth / 2;
        int top = session.vanishY - session.vanishHeight / 2;
        int width = session.vanishWidth;
        int height = session.vanishHeight;
        int columns = 14;
        int rows = 3;
        // 14 × 3 = 42 块，按网格铺满整个按钮矩形，再加一点抖动并缓慢游走。
        for (int i = 0; i < columns * rows; i++) {
            int col = i % columns;
            int row = i / columns;
            // 参数由下标确定，保证每块血滴的大小、透明度和移动轨迹稳定但各不相同。
            double phase = i * 1.71;
            double jitterX = 0.36 * Math.sin(i * 12.9898);
            double jitterY = 0.36 * Math.cos(i * 78.233);
            double baseX = left + (col + 0.5 + jitterX) / columns * width;
            double baseY = top + (row + 0.5 + jitterY) / rows * height;
            double speed = 0.32 + (i % 3) * 0.07;
            double x = baseX + Math.cos(t * speed + phase) * 4.5;
            double y = baseY + Math.sin(t * speed * 0.8 + phase * 1.3) * 2.2;
            int radius = 2 + (i % 3);
            int alpha = 80 + (i % 4) * 20;
            drawBlob(graphics, x, y, radius, (alpha << 24) | 0x00B01818);
        }
    }

    /** 用逐行的水平短条画一个近似圆形的半透明血滴。 */
    private static void drawBlob(GuiGraphics graphics, double centerX, double centerY,
                                 int radius, int color) {
        for (int dy = -radius; dy <= radius; dy++) {
            double halfWidth = Math.sqrt(Math.max(0.0, radius * radius - dy * dy));
            int x0 = (int) Math.round(centerX - halfWidth);
            int x1 = (int) Math.round(centerX + halfWidth) + 1;
            int y = (int) Math.round(centerY + dy);
            graphics.fill(x0, y, x1, y + 1, color);
        }
    }

    /** 让按钮沿远离鼠标的随机方向快速滑开 70~150 像素，停在屏幕范围内。 */
    private static void startDodge(Screen screen, Session session, Button button) {
        int fromX = button.getX();
        int fromY = button.getY();
        int width = button.getWidth();
        int height = button.getHeight();
        double centerX = fromX + width / 2.0;
        double centerY = fromY + height / 2.0;
        double mouseX = session.mouseX;
        double mouseY = session.mouseY;
        double awayX = centerX - mouseX;
        double awayY = centerY - mouseY;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double awayAngle = Math.hypot(awayX, awayY) < 1.0e-3
                ? random.nextDouble() * Math.PI * 2.0
                : Math.atan2(awayY, awayX);

        int minX = 2;
        int minY = 2;
        int maxX = Math.max(minX, screen.width - width - 2);
        int maxY = Math.max(minY, screen.height - height - 2);
        double bestDistance = Math.hypot(centerX - mouseX, centerY - mouseY);
        int bestX = fromX;
        int bestY = fromY;
        // 在「远离鼠标」方向左右各 90° 内随机试 8 次，取离鼠标最远的落点。
        for (int attempt = 0; attempt < 8; attempt++) {
            double angle = awayAngle + (random.nextDouble() * 2.0 - 1.0) * Math.PI * 0.5;
            double distance = 70.0 + random.nextDouble() * 80.0;
            int toX = Mth.clamp((int) Math.round(fromX + Math.cos(angle) * distance), minX, maxX);
            int toY = Mth.clamp((int) Math.round(fromY + Math.sin(angle) * distance), minY, maxY);
            double newDistance = Math.hypot(toX + width / 2.0 - mouseX, toY + height / 2.0 - mouseY);
            if (newDistance > bestDistance) {
                bestDistance = newDistance;
                bestX = toX;
                bestY = toY;
            }
        }
        if (bestX == fromX && bestY == fromY) {
            // 贴边或被卡住时至少朝随机方向挪一点，尽量保持在屏幕内。
            double angle = random.nextDouble() * Math.PI * 2.0;
            bestX = Mth.clamp((int) Math.round(fromX + Math.cos(angle) * 60.0), minX, maxX);
            bestY = Mth.clamp((int) Math.round(fromY + Math.sin(angle) * 60.0), minY, maxY);
        }

        session.dodgeFromX = fromX;
        session.dodgeFromY = fromY;
        session.dodgeToX = bestX;
        session.dodgeToY = bestY;
        session.baseX = fromX;
        session.baseY = fromY;
        session.dodgeStart = System.currentTimeMillis();
        session.dodgeActive = true;
        session.moved = false;
    }

    /** 当前情况号：3 = demon 在场；1 = Karma ≥ 8；2 = Karma < 8；0 = 取不到存档数据。 */
    private static int currentCase() {
        Minecraft minecraft = Minecraft.getInstance();
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) return 0;
        ServerLevel level = server.overworld();
        if (level == null) return 0;
        WorldSpawnData spawn = WorldSpawnData.get(level);
        // demon 形态在场时优先于 Karma 的两种情况。
        if (spawn.hasLiveDemon()) return 3;
        return spawn.verityKarma >= 8.0f ? 1 : 2;
    }

    /**
     * 取当前情况、当前点击次数对应的文案键（不含 {@link Lang#PREFIX}）。
     */
    private static String lineKey(int kind, int clicks) {
        String set = switch (kind) {
            case 3 -> "demon";
            case 2 -> "low";
            default -> "high";
        };
        return "pause.quit_guard." + set + (clicks >= LOOP_CLICK ? ".loop" : ".line" + clicks);
    }

    /** 读按钮当前的点击回调（官方名或 SRG 名）。 */
    private static Button.OnPress readOnPress(Button button) {
        try {
            Object value = field(Button.class, "onPress", "f_93717_").get(button);
            return value instanceof Button.OnPress press ? press : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            warn(e);
            return null;
        }
    }

    /** 换掉按钮的点击回调；{@code onPress} 是 protected final，只能反射写。 */
    private static boolean writeOnPress(Button button, Button.OnPress press) {
        try {
            field(Button.class, "onPress", "f_93717_").set(button, press);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            warn(e);
            return false;
        }
    }

    /** 按「official 名 → SRG 名」找字段并缓存。 */
    private static Field field(Class<?> owner, String official, String srg)
            throws NoSuchFieldException {
        String cacheKey = owner.getName() + "|" + official + "|" + srg;
        Field cached = FIELDS.get(cacheKey);
        if (cached != null) return cached;
        Field field;
        try {
            field = owner.getDeclaredField(official);
        } catch (NoSuchFieldException notOfficial) {
            field = owner.getDeclaredField(srg);
        }
        field.setAccessible(true);
        FIELDS.put(cacheKey, field);
        return field;
    }

    private static void warn(Exception e) {
        if (warned) return;
        warned = true;
        Log.warn("[PauseQuitGuard] 拦截保存并退出按钮时出错: " + e);
    }
}
