package com.aincrad.paper.skills;

import com.aincrad.paper.AincradPaperPlugin;
import com.aincrad.paper.command.ShopCommandHandler;
import com.aincrad.paper.economy.Col;
import com.aincrad.paper.economy.EconomyManager;
import com.aincrad.paper.items.ItemDefs;
import com.aincrad.paper.progression.ProgressionManager;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

public final class ShopGui implements InventoryHolder {

    public enum Category {
        WEAPONS("Weapons", Material.IRON_SWORD),
        ARMOUR("Armour", Material.DIAMOND_CHESTPLATE),
        CRYSTALS("Crystals", Material.AMETHYST_SHARD),
        FOOD("Food", Material.BREAD),
        ACCESSORIES("Accessories", Material.CLOCK);

        private final String label;
        private final Material icon;

        Category(String label, Material icon) {
            this.label = label;
            this.icon = icon;
        }

        public String label() {
            return label;
        }

        public Material icon() {
            return icon;
        }
    }

    private static final int SIZE = 54;
    private static final int PAGE = 45;
    /** Toolbar slot next to "Sell held item" — armour category only. */
    private static final int UPGRADE_SLOT = 48;
    private static final List<ItemDefs.Def> CATALOG = new ArrayList<>();

    static {
        for (String id : ItemDefs.idsForLevel(99)) CATALOG.add(ItemDefs.get(id));
        CATALOG.sort((a, b) -> Integer.compare(a.levelReq(), b.levelReq()));
    }

    public static List<ItemDefs.Def> catalog(Category category) {
        List<ItemDefs.Def> out = new ArrayList<>();
        for (ItemDefs.Def def : CATALOG) {
            // Accessories are mob drops now, so they are never listed for sale; the tab explains
            // where to get them (see renderAccessoriesNote).
            if (def.slot() == ItemDefs.Slot.ACCESSORY) continue;
            if (categoryOf(def) == category) out.add(def);
        }
        return out;
    }

    private static Category categoryOf(ItemDefs.Def def) {
        if (def.slot() == ItemDefs.Slot.ACCESSORY) return Category.ACCESSORIES;
        if (ItemDefs.isCrystal(def.id())) return Category.CRYSTALS;
        if (ItemDefs.foodPrice(def.id()) != null) return Category.FOOD;
        if (def.damage() > 0) return Category.WEAPONS;
        return Category.ARMOUR;
    }

    private final Player player;
    private final Inventory inventory;
    private final Category category;
    private final List<ItemDefs.Def> catalog;
    private int page;

    private ShopGui(Player player, Category category) {
        this.player = player;
        this.category = category;
        this.catalog = catalog(category);
        this.inventory = Bukkit.createInventory(this, SIZE,
                Component.text("Aincrad Shop — " + category.label()));
    }

    public static void open(Player player) {
        ShopMenu.open(player);
    }

    public static void openCategory(Player player, Category category) {
        ShopGui gui = new ShopGui(player, category);
        gui.render();
        player.openInventory(gui.inventory);
    }

