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

    public static double regenPerTwoSeconds(int level) {
        return Math.max(2.0, maxStamina(level) * 0.10);
    }

    /** Effective stamina regen per second (what the stats GUI shows as %/s). */
    public static double regenPerSecond(int level) {
        return regenPerTwoSeconds(level) / 2.0;
    }

    /** Sprinting burns 6% of the pool every two seconds, so ~33 s from full. */
    public static double sprintDrainPerTwoSeconds(int level) {
        return Math.max(1.5, maxStamina(level) * 0.06);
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

    /** Sprinting burns stamina; it only regenerates when hunger is full. */
    public static void tick(Player player) {
        if (player.isDead()) return;
        int level = ProgressionManager.getInstance()
                .getProgression(player.getUniqueId()).getLevel();
        double max = maxStamina(level);
        double value = current(player);
        if (player.isSprinting()) {
            setCurrent(player, value - sprintDrainPerTwoSeconds(level));
            return;
        }
        if (player.getFoodLevel() < 12) return;
        if (value >= max) return;
        setCurrent(player, value + regenPerTwoSeconds(level));
    }
}
