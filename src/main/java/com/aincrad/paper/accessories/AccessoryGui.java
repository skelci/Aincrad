package com.aincrad.paper.accessories;

import com.aincrad.paper.AincradPaperPlugin;
import com.aincrad.paper.items.ItemDefs;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * Chest GUI for /accessories: 6 equip slots (row 1, slots 10-15) and a 27-slot storage area
 * (slots 18-44). Every click inside the GUI is cancelled — nothing leaves or enters through
 * vanilla shift-click/drag; items move only via the handlers below (the AttributeGui/ShopGui
 * safety pattern). Stored accessories do nothing; only equipped ones grant stats.
 */
public final class AccessoryGui implements InventoryHolder {

    private static final int SIZE = 54;
    private static final int INFO_SLOT = 4;
    private static final int SUMMARY_SLOT = 49;
    private static final int EQUIP_FROM = 10;
    private static final int STORAGE_FROM = 18;

    private final Player player;
    private final Inventory inventory;

    private AccessoryGui(Player player) {
        this.player = player;
        this.inventory = Bukkit.createInventory(this, SIZE, Component.text("Accessory Bag"));
    }

    public static void open(Player player) {
        AccessoryGui gui = new AccessoryGui(player);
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
        ItemStack pane = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < SIZE; i++) inventory.setItem(i, pane);

        List<Component> rules = new ArrayList<>();
        rules.add(Component.text("§7Click a stored accessory to §ewear§7, click a worn"));
        rules.add(Component.text("§7one to take it off (§eshift §7= into your inventory)."));
        rules.add(Component.text("§7§oAccessories never stack and a worn def cannot"));
        rules.add(Component.text("§7§obe worn twice — one of each."));
        rules.add(Component.text("§7Stored accessories grant nothing."));
        inventory.setItem(INFO_SLOT, icon(new ItemStack(Material.NAME_TAG),
                Component.text("§r§eAccessory Bag"), rules));

        for (int i = 0; i < AccessoryManager.EQUIP_SLOTS; i++) {
            ItemStack worn = AccessoryManager.equipped(player.getUniqueId(), i);
            if (worn != null) {
                inventory.setItem(EQUIP_FROM + i, worn);
            } else {
                inventory.setItem(EQUIP_FROM + i, icon(new ItemStack(Material.LIGHT_BLUE_STAINED_GLASS_PANE),
                        Component.text("§8Empty accessory slot"),
                        List.of(Component.text("§7Click a stored accessory to wear it"))));
            }
        }

        List<ItemStack> stored = AccessoryManager.stored(player.getUniqueId());
        for (int i = 0; i < AccessoryManager.BAG_SLOTS; i++) {
            int slot = STORAGE_FROM + i;
            if (i < stored.size()) inventory.setItem(slot, stored.get(i));
            else inventory.setItem(slot, pane);
        }

