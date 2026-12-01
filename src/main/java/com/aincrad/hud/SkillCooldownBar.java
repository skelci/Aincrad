package com.aincrad.hud;

import com.aincrad.client.SkillKeys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public class SkillCooldownBar extends HudElement {
    private static final int SLOT_SIZE = 40;
    private static final int SLOT_SPACING = 4;
    private static final int NUM_SLOTS = SkillKeys.count();
    private static final int LABEL_HEIGHT = 10;
    private static final int HOTBAR_CLEARANCE = 92;
    private static final double LERP_FACTOR = 0.12;

    private final float[] displayedCooldowns;
    private final float[] cooldowns;
    private final float[] cooldownTotals;
    private final String[] skillNames;

    public SkillCooldownBar() {
        super(-(NUM_SLOTS * (SLOT_SIZE + SLOT_SPACING)) / 2, HOTBAR_CLEARANCE,
              NUM_SLOTS * (SLOT_SIZE + SLOT_SPACING), SLOT_SIZE + LABEL_HEIGHT);
        this.anchor = Anchor.BOTTOM_CENTER;
        this.displayedCooldowns = new float[NUM_SLOTS];
        this.cooldowns = new float[NUM_SLOTS];
        this.cooldownTotals = new float[NUM_SLOTS];
        this.skillNames = new String[]{"Sword", "Heal", "Dash", "Fire", "Guard",
                "Buff", "Debuff", "Swap", "Ultimate"};
        for (int i = 0; i < NUM_SLOTS; i++) cooldownTotals[i] = 20.0f;
    }

    @Override
    public void update() {
        for (int i = 0; i < NUM_SLOTS; i++) {
            displayedCooldowns[i] = lerp(displayedCooldowns[i], cooldowns[i], LERP_FACTOR);
            if (cooldowns[i] > 0) cooldowns[i] = Math.max(0, cooldowns[i] - 0.05f);
        }
    }

    @Override
    public void render(GuiGraphicsExtractor extractor) {
        if (!visible) return;
        Minecraft client = Minecraft.getInstance();
        Font font = client.font;
        int startX = resolveX(client.getWindow().getGuiScaledWidth());
        int baseY = resolveY(client.getWindow().getGuiScaledHeight());

        for (int i = 0; i < NUM_SLOTS; i++) {
            int slotX = startX + i * (SLOT_SIZE + SLOT_SPACING);
            int slotY = baseY;

            extractor.fill(slotX, slotY, slotX + SLOT_SIZE, slotY + SLOT_SIZE, 0xCC000000);
            extractor.outline(slotX, slotY, slotX + SLOT_SIZE - 1, slotY + SLOT_SIZE - 1, 0x44FFFFFF);

            int iconColor;
            int iconColor2;
            switch (i) {
                case 0 -> { iconColor = 0xFF4488FF; iconColor2 = 0xFF88CCFF; } // Sword
                case 1 -> { iconColor = 0xFF44DD88; iconColor2 = 0xFF88FFCC; } // Heal
                case 2 -> { iconColor = 0xFFDDDD44; iconColor2 = 0xFFFFDD88; } // Dash
                case 3 -> { iconColor = 0xFFFF4444; iconColor2 = 0xFFFF8888; } // Fire
                case 4 -> { iconColor = 0xFF8888FF; iconColor2 = 0xFFAAAADD; } // Guard
                case 5 -> { iconColor = 0xFFFF8844; iconColor2 = 0xFFFFAA66; } // Buff
                case 6 -> { iconColor = 0xFF44FF44; iconColor2 = 0xFF88FF88; } // Debuff
                case 7 -> { iconColor = 0xFFAA66FF; iconColor2 = 0xFFCC88FF; } // Swap
                default -> { iconColor = 0xFFFFD700; iconColor2 = 0xFFFFF0A0; } // Ultimate
            }
            extractor.fillGradient(slotX + 4, slotY + 4, slotX + SLOT_SIZE - 4, slotY + SLOT_SIZE - 4, iconColor, iconColor2);

            String hotkey = SkillKeys.label(i);
            if (!hotkey.isEmpty()) {
                extractor.text(font, hotkey, slotX + SLOT_SIZE - font.width(hotkey) - 2, slotY + 2,
                        HudPalette.TEXT_PRIMARY, true);
            }

            float cd = displayedCooldowns[i];
            if (cd > 0) {
                float frac = cd / Math.max(0.001f, cooldownTotals[i]);
                int overlayH = (int) (SLOT_SIZE * Math.min(1f, frac));
                extractor.fill(slotX, slotY + SLOT_SIZE - overlayH, slotX + SLOT_SIZE, slotY + SLOT_SIZE, 0xAA000000);
                if (cd > 2) {
                    String secs = String.format("%.1fs", cd);
                    extractor.text(font, secs, slotX + SLOT_SIZE / 2 - font.width(secs) / 2,
                            slotY + SLOT_SIZE / 2 - 4, HudPalette.TEXT_PRIMARY, true);
                }
            } else {
                extractor.outline(slotX, slotY, slotX + SLOT_SIZE - 1, slotY + SLOT_SIZE - 1, HudPalette.BUFF_GLOW);
            }

            String label = skillNames[i];
            extractor.text(font, label, slotX + SLOT_SIZE / 2 - font.width(label) / 2,
                    slotY + SLOT_SIZE + 1, HudPalette.TEXT_SECONDARY);
        }
    }

    public void setCooldown(int slot, float remaining, float total) {
        if (slot < 0 || slot >= NUM_SLOTS) return;
        cooldowns[slot] = remaining;
        cooldownTotals[slot] = Math.max(0.001f, total);
    }

    public void clearCooldowns() {
        for (int i = 0; i < NUM_SLOTS; i++) cooldowns[i] = 0;
    }

    private static float lerp(float from, float to, double factor) { return (float)(from + (to - from) * factor); }
}
