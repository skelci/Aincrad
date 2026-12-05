package com.aincrad.paper.accessories;

import com.aincrad.paper.items.ItemDefs;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Accessories come out of mobs and nowhere else (Berzi: "make the accessories only obtainable from
 * slaying mobs"). This is the only source; the shop refuses them in both of its buy paths.
 *
 * A normal kill rolls {@link #CHANCE_PER_KILL}, nudged by the mob's own level so grinding harder
 * mobs pays off sooner than grinding the same tier forever. A dungeon boss always drops one and its
 * table starts at EPIC, so bosses are the realistic road to LEGENDARY and MYTHIC — the two tiers a
 * player would otherwise need hundreds of trash kills to see.
 *
 * The weights are hand-picked per tier rather than derived from {@code Rarity.multiplier}: that
 * multiplier grows 1.0 → 4.0, which is far too flat to make a Mythic drop feel like an event.
 */
public final class AccessoryDrops {

    private static final double CHANCE_PER_KILL = 0.015;
    private static final double CHANCE_PER_MOB_LEVEL = 0.0025;
    private static final double MAX_CHANCE = 0.06;

    /** COMMON..MYTHIC weights for an ordinary mob kill. */
    private static final double[] MOB_WEIGHTS = {100, 55, 28, 12, 4, 1.2};
    /** A boss drop is guaranteed and never below EPIC. */
    private static final double[] BOSS_WEIGHTS = {0, 0, 10, 30, 40, 18};

    private static final ItemDefs.Rarity[] TIERS = ItemDefs.Rarity.values();
    private static final Map<ItemDefs.Rarity, List<ItemDefs.Def>> BY_TIER =
            new EnumMap<>(ItemDefs.Rarity.class);

    static {
        for (ItemDefs.Def def : ItemDefs.all().values()) {
            if (!ItemDefs.isAccessory(def.id())) continue;
            BY_TIER.computeIfAbsent(def.rarity(), t -> new ArrayList<>()).add(def);
        }
    }

    private AccessoryDrops() {
    }

    /**
     * Roll a drop for a kill. Returns the item to hand over, or null when the roll failed.
     * Higher mob level shifts the tier weights upward (capped) so deep content is worth the grind.
     */
    public static ItemStack roll(Random random, int mobLevel, boolean boss, LivingEntity mob) {
        ItemDefs.Def def = pick(random, mobLevel, boss);
        if (def == null) return null;
        ItemStack stack = ItemDefs.create(def.id(), 1);
        if (stack == null) return null;
        if (mob != null && mob.getWorld() != null) {
            mob.getWorld().dropItemNaturally(mob.getLocation(), stack);
        }
        return stack;
    }

    /**
     * Kill hook, called from MobSpawnService.onMobDeath after it has established that the victim is
     * an Aincrad mob and the killer is a player. Announcement goes to the action bar so a farm run
     * does not fill chat.
     */
    public static void onKill(Random random, LivingEntity mob, Player killer, int mobLevel) {
        boolean boss = "dungeon_boss".equals(mobId(mob));
        if (!boss && random.nextDouble() > dropChance(mobLevel)) return;
        ItemStack stack = roll(random, mobLevel, boss, mob);
        if (stack == null || killer == null) return;
        ItemDefs.Def def = ItemDefs.resolve(stack);
        String name = def == null ? stack.getType().name() : def.name();
        killer.sendActionBar(Component.text("§d")
                .append(Component.text(name, def == null ? null : def.rarity().color))
                .append(Component.text(boss
                        ? " §7dropped — bosses always give one"
                        : " §7dropped — accessories only drop from mobs")));
    }

    static double dropChance(int mobLevel) {
        return Math.min(MAX_CHANCE,
                CHANCE_PER_KILL + CHANCE_PER_MOB_LEVEL * Math.max(0, mobLevel - 1));
    }

    private static ItemDefs.Def pick(Random random, int mobLevel, boolean boss) {
        double[] weights = (boss ? BOSS_WEIGHTS : MOB_WEIGHTS).clone();
        // +25% weight per tier for every 4 mob levels, so a lv-24 mob is ~4x more likely to be
        // holding something rare than a lv-1 one — but the floor stays COMMON for trash kills.
        double shift = Math.pow(1.25, Math.min(6, Math.max(0, mobLevel - 1) / 4));
        for (int tier = 1; tier < weights.length; tier++) {
            weights[tier] *= Math.pow(shift, tier);
        }
        double total = 0;
        for (double w : weights) total += w;
        if (total <= 0) return null;
        double roll = random.nextDouble() * total;
        for (int tier = 0; tier < weights.length; tier++) {
            roll -= weights[tier];
            if (roll > 0) continue;
            List<ItemDefs.Def> pool = BY_TIER.get(TIERS[tier]);
            if (pool == null || pool.isEmpty()) continue;
            List<ItemDefs.Def> options = new ArrayList<>(pool);
            options.sort((a, b) -> Integer.compare(a.levelReq(), b.levelReq()));
            return options.get(random.nextInt(options.size()));
        }
        return null;
    }

    private static String mobId(LivingEntity mob) {
        Object v = mob.getPersistentDataContainer()
                .get(com.aincrad.paper.mobs.MobSpawnService.KEY_MOB,
                        org.bukkit.persistence.PersistentDataType.STRING);
        return v == null ? "" : v.toString();
    }
}
