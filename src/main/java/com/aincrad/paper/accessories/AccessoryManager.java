package com.aincrad.paper.accessories;

import com.aincrad.paper.items.ItemDefs;
import com.aincrad.paper.progression.PassiveSkills;
import com.aincrad.paper.progression.ProgressionManager;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player accessory bag: 6 equip slots plus stored accessories. Equipped accessories feed
 * the real stat paths (attack % in {@code ItemMechanicListener}, defense in
 * {@code totalDefense}, MP in {@code PaperSkillService.maxMana}, HP/speed as attribute
 * modifiers applied here with fixed UUIDs, like ProgressionManager does).
 *
 * Rules enforced centrally: only {@link ItemDefs.Slot#ACCESSORY} defs may enter the bag or an
 * equip slot, a def already worn cannot be worn twice, and {@code Def.levelReq} gates equipping.
 */
public final class AccessoryManager {

    public static final int EQUIP_SLOTS = 6;
    public static final int BAG_SLOTS = 27;

    private static final class Bag {
        final ItemStack[] equipped = new ItemStack[EQUIP_SLOTS];
        final List<ItemStack> stored = new ArrayList<>();
    }

    private static final Map<UUID, Bag> BAGS = new ConcurrentHashMap<>();

    private AccessoryManager() {}

    private static Bag bag(UUID id) {
        return BAGS.computeIfAbsent(id, k -> new Bag());
    }

    // ── views ───────────────────────────────────────────────────────

    public static ItemStack equipped(UUID id, int slot) {
        Bag b = BAGS.get(id);
        return b == null ? null : b.equipped[slot];
    }

    /** Live list (GUI mutates only through this class's methods). */
    public static List<ItemStack> stored(UUID id) {
        return bag(id).stored;
    }

    public static Set<UUID> knownIds() {
        return Collections.unmodifiableSet(BAGS.keySet());
    }

    /** Non-null equipped stacks in slot order, for persistence. */
    public static List<ItemStack> equippedSnapshot(UUID id) {
        List<ItemStack> out = new ArrayList<>();
        Bag b = BAGS.get(id);
        if (b == null) return out;
        for (ItemStack s : b.equipped) if (s != null) out.add(s);
        return out;
    }

    // ── mutations (error-string style matches ProgressionManager.allocate) ──

    /**
     * Wear {@code stack} (already detached from bag/inventory by the caller). Returns an error
     * message, or null on success. Does NOT re-add the stack on failure — the caller restores it.
     */
    public static String equip(Player player, ItemStack stack) {
        ItemDefs.Def def = ItemDefs.resolve(stack);
        if (def == null || def.slot() != ItemDefs.Slot.ACCESSORY) {
            return "Only accessories fit in the accessory bag.";
        }
        int level = ProgressionManager.getInstance()
                .getProgression(player.getUniqueId()).getLevel();
        if (level < def.levelReq()) {
            return def.name() + " requires level " + def.levelReq() + " (you are " + level + ").";
        }
        Bag b = bag(player.getUniqueId());
        for (ItemStack worn : b.equipped) {
            ItemDefs.Def w = ItemDefs.resolve(worn);
            if (w != null && w.id().equals(def.id())) {
                return "You already wear that.";
            }
        }
        for (int i = 0; i < EQUIP_SLOTS; i++) {
            if (b.equipped[i] == null) {
                stack.setAmount(1);
                b.equipped[i] = stack;
                applyStats(player);
                return null;
            }
        }
        return "All " + EQUIP_SLOTS + " accessory slots are full.";
    }

    /** Take equipped slot {@code i} off. Returns the stack, or null when the slot was empty. */
    public static ItemStack unequip(Player player, int i) {
        Bag b = bag(player.getUniqueId());
        if (i < 0 || i >= EQUIP_SLOTS) return null;
        ItemStack s = b.equipped[i];
        if (s == null) return null;
        b.equipped[i] = null;
        applyStats(player);
        return s;
    }

    /** Put a stack into the storage area. Returns an error message or null on success. */
    public static String store(Player player, ItemStack stack) {
        ItemDefs.Def def = ItemDefs.resolve(stack);
        if (def == null || def.slot() != ItemDefs.Slot.ACCESSORY) {
            return "Only accessories fit in the accessory bag.";
        }
        Bag b = bag(player.getUniqueId());
        if (b.stored.size() >= BAG_SLOTS) return "Your accessory bag is full.";
        stack.setAmount(1);
        b.stored.add(stack);
        return null;
    }

    public static ItemStack removeFromStored(UUID id, int index) {
        Bag b = BAGS.get(id);
        if (b == null || index < 0 || index >= b.stored.size()) return null;
        return b.stored.remove(index);
    }

    public static void putBackStored(UUID id, int index, ItemStack stack) {
        Bag b = bag(id);
        b.stored.add(Math.min(index, b.stored.size()), stack);
    }

    // ── totals (read-only, consumed by combat / mana / stats GUI) ──

    public static double sum(UUID id, ItemDefs.AccessoryStat stat) {
        Bag b = BAGS.get(id);
        if (b == null) return 0.0;
        double t = 0.0;
        for (ItemStack s : b.equipped) {
            ItemDefs.Def def = ItemDefs.resolve(s);
            if (def == null) continue;
            for (ItemDefs.AccessoryBoost bs : ItemDefs.boosts(def.id())) {
                if (bs.stat() == stat) t += bs.value();
            }
        }
        return t;
    }

    public static double attackPercent(UUID id)  { return sum(id, ItemDefs.AccessoryStat.ATTACK); }
    public static double defenseBonus(UUID id)   { return sum(id, ItemDefs.AccessoryStat.DEFENSE); }
    public static double healthBonus(UUID id)    { return sum(id, ItemDefs.AccessoryStat.HEALTH); }
    public static double speedBonus(UUID id)     { return sum(id, ItemDefs.AccessoryStat.SPEED); }
    public static double manaBonus(UUID id)      { return sum(id, ItemDefs.AccessoryStat.MANA); }

    // ── attribute application (HP + move speed; attack/defense/MP are read live) ──

    private static final UUID HP_ACC_MOD_ID =
            UUID.fromString("0a1ac000-0000-4000-8000-000000000003");
    private static final UUID SPEED_ACC_MOD_ID =
            UUID.fromString("0a1ac000-0000-4000-8000-000000000004");

    /** Re-apply accessory health/speed modifiers. Safe to call on every change and on join. */
    public static void applyStats(Player player) {
        UUID id = player.getUniqueId();
        for (String key : new String[]{"generic.max_health", "max_health"}) {
            Attribute a = org.bukkit.Registry.ATTRIBUTE.get(org.bukkit.NamespacedKey.minecraft(key));
            if (a == null) continue;
            AttributeInstance inst = player.getAttribute(a);
            if (inst == null) break;
            for (AttributeModifier m : inst.getModifiers())
                if (HP_ACC_MOD_ID.equals(m.getUniqueId())) inst.removeModifier(m);
            double bonus = healthBonus(id);
            if (bonus > 0) {
                inst.addModifier(new AttributeModifier(HP_ACC_MOD_ID, "aincrad:accessory_health", bonus,
                        AttributeModifier.Operation.ADD_NUMBER,
                        org.bukkit.inventory.EquipmentSlotGroup.ANY));
            }
            break;
        }
        Attribute speed = PassiveSkills.speedAttribute();
        if (speed != null) {
            AttributeInstance inst = player.getAttribute(speed);
            if (inst != null) {
                for (AttributeModifier m : inst.getModifiers())
                    if (SPEED_ACC_MOD_ID.equals(m.getUniqueId())) inst.removeModifier(m);
                double bonus = speedBonus(id);
                if (bonus > 0) {
                    inst.addModifier(new AttributeModifier(SPEED_ACC_MOD_ID, "aincrad:accessory_speed",
                            bonus, AttributeModifier.Operation.ADD_NUMBER,
                            org.bukkit.inventory.EquipmentSlotGroup.ANY));
                }
            }
        }
    }

    // ── persistence loading ─────────────────────────────────────────

    /** Fill a player's bag from disk. Only ACCESSORY defs survive (stale defs are dropped). */
    public static void loadBag(UUID id, List<ItemStack> equipped, List<ItemStack> storedStacks) {
        Bag b = bag(id);
        java.util.Arrays.fill(b.equipped, null);
        b.stored.clear();
        int i = 0;
        for (ItemStack s : equipped) {
            if (i >= EQUIP_SLOTS) break;
            ItemDefs.Def def = ItemDefs.resolve(s);
            if (def == null || def.slot() != ItemDefs.Slot.ACCESSORY) continue;
            b.equipped[i++] = s;
        }
        for (ItemStack s : storedStacks) {
            if (b.stored.size() >= BAG_SLOTS) break;
            ItemDefs.Def def = ItemDefs.resolve(s);
            if (def == null || def.slot() != ItemDefs.Slot.ACCESSORY) continue;
            b.stored.add(s);
        }
    }
}
