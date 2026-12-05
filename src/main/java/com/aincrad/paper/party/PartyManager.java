package com.aincrad.paper.party;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Singleton manager for all parties on the server.
 * Handles lifecycle, membership, raid groups, and lookups.
 */
public final class PartyManager {
    public static final int RAID_PARTY_COUNT = 4;
    public static final int RAID_MAX_PLAYERS = 24;

    private static volatile PartyManager instance;

    private final Map<UUID, Party> parties = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> playerToParty = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> raidGroups = new ConcurrentHashMap<>();

    private PartyManager() {}

    public static PartyManager getInstance() {
        if (instance == null) {
            synchronized (PartyManager.class) {
                if (instance == null) {
                    instance = new PartyManager();
                }
            }
        }
        return instance;
    }

    // ── Lifecycle ─────────────────────────────────────────────────────

    public Party createParty(UUID leaderId, String leaderName, int leaderLevel) {
        if (playerToParty.containsKey(leaderId)) {
            throw new IllegalStateException("Player already in a party");
        }
        Party party = new Party(leaderId, leaderName, leaderLevel);
        parties.put(party.getPartyId(), party);
        playerToParty.put(leaderId, party.getPartyId());
        return party;
    }

    /** Persistence path: adopts an already-rehydrated party and rebuilds the player index. */
    void restoreParty(Party party) {
        parties.put(party.getPartyId(), party);
        for (PartyMember member : party.getMembers()) {
            playerToParty.put(member.getPlayerId(), party.getPartyId());
        }
    }

    public boolean disbandParty(UUID partyId, UUID actorUuid) {
        Party party = parties.get(partyId);
        if (party == null) return false;
        if (!party.isLeader(actorUuid)) return false;
        for (PartyMember member : party.getMembers()) {
            playerToParty.remove(member.getPlayerId());
        }
        parties.remove(partyId);
        return true;
    }

    // ── Membership ────────────────────────────────────────────────────

    private final Map<UUID, Map<UUID, Long>> pendingInvites = new ConcurrentHashMap<>();
    private static final long INVITE_TTL_MS = 60_000L;

    /** Offer a party to a player. They still have to accept - an invite is not a join. */
    public boolean sendInvite(UUID partyId, UUID targetUuid) {
        Party party = parties.get(partyId);
        if (party == null) return false;
        if (playerToParty.containsKey(targetUuid)) return false;
        if (party.getMemberCount() >= Party.MAX_MEMBERS) return false;
        pruneInvites();
        pendingInvites.computeIfAbsent(partyId, k -> new ConcurrentHashMap<>())
                .put(targetUuid, System.currentTimeMillis() + INVITE_TTL_MS);
        return true;
    }

    public boolean hasInvite(UUID partyId, UUID targetUuid) {
        Map<UUID, Long> set = pendingInvites.get(partyId);
        Long until = set == null ? null : set.get(targetUuid);
        return until != null && until > System.currentTimeMillis();
    }

    /**
     * Accept an outstanding invite. {@code leaderName} may be null when the player holds
     * exactly one invite; otherwise it selects between several.
     */
    public Party acceptInvite(UUID targetUuid, String name, int level, String leaderName) {
        pruneInvites();
        List<UUID> candidates = new ArrayList<>();
        for (Map.Entry<UUID, Map<UUID, Long>> e : pendingInvites.entrySet()) {
            if (!e.getValue().containsKey(targetUuid)) continue;
            Party party = parties.get(e.getKey());
            if (party == null) continue;
            if (leaderName == null || leaderName.isEmpty()
                    || leaderName.equalsIgnoreCase(leaderName(party))) {
                candidates.add(e.getKey());
            }
        }
        if (candidates.isEmpty()) return null;
        if (candidates.size() > 1) return null;
        UUID partyId = candidates.get(0);
        if (!invitePlayer(partyId, targetUuid, name, level)) return null;
        pendingInvites.get(partyId).remove(targetUuid);
        return parties.get(partyId);
    }

    public boolean declineInvite(UUID targetUuid, String leaderName) {
        boolean any = false;
        for (Map.Entry<UUID, Map<UUID, Long>> e : pendingInvites.entrySet()) {
            Party party = parties.get(e.getKey());
            if (party == null) continue;
            if (leaderName != null && !leaderName.isEmpty()
                    && !leaderName.equalsIgnoreCase(leaderName(party))) continue;
            if (e.getValue().remove(targetUuid) != null) any = true;
        }
        return any;
    }

    /** Who leads a party, for invite bookkeeping and messages. */
    public String leaderName(Party party) {
        for (PartyMember m : party.getMembers())
            if (m.getPlayerId().equals(party.getLeaderId())) return m.getName();
        return "?";
    }

    /** Find a party by leader name or the short id shown when it was created. */
    public Party findByLeaderOrId(String key) {
        if (key == null || key.isEmpty()) return null;
        for (Party party : parties.values()) {
            if (leaderName(party).equalsIgnoreCase(key)) return party;
            if (party.getPartyId().toString().startsWith(key.toLowerCase(Locale.ROOT))) return party;
        }
        return null;
    }

