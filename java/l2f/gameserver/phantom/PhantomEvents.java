package l2f.gameserver.phantom;

import l2f.commons.util.Rnd;
import l2f.gameserver.Config;
import l2f.gameserver.data.xml.holder.EventHolder;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.entity.events.EventType;
import l2f.gameserver.model.entity.events.fightclubmanager.FightClubEventManager;
import l2f.gameserver.model.entity.events.impl.AbstractFightClub;
import l2f.gameserver.network.serverpackets.components.ChatType;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Fight-club events (TvT and the other auto events in this pack) use the real registration rooms.
 * Random player killing outside a war, siege, olympiad, or event stays off unless configured.
 */
public final class PhantomEvents
{
	private PhantomEvents()
	{
	}

	public static void consider(Player player, Mind mind)
	{
		if (!Config.PHANTOM_AI_EVENTS || player == null || mind == null)
			return;
		if (player.isInOlympiadMode() || player.isInFightClub() || player.isInStoreMode() || player.getLevel() < 40)
			return;
		long now = System.currentTimeMillis();
		if (now - mind.lastEvent < 3 * 60 * 1000L)
			return;
		if (FightClubEventManager.getInstance().isPlayerRegistered(player))
		{
			mind.lastEvent = now;
			return;
		}
		if (!Rnd.chance(Math.max(1, Math.min(100, Config.PHANTOM_AI_EVENT_JOIN_CHANCE))))
		{
			mind.lastEvent = now;
			return;
		}

		for (int id = 0; id < 40; id++)
		{
			AbstractFightClub event = EventHolder.getInstance().getEvent(EventType.FIGHT_CLUB_EVENT, id);
			if (event == null)
				continue;
			if (!FightClubEventManager.getInstance().isRegistrationOpened(event))
				continue;
			FightClubEventManager.getInstance().trySignForEvent(player, event, true);
			mind.lastEvent = now;
			if (FightClubEventManager.getInstance().isPlayerRegistered(player))
				PhantomChat.say(player, ChatType.SHOUT, PhantomLines.line(mind.profile.getTone(), "event", event.getName()));
			return;
		}
		mind.lastEvent = now;
	}
}
