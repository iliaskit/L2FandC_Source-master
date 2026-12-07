package l2f.gameserver.phantom;

import l2f.gameserver.Config;
import l2f.gameserver.ai.PhantomPlayerAI;
import l2f.gameserver.model.Creature;
import l2f.gameserver.model.Party;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.Skill;
import l2f.gameserver.model.Skill.SkillType;

/**
 * Party jobs on top of the existing attack AI: tanks pull, healers heal, buffers buff, damage assists.
 */
public final class PhantomClassRole
{
	private PhantomClassRole()
	{
	}

	public static void act(Player actor, PhantomPlayerAI ai)
	{
		if (!Config.PHANTOM_AI_ENABLED || !Config.PHANTOM_AI_CLASS_ROLE || actor == null || ai == null)
			return;
		if (actor.isDead() || actor.isCastingNow() || !actor.isInParty())
			return;

		try
		{
			PhantomRole role = PhantomRole.of(actor);
			if (role == PhantomRole.TANK)
				tank(actor, ai);
			else if (role == PhantomRole.HEALER)
				heal(actor, ai);
			else if (isBuffer(actor))
				buff(actor, ai);
			else
				assist(actor);

			if (actor.getInventory().getCountOf(1467) > 0 || actor.getInventory().getCountOf(3948) > 0)
				ai.activateShots();
		}
		catch (Exception ignored)
		{
			// A missing skill must not stop the combat tick.
		}
	}

	private static boolean isBuffer(Player actor)
	{
		switch (actor.getClassId())
		{
			case prophet:
			case hierophant:
			case warcryer:
			case doomcryer:
			case overlord:
			case dominator:
			case swordSinger:
			case swordMuse:
			case bladedancer:
			case spectralDancer:
				return true;
			default:
				return false;
		}
	}

	private static void tank(Player actor, PhantomPlayerAI ai)
	{
		Party party = actor.getParty();
		for (Player member : party.getMembers())
		{
			if (member == null || member == actor || member.isDead())
				continue;
			if (!(member.getTarget() instanceof Creature))
				continue;
			Creature mob = (Creature) member.getTarget();
			if (!mob.isMonster() || mob.isDead())
				continue;
			if (mob.getTarget() == actor)
				continue;
			Skill pull = firstSkill(actor, SkillType.AGGRESSION);
			if (pull == null)
				pull = actor.getAvailableSkill(28);
			if (pull != null && actor.getDistance(mob) < 900)
			{
				ai.addTaskCast(mob, pull, null, true, false);
				return;
			}
		}
	}

	private static void heal(Player actor, PhantomPlayerAI ai)
	{
		Player lowest = null;
		double lowestHp = 80;
		for (Player member : actor.getParty().getMembers())
		{
			if (member == null || member.isDead())
				continue;
			double hp = member.getCurrentHpPercents();
			if (hp < lowestHp)
			{
				lowestHp = hp;
				lowest = member;
			}
		}
		if (lowest == null)
			return;
		Skill heal = firstSkill(actor, SkillType.HEAL, SkillType.HEAL_PERCENT, SkillType.CHAIN_HEAL);
		if (heal != null && actor.getDistance(lowest) < 900)
			ai.addTaskCast(lowest, heal, null, true, false);
	}

	private static void buff(Player actor, PhantomPlayerAI ai)
	{
		if (actor.isInCombat())
			return;
		Skill buff = firstSkill(actor, SkillType.BUFF);
		if (buff == null)
			return;
		for (Player member : actor.getParty().getMembers())
		{
			if (member == null || member.isDead())
				continue;
			if (member.getEffectList().getEffectsBySkillId(buff.getId()) != null && !member.getEffectList().getEffectsBySkillId(buff.getId()).isEmpty())
				continue;
			if (actor.getDistance(member) < 900)
			{
				ai.addTaskCast(member, buff, null, true, false);
				return;
			}
		}
	}

	private static void assist(Player actor)
	{
		Player leader = actor.getParty().getLeader();
		if (leader == null || leader == actor || !(leader.getTarget() instanceof Creature))
			return;
		Creature mob = (Creature) leader.getTarget();
		if (mob.isMonster() && !mob.isDead() && actor.getTarget() != mob && actor.getDistance(leader) < 1500)
			actor.setTarget(mob);
	}

	private static Skill firstSkill(Player actor, SkillType... types)
	{
		for (Skill skill : actor.getAllSkillsArray())
		{
			if (skill == null || !skill.isActive())
				continue;
			for (int i = 0; i < types.length; i++)
			{
				if (skill.getSkillType() == types[i])
					return skill;
			}
		}
		return null;
	}
}