    public static void registerListener(AincradPaperPlugin plugin) {
        plugin.getServer().getPluginManager().registerEvents(new G(), plugin);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    private void render() {
        inventory.clear();
        if (category == Category.ACCESSORIES) renderAccessoriesNote();
        int from = page * PAGE;
        for (int i = 0; i < PAGE && from + i < catalog.size(); i++) {
            ItemDefs.Def def = catalog.get(from + i);
            long price = ShopCommandHandler.priceOf(def);
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("§7Level req: §f" + def.levelReq()));
            String gate = ItemDefs.predecessor(def.id());
            if (gate != null) {
                boolean owned = ItemDefs.ownsPurchased(player, gate);
                lore.add(Component.text("§7Requires: " + (owned ? "§a" : "§c")
                        + ItemDefs.predecessorName(def.id())
                        + (owned ? " (owned)" : " (not owned)")));
            }
            if (def.damage() > 0) lore.add(Component.text("§7Damage: §f" + def.damage()));
            if (def.defense() > 0) lore.add(Component.text("§7Defense: §f" + def.defense()));
            if (def.slot() == ItemDefs.Slot.ACCESSORY) {
                for (ItemDefs.AccessoryBoost b : ItemDefs.boosts(def.id())) {
                    lore.add(Component.text("§a" + ItemDefs.boostLabel(b)));
                }
                lore.add(Component.text("§7Wear via §e/accessories §7— one of each, no duplicates"));
            }
            lore.add(Component.text("§6" + Col.format(price) + " Col"));
            ShopBuyback.Sale sale = ShopBuyback.get(player, def.id());
            if (sale != null) {
                lore.add(Component.text("§aBuyback: §f" + sale.remaining()
                        + " §afor §6" + Col.format(sale.unitPrice()) + " Col §7(60s)"));
            }
            if (def.slot() == ItemDefs.Slot.ACCESSORY) {
                lore.add(Component.text("§eClick §7buy 1 §8(accessories never stack)"));
            } else {
                lore.add(Component.text("§eClick §7buy 1 §8| §eShift-click §7buy 5"));
            }
            inventory.setItem(i, icon(ItemDefs.create(def.id(), 1),
                    Component.text("§f" + def.name()), lore));
        }
        if (page > 0) {
            inventory.setItem(45, icon(new ItemStack(Material.ARROW),
                    Component.text("§f← Previous page"), List.of()));
        }
        inventory.setItem(46, icon(new ItemStack(Material.ARROW),
                Component.text("§f← Back to categories"), List.of()));
        if ((page + 1) * PAGE < catalog.size()) {
            inventory.setItem(53, icon(new ItemStack(Material.ARROW),
                    Component.text("§fNext page →"), List.of()));
        }
        long bal = EconomyManager.getInstance().getBalance(player.getUniqueId()).getAmount();
        inventory.setItem(49, icon(new ItemStack(Material.SUNFLOWER),
                Component.text("§eYour Col: §6" + Col.format(bal)),
                List.of(Component.text("§7Sell Aincrad items from §eyour inventory§7:"),
                        Component.text("§7click = sell 1 §8| §eshift-click = sell whole stack"),
                        Component.text("§7Sold items can be rebought at sale price for §e60s"))));
        inventory.setItem(47, icon(new ItemStack(Material.GOLD_INGOT),
                Component.text("§eSell held item"),
                List.of(Component.text("§7Sell the Aincrad item in your main hand at half price"),
                        Component.text("§7Click inventory items to sell stacks"))));
        if (category == Category.ARMOUR) renderUpgradeButton();
        ItemStack pane = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        for (int s = 45; s < SIZE; s++) {
            if (inventory.getItem(s) == null) inventory.setItem(s, pane);
        }
    }

    /** Armour-tab shortcut running the same ShopCommandHandler.upgradeArmour path as /shop upgrade. */
    private void renderUpgradeButton() {
        List<Component> l = new ArrayList<>();
        l.add(Component.text("§7Turn the armour you wear (or hold)"));
        l.add(Component.text("§7into the next tier of its chain."));
        l.add(Component.text("§7The old piece is consumed — you pay"));
        l.add(Component.text("§7only the price difference."));
        ItemDefs.Def src = ShopCommandHandler.upgradeSource(player);
        if (src == null) {
            l.add(Component.text("§7Nothing Aincrad-armoured equipped."));
        } else {
            String nextId = ItemDefs.successor(src.id());
            if (nextId == null) {
                l.add(Component.text("§f" + src.name() + " §7is already the top tier."));
            } else {
                ItemDefs.Def next = ItemDefs.get(nextId);
                l.add(Component.text("§f" + src.name() + " §7→ §f" + next.name()
                        + " §6" + Col.format(ShopCommandHandler.upgradeCost(src, next)) + " Col"));
            }
        }
        l.add(Component.text("§eClick to upgrade"));
        inventory.setItem(UPGRADE_SLOT, icon(new ItemStack(Material.ANVIL),
                Component.text("§eUpgrade equipped armour"), l));
    }

