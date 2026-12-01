package com.aincrad.paper.command;

import com.aincrad.paper.AincradPaperPlugin;
import com.aincrad.paper.party.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/**
 * Handles all /aincrad party subcommands.
 */
public class PartyCommandHandler {

    private final AincradPaperPlugin plugin;

    public PartyCommandHandler(AincradPaperPlugin plugin) {
        this.plugin = plugin;
    }

    public void handle(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("§6[Party] §fUsage: /aincrad party <create|disband|invite|accept|decline"
                    + "|kick|leave|info|join|loot>");
            return;
        }
        PartyManager pm = PartyManager.getInstance();
        switch (args[1].toLowerCase()) {
            case "create" -> handleCreate(sender, pm);
            case "invite" -> handleInvite(sender, args, pm);
            case "accept" -> handleAccept(sender, args, pm);
            case "decline" -> handleDecline(sender, args, pm);
            case "kick" -> handleKick(sender, args, pm);
            case "disband" -> handleDisband(sender, pm);
            case "leave" -> handleLeave(sender, pm);
            case "join" -> handleJoin(sender, args, pm);
            case "info" -> handleInfo(sender, pm);
            case "loot" -> handleLoot(sender, args, pm);
            default -> sender.sendMessage("§cUnknown party subcommand: " + args[1]);
        }
    }

    private int levelOf(Player player) {
        return com.aincrad.paper.progression.ProgressionManager.getInstance()
                .getProgression(player.getUniqueId()).getLevel();
    }

    /** Tell the rest of a party what happened; they used to find out by magic. */
    private void announce(Party party, UUID except, String msg) {
        for (PartyMember m : party.getMembers()) {
            if (m.getPlayerId().equals(except)) continue;
            Player p = plugin.getServer().getPlayer(m.getPlayerId());
            if (p != null) p.sendMessage(msg);
        }
    }

    private void handleCreate(CommandSender sender, PartyManager pm) {
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        try {
            Party p = pm.createParty(player.getUniqueId(), player.getName(), levelOf(player));
            sender.sendMessage("§aParty created! ID: " + p.getPartyId().toString().substring(0, 8));
        } catch (Exception e) { sender.sendMessage("§c" + e.getMessage()); }
    }

    private void handleInvite(CommandSender sender, String[] args, PartyManager pm) {
        if (args.length < 3) { sender.sendMessage("§cUsage: /aincrad party invite <player>"); return; }
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        Party party = pm.getPartyForPlayer(player.getUniqueId());
        if (party == null) { sender.sendMessage("§cNot in a party"); return; }
        if (!party.isLeader(player.getUniqueId())) { sender.sendMessage("§cOnly leader can invite"); return; }
        Player target = plugin.getServer().getPlayer(args[2]);
        if (target == null) { sender.sendMessage("§cPlayer not found"); return; }
        if (target.getUniqueId().equals(player.getUniqueId())) {
            sender.sendMessage("§cYou are already in it."); return;
        }
        if (!pm.sendInvite(party.getPartyId(), target.getUniqueId())) {
            sender.sendMessage("§c" + target.getName() + " is busy or the party is full.");
            return;
        }
        sender.sendMessage("§aInvite sent to " + target.getName()
                + " §7(they must accept within 60s)");
        target.sendMessage("§6[Party] §f" + player.getName() + " invites you. "
                + "§e/aincrad party accept " + player.getName());
        target.playSound(target.getLocation(), org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.4f);
    }

    private void handleAccept(CommandSender sender, String[] args, PartyManager pm) {
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        String who = args.length > 2 ? args[2] : null;
        Party party;
        try {
            party = pm.acceptInvite(player.getUniqueId(), player.getName(), levelOf(player), who);
        } catch (IllegalStateException e) {
            sender.sendMessage("§cYou are already in a party."); return;
        }
        if (party == null) {
            List<Party> open = pm.invitesFor(player.getUniqueId());
            if (open.isEmpty()) sender.sendMessage("§cNo open invite"
                    + (who == null ? "." : " from " + who + "."));
            else if (who == null) {
                StringBuilder names = new StringBuilder();
                for (Party p : open) {
                    if (names.length() > 0) names.append(", ");
                    names.append(pm.leaderName(p));
                }
                sender.sendMessage("§cYou have several invites: " + names
                        + ". Use §f/aincrad party accept <leader>");
            } else sender.sendMessage("§cCannot join right now.");
            return;
        }
        sender.sendMessage("§aJoined " + pm.leaderName(party) + "'s party.");
        announce(party, player.getUniqueId(), "§6[Party] §a" + player.getName() + " joined.");
    }

    private void handleDecline(CommandSender sender, String[] args, PartyManager pm) {
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        String who = args.length > 2 ? args[2] : null;
        if (pm.declineInvite(player.getUniqueId(), who)) sender.sendMessage("§7Invite declined.");
        else sender.sendMessage("§cNo open invite.");
    }

    private void handleKick(CommandSender sender, String[] args, PartyManager pm) {
        if (args.length < 3) { sender.sendMessage("§cUsage: /aincrad party kick <player>"); return; }
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        Party party = pm.getPartyForPlayer(player.getUniqueId());
        if (party == null) { sender.sendMessage("§cNot in a party"); return; }
        Player target = plugin.getServer().getPlayer(args[2]);
        if (target == null) { sender.sendMessage("§cPlayer not found"); return; }
        if (pm.kickMember(party.getPartyId(), target.getUniqueId(), player.getUniqueId())) {
            sender.sendMessage("§aKicked " + target.getName());
            target.sendMessage("§6[Party] §cYou were removed by " + player.getName() + ".");
            announce(party, target.getUniqueId(), "§6[Party] §c" + target.getName() + " was kicked.");
        } else sender.sendMessage("§cCannot kick.");
    }

    private void handleDisband(CommandSender sender, PartyManager pm) {
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        Party party = pm.getPartyForPlayer(player.getUniqueId());
        if (party == null) { sender.sendMessage("§cNot in a party"); return; }
        if (!party.isLeader(player.getUniqueId())) { sender.sendMessage("§cOnly leader can disband"); return; }
        announce(party, player.getUniqueId(), "§6[Party] §cThe party was disbanded.");
        if (pm.disbandParty(party.getPartyId(), player.getUniqueId()))
            sender.sendMessage("§7Party disbanded.");
        else sender.sendMessage("§cCannot disband.");
    }

    private void handleLeave(CommandSender sender, PartyManager pm) {
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        Party party = pm.getPartyForPlayer(player.getUniqueId());
        if (pm.leaveParty(player.getUniqueId())) {
            sender.sendMessage("§aLeft party.");
            if (party != null) announce(party, player.getUniqueId(),
                    "§6[Party] §e" + player.getName() + " left.");
        } else sender.sendMessage("§cNot in a party.");
    }

    private void handleJoin(CommandSender sender, String[] args, PartyManager pm) {
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        if (args.length < 3) {
            List<Party> open = pm.openParties();
            if (open.isEmpty()) {
                sender.sendMessage("§cUsage: /aincrad party join <leader|id>. No open parties right now.");
                return;
            }
            sender.sendMessage("§6Open parties §7(" + open.size() + "):");
            for (Party p : open) {
                sender.sendMessage("§f" + pm.leaderName(p) + " §7— " + p.getMemberCount() + "/"
                        + Party.MAX_MEMBERS + " §8id " + p.getPartyId().toString().substring(0, 8));
            }
            return;
        }
        Party target = pm.findByLeaderOrId(args[2]);
        if (target == null) { sender.sendMessage("§cNo such party."); return; }
        if (!pm.joinParty(target.getPartyId(), player.getUniqueId(), player.getName(), levelOf(player))) {
            sender.sendMessage("§cCannot join that party (invite only, full, or you already have one).");
            return;
        }
        sender.sendMessage("§aJoined " + pm.leaderName(target) + "'s party.");
        announce(target, player.getUniqueId(), "§6[Party] §a" + player.getName() + " joined.");
    }

    private void handleInfo(CommandSender sender, PartyManager pm) {
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        Party party = pm.getPartyForPlayer(player.getUniqueId());
        if (party == null) { sender.sendMessage("§cNot in a party"); return; }
        sender.sendMessage("§6=== Party (" + party.getMemberCount() + "/" + Party.MAX_MEMBERS + ") ===");
        sender.sendMessage("§fLeader: " + party.getMembers().stream()
                .filter(m -> m.getPlayerId().equals(party.getLeaderId()))
                .map(m -> m.getName()).findFirst().orElse("?"));
        sender.sendMessage("§fLoot: " + party.getLootRule().getDisplayName());
        for (PartyMember m : party.getMembers())
            sender.sendMessage("§f" + m.getName() + " Lv" + m.getLevel() + " [" + m.getRole() + "]");
    }

    private void handleLoot(CommandSender sender, String[] args, PartyManager pm) {
        if (args.length < 3) { sender.sendMessage("§cUsage: /aincrad party loot <free_for_all|round_robin|need_greed>"); return; }
        if (!(sender instanceof Player player)) { sender.sendMessage("§cPlayer only"); return; }
        Party party = pm.getPartyForPlayer(player.getUniqueId());
        if (party == null) { sender.sendMessage("§cNot in a party"); return; }
        try {
            PartyLootRule rule = PartyLootRule.valueOf(args[2].toUpperCase());
            party.setLootRule(rule);
            sender.sendMessage("§aLoot rule: " + rule.getDisplayName());
        } catch (IllegalArgumentException e) { sender.sendMessage("§cInvalid loot rule"); }
    }
}