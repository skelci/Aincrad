package com.aincrad.hud;

import com.aincrad.client.SkillHudState;
import com.aincrad.client.SkillKeys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Locale;

/**
 * Bottom-right drive readout: every bound ability, its key, and the cooldown the server
 * says is left. The centred SkillCooldownBar stays the button row; this is the text list.
 */
public class SkillCooldownList extends HudElement {
    private static final int LINE_HEIGHT = 12;
    private static final int MAX_ROWS = SkillHudState.SLOTS;
    private static final int WIDTH = 128;
    private static final int MARGIN_RIGHT = 6;
    private static final int MARGIN_BOTTOM = 16;
    private static final double LERP_FACTOR = 0.2;

    private final float[] displayedFractions = new float[MAX_ROWS];

    public SkillCooldownList() {
        super(MARGIN_RIGHT, MARGIN_BOTTOM, WIDTH, MAX_ROWS * LINE_HEIGHT);
        this.anchor = Anchor.BOTTOM_RIGHT;
    }

    @Override
    public void update() {
        for (int i = 0; i < MAX_ROWS; i++) {
            displayedFractions[i] = lerp(displayedFractions[i], SkillHudState.fraction(i), LERP_FACTOR);
        }
    }

    @Override
    public void render(GuiGraphicsExtractor extractor) {
        if (!visible || !SkillHudState.fresh()) return;
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return;
        Font font = client.font;
        int screenW = client.getWindow().getGuiScaledWidth();
        int screenH = client.getWindow().getGuiScaledHeight();
        int right = screenW - MARGIN_RIGHT;
        // The centred drive bar is 396px wide; on squeezed GUI scales its right edge would
        // reach this list, so lift the list above it instead of colliding.
        int clearance = screenW < 660 ? 150 : MARGIN_BOTTOM;
        int bottom = screenH - clearance;

        int row = 0;
        for (int i = 0; i < MAX_ROWS; i++) {
            if (!SkillHudState.bound(i)) continue;
            long remaining = SkillHudState.remainingMs(i);
            boolean cooling = remaining > 0;
            int top = bottom - (row + 1) * LINE_HEIGHT;

            String hotkey = SkillKeys.label(i);
            String time = cooling ? String.format(Locale.ROOT, "%.1fs", remaining / 1000.0) : "ready";
            int keyW = font.width(hotkey);
            String name = fit(font, SkillHudState.name(i), WIDTH - keyW - font.width(time) - 12);

            extractor.fill(right - WIDTH, top, right, top + LINE_HEIGHT, cooling ? 0xB3000000 : 0x80000000);
            extractor.text(font, hotkey, right - WIDTH + 3, top + 2,
                    cooling ? HudPalette.TEXT_PRIMARY : 0xFFAAAAAA, true);
            extractor.text(font, name, right - WIDTH + 3 + keyW + 4, top + 2,
                    cooling ? HudPalette.TEXT_SECONDARY : 0xFF888888);
            extractor.text(font, time, right - font.width(time) - 3, top + 2,
                    cooling ? HudPalette.DEBUFF_GLOW : HudPalette.BUFF_GLOW, true);

            if (cooling) {
                int barW = (int) ((WIDTH - 6) * Math.min(1f, displayedFractions[i]));
                extractor.fill(right - WIDTH + 3, top + LINE_HEIGHT - 2,
                        right - WIDTH + 3 + barW, top + LINE_HEIGHT, 0xCC00FF88);
            }
            row++;
        }
    }

    private static String fit(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty()) return "";
        if (maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        for (int n = text.length() - 1; n > 0; n--) {
            String cut = text.substring(0, n) + "..";
            if (font.width(cut) <= maxWidth) return cut;
        }
        return "..";
    }

    private static float lerp(float from, float to, double factor) { return (float)(from + (to - from) * factor); }
}
