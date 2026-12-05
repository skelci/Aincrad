package com.aincrad.client;

import java.util.Locale;

/**
 * The Aincrad defence total the server computed (level + worn gear + accessories), mirrored on the
 * client. Only ever written from aincrad:defense — the client never derives it from the vanilla
 * armour attribute, which is a different number.
 *
 * Freshness works like {@link SkillHudState}: the server pushes once a second, so a value older
 * than FRESH_MS means we are off the Aincrad server (or the plugin stopped) and the vanilla armour
 * row must come back instead of a frozen readout.
 */
public final class DefenseState {

    private static final long FRESH_MS = 15_000L;
    /** The armour slot is re-reported every rendered frame, so this only rides over hitches. */
    private static final long SLOT_SEEN_MS = 250L;
    /** Hud.LINE_HEIGHT — the row vanilla stacks above the heart row. */
    private static final int LINE_HEIGHT = 10;

    private static volatile double defense = 0.0;
    private static volatile long lastUpdateMs = 0L;

    /** Vanilla's own armour-row origin, captured by HudArmorMixin on the frames it renders. */
    private static volatile int armourTextX = 0;
    private static volatile int armourTextY = 0;
    private static volatile long armourSlotSeenAtMs = 0L;

    private DefenseState() {
    }

    public static void apply(double value) {
        defense = Math.max(0.0, value);
        lastUpdateMs = System.currentTimeMillis();
    }

    public static void clear() {
        defense = 0.0;
        lastUpdateMs = 0L;
        armourSlotSeenAtMs = 0L;
    }

    /** True while the Aincrad server has told us something recently. */
    public static boolean fresh() {
        return lastUpdateMs > 0L && System.currentTimeMillis() - lastUpdateMs < FRESH_MS;
    }

    /**
     * Records the slot vanilla is about to draw its armour pips in. {@code top} is the heart row's
     * top and {@code left} the row's left edge as vanilla computed them, so the readout cannot
     * drift if that geometry ever moves.
     */
    public static void markArmourSlot(int left, int top) {
        armourTextX = left;
        armourTextY = top - LINE_HEIGHT;
        armourSlotSeenAtMs = System.currentTimeMillis();
    }

    /**
     * True while vanilla is actually rendering the health/armour row. False in creative and in the
     * F1 overlay (where the whole row is skipped) and before the mixin has ever run, which is
     * exactly when the readout has no slot to sit in.
     */
    public static boolean armourSlotVisible() {
        return armourSlotSeenAtMs > 0L && System.currentTimeMillis() - armourSlotSeenAtMs < SLOT_SEEN_MS;
    }

    public static int armourTextX() { return armourTextX; }
    public static int armourTextY() { return armourTextY; }

    public static double value() {
        return defense;
    }

    /** Whole numbers print as integers ("24"), fractional defence keeps one decimal ("24.5"). */
    public static String display() {
        double v = Math.max(0.0, defense);
        long rounded = Math.round(v);
        if (Math.abs(v - rounded) < 0.05) return Long.toString(rounded);
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
