package com.cb2495.verityplus.client.intro;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 开场视频的后台解码与逐帧纹理缓存会话（只用于有限显存档）。
 *
 * <p>一帧 1920×1080 JPEG 同步解码上传约 33 ms；原来每批 12 张在渲染线程上集中
 * 解码上传，会每 0.5 秒卡约 0.4 秒。这里把 JPEG 解码放到 2 个后台线程，只产出
 * {@link NativeImage}（不接触 OpenGL）；渲染线程调用 {@link #upload(int)} 只做
 * 纹理上传（几毫秒），由调用方小步上传并及时释放已播放过的帧。
 * 解码线程用信号量限流（初始窗口 + 半窗余量，最多 132 张），避免占用过多内存。
 * 解码线程启动 0.5 秒后会记录一次实测解码速度（帧/秒），供调用方判断能否升档。
 *
 * <p>所有 GL / TextureManager 操作（{@link #upload(int)}、{@link #releaseBefore(int)}、
 * {@link #shutdown()}）都必须在渲染线程调用。
 */
public final class IntroFrameDecoder {
    /** 需要独立纹理的帧：第 3~134 帧。 */
    public static final int FIRST_OWN_FRAME = 3;
    public static final int LAST_OWN_FRAME = 134;

    /** 最多提前解码多少张（初始窗口 + 半窗余量，最多 132）；上传一张归还一个许可。 */
    private final Semaphore permits;
    /** 已解码、待上传的 NativeImage（帧号 -> 图像）。 */
    private final Map<Integer, NativeImage> ready = new ConcurrentHashMap<>();
    /** 已上传到显存的帧号；只在渲染线程读写。 */
    private final Set<Integer> uploaded = new HashSet<>();
    private final Object lock = new Object();
    /** 下一个待解码的帧号；两个解码线程共享。 */
    private final AtomicInteger nextFrame = new AtomicInteger(FIRST_OWN_FRAME);
    /** 已成功解码的帧数（用于 0.5 秒时估算速度）。 */
    private final AtomicInteger decodedCount = new AtomicInteger();
    /** 实测解码速度（帧/秒），解码线程启动满 0.5 秒后记录一次。 */
    private volatile double measuredSpeed;
    /** 解码线程启动时刻（纳秒）。 */
    private long startNanos;
    private volatile boolean cancelled;
    private volatile boolean failed;
    private volatile Throwable failure;
    /** 后台解码线程（2 个，单线程约 50 ms/帧，跟不上 24 fps，两个并行才能稳定提前解码）。 */
    private final List<Thread> threads = new ArrayList<>();

    public IntroFrameDecoder(int permits) {
        this.permits = new Semaphore(permits);
    }

    /** 启动后台解码线程（守护线程，优先级略低于渲染线程）。 */
    public void start() {
        startNanos = System.nanoTime();
        for (int i = 0; i < 2; i++) {
            Thread t = new Thread(this::decodeAll, "VerityPlus-IntroDecoder-" + i);
            t.setDaemon(true);
            t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
            threads.add(t);
            t.start();
        }
    }

    /** 后台线程：两个线程按帧号递增认领，把第 3~134 帧解码成 NativeImage。 */
    private void decodeAll() {
        while (!cancelled) {
            if (cancelled) return;
            try {
                permits.acquire();
            } catch (InterruptedException e) {
                return;
            }
            if (cancelled) {
                permits.release();
                return;
            }
            int f = nextFrame.getAndIncrement();
            if (f > LAST_OWN_FRAME) {
                permits.release();
                return;
            }
            NativeImage image;
            try {
                ResourceLocation location = frameLocation(f);
                Resource resource = Minecraft.getInstance().getResourceManager().getResource(location)
                        .orElseThrow(() -> new FileNotFoundException(location.toString()));
                try (InputStream in = resource.open()) {
                    image = NativeImage.read(in);
                }
            } catch (Throwable t) {
                permits.release();
                failure = t;
                failed = true;
                return;
            }
            synchronized (lock) {
                if (cancelled) {
                    image.close();
                    permits.release();
                    return;
                }
                ready.put(f, image);
            }
            decodedCount.incrementAndGet();
            noteSpeed();
        }
    }

    /** 解码线程启动满 0.5 秒后，用已完成解码的帧数估算速度（帧/秒），只记一次。 */
    private void noteSpeed() {
        if (measuredSpeed > 0) return;
        long elapsed = System.nanoTime() - startNanos;
        if (elapsed >= 500_000_000L) {
            synchronized (lock) {
                if (measuredSpeed <= 0) {
                    measuredSpeed = decodedCount.get() / (elapsed / 1e9);
                }
            }
        }
    }

    /** 实测解码速度（帧/秒）；解码线程启动不足 0.5 秒时返回 0。 */
    public double decodeSpeed() {
        if (measuredSpeed > 0) return measuredSpeed;
        long elapsed = System.nanoTime() - startNanos;
        if (elapsed >= 500_000_000L) {
            synchronized (lock) {
                if (measuredSpeed <= 0) {
                    measuredSpeed = decodedCount.get() / (elapsed / 1e9);
                }
                return measuredSpeed;
            }
        }
        return 0;
    }

    public boolean hasReady(int number) {
        return ready.containsKey(number);
    }

    public boolean isFailed() {
        return failed;
    }

    public Throwable failure() {
        return failure;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public int uploadedCount() {
        return uploaded.size();
    }

    public boolean isUploaded(int number) {
        return uploaded.contains(number);
    }

    /**
     * 渲染线程：把已解码好的一帧上传成纹理并注册到自己的动态路径下。
     * 上传成功后立刻关闭 {@link NativeImage}，GPU 端只保留纹理本身——不再像
     * {@code DynamicTexture} 那样在 CPU 端额外常驻一份同样的像素（全量 132 张时约 1 GB）。
     */
    public boolean upload(int number) {
        NativeImage image = ready.remove(number);
        if (image == null) return false;
        FrameTexture texture = null;
        boolean imageClosed = false;
        try {
            texture = new FrameTexture();
            TextureUtil.prepareImage(texture.getId(), image.getWidth(), image.getHeight());
            texture.bind();
            image.upload(0, 0, 0, false);
            // 上传完成后立即释放 CPU 端像素：之后只靠 GL 纹理显示。
            image.close();
            imageClosed = true;
            Minecraft.getInstance().getTextureManager()
                    .register(dynamicLocation(number), texture);
            uploaded.add(number);
            return true;
        } catch (Throwable t) {
            try {
                if (!imageClosed) image.close();
            } catch (Throwable ignored) {
            }
            try {
                if (texture != null) texture.close();
            } catch (Throwable ignored) {
            }
            return false;
        } finally {
            permits.release();
        }
    }

    /** 渲染线程：释放已经播放过的帧（帧号小于 number）。 */
    public void releaseBefore(int number) {
        Iterator<Integer> it = uploaded.iterator();
        while (it.hasNext()) {
            int f = it.next();
            if (f < number) {
                Minecraft.getInstance().getTextureManager().release(dynamicLocation(f));
                it.remove();
            }
        }
    }

    /** 渲染线程：释放帧号大于 maxFrame 的已上传帧（动态降档时裁掉窗口尾部）。 */
    public void releaseAbove(int maxFrame) {
        Iterator<Integer> it = uploaded.iterator();
        while (it.hasNext()) {
            int f = it.next();
            if (f > maxFrame) {
                Minecraft.getInstance().getTextureManager().release(dynamicLocation(f));
                it.remove();
            }
        }
    }

    /** 渲染线程：停掉解码线程、关闭未上传图像、释放已上传纹理；返回释放的纹理张数。 */
    public int shutdown() {
        synchronized (lock) {
            cancelled = true;
            for (NativeImage image : ready.values()) {
                try {
                    image.close();
                } catch (Throwable ignored) {
                }
            }
            ready.clear();
        }
        for (Thread t : threads) t.interrupt();
        int released = 0;
        for (int f : new ArrayList<>(uploaded)) {
            Minecraft.getInstance().getTextureManager().release(dynamicLocation(f));
            released++;
        }
        uploaded.clear();
        return released;
    }

    /** 异步上传后的动态纹理位置（与 Verity 原始 JPEG 路径分开，避免触发同步加载）。 */
    public static ResourceLocation dynamicLocation(int number) {
        return ResourceLocation.fromNamespaceAndPath("verityplus",
                String.format(Locale.ROOT, "intro_cache/frame_%04d", number));
    }

    private static ResourceLocation frameLocation(int number) {
        return ResourceLocation.fromNamespaceAndPath("verity",
                String.format(Locale.ROOT, "textures/intro/frame_%04d.jpg", number));
    }

    /** 只承担一张已上传纹理的 GL id 和释放；像素在上传后立即关闭，不常驻 CPU 内存。 */
    private static final class FrameTexture extends AbstractTexture {
        @Override
        public void load(ResourceManager resourceManager) throws IOException {
            // 上传已在 upload() 中手动完成，TextureManager.register 触发的 load 无需再做任何事。
        }
    }
}
