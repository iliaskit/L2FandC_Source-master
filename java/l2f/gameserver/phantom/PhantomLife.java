package l2f.gameserver.phantom;

import java.util.Calendar;

import l2f.gameserver.ai.PhantomPlayerAI;
import l2f.gameserver.model.Creature;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.World;
import l2f.gameserver.model.entity.events.impl.AbstractFightClub;
import l2f.gameserver.network.serverpackets.components.ChatType;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Long-term rhythm for a phantom. The hour of day biases what they care about, and a live
 * siege, olympiad match, or event overrides the clock.
 */
public final class PhantomLife
{
	public enum Goal
	{
		FARM,
		CLAN,
		WAR,
		SIEGE,
		OLYMPIAD,
		EVENT,
		GEAR
	}

	private PhantomLife()
	{
	}

	public static Goal choose(Player player, Mind mind)
	{
		if (player.isInOlympiadMode() || player.getOlympiadGame() != null)
			return Goal.OLYMPIAD;
		if (player.isInFightClub())
			return Goal.EVENT;
		if (PhantomSiege.isFighting(player))
			return Goal.SIEGE;

		if (mind.llmPlan != null && !mind.llmPlan.isEmpty())
		{
			if ("farm".equals(mind.llmPlan))
				return Goal.FARM;
			if ("clan".equals(mind.llmPlan))
				return Goal.CLAN;
			if ("war".equals(mind.llmPlan))
				return Goal.WAR;
			if ("siege".equals(mind.llmPlan))
				return Goal.SIEGE;
			if ("olympiad".equals(mind.llmPlan))
				return Goal.OLYMPIAD;
			if ("trade".equals(mind.llmPlan))
				return Goal.GEAR;
			if ("gear".equals(mind.llmPlan))
				return Goal.GEAR;
		}

		int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
		int shift = Math.floorMod(mind.objectId, 3);
		hour = (hour + shift) % 24;

		Goal goal;
		if (hour < 8)
			goal = Goal.FARM;
		else if (hour < 12)
			goal = mind.profile.likesToLead() ? Goal.CLAN : Goal.GEAR;
		else if (hour < 17)
			goal = Goal.FARM;
		else if (hour < 21)
			goal = mind.profile.getBravery() >= 50 ? Goal.WAR : Goal.CLAN;
		else
			goal = mind.profile.getBravery() >= 40 ? Goal.OLYMPIAD : Goal.EVENT;

		mind.goal = goal.name().toLowerCase();
		return goal;
	}

	public static String chatContext(Goal goal)
	{
		switch (goal)
		{
			case CLAN:
				return "clan";
			case WAR:
				return "war";
			case SIEGE:
				return "siege";
			case OLYMPIAD:
				return "olympiad";
			case EVENT:
				return "event";
			case GEAR:
				return "gear";
			case FARM:
			default:
				return "hunt";
		}
	}

	/**
	 * Point the existing combat AI at the right enemy. No world-wide scans.
	 */
	public static void focus(Player actor, PhantomPlayerAI ai)
	{
		if (actor == null || ai == null)
			return;
		if (!"farming".equalsIgnoreCase(ai.getMood()))
			ai.setMood("farming");

		Player enemy = null;
		if (actor.isInOlympiadMode() || actor.getOlympiadGame() != null)
			enemy = nearestOlympiadFoe(actor);
		else if (actor.isInFightClub())
			enemy = nearestEventFoe(actor);
		else if (PhantomSiege.isFighting(actor))
			enemy = nearestSiegeFoe(actor);
		else
			enemy = nearestWarFoe(actor);

		if (enemy != null && actor.getTarget() != enemy)
			actor.setTarget(enemy);
	}

	public static boolean inCompetitive(Player actor)
	{
		return actor != null && (actor.isInOlympiadMode() || actor.getOlympiadGame() != null || actor.isInFightClub() || PhantomSiege.isFighting(actor));
	}

	public static void callAllies(Player actor, Mind mind, String context)
	{
		if (actor == null || mind == null || actor.getClan() == null)
			return;
		long now = System.currentTimeMillis();
		if (now - mind.lastReply < 15000L)
			return;
		String line = PhantomLines.line(mind.profile.getTone(), context, null);
		if (actor.isInParty())
			PhantomChat.say(actor, mind, ChatType.PARTY, line, null);
		PhantomChat.say(actor, mind, ChatType.CLAN, line, null);
	}

	private static Player nearestOlympiadFoe(Player actor)
	{
		Player best = null;
		double bestDist = Double.MAX_VALUE;
		for (Player other : World.getAroundPlayers(actor, 2200, 500))
		{
			if (other == null || other == actor || other.isAlikeDead() || other.isInObserverMode())
				continue;
			if (!other.isInOlympiadMode() && other.getOlympiadGame() == null)
				continue;
			double dist = actor.getDistance(other);
			if (dist < bestDist)
			{
				bestDist = dist;
				best = other;
			}
		}
		return best;
	}

	private static Player nearestEventFoe(Player actor)
	{
		AbstractFightClub event = actor.getFightClubEvent();
		if (event == null)
			return null;
		Player best = null;
		double bestDist = Double.MAX_VALUE;
		int seen = 0;
		for (Player other : World.getAroundPlayers(actor, 1800, 500))
		{
			if (other == null || other == actor || other.isAlikeDead() || !other.isInFightClub())
				continue;
			if (++seen > 12)
				break;
			if (event.isFriend(actor, other))
				continue;
			double dist = actor.getDistance(other);
			if (dist < bestDist)
			{
				bestDist = dist;
				best = other;
			}
		}
		return best;
	}

	private static Player nearestSiegeFoe(Player actor)
	{
		if (actor.getClan() == null)
			return null;
		Player best = null;
		double bestDist = Double.MAX_VALUE;
		int seen = 0;
		for (Player other : World.getAroundPlayers(actor, 1600, 400))
		{
			if (other == null || other == actor || other.isAlikeDead() || other.getClan() == null)
				continue;
			if (++seen > 12)
				break;
			if (other.getClanId() == actor.getClanId())
				continue;
			if (actor.getAllyId() != 0 && actor.getAllyId() == other.getAllyId())
				continue;
			if (!other.isPhantom() && !l2f.gameserver.Config.PHANTOM_AI_ATTACK_REALS && !other.getClan().isAtWarWith(actor.getClanId()))
				continue;
			double dist = actor.getDistance(other);
			if (dist < bestDist)
			{
				bestDist = dist;
				best = other;
			}
		}
		return best;
	}

	private static Player nearestWarFoe(Player actor)
	{
		if (actor.getClan() == null || actor.isInPeaceZone())
			return null;
		Player best = null;
		double bestDist = Double.MAX_VALUE;
		int seen = 0;
		for (Player other : World.getAroundPlayers(actor, 1200, 400))
		{
			if (other == null || other == actor || other.isAlikeDead() || other.getClan() == null)
				continue;
			if (++seen > 10)
				break;
			if (!actor.getClan().isAtWarWith(other.getClanId()))
				continue;
			if (!other.isPhantom() && !l2f.gameserver.Config.PHANTOM_AI_ATTACK_REALS)
				continue;
			Creature current = actor.getTarget() instanceof Creature ? (Creature) actor.getTarget() : null;
			if (current != null && current.isMonster() && !current.isDead() && actor.getCurrentHpPercents() > 50)
				return null;
			double dist = actor.getDistance(other);
			if (dist < bestDist)
			{
				bestDist = dist;
				best = other;
			}
		}
		return best;
	}
}
