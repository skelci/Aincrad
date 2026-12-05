package com.aincrad.paper.progression;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

/** Separate stamina resource. It regenerates only while vanilla hunger is full. */
public final class StaminaService {

    private static final NamespacedKey KEY_STAMINA =
            new NamespacedKey("aincrad", "stamina");

    private StaminaService() {
    }

    public static double maxStamina(int level) {
        return 20.0 + ProgressionManager.statBonus(2.0, level);
    }

    /**
     * Stamina regen as a percentage of the pool per second, matching how mana regrows. Base 5%/s
     * is the rate the old 10%-per-2s tick delivered, just applied every second instead of in
     * chunks.
     */
    public static double regenPercentPerSecond(int level) {
        return 0.05 + 0.0005 * level;
    }

    public static double regenPerSecond(int level) {
        return Math.max(1.0, maxStamina(level) * regenPercentPerSecond(level));
    }

    /** Sprinting burns 3% of the pool per second, so ~33 s from full. */
    public static double sprintDrainPerSecond(int level) {
        return Math.max(1.0, maxStamina(level) * 0.03);
    }

    public static double current(Player player) {
        int level = ProgressionManager.getInstance()
                .getProgression(player.getUniqueId()).getLevel();
        double max = maxStamina(level);
        var pdc = player.getPersistentDataContainer();
        Double value = pdc.get(KEY_STAMINA, PersistentDataType.DOUBLE);
        if (value == null) {
            value = max;
            pdc.set(KEY_STAMINA, PersistentDataType.DOUBLE, value);
        }
        if (value < 0) value = 0.0;
        if (value > max) value = max;
        return value;
    }

    public static void setCurrent(Player player, double value) {
        int level = ProgressionManager.getInstance()
                .getProgression(player.getUniqueId()).getLevel();
        double max = maxStamina(level);
        value = Math.max(0, Math.min(value, max));
        player.getPersistentDataContainer().set(KEY_STAMINA, PersistentDataType.DOUBLE, value);
    }

    public static void ensure(Player player) {
        current(player);
    }

    /** Sprinting burns stamina; it regenerates every second when hunger is full. */
    public static void tick(Player player) {
        if (player.isDead()) return;
        int level = ProgressionManager.getInstance()
                .getProgression(player.getUniqueId()).getLevel();
        double value = current(player);
        if (player.isSprinting()) {
            setCurrent(player, value - sprintDrainPerSecond(level));
            return;
        }
        if (player.getFoodLevel() < 12) return;
        if (value >= maxStamina(level)) return;
        setCurrent(player, value + regenPerSecond(level));
    }
}
