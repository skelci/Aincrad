package com.aincrad.mixin;

import com.aincrad.client.DefenseState;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hides the vanilla armour pips while the Aincrad HUD owns that slot, so
 * {@link com.aincrad.hud.DefenseReadout} can print the real defence total there.
 *
 * Target verified against 26.3: {@code private static void Hud.extractArmor(GuiGraphicsExtractor,
 * Player, int top, int heartRows, int rowSpacing, int left)} — static, so the handler is static too.
 * Cancelling at HEAD is what the sibling {@link HudHealthMixin} does for hearts, and it is cheaper
 * than HudElementRegistry.removeElement(VanillaHudElements.ARMOR_BAR), which would strip the row on
 * vanilla servers too where we have no data to show.
 *
 * If another mod also cancels this row nothing fights: a cancellable HEAD inject only has to not
 * un-cancel, both mods end up hiding it, and our number is drawn by a separate HUD element that
 * never runs through extractArmor — so it does not depend on who won the cancel. If some other mod
 * instead REPLACEs the armour element and draws its own pips on top, both it and our number can be
 * visible; that is a layout collision in the other mod, not a crash.
 */
@Mixin(Hud.class)
public class HudArmorMixin {

    @Inject(method = "extractArmor", at = @At("HEAD"), cancellable = true)
    private static void aincrad$hideArmourRow(GuiGraphicsExtractor extractor,
                                              Player player,
                                              int top,
                                              int heartRows,
                                              int rowSpacing,
                                              int left,
                                              CallbackInfo ci) {
        // Record the slot first: it is vanilla's own geometry, and the readout draws in it.
        DefenseState.markArmourSlot(left, top);
        if (DefenseState.fresh()) ci.cancel();
    }
}