    /** Parties anyone may walk into (not INVITE_ONLY). */
    public List<Party> openParties() {
        List<Party> out = new ArrayList<>();
        for (Party party : parties.values()) {
            if (party.getJoinMode() != Party.JoinMode.INVITE_ONLY
                    && party.getMemberCount() < Party.MAX_MEMBERS) out.add(party);
        }
        return out;
    }

    /** Every party that has an outstanding invite for this player (never null). */
    public List<Party> invitesFor(UUID targetUuid) {
        pruneInvites();
        List<Party> out = new ArrayList<>();
        for (Map.Entry<UUID, Map<UUID, Long>> e : pendingInvites.entrySet()) {
            if (e.getValue().containsKey(targetUuid)) {
                Party party = parties.get(e.getKey());
                if (party != null) out.add(party);
            }
        }
        return out;
    }

    private void pruneInvites() {
        long now = System.currentTimeMillis();
        for (Map<UUID, Long> set : pendingInvites.values()) {
            set.entrySet().removeIf(e -> e.getValue() <= now);
        }
        pendingInvites.entrySet().removeIf(e -> e.getValue().isEmpty());
    }

    public boolean invitePlayer(UUID partyId, UUID targetUuid, String targetName, int targetLevel) {
        Party party = parties.get(partyId);
        if (party == null) return false;
        if (playerToParty.containsKey(targetUuid)) return false;
        if (!party.addMember(targetUuid, targetName, targetLevel)) return false;
        playerToParty.put(targetUuid, partyId);
        return true;
    }

    public boolean joinParty(UUID partyId, UUID playerUuid, String playerName, int playerLevel) {
        Party party = parties.get(partyId);
        if (party == null) return false;
        if (party.getJoinMode() == Party.JoinMode.INVITE_ONLY) return false;
        if (playerToParty.containsKey(playerUuid)) return false;
        if (!party.addMember(playerUuid, playerName, playerLevel)) return false;
        playerToParty.put(playerUuid, partyId);
        return true;
    }

    public boolean kickMember(UUID partyId, UUID targetUuid, UUID actorUuid) {
        Party party = parties.get(partyId);
        if (party == null) return false;
        if (!party.isLeader(actorUuid)) return false;
        if (targetUuid.equals(actorUuid)) return false;
        if (!party.removeMember(targetUuid)) return false;
        playerToParty.remove(targetUuid);
        return true;
    }

    public boolean leaveParty(UUID playerUuid) {
        UUID partyId = playerToParty.get(playerUuid);
        if (partyId == null) return false;
        Party party = parties.get(partyId);
        if (party == null) return false;
        if (party.isLeader(playerUuid)) {
            // Transfer leadership or disband
            Optional<PartyMember> next = party.getMembers().stream()
                    .filter(m -> !m.getPlayerId().equals(playerUuid))
                    .findFirst();
            if (next.isPresent()) {
                party.transferLeadership(next.get().getPlayerId());
            } else {
                disbandParty(partyId, playerUuid);
                return true;
            }
        }
        party.removeMember(playerUuid);
        playerToParty.remove(playerUuid);
        return true;
    }

    public boolean transferLeadership(UUID partyId, UUID newLeaderId, UUID actorUuid) {
        Party party = parties.get(partyId);
        if (party == null) return false;
        if (!party.isLeader(actorUuid)) return false;
        return party.transferLeadership(newLeaderId);
    }

    // ── Raid Groups ───────────────────────────────────────────────────

    public boolean createRaidGroup(UUID partyId) {
        Party party = parties.get(partyId);
        if (party == null) return false;
        Set<UUID> group = new LinkedHashSet<>();
        group.add(partyId);
        raidGroups.put(partyId, group);
        return true;
    }

    public boolean linkPartyToRaid(UUID existingPartyId, UUID newPartyId) {
        Set<UUID> group = raidGroups.get(existingPartyId);
        if (group == null) return false;
        if (group.size() >= RAID_PARTY_COUNT) return false;
        Party newParty = parties.get(newPartyId);
        if (newParty == null) return false;
        int totalPlayers = group.stream()
                .map(parties::get)
                .filter(Objects::nonNull)
                .mapToInt(Party::getMemberCount)
                .sum();
        if (totalPlayers + newParty.getMemberCount() > RAID_MAX_PLAYERS) return false;
        group.add(newPartyId);
        raidGroups.put(newPartyId, group);
        return true;
    }

    // ── Lookups ───────────────────────────────────────────────────────

    public Party getParty(UUID partyId) { return parties.get(partyId); }

    public Party getPartyForPlayer(UUID playerUuid) {
        UUID partyId = playerToParty.get(playerUuid);
        return partyId != null ? parties.get(partyId) : null;
    }

    public List<Party> getAllParties() {
        return List.copyOf(parties.values());
    }

    public boolean isInParty(UUID playerUuid) {
        return playerToParty.containsKey(playerUuid);
    }

    public void reset() {
        parties.clear();
        playerToParty.clear();
        raidGroups.clear();
    }
}
