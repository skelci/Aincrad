package com.aincrad.paper.accessories;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * Persists each player's accessory bag to data/Aincrad/accessories.yml, same lifecycle as
 * ProgressionPersistence (load on enable, autosave 5 min, save on GUI close/quit/disable).
 * Stacks are stored as Base64 of {@link ItemStack#serializeAsBytes()} (method verified on this
 * paper-api jar via javap), one string per accessory under
 * {@code players.<uuid>.equipped} / {@code players.<uuid>.bag}.
 */
public final class AccessoryPersistence {

    private AccessoryPersistence() {}

    private static File file() {
        return new File("data/Aincrad/accessories.yml");
    }

    public static void wire(JavaPlugin plugin) {
        load();
        plugin.getServer().getScheduler().runTaskTimer(plugin, AccessoryPersistence::saveAll, 6000L, 6000L);
        plugin.getServer().getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void onQuit(PlayerQuitEvent event) {
                Player p = event.getPlayer();
                if (AccessoryManager.knownIds().contains(p.getUniqueId())) saveOne(p.getUniqueId());
            }

            @EventHandler
            public void onDisable(PluginDisableEvent event) {
                if (event.getPlugin().equals(plugin)) saveAll();
            }
        }, plugin);
    }

    public static void saveAll() {
        try {
            YamlConfiguration y = new YamlConfiguration();
            for (UUID id : AccessoryManager.knownIds()) {
                String base = "players." + id + ".";
                List<String> eq = new ArrayList<>();
                for (ItemStack s : AccessoryManager.equippedSnapshot(id)) eq.add(encode(s));
                List<String> bag = new ArrayList<>();
                for (ItemStack s : AccessoryManager.stored(id)) bag.add(encode(s));
                y.set(base + "equipped", eq);
                y.set(base + "bag", bag);
            }
            File f = file();
            f.getParentFile().mkdirs();
            y.save(f);
        } catch (Exception ex) {
            System.err.println("Failed to save accessories.yml: " + ex.getMessage());
        }
    }

    public static void saveOne(UUID id) {
        saveAll();
    }

    public static void load() {
        File f = file();
        if (!f.exists()) return;
        try {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
            ConfigurationSection players = y.getConfigurationSection("players");
            if (players == null) return;
            for (String key : players.getKeys(false)) {
                UUID id;
                try {
                    id = UUID.fromString(key);
                } catch (IllegalArgumentException ex) {
                    continue;
                }
                List<ItemStack> equipped = decodeAll(players.getStringList(key + ".equipped"));
                List<ItemStack> bag = decodeAll(players.getStringList(key + ".bag"));
                AccessoryManager.loadBag(id, equipped, bag);
            }
        } catch (Exception ex) {
            System.err.println("Failed to load accessories.yml: " + ex.getMessage());
        }
    }

    private static String encode(ItemStack stack) {
        return Base64.getEncoder().encodeToString(stack.serializeAsBytes());
    }

    private static List<ItemStack> decodeAll(List<String> raw) {
        List<ItemStack> out = new ArrayList<>();
        for (String s : raw) {
            try {
                ItemStack stack = ItemStack.deserializeBytes(Base64.getDecoder().decode(s));
                if (stack != null && !stack.isEmpty()) out.add(stack);
            } catch (Exception ex) {
                System.err.println("[Aincrad] Skipped corrupt accessory entry: " + ex.getMessage());
            }
        }
        return out;
    }
}
