package com.aincrad.paper.world;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import com.aincrad.paper.AincradPaperPlugin;
import com.aincrad.paper.quest.QuestGui;
import com.aincrad.paper.skills.ShopGui;

/**
 * The two service NPCs: a Questgiver in the middle of the Guild Hall and a
 * Merchant in the Market Hall, right in front of the counter. Right-clicking
 * opens the respective GUI; the old lectern/bell block targets are retired.
 * They live in the floor_1 town dimension — getWorlds().get(0) is the empty
 * overworld, where an NPC silently vanishes.
 */
public final class TownNpcs implements Listener {

    public static final NamespacedKey KEY_NPC = new NamespacedKey("aincrad", "npc");

    private record NpcDef(String role, String name, double x, double z, float yaw) {}

    private static final int G = TownKit.G;
    private static final int FLOOR_Y = G + 1;

    private static final NpcDef[] DEFS = {
            new NpcDef("quests", "&d✦ Questgiver", 44.5, 0.5, 90f),
            new NpcDef("shop", "&6⚒ Merchant", -41.5, 0.5, -90f),
    };

    private final JavaPlugin plugin;

    private TownNpcs(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public static void register(JavaPlugin plugin) {
        TownNpcs self = new TownNpcs(plugin);
        plugin.getServer().getPluginManager().registerEvents(self, plugin);
        plugin.getServer().getScheduler().runTaskTimer(plugin, self::ensure, 100L, 60 * 20L);
    }

    private World townWorld() {
        World w = Bukkit.getWorld("aincrad:floor_1");
        if (w == null) w = Bukkit.getWorld("world_aincrad_floor_1");
        if (w != null && AincradPaperPlugin.isFloor1(w)) return w;
        for (World cand : Bukkit.getWorlds()) {
            if (AincradPaperPlugin.isFloor1(cand)) return cand;
        }
        return null;
    }

    private void ensure() {
        World town = townWorld();
        if (town == null) return;

        java.util.Set<String> present = new java.util.HashSet<>();
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntities()) {
                if (e.hasMetadata("ignored")) continue;
                String role = e.getPersistentDataContainer().get(KEY_NPC, PersistentDataType.STRING);
                if (role == null) continue;
                if (w != town) {
                    e.remove();
                    plugin.getLogger().info("[Aincrad] NPC " + role + " found in "
                            + w.getName() + ", removed (town world only)");
                    continue;
                }
                NpcDef def = defFor(role);
                boolean stale = def == null || !(e instanceof Villager)
                        || Math.abs(e.getLocation().getX() - def.x()) > 1.5
                        || Math.abs(e.getLocation().getZ() - def.z()) > 1.5;
                if (stale) {
                    e.remove();
                    plugin.getLogger().info("[Aincrad] NPC " + role + " off post, re-summoning");
                } else if (!present.add(role)) {
                    e.remove();
                    plugin.getLogger().info("[Aincrad] NPC " + role + " duplicate removed at "
                            + (int) e.getLocation().getX() + "," + (int) e.getLocation().getZ());
                } else {
                    applyName((Villager) e, def);
                }
            }
        }

        for (NpcDef def : DEFS) {
            if (present.contains(def.role())) continue;
            int bx = Math.floorDiv((int) def.x(), 16);
            int bz = Math.floorDiv((int) def.z(), 16);
            if (!town.isChunkLoaded(bx, bz)) continue;
            spawn(town, def);
        }
    }

    /** Re-applied every cycle so a renamed NPC tag reaches NPCs that already exist. */
    private void applyName(Villager v, NpcDef def) {
        v.customName(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                .legacyAmpersand().deserialize(def.name() + " &8(right-click)"));
        v.setCustomNameVisible(true);
    }

    private NpcDef defFor(String role) {
        for (NpcDef def : DEFS) {
            if (def.role().equals(role)) return def;
        }
        return null;
    }

    private void spawn(World town, NpcDef def) {
        Location loc = new Location(town, def.x(), groundY(town, (int) def.x(), (int) def.z()), def.z());
        // GameListener.onCreatureSpawn cancels every CreatureSpawnEvent in floor worlds,
        // and the PDC tag cannot exist before the entity does — same trick MobSpawnService
        // uses for dungeon mobs.
        Villager v;
        com.aincrad.paper.mobs.MobSpawnService.suppressSpawnEvents = true;
        try {
            v = town.spawn(loc, Villager.class);
        } finally {
            com.aincrad.paper.mobs.MobSpawnService.suppressSpawnEvents = false;
        }
        applyName(v, def);
        v.setProfession(def.role().equals("shop") ? Villager.Profession.CLERIC : Villager.Profession.LIBRARIAN);
        v.setAdult();
        v.setAI(false);
        v.setInvulnerable(true);
        v.setSilent(true);
        v.setPersistent(true);
        v.setRemoveWhenFarAway(false);
        v.setRotation(def.yaw(), 0);
        v.getInventory().clear();
        v.getPersistentDataContainer().set(KEY_NPC, PersistentDataType.STRING, def.role());
        plugin.getLogger().info("[Aincrad] NPC " + def.role() + " at " + town.getName()
                + " " + (int) def.x() + "," + (int) def.z() + " y=" + (int) loc.getY());
    }

    /** Indoors getHighestBlockYAt returns the roof, so scan down from head height instead. */
    private int groundY(World w, int x, int z) {
        for (int y = FLOOR_Y + 2; y >= FLOOR_Y - 3; y--) {
            org.bukkit.block.Block b = w.getBlockAt(x, y, z);
            if (!b.getType().isSolid()) continue;
            if (w.getBlockAt(x, y + 1, z).getType().isSolid()) continue;
            if (w.getBlockAt(x, y + 2, z).getType().isSolid()) continue;
            return y + 1;
        }
        return FLOOR_Y;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onNpcClick(PlayerInteractAtEntityEvent event) {
        if (!(event.getRightClicked() instanceof Villager v)) return;
        String role = v.getPersistentDataContainer().get(KEY_NPC, PersistentDataType.STRING);
        if (role == null) return;
        event.setCancelled(true);
        Player p = event.getPlayer();
        double dx = p.getLocation().getX() - v.getLocation().getX();
        double dz = p.getLocation().getZ() - v.getLocation().getZ();
        v.setRotation((float) Math.toDegrees(Math.atan2(-dx, dz)), 0);
        switch (role) {
            case "shop" -> ShopGui.open(p);
            case "quests" -> QuestGui.open(p);
            default -> { }
        }
    }
}
