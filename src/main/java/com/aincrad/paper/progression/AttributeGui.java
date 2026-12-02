package com.aincrad.paper.progression;

import com.aincrad.paper.AincradPaperPlugin;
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
import java.util.Locale;

/** Chest GUI for sinking stat points into the permanent {@link PlayerProgression.Stat} allocation. */
public final class AttributeGui implements InventoryHolder {

    private static final int SIZE = 27;
    private static final int INFO_SLOT = 22;
    private static final int[] STAT_SLOTS = {10, 12, 14, 16};
    private static final int SHIFT_AMOUNT = 5;

    private final Player player;
    private final Inventory inventory;

    private AttributeGui(Player player) {
        this.player = player;
        this.inventory = Bukkit.createInventory(this, SIZE, Component.text("Attributes"));
    }

    public static void open(Player player) {
        AttributeGui gui = new AttributeGui(player);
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
        PlayerProgression prog =
                ProgressionManager.getInstance().getProgression(player.getUniqueId());
        inventory.clear();
        ItemStack pane = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < SIZE; i++) inventory.setItem(i, pane);

        PlayerProgression.Stat[] stats = PlayerProgression.Stat.values();
        for (int i = 0; i < stats.length && i < STAT_SLOTS.length; i++) {
            PlayerProgression.Stat stat = stats[i];
            int value = prog.allocated(stat);
            int level = prog.getLevel();
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("§7Allocated: §f" + value + " §8/ "
                    + PlayerProgression.MAX_ALLOCATED_PER_STAT));
            lore.add(Component.text("§7Per point: §f" + perPoint(stat, level)));
            lore.add(Component.text("§7Current bonus: §f" + bonus(stat, level, value)));
            lore.add(Component.text("§7Unspent points: §b" + prog.getStatPoints()));
            lore.add(Component.text("§6Cost: §f1 point per click"));
            if (value >= PlayerProgression.MAX_ALLOCATED_PER_STAT) {
                lore.add(Component.text("§cThis stat is maxed."));
            } else {
                lore.add(Component.text("§eClick §7+1 §8| §eShift-click §7+5"));
            }
            inventory.setItem(STAT_SLOTS[i], icon(new ItemStack(iconOf(stat)),
                    Component.text(colorOf(stat) + labelOf(stat)), lore));
        }

        inventory.setItem(INFO_SLOT, icon(new ItemStack(Material.NETHER_STAR),
                Component.text("§eYour stat points: §b" + prog.getStatPoints()),
                List.of(Component.text("§7Earn §f" + PlayerProgression.STAT_POINTS_PER_LEVEL
                        + " §7points every level up."),
                        Component.text("§7Allocation is permanent — there is no respec yet."),
                        Component.text("§7From chat instead: §f/aincrad stat <str|vit|agi|spi>"))));
    }

    private void spend(PlayerProgression.Stat stat, int amount) {
        PlayerProgression prog =
                ProgressionManager.getInstance().getProgression(player.getUniqueId());
        if (prog.allocated(stat) >= PlayerProgression.MAX_ALLOCATED_PER_STAT) {
            player.sendMessage("§c" + labelOf(stat) + " is already at the §f"
                    + PlayerProgression.MAX_ALLOCATED_PER_STAT + " §cpoint cap.");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            return;
        }
        if (prog.getStatPoints() <= 0) {
            player.sendMessage("§cNo unspent stat points — level up to earn §f"
                    + PlayerProgression.STAT_POINTS_PER_LEVEL + " §cmore.");
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            return;
        }
        String error = ProgressionManager.getInstance().allocate(player.getUniqueId(), stat,
                Math.min(amount, prog.getStatPoints()));
        if (error != null) {
            player.sendMessage("§c" + error);
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            render();
            return;
        }
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
        ProgressionPersistence.saveAll();
        render();
    }

    private static Material iconOf(PlayerProgression.Stat stat) {
        return switch (stat) {
            case STRENGTH -> Material.IRON_SWORD;
            case VITALITY -> Material.GOLDEN_APPLE;
            case AGILITY -> Material.FEATHER;
            case SPIRIT -> Material.EXPERIENCE_BOTTLE;
        };
    }

    private static String colorOf(PlayerProgression.Stat stat) {
        return switch (stat) {
            case STRENGTH -> "§c";
            case VITALITY -> "§a";
            case AGILITY -> "§e";
            case SPIRIT -> "§9";
        };
    }

    private static String labelOf(PlayerProgression.Stat stat) {
        return switch (stat) {
            case STRENGTH -> "Strength";
            case VITALITY -> "Vitality";
            case AGILITY -> "Agility";
            case SPIRIT -> "Spirit";
        };
    }

    // Mirrors the literals at the four consumption sites (ItemMechanicListener damage,
    // ProgressionManager.syncStats, PassiveSkills.syncSpeed, PaperSkillService.maxMana);
    // none of them publish an accessor, so the numbers are restated here for the lore.
    private static String perPoint(PlayerProgression.Stat stat, int level) {
        return switch (stat) {
            case STRENGTH -> "+2% weapon damage";
            case VITALITY -> "+" + num(0.6 * ProgressionManager.threatScale(level)) + " max HP";
            case AGILITY -> "+0.6% move speed";
            case SPIRIT -> "+4% max MP";
        };
    }

    private static String bonus(PlayerProgression.Stat stat, int level, int points) {
        if (points <= 0) return "none yet";
        return switch (stat) {
            case STRENGTH -> "+" + num(2.0 * points) + "% weapon damage";
            case VITALITY -> "+"
                    + num(0.6 * ProgressionManager.threatScale(level) * points) + " max HP";
            case AGILITY -> "+" + num(0.6 * points) + "% move speed";
            case SPIRIT -> "+" + num(4.0 * points) + "% max MP";
        };
    }

    private static String num(double v) {
        return String.format(Locale.ROOT, v == Math.rint(v) ? "%.0f" : "%.1f", v);
    }

    private static ItemStack icon(ItemStack base, Component name, List<Component> lore) {
        ItemMeta meta = base.getItemMeta();
        meta.displayName(name);
        meta.lore(lore);
        base.setItemMeta(meta);
        return base;
    }

    private static final class G implements Listener {

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            if (!(event.getInventory().getHolder(false) instanceof AttributeGui gui)) return;
            event.setCancelled(true);
            if (event.getClickedInventory() != gui.inventory) return;
            PlayerProgression.Stat stat = statForSlot(event.getSlot());
            if (stat != null) gui.spend(stat, event.isShiftClick() ? SHIFT_AMOUNT : 1);
        }

        @EventHandler
        public void onDrag(org.bukkit.event.inventory.InventoryDragEvent event) {
            if (event.getInventory().getHolder(false) instanceof AttributeGui) {
                event.setCancelled(true);
            }
        }

        private static PlayerProgression.Stat statForSlot(int slot) {
            PlayerProgression.Stat[] stats = PlayerProgression.Stat.values();
            for (int i = 0; i < STAT_SLOTS.length && i < stats.length; i++) {
                if (STAT_SLOTS[i] == slot) return stats[i];
            }
            return null;
        }
    }
}
