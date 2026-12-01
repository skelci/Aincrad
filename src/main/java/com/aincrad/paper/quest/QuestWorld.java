package com.aincrad.paper.quest;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Physical markers for INVESTIGATE objectives. A glowing item marker is placed on
 * reachable ground near a themed anchor and is claimed by standing close, which
 * hands the player a proof item the quest giver later takes back.
 *
 * The marker is a display entity tagged in the world, so it survives a restart and
 * is re-adopted instead of spawning duplicates. Terrain is never modified.
 */
public final class QuestWorld {

    private record Spot(Location location, Material token, UUID display) {
    }

    private static final Map<String, Spot> SPOTS = new ConcurrentHashMap<>();
    private static final Map<String, Long> RETRY_AFTER = new ConcurrentHashMap<>();

    private static final Map<String, int[]> ANCHORS = Map.of(
            "The Weeping Stone", new int[]{300, 40},
            "The Broken Seal", new int[]{-330, 235},
            "Hunter's Ledger", new int[]{10, -16});

    private static final Map<String, Material> TOKENS = Map.of(
            "The Weeping Stone", Material.PRISMARINE_SHARD,
            "The Broken Seal", Material.AMETHYST_SHARD,
            "Hunter's Ledger", Material.BOOK);

    private static final Set<Material> UNSAFE_GROUND = Set.of(
            Material.LAVA, Material.WATER, Material.FIRE, Material.CACTUS,
            Material.SWEET_BERRY_BUSH, Material.MAGMA_BLOCK, Material.VOID_AIR);

    static final NamespacedKey KEY_SPOT = new NamespacedKey("aincrad", "quest_spot");

    private QuestWorld() {
    }

    public static String describe(String target) {
        int[] anchor = ANCHORS.get(target);
        String where = anchor == null ? "" : " §8(near X=" + anchor[0] + ", Z=" + anchor[1] + ")";
        return switch (target) {
            case "The Weeping Stone" -> "§7\"Beyond the eastern hills, where a thin waterfall veils a leaning"
                    + " grey slab, the water weeps year-round over something carved long ago."
                    + " Stand before it and take proof of what remains.\"" + where;
            case "The Broken Seal" -> "§7\"West of town the wind whistles through a ring of pale birches."
                    + " Deep between their roots a broken seal still hums one stubborn note."
                    + " Follow the hum.\"" + where;
            case "Hunter's Ledger" -> "§7\"A hunter drank too deep at the guild last night and stumbled out"
                    + " through the main gate. Whatever fell from his pack is still somewhere among"
                    + " the flower beds beneath the great arch.\"" + where;
            default -> "§7Something is waiting to be found. Follow the road and look closely." + where;
        };
    }

    public static void tick() {
        for (Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
            scan(player);
        }
    }

    public static Set<String> targets() {
        return ANCHORS.keySet();
    }

    /** Op tool entry point: clear any stale marker for this target, then place a fresh one. */
    public static String placeMarker(World world, String target) {
        removeMarkers(world, target);
        Spot spot = findOrCreate(world, target);
        if (spot == null) return null;
        SPOTS.put(key(world, target), spot);
        RETRY_AFTER.remove(key(world, target));
        Location l = spot.location();
        return "§d" + target + " §7in §f" + world.getName() + " §f(" + l.getBlockX() + ", "
                + l.getBlockY() + ", " + l.getBlockZ() + ")";
    }

    private static void removeMarkers(World world, String target) {
        for (Entity e : world.getEntities()) {
            if (!(e instanceof ItemDisplay)) continue;
            if (!target.equals(e.getPersistentDataContainer().get(KEY_SPOT, PersistentDataType.STRING))) {
                continue;
            }
            e.remove();
        }
    }

