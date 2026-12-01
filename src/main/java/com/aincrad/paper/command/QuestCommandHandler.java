package com.aincrad.paper.command;

import com.aincrad.paper.economy.Col;
import com.aincrad.paper.economy.EconomyManager;
import com.aincrad.paper.progression.ProgressionManager;

import com.aincrad.paper.AincradPaperPlugin;
import com.aincrad.paper.quest.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Handles all /aincrad quest subcommands.
 */
public class QuestCommandHandler {

    private final AincradPaperPlugin plugin;

    public QuestCommandHandler(AincradPaperPlugin plugin) {
        this.plugin = plugin;
    }

    public void handle(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("§6[Quest] §fUsage: /aincrad quest <list|accept|turnin|abandon|progress|spot>");
            return;
        }
        QuestManager qm = QuestManager.getInstance();
        switch (args[1].toLowerCase()) {
            case "list" -> handleList(sender, qm);
            case "accept" -> handleAccept(sender, args, qm);
            case "turnin" -> handleTurnIn(sender, args, qm);
            case "abandon" -> handleAbandon(sender, args, qm);

            case "progress" -> handleProgress(sender, args, qm);
            case "spot" -> handleSpot(sender, args);
            default -> sender.sendMessage("§cUnknown quest subcommand: " + args[1]);
        }
    }

    /** Op tool: place (or re-adopt) an investigation marker and report where it landed. */
    private void handleSpot(CommandSender sender, String[] args) {
        if (!(sender.hasPermission("aincrad.admin")
                || (sender instanceof Player op && op.isOp()))) {
            sender.sendMessage("§cOp only.");
            return;
        }
        if (args.length < 3) {
            sender.sendMessage("§cUsage: /aincrad quest spot <all|part of a target name> [world:<name>]");
            sender.sendMessage("§7Targets: §f" + String.join("§7, §f", QuestWorld.targets()));
            return;
        }
        String worldName = null;
        StringBuilder rest = new StringBuilder();
        for (int i = 2; i < args.length; i++) {
            if (args[i].toLowerCase(java.util.Locale.ROOT).startsWith("world:")) {
                worldName = args[i].substring(6);
            } else if (!args[i].isEmpty()) {
                rest.append(args[i]).append(' ');
            }
        }
        String query = rest.toString().trim().toLowerCase(java.util.Locale.ROOT);
        org.bukkit.World world;
        if (worldName != null) {
            world = org.bukkit.Bukkit.getWorld(worldName);
            if (world == null) {
                sender.sendMessage("§cUnknown world '" + worldName + "'. Known: §f"
                        + org.bukkit.Bukkit.getWorlds().stream().map(w -> w.getName())
                        .reduce((a, b) -> a + "§7, §f" + b).orElse("none"));
                return;
            }
        } else if (sender instanceof Player player) {
            world = player.getWorld();
        } else {
            world = org.bukkit.Bukkit.getWorlds().stream()
                    .filter(w -> w.getName().endsWith("floor_1"))
                    .findFirst()
                    .orElse(org.bukkit.Bukkit.getWorlds().get(0));
        }
        if (query.isEmpty()) query = "all";
        int placed = 0;
        for (String target : QuestWorld.targets()) {
            if (!query.equals("all") && !target.toLowerCase(java.util.Locale.ROOT).contains(query)) {
                continue;
            }
            String where = QuestWorld.placeMarker(world, target);
            if (where == null) sender.sendMessage("§cNo reachable ground near the " + target + " anchor.");
            else { sender.sendMessage("§a" + where); placed++; }
        }
        if (placed == 0) sender.sendMessage("§cNo marker matched '" + query + "'.");
    }

    private void handleList(CommandSender sender, QuestManager qm) {
        var quests = qm.getAllQuests();
        sender.sendMessage("§6=== Quests (" + quests.size() + ") ===");
        for (Quest q : quests) sender.sendMessage("§f[" + q.type() + "] " + q.name() + " (Floor " + q.floor() + ")");
    }

    private void handleAccept(CommandSender sender, String[] args, QuestManager qm) {
        if (args.length < 3) { sender.sendMessage("§cUsage: /aincrad quest accept <id>"); return; }
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        try {
            qm.acceptQuest(player.getUniqueId(), args[2]);
            sender.sendMessage("§aQuest accepted: " + args[2]);
            Quest q = qm.getQuest(args[2]);
            if (q != null) QuestRewards.hint(player, q);
        } catch (QuestManager.QuestException e) { sender.sendMessage("§c" + e.getMessage()); }
    }

    private void handleTurnIn(CommandSender sender, String[] args, QuestManager qm) {
        if (args.length < 3) { sender.sendMessage("§cUsage: /aincrad quest turnin <id>"); return; }
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        try {
            Quest quest = qm.getQuest(args[2]);
            QuestReward reward = qm.turnInQuest(player.getUniqueId(), args[2]);
            QuestRewards.grant(player, args[2], reward);
            if (quest != null && quest.id().equals("f1_ilfang_ending")) {
                sender.sendMessage("§6The ground trembles... §aFloor 2 awaits.");
            }
        } catch (QuestManager.QuestException e) { sender.sendMessage("§c" + e.getMessage()); }
    }

    private void handleAbandon(CommandSender sender, String[] args, QuestManager qm) {
        if (args.length < 3) { sender.sendMessage("§cUsage: /aincrad quest abandon <id>"); return; }
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        if (qm.abandonQuest(player.getUniqueId(), args[2]))
            sender.sendMessage("§aQuest abandoned.");
        else sender.sendMessage("§cQuest not active.");
    }

    private void handleProgress(CommandSender sender, String[] args, QuestManager qm) {
        if (args.length >= 5) {
            if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
            if (!(sender.hasPermission("aincrad.admin") || player.isOp())) {
                sender.sendMessage("§cOp only - quest progress is set by gameplay.");
                return;
            }
            try {
                int obj = Integer.parseInt(args[3]);
                int amt = Integer.parseInt(args[4]);
                if (qm.updateProgress(player.getUniqueId(), args[2], obj, amt))
                    sender.sendMessage("§aProgress updated.");
                else sender.sendMessage("§cCould not update progress (not active or invalid objective).");
            } catch (NumberFormatException e) { sender.sendMessage("§cobjective and amount must be numbers"); }
            return;
        }
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        QuestTracker tracker = qm.getTracker(player.getUniqueId());
        var active = tracker.activeQuests();
        sender.sendMessage("§6=== Active Quests (" + active.size() + "/" + qm.getMaxActiveQuests() + ") ===");
        for (Quest q : active) {
            sender.sendMessage("§f" + q.name() + ":");
            for (QuestObjective obj : q.objectives())
                sender.sendMessage("§f  " + obj);
        }
    }
}