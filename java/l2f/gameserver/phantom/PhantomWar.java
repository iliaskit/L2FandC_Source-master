package l2f.gameserver.phantom;

import java.util.List;

import l2f.commons.util.Rnd;
import l2f.gameserver.Config;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.pledge.Clan;
import l2f.gameserver.network.serverpackets.components.ChatType;
import l2f.gameserver.tables.ClanTable;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Clan wars go through {@link ClanTable#startClanWar}. Retail still requires a large clan;
 * {@code PhantomAiWarMinMembers} lets a smaller private server lower that bar.
 */
public final class PhantomWar
{
	private PhantomWar()
	{
	}

	public static void consider(Player player, Mind mind)
	{
		if (!Config.PHANTOM_AI_WAR || player == null || mind == null || !player.isClanLeader())
			return;
		Clan clan = player.getClan();
		if (clan == null || clan.getLevel() < 3)
			return;
		long now = System.currentTimeMillis();
		if (now - mind.lastWar < 120000L)
			return;
		mind.lastWar = now;

		if (clan.getWarsCount() > 0 && Rnd.chance(8) && clan.getWarsCount() > 2)
		{
			List<Clan> enemies = clan.getEnemyClans();
			if (enemies != null && !enemies.isEmpty())
			{
				Clan enemy = enemies.get(0);
				if (enemy != null && (!hasRealLeader(enemy) || Config.PHANTOM_AI_WAR_DECLARE_ON_REALS))
				{
					ClanTable.getInstance().stopClanWar(clan, enemy);
					PhantomChat.say(player, ChatType.CLAN, PhantomLines.line(mind.profile.getTone(), "war", enemy.getName()));
					return;
				}
			}
		}

		if (clan.getAllSize() < Math.max(2, Config.PHANTOM_AI_WAR_MIN_MEMBERS) || clan.getWarsCount() >= 3)
			return;
		if (!Rnd.chance(mind.profile.getBravery() / 4))
			return;

		Clan target = pickTarget(clan);
		if (target == null)
			return;
		ClanTable.getInstance().startClanWar(clan, target);
		String fallback = PhantomLines.line(mind.profile.getTone(), "war", target.getName());
		if (PhantomLlmClient.isActive() && mind.llm.tryAcquire(System.currentTimeMillis()))
		{
			PhantomLlmClient.requestReply(player, mind.profile, ChatType.SHOUT, "Declare war on the clan " + target.getName(), fallback, line -> {
				if (player.isOnline())
					PhantomChat.say(player, mind, ChatType.SHOUT, line, null);
			});
		}
		else
			PhantomChat.say(player, mind, ChatType.SHOUT, fallback, null);
		PhantomChat.say(player, ChatType.CLAN, fallback);
	}

	public static void onAttacked(Player player, Mind mind)
	{
		if (!Config.PHANTOM_AI_WAR || player == null || player.getClan() == null || mind == null)
			return;
		if (!(player.getTarget() instanceof Player))
			return;
		Player attacker = (Player) player.getTarget();
		if (attacker.getClan() == null || !player.getClan().isAtWarWith(attacker.getClanId()))
			return;
		PhantomLife.callAllies(player, mind, "war");
	}

	private static Clan pickTarget(Clan clan)
	{
		Clan[] clans = ClanTable.getInstance().getClans();
		if (clans == null || clans.length == 0)
			return null;
		int start = Math.floorMod(clan.getClanId(), clans.length);
		int checked = 0;
		for (int i = 0; i < clans.length && checked < 12; i++)
		{
			Clan other = clans[(start + i) % clans.length];
			if (other == null || other == clan || other.getClanId() == clan.getClanId())
				continue;
			checked++;
			if (other.getLevel() < 3 || other.getAllSize() < Math.max(2, Config.PHANTOM_AI_WAR_MIN_MEMBERS))
				continue;
			if (clan.isAtWarWith(other.getClanId()) || other.isAtWarWith(clan.getClanId()))
				continue;
			if (clan.getAllyId() != 0 && clan.getAllyId() == other.getAllyId())
				continue;
			if (hasRealLeader(other) && !Config.PHANTOM_AI_WAR_DECLARE_ON_REALS)
				continue;
			return other;
		}
		return null;
	}

	private static boolean hasRealLeader(Clan clan)
	{
		Player leader = clan.getLeader() == null ? null : clan.getLeader().getPlayer();
		if (leader != null)
			return !leader.isPhantom();
		// Offline leaders are treated as real unless we know the character is a phantom account.
		return true;
	}
}
