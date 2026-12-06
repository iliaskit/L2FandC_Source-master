package l2f.gameserver.phantom;

import java.util.concurrent.ConcurrentHashMap;

import l2f.gameserver.Config;
import l2f.gameserver.ai.PhantomPlayerAI;
import l2f.gameserver.dao.SiegeClanDAO;
import l2f.gameserver.data.xml.holder.ResidenceHolder;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.entity.events.impl.CastleSiegeEvent;
import l2f.gameserver.model.entity.events.impl.SiegeEvent;
import l2f.gameserver.model.entity.events.objects.SiegeClanObject;
import l2f.gameserver.model.entity.residence.Castle;
import l2f.gameserver.model.entity.residence.ClanHall;
import l2f.gameserver.model.entity.residence.Fortress;
import l2f.gameserver.model.entity.residence.Residence;
import l2f.gameserver.model.pledge.Clan;
import l2f.gameserver.network.serverpackets.components.ChatType;
import l2f.gameserver.utils.Location;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Castle registration uses the same siege-clan list and DAO as the castle registration packet.
 * Fortress and clan-hall fights are joined only when the clan is already on that siege.
 */
public final class PhantomSiege
{
	private static final ConcurrentHashMap<Integer, Long> CLAN_REGISTERED = new ConcurrentHashMap<Integer, Long>();
	private static final ConcurrentHashMap<Integer, Long> LOOKUP_UNTIL = new ConcurrentHashMap<Integer, Long>();
	private static final ConcurrentHashMap<Integer, Residence> LOOKUP_RESIDENCE = new ConcurrentHashMap<Integer, Residence>();

	private PhantomSiege()
	{
	}

	public static boolean isFighting(Player player)
	{
		if (!Config.PHANTOM_AI_SIEGE || player == null || player.getClan() == null)
			return false;
		Residence live = cachedResidence(player.getClan());
		return live != null && playerIsNear(player, live);
	}

	private static Residence cachedResidence(Clan clan)
	{
		long now = System.currentTimeMillis();
		Long until = LOOKUP_UNTIL.get(Integer.valueOf(clan.getClanId()));
		if (until != null && until.longValue() > now)
			return LOOKUP_RESIDENCE.get(Integer.valueOf(clan.getClanId()));
		Residence live = activeResidence(clan);
		LOOKUP_UNTIL.put(Integer.valueOf(clan.getClanId()), Long.valueOf(now + 5000L));
		if (live == null)
			LOOKUP_RESIDENCE.remove(Integer.valueOf(clan.getClanId()));
		else
			LOOKUP_RESIDENCE.put(Integer.valueOf(clan.getClanId()), live);
		return live;
	}

	public static void consider(Player player, Mind mind)
	{
		if (!Config.PHANTOM_AI_SIEGE || player == null || mind == null || player.getClan() == null)
			return;
		if (player.isInOlympiadMode() || player.isInFightClub())
			return;
		long now = System.currentTimeMillis();
		if (now - mind.lastSiege < 60000L)
			return;
		mind.lastSiege = now;

		Clan clan = player.getClan();
		if (player.isClanLeader())
		{
			registerCastle(player, clan);
			setTax(player, clan);
		}

		Residence live = cachedResidence(clan);
		if (live == null)
			return;
		gather(player, live);
		if (player.isClanLeader())
			PhantomChat.say(player, ChatType.CLAN, PhantomLines.line(mind.profile.getTone(), "siege", live.getName()));
	}

