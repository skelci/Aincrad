package com.aincrad.paper.hud;

import com.aincrad.paper.AincradPaperPlugin;
import com.aincrad.paper.skills.PaperSkillService;
import com.aincrad.paper.skills.PaperSkillService.SkillDef;
import org.bukkit.entity.Player;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Pushes aincrad:skill_state (drive slot -> ability, remaining and total cooldown) so the
 * client bar cannot lie. Body layout must stay in step with com.aincrad.network.SkillStatePayload:
 *   byte slotCount, then per slot: byte bound, byte nameLen, nameLen ASCII bytes,
 *   int remainingMs, int totalMs.
 */
public final class SkillStateSync {

    public static final String CHANNEL = "aincrad:skill_state";
    private static final int NAME_MAX = 32;

    private static AincradPaperPlugin plugin;
    private static final boolean ENABLED = false;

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
            ByteArrayOutputStream bs = new ByteArrayOutputStream();
            DataOutputStream d = new DataOutputStream(bs);
            d.writeByte(PaperSkillService.SLOT_COUNT);
            for (int slot = 0; slot < PaperSkillService.SLOT_COUNT; slot++) {
                SkillDef def = service.boundSkill(player, slot);
                if (def == null) {
                    d.writeByte(0);
                    d.writeByte(0);
                    d.writeInt(0);
                    d.writeInt(0);
                    continue;
                }
                byte[] name = ascii(def.name());
                d.writeByte(1);
                d.writeByte(name.length);
                d.write(name);
                d.writeInt((int) Math.min(Integer.MAX_VALUE,
                        PaperSkillService.cooldownRemainingMs(player, def)));
                d.writeInt((int) Math.min(Integer.MAX_VALUE,
                        service.cooldownTotalMs(player, def)));
            }
            d.flush();
            if (!player.getListeningPluginChannels().contains(CHANNEL)) return;
            player.sendPluginMessage(owner, CHANNEL, bs.toByteArray());
        } catch (Throwable ignored) {
        }
    }

    private static byte[] ascii(String raw) {
        String s = raw == null ? "" : raw;
        StringBuilder sb = new StringBuilder(Math.min(s.length(), NAME_MAX));
        for (int i = 0; i < s.length() && sb.length() < NAME_MAX; i++) {
            char c = s.charAt(i);
            sb.append(c < 32 || c > 126 ? '?' : c);
        }
        return sb.toString().getBytes(StandardCharsets.US_ASCII);
    }
}
