package l2f.gameserver.phantom;

import java.util.List;
import java.util.Map.Entry;

import l2f.gameserver.Config;
import l2f.gameserver.ai.PhantomPlayerAI;
import l2f.gameserver.model.Creature;
import l2f.gameserver.model.GameObject;
import l2f.gameserver.model.Player;
import l2f.gameserver.utils.Location;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Slow hunting decisions: share the party leader's target, follow, flee when a fight turns bad,
 * and leave a spot whose monsters are the wrong level.
 */
public final class PhantomHunt
{
	private PhantomHunt()
	{
	}

	public static Creature prefer(Player actor, List<Creature> ordered, Creature fallback)
	{
		if (!Config.PHANTOM_AI_ENABLED || !Config.PHANTOM_AI_SMART_HUNT || actor == null || ordered == null || ordered.isEmpty())
			return fallback;

		int level = actor.getLevel();
		Creature best = null;
		int bestScore = Integer.MIN_VALUE;
		int limit = Math.min(30, ordered.size());
		for (int i = 0; i < limit; i++)
		{
			Creature creature = ordered.get(i);
			if (creature == null || creature.isDead() || !creature.isMonster())
				continue;
			int diff = creature.getLevel() - level;
			if (diff > 4 || diff < -8)
				continue;
			int score = 80 - Math.abs(diff) * 12 - i;
			if (diff >= -2 && diff <= 2)
				score += 20;
			if (score > bestScore)
			{
				bestScore = score;
				best = creature;
			}
		}
		return best != null ? best : fallback;
	}

	/**
	 * Called from the fast combat tick. Must stay cheap: no world scans.
	 * @return true when the combat AI should skip its own move this tick
	 */
	public static boolean onCombatTick(Player actor, PhantomPlayerAI ai)
	{
		if (!Config.PHANTOM_AI_ENABLED || actor == null || ai == null)
			return false;
		Mind mind = PhantomSocial.mindOf(actor);
		if (mind == null || actor.isInStoreMode() || actor.isAlikeDead())
			return false;

		if (PhantomLife.inCompetitive(actor))
		{
			PhantomLife.focus(actor, ai);
			return false;
		}
		PhantomClassRole.act(actor, ai);
		PhantomWar.onAttacked(actor, mind);

		if (Config.PHANTOM_AI_FLEE_HP > 0 && actor.isInCombat())
		{
			double hp = actor.getCurrentHpPercents();
			long now = System.currentTimeMillis();
			if (hp < Config.PHANTOM_AI_FLEE_HP && now - mind.lastFlee > 8000L)
			{
				mind.lastFlee = now;
				if (!actor.isCastingNow())
				{
					try
					{
						ai.usePotion(hp < 40 ? 4 : 0);
					}
					catch (Exception ignored)
					{
						// Missing potion skills should not kill the AI task.
					}
				}
				boolean scaryPlayer = actor.getTarget() != null && actor.getTarget().isPlayer() && mind.profile.getBravery() < 50;
				boolean veryLow = hp < Math.max(8, Config.PHANTOM_AI_FLEE_HP / 2);
				if ((scaryPlayer || veryLow) && actor.getTarget() != null)
				{
					ai.runAway(actor.getTarget().getLoc(), 2500);
					PhantomChat.ambient(actor, mind, "low_hp");
					PhantomLife.callAllies(actor, mind, "war");
					return true;
				}
			}
		}
		return followStep(actor, ai);
	}