	private static void registerCastle(Player player, Clan clan)
	{
		if (clan.getLevel() < 5 || clan.getCastle() > 0)
			return;
		Long last = CLAN_REGISTERED.get(Integer.valueOf(clan.getClanId()));
		if (last != null && System.currentTimeMillis() - last.longValue() < 30 * 60 * 1000L)
			return;

		for (Castle castle : ResidenceHolder.getInstance().getResidenceList(Castle.class))
		{
			if (castle == null || castle.getSiegeEvent() == null)
				continue;
			CastleSiegeEvent siege = castle.getSiegeEvent();
			if (siege.isInProgress() || siege.isRegistrationOver())
				continue;
			if (castle.getSiegeDate() == null || castle.getSiegeDate().getTimeInMillis() == 0)
				continue;
			if (alreadyRegistered(clan, castle))
			{
				CLAN_REGISTERED.put(Integer.valueOf(clan.getClanId()), Long.valueOf(System.currentTimeMillis()));
				return;
			}
			if (siege.getObjects(CastleSiegeEvent.ATTACKERS).size() >= CastleSiegeEvent.MAX_SIEGE_CLANS)
				continue;

			SiegeClanObject siegeClan = new SiegeClanObject(CastleSiegeEvent.ATTACKERS, clan, 0);
			siege.addObject(CastleSiegeEvent.ATTACKERS, siegeClan);
			SiegeClanDAO.getInstance().insert(castle, siegeClan);
			CLAN_REGISTERED.put(Integer.valueOf(clan.getClanId()), Long.valueOf(System.currentTimeMillis()));
			return;
		}
	}

	private static boolean alreadyRegistered(Clan clan, Castle castle)
	{
		CastleSiegeEvent siege = castle.getSiegeEvent();
		if (siege.getSiegeClan(CastleSiegeEvent.ATTACKERS, clan) != null)
			return true;
		if (siege.getSiegeClan(CastleSiegeEvent.DEFENDERS, clan) != null)
			return true;
		return siege.getSiegeClan(CastleSiegeEvent.DEFENDERS_WAITING, clan) != null;
	}

	private static void setTax(Player player, Clan clan)
	{
		if (Config.PHANTOM_AI_CASTLE_TAX < 0 || clan.getCastle() <= 0)
			return;
		Castle castle = ResidenceHolder.getInstance().getResidence(Castle.class, clan.getCastle());
		if (castle == null || castle.getOwnerId() != clan.getClanId())
			return;
		if (castle.getTaxPercent() > 0)
			return;
		int tax = Config.PHANTOM_AI_CASTLE_TAX;
		if (tax > 15)
			tax = 15;
		castle.setTaxPercent(player, tax);
	}

	private static Residence activeResidence(Clan clan)
	{
		for (Castle castle : ResidenceHolder.getInstance().getResidenceList(Castle.class))
		{
			if (castle != null && involved(castle.getSiegeEvent(), clan))
				return castle;
		}
		for (Fortress fortress : ResidenceHolder.getInstance().getResidenceList(Fortress.class))
		{
			if (fortress != null && involved(fortress.getSiegeEvent(), clan))
				return fortress;
		}
		for (ClanHall hall : ResidenceHolder.getInstance().getResidenceList(ClanHall.class))
		{
			if (hall != null && involved(hall.getSiegeEvent(), clan))
				return hall;
		}
		return null;
	}

	private static boolean involved(SiegeEvent<?, ?> siege, Clan clan)
	{
		if (siege == null || !siege.isInProgress())
			return false;
		if (siege.getSiegeClan(SiegeEvent.ATTACKERS, clan) != null)
			return true;
		return siege.getSiegeClan(SiegeEvent.DEFENDERS, clan) != null;
	}

	private static boolean playerIsNear(Player player, Residence residence)
	{
		if (residence.getZone() != null && residence.getZone().checkIfInZone(player))
			return true;
		Location spot = residence.getBanishPoint();
		return spot != null && player.isInRangeZ(spot, 2500);
	}

	private static void gather(Player player, Residence residence)
	{
		if (playerIsNear(player, residence) || player.isAttackingNow() || player.isCastingNow())
			return;
		Location spot = residence.getBanishPoint();
		if (spot == null)
			spot = residence.getOwnerRestartPoint();
		if (spot == null)
			return;
		if (player.getAI() instanceof PhantomPlayerAI)
		{
			PhantomPlayerAI ai = (PhantomPlayerAI) player.getAI();
			ai.setMood("farming");
			if (player.isInRangeZ(spot, 4000))
				ai.addTaskMove(spot, 200, true);
			else if (!player.isInCombat())
				player.teleToLocation(spot);
		}
	}
}
