package com.aincrad.paper.guild;

import com.aincrad.paper.persistence.DataStore;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Singleton manager for all guilds on the server.
 * Handles lifecycle, membership, permissions, and persistence.
 */
public final class GuildManager {
    private static GuildManager instance;

    private final Map<String, Guild> guildsByName = new ConcurrentHashMap<>();
    private final DataStore dataStore;

    private GuildManager(DataStore dataStore) {
        this.dataStore = dataStore;
    }

    public static synchronized GuildManager getInstance(DataStore dataStore) {
        if (instance == null) {
            instance = new GuildManager(dataStore);
        }
        return instance;
    }

    public static GuildManager getInstance() {
        if (instance == null) throw new IllegalStateException("GuildManager not initialized");
        return instance;
    }

    // ── Lifecycle ─────────────────────────────────────────────────────

    public Guild createGuild(String name, String tag, UUID founderUuid) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Guild name cannot be blank");
        if (guildsByName.containsKey(name)) throw new IllegalArgumentException("Guild already exists: " + name);
        Guild guild = new Guild(name, tag, founderUuid);
        guildsByName.put(name, guild);
        saveGuild(guild);
        return guild;
    }

    public boolean disbandGuild(String name, UUID actorUuid) {
        Guild guild = guildsByName.get(name);
        if (guild == null) return false;
        if (!guild.getOwnerUuid().equals(actorUuid)) return false;
        guild.markDisbanded();
        guildsByName.remove(name);
        dataStore.delete("guild_" + name);
        return true;
    }

    // ── Membership ────────────────────────────────────────────────────

    private final Map<String, Map<UUID, Long>> pendingInvites = new ConcurrentHashMap<>();
    private static final long INVITE_TTL_MS = 120_000L;

    /** Offer guild membership. The target still has to accept - an invite is not a join. */
    public boolean sendInvite(String guildName, UUID targetUuid, UUID actorUuid) {
        Guild guild = guildsByName.get(guildName);
        if (guild == null) return false;
        GuildRank actorRank = guild.getRank(actorUuid);
        if (actorRank == null || !actorRank.has(GuildRank.Permission.INVITE)) return false;
        if (guild.getRank(targetUuid) != null) return false;
        pruneInvites();
        pendingInvites.computeIfAbsent(guildName, k -> new ConcurrentHashMap<>())
                .put(targetUuid, System.currentTimeMillis() + INVITE_TTL_MS);
        return true;
    }

    public boolean acceptInvite(String guildName, UUID targetUuid) {
        pruneInvites();
        Map<UUID, Long> set = pendingInvites.get(guildName);
        if (set == null || set.remove(targetUuid) == null) return false;
        if (set.isEmpty()) pendingInvites.remove(guildName);
        Guild guild = guildsByName.get(guildName);
        return guild != null && guild.addMember(targetUuid);
    }

    public boolean declineInvite(String guildName, UUID targetUuid) {
        Map<UUID, Long> set = pendingInvites.get(guildName);
        if (set == null || set.remove(targetUuid) == null) return false;
        if (set.isEmpty()) pendingInvites.remove(guildName);
        return true;
    }

    /** Guilds that are waiting on this player's answer. */
    public List<String> invitesFor(UUID targetUuid) {
        pruneInvites();
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Map<UUID, Long>> e : pendingInvites.entrySet())
            if (e.getValue().containsKey(targetUuid)) out.add(e.getKey());
        return out;
    }

    private void pruneInvites() {
        long now = System.currentTimeMillis();
        for (Map<UUID, Long> set : pendingInvites.values())
            set.entrySet().removeIf(e -> e.getValue() <= now);
        pendingInvites.entrySet().removeIf(e -> e.getValue().isEmpty());
    }

    public boolean invitePlayer(String guildName, UUID targetUuid, UUID actorUuid) {
        Guild guild = guildsByName.get(guildName);
        if (guild == null) return false;
        GuildRank actorRank = guild.getRank(actorUuid);
        if (actorRank == null || !actorRank.has(GuildRank.Permission.INVITE)) return false;
        return guild.addMember(targetUuid);
    }

    public boolean kickMember(String guildName, UUID targetUuid, UUID actorUuid) {
        Guild guild = guildsByName.get(guildName);
        if (guild == null) return false;
        GuildRank actorRank = guild.getRank(actorUuid);
        if (actorRank == null || !actorRank.has(GuildRank.Permission.KICK_MEMBER)) return false;
        if (targetUuid.equals(actorUuid)) return false;
        GuildRank targetRank = guild.getRank(targetUuid);
        if (targetRank == null || !actorRank.canManage(targetRank)) return false;
        return guild.removeMember(targetUuid);
    }

    public boolean setRank(String guildName, UUID targetUuid, GuildRank newRank, UUID actorUuid) {
        Guild guild = guildsByName.get(guildName);
        if (guild == null) return false;
        GuildRank actorRank = guild.getRank(actorUuid);
        if (actorRank == null || !actorRank.has(GuildRank.Permission.MANAGE_SKILLS)) return false;
        GuildRank targetRank = guild.getRank(targetUuid);
        if (targetRank == null || !actorRank.canManage(targetRank)) return false;
        return guild.setRank(targetUuid, newRank);
    }

    public boolean transferOwnership(String guildName, UUID from, UUID to) {
        Guild guild = guildsByName.get(guildName);
        if (guild == null) return false;
        if (!guild.getOwnerUuid().equals(from)) return false;
        return guild.transferOwner(from, to);
    }

    // ── Skills ────────────────────────────────────────────────────────

    public boolean trainSkill(String guildName, GuildSkill skill, UUID actorUuid) {
        Guild guild = guildsByName.get(guildName);
        if (guild == null) return false;
        GuildRank actorRank = guild.getRank(actorUuid);
        if (actorRank == null || !actorRank.has(GuildRank.Permission.MANAGE_SKILLS)) return false;
        return guild.trainSkill(skill);
    }

    // ── Lookups ───────────────────────────────────────────────────────

    public Guild findByName(String name) { return guildsByName.get(name); }

    public Guild findGuildOf(UUID uuid) {
        for (Guild guild : guildsByName.values()) {
            if (guild.isMember(uuid)) return guild;
        }
        return null;
    }

    public List<Guild> listGuilds() {
        return List.copyOf(guildsByName.values());
    }

    public List<Guild> searchByName(String query) {
        String lower = query.toLowerCase();
        return guildsByName.values().stream()
                .filter(g -> g.getName().toLowerCase().contains(lower))
                .collect(Collectors.toList());
    }

    // ── Persistence ───────────────────────────────────────────────────

    public void saveGuild(Guild guild) {
        FileConfiguration config = dataStore.load("guild_" + guild.getName());
        config.set("name", guild.getName());
        config.set("tag", guild.getTag());
        config.set("owner", guild.getOwnerUuid().toString());
        config.set("createdAt", guild.getCreatedAt().toString());
        config.set("notice", guild.getNotice());
        config.set("xp.total", guild.getXp().getTotalXp());
        config.set("xp.level", guild.getXp().getLevel());

        // Members
        ConfigurationSection membersSection = config.createSection("members");
        for (Map.Entry<UUID, GuildRank> entry : guild.getMembers().entrySet()) {
            membersSection.set(entry.getKey().toString(), entry.getValue().name());
        }

        // Skills
        ConfigurationSection skillsSection = config.createSection("skills");
        for (Map.Entry<GuildSkill, Integer> entry : guild.getSkillRanks().entrySet()) {
            skillsSection.set(entry.getKey().name(), entry.getValue());
        }

        dataStore.save("guild_" + guild.getName(), config);
    }

    public void loadAll() {
        int loaded = 0;
        for (String file : dataStore.listNames("guild_")) {
            FileConfiguration config = dataStore.load(file);
            String guildName = config.getString("name");
            String tag = config.getString("tag");
            String owner = config.getString("owner");
            if (guildName == null || tag == null || owner == null) continue;
            if (guildsByName.containsKey(guildName)) continue;
            UUID ownerUuid;
            try {
                ownerUuid = UUID.fromString(owner);
            } catch (IllegalArgumentException e) {
                continue;
            }
            Guild guild;
            try {
                guild = new Guild(guildName, tag, ownerUuid);
            } catch (IllegalArgumentException e) {
                continue;
            }
            guild.restoreXp(config.getLong("xp.total", 0L), Math.max(1, config.getInt("xp.level", 1)));
            String notice = config.getString("notice");
            if (notice != null && !notice.isBlank()) {
                try {
                    guild.setNotice(notice);
                } catch (IllegalArgumentException ignored) {
                }
            }
            ConfigurationSection members = config.getConfigurationSection("members");
            if (members != null) {
                for (String key : members.getKeys(false)) {
                    UUID memberUuid;
                    try {
                        memberUuid = UUID.fromString(key);
                    } catch (IllegalArgumentException e) {
                        continue;
                    }
                    if (memberUuid.equals(ownerUuid)) continue;
                    if (!guild.addMember(memberUuid)) continue;
                    try {
                        guild.setRank(memberUuid, GuildRank.valueOf(members.getString(key, "MEMBER")));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            ConfigurationSection skills = config.getConfigurationSection("skills");
            if (skills != null) {
                for (String key : skills.getKeys(false)) {
                    try {
                        guild.restoreSkill(GuildSkill.valueOf(key), skills.getInt(key));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            guildsByName.put(guildName, guild);
            loaded++;
        }
        if (loaded > 0) {
            java.util.logging.Logger.getLogger("Aincrad").info("Loaded " + loaded + " guild(s) from disk.");
        }
    }

    public void saveAll() {
        for (Guild guild : guildsByName.values()) {
            saveGuild(guild);
        }
    }

    public void reset() {
        guildsByName.clear();
    }
}
