package com.aincrad.client;

import com.aincrad.network.SkillStatePayload;

import java.util.List;

/**
 * Server-authoritative drive state, mirrored on the client. Cooldowns are stored as a local
 * deadline so the countdown stays correct between pushes instead of being decremented per frame.
 */
public final class SkillHudState {

    public static final int SLOTS = SkillKeys.count();
    private static final long FRESH_MS = 15_000L;

    private static final boolean[] BOUND = new boolean[SLOTS];
    private static final String[] NAMES = new String[SLOTS];
    private static final String[] ICONS = new String[SLOTS];
    private static final long[] READY_AT = new long[SLOTS];
    private static final long[] TOTAL_MS = new long[SLOTS];
    private static volatile long lastUpdateMs = 0L;

    private SkillHudState() {
    }

    public static void apply(SkillStatePayload payload) {
        long now = System.currentTimeMillis();
        List<SkillStatePayload.Slot> slots = payload == null ? List.of() : payload.slots();
        for (int i = 0; i < SLOTS; i++) {
            SkillStatePayload.Slot s = (slots == null || i >= slots.size()) ? null : slots.get(i);
            if (s == null || !s.bound()) {
                BOUND[i] = false;
                NAMES[i] = "";
                ICONS[i] = "";
                READY_AT[i] = 0L;
                TOTAL_MS[i] = 0L;
                continue;
            }
            BOUND[i] = true;
            NAMES[i] = s.name() == null ? "" : s.name();
            ICONS[i] = s.icon() == null ? "" : s.icon();
            TOTAL_MS[i] = Math.max(0L, Math.min(SkillStatePayload.MAX_MS, s.totalMs()));
            READY_AT[i] = now + Math.max(0L, Math.min(SkillStatePayload.MAX_MS, s.remainingMs()));
        }
        lastUpdateMs = now;
    }

    public static void clear() {
        lastUpdateMs = 0L;
        for (int i = 0; i < SLOTS; i++) {
            BOUND[i] = false;
            NAMES[i] = "";
            ICONS[i] = "";
            READY_AT[i] = 0L;
            TOTAL_MS[i] = 0L;
        }
    }

    public static boolean fresh() {
        return lastUpdateMs > 0L && System.currentTimeMillis() - lastUpdateMs < FRESH_MS;
    }

    public static boolean bound(int slot) {
        return fresh() && slot >= 0 && slot < SLOTS && BOUND[slot];
    }

    public static String name(int slot) {
        return (slot >= 0 && slot < SLOTS && BOUND[slot]) ? NAMES[slot] : "";
    }

    /** Bukkit Material name of the bound ability's icon, "" when unknown. */
    public static String icon(int slot) {
        return (slot >= 0 && slot < SLOTS && BOUND[slot]) ? ICONS[slot] : "";
    }

    public static long remainingMs(int slot) {
        return (slot >= 0 && slot < SLOTS && BOUND[slot])
                ? Math.max(0L, READY_AT[slot] - System.currentTimeMillis()) : 0L;
    }

    public static long totalMs(int slot) {
        return (slot >= 0 && slot < SLOTS) ? TOTAL_MS[slot] : 0L;
    }

    public static float fraction(int slot) {
        long total = totalMs(slot);
        if (total <= 0) return 0f;
        return (float) Math.min(1.0, (double) remainingMs(slot) / (double) total);
    }
}
