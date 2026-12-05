package com.aincrad.paper.party;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Keeps parties across restarts in data/Aincrad/parties.yml, same lifecycle as
 * AccessoryPersistence (load on enable, autosave every 5 min, save on quit and disable).
 *
 * Deliberately not persisted:
 * <ul>
 *   <li>pending invites - they expire after 60 s, so a revived one would offer a party that
 *       has already moved on;</li>
 *   <li>raid groups - a formation that outlives a restart would silently re-link loot for
 *       people who went home.</li>
 * </ul>
 *
 * A party nobody touched for {@link #IDLE_PRUNE} is dropped at load. Touch time advances on
 * membership, rule and XP-share changes, so a party that plays most days never ages out.
 *
 * Every read is defensive: a corrupt uuid, enum name, level or name loses that entry and logs
 * nothing fatal, because a party file must never be able to stop the server from booting.
 */
public final class PartyPersistence {

    private static final Duration IDLE_PRUNE = Duration.ofDays(7);

    private PartyPersistence() {}

    private static File file() {
        return new File("data/Aincrad/parties.yml");
    }

    public static void wire(JavaPlugin plugin) {
        int restored = load();
        if (restored > 0) {
            plugin.getLogger().info("Restored " + restored + " part" + (restored == 1 ? "y" : "ies")
                    + " from parties.yml");
        }
        plugin.getServer().getScheduler()
                .runTaskTimer(plugin, PartyPersistence::saveAll, 6000L, 6000L);
        plugin.getServer().getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void onQuit(PlayerQuitEvent event) {
                if (PartyManager.getInstance().isInParty(event.getPlayer().getUniqueId())) saveAll();
            }

            @EventHandler
            public void onDisable(PluginDisableEvent event) {
                if (event.getPlugin().equals(plugin)) saveAll();
            }
        }, plugin);
    }

    public static void saveAll() {
        try {
            YamlConfiguration y = new YamlConfiguration();
            for (Party party : PartyManager.getInstance().getAllParties()) {
                String base = "parties." + party.getPartyId() + ".";
                y.set(base + "leader", party.getLeaderId().toString());
                y.set(base + "loot", party.getLootRule().name());
                y.set(base + "join", party.getJoinMode().name());
                y.set(base + "created", party.getCreationTime().toEpochMilli());
                y.set(base + "active", party.getLastActive().toEpochMilli());
                for (PartyMember m : party.getMembers()) {
                    String mb = base + "members." + m.getPlayerId() + ".";
                    y.set(mb + "name", m.getName());
                    y.set(mb + "level", m.getLevel());
                    y.set(mb + "role", m.getRole().name());
                    y.set(mb + "joined", m.getJoinTime().toEpochMilli());
                }
                for (java.util.Map.Entry<UUID, Double> e : party.getXpShareSnapshot().entrySet()) {
                    if (e.getValue() != 0.0) y.set(base + "xp." + e.getKey(), e.getValue());
                }
            }
            File f = file();
            f.getParentFile().mkdirs();
            y.save(f);
        } catch (Exception ex) {
            System.err.println("Failed to save parties.yml: " + ex.getMessage());
        }
    }

    /** @return the number of parties adopted; anything unreadable is skipped. */
    public static int load() {
        File f = file();
        if (!f.exists()) return 0;
        ConfigurationSection parties = YamlConfiguration.loadConfiguration(f)
                .getConfigurationSection("parties");
        if (parties == null) return 0;

        PartyManager pm = PartyManager.getInstance();
        int count = 0;
        for (String key : parties.getKeys(false)) {
            ConfigurationSection s = parties.getConfigurationSection(key);
            UUID partyId = parseUuid(key);
            if (s == null || partyId == null) continue;
            UUID leaderId = parseUuid(s.getString("leader", ""));
            if (leaderId == null) {
                // A garbage leader must cost the leader field, not the whole party.
                ConfigurationSection scan = s.getConfigurationSection("members");
                if (scan != null) {
                    for (String mk : scan.getKeys(false)) {
                        UUID id = parseUuid(mk);
                        if (id != null) { leaderId = id; break; }
                    }
                }
            }
            if (leaderId == null) continue;

            Instant created = Instant.ofEpochMilli(
                    s.getLong("created", System.currentTimeMillis()));
            Instant active = Instant.ofEpochMilli(s.getLong("active", created.toEpochMilli()));
            if (Duration.between(active, Instant.now()).compareTo(IDLE_PRUNE) > 0) continue;

            Party party = new Party(partyId, leaderId,
                    enumOr(PartyLootRule.class, s.getString("loot"), PartyLootRule.NEED_GREED),
                    enumOr(Party.JoinMode.class, s.getString("join"), Party.JoinMode.INVITE_ONLY),
                    created, active);

            ConfigurationSection members = s.getConfigurationSection("members");
            if (members != null) {
                for (String mk : members.getKeys(false)) {
                    UUID id = parseUuid(mk);
                    ConfigurationSection ms = members.getConfigurationSection(mk);
                    if (id == null || ms == null) continue;
                    if (pm.isInParty(id)) {
                        // Two stored parties claiming one player: keep whoever got in first.
                        party = null;
                        break;
                    }
                    try {
                        party.addRestoredMember(id, ms.getString("name", "Steve"),
                                Math.max(1, ms.getInt("level", 1)),
                                enumOr(PartyMember.Role.class, ms.getString("role"),
                                        PartyMember.Role.DPS),
                                Instant.ofEpochMilli(ms.getLong("joined", created.toEpochMilli())));
                    } catch (IllegalArgumentException ex) {
                        // Blank name or impossible level: drop that member, keep the party.
                    }
                }
            }
            if (party == null || party.getMemberCount() == 0) continue;

            ConfigurationSection xp = s.getConfigurationSection("xp");
            if (xp != null) {
                for (String xk : xp.getKeys(false)) {
                    UUID id = parseUuid(xk);
                    if (id != null && party.isMember(id)) party.restoreXpShare(id, xp.getDouble(xk));
                }
            }
            if (!party.isMember(party.getLeaderId())) {
                party.transferLeadership(party.getMembers().get(0).getPlayerId());
            }
            pm.restoreParty(party);
            count++;
        }
        return count;
    }

    private static UUID parseUuid(String raw) {
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static <E extends Enum<E>> E enumOr(Class<E> type, String raw, E fallback) {
        if (raw != null) {
            try {
                return Enum.valueOf(type, raw);
            } catch (IllegalArgumentException ignored) {
                return fallback;
            }
        }
        return fallback;
    }
}
