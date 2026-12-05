package com.aincrad.paper.progression;

import com.aincrad.paper.AincradPaperPlugin;
import com.aincrad.paper.items.ItemDefs;
import com.aincrad.paper.listener.ItemMechanicListener;
import com.aincrad.paper.skills.PaperSkillService;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Chest GUI for /stats: every real player stat with an icon, its total and a per-source
 * breakdown in the lore. Pure display — all numbers come from the same code paths gameplay
 * uses ({@link ProgressionManager#vitalityHealthBonus}, {@link ItemMechanicListener#equipmentDefense},
 * {@link PaperSkillService#manaFromLevel}, {@link PassiveSkills#hpRegenPerSecond}, ...); nothing
 * is mutated and no effect is applied to "measure" anything.
 *
 * Regen stats are shown as %/sec (per-second value ÷ the pool max, 2 decimals) with the
 * absolute per-second value in brackets.
 *
 * Not shown because the code does not model them: attack speed, crit chance. Guild skills
 * (GuildSkill) define regen/damage effects but no gameplay code consumes them, so they have
 * no number to attribute.
 */
public final class StatsGui implements InventoryHolder {

    private static final int SIZE = 27;
    /** Row 1: the nine combat/resource stats. */
    private static final int[] STAT_SLOTS = {0, 1, 2, 3, 4, 5, 6, 7, 8};
    /** Row 2: level/XP and point info (attributes live in row 1 lore). */
    private static final int LEVEL_SLOT = 13;
    private static final int POINTS_SLOT = 22;

    private final Player player;
    private final Inventory inventory;

    private StatsGui(Player player) {
        this.player = player;
        this.inventory = Bukkit.createInventory(this, SIZE, Component.text("Stats"));
    }

    public static void open(Player player) {
        StatsGui gui = new StatsGui(player);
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
        int lvl = prog.getLevel();
        Double maxHp = ProgressionManager.currentMaxHealth(player);
        inventory.clear();
        ItemStack pane = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < SIZE; i++) inventory.setItem(i, pane);

        inventory.setItem(STAT_SLOTS[0], maxHealthItem(prog, lvl, maxHp));
        inventory.setItem(STAT_SLOTS[1], defenseItem(lvl));
        inventory.setItem(STAT_SLOTS[2], attackItem(prog, lvl));
        inventory.setItem(STAT_SLOTS[3], moveSpeedItem(prog, lvl));
        inventory.setItem(STAT_SLOTS[4], maxManaItem(prog, lvl));
        inventory.setItem(STAT_SLOTS[5], maxStaminaItem(lvl));
        inventory.setItem(STAT_SLOTS[6], hpRegenItem(lvl, maxHp));
        inventory.setItem(STAT_SLOTS[7], mpRegenItem(lvl));
        inventory.setItem(STAT_SLOTS[8], staminaRegenItem(lvl));

        inventory.setItem(LEVEL_SLOT, levelItem(prog));
        inventory.setItem(POINTS_SLOT, pointsItem(prog));
    }

    // ── stat items ──────────────────────────────────────────────────

    private ItemStack maxHealthItem(PlayerProgression prog, int lvl, Double maxHp) {
        List<Component> lore = new ArrayList<>();
        double lvlBonus = ProgressionManager.bonusHealth(lvl);
        int vitPts = prog.allocated(PlayerProgression.Stat.VITALITY);
        double vitPct = ProgressionManager.vitalityHealthPercent(vitPts);
        double accBonus = com.aincrad.paper.accessories.AccessoryManager
                .healthBonus(player.getUniqueId());
        if (maxHp != null) {
            // Anything the modifier math above does not explain is other plugins/vanilla
            // equipment bonuses — labelled honestly instead of silently dropped.
            double beforeMultiplier = vitPct > 0 ? maxHp / (1.0 + vitPct) : maxHp;
            double other = beforeMultiplier - 20.0 - lvlBonus - accBonus;
            // Berzi: everything that sums first, then the multipliers, then the arithmetic.
            lore.add(line("§7Base: §f20.0"));
            if (Math.abs(other) > 0.001) {
                lore.add(line("§7External (other plugins/equipment): §f"
                        + (other >= 0 ? "+" : "") + f(other, 1)));
            }
            lore.add(line("§7Level " + lvl + ": §f+" + f(lvlBonus, 1)));
            lore.add(line("§7Accessories: §f+" + f(accBonus, 1)));
            lore.add(line("§9Sum: §f" + f(beforeMultiplier, 1)));
            lore.add(line("§7Attributes (VIT " + vitPts + "): §f+" + f(100.0 * vitPct, 0)
                    + "% §8(multiplies the sum)"));
            lore.add(line("§a(" + f(20.0, 1)
                    + (Math.abs(other) > 0.001 ? " + " + f(other, 1) : "")
                    + " + " + f(lvlBonus, 1) + " + " + f(accBonus, 1)
                    + ") §d×" + f(1.0 + vitPct, 2) + " §a= §f" + f(maxHp, 1) + " HP"));
            lore.add(line("§7Current: §f" + f(player.getHealth(), 1) + " §7HP"));
        } else {
            lore.add(line("§7Health attribute unavailable on this build."));
        }
        return icon(new ItemStack(Material.GOLDEN_APPLE),
                Component.text("§cMax Health: §f" + (maxHp == null ? "n/a" : f(maxHp, 1))), lore);
    }

    private ItemStack defenseItem(int lvl) {
        double levelDef = ProgressionManager.levelDefense(lvl);
        double equip = ItemMechanicListener.equipmentDefense(player);
        double acc = com.aincrad.paper.accessories.AccessoryManager
                .defenseBonus(player.getUniqueId());
        double factor = ItemMechanicListener.activeDefenseBuffFactor(player);
        List<Component> lore = new ArrayList<>();
        lore.add(line("§7Level " + lvl + ": §f+" + f(levelDef, 1)));
        lore.add(line("§7Equipment: §f+" + f(equip, 1)));
        lore.add(line("§7Accessories: §f+" + f(acc, 1)));
        lore.add(line("§9Sum: §f" + f(levelDef + equip + acc, 1)));
        lore.add(line("§a" + f(levelDef, 1) + " + " + f(equip, 1) + " + " + f(acc, 1)
                + " = §f" + f(levelDef + equip + acc, 1)));
        if (factor < 1.0) {
            // Not a defense multiplier: the stance scales incoming damage, so it is stated as
            // what it does instead of being folded into the defense number.
            lore.add(line("§bGuardian stance active: §f-"
                    + f((1.0 - factor) * 100.0, 0) + "% §7damage taken §8("
                    + stanceSecondsLeft() + "s left)"));
        }
        lore.add(line("§8Damage taken is scaled by total defense vs your level baseline"));
        return icon(new ItemStack(Material.IRON_CHESTPLATE),
                Component.text("§9Defense: §f" + f(levelDef + equip + acc, 1)), lore);
    }

    private ItemStack attackItem(PlayerProgression prog, int lvl) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        ItemDefs.Def weapon = ItemDefs.resolve(hand);
        boolean hasWeapon = weapon != null && weapon.damage() > 0;
        double base = hasWeapon ? weapon.damage() : 1.0;
        int str = prog.allocated(PlayerProgression.Stat.STRENGTH);
        double pct = ItemMechanicListener.attackPowerPercent(lvl, str);
        double accPct = com.aincrad.paper.accessories.AccessoryManager
                .attackPercent(player.getUniqueId());
        double stance = ItemMechanicListener.activeAttackBuff(player);
        double mult = (100.0 + pct + accPct) / 100.0 * stance;
        List<Component> lore = new ArrayList<>();
        if (hasWeapon) {
            lore.add(line("§7Equipment (" + weapon.name() + "): §f+" + f(weapon.damage(), 1)
                    + " §7base damage"));
        } else {
            lore.add(line("§7Weapon: §fnone §8(vanilla hand damage, shown as 1.0)"));
        }
        lore.add(line("§7Level: §f+" + f(ProgressionManager.strengthOf(lvl), 0) + "% damage"));
        lore.add(line("§7Attributes (STR " + str + "): §f+" + f(2.0 * str, 0) + "% damage"));
        lore.add(line("§7Accessories: §f+" + f(accPct, 1) + "% damage"));
        if (stance > 1.0) {
            lore.add(line("§bFighter stance active: §f+" + f((stance - 1.0) * 100.0, 0)
                    + "% §8(" + stanceSecondsLeft() + "s left)"));
        }
        lore.add(line("§6Total multiplier: §f×" + f(mult, 2)));
        lore.add(line("§a" + f(base, 1) + " §d×" + f(mult, 2) + " §a= §f" + f(base * mult, 1)
                + " §7damage per hit"));
        lore.add(line("§8Skill multipliers apply on top when a skill lands the hit"));
        return icon(new ItemStack(Material.DIAMOND_SWORD),
                Component.text("§eAttack: §f" + f(base * mult, 1) + " §7dmg"), lore);
    }

    private ItemStack moveSpeedItem(PlayerProgression prog, int lvl) {
        List<Component> lore = new ArrayList<>();
        Attribute speed = PassiveSkills.speedAttribute();
        AttributeInstance inst = speed == null ? null : player.getAttribute(speed);
        if (inst == null) {
            lore.add(line("§7Movement speed attribute unavailable on this build."));
            return icon(new ItemStack(Material.SUGAR),
                    Component.text("§dMove Speed: §fn/a"), lore);
        }
        double base = inst.getBaseValue();
        double total = inst.getValue();
        int agi = prog.allocated(PlayerProgression.Stat.AGILITY);
        double passivePct = PassiveSkills.speedBonus(lvl) / base * 100.0;
        double agiPct = PassiveSkills.agilitySpeedBonus(agi) / base * 100.0;
        double accPct = com.aincrad.paper.accessories.AccessoryManager
                .speedBonus(player.getUniqueId()) / base * 100.0;
        lore.add(line("§7Base: §f" + f(base, 4) + " §a(100%)"));
        lore.add(line("§7Passives (Level " + lvl + "): §f+" + f(passivePct, 1) + "%"));
        lore.add(line("§7Attributes (AGI " + agi + "): §f+" + f(agiPct, 1) + "%"));
        lore.add(line("§7Accessories: §f+" + f(accPct, 1) + "%"));
        lore.add(line("§a(100 + " + f(passivePct, 1) + " + " + f(agiPct, 1) + " + "
                + f(accPct, 1) + ")% = §f" + f(total / base * 100.0, 1) + "% §8("
                + f(total, 4) + ")"));
        return icon(new ItemStack(Material.SUGAR),
                Component.text("§dMove Speed: §f" + f(total / base * 100.0, 0) + "%"), lore);
    }

    private ItemStack maxManaItem(PlayerProgression prog, int lvl) {
        int spi = prog.allocated(PlayerProgression.Stat.SPIRIT);
        double fromLevel = PaperSkillService.manaFromLevel(lvl);
        double mult = PaperSkillService.spiritManaMultiplier(spi);
        double acc = com.aincrad.paper.accessories.AccessoryManager
                .manaBonus(player.getUniqueId());
        double max = PaperSkillService.maxMana(player);
        List<Component> lore = new ArrayList<>();
        lore.add(line("§7Base: §f100"));
        lore.add(line("§7Level " + lvl + ": §f+" + f(fromLevel - 100.0, 1)));
        lore.add(line("§7Accessories: §f+" + f(acc, 0)));
        lore.add(line("§7Sum: §f" + f(fromLevel + acc, 0)));
        lore.add(line("§7Attributes (SPIRIT " + spi + "): §f+" + f(100.0 * (mult - 1.0), 0)
                + "% §8(multiplies the sum)"));
        lore.add(line("§a(100 + " + f(fromLevel - 100.0, 1) + " + " + f(acc, 0)
                + ") §d×" + f(mult, 2) + " §a= §f" + f(max, 0) + " MP"));
        lore.add(line("§7Current: §f" + f(PaperSkillService.mana(player), 0) + " MP"));
        return icon(new ItemStack(Material.LAPIS_LAZULI),
                Component.text("§bMax MP: §f" + f(max, 0)), lore);
    }

    private ItemStack maxStaminaItem(int lvl) {
        double fromLevel = ProgressionManager.statBonus(2.0, lvl);
        double max = StaminaService.maxStamina(lvl);
        List<Component> lore = new ArrayList<>();
        lore.add(line("§7Base: §f20.0"));
        lore.add(line("§7Level " + lvl + ": §f+" + f(fromLevel, 1)));
        lore.add(line("§eTotal: §f" + f(max, 1)));
        lore.add(line("§7Current: §f" + f(StaminaService.current(player), 1) + " ST"));
        lore.add(line("§8Sprinting drains " + f(StaminaService.sprintDrainPerSecond(lvl), 1)
                + " per second"));
        return icon(new ItemStack(Material.BREAD),
                Component.text("§eMax Stamina: §f" + f(max, 1)), lore);
    }

    private ItemStack hpRegenItem(int lvl, Double maxHp) {
        double pct = PassiveSkills.hpRegenPercentPerSecond(lvl);
        List<Component> lore = new ArrayList<>();
        lore.add(line("§7Passives (Level " + lvl + "): §f+" + f(pct * 100.0, 2)
                + "% §7of max HP per second"));
        if (maxHp != null && maxHp > 0) {
            double eff = PassiveSkills.hpRegenPerSecond(lvl, maxHp);
            lore.add(line("§aEffective: §f" + f(eff, 2) + " HP/s §8= "
                    + f(eff / maxHp * 100.0, 2) + "%/s of max HP"));
            lore.add(line("§8Ticks every second while alive"));
            return icon(new ItemStack(Material.GLISTERING_MELON_SLICE),
                    Component.text("§dHP Regen: §f" + f(eff / maxHp * 100.0, 2) + "%/s §8["
                            + f(eff, 2) + "/s]"), lore);
        }
        lore.add(line("§7Max HP unavailable — absolute rate unknown."));
        return icon(new ItemStack(Material.GLISTERING_MELON_SLICE),
                Component.text("§dHP Regen: §f" + f(pct * 100.0, 2) + "%/s"), lore);
    }

    private ItemStack mpRegenItem(int lvl) {
        double rate = PassiveSkills.mpRegenPerSecond(lvl);
        double abs = rate * PaperSkillService.maxMana(player);
        List<Component> lore = new ArrayList<>();
        lore.add(line("§7Passives (Level " + lvl + "): §f+" + f(rate * 100.0, 2)
                + "% §7of max MP per s"));
        lore.add(line("§7Spirit grows the pool, so the absolute rate scales with it"));
        lore.add(line("§bEffective: §f" + f(abs, 2) + " MP/s"));
        return icon(new ItemStack(Material.DRAGON_BREATH),
                Component.text("§bMP Regen: §f" + f(rate * 100.0, 2) + "%/s §8["
                        + f(abs, 2) + "/s]"), lore);
    }

    private ItemStack staminaRegenItem(int lvl) {
        double perSec = StaminaService.regenPerSecond(lvl);
        double max = StaminaService.maxStamina(lvl);
        double pct = StaminaService.regenPercentPerSecond(lvl);
        List<Component> lore = new ArrayList<>();
        lore.add(line("§7Passives (Level " + lvl + "): §f+" + f(pct * 100.0, 2)
                + "% §7of max ST per second"));
        lore.add(line("§eEffective: §f" + f(perSec, 2) + "/s §8= "
                + f(perSec / max * 100.0, 2) + "%/s of max ST"));
        lore.add(line("§8Only while not sprinting and hunger is full"));
        return icon(new ItemStack(Material.GOLDEN_CARROT),
                Component.text("§eST Regen: §f" + f(perSec / max * 100.0, 2) + "%/s §8["
                        + f(perSec, 2) + "/s]"), lore);
    }

    private ItemStack levelItem(PlayerProgression prog) {
        List<Component> lore = new ArrayList<>();
        lore.add(line("§7Total XP: §a" + (long) prog.getXp()));
        if (prog.isMaxLevel()) {
            lore.add(line("§dMax level reached."));
        } else {
            double cur = ProgressionManager.xpForLevel(prog.getLevel());
            double next = ProgressionManager.xpForLevel(prog.getLevel() + 1);
            double pct = Math.max(0, Math.min(100, (prog.getXp() - cur) / (next - cur) * 100));
            lore.add(line("§7Next level in §e" + (long) (next - prog.getXp())
                    + " §7XP (§a" + (int) pct + "%§7 of the way)"));
        }
        lore.add(line("§7NG+ cycles: §f" + prog.getNgPlusCount()));
        return icon(new ItemStack(Material.EXPERIENCE_BOTTLE),
                Component.text("§6Level " + prog.getLevel()), lore);
    }

    private ItemStack pointsItem(PlayerProgression prog) {
        List<Component> lore = new ArrayList<>();
        lore.add(line("§b" + prog.getStatPoints() + " §7stat points §8→ /attributes"));
        lore.add(line("§b" + prog.getSkillPoints() + " §7skill points §8→ /skills"));
        lore.add(line("§7Earn §f" + PlayerProgression.STAT_POINTS_PER_LEVEL + " §7stat and §f"
                + PlayerProgression.SKILL_POINTS_PER_LEVEL + " §7skill points per level up."));
        return icon(new ItemStack(Material.NETHER_STAR),
                Component.text("§eUnspent Points"), lore);
    }

    // ── console text summary (same numbers, nothing lost from old /stats) ──

    /** Text version of the panel for the console, mirroring the old /stats dump. */
    public static List<String> consoleSummary(Player p) {
        PlayerProgression prog =
                ProgressionManager.getInstance().getProgression(p.getUniqueId());
        int lvl = prog.getLevel();
        Double maxHp = ProgressionManager.currentMaxHealth(p);
        List<String> out = new ArrayList<>();
        out.add("§6§lStats for " + p.getName() + " §7(Lv " + lvl + ")");
        out.add("§cHP: §f" + f(p.getHealth(), 1) + " / "
                + (maxHp == null ? "n/a" : f(maxHp, 1)));
        double levelDef = ProgressionManager.levelDefense(lvl);
        double equip = ItemMechanicListener.equipmentDefense(p);
        double accDef = com.aincrad.paper.accessories.AccessoryManager.defenseBonus(p.getUniqueId());
        out.add("§9Defense: §f" + f(levelDef + equip + accDef, 1) + " §7(level " + f(levelDef, 1)
                + " + equipment " + f(equip, 1) + " + accessories " + f(accDef, 1) + ")");
        int str = prog.allocated(PlayerProgression.Stat.STRENGTH);
        out.add("§aStrength: §f" + ProgressionManager.strengthOf(lvl)
                + " §7(+2 each from " + str + " allocated STR)");
        out.add("§bMP: §f" + f(PaperSkillService.mana(p), 0) + " / "
                + f(PaperSkillService.maxMana(p), 0));
        out.add("§eST: §f" + f(StaminaService.current(p), 0) + " / "
                + f(StaminaService.maxStamina(lvl), 0));
        out.add("§7Unspent: §f" + prog.getStatPoints() + " §7stat points, §f"
                + prog.getSkillPoints() + " §7skill points");
        out.add("§7Allocated: §cSTR " + prog.allocated(PlayerProgression.Stat.STRENGTH)
                + " §aVIT " + prog.allocated(PlayerProgression.Stat.VITALITY)
                + " §eAGI " + prog.allocated(PlayerProgression.Stat.AGILITY)
                + " §9SPIR " + prog.allocated(PlayerProgression.Stat.SPIRIT));
        if (maxHp != null && maxHp > 0) {
            double eff = PassiveSkills.hpRegenPerSecond(lvl, maxHp);
            out.add("§dHP regen: §f" + f(eff, 2) + "/s §7(§f"
                    + f(eff / maxHp * 100.0, 2) + "%/s§7)");
        }
        double mpRate = PassiveSkills.mpRegenPerSecond(lvl);
        double mpAbs = mpRate * PaperSkillService.maxMana(p);
        out.add("§bMP regen: §f" + f(mpRate * 100.0, 2) + "%/s §7(§f" + f(mpAbs, 2)
                + "/s§7)");
        double stSec = StaminaService.regenPerSecond(lvl);
        out.add("§eST regen: §f" + f(stSec / StaminaService.maxStamina(lvl) * 100.0, 2)
                + "%/s §7(§f" + f(stSec, 2) + "/s§7, full hunger only)");
        Attribute speed = PassiveSkills.speedAttribute();
        AttributeInstance inst = speed == null ? null : p.getAttribute(speed);
        if (inst != null && inst.getBaseValue() > 0) {
            out.add("§dMove speed: §f" + f(inst.getValue() / inst.getBaseValue() * 100.0, 0)
                    + "% §7of base");
        }
        if (prog.isMaxLevel()) {
            out.add("§dMax level reached.");
        } else {
            double cur = ProgressionManager.xpForLevel(lvl);
            double next = ProgressionManager.xpForLevel(lvl + 1);
            int pct = (int) Math.max(0, Math.min(100,
                    (prog.getXp() - cur) / (next - cur) * 100));
            out.add("§7Next level in §e" + (long) (next - prog.getXp())
                    + " §7XP (§a" + pct + "%§7 of the way)");
        }
        return out;
    }

    // ── small helpers ───────────────────────────────────────────────

    private long stanceSecondsLeft() {
        double[] s = ItemMechanicListener.STANCES.get(player.getUniqueId());
        if (s == null) return 0L;
        return Math.max(0L, ((long) s[2] - System.currentTimeMillis()) / 1000L);
    }

    private static String f(double v, int decimals) {
        return String.format(Locale.ROOT, "%." + decimals + "f", v);
    }

    private static Component line(String text) {
        return Component.text(text);
    }

    private static ItemStack icon(ItemStack base, Component name, List<Component> lore) {
        ItemMeta meta = base.getItemMeta();
        meta.displayName(name);
        meta.lore(lore);
        base.setItemMeta(meta);
        return base;
    }

    /** Read-only GUI: every interaction inside the panel is cancelled. */
    private static final class G implements Listener {

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            if (event.getInventory().getHolder(false) instanceof StatsGui) {
                event.setCancelled(true);
            }
        }

        @EventHandler
        public void onDrag(InventoryDragEvent event) {
            if (event.getInventory().getHolder(false) instanceof StatsGui) {
                event.setCancelled(true);
            }
        }
    }
}
