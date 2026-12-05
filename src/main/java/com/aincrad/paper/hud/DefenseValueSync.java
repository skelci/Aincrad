package com.aincrad.paper.hud;

import com.aincrad.paper.AincradPaperPlugin;
import com.aincrad.paper.listener.ItemMechanicListener;
import org.bukkit.entity.Player;

import java.nio.charset.StandardCharsets;

/**
 * Pushes aincrad:defense so the client can print the real defence total where the vanilla armour
 * row used to be. The body is ONE UTF-8 string mirroring com.aincrad.network.DefensePayload:
 *
 *   "<defense>"      one decimal, clamped to [0, MAX_DEFENSE], e.g. "24.0"
 *
 * No length prefixes at all, so the two sides cannot drift out of alignment the way a struct does.
 * The value is exactly ItemMechanicListener.totalDefense() — level defence + worn Aincrad gear +
 * accessory bonus — the number the damage maths actually use. Nothing is computed client-side.
 *
 * Same defensive shape as SkillStateSync: a getListeningPluginChannels() guard (never send to a
 * client that has no receiver), 20-tick cadence, and Throwable-swallowing so a maths failure skips
 * one frame instead of touching the connection.
 */
public final class DefenseValueSync {

    public static final String CHANNEL = "aincrad:defense";
    private static final double MAX_DEFENSE = 9999.0;

    private static AincradPaperPlugin plugin;
    private static final boolean ENABLED = true;

    private DefenseValueSync() {
    }

    public static void start(AincradPaperPlugin plugin) {
        DefenseValueSync.plugin = plugin;
        if (!ENABLED) return;
        try {
            plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
        } catch (Throwable ignored) {
        }
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : plugin.getServer().getOnlinePlayers()) send(p);
        }, 40L, 20L);
    }

    public static void send(Player player) {
        if (!ENABLED) return;
        AincradPaperPlugin owner = plugin;
        if (owner == null || player == null) return;
        try {
            if (!player.getListeningPluginChannels().contains(CHANNEL)) return;
            player.sendPluginMessage(owner, CHANNEL,
                    body(player).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }
    }

    static String body(Player player) {
        double defense;
        try {
            defense = ItemMechanicListener.totalDefense(player);
        } catch (Throwable ignored) {
            defense = 0.0;
        }
        if (!(defense > 0.0)) return "0.0";             // NaN- and negative-safe
        return String.format(java.util.Locale.ROOT, "%.1f", Math.min(MAX_DEFENSE, defense));
    }
}
