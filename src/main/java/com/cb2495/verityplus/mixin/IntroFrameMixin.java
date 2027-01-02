package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.client.intro.IntroFrameDecoder;
import com.cb2495.verityplus.client.intro.IntroAudioStart;
import com.cb2495.verityplus.config.ModConfig;
import com.cb2495.verityplus.util.Log;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.NVXGPUMemoryInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import varmite.verity.client.IntroVideoScreen;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

/**
 * 接管 Verity 开场视频的纹理生命周期：按“当前剩余专用显存”动态预算、后台异步解码、
 * 滑窗上传/释放，并按实测解码速度自适应升降窗口档位。
 *
 * <h3>为什么这么做</h3>
 * Verity 6.1.0 的开场视频共 248 帧（1920×1080 JPEG，每帧约 8.29 MB），每一帧都是
 * 独立的 {@link ResourceLocation}，{@code GuiGraphics.blit} 会把它们缓存进
 * {@code TextureManager} 且播完不释放。保留原有画面优化后，真正需要独立纹理的只有
 * 第 3~134 帧（132 张），其余是纯黑帧、标题稳定帧（复用第 211 帧底图）和淡出帧
 * （第 211 帧 + alpha 混合）。本类只按预算缓存这些帧，并在播放中释放已经播放过的。
 *
 * <h3>显存预算与初始窗口（每个开场界面实例规划一次）</h3>
 * 仅在 NVIDIA 且驱动暴露 {@code GL_NVX_gpu_memory_info} 时读取
 * {@code GL_GPU_MEMORY_INFO_CURRENT_AVAILABLE_VIDMEM_NVX}（当前剩余专用显存，KB）：
 * <pre>
 *   budgetFrames = min(132, floor(剩余KB / 2 / 10MB))
 * </pre>
 * 预算分档（{@code verityplus$budgetTier}）：
 * <ul>
 *   <li>预算 &gt; 24：向下取到 24 的倍数（24、48、72、96、120）；</li>
 *   <li>预算 &lt; 24：向下取到 6 的倍数（6、12、18）；</li>
 *   <li>预算 &lt; 6：走同步最保守兜底（窗口 6 帧 / 批次 3 帧）；</li>
 *   <li>预算 ≥ 132：全量预加载 132 张，播放中不滚动，播完统一释放。</li>
 * </ul>
 * 探测失败、非 NVIDIA（核显/移动端等无法可靠获取专用显存的环境）一律按默认预算
 * 24 帧、窗口 24 帧处理。
 *
 * <h3>异步解码与实测速度</h3>
 * 解码在 2 个后台线程中完成（{@link IntroFrameDecoder}，只产出
 * {@link com.mojang.blaze3d.platform.NativeImage}，不碰 GL）；渲染线程只负责上传和释放。
 * 解码线程启动 0.5 秒后统计已完成解码的帧数，得到实测解码速度（帧/秒）{@code S}，
 * 用于判断能否升档。
 *
 * <h3>播放中的滑窗与自适应</h3>
 * 窗口 W 始终保留“当前帧及之后 W-1 帧”，已播放过的帧释放；新帧在后台解好后由渲染
 * 线程逐张小步上传（每次渲染最多 2 张），既有 W-1 帧的提前量，又不会像以前每 12 帧
 * 集中上传那样每 0.5 秒卡一次。
 * <ul>
 *   <li><b>超时降一档</b>：当前帧到显示时仍未上传（加载/上传超时）→ 窗口降一档
 *       （48→24、24→18、12→6，其他按 24/6 阶梯同理）；已经是最低 6 帧档仍超时、
 *       解码线程报错或全量档缺帧 → 同步最保守兜底（6 帧 / 3 帧批次，同步加载）。</li>
 *   <li><b>速度允许时升一档</b>：只有当窗口低于预算档时才会升（所以初始就在预算上限；
 *       升档主要用于超时降档后的恢复）。条件：升一档新增的帧数 Δ 按实测速度 S 解码
 *       所需时间 {@code Δ/S} ≤ 当前窗口播放时长的 1/4（{@code W/24/4} 秒）。升一档
 *       （6→12→18→24→48→72→96→120），且不超过预算档。</li>
 * </ul>
 *
 * <h3>开关</h3>
 * 配置「常规」页的「开场动画优化」（{@code IntroOptimize}，默认开）控制本类是否接管。
 * 关闭时所有注入直接透传：不启动解码线程、不拦截开场音效、不改时间轴、{@code blit}
 * 走 Verity 原生路径；只有 {@code skip()} 仍会卸载本次播放注册的全部原生开场纹理
 * （第 1~248 帧），播完后不留下缓存。
 *
 * <h3>其余注入</h3>
 * <ul>
 *   <li>{@code verityplus$skipEarlyIntroAudio}：拦掉 {@code init()} 里提前启动开场
 *       音效的那次 {@code play}（Verity 从 init 就开始计时和放音），第一帧真正渲染时再
 *       播放唯一的一份。</li>
 *   <li>{@code verityplus$startDecoderEarly}：{@code init()} 一开始就按预算启动后台
 *       解码线程（启动加载阶段先解掉开头和余量）。</li>
 *   <li>{@code verityplus$anchorOnFirstFrame}：每帧小步推进预加载（不阻塞渲染线程，
 *       未就绪时先画黑）；预加载完成后再播放开场音效，并等 Forge 的“声音开始播放”事件
 *       确认音效真正出声，才把那一刻设为 {@code startTime} 起跑——既避免标题时机前后飘，
 *       也避免音效因异步加载缓冲区而比画面偏后。</li>
 *   <li>{@code verityplus$reuseFrames}：包住 {@code render} 里唯一的
 *       {@code GuiGraphics.m_280163_}（9 参 blit），按帧号决定填黑、复用底图、淡出，
 *       或使用滑窗/全量管理的动态纹理。</li>
 *   <li>{@code verityplus$releaseOnSkip}：播完或 ESC 跳过时释放本段所有纹理缓存。</li>
 * </ul>
 *
 * <h3>失败时不致命</h3>
 * 所有注入都写 {@code require = 0}；显存/纹理读取失败都会降档、兜底或画黑，不让游戏崩溃。
 * 帧区间和画面清单来自 Verity 6.1.0 的开场视频；如果 Verity 以后换了视频，需要重查。
 */
@Mixin(value = IntroVideoScreen.class, remap = false)
public class IntroFrameMixin {

    /** 标题稳定段的底图：第 211 帧（与 166~210 字节完全相同）。 */
    private static final ResourceLocation TITLE_BASE_FRAME =
            ResourceLocation.fromNamespaceAndPath("verity", "textures/intro/frame_0211.jpg");

