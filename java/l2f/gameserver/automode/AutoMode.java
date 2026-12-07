package l2f.gameserver.automode;

import java.util.Calendar;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import l2f.commons.threading.RunnableImpl;
import l2f.gameserver.Config;
import l2f.gameserver.ThreadPoolManager;
import l2f.gameserver.ai.CtrlIntention;
import l2f.gameserver.handler.items.IItemHandler;
import l2f.gameserver.model.Creature;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.Skill;
import l2f.gameserver.model.Skill.SkillType;
import l2f.gameserver.model.World;
import l2f.gameserver.model.Zone;
import l2f.gameserver.model.items.ItemInstance;
import l2f.gameserver.network.serverpackets.ShowBoard;
import l2f.gameserver.phantom.PhantomQuestGuide;
import l2f.gameserver.phantom.RetailRoute;
import l2f.gameserver.utils.Location;

/**
 * Opt-in helper for a real player. It hunts a level-appropriate zone, uses potions,
 * and can start a supported quest. It never attacks players and it stops in PvP, sieges, and Olympiad.
 */
public final class AutoMode
{
	private static final Map<Integer, Session> SESSIONS = new ConcurrentHashMap<Integer, Session>();
	private static volatile boolean _started;

	private AutoMode()
	{
	}

	public static boolean isEnabled()
	{
		return Config.AUTO_MODE_ENABLED;
	}

	public static Session session(Player player)
	{
		if (player == null)
			return null;
		Session session = SESSIONS.get(Integer.valueOf(player.getObjectId()));
		if (session == null)
		{
			session = new Session(player.getObjectId());
			Session raced = SESSIONS.putIfAbsent(Integer.valueOf(player.getObjectId()), session);
			if (raced != null)
				session = raced;
		}
		return session;
	}

	public static void toggle(Player player, String flag)
	{
		if (!ensure(player))
			return;
		Session session = session(player);
		if ("hunt".equals(flag))
			session.hunt = !session.hunt;
		else if ("loot".equals(flag))
			session.loot = !session.loot;
		else if ("pot".equals(flag) || "pots".equals(flag))
			session.pots = !session.pots;
		else if ("buff".equals(flag) || "buffs".equals(flag))
			session.buffs = !session.buffs;
		else if ("restock".equals(flag))
			session.restock = !session.restock;
		else if ("quest".equals(flag))
			session.quest = !session.quest;
		else if ("on".equals(flag))
		{
			session.hunt = true;
			session.loot = true;
			session.pots = true;
		}
		else if ("off".equals(flag))
		{
			session.hunt = false;
			session.active = false;
		}
		session.active = session.hunt || session.quest;
		if (session.loot)
			player.setAutoLoot(true);
		if (session.active)
			ensureTask();
		player.sendMessage(statusLine(session));
	}

	public static String statusLine(Player player)
	{
		return statusLine(session(player));
	}

	public static String page(Player player)
	{
		Session session = session(player);
		StringBuilder html = new StringBuilder(1200);
		html.append("<html><body><center><font color=\"LEVEL\">Auto mode</font></center><br>");
		html.append("Opt-in hunting for a short session. It stops during a flag, a siege, or Olympiad.<br>");
		html.append(statusLine(session)).append("<br>");
		html.append("<a action=\"bypass -h user_auto on\">Turn hunting on</a><br>");
		html.append("<a action=\"bypass -h user_auto off\">Turn hunting off</a><br>");
		html.append("<a action=\"bypass -h user_auto hunt\">Toggle hunt</a><br>");
		html.append("<a action=\"bypass -h user_auto loot\">Toggle auto-loot</a><br>");
		html.append("<a action=\"bypass -h user_auto pot\">Toggle potions</a><br>");
		html.append("<a action=\"bypass -h user_auto buff\">Toggle buffs</a><br>");
		html.append("<a action=\"bypass -h user_auto restock\">Toggle town restock</a><br>");
		html.append("<a action=\"bypass -h user_auto quest\">Toggle quest help</a><br>");
		html.append("</body></html>");
		return html.toString();
	}

