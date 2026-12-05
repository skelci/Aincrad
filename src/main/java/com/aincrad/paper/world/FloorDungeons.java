package com.aincrad.paper.world;

import com.aincrad.paper.AincradPaperPlugin;
import com.aincrad.paper.items.ItemDefs;
import com.aincrad.paper.mobs.MobSpawnService;
import com.aincrad.paper.world.gen.DungeonLayoutGenerator;
import com.aincrad.paper.world.gen.DungeonLayoutGenerator.Door;
import com.aincrad.paper.world.gen.DungeonLayoutGenerator.Layout;
import com.aincrad.paper.world.gen.DungeonLayoutGenerator.Placed;
import com.aincrad.paper.world.gen.DungeonLayoutGenerator.RoomType;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Container;
import org.bukkit.entity.EntityType;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

/**
 * Generated multi-level dungeons ("Aincard" sites) on floor 1.
 * All 3 levels of a site share one seed: rooms line up vertically, the hut
 * sits exactly over the entrance room, and the stairs room of each level
 * connects down into the next one. Rooms join via real corridors.
 */
public final class FloorDungeons implements Listener {

    public record Point(int x, int z, int floor) {}

    private static final List<Point> POINTS = List.of(
            new Point(0, -420, 1),
            new Point(380, 180, 1),
            new Point(-360, 260, 1),
            new Point(0, 460, 1),
            new Point(-440, -220, 1));

    private static final int GRID = 9;       // layout cells
    private static final int CELL = 6;       // blocks per template cell (2-cell room = 12x12, interior 10x10)
    private static final int PITCH = 13;     // cell pitch: 7-block corridor gaps between rooms
    private static final int LEVELS = 3;
    private static final int[] FLOOR_Y = {54, 44, 34};
    private static final int WALL_TOP = 5;   // interior fy..fy+WALL_TOP, ceiling +1
    private static final int ENTRANCE_X = 4;
    private static final String[] NAMES = {
            "The Rusty Sword", "Goblin Warrens", "The Flooded Crypt",
            "Spider's Lair", "Crystal Caverns"};
    private static final int[] REC_LVL = {3, 6, 9, 11, 13};
    private static final String[] BOSS_NAMES = {
            "Illuyong's Whelp", "Goblin King", "Drowned Lord",
            "Broodmother", "Ilfang"};
    private static final EntityType[] BOSS_TYPES = {
            EntityType.IRON_GOLEM, EntityType.PILLAGER, EntityType.DROWNED,
            EntityType.CAVE_SPIDER, EntityType.RAVAGER};

    private static final class Palette {
        final Material wall, floor, accent, glow;
        Palette(Material wall, Material floor, Material accent, Material glow) {
            this.wall = wall; this.floor = floor; this.accent = accent; this.glow = glow;
        }
    }

    private static final Palette[] PALETTES = {
            new Palette(Material.MOSSY_STONE_BRICKS, Material.STONE_BRICKS,
                    Material.IRON_BLOCK, Material.LANTERN),
            new Palette(Material.ANDESITE, Material.COBBLED_DEEPSLATE,
                    Material.MOSS_BLOCK, Material.SOUL_LANTERN),
            new Palette(Material.DARK_PRISMARINE, Material.PRISMARINE_BRICKS,
                    Material.COPPER_BLOCK, Material.SEA_LANTERN),
            new Palette(Material.COBBLED_DEEPSLATE, Material.DEEPSLATE_BRICKS,
                    Material.COBBLESTONE, Material.SOUL_LANTERN),
            new Palette(Material.QUARTZ_BRICKS, Material.SMOOTH_QUARTZ,
                    Material.AMETHYST_BLOCK, Material.SHROOMLIGHT)};

    private final AincradPaperPlugin plugin;
    private MobSpawnService mobs;
    private final java.util.List<Object[]> bossTracked =
            java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private final java.util.Map<Integer, Location> bossAnchors = new java.util.HashMap<>();

    private boolean bossGuardArmed;
    private boolean stockTaskArmed;

