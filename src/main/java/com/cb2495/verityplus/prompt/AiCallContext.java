package com.cb2495.verityplus.prompt;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import varmite.verity.entity.verity.VerityEntity;

/**
 * 一次 AI 请求内的上下文（玩家名与所在世界），供 {@code AiAPI.getSystemPrompt} 的
 * Mixin 处理器读取。
 *
 * <p>Verity 6.1.0 起 {@code getSystemPrompt} 只接收天数、Karma、demon 状态和世界描述，
 * 不再带玩家/世界参数。这些信息在 {@code AiAPI.ask} 入口处仍然齐全，所以在那里存进
 * {@link ThreadLocal}，同一线程随后调用 {@code getSystemPrompt} 时再取出。
 */
public final class AiCallContext {
    private AiCallContext() {}

    private static final ThreadLocal<ServerLevel> LEVEL = new ThreadLocal<>();
    private static final ThreadLocal<String> PLAYER_NAME = new ThreadLocal<>();

    /** 在 {@code AiAPI.ask} 入口调用：记下本次请求的玩家名与所在世界。 */
    public static void beginAsk(ServerPlayer player, VerityEntity verity) {
        ServerLevel level = null;
        if (verity != null && verity.level() instanceof ServerLevel verityLevel) {
            level = verityLevel;
        } else if (player != null && player.level() instanceof ServerLevel playerLevel) {
            level = playerLevel;
        }
        LEVEL.set(level);
        String name = player != null && player.getGameProfile() != null
                ? player.getGameProfile().getName() : null;
        PLAYER_NAME.set(name);
    }

    /** 本次请求所在的服务端世界；取不到时为 {@code null}。 */
    public static ServerLevel level() {
        return LEVEL.get();
    }

    /** 本次请求的玩家名；取不到时为 {@code null}。 */
    public static String playerName() {
        return PLAYER_NAME.get();
    }

    /**
     * 清掉当前线程的上下文。
     * <p>在 {@code AiAPI.ask} 返回时调用，避免工作线程继续持有旧的世界或玩家引用。
     */
    public static void clear() {
        LEVEL.remove();
        PLAYER_NAME.remove();
    }
}
