package l2f.gameserver.phantom;

import l2f.gameserver.utils.Location;

/**
 * High Five leveling bands. Names are stable so auto mode can allow or block a zone by name.
 */
public final class RetailRoute
{
	public static final class Zone
	{
		public final String name;
		public final int minLevel;
		public final int maxLevel;
		public final Location location;

		public Zone(String name, int minLevel, int maxLevel, Location location)
		{
			this.name = name;
			this.minLevel = minLevel;
			this.maxLevel = maxLevel;
			this.location = location;
		}

		public boolean fits(int level)
		{
			return level >= minLevel && level <= maxLevel;
		}
	}

	private static final Zone[] ZONES = new Zone[]
	{
		new Zone("Talking Island", 1, 20, new Location(-95336, 240478, -3264)),
		new Zone("Elven Village", 1, 20, new Location(50953, 42105, -3480)),
		new Zone("Dark Forest", 1, 20, new Location(-22224, 14168, -3232)),
		new Zone("Immortal Plateau", 8, 22, new Location(-10983, -117484, -2464)),
		new Zone("Ruins of Agony", 15, 25, new Location(-42628, 119766, -3528)),
		new Zone("Spider Nest", 16, 28, new Location(-61095, 75104, -3383)),
		new Zone("Execution Grounds", 25, 36, new Location(50568, 152408, -2656)),
		new Zone("Cruma Marshlands", 25, 40, new Location(5106, 126916, -3664)),
		new Zone("Death Pass", 35, 46, new Location(67933, 117045, -3544)),
		new Zone("Ivory Tower Crater", 40, 52, new Location(85391, 16228, -3640)),
		new Zone("Alligator Island", 40, 52, new Location(115583, 192261, -3488)),
		new Zone("Forest of Mirrors", 40, 56, new Location(142065, 81300, -3000)),
		new Zone("Cemetery", 50, 61, new Location(167047, 20304, -3328)),
		new Zone("Enchanted Valley", 45, 58, new Location(124904, 61992, -3973)),
		new Zone("Blazing Swamp", 65, 72, new Location(155310, -16339, -3320)),
		new Zone("Wall of Argos", 68, 76, new Location(165054, -47861, -3560)),
		new Zone("Hot Springs", 73, 80, new Location(144880, -113468, -2560)),
		new Zone("Varka Silenos", 77, 82, new Location(125740, -40864, -3736)),
		new Zone("Isle of Prayer", 78, 84, new Location(145159, 189247, -3756)),
		new Zone("Frozen Labyrinth", 53, 76, new Location(113903, -108752, -884)),
		new Zone("Den of Evil", 81, 85, new Location(68693, -110438, -1946))
	};

	private RetailRoute()
	{
	}

	public static Zone[] all()
	{
		return ZONES;
	}

	public static Zone forLevel(int level, int salt)
	{
		Zone fallback = ZONES[0];
		int matches = 0;
		for (int i = 0; i < ZONES.length; i++)
		{
			if (ZONES[i].fits(level))
				matches++;
		}
		if (matches == 0)
		{
			for (int i = ZONES.length - 1; i >= 0; i--)
			{
				if (ZONES[i].minLevel <= level)
					return ZONES[i];
			}
			return fallback;
		}
		int pick = Math.floorMod(salt, matches);
		for (int i = 0; i < ZONES.length; i++)
		{
			if (!ZONES[i].fits(level))
				continue;
			if (pick == 0)
				return ZONES[i];
			pick--;
		}
		return fallback;
	}

	public static Zone byName(String name)
	{
		if (name == null)
			return null;
		for (int i = 0; i < ZONES.length; i++)
		{
			if (ZONES[i].name.equalsIgnoreCase(name.trim()))
				return ZONES[i];
		}
		return null;
	}
}
