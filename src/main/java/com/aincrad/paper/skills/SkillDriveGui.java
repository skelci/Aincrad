package com.aincrad.paper.skills;

import com.aincrad.paper.skills.PaperSkillService.SkillDef;
import com.aincrad.paper.skills.PaperSkillService.SkillState;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * Drive manager: the 9 hotkey slots on top, the skill shelf below. Click an ability (or one of
 * your Skill Drive items in your own inventory) to select it, left-click a slot to bind it,
 * right-click a slot to clear it. Key labels stay client-side — the server cannot read them.
 */
public final class SkillDriveGui implements InventoryHolder {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final int SIZE = 45;
    private static final int MARKER = 13;
    private static final int HINT = 22;
    private static final int SHELF_START = 27;

    private final Player player;
    private final PaperSkillService service;
    private final Inventory inventory;
    private String selected;

    private SkillDriveGui(Player player, PaperSkillService service) {
        this.player = player;
        this.service = service;
        this.inventory = Bukkit.createInventory(this, SIZE,
                LEGACY.deserialize("§1§l✦ Skill Drives §8- §fwhat each hotkey casts"));
        render();
    }

    public static void open(Player player, PaperSkillService service) {
        player.openInventory(new SkillDriveGui(player, service).inventory);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    private void render() {
        inventory.clear();
        SkillState st = PaperSkillService.state(player);
        for (int i = 0; i < PaperSkillService.SLOT_COUNT; i++) {
            SkillDef def = service.boundSkill(player, i);
            List<Component> lore = new ArrayList<>();
            if (def == null) {
                lore.add(LEGACY.deserialize("§7Empty"));
            } else {
                lore.add(LEGACY.deserialize("§7" + def.description()));
                lore.add(LEGACY.deserialize("§b" + (int) PaperSkillService.manaCost(player, def)
                        + " MP §8• §cCD " + service.rankCooldownSec(def, st.rank(def.id()))
                        + "s §8• §aRank " + st.rank(def.id())));
            }
            lore.add(LEGACY.deserialize(selected != null
                    ? "§eLeft-click: put §f" + nameOf(selected) + " §ehere"
                    : "§7Left-click an ability below first"));
            lore.add(LEGACY.deserialize("§eRight-click: clear this slot"));
            inventory.setItem(i, icon(def == null ? Material.CYAN_STAINED_GLASS_PANE : def.icon(),
                    def == null ? "§fDrive Slot " + (i + 1) + " §7(empty)"
                            : "§fDrive Slot " + (i + 1) + " §a— §f" + def.name(), lore));
        }

        for (int i = 9; i < SIZE; i++) {
            if (i != MARKER && i != HINT && i < SHELF_START) inventory.setItem(i, pane());
        }

        List<Component> markerLore = new ArrayList<>();
        SkillDef sel = selected == null ? null : PaperSkillService.get(selected);
        if (sel == null) {
            markerLore.add(LEGACY.deserialize("§7Click an ability below, or a Skill Drive"));
            markerLore.add(LEGACY.deserialize("§7item in your inventory, to pick it up."));
        } else {
            markerLore.add(LEGACY.deserialize("§7" + sel.description()));
            markerLore.add(LEGACY.deserialize("§7Now left-click a drive slot above."));
        }
        inventory.setItem(MARKER, icon(sel == null ? Material.PAPER : sel.icon(),
                sel == null ? "§7Nothing selected" : "§bSelected: §f" + sel.name(), markerLore));
        inventory.setItem(HINT, icon(Material.WRITABLE_BOOK, "§eHow this works", List.of(
                LEGACY.deserialize("§71. Click an ability (or your own"),
                LEGACY.deserialize("§7    Skill Drive item) below."),
                LEGACY.deserialize("§72. Left-click drive slot 1-9 above."),
                LEGACY.deserialize("§73. Right-click a slot to clear it."),
                LEGACY.deserialize("§8Keys for the 9 slots are rebound in"),
                LEGACY.deserialize("§8Controls > Aincrad on the client."))));

        List<SkillDef> defs = new ArrayList<>(PaperSkillService.all().values());
        for (int i = 0; i < defs.size() && SHELF_START + i < SIZE; i++) {
            SkillDef def = defs.get(i);
            boolean ok = PaperSkillService.meetsReqs(player, def);
            boolean here = def.id().equals(selected);
            int boundSlot = indexOf(st, def.id());
            List<Component> lore = new ArrayList<>();
            lore.add(LEGACY.deserialize("§7" + def.description()));
            lore.add(LEGACY.deserialize("§b" + (int) PaperSkillService.manaCost(player, def)
                    + " MP §8• §cCD " + def.cooldownSec() + "s §8• §aRank " + st.rank(def.id())));
            lore.add(LEGACY.deserialize(boundSlot >= 0
                    ? "§aOn drive slot " + (boundSlot + 1)
                    : "§8Not on any drive slot"));
            lore.add(LEGACY.deserialize(ok ? "§eClick to select for binding"
                    : lockedText(player, def)));
            inventory.setItem(SHELF_START + i,
                    icon(def.icon(), (ok ? (here ? "§a▶ " : "§f") : "§8") + def.name(), lore));
        }
    }

    private static final class GuiListener implements Listener {

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            if (!(event.getView().getTopInventory().getHolder(false) instanceof SkillDriveGui gui)) return;
            int raw = event.getRawSlot();

            if (raw >= gui.inventory.getSize()) {
                ItemStack held = event.getCurrentItem();
                String id = driveSkillId(gui.player, held);
                if (id == null) return;
                event.setCancelled(true);
                gui.selected = id;
                gui.rebuild();
                return;
            }

            event.setCancelled(true);
            if (!(event.getWhoClicked() instanceof Player p)) return;

            if (raw >= 0 && raw < PaperSkillService.SLOT_COUNT) {
                if (event.getClick() == ClickType.RIGHT) {
                    gui.service.bindSlot(p, raw, null);
                } else if (gui.selected == null) {
                    p.sendActionBar(LEGACY.deserialize("§cPick an ability from the shelf first."));
                } else {
                    gui.service.bindSlot(p, raw, gui.selected);
                }
                gui.rebuild();
                return;
            }

            if (raw >= SHELF_START && raw < gui.inventory.getSize()) {
                List<SkillDef> defs = new ArrayList<>(PaperSkillService.all().values());
                int idx = raw - SHELF_START;
                if (idx >= defs.size()) return;
                SkillDef def = defs.get(idx);
                if (!PaperSkillService.meetsReqs(p, def)) {
                    p.sendActionBar(LEGACY.deserialize("§c" + def.name() + " is not unlocked yet."));
                    return;
                }
                gui.selected = def.id();
                gui.rebuild();
            }
        }
    }