    private static void scan(Player player) {
        try {
            QuestManager qm = QuestManager.getInstance();
            if (!qm.hasTracker(player.getUniqueId())) return;
            QuestTracker tracker = qm.getTracker(player.getUniqueId());
            for (Quest quest : tracker.activeQuests()) {
                var objs = quest.objectives();
                for (int i = 0; i < objs.size(); i++) {
                    QuestObjective o = objs.get(i);
                    if (o.getType() != QuestObjective.Type.INVESTIGATE || o.isComplete()) continue;
                    String target = o.getTarget();
                    World world = player.getWorld();
                    Spot spot = locate(world, target);
                    if (spot == null) continue;
                    double dist = player.getLocation().distance(spot.location());
                    if (dist < 28) {
                        spot.location().getWorld().spawnParticle(org.bukkit.Particle.END_ROD,
                                spot.location(), 6, 0.2, 0.3, 0.2, 0.0);
                        spot.location().getWorld().spawnParticle(org.bukkit.Particle.HAPPY_VILLAGER,
                                spot.location().add(0, 0.5, 0), 2, 0.15, 0.1, 0.15, 0.0);
                    }
                    if (dist < 7.0) {
                        claim(player, quest, i, target, spot);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static String key(World world, String target) {
        return world.getName() + "|" + target;
    }

    private static Spot locate(World world, String target) {
        String key = key(world, target);
        Spot spot = SPOTS.get(key);
        if (spot != null && stillThere(spot)) return spot;
        long now = System.currentTimeMillis();
        if (RETRY_AFTER.getOrDefault(key, 0L) > now) return null;
        spot = findOrCreate(world, target);
        if (spot == null) {
            RETRY_AFTER.put(key, now + 20_000L);
            return null;
        }
        RETRY_AFTER.remove(key);
        SPOTS.put(key, spot);
        for (Player p : world.getPlayers()) {
            p.sendMessage("§7Something about the day feels... pointed. §8(look near X="
                    + spot.location().getBlockX() + " Z=" + spot.location().getBlockZ() + ")");
        }
        return spot;
    }

    private static boolean stillThere(Spot spot) {
        Entity e = Bukkit.getEntity(spot.display());
        return e != null && !e.isDead() && e.getLocation().getWorld().equals(spot.location().getWorld());
    }

    private static Spot findOrCreate(World world, String target) {
        int[] anchor = ANCHORS.get(target);
        if (anchor == null) return null;
        Location centre = surface(world, anchor[0], anchor[1]);
        for (Entity e : world.getNearbyEntities(
                centre == null ? new Location(world, anchor[0], 70, anchor[1]) : centre, 48, 48, 48)) {
            if (!(e instanceof ItemDisplay)) continue;
            if (!target.equals(e.getPersistentDataContainer().get(KEY_SPOT, PersistentDataType.STRING))) continue;
            if (e.isValid()) return new Spot(e.getLocation().clone(), token(target), e.getUniqueId());
        }
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        List<Location> candidates = new java.util.ArrayList<>();
        Map<Integer, Integer> heights = new java.util.HashMap<>();
        for (int attempt = 0; attempt < 60; attempt++) {
            int radius = Math.min(24, 4 + attempt / 3);
            int x = anchor[0] + rnd.nextInt(-radius, radius + 1);
            int z = anchor[1] + rnd.nextInt(-radius, radius + 1);
            Location ground = surface(world, x, z);
            if (ground == null) continue;
            candidates.add(ground);
            heights.merge(ground.getBlockY(), 1, Integer::sum);
        }
        if (candidates.isEmpty()) return centre == null ? null : place(world, target, centre);
        int street = heights.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(candidates.get(0).getBlockY());
        for (Location ground : candidates) {
            if (Math.abs(ground.getBlockY() - street) <= 2) return place(world, target, ground);
        }
        return place(world, target, candidates.get(0));
    }

    /**
     * First walkable ground in this column. Scans downward from the top so that domes,
     * roofs and tree canopies are skipped instead of being mistaken for the floor — that
     * is exactly what made the town anchors unreachable.
     */
    private static Location surface(World world, int x, int z) {
        try {
            world.loadChunk(x >> 4, z >> 4, true);
            int top = world.getHighestBlockYAt(x, z);
            int lowest = Math.max(world.getMinHeight() + 4, top - 48);
            for (int y = top; y >= lowest; y--) {
                if (!isGround(world.getBlockAt(x, y, z).getType())) continue;
                if (!isGround(world.getBlockAt(x, y - 1, z).getType())) continue;
                if (!isGround(world.getBlockAt(x, y - 2, z).getType())) continue;
                if (!world.getBlockAt(x, y + 1, z).getType().isAir()) continue;
                if (!world.getBlockAt(x, y + 2, z).getType().isAir()) continue;
                if (!world.getBlockAt(x, y + 3, z).getType().isAir()) continue;
                return new Location(world, x + 0.5, y + 1, z + 0.5);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static boolean isGround(Material m) {
        if (m.isAir() || !m.isSolid() || m.isTransparent()) return false;
        if (UNSAFE_GROUND.contains(m)) return false;
        String n = m.name();
        return !n.contains("LEAVES") && !n.contains("GLASS") && !n.contains("FENCE")
                && !n.contains("CARPET") && !n.contains("BANNER") && !n.contains("HEAD")
                && !n.contains("BED") && !n.contains("ANVIL") && !n.contains("ICE_SHEET");
    }

    private static Material token(String target) {
        return TOKENS.getOrDefault(target, Material.PAPER);
    }

    private static Spot place(World world, String target, Location ground) {
        ItemStack look = new ItemStack(token(target));
        ItemMeta lookMeta = look.getItemMeta();
        lookMeta.displayName(LegacyComponentSerializer.legacyAmpersand()
                .deserialize("§d" + target));
        look.setItemMeta(lookMeta);
        Location at = ground.clone().add(0, 0.45, 0);
        ItemDisplay display = world.spawn(at, ItemDisplay.class, d -> {
            d.setItemStack(look);
            d.setBillboard(Display.Billboard.CENTER);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setGlowing(true);
            d.setInvulnerable(true);
            d.setPersistent(true);
            d.customName(LegacyComponentSerializer.legacyAmpersand()
                    .deserialize("§d✦ " + target + " §7— come closer"));
            d.setCustomNameVisible(true);
            d.getPersistentDataContainer().set(KEY_SPOT, PersistentDataType.STRING, target);
        });
        return new Spot(at, token(target), display.getUniqueId());
    }

    private static void claim(Player player, Quest quest, int objectiveIndex, String target, Spot spot) {
        SPOTS.remove(key(player.getWorld(), target));
        Entity e = Bukkit.getEntity(spot.display());
        if (e != null) e.remove();
        QuestManager.getInstance().updateProgress(player.getUniqueId(), quest.id(), objectiveIndex, 1);
        player.sendMessage("§6✦ §aYou found §e" + target + "§a! §7(§f" + quest.name()
                + " §7— turn it in at the guild)");
        player.playSound(player.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.5f);
        player.getWorld().spawnParticle(org.bukkit.Particle.END_ROD,
                spot.location(), 40, 0.35, 0.35, 0.35, 0.15);
        ItemStack token = new ItemStack(spot.token());
        ItemMeta meta = token.getItemMeta();
        meta.displayName(LegacyComponentSerializer.legacyAmpersand()
                .deserialize("§d" + target + " §7(proof)"));
        meta.lore(List.of(Component.text("Hand this to the quest giver, they will keep it.")));
        token.setItemMeta(meta);
        Map<Integer, ItemStack> left = player.getInventory().addItem(token);
        for (ItemStack overflow : left.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), overflow);
        }
    }
}
