package com.aincrad.paper.listener;

import com.aincrad.paper.AincradPaperPlugin;
import com.aincrad.paper.guild.Guild;
import com.aincrad.paper.guild.GuildManager;
import com.aincrad.paper.party.Party;
import com.aincrad.paper.party.PartyManager;
import com.aincrad.paper.progression.PlayerProgression;
import com.aincrad.paper.progression.ProgressionManager;
import com.aincrad.paper.items.ItemDefs;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffectType;

public class PlayerListener implements Listener {

    private final AincradPaperPlugin plugin;
    private static final double CRYSTAL_MP_COST = 5.0;
    private static final double FIRE_WARD_MP_PER_SEC = 5.0;
    private static final String FIRE_WARD_KEY = "aincrad_fire_ward";

    public PlayerListener(AincradPaperPlugin plugin) {
        this.plugin = plugin;
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickFireWard, 20L, 20L);
    }

    @EventHandler
    public void onSprintToggle(org.bukkit.event.player.PlayerToggleSprintEvent event) {
        if (!event.isSprinting()) return;
        org.bukkit.entity.Player p = event.getPlayer();
        if (com.aincrad.paper.progression.StaminaService.current(p) < 1.0) {
            event.setCancelled(true);
            p.sendActionBar(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                    .legacyAmpersand().deserialize("§cOut of stamina — walk a moment"));
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        event.getPlayer().sendMessage("§8§m-§c§m--------§8§m-§r §c§lAINCRAD§r §8§m-§c§m--------§8§m-");
        event.getPlayer().sendMessage("§7Floor 1 — Aincrad, the black iron castle.");
        event.getPlayer().sendMessage("§7Guild Hall: §fQuestgiver NPC §8+ §fskill shelf §8| §7Market Hall: §fMerchant NPC");
        event.getPlayer().sendMessage("§8§m---------------------------------");
        var player = event.getPlayer();
        ProgressionManager.getInstance().getProgression(player.getUniqueId());
        ProgressionManager.getInstance().syncActionBar(player);
        // Re-apply equipped accessory HP/speed modifiers (attack/def/MP are read live).
        com.aincrad.paper.accessories.AccessoryManager.applyStats(player);
        com.aincrad.paper.progression.StaminaService.ensure(player);
        com.aincrad.paper.items.ItemCommands.grantStarterKitIfNew(player);
        migrateTeleportCrystals(player);
        migrateFireCrystal(player);
        stripUnpurchasedCrystals(player);

        String note = plugin.getLastChangeNote();
        if (note != null && !note.isBlank()) {
            player.sendMessage("§6[Yua] §7Last update: §f" + note);
        }

        Guild guild = GuildManager.getInstance(plugin.getDataStore()).findGuildOf(player.getUniqueId());
        if (guild != null) {
            player.setPlayerListName("[" + guild.getTag() + "] " + player.getName());
        }

        Party party = PartyManager.getInstance().getPartyForPlayer(player.getUniqueId());
        if (party != null) {
            // The stored level is whenever they last joined; refresh it now that they are online.
            party.getMember(player.getUniqueId()).ifPresent(m -> m.setLevel(
                    ProgressionManager.getInstance().getProgression(player.getUniqueId()).getLevel()));
            player.sendMessage("§6[Party] §fYou are in a party (" + party.getMemberCount() + "/" + Party.MAX_MEMBERS + ")");
        }

        // Only relocate players who are NOT already on a floor (keeps logout position)
        String wn = player.getWorld().getName().toLowerCase();
        if (!com.aincrad.paper.AincradPaperPlugin.isFloorWorld(player.getWorld())
                && !wn.contains("floor_")) {
            sendToFloor1(player);
        }

        plugin.getServer().getScheduler().runTaskLater(plugin,
                () -> com.aincrad.paper.hud.SkillStateSync.send(player), 40L);
    }

    private void migrateTeleportCrystals(org.bukkit.entity.Player player) {
        for (ItemStack is : player.getInventory().getContents()) {
            if (is == null) continue;
            var def = ItemDefs.resolve(is);
            if (def != null && def.id().equals("teleport_crystal")
                    && is.getType() != Material.AMETHYST_SHARD) {
                is.setType(Material.AMETHYST_SHARD);
            }
        }
        ItemStack off = player.getInventory().getItemInOffHand();
        var def = ItemDefs.resolve(off);
        if (def != null && def.id().equals("teleport_crystal")
                && off.getType() != Material.AMETHYST_SHARD) {
            off.setType(Material.AMETHYST_SHARD);
        }
    }

    private void migrateFireCrystal(org.bukkit.entity.Player player) {
        for (ItemStack is : player.getInventory().getContents()) {
            refreshFireCrystalMeta(is);
        }
        refreshFireCrystalMeta(player.getInventory().getItemInOffHand());
    }

    private void refreshFireCrystalMeta(ItemStack is) {
        if (is == null || !is.hasItemMeta()) return;
        var def = ItemDefs.resolve(is);
        if (def == null || !def.id().equals("fire_crystal")) return;
        ItemStack fresh = ItemDefs.create("fire_crystal", 1);
        if (fresh == null || !fresh.hasItemMeta()) return;
        org.bukkit.inventory.meta.ItemMeta meta = is.getItemMeta();
        meta.displayName(fresh.getItemMeta().displayName());
        meta.lore(fresh.getItemMeta().lore());
        is.setItemMeta(meta);
    }

    private void stripUnpurchasedCrystals(org.bukkit.entity.Player player) {
        int removed = 0;
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack is = contents[i];
            if (is == null) continue;
            ItemDefs.Def def = ItemDefs.resolve(is);
            if (def != null && ItemDefs.isCrystal(def.id()) && !ItemDefs.isPurchased(is)) {
                removed += is.getAmount();
                player.getInventory().setItem(i, null);
            }
        }
        ItemStack off = player.getInventory().getItemInOffHand();
        ItemDefs.Def offDef = ItemDefs.resolve(off);
        if (offDef != null && ItemDefs.isCrystal(offDef.id()) && !ItemDefs.isPurchased(off)) {
            removed += off.getAmount();
            player.getInventory().setItemInOffHand(new ItemStack(Material.AIR));
        }
        if (removed > 0) {
            player.sendMessage("§cFree crystals removed; crystals must be bought from /shop.");
        }
    }

    @EventHandler
    public void onContainerOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof org.bukkit.entity.Player player)) return;
        Inventory inv = event.getInventory();
        org.bukkit.inventory.InventoryHolder holder = inv.getHolder();
        if (holder != null && holder.getClass().getName().startsWith("com.aincrad.")) return;
        int removed = 0;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack is = inv.getItem(i);
            if (is == null) continue;
            ItemDefs.Def def = ItemDefs.resolve(is);
            if (def != null && ItemDefs.isCrystal(def.id()) && !ItemDefs.isPurchased(is)) {
                removed += is.getAmount();
                inv.setItem(i, null);
            }
        }
        if (removed > 0) {
            player.sendMessage("§cFree crystals removed from container; crystals must be bought from /shop.");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCrystalPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof org.bukkit.entity.Player player)) return;
        ItemStack is = event.getItem().getItemStack();
        ItemDefs.Def def = ItemDefs.resolve(is);
        if (def != null && ItemDefs.isCrystal(def.id()) && !ItemDefs.isPurchased(is)) {
            event.setCancelled(true);
            event.getItem().remove();
            player.sendMessage("§cFree crystals removed; crystals must be bought from /shop.");
        }
    }


    private boolean hasCrystalInHotbar(org.bukkit.entity.Player player, String id) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack is = player.getInventory().getItem(slot);
            var def = ItemDefs.resolve(is);
            if (def != null && def.id().equals(id) && ItemDefs.isPurchased(is)) return true;
        }
        return false;
    }

    private boolean spendProtection(org.bukkit.entity.Player player, String label) {
        if (!com.aincrad.paper.skills.PaperSkillService.spendMana(player, CRYSTAL_MP_COST)) {
            player.sendMessage("§cNot enough MP (" + (int) CRYSTAL_MP_COST + " needed) for " + label + " protection.");
            return false;
        }
        player.sendMessage("§b-" + (int) CRYSTAL_MP_COST + " MP §7(" + label + " protection).");
        return true;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPoisonDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof org.bukkit.entity.Player player)) return;
        if (!hasCrystalInHotbar(player, "poison_crystal")) return;
        if (event.getCause() == EntityDamageEvent.DamageCause.POISON) {
            if (spendProtection(player, "poison")) event.setCancelled(true);
        } else if (event.getCause() == EntityDamageEvent.DamageCause.STARVATION) {
            if (spendProtection(player, "hunger")) event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFireDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof org.bukkit.entity.Player player)) return;
        if (!hasCrystalInHotbar(player, "fire_crystal")) return;
        var cause = event.getCause();
        if (cause == EntityDamageEvent.DamageCause.FIRE
                || cause == EntityDamageEvent.DamageCause.FIRE_TICK
                || cause == EntityDamageEvent.DamageCause.LAVA
                || cause == EntityDamageEvent.DamageCause.HOT_FLOOR
                || cause == EntityDamageEvent.DamageCause.CAMPFIRE) {
            if (fireWardActive(player)) event.setDamage(event.getDamage() * 0.5);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = org.bukkit.event.EventPriority.NORMAL)
    public void onFireballDamageBoost(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof org.bukkit.entity.Arrow arrow)) return;
        if (!arrow.hasMetadata("aincrad_fireball")) return;
        if (!(arrow.getShooter() instanceof org.bukkit.entity.Player shooter)) return;
        if (!hasCrystalInHotbar(shooter, "fire_crystal")) return;
        event.setDamage(event.getDamage() * 1.5);
    }

    private void tickFireWard() {
        long now = System.currentTimeMillis();
        for (org.bukkit.entity.Player player : plugin.getServer().getOnlinePlayers()) {
            if (!hasCrystalInHotbar(player, "fire_crystal")) continue;
            boolean warded = fireWardActive(player);
            if (player.getFireTicks() <= 0) {
                if (warded) player.removeMetadata(FIRE_WARD_KEY, plugin);
                continue;
            }
            if (com.aincrad.paper.skills.PaperSkillService.spendMana(player, FIRE_WARD_MP_PER_SEC)) {
                player.setMetadata(FIRE_WARD_KEY,
                        new org.bukkit.metadata.FixedMetadataValue(plugin, now + 1500));
            } else if (warded) {
                player.removeMetadata(FIRE_WARD_KEY, plugin);
                player.sendMessage("§cFire crystal out of MP — fire ward down!");
            }
        }
    }

    private boolean fireWardActive(org.bukkit.entity.Player player) {
        long now = System.currentTimeMillis();
        for (org.bukkit.metadata.MetadataValue m : player.getMetadata(FIRE_WARD_KEY)) {
            if (m.value() instanceof Long t && t > now) return true;
        }
        return false;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPotionEffect(EntityPotionEffectEvent event) {
        if (!(event.getEntity() instanceof org.bukkit.entity.Player player)) return;
        var effect = event.getNewEffect();
        if (effect == null || !hasCrystalInHotbar(player, "poison_crystal")) return;
        if (effect.getType() == PotionEffectType.POISON) {
            if (spendProtection(player, "poison")) event.setCancelled(true);
        } else if (effect.getType() == PotionEffectType.HUNGER) {
            if (spendProtection(player, "hunger")) event.setCancelled(true);
        }
    }

    private void sendToFloor1(org.bukkit.entity.Player player) {
        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            var world = org.bukkit.Bukkit.getWorlds().stream()
                .filter(com.aincrad.paper.AincradPaperPlugin::isFloor1)
                .findFirst().orElse(null);
            if (world == null) {
                player.sendMessage("§dDescending to Floor 1...");
                org.bukkit.Bukkit.dispatchCommand(org.bukkit.Bukkit.getConsoleSender(),
                        "execute in aincrad:floor_1 run tp " + player.getName()
                                + " 0 66 40");
                org.bukkit.Bukkit.getScheduler().runTaskLater(plugin,
                        () -> plugin.setupFloor1(), 80L);
                org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    var f1 = org.bukkit.Bukkit.getWorlds().stream()
                        .filter(com.aincrad.paper.AincradPaperPlugin::isFloor1)
                        .findFirst().orElse(null);
                    if (f1 != null && player.isOnline()) {
                        player.teleport(f1.getSpawnLocation());
                    }
                }, 200L);
                return;
            }
            player.teleport(world.getSpawnLocation());
        }, 20L);
    }

    @EventHandler
    public void onPlayerRespawn(org.bukkit.event.player.PlayerRespawnEvent event) {
        com.aincrad.paper.progression.ProgressionManager.getInstance()
                .syncActionBar(event.getPlayer());
    }

    /**
     * Passive healing is the per-second percentage tick, so vanilla's saturation heal is cancelled
     * — otherwise a fed player heals twice and the %/s shown in /stats is a lie. Regeneration
     * potions (REGEN), eating and spell heals are untouched.
     */
    @EventHandler(ignoreCancelled = true)
    public void onSaturationHeal(org.bukkit.event.entity.EntityRegainHealthEvent event) {
        if (!(event.getEntity() instanceof org.bukkit.entity.Player)) return;
        if (event.getRegainReason()
                == org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason.SATIATED) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        var player = event.getPlayer();
        var service = plugin.getSkillService();
        if (service != null) service.saveAll();
        com.aincrad.paper.skills.PaperSkillService.forget(player.getUniqueId());
        com.aincrad.paper.progression.ProgressionPersistence.saveAll();
        com.aincrad.paper.quest.QuestManager.getInstance().saveAll();
        plugin.saveEconomy();
        // Save guild data
        GuildManager.getInstance(plugin.getDataStore()).saveAll();
        // Clear player list name
        player.setPlayerListName(player.getName());
    }
}
