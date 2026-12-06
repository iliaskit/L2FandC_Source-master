package l2f.gameserver.phantom;

import l2f.commons.util.Rnd;
import l2f.gameserver.Config;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.entity.olympiad.CompType;
import l2f.gameserver.model.entity.olympiad.Olympiad;
import l2f.gameserver.network.serverpackets.components.ChatType;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Nobles and olympiad registration use the real olympiad tables. Hero status is left to the
 * olympiad period end. The noble quest itself is not played step by step.
 */
public final class PhantomOlympiad
{
	private PhantomOlympiad()
	{
	}

	public static void consider(Player player, Mind mind)
	{
		if (!Config.PHANTOM_AI_OLYMPIAD || player == null || mind == null)
			return;
		if (player.getClassId().getLevel() < 4)
			return;
		if (player.getBaseClassId() != player.getClassId().getId())
			return;
		if (player.isInFightClub() || player.isInStoreMode() || player.isAlikeDead())
			return;

		long now = System.currentTimeMillis();
		if (now - mind.lastOly < 10 * 60 * 1000L)
			return;

		if (!player.isNoble() && Config.PHANTOM_AI_OLYMPIAD_GRANT_NOBLE)
		{
			player.setNoble(true, false);
			if (!Olympiad.isNoble(player.getObjectId()))
				Olympiad.addNoble(player);
			mind.lastOly = now;
			PhantomChat.say(player, ChatType.ALL, PhantomLines.line(mind.profile.getTone(), "olympiad", null));
			return;
		}

		if (!player.isNoble() || !Olympiad.inCompPeriod() || Olympiad.isRegistered(player))
			return;
		if (!Rnd.chance(Math.max(10, mind.profile.getBravery() / 2)))
			return;

		CompType type = mind.profile.getPlayStyle() == PhantomProfile.PlayStyle.LEADER || Rnd.chance(40) ? CompType.CLASSED : CompType.NON_CLASSED;
		if (Olympiad.registerNoble(player, type))
		{
			mind.lastOly = now;
			PhantomChat.say(player, ChatType.SHOUT, PhantomLines.line(mind.profile.getTone(), "olympiad", null));
		}
		else
			mind.lastOly = now - 8 * 60 * 1000L;
	}
}