	public static void showBoard(Player player)
	{
		ShowBoard.separateAndSend(page(player).replace("user_auto", "_bbsauto"), player);
	}

	private static String statusLine(Session session)
	{
		return "Hunt " + on(session.hunt) + ", loot " + on(session.loot) + ", potions " + on(session.pots) + ", buffs " + on(session.buffs) + ", restock " + on(session.restock) + ", quest " + on(session.quest) + ".";
	}

	private static String on(boolean value)
	{
		return value ? "on" : "off";
	}

	private static boolean ensure(Player player)
	{
		if (!Config.AUTO_MODE_ENABLED)
		{
			player.sendMessage("Auto mode is disabled on this server.");
			return false;
		}
		if (player.isPhantom())
		{
			player.sendMessage("Auto mode is for real players.");
			return false;
		}
		if (Config.AUTO_MODE_PREMIUM_ONLY && !player.hasBonus())
		{
			player.sendMessage("Auto mode is limited to premium accounts.");
			return false;
		}
		return true;
	}

	private static void ensureTask()
	{
		if (_started)
			return;
		synchronized (AutoMode.class)
		{
			if (_started)
				return;
			_started = true;
			ThreadPoolManager.getInstance().scheduleAtFixedRate(new RunnableImpl()
			{
				@Override
				public void runImpl()
				{
					tick();
				}
			}, 2000L, 2000L);
		}
	}

	private static void tick()
	{
		for (Session session : SESSIONS.values())
		{
			if (!session.active)
				continue;
			try
			{
				session.tick();
			}
			catch (Exception ignored)
			{
				session.active = false;
			}
		}
	}

	public static final class Session
	{
		final int objectId;
		boolean active;
		boolean hunt;
		boolean loot;
		boolean pots;
		boolean buffs;
		boolean restock;
		boolean quest;
		long usedMs;
		int day = -1;
		long restockUntil;
		long lastQuestMsg;
		long lastBuff;
		String zoneName = "";

		Session(int objectId)
		{
			this.objectId = objectId;
		}

		void tick()
		{
			Player player = l2f.gameserver.model.GameObjectsStorage.getPlayer(objectId);
			if (player == null || !player.isOnline() || player.isDead() || player.isAlikeDead())
				return;
			rollDay();
			if (Config.AUTO_MODE_MAX_HOURS > 0 && usedMs >= Config.AUTO_MODE_MAX_HOURS * 3600000L)
			{
				active = false;
				hunt = false;
				player.sendMessage("Auto mode reached the daily hour limit.");
				return;
			}
			if (blocked(player))
			{
				active = false;
				hunt = false;
				player.sendMessage("Auto mode stopped because of PvP, a siege, or Olympiad.");
				return;
			}
			usedMs += 2000L;
			if (loot)
				player.setAutoLoot(true);
			if (pots)
				drink(player);
			long now = System.currentTimeMillis();
			if (buffs && Config.AUTO_MODE_SCHEME_BUFFER && now - lastBuff > 60000L && player.getEffectList().getAllFirstEffects().length < 5 && !player.isInCombat())
			{
				lastBuff = now;
				l2f.gameserver.utils.Util.communityNextPage(player, "_bbsbufferbypass_giveBuffSet figher 0 0");
			}
			if (quest && now - lastQuestMsg > 60000L)
			{
				lastQuestMsg = now;
				player.sendMessage(PhantomQuestGuide.advance(player));
			}
			if (!hunt)
				return;
			if (restock && needsSupplies(player) && restockUntil < System.currentTimeMillis())
			{
				player.sendMessage("Auto mode is pausing in town so you can restock shots and potions.");
				player.teleToLocation(new Location(83375, 147953, -3401));
				restockUntil = System.currentTimeMillis() + 180000L;
				return;
			}
			if (restockUntil > System.currentTimeMillis())
				return;
			RetailRoute.Zone zone = pickZone(player);
			if (zone == null)
				return;
			zoneName = zone.name;
			if (Config.AUTO_MODE_ALLOW_TELEPORT && player.getReflectionId() == 0 && !player.isInRangeZ(zone.location, 2500) && !player.isInCombat())
			{
				player.teleToLocation(zone.location);
				return;
			}
			Creature mob = nearestMob(player);
			if (mob == null)
				return;
			if (player.getTarget() != mob)
				player.setTarget(mob);
			player.getAI().setIntention(CtrlIntention.AI_INTENTION_ATTACK, mob);
		}

