package com.aincrad.hud;

import com.aincrad.client.SkillHudState;
import com.aincrad.client.SkillIcons;
import com.aincrad.client.SkillKeys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;

/**
 * Bottom-right drive list: one compact row per bound ability — item icon, live key, name, and the
 * cooldown the server says is left (recomputed from the server deadline every frame, never faked).
 * No outlines or divider lines: rows are separated by a plain gap only.
 */
public class SkillCooldownList extends HudElement {

    private static final int ROW_H = 16;
    private static final int ROW_GAP = 2;
    private static final int ICON = 16;
    private static final int WIDTH = 118;
    private static final int MARGIN_RIGHT = 4;
    private static final int MARGIN_BOTTOM = 4;
    private static final int MAX_ROWS = SkillHudState.SLOTS;

    private static final int PLATE = 0x99000000;
    private static final int ICON_PLATE = 0xFF1E2A38;
    private static final int COOLDOWN_BAR = 0x66FF5555;

    public SkillCooldownList() {
        super(MARGIN_RIGHT, MARGIN_BOTTOM, WIDTH, MAX_ROWS * (ROW_H + ROW_GAP) - ROW_GAP);
        this.anchor = Anchor.BOTTOM_RIGHT;
    }

    @Override
    public void update() {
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
        int x0 = right - WIDTH;
        int bottom = screenH - MARGIN_BOTTOM;

        // The minimap owns the top-right corner, so never grow the list into it.
        int topLimit = Math.max(MARGIN_BOTTOM, Minimap.reservedBottom() + 2);
        int maxRows = Math.max(1, (bottom - topLimit + ROW_GAP) / (ROW_H + ROW_GAP));

        int row = 0;
        for (int i = 0; i < MAX_ROWS && row < maxRows; i++) {
            if (!SkillHudState.bound(i)) continue;
            long remaining = SkillHudState.remainingMs(i);
            boolean cooling = remaining > 0;
            int rowBottom = bottom - row * (ROW_H + ROW_GAP);
            int top = rowBottom - ROW_H;

            extractor.fill(x0, top, x0 + WIDTH, rowBottom, PLATE);
            drawIcon(extractor, font, i, x0 + 2, top);

            int keyX = x0 + ICON + 6;
            String hotkey = SkillKeys.label(i);
            extractor.text(font, hotkey, keyX, top + 4,
                    cooling ? HudPalette.TEXT_TERTIARY : HudPalette.TEXT_PRIMARY, true);

            String time = cooling ? format(remaining) : "ready";
            int timeX = right - 3 - font.width(time);
            int nameX = keyX + font.width(hotkey) + 5;
            String name = fit(font, SkillHudState.name(i), timeX - 3 - nameX);
            extractor.text(font, name, nameX, top + 4,
                    cooling ? HudPalette.TEXT_SECONDARY : HudPalette.TEXT_PRIMARY, true);
            extractor.text(font, time, timeX, top + 4,
                    cooling ? HudPalette.DEBUFF_GLOW : HudPalette.BUFF_GLOW, true);

            if (cooling) {
                float frac = SkillHudState.fraction(i);
                int barW = (int) ((WIDTH - 4) * Math.min(1f, Math.max(0f, frac)));
                extractor.fill(x0 + 2, rowBottom - 2, x0 + 2 + barW, rowBottom, COOLDOWN_BAR);
            }
            row++;
        }
    }

    /** Real item icon when the server's Material name resolves, otherwise a letter plate. */
    private static void drawIcon(GuiGraphicsExtractor extractor, Font font, int slot, int x, int top) {
        ItemStack icon = SkillIcons.resolve(SkillHudState.icon(slot));
        if (icon.isEmpty()) {
            extractor.fill(x, top, x + ICON, top + ROW_H, ICON_PLATE);
            String name = SkillHudState.name(slot);
            String letter = name.isBlank() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT);
            extractor.centeredText(font, letter, x + ICON / 2, top + 3, HudPalette.TEXT_PRIMARY);
            return;
        }
        extractor.item(icon, x, top);
    }

    private static String format(long remainingMs) {
        double secs = remainingMs / 1000.0;
        return secs >= 10.0 ? String.format(Locale.ROOT, "%.0fs", secs)
                : String.format(Locale.ROOT, "%.1fs", secs);
    }

    private static String fit(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        for (int n = text.length() - 1; n > 0; n--) {
            String cut = text.substring(0, n) + "..";
            if (font.width(cut) <= maxWidth) return cut;
        }
        return "..";
    }
}