    /** 标题淡出帧 212~217 相对底图的透明度（拟合值）。 */
    private static final float[] TITLE_FADE_ALPHA = {
            0.859f, 0.714f, 0.573f, 0.428f, 0.286f, 0.141f
    };

    /** Verity 开场视频的音效 id。 */
    private static final ResourceLocation INTRO_AUDIO =
            ResourceLocation.fromNamespaceAndPath("verity", "intro_video_audio");

    /** 需要独立纹理的帧：第 3~134 帧。其余是纯黑帧或标题/淡出帧。 */
    private static final int FIRST_OWN_FRAME = 3;
    private static final int LAST_OWN_FRAME = 134;

    /** 标题稳定段：第 166~211 帧；第 212 帧起是淡出。 */
    private static final int TITLE_FIRST_FRAME = 166;
    private static final int TITLE_LAST_FRAME = 211;
    private static final int FADE_FIRST_FRAME = 212;
    /** 标题（Verity JE）固定在音效真正开始播放后 6.95 秒出现；原版时间轴在第 166 帧（6.875 秒）就进入标题。 */
    private static final long TITLE_APPEAR_AFTER_AUDIO_MS = 6950L;

    /** 同步最保守兜底（预算极低或解码失败）：窗口 6 帧、每批 3 帧。 */
    private static final int WORST_WINDOW = 6;
    private static final int WORST_BATCH = 3;
    /** 24 帧及以上按 24 取整，以下按 6 取整。 */
    private static final int MID_WINDOW = 24;
    /** 全量预加载（预算能覆盖全部自有帧）；window 字段用它表示“不滚动”。 */
    private static final int ALL_FRAMES = Integer.MAX_VALUE;
    /** 真正需要独立纹理的帧数：第 3~134 帧共 132 张，也是预算上限。 */
    private static final int OWN_FRAME_COUNT = LAST_OWN_FRAME - FIRST_OWN_FRAME + 1;
    /** Verity 6.1.0 开场视频总帧数；关闭优化时按 1~248 全部卸载。 */
    private static final int NATIVE_FRAME_COUNT = 248;
    /** 预算时每张帧按 10 MB 计（与 NVX 的 KB 单位一致）。 */
    private static final long FRAME_BUDGET_KB = 10L * 1024L;
    /** 探测失败/不可靠环境（核显、移动端等）的默认预算与预加载窗口。 */
    private static final int DEFAULT_BUDGET_FRAMES = 24;

    /** Verity 自己记的开场起跑时刻；第一次真正渲染时会被重置。 */
    @Shadow
    private long startTime;

    /** 本次开场是否已经真正起跑（每个开场界面实例独立）。 */
    @Unique
    private boolean verityplus$anchored;
    /** 当前异步窗口（可动态调整）；ALL_FRAMES 表示全量；0 表示未启用管理（按需加载兜底）。 */
    @Unique
    private int verityplus$window;
    /** 同步兜底路径的批次大小；0 表示不按批次同步加载。 */
    @Unique
    private int verityplus$batch;
    /** 上一次对齐的批次号；-1 表示还没对齐。 */
    @Unique
    private int verityplus$lastBatch;
    /** 当前已加载的逐帧纹理（帧号 -> TextureManager 里已缓存）。 */
    @Unique
    private Set<Integer> verityplus$loadedFrames;
    /** 标题底图是否已加载。 */
    @Unique
    private boolean verityplus$titleLoaded;
    /** 当前开场的异步解码会话；null 表示走同步兜底路径。 */
    @Unique
    private IntroFrameDecoder verityplus$decoder;
    /** 异步模式下下一个待上传的帧号（严格按帧号递增上传，保证正在播放的帧总能及时到位）。 */
    @Unique
    private int verityplus$nextUpload;
    /** 播放统计：上一帧进入 blit 包装的时刻（纳秒）。 */
    @Unique
    private long verityplus$lastFrameNanos;
    /** 播放统计：第 1~134 帧之间的最大帧间隔（纳秒）。 */
    @Unique
    private long verityplus$maxFrameGapNanos;
    /** 播放统计：播放中单次上传动态纹理的最大耗时（纳秒）。 */
    @Unique
    private long verityplus$maxUploadNanos;
    /** 播放统计：播放中上传次数。 */
    @Unique
    private int verityplus$inPlayUploads;
    /** 播放统计：已计入间隔的自有帧数。 */
    @Unique
    private int verityplus$frameSamples;
    /** 播放统计只打一次。 */
    @Unique
    private boolean verityplus$statsLogged;
    /** 本次开场是否已经按显存预算做过规划。 */
    @Unique
    private boolean verityplus$planned;
    /** 显存预算（帧数），上限 132。 */
    @Unique
    private int verityplus$budgetFrames;
    /** 预算向下取整后的窗口档（6/12/18/24/48/72/96/120），也是动态升级的上限；0 表示预算极低。 */
    @Unique
    private int verityplus$budgetTier;
    /** 预算能覆盖全部 132 帧：全量预加载，播放中不滚动。 */
    @Unique
    private boolean verityplus$fullPreload;
    /** 下一次检测是否可以升级的帧号。 */
    @Unique
    private int verityplus$nextAdjustFrame;
    /** 播放中超时降档次数、升档次数（统计用）。 */
    @Unique
    private int verityplus$timeouts;
    @Unique
    private int verityplus$upgrades;
    /** 实测解码速度日志只打一次。 */
    @Unique
    private boolean verityplus$speedLogged;
    /** 预加载是否已开始（标题底图已加载、窗口/预算已定、解码线程已在跑）。 */
    @Unique
    private boolean verityplus$preparing;
    /** 预加载是否完成（可以起跑）。 */
    @Unique
    private boolean verityplus$ready;
    /** 预加载阶段下一个待上传的帧号。 */
    @Unique
    private int verityplus$preloadUploadNext;
    /** 预加载阶段需要上传到的帧号（窗口末尾或 134）。 */
    @Unique
    private int verityplus$preloadUploadEnd;
    /** 预加载阶段需要解码到的帧号（窗口 + 半窗余量，或 134）。 */
    @Unique
    private int verityplus$preloadDecodeEnd;
    /** 预加载截止时刻（毫秒）；超时则走同步兜底。 */
    @Unique
    private long verityplus$preloadDeadline;
    /** 本次开场播放的音效实例（等待它真正开始播放）。 */
    @Unique
    private SoundInstance verityplus$introSound;
    /** 音效是否已经真正开始播放。 */
    @Unique
    private boolean verityplus$audioStarted;
    /** 音效真正开始播放的时刻（System.nanoTime）。 */
    @Unique
    private long verityplus$audioStartNanos;
    /** 等待音效开始的截止时刻（毫秒）；超时就不无限黑屏，直接起跑。 */
    @Unique
    private long verityplus$audioWaitDeadline;