    private static ItemStack icon(ItemStack base, Component name, List<Component> lore) {
        ItemMeta m = base.getItemMeta();
        m.displayName(name);
        m.lore(lore);
        base.setItemMeta(m);
        return base;
    }

    /** Accessories left the shop entirely (Berzi: mob drops only), so the tab says where to farm. */
    private void renderAccessoriesNote() {
        inventory.setItem(13, icon(new ItemStack(Material.BOOK),
                Component.text("§dAccessories are mob drops"),
                List.of(Component.text("§7Nothing in this tab is for sale."),
                        Component.text("§7Every trinket comes out of what you kill:"),
                        Component.text("§7- mobs: §f1.5% §7(+0.25% per mob level, cap 6%)"),
                        Component.text("§7- higher level mobs skew toward rarer tiers"),
                        Component.text("§7- dungeon bosses: §falways one§7, never below EPIC"),
                        Component.text("§7Wear up to six via §e/accessories§7, no duplicates."))));
    }

    private void buy(ItemDefs.Def def, int amount) {
        if (def.slot() == ItemDefs.Slot.ACCESSORY) {
            player.sendMessage("§c" + def.name() + " is not for sale — accessories drop from"
                    + " the mobs you slay.");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            return;
        }
        int level = com.aincrad.paper.progression.ProgressionManager.getInstance()
                .getProgression(player.getUniqueId()).getLevel();
        if (level < def.levelReq()) {
            player.sendMessage("§c" + def.name() + " requires level §f" + def.levelReq()
                    + " §c(you are level " + level + ").");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            return;
        }
        // Previous-tier gate (same ItemDefs ladder as /shop buy).
        String gate = ItemDefs.predecessor(def.id());
        if (gate != null && !ItemDefs.ownsPurchased(player, gate)) {
            player.sendMessage("§cYou must own " + ItemDefs.predecessorName(def.id())
                    + " before buying " + def.name() + ".");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            return;
        }
        if (def.slot() == ItemDefs.Slot.ACCESSORY) amount = 1; // unique trinkets, never stacked
        long total = ShopCommandHandler.priceOf(def) * amount;
        ShopBuyback.Sale sale = ShopBuyback.get(player, def.id());
        if (sale != null) {
            amount = Math.min(amount, sale.remaining());
            total = sale.unitPrice() * amount;
        }
        try {
            EconomyManager.getInstance().withdraw(player.getUniqueId(), new Col(total), "shop");
        } catch (IllegalStateException e) {
            player.sendMessage("§cNot enough Col: need " + Col.format(total));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            return;
        }
        if (sale != null) ShopBuyback.consume(player, def.id(), amount);
        ItemStack item = ItemDefs.create(def.id(), amount);
        ItemDefs.markPurchased(item);
        if (!player.getInventory().addItem(item).isEmpty()) {
            player.getWorld().dropItemNaturally(player.getLocation(), item);
        }
        player.sendMessage("§aBought §f" + amount + "x " + def.name() + " §afor §6" + Col.format(total) + " Col"
                + (sale != null ? " §7(buyback)" : ""));
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
        render();
    }

    private void sellStack(ItemStack stack) {
        sellStack(stack, stack.getAmount());
    }

    private void sellStack(ItemStack stack, int want) {
        doSell(player, stack, want);
        render();
    }

    static void sell(Player target, ItemStack stack, int want) {
        doSell(target, stack, want);
    }

