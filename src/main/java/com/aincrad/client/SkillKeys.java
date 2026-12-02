package com.aincrad.client;

import com.aincrad.network.SkillCastPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

import java.util.Locale;

/**
 * One KeyMapping per drive slot (key.aincrad.skill.1..9) so every slot can be rebound on its
 * own in Controls > Aincrad. Keys are deliberately NOT de-duplicated: Minecraft lets the same
 * physical key sit on several mappings, and one press then fires several slots.
 */
public final class SkillKeys {

    private static final int[] DEFAULTS = {
            InputConstants.KEY_Z, InputConstants.KEY_X, InputConstants.KEY_C, InputConstants.KEY_V,
            InputConstants.KEY_G, InputConstants.KEY_H, InputConstants.KEY_J, InputConstants.KEY_K,
            InputConstants.KEY_L
    };
    private static final String[] NAMES = {"Z", "X", "C", "V", "G", "H", "J", "K", "L"};
    private static final KeyMapping[] KEYS = new KeyMapping[9];

    private SkillKeys() {
    }

    public static int count() {
        return DEFAULTS.length;
    }

    /** Live binding of slot i (what the player actually set in Controls), not the default key. */
    public static String label(int i) {
        KeyMapping key = (i >= 0 && i < KEYS.length) ? KEYS[i] : null;
        if (key == null) return "";
        if (key.isUnbound()) return "-";
        String saved = key.saveString();
        if (saved == null || saved.isBlank()) return NAMES[i];
        int dot = saved.lastIndexOf('.');
        String shortName = (dot >= 0 ? saved.substring(dot + 1) : saved).toUpperCase(Locale.ROOT);
        if (shortName.isEmpty() || shortName.startsWith("UNKN")) return NAMES[i];
        if (shortName.length() > 4) shortName = shortName.substring(0, 4);
        return shortName;
    }

    public static void register() {
        SkillCastPayload.register();
        KeyMapping.Category category = new KeyMapping.Category(
                Identifier.fromNamespaceAndPath("aincrad", "keybinds"));
        for (int i = 0; i < DEFAULTS.length; i++) {
            KEYS[i] = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                    "key.aincrad.skill." + (i + 1),
                    InputConstants.Type.KEYBOARD,
                    DEFAULTS[i],
                    category));
        }
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.getConnection() == null) {
                SkillHudState.clear();
                return;
            }
            for (int i = 0; i < KEYS.length; i++) {
                while (KEYS[i].consumeClick()) {
                    SkillCastPayload.send(i);
                }
            }
        });
    }
}