    private void armEntryStock() {
        if (stockTaskArmed) return;
        stockTaskArmed = true;
        org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, this::entryStock, 60L, 40L);
        org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, this::ensureExterior, 12000L, 12000L);
        org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, this::autoRearm, 6000L, 6000L);
    }

    private static final long REARM_DELAY_MS = 30L * 60L * 1000L;
    private final java.util.Map<Integer, Long> rearmAt =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** A fully cleared site (boss dead, rooms empty) re-arms after a 30-min cooldown. */
    private void autoRearm() {
        if (mobs == null) return;
        var wpc = org.bukkit.persistence.PersistentDataType.BYTE;
        long now = System.currentTimeMillis();
        for (int i = 0; i < POINTS.size(); i++) {
            Point p = POINTS.get(i);
            World w = floorWorld(p.floor());
            if (w == null) continue;
            boolean gated = w.getPersistentDataContainer().has(bossSpawnedKey(i), wpc);
            if (!gated
                    || mobs.countDungeonBossesNear(w, p.x(), p.z(), 260) > 0
                    || !cleared(w, i)) {
                rearmAt.remove(i);
                continue;
            }
            Long first = rearmAt.putIfAbsent(i, now);
            if (first != null && now - first < REARM_DELAY_MS) continue;
            plugin.getLogger().info("Dungeon fully cleared: " + NAMES[i] + ", re-arming");
            rearmAt.remove(i);
            restock(w, i);
        }
    }

    /** Startup only: a fresh run means fresh dungeons and an armed boss gate. */
    public void rearmAllSites() {
        for (int i = 0; i < POINTS.size(); i++) {
            World w = floorWorld(POINTS.get(i).floor());
            if (w == null) continue;
            w.getPersistentDataContainer().remove(bossSpawnedKey(i));
            w.getPersistentDataContainer().remove(
                    new org.bukkit.NamespacedKey(plugin, "dungeon_stock_ok_" + i));
        }
    }

    /** Full geometry reset: scrub stale blocks, rebuild from current generator, restock. */
    public void rebuildSite(int idx) {
        Point p = POINTS.get(idx);
        World w = floorWorld(p.floor());
        if (w == null) return;
        int cx = p.x(), cz = p.z();
        for (int cX = (cx - 128) >> 4; cX <= (cx + 128) >> 4; cX++)
            for (int cZ = (cz - 128) >> 4; cZ <= (cz + 128) >> 4; cZ++) {
                w.loadChunk(cX, cZ, true);
            }
        for (int x = cx - 128; x <= cx + 128; x++)
            for (int z = cz - 128; z <= cz + 128; z++)
                for (int y = 30; y <= 61; y++)
                    w.getBlockAt(x, y, z).setType(Material.STONE, false);
        for (String k : new String[]{"dungeon_built5_", "dungeon_stock_ok_",
                "dungeon_stock9_", "mossified_", "dungeon_ext_"})
            w.getPersistentDataContainer().remove(
                    new org.bukkit.NamespacedKey(plugin, k + idx));
        w.getPersistentDataContainer().remove(bossSpawnedKey(idx));
        bossAnchors.remove(idx);
        build(w, p, idx);
        plugin.getLogger().info("Dungeon rebuilt: " + NAMES[idx]);
        if (mobs != null) restock(w, idx);
        stockExterior(w, p, idx);
        mossifyAll();
    }

    /**
     * Generation used to force-load a whole 256-chunk site and never release it,
     * which kept ~1300 chunks loaded forever. Release everything except the boss
     * anchor chunk and the town core (force-loaded separately for the service NPCs).
     */
    public void releaseStaleForceloads() {
        for (int idx = 0; idx < POINTS.size(); idx++) {
            Point p = POINTS.get(idx);
            World w = floorWorld(p.floor());
            if (w == null) continue;
            Location anchor = bossAnchors.get(idx);
            int ax = anchor == null ? Integer.MIN_VALUE : anchor.getBlockX() >> 4;
            int az = anchor == null ? Integer.MIN_VALUE : anchor.getBlockZ() >> 4;
            int released = 0;
            for (int cX = (p.x() - 136) >> 4; cX <= (p.x() + 136) >> 4; cX++) {
                for (int cZ = (p.z() - 136) >> 4; cZ <= (p.z() + 136) >> 4; cZ++) {
                    if (cX == ax && cZ == az) continue;
                    int minX = cX << 4;
                    int minZ = cZ << 4;
                    if (minX <= 79 && minX + 15 >= -64 && minZ <= 31 && minZ + 15 >= -16) continue;
                    if (!w.isChunkLoaded(cX, cZ)) continue;
                    org.bukkit.Chunk chunk = w.getChunkAt(cX, cZ);
                    if (chunk.isForceLoaded()) {
                        chunk.setForceLoaded(false);
                        released++;
                    }
                }
            }
            if (released > 0) {
                plugin.getLogger().info("Released " + released
                        + " stale force-loaded chunks at " + NAMES[idx]);
            }
        }
    }

    private void armBossGuard() {
        if (bossGuardArmed) return;
        bossGuardArmed = true;
        org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, this::ensureBosses, 1200L, 1200L);
    }

    private final java.util.Set<java.util.UUID> insideZone =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private void entryStock() {
        if (mobs == null) return;
        for (org.bukkit.entity.Player p
                : org.bukkit.Bukkit.getOnlinePlayers()) {
            var w = p.getWorld();
            String wn = w.getName();
            boolean floor1 = wn.equals("floor_1") || wn.endsWith("_floor_1") || wn.endsWith(":floor_1");
            if (!floor1) {
                continue;
            }
            for (int i = 0; i < POINTS.size(); i++) {
                Point pt = POINTS.get(i);
                if (Math.abs(p.getX() - pt.x()) < 170 && Math.abs(p.getZ() - pt.z()) < 170) {
                    if (!stockSite(w, i)) insideZone.remove(p.getUniqueId());
                }
            }
        }
    }

    private void ensureBosses() {
        if (mobs == null) return;
        for (int i = 0; i < POINTS.size(); i++) {
            Point p = POINTS.get(i);
            World w = floorWorld(p.floor());
            if (w == null) continue;
            var spawnedKey = bossSpawnedKey(i);
            if (w.getPersistentDataContainer().has(spawnedKey,
                    org.bukkit.persistence.PersistentDataType.BYTE)) continue;
            if (!cleared(w, i)) continue;
            if (mobs.countDungeonBossesNear(w, p.x(), p.z(), 260) > 0) {
                w.getPersistentDataContainer().set(spawnedKey,
                        org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
                continue;
            }
            spawnBossForSite(w, i);
        }
    }

    private org.bukkit.NamespacedKey bossSpawnedKey(int idx) {
        return new org.bukkit.NamespacedKey(plugin, "dungeon_boss_spawned_" + idx);
    }

    /**
     * Room mobs live in chunks that are usually unloaded, and World#getEntities()
     * only sees loaded chunks - counting them made an untouched dungeon look cleared
     * and let the boss spawn next to a full flock. The kill ledger on the world PDC
     * is authoritative: set when a site is stocked, decremented on death.
     */
    private org.bukkit.NamespacedKey aliveKey(int idx) {
        return new org.bukkit.NamespacedKey(plugin, "dungeon_alive_" + idx);
    }

    private int aliveStored(World w, int idx) {
        Integer v = w.getPersistentDataContainer().get(
                aliveKey(idx), org.bukkit.persistence.PersistentDataType.INTEGER);
        return v == null || v < 0 ? 0 : v;
    }

    private void setAlive(World w, int idx, int n) {
        w.getPersistentDataContainer().set(aliveKey(idx),
                org.bukkit.persistence.PersistentDataType.INTEGER, Math.max(0, n));
    }

    /** A site is cleared only when the ledger and every loaded mob agree. */
    private boolean cleared(World w, int idx) {
        if (!w.getPersistentDataContainer().has(aliveKey(idx),
                org.bukkit.persistence.PersistentDataType.INTEGER)) {
            return false;
        }
        Point p = POINTS.get(idx);
        return aliveStored(w, idx) <= 0
                && mobs.countRegularDungeonMobsNear(w, p.x(), p.z(), 260) == 0;
    }

    private int siteAt(double x, double z) {
        for (int i = 0; i < POINTS.size(); i++) {
            Point p = POINTS.get(i);
            if (Math.abs(x - p.x()) <= 260 && Math.abs(z - p.z()) <= 260) return i;
        }
        return -1;
    }

    @org.bukkit.event.EventHandler
    public void onRoomMobDeath(org.bukkit.event.entity.EntityDeathEvent event) {
        if (mobs == null) return;
        var loc = event.getEntity().getLocation();
        if (loc.getY() >= 62) return;
        String id = event.getEntity().getPersistentDataContainer().get(
                com.aincrad.paper.mobs.MobSpawnService.KEY_MOB,
                org.bukkit.persistence.PersistentDataType.STRING);
        if (id == null || id.equals("dungeon_boss")) return;
        int idx = siteAt(loc.getX(), loc.getZ());
        if (idx < 0) return;
        World w = event.getEntity().getWorld();
        setAlive(w, idx, aliveStored(w, idx) - 1);
    }

    private boolean spawnBossForSite(World w, int idx) {
        if (mobs == null) return false;
        Point p = POINTS.get(idx);
        var spawnedKey = bossSpawnedKey(idx);
        if (w.getPersistentDataContainer().has(spawnedKey,
                org.bukkit.persistence.PersistentDataType.BYTE)) return true;
        if (mobs.countDungeonBossesNear(w, p.x(), p.z(), 260) > 0) {
            w.getPersistentDataContainer().set(spawnedKey,
                    org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            return true;
        }
        if (!cleared(w, idx)) return false;
        if (mobs.countSurfaceDungeonMobsNear(w, p.x(), p.z(), 60) > 0) return false;
        Location anchor = bossAnchors.get(idx);
        if (anchor == null) return false;
        String name = BOSS_NAMES[idx];
        java.util.UUID id = mobs.spawnDungeonBoss(anchor, REC_LVL[idx], name, BOSS_TYPES[idx]);
        if (id == null) return false;
        w.getPersistentDataContainer().set(spawnedKey,
                org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        trackBoss(id, name);
        plugin.getLogger().info("Dungeon boss spawned: " + name + " after clearing room mobs");
        return true;
    }

    public void restock(org.bukkit.World w, int idx) {
        w.getPersistentDataContainer().remove(
                new org.bukkit.NamespacedKey(plugin, "dungeon_stock9_" + idx));
        w.getPersistentDataContainer().remove(
                new org.bukkit.NamespacedKey(plugin, "dungeon_stock_ok_" + idx));
        w.getPersistentDataContainer().remove(bossSpawnedKey(idx));
        bossAnchors.remove(idx);
        Point pt = POINTS.get(idx);
        if (mobs != null) {
            mobs.purgeDungeonMobsNear(w, pt.x(), pt.z(), 260);
            mobs.purgeSurfaceDungeonMobsNear(w, pt.x(), pt.z(), 60);
        }
        setAlive(w, idx, 0);
        // Staged respawn: only the exterior guards come back here. The rooms are stocked by the
        // entry path once those guards are dead, and the boss only once the rooms are empty.
        stockExterior(w, pt, idx);
        int refilled = refreshChests(w, idx, false);
        plugin.getLogger().info("Restocked " + NAMES[idx] + ", " + refilled + " chests re-looted");
    }

    private boolean stockSite(org.bukkit.World w, int idx) {
        var ok = new org.bukkit.NamespacedKey(plugin, "dungeon_stock_ok_" + idx);
        var key = new org.bukkit.NamespacedKey(plugin, "dungeon_stock9_" + idx);
        Point pt = POINTS.get(idx);
        boolean hasMobs = aliveStored(w, idx) > 0
                || (mobs != null
                        && mobs.countRegularDungeonMobsNear(w, pt.x(), pt.z(), 260) > 0);
        boolean bossSpawned = w.getPersistentDataContainer().has(
                bossSpawnedKey(idx), org.bukkit.persistence.PersistentDataType.BYTE);

        if (bossSpawned) {
            if (hasMobs) {
                w.getPersistentDataContainer().set(ok,
                        org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            }
            return true;
        }
        if (hasMobs) {
            w.getPersistentDataContainer().set(ok,
                    org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            return true;
        }

        // No regular room mobs left: if the site has a boss anchor, open the
        // boss gate instead of restocking the dungeon.
        // Exterior guards hold the site: no room mobs (and no boss) until they are dead.
        if (mobs.countSurfaceDungeonMobsNear(w, pt.x(), pt.z(), 60) > 0) return true;

        if (bossAnchors.containsKey(idx) && spawnBossForSite(w, idx)) {
            return true;
        }

        w.getPersistentDataContainer().remove(key);
        w.getPersistentDataContainer().remove(ok);
        build(w, pt, idx, true);
        if (mobs != null && mobs.countDungeonMobsNear(w, pt.x(), pt.z(), 260) > 0) {
            w.getPersistentDataContainer().set(ok,
                    org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            return true;
        }
        return false;
    }

    private int tierFor(int idx) {
        int rec = REC_LVL[idx];
        if (rec <= 5) return 1;
        if (rec <= 9) return 2;
        return 3;
    }

    private int stockRooms(World w, List<Layout> layouts, int gx, int gz, int idx) {
        if (mobs == null) return 0;
        int n = 0;
        int tier = tierFor(idx);
        int baseLevel = REC_LVL[idx];
        java.util.Random rnd = new java.util.Random(4242L + idx * 7919L);
        for (int lvl = 0; lvl < layouts.size(); lvl++) {
            int fy = FLOOR_Y[lvl];
            for (Placed r : layouts.get(lvl).rooms) {
                RoomType t = r.t().type();
                int count = switch (t) {
                    case ENTRANCE -> 0;
                    case MONSTER -> 12;
                    case LOOT -> 8;
                    case STAIRS, PASSING -> 4;
                    case MINI_BOSS -> 6;
                    case BOSS -> 8;
                };
                if (count == 0) continue;
                int[] dim = DungeonLayoutGenerator.rotDim(r.t().w(), r.t().h(), r.rot());
                int x0 = gx + r.x() * PITCH, z0 = gz + r.y() * PITCH;
                int x1 = x0 + dim[0] * CELL - 1, z1 = z0 + dim[1] * CELL - 1;

                if (t == RoomType.BOSS) {
                    Location loc = bossSpot(w, x0, x1, z0, z1, fy, (x0 + x1) / 2, (z0 + z1) / 2);
                    bossAnchors.put(idx, loc.clone());
                    w.setChunkForceLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4, true);
                    plugin.getLogger().info("Dungeon boss gate set: " + BOSS_NAMES[idx]
                            + " (spawns after room mobs are cleared)");
                }

                for (int i = 0; i < count; i++) {
                    int px = x0 + 2 + rnd.nextInt(Math.max(1, x1 - x0 - 3));
                    int pz = z0 + 2 + rnd.nextInt(Math.max(1, z1 - z0 - 3));
                    int level = baseLevel + rnd.nextInt(2);
                    if (spawnRoomMob(w, px, pz, fy, tier, level) > 0) n++;
                }
            }
        }
        return n;
    }

    private int spawnRoomMob(World w, int px, int pz, int fy, int tier, int level) {
        for (int r = 0; r <= 4; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) + Math.abs(dz) != r) continue;
                    int x = px + dx, z = pz + dz;
                    int y = fy;
                    if (!clearForMob(w, x, y, z)) continue;
                    return mobs.spawnDungeonMob(new Location(w, x + 0.5, y, z + 0.5), tier, level);
                }
            }
        }
        return 0;
    }

    private boolean clearForMob(World w, int x, int y, int z) {
        if (!w.getBlockAt(x, y, z).getType().isAir()) return false;
        if (!w.getBlockAt(x, y + 1, z).getType().isAir()) return false;
        if (!w.getBlockAt(x, y - 1, z).getType().isSolid()) return false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!w.getBlockAt(x + dx, y, z + dz).getType().isAir()) return false;
                if (!w.getBlockAt(x + dx, y + 1, z + dz).getType().isAir()) return false;
            }
        }
        return true;
    }

    private Location bossSpot(World w, int x0, int x1, int z0, int z1, int fy, int mx, int mz) {
        for (int y = fy; y <= fy + 1; y++) {
            for (int r = 0; r <= 5; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.abs(dx) + Math.abs(dz) != r) continue;
                        int x = mx + dx, z = mz + dz;
                        if (x < x0 + 2 || x > x1 - 2 || z < z0 + 2 || z > z1 - 2) continue;
                        if (w.getBlockAt(x, y, z).getType() != Material.AIR) continue;
                        if (w.getBlockAt(x, y + 1, z).getType() != Material.AIR) continue;
                        if (!w.getBlockAt(x, y - 1, z).getType().isSolid()) continue;
                        return new Location(w, x + 0.5, y, z + 0.5);
                    }
                }
            }
        }
        return new Location(w, mx + 0.5, fy, mz + 0.5);
    }

    private void trackBoss(java.util.UUID id, String name) {
        if (id == null) return;
        org.bukkit.boss.BossBar bar = org.bukkit.Bukkit.createBossBar(
                "§4§l☠ " + name, org.bukkit.boss.BarColor.RED,
                org.bukkit.boss.BarStyle.SOLID);
        bar.setVisible(false);
        bossTracked.add(new Object[]{id, bar});
        if (!bossBarTickerRunning) {
            bossBarTickerRunning = true;
            org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, this::tickBossBars, 40L, 30L);
            org.bukkit.Bukkit.getScheduler().runTaskTimer(plugin, this::tickLevelAdvisories, 100L, 20L);
        }
    }

    private final java.util.Map<Integer, Long> chestRefreshAt = new java.util.HashMap<>();

    /**
     * Re-loot a site's chests when someone actually shows up and the loot is stale. Doing it
     * on arrival instead of on a global timer means the chunks are being loaded anyway.
     */
    private void maybeRefreshChests(World w, int idx) {
        if (idx < 0) return;
        long now = System.currentTimeMillis();
        Long last = chestRefreshAt.get(idx);
        if (last != null && now - last < 15 * 60_000L) return;
        chestRefreshAt.put(idx, now);
        int n = refreshChests(w, idx, true);
        if (n > 0) plugin.getLogger().info("Re-looted " + n + " chests at " + NAMES[idx]);
    }

    private final java.util.Map<java.util.UUID, Long> levelWarned = new java.util.HashMap<>();

    /** Dungeon sites are open ground; warn under-levelled players before the mobs do. */
    private void tickLevelAdvisories() {
        long now = System.currentTimeMillis();
        for (org.bukkit.entity.Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
            maybeRefreshChests(player.getWorld(), siteNear(player.getLocation(), 90));
            int idx = siteNear(player.getLocation(), 26);
            if (idx < 0) continue;
            int lvl = com.aincrad.paper.progression.ProgressionManager.getInstance()
                    .getProgression(player.getUniqueId()).getLevel();
            if (lvl >= REC_LVL[idx] - 2) continue;
            Long last = levelWarned.get(player.getUniqueId());
            if (last != null && now - last < 45_000L) continue;
            levelWarned.put(player.getUniqueId(), now);
            player.sendMessage("§c⚠ §f" + NAMES[idx] + " §7is recommended for §eLv "
                    + REC_LVL[idx] + "§7 — you are §cLv " + lvl + "§7.");
            player.sendActionBar(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                    .legacyAmpersand().deserialize("§c" + NAMES[idx]
                            + " §8• §7recommended §eLv " + REC_LVL[idx]));
            player.playSound(player.getLocation(), org.bukkit.Sound.BLOCK_BEACON_ACTIVATE, 0.7f, 0.55f);
        }
    }

    private int siteNear(org.bukkit.Location loc, double radius) {
        if (loc.getWorld() == null) return -1;
        int best = -1;
        double bestD = radius;
        for (int i = 0; i < POINTS.size(); i++) {
            Point p = POINTS.get(i);
            if (!("world_aincrad_floor_" + p.floor()).equals(loc.getWorld().getName())) continue;
            double d = Math.hypot(loc.getX() - p.x(), loc.getZ() - p.z());
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private boolean bossBarTickerRunning = false;

    private void tickBossBars() {
        synchronized (bossTracked) {
            var it = bossTracked.iterator();
            while (it.hasNext()) {
                Object[] entry = it.next();
                org.bukkit.entity.Entity e =
                        org.bukkit.Bukkit.getEntity((java.util.UUID) entry[0]);
                org.bukkit.boss.BossBar bar = (org.bukkit.boss.BossBar) entry[1];
                if (!(e instanceof org.bukkit.entity.LivingEntity lv) || lv.isDead()) {
                    bar.removeAll();
                    it.remove();
                    continue;
                }
                bar.setProgress(Math.max(0.0, Math.min(1.0, lv.getHealth() / lv.getMaxHealth())));
                for (org.bukkit.entity.Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
                    boolean near = p.getWorld().equals(e.getWorld())
                            && p.getLocation().distanceSquared(e.getLocation()) < 55 * 55;
                    boolean seeing = bar.getPlayers().contains(p);
                    if (near && !seeing) bar.addPlayer(p);
                    if (!near && seeing) bar.removePlayer(p);
                }
            }
        }
    }

    public FloorDungeons(AincradPaperPlugin plugin) {
        this.plugin = plugin;
    }

    public void setMobService(MobSpawnService service) {
        this.mobs = service;
        if (service != null) {
            armEntryStock();
            armBossGuard();
        }
    }

    public static boolean nearDungeon(World w, int x, int z, int radius) {
        for (Point p : POINTS)
            if (Math.hypot(x - p.x(), z - p.z()) < radius) return true;
        return false;
    }

    private final java.util.Set<Point> built = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Layout seed for one site/level. The anchor replay and the build MUST both use this,
     * otherwise the recorded boss anchor drifts to another room. Per-site and per-level so
     * the five dungeons are no longer the same maze three times over.
     */
    private static long layoutSeed(int idx, int level) {
        return 7919L * (idx + 1) + 13 + 1_047_290L * level;
    }

    /** Recompute the boss-room anchor from the shared layout seed. */
    private void computeBossAnchor(World w, Point p, int idx) {
        List<Layout> layouts = new ArrayList<>();
        int anchorX = ENTRANCE_X + 3, anchorY = GRID - 4;
        for (int lvl = 0; lvl < LEVELS; lvl++) {
            boolean finalLevel = lvl == LEVELS - 1;
            Layout layout = DungeonLayoutGenerator.generate(
                    layoutSeed(idx, lvl), GRID, GRID, DungeonLayoutGenerator.DEFAULT_POOL,
                    lvl == 0, finalLevel, ENTRANCE_X, anchorX, anchorY, 8);
            layouts.add(layout);
            Placed fin = layout.find(finalLevel ? RoomType.BOSS : RoomType.STAIRS);
            if (fin != null) {
                anchorX = fin.x();
                anchorY = fin.y();
            }
        }
        Placed e = layouts.get(0).find(RoomType.ENTRANCE);
        if (e == null) return;
        int[] edim = DungeonLayoutGenerator.rotDim(e.t().w(), e.t().h(), e.rot());
        int exRel = e.x() * PITCH + edim[0] * CELL / 2;
        int ezRel = e.y() * PITCH + edim[1] * CELL / 2;
        int gx = p.x() - exRel, gz = p.z() - ezRel;
        Placed b = layouts.get(LEVELS - 1).find(RoomType.BOSS);
        if (b == null) return;
        int[] dim = DungeonLayoutGenerator.rotDim(b.t().w(), b.t().h(), b.rot());
        int x0 = gx + b.x() * PITCH, z0 = gz + b.y() * PITCH;
        int x1 = x0 + dim[0] * CELL - 1, z1 = z0 + dim[1] * CELL - 1;
        Location loc = bossSpot(w, x0, x1, z0, z1, FLOOR_Y[LEVELS - 1],
                (x0 + x1) / 2, (z0 + z1) / 2);
        bossAnchors.put(idx, loc.clone());
        w.setChunkForceLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4, true);
        plugin.getLogger().info("Dungeon boss anchor: " + NAMES[idx] + " -> " + BOSS_NAMES[idx]);
    }

    public void buildAll() {
        for (int i = 0; i < POINTS.size(); i++) {
            Point p = POINTS.get(i);
            if (!built.add(p)) continue;
            World w = floorWorld(p.floor());
            if (w == null) {
                built.remove(p);
                continue;
            }
            try {
                build(w, p, i);
                org.bukkit.Bukkit.getLogger().info("[Aincrad] Dungeon built: " + NAMES[i]
                        + " at floor " + p.floor() + " (" + p.x() + ", " + p.z() + ")");
            } catch (Exception e) {
                built.remove(p);
                org.bukkit.Bukkit.getLogger().warning("[Aincrad] Dungeon build failed: " + e);
            }
        }
    }

    /** Arm every site for a fresh run: exterior guards only, rooms are stocked on entry. */
    public void stockAll() {
        for (int i = 0; i < POINTS.size(); i++) {
            Point p = POINTS.get(i);
            World w = floorWorld(p.floor());
            if (w == null) continue;
            try {
                computeBossAnchor(w, p, i);
                if (mobs != null) mobs.purgeSurfaceDungeonMobsNear(w, p.x(), p.z(), 60);
                stockExterior(w, p, i);
            } catch (Exception e) {
                plugin.getLogger().warning("[Aincrad] Dungeon stocking failed for "
                        + NAMES[i] + ": " + e);
            }
        }
        mossifyAll();
    }

    private void stockExterior(World w, Point pt, int idx) {
        if (mobs == null) return;
        var key = new org.bukkit.NamespacedKey(plugin, "dungeon_ext_" + idx);
        var wpc = org.bukkit.persistence.PersistentDataType.BYTE;
        int existing = mobs.countSurfaceDungeonMobsNear(w, pt.x(), pt.z(), 60);
        if (existing >= 8) {
            w.getPersistentDataContainer().set(key, wpc, (byte) 1);
            return;
        }
        if (w.getPersistentDataContainer().has(key, wpc)) {
            w.getPersistentDataContainer().remove(key);
            mobs.purgeSurfaceDungeonMobsNear(w, pt.x(), pt.z(), 60);
        }
        int[][] offsets = {
                {12, 0}, {-12, 0}, {0, 12}, {0, -12},
                {9, 9}, {9, -9}, {-9, 9}, {-9, -9}
        };
        int n = 0;
        for (int[] o : offsets) {
            int x = pt.x() + o[0];
            int z = pt.z() + o[1];
            int y = w.getHighestBlockYAt(x, z) + 1;
            if (mobs.spawnSurfaceGuard(new Location(w, x + 0.5, y, z + 0.5)) > 0) n++;
        }
        if (n > 0) {
            w.getPersistentDataContainer().set(key, wpc, (byte) 1);
            plugin.getLogger().info("Dungeon exterior guards stocked: " + NAMES[idx] + " (" + n + ")");
        }
    }

    private void ensureExterior() {
        if (mobs == null) return;
        for (int i = 0; i < POINTS.size(); i++) {
            Point p = POINTS.get(i);
            World w = floorWorld(p.floor());
            if (w == null) continue;
            stockExterior(w, p, i);
        }
    }

    public void mossifyAll() {
        var wpc = org.bukkit.persistence.PersistentDataType.BYTE;
        for (int i = 0; i < POINTS.size(); i++) {
            Point p = POINTS.get(i);
            World w = floorWorld(p.floor());
            if (w == null) continue;
            var done = new org.bukkit.NamespacedKey(plugin, "mossified_" + i);
            if (w.getPersistentDataContainer().has(done, wpc)) continue;
            long changed = 0;
            for (int x = p.x() - 110; x <= p.x() + 110; x++) {
                for (int z = p.z() - 110; z <= p.z() + 110; z++) {
                    for (int y = 30; y <= 62; y++) {
                        Material m = w.getBlockAt(x, y, z).getType();
                        Material repl = switch (m) {
                            case COBBLED_DEEPSLATE, DEEPSLATE, COAL_BLOCK -> Material.MOSSY_COBBLESTONE;
                            case DEEPSLATE_BRICKS, BLACKSTONE, POLISHED_BLACKSTONE,
                                    BLACK_CONCRETE, OBSIDIAN, CRYING_OBSIDIAN -> Material.MOSSY_STONE_BRICKS;
                            default -> null;
                        };
                        if (repl != null) {
                            w.getBlockAt(x, y, z).setType(repl, false);
                            changed++;
                        }
                    }
                }
            }
            w.getPersistentDataContainer().set(done, wpc, (byte) 1);
            plugin.getLogger().info("Dungeon mossified: " + NAMES[i] + " (" + changed + " blocks)");
        }
    }

    public static Point site(int i) {
        return POINTS.get(i);
    }

    public World worldForFloor(int floor) { return floorWorld(floor); }

    private World floorWorld(int floor) {
        for (World w : plugin.getServer().getWorlds()) {
            String n = w.getName().toLowerCase();
            if (n.contains("floor_") && FloorTerrain.parseFloor(n) == floor) return w;
        }
        return null;
    }

    // ------------------------------------------------------------------
    //  build
    // ------------------------------------------------------------------

    private void build(World w, Point p, int idx) {
        build(w, p, idx, false);
    }

    private void build(World w, Point p, int idx, boolean stockOnly) {
        int cx = p.x(), cz = p.z();
        for (int cX = (cx - 120) >> 4; cX <= (cx + 120) >> 4; cX++)
            for (int cZ = (cz - 120) >> 4; cZ <= (cz + 120) >> 4; cZ++) {
                w.loadChunk(cX, cZ, true);
            }
        var wpc = org.bukkit.persistence.PersistentDataType.BYTE;
        if (w.getPersistentDataContainer()
                .has(new org.bukkit.NamespacedKey(plugin, "dungeon_built5_" + idx), wpc)) {
            built.add(p);
            if (!stockOnly) return;
        }

        if (mobs != null) mobs.purgeDungeonMobsNear(w, cx, cz, 260);
        pendingLights.clear();
        Palette pal = PALETTES[idx];

        List<Layout> layouts = new ArrayList<>();
        int anchorX = ENTRANCE_X + 3, anchorY = GRID - 4;
        for (int lvl = 0; lvl < LEVELS; lvl++) {
            boolean finalLevel = lvl == LEVELS - 1;
            Layout layout = DungeonLayoutGenerator.generate(
                    layoutSeed(idx, lvl), GRID, GRID, DungeonLayoutGenerator.DEFAULT_POOL,
                    lvl == 0, finalLevel, ENTRANCE_X, anchorX, anchorY, 8);
            layouts.add(layout);
            Placed fin = layout.find(finalLevel ? RoomType.BOSS : RoomType.STAIRS);
            if (fin != null) {
                anchorX = fin.x();
                anchorY = fin.y();
            }
        }

        // hut + entrance shaft exactly over the entrance room center
        Placed e = layouts.get(0).find(RoomType.ENTRANCE);
        if (e == null) {
            plugin.getLogger().warning("Dungeon " + NAMES[idx] + " layout has no ENTRANCE room; skipping build");
            return;
        }
        int[] edim = DungeonLayoutGenerator.rotDim(e.t().w(), e.t().h(), e.rot());
        int exRel = e.x() * PITCH + edim[0] * CELL / 2;
        int ezRel = e.y() * PITCH + edim[1] * CELL / 2;
        int gx = cx - exRel, gz = cz - ezRel;
        int ex = cx, ez = cz;

        if (stockOnly) {
            int n = stockRooms(w, layouts, gx, gz, idx);
            setAlive(w, idx, n);
            w.playSound(new Location(w, cx + 0.5, FLOOR_Y[0] + 2.0, cz + 0.5),
                    org.bukkit.Sound.ENTITY_ENDER_DRAGON_GROWL, 3f, 0.75f);
            plugin.getLogger().info("Dungeon stocked: " + NAMES[idx] + " (" + n + " mobs)");
            return;
        }

        int base = 0;
        w.getPersistentDataContainer().remove(
                new org.bukkit.NamespacedKey(plugin, "dungeon_chests_v1_" + idx));
        recordingSite = idx;
        base = Math.max(base, Math.max(60, w.getHighestBlockYAt(ex, ez)));

        levelHutArea(w, ex, ez, base);
        hut(w, ex, ez, base, idx);

        for (int lvl = 0; lvl < LEVELS; lvl++) {
            buildLevel(w, layouts.get(lvl), gx, gz, FLOOR_Y[lvl], pal, idx, lvl);
        }

        // entrance shaft: hut floor -> entrance room
        shaft(w, ex, ez, base, FLOOR_Y[0], pal);
        set(w, ex, FLOOR_Y[0] + WALL_TOP, ez, pal.glow);

        // vertical links: fin (stairs/boss) room of level L down to fin room of L+1
        for (int lvl = 0; lvl < LEVELS - 1; lvl++) {
            Placed fa = layouts.get(lvl).find(lvl == LEVELS - 1 ? RoomType.BOSS : RoomType.STAIRS);
            Placed fb = layouts.get(lvl + 1).find(lvl + 1 == LEVELS - 1 ? RoomType.BOSS : RoomType.STAIRS);
            if (fa == null || fb == null) continue;
            int[] da = DungeonLayoutGenerator.rotDim(fa.t().w(), fa.t().h(), fa.rot());
            int[] db = DungeonLayoutGenerator.rotDim(fb.t().w(), fb.t().h(), fb.rot());
            int fax = gx + fa.x() * PITCH + da[0] * CELL / 2;
            int faz = gz + fa.y() * PITCH + da[1] * CELL / 2;
            int fbx = gx + fb.x() * PITCH + db[0] * CELL / 2;
            int fbz = gz + fb.y() * PITCH + db[1] * CELL / 2;
            shaft(w, fax, faz, FLOOR_Y[lvl], FLOOR_Y[lvl + 1], pal);
            if (fax != fbx || faz != fbz) {
                corridor(w, fax, faz, fbx, fbz, FLOOR_Y[lvl + 1], pal);
            }
            set(w, fax, FLOOR_Y[lvl], faz, Material.GOLD_BLOCK);
        }

        for (int lvl = 0; lvl < LEVELS; lvl++) {
            verify(w, layouts.get(lvl), gx, gz, FLOOR_Y[lvl], idx);
        }
        flushLights(w, idx);
        w.getPersistentDataContainer().set(
                new org.bukkit.NamespacedKey(plugin, "dungeon_built5_" + idx),
                org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        recordingSite = -1;
    }

    private void buildLevel(World w, Layout layout, int gx, int gz, int fy,
                            Palette pal, int idx, int lvl) {
        int[] conns = new int[layout.rooms.size()];
        for (var c : layout.conns) {
            conns[c.a()]++;
            conns[c.b()]++;
        }

        // shell pass (skip some passing rooms -> open corridor junctions)
        for (int ri = 0; ri < layout.rooms.size(); ri++) {
            Placed r = layout.rooms.get(ri);
            int[] dim = DungeonLayoutGenerator.rotDim(r.t().w(), r.t().h(), r.rot());
            int x0 = gx + r.x() * PITCH, z0 = gz + r.y() * PITCH;
            int x1 = x0 + dim[0] * CELL - 1, z1 = z0 + dim[1] * CELL - 1;
            java.util.Random rr = new java.util.Random(977L * idx + 131L * lvl + ri * 17);
            if (r.t().type() == RoomType.PASSING && conns[ri] >= 2 && rr.nextInt(100) < 35) {
                // open junction: floor + partial walls, no roof
                for (int x = x0; x <= x1; x++)
                    for (int z = z0; z <= z1; z++) {
                        set(w, x, fy - 1, z, pal.floor);
                        for (int y = fy; y <= fy + 2; y++)
                            set(w, x, y, z, Material.AIR);
                        set(w, x, fy + 3, z, Material.AIR);
                    }
                continue;
            }
            for (int x = x0; x <= x1; x++)
                for (int z = z0; z <= z1; z++) {
                    boolean ring = x == x0 || x == x1 || z == z0 || z == z1;
                    set(w, x, fy - 1, z, pal.floor);
                    for (int y = fy; y <= fy + WALL_TOP; y++)
                        set(w, x, y, z, ring ? pal.wall : Material.AIR);
                    set(w, x, fy + WALL_TOP + 1, z, pal.wall);
                }
        }

        // doors + corridors between rooms that face each other
        for (var c : layout.conns) {
            openDoor(layout, c, w, gx, gz, fy, pal);
        }

        // decorate + populate
        for (int ri = 0; ri < layout.rooms.size(); ri++) {
            Placed r = layout.rooms.get(ri);
            int[] dim = DungeonLayoutGenerator.rotDim(r.t().w(), r.t().h(), r.rot());
            int x0 = gx + r.x() * PITCH, z0 = gz + r.y() * PITCH;
            decorate(w, r, x0, x0 + dim[0] * CELL - 1, z0, z0 + dim[1] * CELL - 1, fy, pal,
                    991L * idx + 61L * lvl + x0 * 7 + z0 * 13, lvl);
        }
    }

    // ------------------------------------------------------------------
    //  decoration
    // ------------------------------------------------------------------

    private void decorate(World w, Placed r, int x0, int x1, int z0, int z1,
                          int fy, Palette pal, long seed, int lvl) {
        java.util.Random rnd = new java.util.Random(seed);
        int mx = (x0 + x1) / 2, mz = (z0 + z1) / 2;
        int iw = x1 - x0 - 1, id = z1 - z0 - 1;
        if (iw < 4 || id < 4) {
            return; // open junction corridors get no props
        }
        int top = fy + WALL_TOP;

        // --- floor pattern (varies per room) ---
        int pattern = rnd.nextInt(6);
        for (int x = x0 + 1; x <= x1 - 1; x++)
            for (int z = z0 + 1; z <= z1 - 1; z++) {
                switch (pattern) {
                    case 0: if (rnd.nextInt(100) < 7) set(w, x, fy, z, mossy(pal.floor)); break;
                    case 1: if ((x + z) % 2 == 0 && rnd.nextInt(100) < 22)
                                set(w, x, fy, z, mossy(pal.floor)); break;
                    case 2:
                        boolean border = x == x0 + 1 || x == x1 - 1 || z == z0 + 1 || z == z1 - 1;
                        if (border) set(w, x, fy, z, pal.accent);
                        else if (rnd.nextInt(100) < 5) set(w, x, fy, z, mossy(pal.floor));
                        break;
                    case 3: if (Math.abs(x - z) % 4 == 0 && rnd.nextInt(100) < 40)
                                set(w, x, fy, z, mossy(pal.floor)); break;
                    case 4:
                        int rx = x - x0 - 1, rz = z - z0 - 1;
                        if (rnd.nextInt(100) < (rx < 2 || rz < 2 ? 20 : 8))
                            set(w, x, fy, z, Material.COBBLESTONE);
                        break;
                    default: break;
                }
            }
        if (pattern == 2 && iw >= 6 && id >= 6) {
            set(w, mx, fy, mz, pal.glow);
        }

        // --- cobwebs high in corners + edges ---
        for (int[] c : new int[][]{{x0 + 1, z0 + 1}, {x1 - 1, z0 + 1},
                {x0 + 1, z1 - 1}, {x1 - 1, z1 - 1}, {mx, z0 + 1}, {mx, z1 - 1},
                {x0 + 1, mz}, {x1 - 1, mz}}) {
            if (rnd.nextInt(100) < 40) set(w, c[0], top, c[1], Material.COBWEB);
            if (rnd.nextInt(100) < 20) set(w, c[0], top - 1, c[1], Material.COBWEB);
        }

        // --- wall sconces every 4 blocks, both heights ---
        for (int x = x0 + 2; x <= x1 - 2; x += 4) {
            if (rnd.nextInt(100) < 75) {
                set(w, x, fy + 3, z0 + 1, pal.glow);
                set(w, x, fy + 3, z1 - 1, pal.glow);
            }
        }
        for (int z = z0 + 2; z <= z1 - 2; z += 4)
            if (rnd.nextInt(100) < 75) {
                set(w, x0 + 1, fy + 3, z, pal.glow);
                set(w, x1 - 1, fy + 3, z, pal.glow);
            }

        // --- hanging chains with lamps at mid ceiling ---
        if (iw >= 8 && id >= 8 && rnd.nextInt(100) < 70)
            for (int[] c : new int[][]{{mx, mz}, {x0 + 3, z0 + 3}, {x1 - 3, z1 - 3}}) {
                if (rnd.nextInt(100) < 55) {
                    set(w, c[0], top - 1, c[1], Material.LANTERN);
                    set(w, c[0], top, c[1], chain());
                }
            }

        // --- random grunge props ---
        int extras = 2 + rnd.nextInt(4);
        for (int i = 0; i < extras; i++) {
            int px = x0 + 1 + rnd.nextInt(iw);
            int pz = z0 + 1 + rnd.nextInt(id);
            switch (rnd.nextInt(9)) {
                case 0 -> set(w, px, fy + 1, pz, randomMushroom(rnd));
                case 1 -> { if (rnd.nextInt(100) < 60) set(w, px, fy + 1, pz, Material.DEAD_BUSH); }
                case 2 -> set(w, px, fy + 1, pz, rnd.nextBoolean()
                        ? Material.GRAVEL : Material.COBBLESTONE_WALL);
                case 3 -> set(w, px, fy + 1, pz, Material.BARREL);
                case 4 -> set(w, px, fy + 1, pz, Material.ROOTED_DIRT);
                case 5 -> set(w, px, fy + 1, pz, Material.SCAFFOLDING);
                case 6 -> {
                    set(w, px, fy + 1, pz, Material.COARSE_DIRT);
                    if (rnd.nextInt(100) < 40) set(w, px, fy + 2, pz, Material.COBWEB);
                }
                case 7 -> set(w, px, fy + 1, pz, Material.POINTED_DRIPSTONE);
                default -> { }
            }
        }

        // --- type flavor ---
        switch (r.t().type()) {
            case ENTRANCE -> {
                for (int x = mx - 2; x <= mx + 2; x++)
                    for (int z = mz - 2; z <= mz + 2; z++)
                        if (Math.abs(x - mx) == 2 || Math.abs(z - mz) == 2)
                            set(w, x, fy, z, pal.accent);
                set(w, mx, fy, mz, pal.glow);
                set(w, x0 + 2, fy, z1 - 2, Material.RESPAWN_ANCHOR);
                set(w, x1 - 2, fy, z1 - 2, Material.SMITHING_TABLE);
                set(w, x0 + 2, fy, z0 + 2, Material.BARREL);
                set(w, x1 - 2, fy, z0 + 2, Material.COMPOSTER);
                for (int i = 0; i < 4; i++) {
                    set(w, mx - 3 + i * 2, fy + 1, mz - 3, Material.LANTERN);
                    set(w, mx - 3 + i * 2, fy + 1, mz + 3, Material.LANTERN);
                }
            }
            case PASSING -> {
                set(w, mx, fy + 1, mz, pal.glow);
            }
            case MONSTER -> {
                set(w, mx, fy, mz, Material.BONE_BLOCK);
                set(w, mx, fy + 1, mz, pal.glow);
                for (int y = fy + 1; y <= fy + 2; y++) {
                    set(w, mx - 1, y, mz, Material.IRON_BARS);
                    set(w, mx + 1, y, mz, Material.IRON_BARS);
                    set(w, mx, y, mz - 1, Material.IRON_BARS);
                    set(w, mx, y, mz + 1, Material.IRON_BARS);
                }
                for (int[] c : new int[][]{{x0 + 2, z0 + 2}, {x1 - 2, z1 - 2},
                        {x0 + 2, z1 - 2}, {x1 - 2, z0 + 2}})
                    if (rnd.nextInt(100) < 60) {
                        set(w, c[0], fy + 1, c[1], Material.BONE_BLOCK);
                        if (rnd.nextInt(100) < 50) set(w, c[0], fy + 2, c[1], Material.CALCITE);
                    }
            }
            case MINI_BOSS -> {
                for (int x = mx - 2; x <= mx + 2; x++)
                    for (int z = mz - 2; z <= mz + 2; z++)
                        if (Math.abs(x - mx) == 2 || Math.abs(z - mz) == 2)
                            set(w, x, fy - 1, z, pal.accent);
                for (int[] c : new int[][]{{mx - 2, mz - 2}, {mx + 2, mz - 2},
                        {mx - 2, mz + 2}, {mx + 2, mz + 2}}) {
                    set(w, c[0], fy + 1, c[1], pal.glow);
                    set(w, c[0], fy + 2, c[1], Material.STONE_BRICK_WALL);
                }
                set(w, mx, fy - 1, mz, Material.GOLD_BLOCK);
                set(w, mx, top, mz, pal.glow);
                chest(w, x0 + 2, fy + 1, z0 + 2, palIdx(pal), x0 + z1, true);
            }
            case LOOT -> {
                for (int x = mx - 1; x <= mx + 1; x++)
                    for (int z = mz - 1; z <= mz + 1; z++)
                        set(w, x, fy, z, pal.accent);
                set(w, mx, fy + 2, mz, pal.glow);
                chest(w, x0 + 2, fy + 1, z0 + 2, palIdx(pal), x0 + z0, true);
                chest(w, x1 - 2, fy + 1, z0 + 2, palIdx(pal), x0 - z0, false);
                chest(w, x0 + 2, fy + 1, z1 - 2, palIdx(pal), x0 * z0, false);
                chest(w, x1 - 2, fy + 1, z1 - 2, palIdx(pal), x0 + z1, true);
                set(w, mx, fy + 1, mz, Material.ENCHANTING_TABLE);
                for (int dx = -1; dx <= 1; dx += 2)
                    for (int dz = -1; dz <= 1; dz += 2)
                        if (rnd.nextInt(100) < 70) set(w, mx + dx * 3, fy + 1, mz + dz * 3,
                                Material.BOOKSHELF);
            }
            case STAIRS -> {
                set(w, x0 + 2, fy + 1, z1 - 2, pal.glow);
                set(w, x1 - 2, fy + 1, z0 + 1, pal.glow);
                set(w, mx, fy, mz, Material.GOLD_BLOCK);
            }
            case BOSS -> {
                for (int x = x0 + 2; x <= x1 - 2; x++)
                    for (int z = z0 + 2; z <= z1 - 2; z++)
                        set(w, x, fy - 1, z, (Math.abs(x - mx) + Math.abs(z - mz) <= 2)
                                ? Material.GOLD_BLOCK
                                : (x == x0 + 2 || x == x1 - 2 || z == z0 + 2 || z == z1 - 2
                                        ? Material.RED_CONCRETE : Material.NETHER_BRICKS));
                for (int[] c : new int[][]{{x0 + 2, z0 + 2}, {x1 - 2, z0 + 2},
                        {x0 + 2, z1 - 2}, {x1 - 2, z1 - 2}}) {
                    for (int y = fy + 1; y <= fy + 3; y++)
                        set(w, c[0], y, c[1], Material.RED_NETHER_BRICKS);
                    set(w, c[0], fy + 4, c[1], Material.SOUL_CAMPFIRE);
                }
                set(w, mx, fy - 1, mz, Material.CRYING_OBSIDIAN);
                set(w, mx, top, mz, Material.SHROOMLIGHT);
                for (int y = fy + 1; y <= fy + 2; y++) {
                    set(w, mx - 1, y, mz, Material.IRON_BARS);
                    set(w, mx + 1, y, mz, Material.IRON_BARS);
                    set(w, mx, y, mz - 1, Material.IRON_BARS);
                    set(w, mx, y, mz + 1, Material.IRON_BARS);
                }
                chest(w, x0 + 3, fy + 1, z0 + 3, palIdx(pal), mx + mz, true);
            }
        }
    }

    private Material chain() {
        Material m = Material.matchMaterial("IRON_CHAIN");
        return m != null ? m : Material.LANTERN;
    }

    private Material randomMushroom(java.util.Random rnd) {
        return switch (rnd.nextInt(4)) {
            case 0 -> Material.RED_MUSHROOM;
            case 1 -> Material.BROWN_MUSHROOM;
            case 2 -> Material.CRIMSON_FUNGUS;
            default -> Material.WARPED_FUNGUS;
        };
    }

    private Material mossy(Material m) {
        if (m == Material.STONE_BRICKS) return Material.MOSSY_STONE_BRICKS;
        if (m == Material.COBBLED_DEEPSLATE) return Material.MOSSY_COBBLESTONE;
        if (m == Material.PRISMARINE_BRICKS) return Material.DARK_PRISMARINE;
        if (m == Material.STONE) return Material.MOSSY_COBBLESTONE;
        return m;
    }

    private int palIdx(Palette pal) {
        for (int i = 0; i < PALETTES.length; i++) if (PALETTES[i] == pal) return i;
        return 0;
    }

    private ItemStack[] loot(int idx, int salt, boolean weapon) {
        var ids = ItemDefs.idsForLevel(REC_LVL[idx] + 2);
        ids.removeIf(ItemDefs::isCrystal);
        String id = ids.isEmpty() ? "anneal_blade"
                : ids.get(Math.abs(salt * 31 + (weapon ? 7 : 13)) % ids.size());
        return new ItemStack[] {
                ItemDefs.create(id, 1),
                new ItemStack(Material.GOLD_INGOT, 10 + idx * 4),
                new ItemStack(Material.EXPERIENCE_BOTTLE, 6 + idx * 3),
                new ItemStack(Material.BREAD, 4 + idx),
                weapon ? new ItemStack(Material.IRON_BLOCK, 2 + idx)
                        : new ItemStack(Material.COOKED_BEEF, 3 + idx)};
    }

    // ------------------------------------------------------------------
    //  doors + corridors
    // ------------------------------------------------------------------

    private void openDoor(Layout layout, DungeonLayoutGenerator.Conn c, World w,
                          int gx, int gz, int fy, Palette pal) {
        Placed a = layout.rooms.get(c.a());
        Placed b = layout.rooms.get(c.b());
        int[] wa = DungeonLayoutGenerator.rotDim(a.t().w(), a.t().h(), a.rot());
        int[] wb = DungeonLayoutGenerator.rotDim(b.t().w(), b.t().h(), b.rot());
        int ax0 = gx + a.x() * PITCH, az0 = gz + a.y() * PITCH;
        int ax1 = ax0 + wa[0] * CELL - 1, az1 = az0 + wa[1] * CELL - 1;
        int bx0 = gx + b.x() * PITCH, bz0 = gz + b.y() * PITCH;
        int bx1 = bx0 + wb[0] * CELL - 1, bz1 = bz0 + wb[1] * CELL - 1;

        for (Door ad : a.doors()) {
            int[] outer = DungeonLayoutGenerator.doorCells(a, ad, true);
            for (Door bd : b.doors()) {
                int[] ic = DungeonLayoutGenerator.doorCells(b, bd, false);
                if (ic[0] != outer[0] || ic[1] != outer[1]
                        || ic[2] != outer[2] || ic[3] != outer[3]) continue;
                int[] A = doorPoint(ax0, az0, ax1, az1, ad);
                int[] B = doorPoint(bx0, bz0, bx1, bz1, bd);
                corridor(w, A[0], A[1], B[0], B[1], fy, pal);
                doorFrame(w, A, fy, pal);
                doorFrame(w, B, fy, pal);
                return;
            }
        }
    }

    /** Door center block on a room face + outward normal. */
    private int[] doorPoint(int x0, int z0, int x1, int z1, Door d) {
        int along = (d.start() + 1) * CELL;
        return switch (d.side()) {
            case 0 -> new int[]{x0 + along, z0, 0, -1};
            case 1 -> new int[]{x1, z0 + along, 1, 0};
            case 2 -> new int[]{x0 + along, z1, 0, 1};
            default -> new int[]{x0, z0 + along, -1, 0};
        };
    }

    private void doorFrame(World w, int[] A, int fy, Palette pal) {
        boolean vertical = A[2] != 0;
        int x = A[0], z = A[1];
        for (int d = -1; d <= 1; d++)
            for (int y = fy; y <= fy + 3; y++) {
                if (vertical) set(w, x, y, z + d, Material.AIR);
                else set(w, x + d, y, z, Material.AIR);
            }
        set(w, x - A[2], fy, z - A[3], pal.accent);
        set(w, x - A[2], fy + 1, z - A[3], pal.accent);
        set(w, x, fy + 4, z, pal.glow);
    }


    /** 3-wide, 5-tall L corridor between two points on floor fy. */
    private void corridor(World w, int x1, int z1, int x2, int z2, int fy, Palette pal) {
        int steps = 0;
        int x = x1, z = z1;
        while (x != x2 && steps++ < 400) {
            x += Integer.signum(x2 - x);
            carveNode(w, x, z, fy, pal, steps);
        }
        steps = 0;
        while (z != z2 && steps++ < 400) {
            z += Integer.signum(z2 - z);
            carveNode(w, x, z, fy, pal, steps);
        }
    }

    private void carveNode(World w, int x, int z, int fy, Palette pal, int i) {
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                set(w, x + dx, fy - 1, z + dz, pal.floor);
                for (int y = fy; y <= fy + 4; y++)
                    set(w, x + dx, y, z + dz, Material.AIR);
                set(w, x + dx, fy + 5, z + dz, pal.wall);
            }
        if (i % 3 == 0) set(w, x, fy + 5, z, Material.SEA_LANTERN);
        if (i % 6 == 0) {
            set(w, x, fy + 4, z, chain());
            set(w, x, fy + 3, z, pal.glow);
        }
    }

    // ------------------------------------------------------------------
    //  shaft, hut, verify
    // ------------------------------------------------------------------

    private void shaft(World w, int sx, int sz, int top, int bottom, Palette pal) {
        for (int y = bottom; y <= top; y++) {
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++) {
                    boolean ring = Math.abs(dx) == 1 || Math.abs(dz) == 1;
                    set(w, sx + dx, y, sz + dz, ring ? pal.wall : Material.AIR);
                }
            set(w, sx + 1, y, sz + 1, Material.LADDER);
            if (y % 6 == 0) set(w, sx - 1, y, sz - 1, Material.SEA_LANTERN);
        }
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                set(w, sx + dx, bottom - 1, sz + dz, pal.floor);
        set(w, sx + 1, top, sz + 1, Material.LADDER);
    }

    private void hut(World w, int cx, int cz, int base, int idx) {
        for (int dx = -4; dx <= 4; dx++)
            for (int dz = -4; dz <= 4; dz++) {
                set(w, cx + dx, base - 1, cz + dz, Material.STONE);
                set(w, cx + dx, base, cz + dz, Material.SMOOTH_STONE);
            }
        for (int y = 1; y <= 3; y++)
            for (int dx = -3; dx <= 3; dx++)
                for (int dz = -3; dz <= 3; dz++) {
                    boolean door = dz == 3 && Math.abs(dx) <= 1 && y <= 2;
                    if ((Math.abs(dx) == 3 || Math.abs(dz) == 3) && !door)
                        set(w, cx + dx, base + y, cz + dz, Material.CRACKED_STONE_BRICKS);
                }
        set(w, cx, base + 1, cz + 4, Material.LANTERN);
        for (int dx = -3; dx <= 3; dx++)
            for (int dz = -3; dz <= 3; dz++)
                if (Math.abs(dx) == 3 || Math.abs(dz) == 3)
                    set(w, cx + dx, base + 4, cz + dz, Material.STONE_BRICKS);
        set(w, cx, base + 4, cz, Material.GOLD_BLOCK);
        set(w, cx - 3, base + 1, cz - 3, Material.LANTERN);
        set(w, cx + 3, base + 1, cz - 3, Material.LANTERN);
        set(w, cx + 4, base, cz, Material.SMITHING_TABLE);
    }

    private void levelHutArea(World w, int cx, int cz, int base) {
        for (int dx = -7; dx <= 7; dx++)
            for (int dz = -7; dz <= 7; dz++) {
                int y = w.getHighestBlockYAt(cx + dx, cz + dz);
                for (int yy = base + 1; yy <= Math.min(y, base + 16); yy++)
                    set(w, cx + dx, yy, cz + dz, Material.AIR);
            }
    }

    private void verify(World w, Layout layout, int gx, int gz, int fy, int idx) {
        int open = 0, blocked = 0;
        for (var c : layout.conns) {
            Placed a = layout.rooms.get(c.a());
            int[] wa = DungeonLayoutGenerator.rotDim(a.t().w(), a.t().h(), a.rot());
            boolean found = false;
            for (Door ad : a.doors()) {
                int ax0 = gx + a.x() * PITCH, az0 = gz + a.y() * PITCH;
                int ax1 = ax0 + wa[0] * CELL - 1, az1 = az0 + wa[1] * CELL - 1;
                int xc = ad.side() == 1 ? ax1 : ad.side() == 3 ? ax0
                        : ax0 + (ad.start() + 1) * CELL;
                int zc = ad.side() == 2 ? az1 : ad.side() == 0 ? az0
                        : az0 + (ad.start() + 1) * CELL;
                int xo = ad.side() == 1 ? 1 : ad.side() == 3 ? -1 : 0;
                int zo = ad.side() == 2 ? 1 : ad.side() == 0 ? -1 : 0;
                if (!w.getBlockAt(xc + xo, fy, zc + zo).getType().isSolid()) {
                    found = true;
                    break;
                }
            }
            if (found) open++;
            else blocked++;
        }
        org.bukkit.Bukkit.getLogger().info("[Aincrad] Dungeon " + NAMES[idx]
                + " fy=" + fy + " rooms=" + layout.rooms.size()
                + " conns=" + layout.conns.size() + " open=" + open + " blocked=" + blocked);
    }

    private void chest(World w, int x, int y, int z, ItemStack[] items) {
        set(w, x, y, z, Material.CHEST);
        fillChest(w, x, y, z, items, false);
    }

    /** Chest with a recorded loot spec so the dungeon can refill it later. */
    private void chest(World w, int x, int y, int z, int pal, int salt, boolean weapon) {
        chest(w, x, y, z, loot(pal, salt, weapon));
        if (recordingSite >= 0) recordChest(w, recordingSite, x, y, z, pal, salt, weapon);
    }

    /** Site whose chests are being recorded, or -1 outside a build pass. */
    private int recordingSite = -1;

    private void recordChest(World w, int idx, int x, int y, int z, int pal, int salt, boolean weapon) {
        var key = new org.bukkit.NamespacedKey(plugin, "dungeon_chests_v1_" + idx);
        var type = org.bukkit.persistence.PersistentDataType.STRING;
        String spec = x + "," + y + "," + z + "," + pal + "," + salt + "," + (weapon ? 1 : 0);
        String cur = w.getPersistentDataContainer().get(key, type);
        w.getPersistentDataContainer().set(key, type,
                (cur == null || cur.isEmpty()) ? spec : cur + ";" + spec);
    }

    /**
     * Re-loot every recorded chest of a site. Default fills only empty slots, so anything a
     * player stored in a dungeon chest is never destroyed.
     */
    public int refreshChests(World w, int idx, boolean onlyEmpty) {
        var key = new org.bukkit.NamespacedKey(plugin, "dungeon_chests_v1_" + idx);
        String data = w.getPersistentDataContainer().get(key,
                org.bukkit.persistence.PersistentDataType.STRING);
        if (data == null || data.isEmpty()) return 0;
        int n = 0, recorded = 0;
        for (String entry : data.split(";")) {
            String[] f = entry.split(",");
            if (f.length < 6) continue;
            recorded++;
            try {
                int x = Integer.parseInt(f[0]), y = Integer.parseInt(f[1]), z = Integer.parseInt(f[2]);
                int pal = Integer.parseInt(f[3]), salt = Integer.parseInt(f[4]);
                boolean weapon = "1".equals(f[5]);
                w.loadChunk(x >> 4, z >> 4, false);
                if (w.getBlockAt(x, y, z).getType() != Material.CHEST) continue;
                fillChest(w, x, y, z, loot(pal, salt, weapon), onlyEmpty);
                n++;
            } catch (NumberFormatException e) {
                // a corrupt entry only skips itself
            }
        }
        if (recorded != n) plugin.getLogger().info("Chest refresh " + NAMES[idx]
                + ": " + n + " of " + recorded + " recorded chests reachable");
        return n;
    }

    private void fillChest(World w, int x, int y, int z, ItemStack[] items, boolean onlyEmpty) {
        var state = w.getBlockAt(x, y, z).getState();
        if (!(state instanceof Container container)) return;
        var inv = container.getInventory();
        boolean changed = false;
        for (int i = 0; i < items.length && i < inv.getSize(); i++) {
            var held = inv.getItem(i);
            if (onlyEmpty && held != null && held.getType() != Material.AIR) continue;
            inv.setItem(i, items[i]);
            changed = true;
        }
        if (changed) container.update(true, false);
    }

    private void set(World w, int x, int y, int z, Material m) {
        w.getBlockAt(x, y, z).setType(m, false);
        if (LIGHT_SOURCES.contains(m)) pendingLights.add(new int[]{x, y, z});
    }

    /**
     * setType(m, false) skips neighbour updates, so a light source placed during generation never
     * tells the light engine it exists and the blocks around it stay pitch black — Berzi's
     * "corridors between dungeon rooms ... some pitch black blocks". Rather than pay a neighbour
     * update for every structural block (and knock chains and lanterns off ceilings that are placed
     * after their support), every emitter is remembered and re-placed with physics on once the
     * geometry is finished. If the physics check rejects one it is put back unflagged, so a site
     * can never end up with fewer lights than before.
     */
    private static final java.util.Set<Material> LIGHT_SOURCES = java.util.EnumSet.of(
            Material.LANTERN, Material.SOUL_LANTERN, Material.SEA_LANTERN,
            Material.SHROOMLIGHT, Material.GLOWSTONE, Material.TORCH, Material.SOUL_TORCH,
            Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.MAGMA_BLOCK);

    private final List<int[]> pendingLights = new ArrayList<>();

    private void flushLights(World w, int idx) {
        int relit = 0;
        for (int[] c : pendingLights) {
            org.bukkit.block.Block b = w.getBlockAt(c[0], c[1], c[2]);
            Material m = b.getType();
            if (!LIGHT_SOURCES.contains(m)) continue;
            b.setType(m, true);
            if (b.getType() != m) b.setType(m, false);
            relit++;
        }
        pendingLights.clear();
        plugin.getLogger().info("Relit " + relit + " light sources at " + NAMES[idx]);
    }
}