        inventory.setItem(SUMMARY_SLOT, icon(new ItemStack(Material.CHEST),
                Component.text("§eStored: §f" + stored.size() + "§7/" + AccessoryManager.BAG_SLOTS
                        + " §eWorn: §f" + AccessoryManager.equippedSnapshot(player.getUniqueId()).size()
                        + "§7/" + AccessoryManager.EQUIP_SLOTS),
                List.of(Component.text("§7Shift-click an accessory in your inventory"),
                        Component.text("§7to wear it (or store it once all 6 are full)"))));
    }

    private void deny(String message) {
        player.sendMessage("§c" + message);
        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
    }

    private void handleEquipClick(int slot, InventoryClickEvent event) {
        if (slot >= EQUIP_FROM && slot < EQUIP_FROM + AccessoryManager.EQUIP_SLOTS) {
            int idx = slot - EQUIP_FROM;
            ItemStack taken = AccessoryManager.unequip(player, idx);
            if (taken == null) return;
            if (event.isShiftClick()) {
                if (!player.getInventory().addItem(taken).isEmpty()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), taken);
                }
            } else {
                String err = AccessoryManager.store(player, taken);
                if (err != null) {
                    // Bag full — hand it back rather than delete it.
                    if (!player.getInventory().addItem(taken).isEmpty()) {
                        player.getWorld().dropItemNaturally(player.getLocation(), taken);
                    }
                    player.sendMessage("§c" + err + " Dropped instead.");
                }
            }
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.7f, 0.9f);
            render();
            return;
        }
        if (slot >= STORAGE_FROM && slot < STORAGE_FROM + AccessoryManager.BAG_SLOTS) {
            int idx = slot - STORAGE_FROM;
            if (event.getCurrentItem() == null) return;
            if (idx >= AccessoryManager.stored(player.getUniqueId()).size()) return;
            if (event.getAction() == InventoryAction.PICKUP_HALF) return; // do not split panes
            ItemStack candidate = AccessoryManager.removeFromStored(player.getUniqueId(), idx);
            if (candidate == null) return;
            String err = AccessoryManager.equip(player, candidate);
            if (err != null) {
                AccessoryManager.putBackStored(player.getUniqueId(), idx, candidate);
                deny(err);
                render();
                return;
            }
            player.sendMessage("§aWearing §f" + ItemDefs.fancy(
                    ItemDefs.resolve(candidate).id()) + "§a.");
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
            render();
        }
    }

    private void handleBottomClick(InventoryClickEvent event) {
        ItemStack cur = event.getCurrentItem();
        ItemDefs.Def def = ItemDefs.resolve(cur);
        if (def == null) return;
        if (!event.isShiftClick()) {
            if (def.slot() == ItemDefs.Slot.ACCESSORY) {
                deny("Use §f/accessories §cshift-click to wear or store accessories.");
            }
            return;
        }
        if (def.slot() != ItemDefs.Slot.ACCESSORY) {
            deny("Only accessories fit in the accessory bag.");
            return;
        }
        ItemStack copy = cur.clone();
        copy.setAmount(1);
        // Shift-click means "put it on": the six dedicated slots first, storage only as fallback.
        String err = AccessoryManager.equip(player, copy);
        if (err == null) {
            consumeOne(event);
            player.sendMessage("§aWearing §f" + ItemDefs.fancy(def.id()) + "§a.");
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
            render();
            return;
        }
        err = AccessoryManager.store(player, copy);
        if (err != null) {
            deny(err);
            return;
        }
        consumeOne(event);
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.7f, 1.2f);
        render();
    }

    /** Remove exactly one item from the slot that was clicked (the event is already cancelled). */
    private void consumeOne(InventoryClickEvent event) {
        ItemStack cur = event.getCurrentItem();
        if (cur == null) return;
        if (cur.getAmount() <= 1) event.setCurrentItem(null);
        else {
            cur.setAmount(cur.getAmount() - 1);
            event.setCurrentItem(cur);
        }
    }

    private static ItemStack icon(ItemStack base, Component name, List<Component> lore) {
        ItemMeta meta = base.getItemMeta();
        meta.displayName(name);
        meta.lore(lore);
        base.setItemMeta(meta);
        return base;
    }

    /** All interaction is cancelled; movement happens only in the handlers above. */
    private static final class G implements Listener {

        /** Temporary: Berzi reported accessories landing on filler slots, so log the raw click
            routing until it is reproduced and closed. */
        static final boolean DEBUG_CLICKS = true;

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            if (!(event.getInventory().getHolder(false) instanceof AccessoryGui gui)) return;
            if (DEBUG_CLICKS && event.getWhoClicked() instanceof Player dbg) {
                ItemStack cur = event.getCurrentItem();
                org.bukkit.Bukkit.getLogger().info("[Aincrad][acc] player=" + dbg.getName()
                        + " topClick=" + (event.getClickedInventory() == event.getInventory())
                        + " slot=" + event.getSlot() + " raw=" + event.getRawSlot()
                        + " action=" + event.getAction() + " click=" + event.getClick()
                        + " item=" + (cur == null ? "air" : cur.getType()));
            }
            event.setCancelled(true);
            if (!(event.getWhoClicked() instanceof Player p) || !p.equals(gui.player)) return;
            if (event.getClickedInventory() == null) return;
            if (event.getClickedInventory() == gui.inventory) {
                gui.handleEquipClick(event.getSlot(), event);
            } else {
                gui.handleBottomClick(event);
            }
        }

        @EventHandler
        public void onDrag(InventoryDragEvent event) {
            if (event.getInventory().getHolder(false) instanceof AccessoryGui) {
                event.setCancelled(true);
            }
        }

        @EventHandler
        public void onClose(InventoryCloseEvent event) {
            if (event.getInventory().getHolder(false) instanceof AccessoryGui) {
                AccessoryPersistence.saveOne(event.getPlayer().getUniqueId());
            }
        }
    }
}
