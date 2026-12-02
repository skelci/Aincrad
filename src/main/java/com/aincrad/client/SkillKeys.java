package com.aincrad.client;

import com.aincrad.network.SkillCastPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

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

    public static String label(int i) {
        return (i >= 0 && i < NAMES.length) ? NAMES[i] : "";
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
            if (client.player == null || client.getConnection() == null) return;
            for (int i = 0; i < KEYS.length; i++) {
                while (KEYS[i].consumeClick()) {
                    SkillCastPayload.send(i);
                }
            }
        });
    }
}
