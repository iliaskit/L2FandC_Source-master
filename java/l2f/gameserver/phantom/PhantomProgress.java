package l2f.gameserver.phantom;

import l2f.commons.util.Rnd;
import l2f.gameserver.Config;
import l2f.gameserver.data.xml.holder.EnchantItemHolder;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.base.PlayerClass;
import l2f.gameserver.model.instances.NpcInstance;
import l2f.gameserver.model.instances.VillageMasterInstance;
import l2f.gameserver.model.items.ItemInstance;
import l2f.gameserver.network.serverpackets.components.ChatType;
import l2f.gameserver.templates.item.ItemTemplate;
import l2f.gameserver.templates.item.support.EnchantScroll;
import l2f.gameserver.ai.PhantomPlayerAI;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Safe progression: enchant only while the scroll would be a guaranteed success, subclass through
 * the village-master rules, and raid bosses only when one is already nearby.
 */
public final class PhantomProgress
{
	private PhantomProgress()
	{
	}

	public static void consider(Player player, Mind mind)
	{
		if (!Config.PHANTOM_AI_PROGRESS || player == null || mind == null)
			return;
		if (player.isInOlympiadMode() || player.isInFightClub() || player.isInStoreMode() || player.isInCombat())
			return;
		long now = System.currentTimeMillis();
		if (now - mind.lastProgress < 90000L)
			return;
		mind.lastProgress = now;

		if (trySafeEnchant(player))
			PhantomChat.say(player, ChatType.ALL, PhantomLines.line(mind.profile.getTone(), "gear", null));
		else if (Config.PHANTOM_AI_SUBCLASS && trySubclass(player))
			PhantomChat.say(player, ChatType.CLAN, PhantomLines.line(mind.profile.getTone(), "gear", null));
		else if (Config.PHANTOM_AI_QUESTS)
			player.sendMessage(PhantomQuestGuide.advance(player));
		if (Config.PHANTOM_AI_RAID)
			tryNearbyRaid(player);
	}

	private static boolean trySafeEnchant(Player player)
	{
		ItemInstance weapon = player.getActiveWeaponInstance();
		if (weapon == null || !weapon.canBeEnchanted(false))
			return false;
		int safe = weapon.getTemplate().getBodyPart() == ItemTemplate.SLOT_FULL_ARMOR ? 4 : 3;
		int cap = Math.min(safe, Math.max(0, Config.MAX_ENCH_PHANTOM_WEAP));
		if (weapon.getEnchantLevel() >= cap)
			return false;

		ItemInstance scrollItem = null;
		EnchantScroll scroll = null;
		for (ItemInstance item : player.getInventory().getItems())
		{
			if (item == null)
				continue;
			EnchantScroll candidate = EnchantItemHolder.getInstance().getEnchantScroll(item.getItemId());
			if (candidate == null)
				continue;
			if (candidate.getMaxEnchant() != -1 && weapon.getEnchantLevel() >= candidate.getMaxEnchant())
				continue;
			boolean fits = candidate.getItems().size() > 0 ? candidate.getItems().contains(weapon.getItemId()) : candidate.getGrades().contains(weapon.getCrystalType());
			if (!fits)
				continue;
			scrollItem = item;
			scroll = candidate;
			break;
		}
		if (scrollItem == null || scroll == null)
			return false;
		if (weapon.getEnchantLevel() >= safe)
			return false;
		if (!player.getInventory().destroyItem(scrollItem, 1L, "PhantomEnchant"))
			return false;

		boolean equipped = weapon.isEquipped();
		if (equipped)
			player.getInventory().unEquipItem(weapon);
		weapon.setEnchantLevel(weapon.getEnchantLevel() + 1);
		weapon.setJdbcState(l2f.commons.dao.JdbcEntityState.UPDATED);
		weapon.update();
		if (equipped)
			player.getInventory().equipItem(weapon);
		player.sendPacket(new l2f.gameserver.network.serverpackets.InventoryUpdate().addModifiedItem(weapon));
		return true;
	}

	private static boolean trySubclass(Player player)
	{
		if (player.getLevel() < Config.ALT_GAME_LEVEL_TO_GET_SUBCLASS)
			return false;
		if (player.getSubClasses() != null && player.getSubClasses().size() > 1)
			return false;
		PlayerClass current = null;
		for (PlayerClass pc : PlayerClass.VALUES)
		{
			if (pc.ordinal() == player.getClassId().getId())
			{
				current = pc;
				break;
			}
		}
		if (current == null || current.getAvailableSubclasses() == null || current.getAvailableSubclasses().isEmpty())
			return false;
		PlayerClass sub = Rnd.get(current.getAvailableSubclasses().toArray(new PlayerClass[0]));
		if (sub == null)
			return false;
		int base = player.getBaseClassId();
		if (!VillageMasterInstance.addNewSubclass(player, sub.ordinal()))
			return false;
		if (player.getClassId().getId() != base)
		{
			try
			{
				player.setActiveSubClass(base, true);
			}
			catch (Exception ignored)
			{
				// Stay on the subclass if the swap back fails. Olympiad will simply skip them.
			}
		}
		return true;
	}

	private static void tryNearbyRaid(Player player)
	{
		if (!Config.PHANTOM_AI_RAID)
			return;
		int seen = 0;
		for (NpcInstance npc : player.getAroundNpc(1600, 400))
		{
			if (npc == null || npc.isDead() || !npc.isRaid())
				continue;
			if (++seen > 4)
				break;
			if (npc.getLevel() > player.getLevel() + 3)
				continue;
			boolean realFighting = false;
			for (Player around : l2f.gameserver.model.World.getAroundPlayers(npc, 800, 300))
			{
				if (around != null && !around.isPhantom() && around.getTarget() == npc)
				{
					realFighting = true;
					break;
				}
			}
			if (realFighting)
				continue;
			player.setTarget(npc);
			if (player.getAI() instanceof PhantomPlayerAI)
				((PhantomPlayerAI) player.getAI()).setMood("farming");
			return;
		}
	}
}
