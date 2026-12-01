package com.aincrad.paper.quest;

import com.aincrad.paper.economy.Col;
import com.aincrad.paper.economy.EconomyManager;
import com.aincrad.paper.progression.ProgressionManager;
import com.aincrad.paper.skills.PaperSkillService;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;

public final class QuestRewards {

    private static final Map<String, List<String>> SKILL_UNLOCKS = Map.of(
            "f1_cull_the_foe", List.of("cleave", "heal"),
            "f1_ranch_trouble", List.of("bulwark"),
            "f1_weeping_stone", List.of("regen"),
            "f1_broken_seal", List.of(),
            "f1_ilfang_ending", List.of("vindicator"));

    private QuestRewards() {
    }

    public static List<String> unlocksFor(String questId) {
        return SKILL_UNLOCKS.getOrDefault(questId, List.of());
    }

    public static void grant(Player player, String questId, QuestReward reward) {
        if (reward.getCol() > 0) {
            EconomyManager.getInstance().deposit(player.getUniqueId(),
                    new Col(reward.getCol()), "quest:" + questId);
        }
        if (reward.getXp() > 0) {
            ProgressionManager.getInstance().addXp(player.getUniqueId(), reward.getXp());
        }
        for (String skillId : unlocksFor(questId)) {
            PaperSkillService.unlockSkill(player.getUniqueId(), skillId);
            PaperSkillService.SkillDef def = PaperSkillService.get(skillId);
            if (def != null) {
                player.sendMessage("§6✦ §eNew skill unlocked: §a" + def.name()
                        + " §7— bind it in §e/skills");
            }
        }
        consumeProof(player, QuestManager.getInstance().getQuest(questId));
        player.sendMessage("§aQuest complete! §f+" + (int) reward.getXp() + " XP, §6+"
                + reward.getCol() + " Col");
    }

    /** Proof items are taken back when the reward is paid, so they cannot be sold or reused. */
    private static void consumeProof(Player player, Quest quest) {
        if (quest == null) return;
        for (QuestObjective obj : quest.objectives()) {
            if (obj.getType() != QuestObjective.Type.INVESTIGATE
                    && obj.getType() != QuestObjective.Type.COLLECT) continue;
            String target = obj.getTarget();
            int removed = 0;
            ItemStack[] slots = player.getInventory().getStorageContents();
            for (int i = 0; i < slots.length; i++) {
                if (!isProof(slots[i], target)) continue;
                removed += slots[i].getAmount();
                player.getInventory().setItem(i, new ItemStack(Material.AIR));
            }
            if (removed > 0) {
                player.sendMessage("§7Proof handed in: §f" + target + " §8(x" + removed + ")");
            }
        }
    }

    private static boolean isProof(ItemStack stack, String target) {
        if (stack == null || stack.getType() == Material.AIR) return false;
        if (!stack.hasItemMeta()) return false;
        var meta = stack.getItemMeta();
        if (!meta.hasDisplayName()) return false;
        String name = LegacyComponentSerializer.legacySection()
                .serialize(meta.displayName()).replaceAll("§.", "").trim();
        return name.equalsIgnoreCase(target)
                || name.equalsIgnoreCase(target + " (proof)")
                || name.equalsIgnoreCase(target + " (token)");
    }

    public static void hint(Player player, Quest quest) {
        for (QuestObjective obj : quest.objectives()) {
            if (obj.getType() == QuestObjective.Type.INVESTIGATE) {
                player.sendMessage("§7» " + QuestWorld.describe(obj.getTarget()));
            }
        }
    }
}
