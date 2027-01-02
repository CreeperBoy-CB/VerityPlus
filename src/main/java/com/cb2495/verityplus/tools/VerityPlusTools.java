package com.cb2495.verityplus.tools;

import com.cb2495.verityplus.util.Log;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import varmite.verity.event.WorldSpawnData;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * VerityPlus 追加给 Verity 的工具集合。
 *
 * <p>由 {@code AiApiToolsMixin} 在 Verity 构建 AI 服务时，和 Verity 自己的
 * {@code varmite.verity.entity.llm.actions.Tools} 一起交给 LangChain4j。
 * 工具方法用 {@code @Tool} / {@code @P} 描述，工具名就是方法名。
 */
public final class VerityPlusTools {
    /** 由 Mixin 从 Verity 自己的 Tools 实例上抄过来，线程/世界上下文与原版工具一致。 */
    public ServerPlayer player;
    public ServerLevel level;
    public MinecraftServer server;

    /** 工具授权后允许离开的时长（毫秒）。 */
    private static final long LEAVE_WINDOW_MS = 60_000L;

    /** 被授权的玩家名（统一存小写）与授权截止时刻（毫秒时间戳）。 */
    private static volatile String allowedPlayer;
    private static volatile long allowedUntil;
    /** 成功授权的次数（单调递增）；暂停界面拦截处用它判断是否需要把退出按钮还原。 */
    private static volatile long grantSerial;

    @Tool(value = {"Allow a player to leave the game through the quit button for a while. Use only when the player sincerely asks to leave or says goodbye and you agree to let them go. Does not work while your demon is loose: it returns \"Too late.\""})
    public String allow_player_to_leave(
            @P(name = "player_name", description = "Exact name of the player who is allowed to leave") String player_name) {
        return this.serverCall(() -> {
            String requested = player_name == null ? "" : player_name.trim();
            WorldSpawnData spawn = WorldSpawnData.get(this.server.overworld());
            if (spawn.hasLiveDemon()) {
                Log.info("[Tools] LEAVE_REFUSED | demon active | requested=" + requested);
                return "Too late.";
            }
            ServerPlayer target = this.server.getPlayerList().getPlayerByName(requested);
            if (target == null) {
                return "No online player named '" + requested + "'.";
            }
            String canonical = target.getGameProfile().getName();
            allowedPlayer = canonical.toLowerCase(Locale.ROOT);
            allowedUntil = System.currentTimeMillis() + LEAVE_WINDOW_MS;
            grantSerial++;
            Log.info("[Tools] LEAVE_GRANTED | player=" + canonical + " | windowMs=" + LEAVE_WINDOW_MS);
            return "Allowed " + canonical + " to leave for the next 60 seconds.";
        });
    }

    /**
     * 该玩家当前是否被允许从暂停界面退出：名字匹配且仍在 1 分钟窗口内。
     * 窗口过了自动视为失效（回锁），不需要额外的定时器。
     */
    public static boolean mayLeave(String playerName) {
        if (playerName == null) return false;
        String allowed = allowedPlayer;
        if (allowed == null || !allowed.equalsIgnoreCase(playerName)) return false;
        return System.currentTimeMillis() < allowedUntil;
    }

    /** 最近一次成功授权的序号；暂停界面拦截处据此把已闪避/消失的退出按钮还原。 */
    public static long grantSerial() {
        return grantSerial;
    }

    /** 立即撤销尚未用完的离开授权并回锁；玩家退出使用或离开世界时调用。 */
    public static void revoke() {
        String allowed = allowedPlayer;
        allowedPlayer = null;
        allowedUntil = 0L;
        if (allowed != null) {
            Log.info("[Tools] LEAVE_REVOKED | player=" + allowed);
        }
    }

    /** 和 Verity 原版 Tools 一样：把实际逻辑切到服务端主线程执行，最多等 10 秒。 */
    private <T> T serverCall(Supplier<T> task) {
        if (this.server == null) {
            throw new IllegalStateException("No server available for tool execution.");
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        this.server.execute(() -> {
            try {
                future.complete(task.get());
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        try {
            return future.get(10L, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new IllegalStateException("Server did not respond in time.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for server.", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            if (cause instanceof RuntimeException re) throw re;
            throw new IllegalStateException(cause);
        }
    }
}
