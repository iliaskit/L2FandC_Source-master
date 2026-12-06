package l2f.gameserver.phantom;

import l2f.gameserver.model.PhantomPlayers;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.base.ClassType2;
import l2f.gameserver.templates.item.WeaponTemplate.WeaponType;

/**
 * Party role used when phantoms build a group. Weapon choice wins over the broad class type
 * so archers are not treated as generic rogues.
 */
public enum PhantomRole
{
	TANK,
	HEALER,
	MAGE,
	ARCHER,
	ROGUE,
	MELEE;

	public static PhantomRole of(Player player)
	{
		if (player == null)
			return MELEE;

		WeaponType weapon = PhantomPlayers.getAppropreateWeaponType(player);
		if (weapon == WeaponType.BOW || weapon == WeaponType.CROSSBOW)
			return ARCHER;

		ClassType2 type = player.getClassId().getType2();
		if (type == null)
			return MELEE;

		switch (type)
		{
			case Knight:
				return TANK;
			case Healer:
				return HEALER;
			case Wizard:
			case Summoner:
			case Enchanter:
				return MAGE;
			case Rogue:
				return ROGUE;
			default:
				return MELEE;
		}
	}

	public boolean isDamage()
	{
		return this == MAGE || this == ARCHER || this == ROGUE || this == MELEE;
	}
}
