package com.aincrad.paper.items;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ItemDefs {

    public enum Rarity {
        COMMON(NamedTextColor.WHITE, 1.0),
        UNCOMMON(NamedTextColor.GREEN, 1.3),
        RARE(NamedTextColor.AQUA, 1.7),
        EPIC(NamedTextColor.LIGHT_PURPLE, 2.2),
        LEGENDARY(NamedTextColor.GOLD, 3.0),
        MYTHIC(NamedTextColor.RED, 4.0);

        public final NamedTextColor color;
        public final double multiplier;

        Rarity(NamedTextColor color, double multiplier) {
            this.color = color;
            this.multiplier = multiplier;
        }
    }

    public enum Slot { HAND, HEAD, CHEST, LEGS, FEET, OTHER, ACCESSORY }

    public record Def(String id, String name, Material material, Slot slot, double damage, double defense,
                      int levelReq, Rarity rarity) {
    }

    /** Stats an accessory can boost — every one of these is really applied by the engine. */
    public enum AccessoryStat { ATTACK, DEFENSE, HEALTH, SPEED, MANA }

    public record AccessoryBoost(AccessoryStat stat, double value) {
    }

    /**
     * Boost applied per full rarity multiplier, per stat: +6% attack, +4 defense, +10 max HP,
     * +0.01 move speed (vanilla base is 0.1), +40 max MP. All accessory numbers derive from
     * {@code Rarity.multiplier} — no hand-tuned one-offs — so rarer is always strictly better.
     * A secondary boost is applied at 50% strength.
     */
    private static final double[] BOOST_UNIT = {6.0, 4.0, 10.0, 0.01, 40.0};
    private static final Map<String, List<AccessoryBoost>> ACCESSORY_BOOSTS = new HashMap<>();

    public static final NamespacedKey KEY_ITEM = new NamespacedKey("aincrad", "item");
    public static final NamespacedKey KEY_PURCHASED = new NamespacedKey("aincrad", "shop_purchased");

    private static final Map<String, Def> DEFS = new HashMap<>();

    private ItemDefs() {
    }

    private static void add(String id, String name, Material material, Slot slot, double damage, double defense,
                            int levelReq, Rarity rarity) {
        DEFS.put(id, new Def(id, name, material, slot, damage, defense, levelReq, rarity));
    }

    /** Accessory boosts derive strictly from the rarity multiplier (primary + half-strength secondary). */
    private static void addAccessory(String id, String name, Material material, int levelReq, Rarity rarity,
                                     AccessoryStat primary, AccessoryStat secondary) {
        add(id, name, material, Slot.ACCESSORY, 0, 0, levelReq, rarity);
        ACCESSORY_BOOSTS.put(id, List.of(
                new AccessoryBoost(primary, roundBoost(BOOST_UNIT[primary.ordinal()] * rarity.multiplier)),
                new AccessoryBoost(secondary,
                        roundBoost(BOOST_UNIT[secondary.ordinal()] * rarity.multiplier * 0.5))));
    }

    private static double roundBoost(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    static {
        add("anneal_blade", "Anneal Blade", Material.IRON_SWORD, Slot.HAND, 7.0, 0, 1, Rarity.COMMON);
        add("knight_sword", "Knight Sword", Material.IRON_SWORD, Slot.HAND, 8.5, 0, 3, Rarity.COMMON);
        add("hunting_knife", "Hunting Knife", Material.STONE_SWORD, Slot.HAND, 5.5, 0, 1, Rarity.COMMON);
        add("reinforced_sword", "Reinforced Blade", Material.IRON_SWORD, Slot.HAND, 10.0, 0, 6, Rarity.UNCOMMON);
        add("flicking_rapier", "Flicking Rapier", Material.DIAMOND_SWORD, Slot.HAND, 10.5, 0, 10, Rarity.RARE);
        add("wind_slayer", "Wind Slayer", Material.DIAMOND_SWORD, Slot.HAND, 12.0, 0, 12, Rarity.RARE);
        add("iron_lord_blade", "Iron Lord Blade", Material.DIAMOND_SWORD, Slot.HAND, 11.5, 0, 11, Rarity.RARE);
        add("demon_crasher", "Demon Crasher", Material.DIAMOND_AXE, Slot.HAND, 13.5, 0, 15, Rarity.EPIC);
        add("beast_stinger", "Beast Stinger", Material.NETHERITE_SWORD, Slot.HAND, 15.0, 0, 18, Rarity.EPIC);
        add("moonlit_blade", "Moonlit Blades", Material.NETHERITE_SWORD, Slot.HAND, 14.5, 0, 17, Rarity.EPIC);
        add("homing_thorn", "Homing Thorn", Material.NETHERITE_SWORD, Slot.HAND, 16.0, 0, 20, Rarity.EPIC);
        add("dark_repulser", "Dark Repulser", Material.NETHERITE_SWORD, Slot.HAND, 17.5, 0, 22, Rarity.LEGENDARY);
        add("transcendent", "Transcendent Blade", Material.NETHERITE_SWORD, Slot.HAND, 21.0, 0, 30, Rarity.MYTHIC);

        add("sprout_coif", "Sprout Coif", Material.CHAINMAIL_HELMET, Slot.HEAD, 0, 2.0, 2, Rarity.COMMON);
        add("sprout_jacket", "Sprout Jacket", Material.CHAINMAIL_CHESTPLATE, Slot.CHEST, 0, 3.5, 2, Rarity.COMMON);
        add("sprout_leggings", "Sprout Leggings", Material.CHAINMAIL_LEGGINGS, Slot.LEGS, 0, 3.0, 2, Rarity.COMMON);
        add("sprout_boots", "Sprout Boots", Material.CHAINMAIL_BOOTS, Slot.FEET, 0, 1.5, 2, Rarity.COMMON);

        add("knight_helm", "Knight's Helm", Material.IRON_HELMET, Slot.HEAD, 0, 3.5, 8, Rarity.UNCOMMON);
        add("knight_plate", "Knight's Plate", Material.IRON_CHESTPLATE, Slot.CHEST, 0, 6.0, 8, Rarity.UNCOMMON);
        add("knight_greaves", "Knight's Greaves", Material.IRON_LEGGINGS, Slot.LEGS, 0, 5.0, 8, Rarity.UNCOMMON);
        add("knight_boots", "Knight's Boots", Material.IRON_BOOTS, Slot.FEET, 0, 2.5, 8, Rarity.UNCOMMON);

        add("arcane_crown", "Arcane Crown", Material.DIAMOND_HELMET, Slot.HEAD, 0, 5.0, 16, Rarity.RARE);
        add("arcane_vest", "Arcane Vest", Material.DIAMOND_CHESTPLATE, Slot.CHEST, 0, 8.5, 16, Rarity.RARE);
        add("arcane_leggings", "Arcane Leggings", Material.DIAMOND_LEGGINGS, Slot.LEGS, 0, 7.0, 16, Rarity.RARE);
        add("arcane_boots", "Arcane Boots", Material.DIAMOND_BOOTS, Slot.FEET, 0, 4.0, 16, Rarity.RARE);

        add("bulwark_shield", "Bulwark Shield", Material.SHIELD, Slot.OTHER, 0, 5.0, 10, Rarity.UNCOMMON);

        add("apple", "Apple", Material.APPLE, Slot.HAND, 0, 0, 1, Rarity.COMMON);
        add("bread", "Bread", Material.BREAD, Slot.HAND, 0, 0, 1, Rarity.COMMON);
        add("baked_potato", "Baked Potato", Material.BAKED_POTATO, Slot.HAND, 0, 0, 1, Rarity.COMMON);
        add("cooked_chicken", "Cooked Chicken", Material.COOKED_CHICKEN, Slot.HAND, 0, 0, 1, Rarity.COMMON);
        add("cooked_beef", "Cooked Beef", Material.COOKED_BEEF, Slot.HAND, 0, 0, 1, Rarity.COMMON);
        add("cooked_mutton", "Cooked Mutton", Material.COOKED_MUTTON, Slot.HAND, 0, 0, 1, Rarity.COMMON);
        add("cooked_salmon", "Cooked Salmon", Material.COOKED_SALMON, Slot.HAND, 0, 0, 1, Rarity.COMMON);
        add("golden_apple", "Golden Apple", Material.GOLDEN_APPLE, Slot.HAND, 0, 0, 5, Rarity.RARE);

        add("teleport_crystal", "Teleport Crystal", Material.AMETHYST_SHARD, Slot.OTHER, 0, 0, 6, Rarity.RARE);
        add("poison_crystal", "Poison Immunity Crystal", Material.EMERALD, Slot.OTHER, 0, 0, 3, Rarity.RARE);
        add("fire_crystal", "Fire Crystal", Material.BLAZE_ROD, Slot.OTHER, 0, 0, 25, Rarity.RARE);
        add("xp_crystal", "Experience Crystal", Material.EXPERIENCE_BOTTLE, Slot.OTHER, 0, 0, 20, Rarity.MYTHIC);

        // Accessories — worn from the accessory bag (/accessories), never the vanilla armor
        // slots. Two per rarity tier; numbers are rarity.multiplier × BOOST_UNIT (see addAccessory).
        addAccessory("copper_band", "Copper Band", Material.COPPER_INGOT, 1, Rarity.COMMON,
                AccessoryStat.HEALTH, AccessoryStat.DEFENSE);
        addAccessory("bone_charm", "Bone Charm", Material.BONE, 2, Rarity.COMMON,
                AccessoryStat.DEFENSE, AccessoryStat.SPEED);
        addAccessory("quartz_signet", "Quartz Signet", Material.QUARTZ, 8, Rarity.UNCOMMON,
                AccessoryStat.ATTACK, AccessoryStat.HEALTH);
        addAccessory("gilded_talisman", "Gilded Talisman", Material.GOLD_NUGGET, 9, Rarity.UNCOMMON,
                AccessoryStat.SPEED, AccessoryStat.MANA);
        addAccessory("lapis_pendant", "Lapis Pendant", Material.LAPIS_LAZULI, 14, Rarity.RARE,
                AccessoryStat.MANA, AccessoryStat.ATTACK);
        addAccessory("iron_brooch", "Iron Brooch", Material.IRON_NUGGET, 15, Rarity.RARE,
                AccessoryStat.DEFENSE, AccessoryStat.HEALTH);
        addAccessory("wayfinders_compass", "Wayfinder's Compass", Material.COMPASS, 18, Rarity.EPIC,
                AccessoryStat.SPEED, AccessoryStat.DEFENSE);
        addAccessory("diamond_signet", "Diamond Signet", Material.DIAMOND, 19, Rarity.EPIC,
                AccessoryStat.ATTACK, AccessoryStat.MANA);
        addAccessory("heart_pendant", "Heart of the Abyss", Material.HEART_OF_THE_SEA, 24, Rarity.LEGENDARY,
                AccessoryStat.HEALTH, AccessoryStat.SPEED);
        addAccessory("nautilus_talisman", "Nautilus Talisman", Material.NAUTILUS_SHELL, 25, Rarity.LEGENDARY,
                AccessoryStat.DEFENSE, AccessoryStat.MANA);
        addAccessory("dragonheart_charm", "Dragonheart Charm", Material.DRAGON_BREATH, 30, Rarity.MYTHIC,
                AccessoryStat.MANA, AccessoryStat.HEALTH);
        addAccessory("transcendent_sigil", "Sigil of the Transcendent", Material.NETHER_STAR, 32, Rarity.MYTHIC,
                AccessoryStat.ATTACK, AccessoryStat.DEFENSE);
    }

    public static boolean isCrystal(String id) {
        return "teleport_crystal".equals(id) || "poison_crystal".equals(id)
                || "fire_crystal".equals(id) || "xp_crystal".equals(id);
    }

    /** True when a purchased item with this def id sits in the player's hotbar. */
    public static boolean purchasedInHotbar(org.bukkit.entity.Player player, String id) {
        for (int slot = 0; slot < 9; slot++) {
            Def def = resolve(player.getInventory().getItem(slot));
            if (def != null && def.id().equals(id) && isPurchased(player.getInventory().getItem(slot)))
                return true;
        }
        return false;
    }

    /** Boosts granted when this accessory is equipped (empty for non-accessories). */
    public static List<AccessoryBoost> boosts(String id) {
        return ACCESSORY_BOOSTS.getOrDefault(id, List.of());
    }

    public static boolean isAccessory(String id) {
        return ACCESSORY_BOOSTS.containsKey(id);
    }

    /**
     * Relative worth of an accessory in "rarity units" (1.0 = one full primary boost), used to
     * price accessories sanely: their Def damage/defense are 0 by design, boosts live elsewhere.
     */
    public static double accessoryPower(String id) {
        double p = 0.0;
        for (AccessoryBoost b : boosts(id)) p += b.value() / BOOST_UNIT[b.stat().ordinal()];
        return p;
    }

    /** Display label for one boost, e.g. {@code Attack Power +7.8%} or {@code Move Speed +0.013}. */
    public static String boostLabel(AccessoryBoost b) {
        String v = trimNum(b.value());
        return switch (b.stat()) {
            case ATTACK -> "Attack Power +" + v + "%";
            case DEFENSE -> "Defense +" + v;
            case HEALTH -> "Max HP +" + v;
            case SPEED -> "Move Speed +" + v;
            case MANA -> "Max MP +" + v;
        };
    }

    static String trimNum(double v) {
        String s = String.format(Locale.ROOT, "%.3f", v);
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    private static final Map<String, Long> FOOD_PRICES = Map.of(
            "apple", 15L, "bread", 20L, "baked_potato", 20L,
            "cooked_chicken", 30L, "cooked_beef", 45L,
            "cooked_mutton", 40L, "cooked_salmon", 35L, "golden_apple", 200L);

    public static Long foodPrice(String id) {
        return FOOD_PRICES.get(id);
    }

    // ----------------------------------------------------------------------
    // Gear progression ladders — THE single source of truth for "previous tier".
    // Encoded by explicit id order, never derived from rarity or levelReq.
    // A def whose id appears here (except the ungated heads below) can only be
    // bought once the player OWNS its predecessor (see ownsPurchased).
    // Ungated heads: hunting_knife and anneal_blade — both instantly buyable by
    // a fresh player (knight_sword is the first gated weapon) — plus every
    // sprout_* armour piece, the entry point of each armour chain.
    // ----------------------------------------------------------------------

    /** Strict weapon ladder (Slot.HAND), weakest → strongest. */
    public static final List<String> WEAPON_CHAIN = List.of(
            "hunting_knife", "anneal_blade", "knight_sword", "reinforced_sword",
            "flicking_rapier", "iron_lord_blade", "wind_slayer", "demon_crasher",
            "moonlit_blade", "beast_stinger", "homing_thorn", "dark_repulser",
            "transcendent");

    /** One strict ladder per armour slot, weakest → strongest. */
    private static final Map<Slot, List<String>> ARMOUR_CHAINS = Map.of(
            Slot.HEAD, List.of("sprout_coif", "knight_helm", "arcane_crown"),
            Slot.CHEST, List.of("sprout_jacket", "knight_plate", "arcane_vest"),
            Slot.LEGS, List.of("sprout_leggings", "knight_greaves", "arcane_leggings"),
            Slot.FEET, List.of("sprout_boots", "knight_boots", "arcane_boots"));

    private static final Map<String, String> PREDECESSOR = new HashMap<>();
    private static final Map<String, String> SUCCESSOR = new HashMap<>();

    private static void wireChain(List<String> chain) {
        for (int i = 0; i + 1 < chain.size(); i++) {
            SUCCESSOR.put(chain.get(i), chain.get(i + 1));
            PREDECESSOR.put(chain.get(i + 1), chain.get(i));
        }
    }

    static {
        wireChain(WEAPON_CHAIN);
        // Deliberate second head: a fresh player buys hunting_knife OR anneal_blade
        // outright; the ownership gate starts at knight_sword (needs anneal_blade).
        PREDECESSOR.remove("anneal_blade");
        for (List<String> chain : ARMOUR_CHAINS.values()) wireChain(chain);
    }

    /** Id of the tier that must be owned before buying this one, or null when ungated. */
    public static String predecessor(String id) {
        return PREDECESSOR.get(id);
    }

    /** Id this def can be upgraded into, or null when it is the top of its chain. */
    public static String successor(String id) {
        return SUCCESSOR.get(id);
    }

    /** Display name of the required predecessor (null when ungated). */
    public static String predecessorName(String id) {
        String pre = PREDECESSOR.get(id);
        if (pre == null) return null;
        Def d = DEFS.get(pre);
        return d == null ? pre : d.name();
    }

    /** The full ladder containing this id, or an empty list when it is not in one. */
    public static List<String> chainFor(String id) {
        if (WEAPON_CHAIN.contains(id)) return WEAPON_CHAIN;
        for (List<String> chain : ARMOUR_CHAINS.values()) {
            if (chain.contains(id)) return chain;
        }
        return List.of();
    }

    /**
     * True when a purchased item of this def id is anywhere the player carries it:
     * storage slots, worn armour and the offhand. Drives the shop's previous-tier gate.
     */
    public static boolean ownsPurchased(org.bukkit.entity.Player player, String id) {
        if (id == null) return true;
        org.bukkit.inventory.PlayerInventory inv = player.getInventory();
        for (ItemStack stack : inv.getStorageContents()) {
            Def def = resolve(stack);
            if (def != null && def.id().equals(id) && isPurchased(stack)) return true;
        }
        for (ItemStack stack : inv.getArmorContents()) {
            Def def = resolve(stack);
            if (def != null && def.id().equals(id) && isPurchased(stack)) return true;
        }
        ItemStack off = inv.getItemInOffHand();
        Def offDef = resolve(off);
        return offDef != null && offDef.id().equals(id) && isPurchased(off);
    }

    public static Def get(String id) {
        return DEFS.get(id);
    }

    public static Map<String, Def> all() {
        return DEFS;
    }

    public static Def resolve(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return null;
        String id = meta.getPersistentDataContainer().get(KEY_ITEM, PersistentDataType.STRING);
        return id == null ? null : DEFS.get(id);
    }

    public static void markPurchased(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return;
        meta.getPersistentDataContainer().set(KEY_PURCHASED, PersistentDataType.BYTE, (byte) 1);
        stack.setItemMeta(meta);
    }

    public static boolean isPurchased(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return false;
        Byte v = meta.getPersistentDataContainer().get(KEY_PURCHASED, PersistentDataType.BYTE);
        return v != null && v == 1;
    }

    public static ItemStack create(String id, int count) {
        Def def = DEFS.get(id);
        if (def == null) return null;
        // Accessories are unique trinkets — stacking them would let one slot wear twice,
        // which the equip rules forbid anyway.
        if (def.slot() == Slot.ACCESSORY) count = 1;
        ItemStack stack = new ItemStack(def.material(), Math.max(1, count));
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return stack;

        meta.displayName(Component.text(def.name(), def.rarity().color)
                .decoration(TextDecoration.ITALIC, false));

        List<Component> lore = new ArrayList<>();
        lore.add(Component.text("Aincrad " + def.rarity().name(), def.rarity().color)
                .decoration(TextDecoration.ITALIC, false));
        if (def.damage() > 0) {
            lore.add(Component.text("Damage: " + fmt(def.damage()), NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
        }
        if (def.defense() > 0) {
            lore.add(Component.text("Defense: " + fmt(def.defense()), NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
        }
        if (def.slot() == Slot.ACCESSORY) {
            meta.setMaxStackSize(1);
            for (AccessoryBoost b : boosts(def.id())) {
                lore.add(Component.text(boostLabel(b), NamedTextColor.GREEN)
                        .decoration(TextDecoration.ITALIC, false));
            }
            lore.add(Component.text("Wear via /accessories (no duplicates)", NamedTextColor.DARK_GRAY)
                    .decoration(TextDecoration.ITALIC, false));
        }
        if (def.id().equals("teleport_crystal")) {
            lore.add(Component.text("Right-click: teleport to this floor's spawn (60 MP)", NamedTextColor.AQUA)
                    .decoration(TextDecoration.ITALIC, false));
        }
        if (def.id().equals("poison_crystal")) {
            lore.add(Component.text("Hotbar: blocks poison and hunger; costs 5 MP per protection",
                    NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false));
        }
        if (def.id().equals("fire_crystal")) {
            lore.add(Component.text("Hotbar: fire damage taken halved while warded;",
                    NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("Fireball damage +50%; ward burns 5 MP/s on fire",
                    NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        }
        if (def.id().equals("xp_crystal")) {
            lore.add(Component.text("Hotbar: +10% XP from every kill", NamedTextColor.LIGHT_PURPLE)
                    .decoration(TextDecoration.ITALIC, false));
        }
        lore.add(Component.text("Requires Lv " + def.levelReq(), NamedTextColor.DARK_GRAY)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);

        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(KEY_ITEM, PersistentDataType.STRING, def.id());
        stack.setItemMeta(meta);
        return stack;
    }

    public static List<String> idsForLevel(int level) {
        List<String> out = new ArrayList<>();
        for (Def d : DEFS.values()) {
            if (d.levelReq() <= level) out.add(d.id());
        }
        return out;
    }

    public static String fancy(String id) {
        Def d = DEFS.get(id);
        if (d == null) return id;
        return LegacyComponentSerializer.legacySection().serialize(
                Component.text(d.name(), d.rarity().color));
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((int) v) : String.format(Locale.ROOT, "%.1f", v);
    }
}
