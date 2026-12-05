package com.aincrad.paper.command;

import com.aincrad.paper.economy.Col;
import com.aincrad.paper.economy.EconomyManager;
import com.aincrad.paper.items.ItemDefs;
import com.aincrad.paper.progression.ProgressionManager;
import com.aincrad.paper.skills.ShopBuyback;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ShopCommandHandler implements CommandExecutor {

    public static long priceOf(ItemDefs.Def def) {
        Long food = ItemDefs.foodPrice(def.id());
        if (food != null) return food;
        if ("xp_crystal".equals(def.id())) return 10000L;
        double base = def.damage() * 9 + def.defense() * 7 + 15;
        if (def.slot() == ItemDefs.Slot.ACCESSORY) {
            // Accessory Defs carry no damage/defense — price them off their boosts instead.
            base += 30.0 * ItemDefs.accessoryPower(def.id());
        }
        long v = (long) (base * def.rarity().multiplier * (1.0 + def.levelReq() * 0.18) / 5) * 5;
        return Math.max(25, v);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Player only");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            String filter = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : null;
            List<String> ids = new ArrayList<>();
            for (String id : ItemDefs.idsForLevel(99)) ids.add(id);
            ids.sort((a, b) -> Integer.compare(
                    ItemDefs.get(a).levelReq(), ItemDefs.get(b).levelReq()));
            int shown = 0;
            player.sendMessage("§6§m--------§e Aincrad Shop §6§m--------");
            for (String id : ids) {
                ItemDefs.Def def = ItemDefs.get(id);
                if (def == null) continue;
                // Mob drops only — never offered for sale.
                if (def.slot() == ItemDefs.Slot.ACCESSORY) continue;
                if (filter != null && !id.contains(filter)
                        && !def.name().toLowerCase(Locale.ROOT).contains(filter)) {
                    continue;
                }
                if (shown++ >= 12) {
                    player.sendMessage("§7... /shop <name> to filter");
                    break;
                }
                player.sendMessage("§e" + def.id() + " §7- " + def.name()
                        + " §a" + priceOf(def) + " Col §7(lv" + def.levelReq() + ")"
                        + (ItemDefs.predecessor(id) == null ? ""
                                : " §7Requires: §f" + ItemDefs.predecessorName(id)));
            }
            player.sendMessage("§7/shop buy <id> [amt] §8| §7/shop sell [id] §8| §7/shop upgrade");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "buy" -> buy(player, args);
            case "sell" -> sell(player, args);
            case "upgrade" -> upgradeArmour(player);
            default -> player.sendMessage("§c/shop <list|buy|sell|upgrade>");
        }
        return true;
    }

    private void buy(Player player, String[] args) {
        if (args.length < 2) {
            player.sendMessage("§c/shop buy <id> [amount]");
            return;
        }
        ItemDefs.Def def = ItemDefs.get(args[1].toLowerCase(Locale.ROOT));
        if (def == null) {
            player.sendMessage("§cUnknown item: " + args[1]);
            return;
        }
        if (def.slot() == ItemDefs.Slot.ACCESSORY) {
            player.sendMessage("§c" + def.name() + " is not for sale — accessories drop from"
                    + " the mobs you slay (bosses always give one).");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            return;
        }
        int amount = 1;
        if (args.length > 2) {
            try {
                amount = Math.max(1, Math.min(64, Integer.parseInt(args[2])));
            } catch (NumberFormatException e) {
                player.sendMessage("§cBad amount");
                return;
            }
        }
        if (player.getLevel() < def.levelReq()) {
            player.sendMessage("§cRequires level " + def.levelReq());
            return;
        }
        // Previous-tier gate: the ladder in ItemDefs decides what must be owned first.
        String gate = ItemDefs.predecessor(def.id());
        if (gate != null && !ItemDefs.ownsPurchased(player, gate)) {
            player.sendMessage("§cYou must own " + ItemDefs.predecessorName(def.id())
                    + " before buying " + def.name() + ".");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            return;
        }
        if (def.slot() == ItemDefs.Slot.ACCESSORY) amount = 1; // unique trinkets, never stacked
        long total = priceOf(def) * amount;
        ShopBuyback.Sale sale = ShopBuyback.get(player, def.id());
        if (sale != null) {
            amount = Math.min(amount, sale.remaining());
            total = sale.unitPrice() * amount;
        }
        try {
            EconomyManager.getInstance().withdraw(player.getUniqueId(), new Col(total), "shop");
        } catch (IllegalStateException e) {
            player.sendMessage("§cNot enough Col: need " + total);
            return;
        }
        if (sale != null) ShopBuyback.consume(player, def.id(), amount);
        ItemStack stack = ItemDefs.create(def.id(), amount);
        ItemDefs.markPurchased(stack);
        give(player, stack);
        player.sendMessage("§aBought " + amount + "x " + def.name() + " for " + total + " Col"
                + (sale != null ? " §7(buyback)" : ""));
    }

    // ----------------------------------------------------------------------
    // Armour upgrade path: convert the piece you WEAR (or hold) into the next
    // rung of its ItemDefs chain. The old piece is consumed and you pay only
    // the price difference (floor 25 Col), instead of buying a new set.
    // ----------------------------------------------------------------------

    private static final EquipmentSlot[] ARMOUR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private static boolean isArmour(ItemDefs.Def def) {
        return switch (def.slot()) {
            case HEAD, CHEST, LEGS, FEET -> true;
            default -> false;
        };
    }

    /** Difference between successor and current price, floored so upgrades always cost something. */
    public static long upgradeCost(ItemDefs.Def from, ItemDefs.Def to) {
        return Math.max(25L, priceOf(to) - priceOf(from));
    }

    /**
     * The armour def an upgrade would act on: the first worn piece scanning
     * head → chest → legs → feet, else the held item when it is an armour def
     * (null if neither). Worn-first matches {@link #upgradeArmour(Player)} exactly.
     */
    public static ItemDefs.Def upgradeSource(Player player) {
        for (EquipmentSlot slot : ARMOUR_SLOTS) {
            ItemDefs.Def def = ItemDefs.resolve(player.getInventory().getItem(slot));
            if (def != null && isArmour(def)) return def;
        }
        ItemDefs.Def hand = ItemDefs.resolve(player.getInventory().getItemInMainHand());
        return hand != null && isArmour(hand) ? hand : null;
    }

    /** Full upgrade path shared by /shop upgrade and the ShopGui armour button. */
    public static void upgradeArmour(Player player) {
        ItemDefs.Def current = null;
        EquipmentSlot worn = null;
        for (EquipmentSlot slot : ARMOUR_SLOTS) {
            ItemDefs.Def def = ItemDefs.resolve(player.getInventory().getItem(slot));
            if (def != null && isArmour(def)) {
                current = def;
                worn = slot;
                break;
            }
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        ItemDefs.Def handDef = ItemDefs.resolve(hand);
        if (current == null && handDef != null && isArmour(handDef)) current = handDef;
        if (current == null) {
            deny(player, "Wear or hold an Aincrad armour piece to upgrade it.");
            return;
        }
        String nextId = ItemDefs.successor(current.id());
        if (nextId == null) {
            deny(player, current.name() + " is already the top tier of its chain.");
            return;
        }
        ItemDefs.Def next = ItemDefs.get(nextId);
        int level = ProgressionManager.getInstance().getProgression(player.getUniqueId()).getLevel();
        if (level < next.levelReq()) {
            deny(player, next.name() + " requires level " + next.levelReq()
                    + " (you are level " + level + ").");
            return;
        }
        long cost = upgradeCost(current, next);
        try {
            EconomyManager.getInstance().withdraw(player.getUniqueId(), new Col(cost), "shop upgrade");
        } catch (IllegalStateException e) {
            deny(player, "Not enough Col: need " + cost + " to upgrade "
                    + current.name() + " to " + next.name() + ".");
            return;
        }
        // ItemDefs.create + markPurchased is exactly how shop buys stamp items — the
        // upgraded piece must carry KEY_ITEM and KEY_PURCHASED like a bought one.
        ItemStack fresh = ItemDefs.create(nextId, 1);
        ItemDefs.markPurchased(fresh);
        if (worn != null) {
            player.getInventory().setItem(worn, fresh); // old piece consumed in place
        } else {
            hand = player.getInventory().getItemInMainHand();
            if (hand != null && ItemDefs.resolve(hand) == current && hand.getAmount() > 1) {
                hand.setAmount(hand.getAmount() - 1); // consume one, upgrade lands in inventory
                for (ItemStack rest : player.getInventory().addItem(fresh).values())
                    player.getWorld().dropItemNaturally(player.getLocation(), rest);
            } else {
                player.getInventory().setItemInMainHand(fresh);
            }
        }
        player.sendMessage("§aUpgraded §f" + current.name() + " §a→ §f" + next.name()
                + " §afor §6" + cost + " Col");
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
    }

    /** Deny idiom copied from AccessoryGui: §c message + villager-no. */
    private static void deny(Player player, String message) {
        player.sendMessage("§c" + message);
        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
    }

    private void sell(Player player, String[] args) {
        String id = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : null;
        ItemStack hand = player.getInventory().getItemInMainHand();
        ItemDefs.Def def;
        if (id != null) {
            def = ItemDefs.get(id);
        } else {
            def = ItemDefs.resolve(hand);
        }
        if (def == null) {
            player.sendMessage("§cHold an Aincrad item or give its id");
            return;
        }
        int count;
        long unit = priceOf(def) / 2;
        if (id != null) {
            count = countInInventory(player, def);
            if (count == 0) {
                player.sendMessage("§cYou have no " + def.name());
                return;
            }
            removeByDef(player, def, count);
        } else {
            count = hand.getAmount();
            hand.setAmount(hand.getAmount() - count);
        }
        long total = unit * count;
        EconomyManager.getInstance().deposit(player.getUniqueId(), new Col(total), "shop sell");
        ShopBuyback.record(player, def.id(), unit, count);
        player.sendMessage("§aSold " + count + "x " + def.name() + " for " + total + " Col");
    }

    private int countInInventory(Player player, ItemDefs.Def def) {
        int n = 0;
        for (ItemStack s : player.getInventory().getStorageContents()) {
            if (s != null && ItemDefs.resolve(s) == def) n += s.getAmount();
        }
        return n;
    }

    private void removeByDef(Player player, ItemDefs.Def def, int count) {
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length && count > 0; i++) {
            ItemStack s = contents[i];
            if (s == null || ItemDefs.resolve(s) != def) continue;
            int take = Math.min(count, s.getAmount());
            count -= take;
            if (take >= s.getAmount()) {
                player.getInventory().setItem(i, null);
            } else {
                s.setAmount(s.getAmount() - take);
            }
        }
    }

    private void give(Player player, ItemStack stack) {
        var leftover = player.getInventory().addItem(stack).values();
        for (ItemStack rest : leftover) {
            player.getWorld().dropItemNaturally(player.getLocation(), rest);
        }
    }
}