    public static void registerListener(com.aincrad.paper.AincradPaperPlugin plugin) {
        Bukkit.getPluginManager().registerEvents(new GuiListener(), plugin);
    }

    private void rebuild() {
        render();
    }

    private String nameOf(String skillId) {
        SkillDef def = PaperSkillService.get(skillId);
        return def == null ? "?" : def.name();
    }

    private static String lockedText(Player player, SkillDef def) {
        int level = com.aincrad.paper.progression.ProgressionManager.getInstance()
                .getProgression(player.getUniqueId()).getLevel();
        if (level < def.requiredLevel()) return "§cNeeds level " + def.requiredLevel();
        if (def.isQuestLocked()) return "§cSealed — complete quest §e" + def.unlockQuest();
        return "§cLocked";
    }

    private static int indexOf(SkillState st, String skillId) {
        for (int i = 0; i < PaperSkillService.SLOT_COUNT; i++) {
            if (skillId.equals(st.slots[i])) return i;
        }
        return -1;
    }

    private static String driveSkillId(Player player, ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        var pdc = item.getItemMeta().getPersistentDataContainer();
        if (!pdc.has(PaperSkillService.KEY_DRIVE, PersistentDataType.BYTE)) return null;
        byte slot = pdc.get(PaperSkillService.KEY_DRIVE, PersistentDataType.BYTE);
        var plugin = com.aincrad.paper.AincradPaperPlugin.getInstance();
        if (plugin == null || plugin.getSkillService() == null) return null;
        SkillDef def = plugin.getSkillService().boundSkill(player, slot);
        return def == null ? null : def.id();
    }

    private static ItemStack pane() {
        return icon(Material.GRAY_STAINED_GLASS_PANE, "§7 ", List.of());
    }

    private static ItemStack icon(Material material, String name, List<Component> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(LEGACY.deserialize(name));
        if (!lore.isEmpty()) meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }
}