    private static void doSell(Player player, ItemStack stack, int want) {
        ItemDefs.Def def = ItemDefs.resolve(stack);
        if (def == null) return;
        int count = Math.min(Math.max(1, want), stack.getAmount());
        long unit = ShopCommandHandler.priceOf(def) / 2;
        long total = unit * count;
        if (stack.getAmount() <= count) stack.setAmount(0);
        else stack.setAmount(stack.getAmount() - count);
        EconomyManager.getInstance().deposit(player.getUniqueId(), new Col(total), "shop sell");
        ShopBuyback.record(player, def.id(), unit, count);
        player.sendMessage("§aSold §f" + count + "x " + def.name() + " §afor §6" + Col.format(total) + " Col");
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.9f, 1.2f);
    }

    private static final class G implements Listener {

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            if (event.getInventory().getHolder(false) instanceof ShopMenu menu) {
                event.setCancelled(true);
                if (event.getClickedInventory() != menu.getInventory()) {
                    if (event.getWhoClicked() instanceof Player p && event.getCurrentItem() != null
                            && ItemDefs.resolve(event.getCurrentItem()) != null) {
                        int want = event.isShiftClick() ? event.getCurrentItem().getAmount() : 1;
                        ItemStack cur = event.getCurrentItem();
                        ShopGui.sell(p, cur, want);
                        event.setCurrentItem(cur.getAmount() <= 0 ? null : cur);
                    }
                    return;
                }
                if (event.getCurrentItem() == null) return;
                ShopGui.Category category = switch (event.getSlot()) {
                    case 10 -> ShopGui.Category.WEAPONS;
                    case 12 -> ShopGui.Category.ARMOUR;
                    case 14 -> ShopGui.Category.CRYSTALS;
                    case 16 -> ShopGui.Category.FOOD;
                    case 22 -> ShopGui.Category.ACCESSORIES;
                    default -> null;
                };
                if (category != null && event.getWhoClicked() instanceof Player player) {
                    ShopGui.openCategory(player, category);
                }
                return;
            }
            if (!(event.getInventory().getHolder(false) instanceof ShopGui gui)) return;
            event.setCancelled(true);
            if (event.getClickedInventory() == null || event.getCurrentItem() == null) return;
            int slot = event.getSlot();
            if (event.getClickedInventory() != gui.inventory) {
                sellOrKeep(gui, event);
                return;
            }
            if (slot == 45) {
                if (gui.page > 0) gui.page--;
                gui.render();
                return;
            }
            if (slot == 46) {
                ShopMenu.open(gui.player);
                return;
            }
            if (slot == 53) {
                if ((gui.page + 1) * PAGE < gui.catalog.size()) gui.page++;
                gui.render();
                return;
            }
            if (slot == 47) {
                ItemStack hand = gui.player.getInventory().getItemInMainHand();
                if (ItemDefs.resolve(hand) != null) gui.sellStack(hand);
                else gui.player.sendMessage("§cHold an Aincrad item to sell.");
                return;
            }
            if (slot == UPGRADE_SLOT && gui.category == ShopGui.Category.ARMOUR) {
                ShopCommandHandler.upgradeArmour(gui.player);
                gui.render();
                return;
            }
            if (slot < PAGE) {
                int idx = gui.page * PAGE + slot;
                if (idx < gui.catalog.size()) {
                    gui.buy(gui.catalog.get(idx), event.isShiftClick() ? 5 : 1);
                }
            }
        }

        private void sellOrKeep(ShopGui gui, InventoryClickEvent event) {
            ItemStack cur = event.getCurrentItem();
            ItemDefs.Def def = ItemDefs.resolve(cur);
            if (def == null) return;
            if (event.isShiftClick()) {
                gui.sellStack(cur);
                event.setCurrentItem(null);
            } else {
                gui.sellStack(cur, 1);
                event.setCurrentItem(cur.getAmount() <= 0 ? null : cur);
            }
        }

        @EventHandler
        public void onDrag(org.bukkit.event.inventory.InventoryDragEvent event) {
            Object holder = event.getInventory().getHolder(false);
            if (holder instanceof ShopMenu || holder instanceof ShopGui) event.setCancelled(true);
        }
    }
}
