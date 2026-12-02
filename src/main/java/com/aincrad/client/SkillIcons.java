package com.aincrad.client;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Turns the Material name the server sends (e.g. "GLISTERING_MELON_SLICE") into the client item
 * used as the HUD icon. Bukkit Material names are the item registry path uppercased, so the id is
 * "minecraft:" + lowercase. Cached; an unknown or illegal name yields EMPTY, never an exception,
 * so the HUD falls back to its letter plate instead of crashing.
 */
public final class SkillIcons {

    private static final Item AIR = lookup("air");
    private static final Map<String, ItemStack> CACHE = new ConcurrentHashMap<>();

    private SkillIcons() {
    }

    public static ItemStack resolve(String materialName) {
        if (materialName == null) return ItemStack.EMPTY;
        String key = materialName.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty() || key.length() > 64) return ItemStack.EMPTY;
        ItemStack hit = CACHE.get(key);
        if (hit != null) return hit;
        ItemStack built = build(key);
        CACHE.put(key, built);
        return built;
    }

    private static ItemStack build(String key) {
        Item item = lookup(key);
        if (item == null || item == AIR) return ItemStack.EMPTY;
        try {
            ItemStack stack = new ItemStack(item);
            return stack.isEmpty() ? ItemStack.EMPTY : stack;
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static Item lookup(String key) {
        try {
            return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(key));
        } catch (Throwable ignored) {
            return null;
        }
    }
}
