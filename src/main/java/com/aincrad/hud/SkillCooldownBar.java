package com.aincrad.hud;

import com.aincrad.client.SkillHudState;
import com.aincrad.client.SkillKeys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Locale;

public class SkillCooldownBar extends HudElement {
    private static final int SLOT_SIZE = 40;
    private static final int SLOT_SPACING = 4;
    private static final int NUM_SLOTS = SkillHudState.SLOTS;
    private static final int LABEL_HEIGHT = 10;
    private static final int HOTBAR_CLEARANCE = 92;
    private static final double LERP_FACTOR = 0.12;

    private final float[] displayedFractions = new float[NUM_SLOTS];

    public SkillCooldownBar() {
        super(-(NUM_SLOTS * (SLOT_SIZE + SLOT_SPACING)) / 2, HOTBAR_CLEARANCE,
              NUM_SLOTS * (SLOT_SIZE + SLOT_SPACING), SLOT_SIZE + LABEL_HEIGHT);
        this.anchor = Anchor.BOTTOM_CENTER;
        // SkillCooldownList (bottom right) is now the drive readout; this duplicate stays
        // registered but off, so it can be toggled back without re-wiring anything.
        this.visible = false;
    }

    @Override
    public void update() {
        for (int i = 0; i < NUM_SLOTS; i++) {
            displayedFractions[i] = lerp(displayedFractions[i], SkillHudState.fraction(i), LERP_FACTOR);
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
            boolean bound = SkillHudState.bound(i);

            extractor.fill(slotX, baseY, slotX + SLOT_SIZE, baseY + SLOT_SIZE, 0xCC000000);

            String hotkey = SkillKeys.label(i);
            if (!hotkey.isEmpty()) {
                extractor.text(font, hotkey, slotX + SLOT_SIZE - font.width(hotkey) - 2, baseY + 2,
                        bound ? HudPalette.TEXT_PRIMARY : 0x55FFFFFF, true);
            }

            if (!bound) {
                extractor.outline(slotX, baseY, slotX + SLOT_SIZE - 1, baseY + SLOT_SIZE - 1, 0x33FFFFFF);
                extractor.centeredText(font, "-", slotX + SLOT_SIZE / 2, baseY + SLOT_SIZE / 2 - 4, 0x55FFFFFF);
                continue;
            }

            int iconColor;
            int iconColor2;
            switch (i) {
                case 0 -> { iconColor = 0xFF4488FF; iconColor2 = 0xFF88CCFF; }
                case 1 -> { iconColor = 0xFF44DD88; iconColor2 = 0xFF88FFCC; }
                case 2 -> { iconColor = 0xFFDDDD44; iconColor2 = 0xFFFFDD88; }
                case 3 -> { iconColor = 0xFFFF4444; iconColor2 = 0xFFFF8888; }
                case 4 -> { iconColor = 0xFF8888FF; iconColor2 = 0xFFAAAADD; }
                case 5 -> { iconColor = 0xFFFF8844; iconColor2 = 0xFFFFAA66; }
                case 6 -> { iconColor = 0xFF44FF44; iconColor2 = 0xFF88FF88; }
                case 7 -> { iconColor = 0xFFAA66FF; iconColor2 = 0xFFCC88FF; }
                default -> { iconColor = 0xFFFFD700; iconColor2 = 0xFFFFF0A0; }
            }
            extractor.fillGradient(slotX + 4, baseY + 4, slotX + SLOT_SIZE - 4, baseY + SLOT_SIZE - 4, iconColor, iconColor2);

            float frac = displayedFractions[i];
            long remaining = SkillHudState.remainingMs(i);
            if (frac > 0.001f && remaining > 0) {
                int overlayH = (int) (SLOT_SIZE * Math.min(1f, frac));
                extractor.fill(slotX, baseY + SLOT_SIZE - overlayH, slotX + SLOT_SIZE, baseY + SLOT_SIZE, 0xAA000000);
                if (remaining > 2000) {
                    String secs = String.format(Locale.ROOT, "%.1fs", remaining / 1000.0);
                    extractor.centeredText(font, secs, slotX + SLOT_SIZE / 2, baseY + SLOT_SIZE / 2 - 4,
                            HudPalette.TEXT_PRIMARY);
                }
            } else {
                extractor.outline(slotX, baseY, slotX + SLOT_SIZE - 1, baseY + SLOT_SIZE - 1, HudPalette.BUFF_GLOW);
            }

            String label = fit(font, SkillHudState.name(i), SLOT_SIZE + SLOT_SPACING - 2);
            extractor.centeredText(font, label, slotX + SLOT_SIZE / 2, baseY + SLOT_SIZE + 1,
                    HudPalette.TEXT_SECONDARY);
        }
    }

    private static String fit(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty()) return "";
        if (font.width(text) <= maxWidth) return text;
        for (int n = text.length() - 1; n > 0; n--) {
            String cut = text.substring(0, n) + "..";
            if (font.width(cut) <= maxWidth) return cut;
        }
        return "..";
    }

    private static float lerp(float from, float to, double factor) { return (float)(from + (to - from) * factor); }
}