		private void rollDay()
		{
			int today = Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
			if (day != today)
			{
				day = today;
				usedMs = 0L;
			}
		}

		private boolean blocked(Player player)
		{
			if (player.isInOlympiadMode() || player.getOlympiadGame() != null || player.isInFightClub())
				return true;
			if (player.getPvpFlag() > 0 || player.getKarma() > 0)
				return true;
			if (player.isInZone(Zone.ZoneType.SIEGE))
				return true;
			if (player.getTarget() instanceof Player)
				return true;
			return false;
		}

		private boolean needsSupplies(Player player)
		{
			long shots = player.getInventory().getCountOf(1835) + player.getInventory().getCountOf(1463) + player.getInventory().getCountOf(1464) + player.getInventory().getCountOf(1465) + player.getInventory().getCountOf(1466) + player.getInventory().getCountOf(1467);
			long pots = player.getInventory().getCountOf(1061) + player.getInventory().getCountOf(1539);
			return shots < 30 && pots < 5;
		}

		private RetailRoute.Zone pickZone(Player player)
		{
			if ("*".equals(Config.AUTO_MODE_ZONES) || Config.AUTO_MODE_ZONES.isEmpty())
				return RetailRoute.forLevel(player.getLevel(), objectId);
			String[] names = Config.AUTO_MODE_ZONES.split(",");
			for (int i = 0; i < names.length; i++)
			{
				RetailRoute.Zone zone = RetailRoute.byName(names[i]);
				if (zone != null && zone.fits(player.getLevel()))
					return zone;
			}
			return null;
		}

		private Creature nearestMob(Player player)
		{
			Creature best = null;
			double bestDist = Double.MAX_VALUE;
			int seen = 0;
			for (Creature creature : World.getAroundCharacters(player, 1200, 300))
			{
				if (creature == null || !creature.isMonster() || creature.isDead() || creature.isRaid())
					continue;
				int diff = creature.getLevel() - player.getLevel();
				if (diff > 4 || diff < -8)
					continue;
				if (++seen > 20)
					break;
				double dist = player.getDistance(creature);
				if (dist < bestDist)
				{
					bestDist = dist;
					best = creature;
				}
			}
			return best;
		}

		private void drink(Player player)
		{
			if (player.getCurrentHpPercents() > 50 && player.getCurrentMpPercents() > 40)
				return;
			for (Skill skill : player.getAllSkillsArray())
			{
				if (skill == null || !skill.isActive())
					continue;
				if (player.getCurrentHpPercents() <= 50 && (skill.getSkillType() == SkillType.HEAL || skill.getSkillType() == SkillType.HEAL_PERCENT))
				{
					player.getAI().setIntention(CtrlIntention.AI_INTENTION_CAST, skill, player);
					return;
				}
			}
			int itemId = player.getCurrentHpPercents() <= 50 ? 1539 : 728;
			ItemInstance item = player.getInventory().getItemByItemId(itemId);
			if (item == null)
				item = player.getInventory().getItemByItemId(1061);
			if (item == null)
				return;
			IItemHandler handler = item.getTemplate().getHandler();
			if (handler != null && handler != IItemHandler.NULL)
				handler.useItem(player, item, false);
		}
	}
}
