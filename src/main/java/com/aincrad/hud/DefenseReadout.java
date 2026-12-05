package com.aincrad.hud;

import com.aincrad.client.DefenseState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The number that replaces the vanilla armour pips: the server-side Aincrad defence total, printed
 * exactly where the armour row used to be.
 *
 * Placement is vanilla's own armour geometry rather than a guess at it. HudArmorMixin hands the
 * row's origin to {@link DefenseState} on every frame vanilla draws that row; verified against
 * 26.3's Hud, the pips go to {@code x = guiWidth / 2 - 91} (the left edge of the heart row) at
 * {@code y = (guiHeight - 39) - (heartRows - 1) * rowSpacing - 10}, which for the single heart row
 * this mod always draws is {@code guiHeight - 49} — one Hud.LINE_HEIGHT above the hearts, clearing
 * them by a pixel. The constructor keeps that same slot so HudManager's hit-testing agrees.
 *
 * Plain shadowed text, no plate: the slot is 9px tall and a coloured box would read as a second
 * status bar. It is shown whenever the server data is fresh and drawn dim at 0 — a readout that
 * pops in and out would jump the HUD and would hide the one state (no defence) the player most
 * needs to see. Off an Aincrad server {@link DefenseState} goes stale, this element stops drawing
 * and HudArmorMixin gives the vanilla pips back, so the two never overlap and never both vanish.
 *
 * Nothing here is near the bottom-right drive list (SkillCooldownList owns the right margin) or the
 * hearts (they start 1px below this row).
 */
public class DefenseReadout extends HudElement {

    /** Vanilla: hearts start at guiWidth / 2 - 91. */
    private static final int ARMOUR_LEFT = 91;
    /** Vanilla: the bottom heart row's top sits 39px above the bottom of the screen. */
    private static final int HEALTH_ROW_TOP = 39;
    /** Vanilla: the armour row sits one 10px LINE_HEIGHT above the heart row. */
    private static final int ROW_GAP = 10;
    /** 49px above the bottom of the screen = guiHeight - 49, where the pips used to be. */
    private static final int ARMOUR_ROW_TOP_FROM_BOTTOM = HEALTH_ROW_TOP + ROW_GAP;
    private static final int ROW_HEIGHT = 10;
    /** Bounds for hit-testing only; the text itself is left-aligned from the same origin. */
    private static final int WIDTH = 64;

    private static final String LABEL = "DEF ";
    private static final int COLOUR_ARMED = HudPalette.TEXT_PRIMARY;
    private static final int COLOUR_EMPTY = HudPalette.withAlpha(HudPalette.TEXT_TERTIARY, 150);

    public DefenseReadout() {
        // resolveY() for a BOTTOM anchor is screenH - y - height, so y = 49 - 10 lands the top of
        // this row at guiHeight - 49: the exact slot Hud.extractArmor uses for one heart row.
        super(-ARMOUR_LEFT, ARMOUR_ROW_TOP_FROM_BOTTOM - ROW_HEIGHT, WIDTH, ROW_HEIGHT);
        this.anchor = Anchor.BOTTOM_CENTER;
    }

    @Override
    public void update() {
    }

    @Override
    public void render(GuiGraphicsExtractor extractor) {
        // Both halves of the swap are gated on the same facts: the server has told us a defence
        // total, and vanilla is actually rendering the row we take over. No slot -> no number,
        // which also means a failed mixin application hides the readout instead of drawing it on
        // top of the pips.
        if (!visible || !DefenseState.fresh() || !DefenseState.armourSlotVisible()) return;
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.font == null) return;
        Font font = client.font;

        int textX = DefenseState.armourTextX();
        int textY = DefenseState.armourTextY();
        int colour = DefenseState.value() > 0.0 ? COLOUR_ARMED : COLOUR_EMPTY;

        extractor.text(font, LABEL + DefenseState.display(), textX, textY, colour, true);
    }
}
