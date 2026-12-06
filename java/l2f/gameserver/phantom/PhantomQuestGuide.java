package l2f.gameserver.phantom;

import l2f.gameserver.instancemanager.QuestManager;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.quest.Quest;
import l2f.gameserver.model.quest.QuestState;

/**
 * Starts the retail subclass and noblesse quests through their own script events.
 * Later steps that need a raid drop or an NPC conversation are left to the player.
 */
public final class PhantomQuestGuide
{
	private PhantomQuestGuide()
	{
	}

	public static String advance(Player player)
	{
		if (player == null)
			return "Auto quest is idle.";
		if (player.getLevel() >= 75 && player.getClassId().getLevel() >= 3 && !done(player, "_234_FatesWhisper"))
			return start(player, 234, "_234_FatesWhisper", "31002-03.htm", "Fate's Whisper is started. Maestro Reorin still has to be spoken to for the later steps.");
		if (done(player, "_234_FatesWhisper") && !done(player, "_235_MimirsElixir"))
			return start(player, 235, "_235_MimirsElixir", "1", "Mimir's Elixir is started. The Star of Destiny step is still required by the quest.");
		if (player.getLevel() >= 75 && !player.isNoble() && !done(player, "_241_PossessorOfaPreciousSoul1"))
			return start(player, 241, "_241_PossessorOfaPreciousSoul1", "31739-02.htm", "Precious Soul 1 is started. The noblesse chain is not skipped.");
		if (player.getClassId().getLevel() < 2 && player.getLevel() >= 20)
			return "Visit your race Grand Master for the first class transfer.";
		if (player.getClassId().getLevel() < 3 && player.getLevel() >= 40)
			return "Visit a Grand Master for the second class transfer.";
		if (player.getClassId().getLevel() < 4 && player.getLevel() >= 76)
			return "Visit a Grand Master for the third class transfer.";
		return "No supported quest is waiting. Class transfers and the noblesse chain still need their NPCs.";
	}

	private static boolean done(Player player, String name)
	{
		QuestState state = player.getQuestState(name);
		return state != null && state.isCompleted();
	}

	private static String start(Player player, int questId, String name, String event, String message)
	{
		Quest quest = QuestManager.getQuest(questId);
		if (quest == null)
			return "Quest " + questId + " is not loaded on this server.";
		QuestState state = player.getQuestState(name);
		if (state == null)
			state = quest.newQuestState(player, Quest.CREATED);
		if (state.isCreated())
			quest.notifyEvent(event, state, null);
		return message;
	}
}
