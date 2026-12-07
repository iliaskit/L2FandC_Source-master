package l2f.gameserver.phantom;

import java.util.concurrent.CopyOnWriteArrayList;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import l2f.commons.threading.RunnableImpl;
import l2f.gameserver.Config;
import l2f.gameserver.ThreadPoolManager;
import l2f.gameserver.ai.PhantomPlayerAI;
import l2f.gameserver.model.GameObjectsStorage;
import l2f.gameserver.model.Player;
import l2f.gameserver.phantom.PhantomSupport.WindowLimiter;

/**
 * Slow social brain for phantoms. One shared ticker walks a slice of the population each second
 * so a few thousand bots do not each schedule their own task.
 * <p>
 * When {@link Config#PHANTOM_AI_ENABLED} is false nothing here runs and phantoms keep the old AI.
 */
public final class PhantomSocial
{
	private static final Logger _log = LoggerFactory.getLogger(PhantomSocial.class);
	private static final CopyOnWriteArrayList<Mind> MINDS = new CopyOnWriteArrayList<Mind>();
	private static volatile boolean _taskStarted;
	private static int _cursor;

	private PhantomSocial()
	{
	}

	public static void register(Player player)
	{
		if (!Config.PHANTOM_AI_ENABLED || player == null || !player.isPhantom())
			return;
		int objectId = player.getObjectId();
		for (Mind mind : MINDS)
		{
			if (mind.objectId == objectId)
				return;
		}
		Mind mind = new Mind(objectId);
		mind.nextThink = System.currentTimeMillis() + (objectId % Math.max(1000, Config.PHANTOM_AI_THINK_INTERVAL * 1000));
		MINDS.add(mind);
		ensureTask();
	}

	public static void unregister(int objectId)
	{
		MINDS.removeIf(mind -> mind.objectId == objectId);
		PhantomProfile.forget(objectId);
	}

	public static Mind mindOf(Player player)
	{
		if (player == null)
			return null;
		int objectId = player.getObjectId();
		for (Mind mind : MINDS)
		{
			if (mind.objectId == objectId)
				return mind;
		}
		return null;
	}

	public static int population()
	{
		return MINDS.size();
	}

	/**
	 * Fast-tick hook from {@link PhantomPlayerAI}. No-op when the feature is off.
	 * @return true if this tick already issued a move
	 */
	public static boolean onCombatTick(Player actor, PhantomPlayerAI ai)
	{
		if (!Config.PHANTOM_AI_ENABLED)
			return false;
		try
		{
			return PhantomHunt.onCombatTick(actor, ai);
		}
		catch (Exception e)
		{
			return false;
		}
	}

	private static void ensureTask()
	{
		if (_taskStarted)
			return;
		synchronized (PhantomSocial.class)
		{
			if (_taskStarted)
				return;
			_taskStarted = true;
			ThreadPoolManager.getInstance().scheduleAtFixedRate(new RunnableImpl()
			{
				@Override
				public void runImpl()
				{
					tick();
				}
			}, 1000L, 1000L);
			_log.info("Phantom AI social ticker started.");
		}
	}

	private static void tick()
	{
		if (!Config.PHANTOM_AI_ENABLED || MINDS.isEmpty())
			return;

		int size = MINDS.size();
		int budget = Config.PHANTOM_AI_THINKS_PER_SECOND;
		if (budget < 1)
			budget = 1;
		if (budget > size)
			budget = size;

		int start = _cursor;
		if (start < 0 || start >= size)
			start = 0;

		long now = System.currentTimeMillis();
		for (int i = 0; i < budget; i++)
		{
			int index = (start + i) % size;
			Mind mind;
			try
			{
				mind = MINDS.get(index);
			}
			catch (IndexOutOfBoundsException e)
			{
				break;
			}
			if (mind != null && now >= mind.nextThink)
				mind.think(now);
		}
		int next = size == 0 ? 0 : (start + budget) % size;
		_cursor = next;
	}

	public static final class Mind
	{
		public final int objectId;
		public final PhantomProfile profile;
		public final WindowLimiter llm;
		public volatile long nextThink;
		public long lastChat;
		public long lastReply;
		public long lastShout;
		public long lastTrade;
		public long lastParty;
		public long lastFlee;
		public long lastSpot;
		public long lastGear;
		public long lastClan;
		public long lastWar;
		public long lastSiege;
		public long lastOly;
		public long lastEvent;
		public long lastProgress;
		public String goal = "farm";
		public String llmPlan = "";
		public long lastPlanAsk;
		public long storeUntil;
		public int noTargetStreak;

		Mind(int objectId)
		{
			this.objectId = objectId;
			this.profile = PhantomProfile.of(objectId);
			int perBot = Math.max(0, Config.PHANTOM_LLM_MAX_CALLS_PER_BOT_PER_MINUTE);
			this.llm = new WindowLimiter(perBot, 60_000L);
		}

		void think(long now)
		{
			int interval = Math.max(3, Config.PHANTOM_AI_THINK_INTERVAL) * 1000;
			nextThink = now + interval;
			try
			{
				Player player = GameObjectsStorage.getPlayer(objectId);
				if (player == null || !player.isOnline() || player.isLogoutStarted() || player.isAlikeDead() || player.isTeleporting())
					return;
				if (!player.isPhantom() || player.isDeleted())
				{
					unregister(objectId);
					return;
				}

				if (PhantomLlmClient.isActive() && System.currentTimeMillis() - lastPlanAsk > 180000L)
				{
					lastPlanAsk = System.currentTimeMillis();
					PhantomLlmClient.requestPlan(this, "level " + player.getLevel() + " class " + player.getClassId().getName());
				}
				PhantomLife.Goal goalNow = PhantomLife.choose(player, this);
				if (PhantomLife.inCompetitive(player))
				{
					if (player.getAI() instanceof PhantomPlayerAI)
						PhantomLife.focus(player, (PhantomPlayerAI) player.getAI());
					return;
				}

				PhantomProgress.consider(player, this);
				PhantomClan.consider(player, this);
				PhantomWar.consider(player, this);
				PhantomSiege.consider(player, this);
				PhantomOlympiad.consider(player, this);
				PhantomEvents.consider(player, this);
				PhantomGear.consider(player, this);
				PhantomParty.consider(player, this);
				PhantomTrade.consider(player, this);
				PhantomHunt.consider(player, this);
				if (!player.isInCombat() && !player.isInStoreMode())
				{
					String context = PhantomLife.chatContext(goalNow);
					if ("hunt".equals(context) && !player.isInParty() && profile.likesToLead())
						context = "lfg";
					PhantomChat.ambient(player, this, context);
				}
			}
			catch (Exception e)
			{
				_log.warn("Phantom social think failed for objId " + objectId + ": " + e.toString());
			}
		}

	}
}
