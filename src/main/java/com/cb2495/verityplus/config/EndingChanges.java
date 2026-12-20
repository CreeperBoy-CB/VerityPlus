package com.cb2495.verityplus.config;

import com.cb2495.verityplus.util.Log;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import varmite.verity.entity.llm.store.memory.VerityMemoryManager;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 当前存档的路线记忆：只在正式路线结算时新增一条事件；AI 不能写删这些键。 */
public final class EndingChanges {
    private EndingChanges() {}
    public static final String CALM = "玩家感化", FIGHT = "玩家击败";

    public static boolean isProtected(String key) {
        return CALM.equals(key) || FIGHT.equals(key) || key.startsWith("calm_") || key.startsWith("fight_")
                || key.equalsIgnoreCase("calm") || key.equalsIgnoreCase("fight") || key.equals("vb_route_guard");
    }

    public static String guardKeyword(String key) {
        return key != null && !key.isEmpty() && (isProtected(key) || key.equalsIgnoreCase("route") || key.equalsIgnoreCase("ending")) ? "vb_route_guard" : key;
    }

    private static int parseCounter(String key) {
        try { return Integer.parseInt(key.substring(key.lastIndexOf("_") + 1)); } catch (RuntimeException ignored) { return 0; }
    }


    public static String text(String name, int route) {
        if (route == VerityPlusWorldData.ROUTE_CALM) {
            return "When your Demon ran out of control, " + name + " brought back your sanity. You hope they will keep their word. If they have broken it repeatedly, call “transform_next_day”.";
        }
        // return name + " defeated your Demon form. You can no longer transform into a Demon. If your current karma is below 5, you fear the player. If it is above 15, you feel deeply grateful to them, since you will never lose control again. If it is between 5 and 15 inclusive, follow only AUTHORITATIVE STATE. Apply whichever rule matches the current karma and switch as it changes. Keep this in mind without bringing it up repeatedly.";
        return name + " defeated your Demon form and returned you to normal. You will never transform into a Demon again.";
    }

    public static synchronized void settle(ServerLevel level, VerityPlusWorldData data) {
        MinecraftServer server = level.getServer();
        if (level != server.overworld() || data.endingSettledAt < 0 || !data.endingRouteLocked) return;
        if (data.endingRoute != VerityPlusWorldData.ROUTE_CALM && data.endingRoute != VerityPlusWorldData.ROUTE_FIGHT) return;
        List<ServerPlayer> players = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.server != server || player.isRemoved() || !player.getUUID().equals(player.getGameProfile().getId())) continue;
            String name = player.getGameProfile().getName();
            if (name != null && name.matches("[A-Za-z0-9_]{1,16}")) players.add(player);
        }
        if (players.isEmpty()) return;
        Map<String, String> writes = new LinkedHashMap<>();
        Map<String, String> removals = new LinkedHashMap<>();
        boolean fight = data.endingRoute == VerityPlusWorldData.ROUTE_FIGHT;
        for (ServerPlayer player : players) {
            String name = player.getGameProfile().getName();
            writes.put(fight ? FIGHT : CALM, text(name, data.endingRoute));
            writes.put(eventKey(fight ? "fight" : "calm", name, data.endingSettledAt),
                    Instant.ofEpochMilli(data.endingSettledAt).atZone(ZoneId.systemDefault()).toLocalDate().toString() + " ("
                            + Instant.ofEpochMilli(data.endingSettledAt).atZone(ZoneId.systemDefault()).getHour() + ":00)");
        }
        removals.put(fight ? CALM : FIGHT, "");
        if (!fight) {
            String name = players.get(0).getGameProfile().getName();
            boolean sameRun = data.routeStamp == data.endingSettledAt && name.equals(data.routeStampPlayer);
            int occurrence = sameRun ? Math.max(1, parseCounter("calm_" + name + "_" + data.routeStamp)) : 1;
            for (String key : VerityMemoryManager.get().getAllKeys()) {
                if (key.matches("calm_" + java.util.regex.Pattern.quote(name) + "_\\d+")) occurrence = Math.max(occurrence, parseCounter(key) + 1);
            }
            String event = writes.remove(eventKey("calm", name, data.endingSettledAt));
            removals.put(eventKey("calm", name, data.endingSettledAt), "");
            writes.put("calm_" + name + "_" + occurrence, event);
        } else {
            for (String key : VerityMemoryManager.get().getAllKeys()) if (key.startsWith("calm_")) removals.put(key, key);
        }
        for (String key : writes.keySet()) removals.remove(key);
        // 所有写入均经原生 store，不另开文件句柄/缓存；另一名玩家的同类记忆不被覆盖。
        for (Map.Entry<String, String> e : removals.entrySet()) { if (VerityMemoryManager.get().getMemory(e.getKey()) != null) VerityMemoryManager.get().removeMemory(e.getKey()); }
        for (Map.Entry<String, String> e : writes.entrySet()) VerityMemoryManager.get().addMemory(e.getKey(), e.getValue());
        data.routeStamp = data.endingSettledAt;
        data.routeStampPlayer = players.get(0).getGameProfile().getName();
        data.setDirty();
        Log.info("[RouteMemory] applied | ROUTE=" + VerityPlusWorldData.name(data.endingRoute));
    }

    public static String eventKey(String route, String player, long at) {
        return route + "_" + player + "_" + at;
    }
}
