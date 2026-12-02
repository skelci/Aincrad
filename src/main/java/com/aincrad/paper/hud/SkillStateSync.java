package com.aincrad.paper.hud;

import com.aincrad.paper.AincradPaperPlugin;
import com.aincrad.paper.skills.PaperSkillService;
import com.aincrad.paper.skills.PaperSkillService.SkillDef;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.nio.charset.StandardCharsets;

/**
 * Pushes aincrad:skill_state (drive slot -> ability, icon, remaining and total cooldown) so the
 * client bar cannot lie. The body is ONE UTF-8 string, mirroring com.aincrad.network.SkillStatePayload:
 *
 *   slot0;slot1;...;slot8
 *   slot = ""  (unbound)  |  name "|" icon "|" remainingMs "|" totalMs
 *
 * Delimiters and control chars are stripped from every field, so the client's split can never
 * land on a wrong offset, and no length prefixes have to agree between the two sides.
 */
public final class SkillStateSync {

    public static final String CHANNEL = "aincrad:skill_state";
    private static final char SLOT_SEP = ';';
    private static final char FIELD_SEP = '|';
    private static final int FIELD_MAX = 32;
    private static final long MAX_MS = 86_400_000L;

    private static AincradPaperPlugin plugin;
    private static final boolean ENABLED = true;

    private SkillStateSync() {
    }

    public static void start(AincradPaperPlugin plugin) {
        SkillStateSync.plugin = plugin;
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
        if (owner == null) return;
        PaperSkillService service = owner.getSkillService();
        if (service == null) return;
        try {
            if (!player.getListeningPluginChannels().contains(CHANNEL)) return;
            player.sendPluginMessage(owner, CHANNEL,
                    body(player, service).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }
    }

    static String body(Player player, PaperSkillService service) {
        StringBuilder sb = new StringBuilder(PaperSkillService.SLOT_COUNT * 24);
        for (int slot = 0; slot < PaperSkillService.SLOT_COUNT; slot++) {
            if (slot > 0) sb.append(SLOT_SEP);
            SkillDef def;
            try {
                def = service.boundSkill(player, slot);
            } catch (Throwable ignored) {
                continue;
            }
            if (def == null) continue;
            sb.append(field(def.name())).append(FIELD_SEP)
                    .append(field(iconName(def))).append(FIELD_SEP)
                    .append(millis(safeRemaining(player, def))).append(FIELD_SEP)
                    .append(millis(safeTotal(player, service, def)));
        }
        return sb.toString();
    }

    private static String iconName(SkillDef def) {
        Material icon = def.icon();
        return icon == null ? "" : icon.name();
    }

    private static long safeRemaining(Player player, SkillDef def) {
        try {
            return PaperSkillService.cooldownRemainingMs(player, def);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static long safeTotal(Player player, PaperSkillService service, SkillDef def) {
        try {
            return service.cooldownTotalMs(player, def);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static long millis(long raw) {
        return Math.max(0L, Math.min(MAX_MS, raw));
    }

    /** A field can never contain ';' or '|', control characters, or more than FIELD_MAX chars. */
    private static String field(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), FIELD_MAX));
        for (int i = 0; i < raw.length() && sb.length() < FIELD_MAX; i++) {
            char c = raw.charAt(i);
            sb.append(c == SLOT_SEP || c == FIELD_SEP || c < 0x20 || c == 0x7F ? ' ' : c);
        }
        return sb.toString().trim();
    }
}