    /** 纯黑帧日志只打一次，避免每帧刷屏。 */
    private static boolean blackLogged;
    /** 标题复用日志只打一次。 */
    private static boolean titleLogged;
    /** 纹理加载/释放失败日志只打一次。 */
    private static boolean loadFailedLogged;

    /**
     * 拦掉 Verity 在 {@code init()} 里启动开场音效的那次 {@code SoundManager.play}。
     * <p>Verity 在 {@code init()} 里就播放音效并开始计时，但启动加载时第一帧渲染
     * 往往要晚几秒。之前试过在 {@code init()} 返回时 {@code stop()}，但静态音效的
     * 缓冲区是异步加载的：{@code stop()} 执行时声音还没开始，缓冲区加载完成后
     * 那次 {@code channel.play()} 照样会响，第一帧再播一次就变成两份音频。
     * 所以这里从源头不放这次 play；第一帧真正渲染时再由
     * {@code verityplus$anchorOnFirstFrame} 播放唯一的一份。
     * <p>只拦开场音效、且只拦还没起跑时的那一次；窗口缩放重新 {@code init()} 时
     * Verity 自己的 {@code videoStarted} 判断不会再次调用 play，不受影响。
     */
    @WrapOperation(
            method = "m_7856_()V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/sounds/SoundManager;m_120367_("
                            + "Lnet/minecraft/client/resources/sounds/SoundInstance;)V"),
            require = 0,
            remap = false)
    private void verityplus$skipEarlyIntroAudio(SoundManager soundManager, SoundInstance sound,
                                                Operation<Void> original) {
        if (verityplus$optimizeEnabled() && !verityplus$anchored
                && INTRO_AUDIO.equals(sound.getLocation())) {
            return;
        }
        original.call(soundManager, sound);
    }

    /**
     * {@code init()} 一开始就启动后台解码线程。Verity 的 {@code init()} 到第一帧真正
     * 渲染之间往往有好几秒（启动加载），正好用来提前把开头的帧解码好；第一帧只做上传。
     * 同样只在还没起跑时启动；窗口缩放重新 {@code init()} 时解码线程已经在跑，不会重复建。
     */
    @Inject(method = "m_7856_()V", at = @At("HEAD"), require = 0, remap = false)
    private void verityplus$startDecoderEarly(CallbackInfo ci) {
        if (verityplus$anchored) return;
        if (!verityplus$optimizeEnabled()) return;
        try {
            verityplus$ensureDecoder();
        } catch (Throwable t) {
            verityplus$logFailure("提前启动异步解码", t);
        }
    }

    /**
     * 第一次真正要渲染开场时：每帧小步推进预加载，完成后才起跑（重置 {@code startTime}、
     * 播放开场音效），并让这一帧作为第 1 帧渲染。
     * <p>预加载没完成时本帧只填黑并取消 Verity 的渲染，不阻塞渲染线程；下一帧继续推进。
     * 这样等待预加载的时间仍在（播放前必须先缓存窗口），但游戏窗口/渲染循环不会卡住。
     */
    @Inject(
            method = "m_88315_(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0,
            remap = false)
    private void verityplus$anchorOnFirstFrame(GuiGraphics graphics, int mouseX, int mouseY,
                                               float partialTick, CallbackInfo ci) {
        if (verityplus$anchored) return;
        // 关闭「开场动画优化」：不接管预加载、时间轴和音效，让 Verity 按原生方式播放。
        if (!verityplus$optimizeEnabled()) return;
        boolean ready;
        try {
            ready = verityplus$preloadTick();
        } catch (Throwable t) {
            // 预加载整体失败：放弃窗口管理，后续 blit 按需加载（不再释放），直接起跑。
            Log.warn("[Intro] 预加载开场纹理时出错，按最保守方式继续: " + t);
            verityplus$stopDecoder();
            verityplus$fullPreload = false;
            verityplus$window = 0;
            verityplus$batch = 0;
            verityplus$loadedFrames = null;
            verityplus$titleLoaded = false;
            verityplus$ready = true;
            ready = true;
        }
        if (!ready) {
            // 预加载还没好：不阻塞，先画黑；下一帧再推进。
            verityplus$fillBlack(graphics);
            ci.cancel();
            return;
        }
        // 音效可能要先异步加载缓冲区，真正出声比 play() 晚几十到几百毫秒；等到 Forge 的
        // “声音开始播放”事件确认它真的启动了，再把这一刻作为视频时间轴的 0 点。
        if (!verityplus$audioStarted) {
            if (verityplus$introSound == null) {
                SoundEvent event = SoundEvent.createFixedRangeEvent(INTRO_AUDIO, 1.0f);
                verityplus$introSound = SimpleSoundInstance.forUI(event, 1.0f, 1.0f);
                // 必须先登记再 play：缓冲区已缓存时事件可能在 play() 内同步回调。
                IntroAudioStart.expect(verityplus$introSound);
                Minecraft.getInstance().getSoundManager().play(verityplus$introSound);
                verityplus$audioWaitDeadline = System.currentTimeMillis() + 2000L;
            }
            long startedNanos = IntroAudioStart.startedAtNanos();
            if (startedNanos != 0L) {
                verityplus$audioStarted = true;
                verityplus$audioStartNanos = startedNanos;
            } else if (System.currentTimeMillis() > verityplus$audioWaitDeadline) {
                // 静音、加载失败或事件缺失：不无限黑屏，按当前时刻起跑。
                Log.warn("[Intro] 等待开场音效真正开始超时（2 秒），视频按当前时刻起跑");
                verityplus$audioStarted = true;
                verityplus$audioStartNanos = System.nanoTime();
            } else {
                // 音效还没真正开始：保持黑屏，下一帧再检查。
                verityplus$fillBlack(graphics);
                ci.cancel();
                return;
            }
        }
        verityplus$anchored = true;
        // startTime 映射到音效真正开始的时刻：这样音频和视频从同一时间点起跑，音效不会再偏后。
        startTime = System.currentTimeMillis()
                - (System.nanoTime() - verityplus$audioStartNanos) / 1_000_000L;
        Log.info("[Intro] 音效已开始，视频时间轴按音效开始时刻对齐起跑");
    }

    /**
     * 规划本次开场的显存预算（每个开场界面实例做一次）。
     * <p>仅在 NVIDIA 且驱动暴露 {@code GL_NVX_gpu_memory_info} 时读取“当前剩余专用显存”
     * （{@code GL_GPU_MEMORY_INFO_CURRENT_AVAILABLE_VIDMEM_NVX}，KB），按
     * {@code budgetFrames = floor(剩余KB / 2 / 10MB)} 计算并封顶 132；其余环境
     * （核显、移动端、探测失败、非正数等）统一按默认预算 24 帧、窗口 24 帧处理。
     * <p>预算分档：&gt;24 向下取 24 的倍数，&lt;24 向下取 6 的倍数，最低 6；
     * 不足 6 → 同步最保守兜底；≥132 → 全量预加载。
     */
    private void verityplus$planIfNeeded() {
        if (verityplus$planned) return;
        verityplus$planned = true;
        int remainingKb = -1;
        String renderer = null;
        String source;
        try {
            renderer = GL11.glGetString(GL11.GL_RENDERER);
            boolean nvx = GL.getCapabilities().GL_NVX_gpu_memory_info;
            boolean nvidia = renderer != null
                    && renderer.toUpperCase(Locale.ROOT).contains("NVIDIA");
            if (nvx && nvidia) {
                remainingKb = GL11.glGetInteger(
                        NVXGPUMemoryInfo.GL_GPU_MEMORY_INFO_CURRENT_AVAILABLE_VIDMEM_NVX);
            }
        } catch (Throwable t) {
            remainingKb = -1;
        }
        int budget;
        if (remainingKb > 0) {
            long frames = (long) remainingKb / 2L / FRAME_BUDGET_KB;
            budget = (int) Math.min(OWN_FRAME_COUNT, frames);
            source = "剩余专用显存 " + (remainingKb / 1024) + " MiB";
        } else {
            budget = DEFAULT_BUDGET_FRAMES;
            source = "无法可靠获取专用显存（renderer="
                    + (renderer == null ? "未知" : renderer) + "），默认 "
                    + DEFAULT_BUDGET_FRAMES + " 帧";
        }
        verityplus$budgetFrames = Math.max(0, budget);
        if (verityplus$budgetFrames >= OWN_FRAME_COUNT) {
            verityplus$fullPreload = true;
            verityplus$budgetTier = OWN_FRAME_COUNT;
            verityplus$window = ALL_FRAMES;
        } else {
            verityplus$fullPreload = false;
            if (verityplus$budgetFrames > MID_WINDOW) {
                verityplus$budgetTier = (verityplus$budgetFrames / 24) * 24;
            } else if (verityplus$budgetFrames < MID_WINDOW) {
                verityplus$budgetTier = (verityplus$budgetFrames / 6) * 6;
            } else {
                verityplus$budgetTier = MID_WINDOW;
            }
            verityplus$window = verityplus$budgetTier;
        }
        Log.info("[Intro] 显存预算: " + source + " -> budgetFrames=" + verityplus$budgetFrames
                + "（上限 " + OWN_FRAME_COUNT + "） -> "
                + (verityplus$fullPreload
                        ? "全量预加载 " + OWN_FRAME_COUNT + " 张，不滚动"
                        : verityplus$budgetTier < WORST_WINDOW
                                ? "预算不足 " + WORST_WINDOW + " 帧，走同步最保守兜底"
                                : "窗口 " + verityplus$budgetTier + " 帧（升级上限同）"));
    }

    /**
     * 推进预加载（每帧调用一次，不阻塞渲染线程）。返回 true 表示可以起跑了：
     * 窗口档要求窗口帧全部上传、余量解码好；全量档要求 132 张全部上传；
     * 预算不足 6 帧、解码/上传失败或超时则降到同步最保守档并返回 true。
     * 每次渲染最多上传 4 张（正常 1 张），把上传也摊到多帧里。
     */
    private boolean verityplus$preloadTick() {
        if (verityplus$ready) return true;
        if (!verityplus$preparing) {
            verityplus$preparing = true;
            IntroAudioStart.clear();
            verityplus$planIfNeeded();
            verityplus$releaseAll();
            verityplus$loadedFrames = new HashSet<>();
            verityplus$batch = 0;
            verityplus$lastBatch = -1;
            boolean titleOk = verityplus$ensureTitleBase();
            if (!verityplus$fullPreload && verityplus$budgetTier < WORST_WINDOW) {
                Log.warn("[Intro] 显存预算不足 " + WORST_WINDOW + " 帧，走同步最保守兜底（窗口 "
                        + WORST_WINDOW + " 帧 / 批次 " + WORST_BATCH + " 帧）");
                verityplus$stopDecoder();
                verityplus$fullPreload = false;
                verityplus$window = WORST_WINDOW;
                verityplus$batch = WORST_BATCH;
                verityplus$lastBatch = -1;
                titleOk = verityplus$ensureTitleBase();
                int failures = verityplus$reconcileWindow(1, true);
                if (!titleOk || failures > 0) {
                    Log.warn("[Intro] 最保守档仍有加载失败（标题底图=" + (titleOk ? "成功" : "失败")
                            + "，帧失败=" + failures + "），播放时会继续按需重试");
                }
                verityplus$ready = true;
                return true;
            }
            verityplus$window = verityplus$fullPreload ? ALL_FRAMES : verityplus$budgetTier;
            IntroFrameDecoder s = verityplus$ensureDecoder();
            if (s == null) {
                verityplus$fallbackToSyncWorst("无法创建异步解码会话");
                return true;
            }
            verityplus$preloadUploadNext = FIRST_OWN_FRAME;
            verityplus$preloadUploadEnd = verityplus$fullPreload ? LAST_OWN_FRAME
                    : Math.min(LAST_OWN_FRAME, verityplus$window);
            verityplus$preloadDecodeEnd = verityplus$fullPreload ? LAST_OWN_FRAME
                    : Math.min(LAST_OWN_FRAME, verityplus$window + Math.max(6, verityplus$window / 2));
            verityplus$preloadDeadline = System.currentTimeMillis()
                    + (verityplus$fullPreload ? 90000L : 30000L);
        }

        IntroFrameDecoder s = verityplus$decoder;
        if (s == null) {
            verityplus$ready = true;
            return true;
        }
        if (s.isFailed() || s.isCancelled() || System.currentTimeMillis() > verityplus$preloadDeadline) {
            verityplus$fallbackToSyncWorst(s.isFailed()
                    ? "异步解码失败（" + s.failure() + "）"
                    : (s.isCancelled() ? "异步解码被取消" : "预加载超时"));
            return true;
        }

        // 按帧号顺序上传预加载窗口，每次渲染最多 4 张，避免长时间占用渲染线程。
        int uploads = 0;
        while (uploads < 4 && verityplus$preloadUploadNext <= verityplus$preloadUploadEnd) {
            int f = verityplus$preloadUploadNext;
            if (!s.hasReady(f)) break;
            if (!s.upload(f)) {
                verityplus$fallbackToSyncWorst("上传帧 " + f + " 失败");
                return true;
            }
            verityplus$preloadUploadNext++;
            uploads++;
        }
        if (verityplus$preloadUploadNext <= verityplus$preloadUploadEnd) return false;

        // 窗口帧都传好了；非全量档再等半窗余量解码好（全量档 uploadEnd == decodeEnd）。
        for (int f = verityplus$preloadUploadEnd + 1; f <= verityplus$preloadDecodeEnd; f++) {
            if (!s.hasReady(f)) return false;
        }

        verityplus$nextUpload = verityplus$preloadUploadEnd + 1;
        if (!verityplus$fullPreload) {
            verityplus$nextAdjustFrame = FIRST_OWN_FRAME + Math.max(6, verityplus$window / 2);
        }
        Log.info("[Intro] 预加载完成: 逐帧纹理 " + s.uploadedCount()
                + " 张 + 标题底图" + (verityplus$titleLoaded ? " 1 张" : "（加载失败）")
                + "；" + (verityplus$fullPreload
                        ? "全量预加载（预算上限 " + OWN_FRAME_COUNT + " 张），播放中不滚动"
                        : "当前窗口=" + verityplus$window + " 帧，预算上限=" + verityplus$budgetTier + " 帧"));
        verityplus$ready = true;
        return true;
    }

    /** 预加载阶段失败/超时：停掉异步会话，降到同步最保守档（窗口 6 帧 / 批次 3 帧）并加载第一批。 */
    private void verityplus$fallbackToSyncWorst(String reason) {
        Log.warn("[Intro] " + reason + "，异步预加载失败，降级到同步最保守档（窗口 "
                + WORST_WINDOW + " 帧 / 批次 " + WORST_BATCH + " 帧）");
        verityplus$stopDecoder();
        verityplus$fullPreload = false;
        verityplus$window = WORST_WINDOW;
        verityplus$batch = WORST_BATCH;
        verityplus$lastBatch = -1;
        verityplus$loadedFrames = new HashSet<>();
        boolean titleOk = verityplus$ensureTitleBase();
        int failures = verityplus$reconcileWindow(1, true);
        if (!titleOk || failures > 0) {
            Log.warn("[Intro] 最保守档仍有加载失败（标题底图=" + (titleOk ? "成功" : "失败")
                    + "，帧失败=" + failures + "），播放时会继续按需重试");
        }
        verityplus$ready = true;
    }

    /**
     * 创建并启动后台解码线程（只在还没有会话时创建）。
     * 解码上限 = 初始窗口 + 半窗余量（6 档为 9，24 档为 36，最多 132 张）；全量档为 132。
     */
    private IntroFrameDecoder verityplus$ensureDecoder() {
        if (verityplus$decoder != null) return verityplus$decoder;
        verityplus$planIfNeeded();
        if (!verityplus$fullPreload && verityplus$budgetTier < WORST_WINDOW) return null;
        int permits;
        if (verityplus$fullPreload) {
            permits = OWN_FRAME_COUNT;
        } else {
            permits = Math.min(OWN_FRAME_COUNT,
                    verityplus$budgetTier + Math.max(6, verityplus$budgetTier / 2));
        }
        IntroFrameDecoder s = new IntroFrameDecoder(permits);
        s.start();
        verityplus$decoder = s;
        return s;
    }

    /** 播放中上传一张，并记录这次上传在渲染线程上的耗时。 */
    private boolean verityplus$uploadInPlay(IntroFrameDecoder s, int number) {
        long start = System.nanoTime();
        boolean ok = s.upload(number);
        long spent = System.nanoTime() - start;
        if (spent > verityplus$maxUploadNanos) verityplus$maxUploadNanos = spent;
        verityplus$inPlayUploads++;
        return ok;
    }

    /**
     * 有限窗口档的滑窗：保留“当前帧及之后 W-1 帧”，释放已播放过的帧（帧号小于当前帧）；
     * 再把窗口内缺的帧按帧号递增上传。每次渲染最多上传 2 张（正常每帧 1 张，解码稍落后
     * 时小步补齐），避免一次集中上传造成卡顿。
     */
    private void verityplus$slideAsync(int number) {
        IntroFrameDecoder s = verityplus$decoder;
        if (s == null) return;
        if (s.isFailed()) {
            verityplus$switchToSyncWorst(number);
            return;
        }
        s.releaseBefore(number);
        if (verityplus$fullPreload) return;
        if (number < FIRST_OWN_FRAME || number > LAST_OWN_FRAME) return;
        int want = Math.min(LAST_OWN_FRAME, number + verityplus$window - 1);
        int uploads = 0;
        while (uploads < 2 && verityplus$nextUpload <= want
                && verityplus$nextUpload <= LAST_OWN_FRAME) {
            int f = verityplus$nextUpload;
            if (!s.hasReady(f)) break;
            if (!verityplus$uploadInPlay(s, f)) {
                verityplus$switchToSyncWorst(number);
                return;
            }
            verityplus$nextUpload++;
            uploads++;
        }
        if (!verityplus$speedLogged) {
            double speed = s.decodeSpeed();
            if (speed > 0) {
                verityplus$speedLogged = true;
                Log.info("[Intro] 实测解码速度: "
                        + String.format(Locale.ROOT, "%.1f", speed)
                        + " 帧/秒（解码线程启动 0.5 秒时统计）");
            }
        }
        verityplus$maybeUpgrade(number);
    }

    /**
     * 当前帧到显示时仍未上传 → 判定“加载/上传超时”，按规则动态降一档窗口
     * （48→24、24→18、12→6，24 以下按 6 为阶梯，24 以上按 24 为阶梯）。
     * 已经是最低的 6 帧档仍超时、解码线程报错、或全量预加载档缺帧 → 同步最保守兜底。
     * 降档后立刻尝试把已解好的帧补传到当前帧（最多 2 张），尽量不出现黑帧。
     */
    private void verityplus$handleLateFrame(int number) {
        IntroFrameDecoder s = verityplus$decoder;
        if (s == null) return;
        if (s.isFailed() || verityplus$fullPreload || verityplus$window < WORST_WINDOW) {
            verityplus$switchToSyncWorst(number);
            return;
        }
        int current = verityplus$window;
        int next = verityplus$nextTierDown(current);
        if (next < WORST_WINDOW) {
            Log.warn("[Intro] 6 帧窗口仍出现加载/上传超时，走同步最保守兜底");
            verityplus$switchToSyncWorst(number);
            return;
        }
        verityplus$timeouts++;
        Log.warn("[Intro] 帧 " + number + " 未能按时加载/上传（超时），动态降档: 窗口 "
                + current + " → " + next);
        verityplus$window = next;
        int newEnd = Math.min(LAST_OWN_FRAME, number + next - 1);
        s.releaseAbove(newEnd);
        if (verityplus$nextUpload > newEnd + 1) {
            verityplus$nextUpload = newEnd + 1;
        }
        verityplus$nextAdjustFrame = number + Math.max(6, next / 2);
        int tries = 0;
        while (tries < 2 && verityplus$nextUpload <= number) {
            int f = verityplus$nextUpload;
            if (f > LAST_OWN_FRAME || !s.hasReady(f)) break;
            if (!verityplus$uploadInPlay(s, f)) {
                verityplus$switchToSyncWorst(number);
                return;
            }
            verityplus$nextUpload++;
            tries++;
        }
    }

    /**
     * 升档判定：只在窗口低于预算档时尝试，升一档新增的帧数 Δ 按 0.5 秒时实测的解码速度
     * S 解码所需时间 Δ/S ≤ 当前窗口播放时长 W/24 的 1/4 时，窗口升一档（且不超过预算档）。
     */
    private void verityplus$maybeUpgrade(int number) {
        if (verityplus$decoder == null || verityplus$fullPreload) return;
        if (number < verityplus$nextAdjustFrame) return;
        int current = verityplus$window;
        if (current >= verityplus$budgetTier) return;
        int next = verityplus$nextTierUp(current);
        if (next <= 0 || next > verityplus$budgetTier) return;
        double speed = verityplus$decoder.decodeSpeed();
        if (speed <= 0) {
            // 还没到 0.5 秒测速点，稍后再看。
            verityplus$nextAdjustFrame = number + 3;
            return;
        }
        double needSeconds = (next - current) / speed;
        double quarterWindowSeconds = (current / 24.0) / 4.0;
        if (needSeconds <= quarterWindowSeconds) {
            verityplus$window = next;
            verityplus$upgrades++;
            verityplus$nextAdjustFrame = number + Math.max(6, next / 2);
            Log.info("[Intro] 动态升档: 窗口 " + current + " → " + next + "（实测解码速度 "
                    + String.format(Locale.ROOT, "%.1f", speed) + " 帧/秒；新增 "
                    + (next - current) + " 帧需 " + String.format(Locale.ROOT, "%.3f", needSeconds)
                    + " 秒 ≤ 窗口时长 1/4 的 " + String.format(Locale.ROOT, "%.3f", quarterWindowSeconds)
                    + " 秒；预算上限 " + verityplus$budgetTier + " 帧）");
        } else {
            verityplus$nextAdjustFrame = number + Math.max(6, current / 2);
        }
    }

    /** 升一档的窗口：6→12→18→24→48→72→96→120；不存在更高档或已是全量则返回 0。 */
    private static int verityplus$nextTierUp(int window) {
        if (window < WORST_WINDOW) return 0;
        if (window < MID_WINDOW) return window + 6;
        if (window < 120) return window + 24;
        return 0;
    }

    /** 降一档的窗口：120→96→72→48→24→18→12→6；已经是 6 帧则返回 0（走同步兜底）。 */
    private static int verityplus$nextTierDown(int window) {
        if (window > MID_WINDOW) return window - 24;
        if (window > WORST_WINDOW) return window - 6;
        return 0;
    }

    /** 异步通道失败/没跟上：释放动态纹理，切回同步最保守档（后续由 sync 路径按需加载）。 */
    private void verityplus$switchToSyncWorst(int number) {
        if (verityplus$decoder == null) return;
        Log.warn("[Intro] 异步解码未能及时就绪，切换到最保守同步档（窗口 " + WORST_WINDOW
                + " 帧 / 批次 " + WORST_BATCH + " 帧）");
        verityplus$stopDecoder();
        verityplus$fullPreload = false;
        verityplus$window = WORST_WINDOW;
        verityplus$batch = WORST_BATCH;
        verityplus$lastBatch = -1;
        verityplus$loadedFrames = new HashSet<>();
        verityplus$ensureTitleBase();
    }

    /** 停掉后台解码线程，关闭还没上传的 NativeImage，释放已上传的动态纹理。 */
    private void verityplus$stopDecoder() {
        IntroFrameDecoder s = verityplus$decoder;
        if (s == null) return;
        verityplus$decoder = null;
        int released = s.shutdown();
        Log.info("[Intro] 异步解码已停止，释放动态纹理 " + released + " 张");
    }

    /**
     * 对齐到 {@code number} 所在批次的窗口：释放窗口外的已缓存帧，
     * 再加载窗口内缺少的帧。返回本次加载失败的帧数。
     * <p>只在进入新批次时动作；同一批次内每帧调用也不会重复释放/加载。
     *
     * @param quiet 预加载阶段为 true，不打印批次日志
     */
    private int verityplus$reconcileWindow(int number, boolean quiet) {
        if (verityplus$window <= 0 || verityplus$window == ALL_FRAMES) return 0;
        int batchSize = Math.max(1, verityplus$batch);
        int window = Math.max(batchSize, verityplus$window);
        int batchIndex = number <= 0 ? 0 : (number - 1) / batchSize;
        if (batchIndex == verityplus$lastBatch) return 0;
        verityplus$lastBatch = batchIndex;

        int start = batchIndex * batchSize + 1;
        int end = start + window - 1;

        int released = 0;
        Iterator<Integer> it = verityplus$loadedFrames().iterator();
        while (it.hasNext()) {
            int f = it.next();
            if (f < start || f > end) {
                verityplus$releaseFrame(f);
                it.remove();
                released++;
            }
        }

        int failures = 0;
        int loaded = 0;
        int from = Math.max(FIRST_OWN_FRAME, start);
        int to = Math.min(LAST_OWN_FRAME, end);
        for (int f = from; f <= to; f++) {
            if (!verityplus$loadedFrames().contains(f)) {
                if (verityplus$ensureFrame(f)) loaded++;
                else failures++;
            }
        }

        if (!quiet) {
            Log.info("[Intro][cache] 批次 " + batchIndex + ": 释放 " + released
                    + " 张，加载 " + loaded + " 张，当前逐帧缓存 "
                    + verityplus$loadedFrames().size() + " 张");
        }
        return failures;
    }

    /** 确保某一帧的纹理已加载；失败返回 false（失败日志只打一次）。 */
    private boolean verityplus$ensureFrame(int number) {
        Set<Integer> loaded = verityplus$loadedFrames();
        if (loaded.contains(number)) return true;
        try {
            Minecraft.getInstance().getTextureManager().getTexture(verityplus$frameLocation(number));
            loaded.add(number);
            return true;
        } catch (Throwable t) {
            verityplus$logFailure("加载帧 " + number, t);
            return false;
        }
    }

    /** 确保标题底图已加载；失败返回 false。 */
    private boolean verityplus$ensureTitleBase() {
        if (verityplus$titleLoaded) return true;
        try {
            Minecraft.getInstance().getTextureManager().getTexture(TITLE_BASE_FRAME);
            verityplus$titleLoaded = true;
            return true;
        } catch (Throwable t) {
            verityplus$logFailure("加载标题底图", t);
            return false;
        }
    }

    /** 释放某一帧的纹理（从 TextureManager 移除并关闭 GPU 纹理）。 */
    private void verityplus$releaseFrame(int number) {
        try {
            Minecraft.getInstance().getTextureManager().release(verityplus$frameLocation(number));
        } catch (RuntimeException e) {
            verityplus$logFailure("释放帧 " + number, e);
        }
    }

    /** 释放本次开场加载过的全部纹理（逐帧 + 标题底图）。 */
    private void verityplus$releaseAll() {
        if (verityplus$loadedFrames != null && !verityplus$loadedFrames.isEmpty()) {
            for (int f : new ArrayList<>(verityplus$loadedFrames)) {
                verityplus$releaseFrame(f);
            }
            verityplus$loadedFrames.clear();
        }
        if (verityplus$titleLoaded) {
            try {
                Minecraft.getInstance().getTextureManager().release(TITLE_BASE_FRAME);
            } catch (RuntimeException e) {
                verityplus$logFailure("释放标题底图", e);
            }
            verityplus$titleLoaded = false;
        }
    }

    /** 播放中加载失败：降到最保守档并立即按当前帧对齐窗口。 */
    private void verityplus$degradeToWorst(int number) {
        if (verityplus$window <= 0
                || (verityplus$window == WORST_WINDOW && verityplus$batch == WORST_BATCH)) {
            return;
        }
        Log.warn("[Intro] 播放中纹理加载失败，降级到最保守档（窗口 " + WORST_WINDOW
                + " 帧 / 批次 " + WORST_BATCH + " 帧）");
        verityplus$releaseAll();
        verityplus$loadedFrames = new HashSet<>();
        verityplus$window = WORST_WINDOW;
        verityplus$batch = WORST_BATCH;
        verityplus$lastBatch = -1;
        verityplus$ensureTitleBase();
        verityplus$reconcileWindow(number, false);
    }

    private Set<Integer> verityplus$loadedFrames() {
        if (verityplus$loadedFrames == null) verityplus$loadedFrames = new HashSet<>();
        return verityplus$loadedFrames;
    }

    private static void verityplus$logFailure(String what, Throwable t) {
        if (loadFailedLogged) return;
        loadFailedLogged = true;
        Log.warn("[Intro] " + what + " 失败: " + t);
    }

    private static ResourceLocation verityplus$frameLocation(int number) {
        return ResourceLocation.fromNamespaceAndPath("verity",
                String.format(Locale.ROOT, "textures/intro/frame_%04d.jpg", number));
    }

    /** 卸载 Verity 原生开场帧纹理（第 1~248 帧）；优化关闭时这是播完后的主要清理手段。 */
    private static void verityplus$releaseNativeFrames() {
        try {
            Minecraft mc = Minecraft.getInstance();
            for (int f = 1; f <= NATIVE_FRAME_COUNT; f++) {
                mc.getTextureManager().release(verityplus$frameLocation(f));
            }
        } catch (RuntimeException e) {
            verityplus$logFailure("释放原生开场纹理", e);
        }
    }

    /** 是否启用开场动画优化（「常规」页的开关，默认开；读取异常时按开启处理）。 */
    private static boolean verityplus$optimizeEnabled() {
        try {
            return ModConfig.isIntroOptimize();
        } catch (Throwable t) {
            return true;
        }
    }

    /** 播完/ESC 跳过时释放本次开场的全部纹理缓存。 */
    @Inject(method = "skip()V", at = @At("HEAD"), require = 0, remap = false)
    private void verityplus$releaseOnSkip(CallbackInfo ci) {
        int frames = verityplus$loadedFrames == null ? 0 : verityplus$loadedFrames.size();
        boolean title = verityplus$titleLoaded;
        IntroAudioStart.clear();
        verityplus$releaseAll();
        verityplus$stopDecoder();
        // 无论开关开还是关，都把原生开场纹理（第 1~248 帧）卸载干净；
        // 关闭优化时 Verity 走原生 blit，这些就是它注册的全部开场纹理。
        verityplus$releaseNativeFrames();
        if (!verityplus$optimizeEnabled()) {
            Log.info("[Intro] 开场优化已关闭：已卸载本次注册的原生开场纹理（1~248）");
        }
        if (frames > 0 || title) {
            Log.info("[Intro] 已释放开场纹理缓存: 逐帧 " + frames + " 张"
                    + (title ? " + 标题底图" : ""));
        }
    }

    /**
     * 包住 {@code IntroVideoScreen.render} 里的 {@code GuiGraphics.blit(...)}。
     * <p>{@code m_280163_} 是实例方法，所以处理器第一个参数是接收者 {@code GuiGraphics}，
     * 最后是 {@code Operation<Void>}（{@code blit} 返回 void）。
     */
    @WrapOperation(
            method = "m_88315_(Lnet/minecraft/client/gui/GuiGraphics;IIF)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;m_280163_("
                            + "Lnet/minecraft/resources/ResourceLocation;IIFFIIII)V"),
            require = 0,
            remap = false)
    private void verityplus$reuseFrames(GuiGraphics graphics, ResourceLocation frame,
                                        int x, int y, float u, float v,
                                        int width, int height, int texWidth, int texHeight,
                                        Operation<Void> original) {
        // 关闭「开场动画优化」：完全透传 Verity 原生的 blit（原版加载、原版时间轴）。
        if (!verityplus$optimizeEnabled()) {
            original.call(graphics, frame, x, y, u, v, width, height, texWidth, texHeight);
            return;
        }
        int number = frameNumber(frame);
        if (number < 0) {
            original.call(graphics, frame, x, y, u, v, width, height, texWidth, texHeight);
            return;
        }

        // 记录第 1~134 帧之间进入 blit 包装的时间间隔，用来确认每 0.5 秒一次的卡顿是否消失。
        if (number >= 1 && number <= LAST_OWN_FRAME) {
            long now = System.nanoTime();
            if (verityplus$lastFrameNanos != 0L) {
                long gap = now - verityplus$lastFrameNanos;
                if (gap > verityplus$maxFrameGapNanos) verityplus$maxFrameGapNanos = gap;
            }
            verityplus$lastFrameNanos = now;
            verityplus$frameSamples++;
        } else if (number >= LAST_OWN_FRAME + 1 && !verityplus$statsLogged
                && verityplus$frameSamples > 0) {
            verityplus$statsLogged = true;
            Log.info("[Intro] 异步播放统计: 自有帧 " + verityplus$frameSamples + " 帧，最大帧间隔 "
                    + (verityplus$maxFrameGapNanos / 1_000_000L) + " ms，播放中单张上传最大 "
                    + (verityplus$maxUploadNanos / 1_000_000L) + " ms（" + verityplus$inPlayUploads
                    + " 次），超时降档 " + verityplus$timeouts + " 次，升档 " + verityplus$upgrades
                    + " 次，结束窗口 " + (verityplus$fullPreload ? "全量" : verityplus$window + " 帧"));
        }

        // 有限窗口档且异步会话还在：保留当前帧及之后 W-1 帧，已播放过的帧释放、后缺的帧补上。
        // 全量预加载档不滚动，只在结束时统一释放。
        if (verityplus$decoder != null && !verityplus$fullPreload) {
            verityplus$slideAsync(number);
        }

        // 同步批次兜底路径（预算不足、预加载/解码失败、超时降到最低档后）。
        if (verityplus$decoder == null && verityplus$window > 0
                && verityplus$window != ALL_FRAMES && verityplus$batch > 0) {
            int failures = verityplus$reconcileWindow(number, false);
            if (failures > 0) {
                verityplus$degradeToWorst(number);
            }
        }

        if (isPureBlackFrame(number)) {
            // 原来是纯黑画面，直接全屏填黑；不调用 original，也就不会触发纹理加载。
            verityplus$fillBlack(graphics);
            if (!blackLogged) {
                blackLogged = true;
                Log.info("[Intro] 已跳过纯黑帧的纹理加载，改为全屏填黑 (frame=" + number + ")");
            }
            return;
        }
        if (number >= TITLE_FIRST_FRAME && number <= TITLE_LAST_FRAME) {
            // 标题固定在音频播放到 6.95 秒才出现：166、167 帧在到点前继续填黑，到点后的第一帧显示标题。
            if ((System.nanoTime() - verityplus$audioStartNanos) / 1_000_000L
                    < TITLE_APPEAR_AFTER_AUDIO_MS) {
                verityplus$fillBlack(graphics);
                return;
            }
            // 标题稳定段：所有帧都用第 211 帧这一张纹理。
            if (!verityplus$ensureTitleBase()) {
                verityplus$fillBlack(graphics);
                return;
            }
            original.call(graphics, TITLE_BASE_FRAME, x, y, u, v, width, height, texWidth, texHeight);
            logTitleOnce(number);
            return;
        }
        if (number >= FADE_FIRST_FRAME && number < FADE_FIRST_FRAME + TITLE_FADE_ALPHA.length) {
            // 标题淡出：黑底上把第 211 帧乘上该帧的透明度再画一次，不加载 212~217 的纹理。
            if (!verityplus$ensureTitleBase()) {
                verityplus$fillBlack(graphics);
                return;
            }
            graphics.fill(x, y, x + width, y + height, 0xFF000000);
            // position_tex 的 blit 默认不开混合：不显式开启的话 alpha 不会让画面变暗，
            // 淡出会完全看不见，所以这里按标准 alpha 混合开启再画。
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            graphics.setColor(1.0f, 1.0f, 1.0f, TITLE_FADE_ALPHA[number - FADE_FIRST_FRAME]);
            try {
                original.call(graphics, TITLE_BASE_FRAME, x, y, u, v, width, height, texWidth, texHeight);
            } finally {
                // 必须恢复，否则后续 GUI 都会被染色。
                graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
                RenderSystem.disableBlend();
            }
            logTitleOnce(number);
            return;
        }
        if (number >= FIRST_OWN_FRAME && number <= LAST_OWN_FRAME && verityplus$window > 0) {
            if (verityplus$decoder != null) {
                // 异步模式（窗口或全量）：用已上传的动态纹理；缺失则超时降档或同步兜底。
                if (!verityplus$decoder.isFailed() && verityplus$decoder.isUploaded(number)) {
                    frame = IntroFrameDecoder.dynamicLocation(number);
                } else {
                    verityplus$handleLateFrame(number);
                    if (verityplus$decoder != null) {
                        if (verityplus$decoder.isUploaded(number)) {
                            frame = IntroFrameDecoder.dynamicLocation(number);
                        } else {
                            verityplus$fillBlack(graphics);
                            return;
                        }
                    }
                }
            }
            if (verityplus$decoder == null) {
                // 同步最保守兜底（或 prepare 失败后 window=0 的按需加载由下方直接走 original）。
                if (verityplus$batch > 0) {
                    int failures = verityplus$reconcileWindow(number, false);
                    if (failures > 0) {
                        verityplus$degradeToWorst(number);
                    }
                }
                if (!verityplus$ensureFrame(number)) {
                    verityplus$fillBlack(graphics);
                    return;
                }
            }
        }
        original.call(graphics, frame, x, y, u, v, width, height, texWidth, texHeight);
    }

    private static void verityplus$fillBlack(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        graphics.fill(0, 0, mc.getWindow().getGuiScaledWidth(),
                mc.getWindow().getGuiScaledHeight(), 0xFF000000);
    }

    private void logTitleOnce(int number) {
        if (titleLogged) return;
        titleLogged = true;
        long elapsedMs = (System.nanoTime() - verityplus$audioStartNanos) / 1_000_000L;
        Log.info("[Intro] 标题段已复用第 211 帧底图，淡出帧改用透明度叠加 (frame=" + number
                + ", 音效开始后 " + elapsedMs + " ms)");
    }

    /** 从 {@code textures/intro/frame_0142.jpg} 这样的路径里取出帧号；不是帧文件时返回 -1。 */
    private static int frameNumber(ResourceLocation frame) {
        if (frame == null) return -1;
        String path = frame.getPath();
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        if (!name.startsWith("frame_") || !name.endsWith(".jpg")) return -1;
        try {
            return Integer.parseInt(name.substring("frame_".length(), name.length() - ".jpg".length()));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Verity 6.1.0 开场视频的纯黑帧：帧 1~2、135~165、218~248。 */
    private static boolean isPureBlackFrame(int number) {
        return (number >= 1 && number <= 2)
                || (number >= 135 && number <= 165)
                || (number >= 218 && number <= 248);
    }

}