	public static void consider(Player player, Mind mind)
	{
		if (!Config.PHANTOM_AI_SMART_HUNT || player == null || mind == null)
			return;
		PhantomPlayerAI ai = aiOf(player);
		if (ai == null || player.isInStoreMode() || player.isInOlympiadMode() || player.isInFightClub() || player.isAlikeDead() || PhantomSiege.isFighting(player))
			return;

		regroup(player, ai, mind);

		if (player.isInPeaceZone() || player.isInCombat() || player.isAttackingNow())
			return;

		GameObject target = player.getTarget();
		if (target != null && target.isMonster() && target.isCreature() && !((Creature) target).isDead())
		{
			mind.noTargetStreak = 0;
			return;
		}

		if (!"farming".equalsIgnoreCase(ai.getMood()))
			return;
		if (player.isInParty() && !player.getParty().isLeader(player))
			return;

		mind.noTargetStreak++;
		if (mind.noTargetStreak < 3)
			return;
		long now = System.currentTimeMillis();
		if (now - mind.lastSpot < 180000L)
			return;

		Location spot = pickSpot(player);
		if (spot == null || player.isInRangeZ(spot, 2500))
			return;

		mind.lastSpot = now;
		mind.noTargetStreak = 0;
		player.teleToLocation(spot.coordsRandomize(80, 200));
		ai.setMood("farming");
		PhantomChat.ambient(player, mind, "spot");
	}

	private static void regroup(Player player, PhantomPlayerAI ai, Mind mind)
	{
		if (!Config.PHANTOM_AI_PARTY || !player.isInParty())
			return;
		Player leader = player.getParty().getLeader();
		if (leader == null || leader == player || leader.isAlikeDead() || leader.isInStoreMode())
			return;

		if (leader.getAI() instanceof PhantomPlayerAI && !player.isInPeaceZone())
		{
			String mood = ((PhantomPlayerAI) leader.getAI()).getMood();
			if ("farming".equalsIgnoreCase(mood) && !"farming".equalsIgnoreCase(ai.getMood()))
				ai.setMood("farming");
		}

		if (player.isAttackingNow() || player.isCastingNow())
			return;
		if (player.isInRangeZ(leader, 1600))
		{
			shareTarget(player, leader);
			return;
		}

		long now = System.currentTimeMillis();
		if (!player.isInRangeZ(leader, 3200) && now - mind.lastSpot > 25000L)
		{
			mind.lastSpot = now;
			player.teleToLocation(leader.getLoc().coordsRandomize(60, 160));
			return;
		}
		ai.addTaskMove(leader.getLoc(), 180, true);
	}

	private static boolean followStep(Player actor, PhantomPlayerAI ai)
	{
		if (!Config.PHANTOM_AI_PARTY || !actor.isInParty() || actor.isInPeaceZone())
			return false;
		if (actor.isAttackingNow() || actor.isCastingNow())
			return false;
		if (!"farming".equalsIgnoreCase(ai.getMood()))
			return false;

		Player leader = actor.getParty().getLeader();
		if (leader == null || leader == actor || leader.isAlikeDead())
			return false;

		shareTarget(actor, leader);
		if (!actor.isInRangeZ(leader, 800) && actor.isInRangeZ(leader, 2200))
		{
			ai.addTaskMove(leader.getLoc(), 160, true);
			return true;
		}
		return false;
	}

	private static void shareTarget(Player actor, Player leader)
	{
		GameObject leaderTarget = leader.getTarget();
		if (leaderTarget == null || !leaderTarget.isCreature())
			return;
		Creature mob = (Creature) leaderTarget;
		if (!mob.isMonster() || mob.isDead() || !actor.isInRangeZ(leader, 1800))
			return;
		if (actor.getTarget() != mob)
			actor.setTarget(mob);
	}

	private static Location pickSpot(Player player)
	{
		if (Config.PHANTOM_AI_RETAIL_ROUTE)
		{
			RetailRoute.Zone zone = RetailRoute.forLevel(player.getLevel(), player.getObjectId());
			if (zone != null)
				return zone.location;
		}
		int level = player.getLevel();
		Location best = null;
		int bestGap = Integer.MAX_VALUE;
		for (Entry<Integer, Location> entry : PhantomPlayerAI.HUNTING_GROUNDS.entrySet())
		{
			int minLevel = entry.getKey().intValue();
			if (level < minLevel || level > minLevel + 12)
				continue;
			int gap = level - minLevel;
			if (gap < bestGap && entry.getValue() != null)
			{
				bestGap = gap;
				best = entry.getValue();
			}
		}
		return best;
	}

	private static PhantomPlayerAI aiOf(Player player)
	{
		if (player.getAI() instanceof PhantomPlayerAI)
			return (PhantomPlayerAI) player.getAI();
		return null;
	}
}
