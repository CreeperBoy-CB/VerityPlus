package com.cb2495.verityplus.client;

import com.cb2495.verityplus.VerityPlus;
import com.cb2495.verityplus.config.VeritySpec;
import com.cb2495.verityplus.util.Lang;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Verity 开始播放自我介绍（{@code verity:intro}）时，按音频节奏在聊天栏逐句显示。
 *
 * <h3>触发点</h3>
 * 原版 {@code VerityEntity} 的客户端 tick 里调用 {@code level.playLocalSound} 播放
 * {@code ModSounds.INTRODUCTION}。声音最终进入 {@code SoundEngine} 前会经过
 * {@code ForgeHooksClient.playSound}，在那里发出 {@link PlaySoundEvent}。
 * 这里监听该事件，只认命名空间 {@code verity}、路径 {@code intro} 的原始声音，
 * 因此不需要再往 {@code VerityEntity} 里加 Mixin。
 *
 * <h3>时间点</h3>
 * 四句分别在开播后的第 0、32、63、85 刻显示（20 刻 = 1 秒）。
 * 用 {@link TickEvent.ClientTickEvent} 的 END 阶段倒计时；{@code displayClientMessage}
 * 在客户端 tick 里调用，避免在音效线程碰聊天栏。
 *
 * <h3>称呼与译文</h3>
 * 称呼取自 Verity 配置的 {@code VERITY_CUSTOM_NAME}（默认 {@code Verity}）。
 * 四句正文是我们自己模组的文案，直接走 {@link Lang} 的翻译键
 * （{@code intro.line1} ~ {@code intro.line4}），由游戏语言决定显示哪种语言；
 * 不受「聊天栏中文翻译」开关影响。
 */
@Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT)
public final class VerityIntroChat {

    private VerityIntroChat() {}

    /** 四句相对于 intro 开播的刻数。 */
    private static final int[] TICK_OFFSETS = {0, 32, 63, 85};

    /** 四句正文的翻译键（不含 {@code verityplus.} 前缀），见 assets/verityplus/lang。 */
    private static final String[] LINE_KEYS = {
            "intro.line1",
            "intro.line2",
            "intro.line3",
            "intro.line4"
    };

    private static final String DEFAULT_NAME = "Verity";

    /** 倒计时是否在跑；下一句该发第几句；距离下一句还差几刻。 */
    private static boolean active;
    private static int nextLine;
    private static int countdown;

    /** 开始播放 intro 时所在的客户端世界；换世界/退出时据此作废未发完的台词。 */
    private static Object trackedLevel;

    /**
     * 监听声音进入引擎。{@code PlaySoundEvent} 在 Forge 主事件总线上、仅客户端触发；
     * 名字必须用原始声音的完整 id 判断——{@code getName()} 只给路径，且别的模组也可能改名。
     */
    @SubscribeEvent
    public static void onPlaySound(PlaySoundEvent event) {
        SoundInstance sound = event.getOriginalSound();
        if (sound == null) return;
        ResourceLocation id = sound.getLocation();
        if (id == null || !"verity".equals(id.getNamespace()) || !"intro".equals(id.getPath())) return;

        // 新的 intro 开始：从头排队；上一轮没发完的直接作废
        trackedLevel = Minecraft.getInstance().level;
        active = true;
        nextLine = 0;
        countdown = 0;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !active) return;

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.level != trackedLevel) {
            reset();
            return;
        }

        // 先减再判断：倒数到 0 的这一 tick 发送；下一句的倒计时取相邻两个时间点之差
        if (countdown > 0 && --countdown > 0) return;

        MutableComponent message = Component.literal("<" + speaker() + ">");
        message.append(Lang.text(LINE_KEYS[nextLine++]));
        player.displayClientMessage(message, false);

        if (nextLine >= LINE_KEYS.length) {
            reset();
        } else {
            countdown = TICK_OFFSETS[nextLine] - TICK_OFFSETS[nextLine - 1];
        }
    }

    private static void reset() {
        active = false;
        nextLine = 0;
        countdown = 0;
        trackedLevel = null;
    }

    /** 读取 Verity 的自定义名称；空值时与 Verity 自身一致回退到 {@code Verity}。 */
    private static String speaker() {
        try {
            Object value = VeritySpec.get("VERITY_CUSTOM_NAME");
            if (value == null) return DEFAULT_NAME;
            String name = String.valueOf(value).strip();
            return name.isEmpty() || "null".equals(name) ? DEFAULT_NAME : name;
        } catch (RuntimeException | LinkageError e) {
            return DEFAULT_NAME;
        }
    }
}
