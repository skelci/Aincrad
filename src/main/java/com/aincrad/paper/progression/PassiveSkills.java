package com.aincrad.paper.progression;

import com.aincrad.paper.AincradPaperPlugin;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;

import java.util.UUID;

/** Always-on passive perks: HP regen, MP regen, movement speed. */
public final class PassiveSkills {

    private static final UUID SPEED_MOD_ID =
            UUID.fromString("0a1ac000-0000-4000-8000-000000000002");

    private PassiveSkills() {
    }

    /**
     * HP regen as a percentage of max health per second, same shape as mana regen: the rate grows
     * with the pool instead of being a flat number. 0.5% + 0.01%/level reproduces the old feel at
     * low levels (the previous floor was 1% of max health per 2 s).
     */
    public static double hpRegenPercentPerSecond(int level) {
        return 0.005 + 0.0001 * level;
    }

    /** Absolute HP per second for the current pool. */
    public static double hpRegenPerSecond(int level, double maxHealth) {
        return maxHealth * hpRegenPercentPerSecond(level);
    }

    public static double mpRegenPerSecond(int level) {
        return 0.012 + level * 0.0002;
    }

    public static double speedBonus(int level) {
        return level * 0.0005;
    }

    /** Agility's share of the speed modifier — the literal {@link #syncSpeed} adds. */
    public static double agilitySpeedBonus(int agility) {
        return 0.0006 * agility;
    }

    /** The movement-speed attribute on this build, or null when unavailable. */
    public static Attribute speedAttribute() {
        for (String key : new String[]{"movement_speed", "generic.movement_speed", "speed"}) {
            Attribute a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(key));
            if (a != null) return a;
        }
        return null;
    }

    public static void start(AincradPaperPlugin plugin) {
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : plugin.getServer().getOnlinePlayers()) {
                if (p.isDead()) continue;
                Double max = ProgressionManager.currentMaxHealth(p);
                if (max == null) continue;
                int level = ProgressionManager.getInstance()
                        .getProgression(p.getUniqueId()).getLevel();
                syncSpeed(p);
                StaminaService.tick(p);
                if (p.getHealth() < max) {
                    double next = p.getHealth() + hpRegenPerSecond(level, max);
                    p.setHealth(Math.min(max, next));
                }
            }
        }, 20L, 20L);
    }

    public static void syncSpeed(Player player) {
        Attribute speed = speedAttribute();
        if (speed == null) return;
        AttributeInstance inst = player.getAttribute(speed);
        if (inst == null) return;
        for (AttributeModifier m : inst.getModifiers()) {
            if (SPEED_MOD_ID.equals(m.getUniqueId())) inst.removeModifier(m);
        }
        int level = ProgressionManager.getInstance()
                .getProgression(player.getUniqueId()).getLevel();
        double bonus = speedBonus(level);
        int agi = ProgressionManager.getInstance()
                .allocated(player.getUniqueId(), PlayerProgression.Stat.AGILITY);
        bonus += agilitySpeedBonus(agi);
        if (bonus > 0) {
            inst.addModifier(new AttributeModifier(SPEED_MOD_ID, "aincrad:speed", bonus,
                    AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
        }
    }
}
