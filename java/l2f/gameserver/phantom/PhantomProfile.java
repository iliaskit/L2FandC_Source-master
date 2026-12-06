package l2f.gameserver.phantom;

import java.util.concurrent.ConcurrentHashMap;

import l2f.gameserver.model.Player;

/**
 * Stable personality for a phantom. Derived from the character object id so it survives restarts
 * without a schema change and stays the same for the life of that character.
 */
public final class PhantomProfile
{
	public enum Tone
	{
		CASUAL,
		FORMAL,
		COCKY,
		SHY,
		MERCHANT,
		GRUFF
	}

	public enum PlayStyle
	{
		FARMER,
		SOCIAL,
		MERCHANT,
		LEADER,
		SUPPORT
	}

	private static final ConcurrentHashMap<Integer, PhantomProfile> CACHE = new ConcurrentHashMap<Integer, PhantomProfile>();

	private final int _objectId;
	private final Tone _tone;
	private final PlayStyle _playStyle;
	private final int _chattiness;
	private final int _bravery;
	private final int _greed;

	private PhantomProfile(int objectId)
	{
		_objectId = objectId;
		_tone = Tone.values()[Math.floorMod(objectId, Tone.values().length)];
		_playStyle = PlayStyle.values()[Math.floorMod(objectId / 3, PlayStyle.values().length)];
		_chattiness = 15 + Math.floorMod(objectId, 71);
		_bravery = 10 + Math.floorMod(objectId / 5, 81);
		_greed = 10 + Math.floorMod(objectId / 9, 81);
	}

	public static PhantomProfile of(Player player)
	{
		if (player == null)
			return new PhantomProfile(0);
		return of(player.getObjectId());
	}

	public static PhantomProfile of(int objectId)
	{
		PhantomProfile existing = CACHE.get(Integer.valueOf(objectId));
		if (existing != null)
			return existing;
		PhantomProfile created = new PhantomProfile(objectId);
		PhantomProfile raced = CACHE.putIfAbsent(Integer.valueOf(objectId), created);
		return raced == null ? created : raced;
	}

	public static void forget(int objectId)
	{
		CACHE.remove(Integer.valueOf(objectId));
	}

	public int getObjectId()
	{
		return _objectId;
	}

	public Tone getTone()
	{
		return _tone;
	}

	public PlayStyle getPlayStyle()
	{
		return _playStyle;
	}

	/** 15-85. Higher talks more. */
	public int getChattiness()
	{
		return _chattiness;
	}

	/** 10-90. Higher stays in a fight. */
	public int getBravery()
	{
		return _bravery;
	}

	/** 10-90. Higher marks prices up and sells more. */
	public int getGreed()
	{
		return _greed;
	}

	public int getLeadership()
	{
		int base = _playStyle == PlayStyle.LEADER ? 72 : _playStyle == PlayStyle.SOCIAL ? 48 : 28;
		return Math.min(100, base + _bravery / 5);
	}

	public boolean likesToLead()
	{
		return _playStyle == PlayStyle.LEADER || getLeadership() >= 60;
	}

	public boolean likesToTrade()
	{
		return _playStyle == PlayStyle.MERCHANT || _greed >= 55;
	}
}
