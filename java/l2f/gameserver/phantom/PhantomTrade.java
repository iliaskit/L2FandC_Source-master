package l2f.gameserver.phantom;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import l2f.commons.math.SafeMath;
import l2f.commons.util.Rnd;
import l2f.gameserver.Config;
import l2f.gameserver.ThreadPoolManager;
import l2f.gameserver.ai.PhantomPlayerAI;
import l2f.gameserver.model.Creature;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.Request;
import l2f.gameserver.model.Request.L2RequestType;
import l2f.gameserver.model.World;
import l2f.gameserver.model.entity.CCPHelpers.itemLogs.ItemActionType;
import l2f.gameserver.model.entity.CCPHelpers.itemLogs.ItemLogHandler;
import l2f.gameserver.model.items.ItemInstance;
import l2f.gameserver.model.items.TradeItem;
import l2f.gameserver.network.serverpackets.PrivateStoreMsgSell;
import l2f.gameserver.network.serverpackets.SendTradeDone;
import l2f.gameserver.network.serverpackets.SendTradeRequest;
import l2f.gameserver.network.serverpackets.SystemMessage2;
import l2f.gameserver.network.serverpackets.TradeOtherAdd;
import l2f.gameserver.network.serverpackets.TradeOwnAdd;
import l2f.gameserver.network.serverpackets.TradePressOtherOk;
import l2f.gameserver.network.serverpackets.TradeStart;
import l2f.gameserver.network.serverpackets.TradeUpdate;
import l2f.gameserver.network.serverpackets.components.ChatType;
import l2f.gameserver.network.serverpackets.components.SystemMsg;
import l2f.gameserver.templates.item.ItemTemplate;
import l2f.gameserver.utils.ItemActionLog;
import l2f.gameserver.utils.ItemStateLog;
import l2f.gameserver.utils.Log;
import l2f.gameserver.utils.TradeHelper;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Private stores and the trade window. Phantoms sell spare gear, buy an upgrade they can afford,
 * and answer real players. Prices follow reference value, not a full economy.
 */
public final class PhantomTrade
{
	private PhantomTrade()
	{
	}

	public static void onTradeRequested(Player phantom, Player requestor)
	{
		if (!Config.PHANTOM_AI_ENABLED || !Config.PHANTOM_AI_TRADE || phantom == null || !phantom.isPhantom() || requestor == null)
			return;
		ThreadPoolManager.getInstance().schedule(() -> answerRequest(phantom, requestor), 800L + Rnd.get(2200));
	}

	/** Trade window is already open (GM invisible trade, or a phantom who just accepted). */
	public static void onTradeOpened(Player phantom, Player partner)
	{
		if (!Config.PHANTOM_AI_ENABLED || !Config.PHANTOM_AI_TRADE || phantom == null || partner == null)
			return;
		ThreadPoolManager.getInstance().schedule(() -> watch(phantom, partner, 6), 1500L);
	}

	public static void onChatInterest(Player phantom, Player speaker, Mind mind)
	{
		if (!Config.PHANTOM_AI_TRADE || phantom == null || speaker == null || mind == null)
			return;
		if (phantom.isInCombat() || phantom.isInStoreMode() || !phantom.isInPeaceZone())
			return;
		long now = System.currentTimeMillis();
		if (now - mind.lastTrade < 20000L)
			return;
		if (PhantomGear.findSurplus(phantom) == null)
		{
			PhantomChat.tell(phantom, speaker, PhantomLines.line(mind.profile.getTone(), "trade_no", speaker.getName()));
			mind.lastTrade = now;
			return;
		}
		if (!phantom.isInRangeZ(speaker, Creature.INTERACTION_DISTANCE))
		{
			if (phantom.isInRangeZ(speaker, 1500) && phantom.getAI() instanceof PhantomPlayerAI)
				((PhantomPlayerAI) phantom.getAI()).addTaskMove(speaker.getLoc(), 40, true);
			PhantomChat.tell(phantom, speaker, PhantomLines.line(mind.profile.getTone(), "trade_open", speaker.getName()));
			mind.lastTrade = now;
			return;
		}
		if (propose(phantom, speaker))
			mind.lastTrade = now;
	}

	public static void consider(Player player, Mind mind)
	{
		if (!Config.PHANTOM_AI_TRADE || player == null || mind == null)
			return;
		if (player.isInOlympiadMode() || player.isAlikeDead())
			return;

		long now = System.currentTimeMillis();
		if (player.isInStoreMode())
		{
			if (now >= mind.storeUntil)
				closeStore(player, mind);
			else if (Rnd.chance(4))
				PhantomChat.ambient(player, mind, "trade_open");
			return;
		}

		if (player.isInCombat() || player.isInParty() || !player.isInPeaceZone())
			return;
		if (now - mind.lastTrade < 40000L)
			return;
		if (!mind.profile.likesToTrade() && !Rnd.chance(6))
			return;

		if (tryBuyUpgrade(player, mind))
		{
			mind.lastTrade = now;
			return;
		}

		if (Config.PHANTOM_AI_PRIVATE_STORE && Config.ALLOW_PRIVATE_STORES && openStore(player, mind))
		{
			mind.lastTrade = now;
			return;
		}

		Player partner = nearbyTrader(player);
		if (partner != null && propose(player, partner))
			mind.lastTrade = now;
	}

	public static void closeStore(Player player, Mind mind)
	{
		if (player == null || !player.isInStoreMode())
			return;
		TradeHelper.cancelStore(player);
		if (player.isSitting())
			player.standUp();
		player.broadcastCharInfo();
		if (mind != null)
		{
			mind.storeUntil = 0L;
			mind.lastTrade = System.currentTimeMillis();
		}
		if (player.getAI() instanceof PhantomPlayerAI)
		{
			PhantomPlayerAI ai = (PhantomPlayerAI) player.getAI();
			ai.setMood("");
			if (player.isInPeaceZone())
				ai.startRoamingInTown();
		}
	}

	/**
	 * Completes a trade both sides have already confirmed. Safe to call twice; the second call no-ops.
	 * Also used by {@code TradeDone} so a phantom confirming last cannot leave the window stuck.
	 */
	public static void finishTrade(Player actor, Player partner)
	{
		if (actor == null || partner == null)
			return;
		Request request = actor.getRequest();
		if (request == null || request != partner.getRequest() || !request.isTypeOf(L2RequestType.TRADE))
			return;

		synchronized (request)
		{
			if (!request.isInProgress() || !request.isConfirmed(actor) || !request.isConfirmed(partner))
				return;

			List<TradeItem> listActor = actor.getTradeList();
			List<TradeItem> listPartner = partner.getTradeList();
			if (listActor == null || listPartner == null)
			{
				request.done();
				actor.sendPacket(SendTradeDone.FAIL);
				partner.sendPacket(SendTradeDone.FAIL);
				return;
			}
			Player first = actor.getObjectId() < partner.getObjectId() ? actor : partner;
			Player second = first == actor ? partner : actor;
			boolean success = false;

			first.getInventory().writeLock();
			second.getInventory().writeLock();
			try
			{
				if (canGive(actor, partner, listActor) && canGive(partner, actor, listPartner))
				{
					List<ItemActionLog> logs = new ArrayList<ItemActionLog>((listActor.size() + listPartner.size()) * 2);
					moveAll(actor, partner, listActor, logs);
					moveAll(partner, actor, listPartner, logs);
					Log.logItemActions(actor.toString() + " Trade With " + partner.toString(), logs);
					actor.sendPacket(SystemMsg.YOUR_TRADE_WAS_SUCCESSFUL);
					partner.sendPacket(SystemMsg.YOUR_TRADE_WAS_SUCCESSFUL);
					ItemLogHandler.getInstance().addLog(actor, partner, listPartner, listActor, ItemActionType.TRADE);
					success = true;
				}
			}
			catch (Exception e)
			{
				success = false;
			}
			finally
			{
				second.getInventory().writeUnlock();
				first.getInventory().writeUnlock();
				request.done();
				actor.sendPacket(success ? SendTradeDone.SUCCESS : SendTradeDone.FAIL);
				partner.sendPacket(success ? SendTradeDone.SUCCESS : SendTradeDone.FAIL);
			}
		}
	}

	private static boolean openStore(Player player, Mind mind)
	{
		if (!TradeHelper.checksIfCanOpenStore(player, Player.STORE_PRIVATE_SELL))
			return false;

		List<TradeItem> sell = new CopyOnWriteArrayList<TradeItem>();
		for (ItemInstance item : PhantomGear.collectSurplus(player, 5))
		{
			long price = storePrice(item, mind);
			TradeItem trade = new TradeItem(item);
			trade.setCount(item.isStackable() ? Math.min(item.getCount(), 10L) : 1L);
			trade.setOwnersPrice(price);
			sell.add(trade);
		}
		if (sell.isEmpty())
			return false;

		String title = PhantomSupport.sanitize(PhantomLines.line(mind.profile.getTone(), "trade_open", null), 29);
		player.setSellStoreName(title.isEmpty() ? "Selling" : title);
		player.setSellList(false, sell);
		player.setPrivateStoreType(Player.STORE_PRIVATE_SELL);
		player.broadcastPacket(new PrivateStoreMsgSell(player));
		player.sitDown(null);
		player.broadcastCharInfo();
		mind.storeUntil = System.currentTimeMillis() + Math.max(1, Config.PHANTOM_AI_STORE_MINUTES) * 60000L;

		if (player.getAI() instanceof PhantomPlayerAI)
		{
			PhantomPlayerAI ai = (PhantomPlayerAI) player.getAI();
			ai.stopRoamingTask();
			ai.setMood("trading");
		}
		PhantomChat.say(player, ChatType.TRADE, title.isEmpty() ? "wts" : title);
		return true;
	}

	private static boolean tryBuyUpgrade(Player buyer, Mind mind)
	{
		int seen = 0;
		for (Player seller : World.getAroundPlayers(buyer, 600, 250))
		{
			if (seller == null || seller == buyer || seller.getPrivateStoreType() != Player.STORE_PRIVATE_SELL)
				continue;
			if (++seen > 6)
				break;
			List<TradeItem> list = seller.getSellList();
			if (list == null || list.isEmpty())
				continue;
			for (TradeItem trade : list)
			{
				if (trade == null || trade.getOwnersPrice() < 1L || trade.getCount() < 1L)
					continue;
				ItemInstance item = seller.getInventory().getItemByObjectId(trade.getObjectId());
				if (item == null || !PhantomGear.isUpgradeFor(buyer, item))
					continue;
				long cost = trade.getOwnersPrice();
				if (trade.getCount() > 1L && item.isStackable())
					continue;
				if (cost > buyer.getAdena() || cost > Math.max(1L, buyer.getAdena() * 60L / 100L))
					continue;
				if (!buyer.isInRangeZ(seller, Creature.INTERACTION_DISTANCE))
				{
					if (buyer.getAI() instanceof PhantomPlayerAI)
						((PhantomPlayerAI) buyer.getAI()).addTaskMove(seller.getLoc(), 40, true);
					return true;
				}
				TradeHelper.buyFromStore(seller, buyer, 1, new int[] { trade.getObjectId() }, new long[] { 1L }, new long[] { trade.getOwnersPrice() });
				PhantomChat.ambient(buyer, mind, "trade_yes");
				return true;
			}
		}
		return false;
	}

	private static Player nearbyTrader(Player player)
	{
		if (PhantomGear.findSurplus(player) == null)
			return null;
		int seen = 0;
		for (Player around : World.getAroundPlayers(player, 500, 250))
		{
			if (around == null || around == player || !around.isPhantom() || around.isInStoreMode() || around.isInCombat() || around.isInParty())
				continue;
			if (!around.isInPeaceZone() || around.isProcessingRequest())
				continue;
			if (++seen > 6)
				break;
			if (around.getAdena() < 500)
				continue;
			return around;
		}
		return null;
	}

	private static boolean propose(Player seller, Player buyer)
	{
		if (seller.isProcessingRequest() || buyer.isProcessingRequest() || seller.isInStoreMode() || buyer.isInStoreMode())
			return false;
		if (seller.isInCombat() || buyer.isInCombat())
			return false;
		if (!seller.isInRangeZ(buyer, Creature.INTERACTION_DISTANCE))
			return false;

		new Request(L2RequestType.TRADE_REQUEST, seller, buyer).setTimeout(10000L);
		buyer.sendPacket(new SendTradeRequest(seller.getObjectId()));
		seller.sendPacket(new SystemMessage2(SystemMsg.YOU_HAVE_REQUESTED_A_TRADE_WITH_C1).addString(buyer.getName()));
		if (buyer.isPhantom())
			ThreadPoolManager.getInstance().schedule(() -> answerRequest(buyer, seller), 600L + Rnd.get(1200));
		return true;
	}

	private static void answerRequest(Player phantom, Player requestor)
	{
		try
		{
			if (phantom == null || requestor == null || !phantom.isOnline() || !requestor.isOnline())
				return;
			Request request = phantom.getRequest();
			if (request == null || !request.isTypeOf(L2RequestType.TRADE_REQUEST) || !request.isInProgress())
				return;
			if (request.getRequestor() != requestor)
				return;

			Mind mind = PhantomSocial.mindOf(phantom);
			boolean decline = phantom.isInCombat() || phantom.isInStoreMode() || phantom.isInOlympiadMode() || phantom.isAlikeDead() || !phantom.isInRangeZ(requestor, Creature.INTERACTION_DISTANCE);
			if (!decline && mind != null && mind.profile.getTone() == PhantomProfile.Tone.SHY)
				decline = Rnd.chance(25);
			if (decline)
			{
				request.cancel();
				requestor.sendPacket(new SystemMessage2(SystemMsg.C1_HAS_DENIED_YOUR_REQUEST_TO_TRADE).addString(phantom.getName()));
				if (mind != null)
					PhantomChat.tell(phantom, requestor, PhantomLines.line(mind.profile.getTone(), "trade_no", requestor.getName()));
				return;
			}

			request.done();
			new Request(L2RequestType.TRADE, phantom, requestor);
			requestor.setTradeList(new CopyOnWriteArrayList<TradeItem>());
			phantom.setTradeList(new CopyOnWriteArrayList<TradeItem>());
			requestor.sendPacket(new SystemMessage2(SystemMsg.YOU_BEGIN_TRADING_WITH_C1).addString(phantom.getName()), new TradeStart(requestor, phantom));
			phantom.sendPacket(new SystemMessage2(SystemMsg.YOU_BEGIN_TRADING_WITH_C1).addString(requestor.getName()), new TradeStart(phantom, requestor));

			if (requestor.isPhantom())
				ThreadPoolManager.getInstance().schedule(() -> settlePhantoms(requestor, phantom), 700L);
			else
				ThreadPoolManager.getInstance().schedule(() -> watch(phantom, requestor, 6), 1500L);
		}
		catch (Exception e)
		{
			// Leave the request to time out.
		}
	}

	private static void settlePhantoms(Player seller, Player buyer)
	{
		try
		{
			Request request = seller.getRequest();
			if (request == null || !request.isTypeOf(L2RequestType.TRADE) || request.getOtherPlayer(seller) != buyer || !request.isInProgress())
				return;
			Mind mind = PhantomSocial.mindOf(seller);
			ItemInstance surplus = PhantomGear.findSurplus(seller);
			if (surplus == null || mind == null)
			{
				cancel(seller, buyer);
				return;
			}
			long price = storePrice(surplus, mind);
			if (buyer.getAdena() < price)
			{
				cancel(seller, buyer);
				return;
			}
			ItemInstance adena = buyer.getInventory().getItemByItemId(ItemTemplate.ITEM_ID_ADENA);
			if (adena == null || adena.getCount() < price)
			{
				cancel(seller, buyer);
				return;
			}
			addTradeItem(seller, buyer, surplus, 1L);
			addTradeItem(buyer, seller, adena, price);
			request.confirm(seller);
			request.confirm(buyer);
			finishTrade(seller, buyer);
			PhantomChat.say(seller, ChatType.ALL, PhantomLines.line(mind.profile.getTone(), "trade_yes", buyer.getName()));
		}
		catch (Exception e)
		{
			cancel(seller, buyer);
		}
	}

	private static void watch(Player phantom, Player partner, int tries)
	{
		try
		{
			if (phantom == null || partner == null || tries <= 0)
			{
				if (phantom != null && partner != null)
					cancel(phantom, partner);
				return;
			}
			Request request = phantom.getRequest();
			if (request == null || !request.isTypeOf(L2RequestType.TRADE) || !request.isInProgress() || request.getOtherPlayer(phantom) != partner)
				return;

			Mind mind = PhantomSocial.mindOf(phantom);
			if (mind == null)
			{
				cancel(phantom, partner);
				return;
			}

			if (phantom.getTradeList() != null && phantom.getTradeList().isEmpty())
				offerSomething(phantom, partner, mind);

			long ours = sum(phantom, phantom.getTradeList());
			long theirs = sum(partner, partner.getTradeList());
			boolean fair = fair(phantom, partner, ours, theirs, mind);
			if (fair)
			{
				boolean justConfirmed = false;
				synchronized (request)
				{
					if (!request.isInProgress())
						return;
					if (!request.isConfirmed(phantom))
					{
						request.confirm(phantom);
						partner.sendPacket(new SystemMessage2(SystemMsg.C1_HAS_CONFIRMED_THE_TRADE).addString(phantom.getName()), TradePressOtherOk.STATIC);
						justConfirmed = true;
					}
					if (request.isConfirmed(partner))
						finishTrade(phantom, partner);
				}
				if (justConfirmed)
					PhantomChat.tell(phantom, partner, PhantomLines.line(mind.profile.getTone(), "trade_yes", partner.getName()));
				if (phantom.getRequest() != null && phantom.getRequest().isInProgress() && tries > 1)
					ThreadPoolManager.getInstance().schedule(() -> watch(phantom, partner, tries - 1), 2000L);
				return;
			}

			if (request.isConfirmed(partner) && !fair && tries <= 2)
			{
				cancel(phantom, partner);
				final String fallback = PhantomLines.line(mind.profile.getTone(), "trade_no", partner.getName());
				if (PhantomLlmClient.isActive() && mind.llm.tryAcquire(System.currentTimeMillis()))
				{
					PhantomLlmClient.requestReply(phantom, mind.profile, l2f.gameserver.network.serverpackets.components.ChatType.TELL, "Their trade offer is too low. Haggle in one short line.", fallback, new PhantomLlmClient.ReplyConsumer()
					{
						@Override
						public void accept(String line)
						{
							PhantomChat.tell(phantom, partner, line);
						}
					});
				}
				else
					PhantomChat.tell(phantom, partner, fallback);
				return;
			}

			ThreadPoolManager.getInstance().schedule(() -> watch(phantom, partner, tries - 1), 2000L);
		}
		catch (Exception e)
		{
			cancel(phantom, partner);
		}
	}

	private static void offerSomething(Player phantom, Player partner, Mind mind)
	{
		List<TradeItem> theirs = partner.getTradeList();
		if (theirs == null || theirs.isEmpty())
			return;

		long adena = 0L;
		TradeItem upgrade = null;
		for (TradeItem trade : theirs)
		{
			if (trade.getItemId() == ItemTemplate.ITEM_ID_ADENA)
				adena += trade.getCount();
			else if (upgrade == null)
			{
				ItemInstance item = partner.getInventory().getItemByObjectId(trade.getObjectId());
				if (PhantomGear.isUpgradeFor(phantom, item))
					upgrade = trade;
			}
		}

		if (adena > 0L)
		{
			ItemInstance surplus = PhantomGear.findSurplus(phantom);
			if (surplus != null && PhantomGear.itemValue(surplus) <= adena)
			{
				addTradeItem(phantom, partner, surplus, 1L);
				return;
			}
		}

		if (upgrade != null)
		{
			ItemInstance item = partner.getInventory().getItemByObjectId(upgrade.getObjectId());
			long pay = PhantomGear.itemValue(item) * Math.max(50L, 100L - mind.profile.getGreed() / 5L) / 100L;
			if (pay < 1L)
				pay = 1L;
			ItemInstance adenaItem = phantom.getInventory().getItemByItemId(ItemTemplate.ITEM_ID_ADENA);
			if (adenaItem != null && adenaItem.getCount() >= pay)
				addTradeItem(phantom, partner, adenaItem, pay);
		}
	}

	/**
	 * A one-sided offer is only accepted when every item is an upgrade for the phantom.
	 * Adena with nothing given back is refused, so a misclick cannot empty someone's adena.
	 */
	private static boolean fair(Player phantom, Player partner, long ours, long theirs, Mind mind)
	{
		if (ours <= 0L && theirs <= 0L)
			return false;
		if (ours <= 0L)
			return isGiftUpgrade(phantom, partner);
		int ratio = 60 + mind.profile.getGreed() / 5;
		return theirs * 100L >= ours * ratio;
	}

	private static boolean isGiftUpgrade(Player phantom, Player partner)
	{
		List<TradeItem> theirs = partner.getTradeList();
		if (theirs == null || theirs.isEmpty())
			return false;
		for (TradeItem trade : theirs)
		{
			if (trade.getItemId() == ItemTemplate.ITEM_ID_ADENA)
				return false;
			ItemInstance item = partner.getInventory().getItemByObjectId(trade.getObjectId());
			if (!PhantomGear.isUpgradeFor(phantom, item))
				return false;
		}
		return true;
	}

	private static long sum(Player owner, List<TradeItem> list)
	{
		if (list == null)
			return 0L;
		long total = 0L;
		for (TradeItem trade : list)
		{
			long part = PhantomGear.tradeValue(owner, trade);
			if (total > Long.MAX_VALUE - part)
				return Long.MAX_VALUE / 4L;
			total += part;
		}
		return total;
	}

	private static void addTradeItem(Player owner, Player other, ItemInstance item, long count)
	{
		if (owner == null || other == null || item == null || count < 1L || owner.getTradeList() == null)
			return;
		if (count > item.getCount() || !item.canBeTraded(owner))
			return;
		for (TradeItem existing : owner.getTradeList())
		{
			if (existing.getObjectId() == item.getObjectId())
				return;
		}
		TradeItem trade = new TradeItem(item);
		trade.setCount(count);
		owner.getTradeList().add(trade);
		owner.sendPacket(new TradeOwnAdd(trade, trade.getCount()), new TradeUpdate(trade, item.getCount() - trade.getCount()));
		other.sendPacket(new TradeOtherAdd(trade, trade.getCount()));
	}

	private static long storePrice(ItemInstance item, Mind mind)
	{
		long base = Math.max(1L, PhantomGear.itemValue(item));
		int markup = 70 + (mind == null ? 20 : mind.profile.getGreed() / 2);
		if (base > Long.MAX_VALUE / markup)
			return Long.MAX_VALUE / 8L;
		long quote = Math.max(1L, base * markup / 100L);
		quote = PhantomMarket.quote(item, quote);
		PhantomMarket.remember(item.getItemId(), quote);
		return quote;
	}

	private static void cancel(Player actor, Player partner)
	{
		Request request = actor == null ? null : actor.getRequest();
		if (request != null && request.isInProgress())
			request.cancel();
		if (actor != null)
			actor.sendPacket(SendTradeDone.FAIL);
		if (partner != null && actor != null)
			partner.sendPacket(SendTradeDone.FAIL, new SystemMessage2(SystemMsg.C1_HAS_CANCELLED_THE_TRADE).addString(actor.getName()));
	}

	private static boolean canGive(Player giver, Player receiver, List<TradeItem> giving)
	{
		if (giving == null || giving.isEmpty())
			return true;
		int slots = 0;
		long weight = 0L;
		for (TradeItem trade : giving)
		{
			ItemInstance item = giver.getInventory().getItemByObjectId(trade.getObjectId());
			if (item == null || item.getCount() < trade.getCount() || !item.canBeTraded(giver))
				return false;
			weight = SafeMath.addAndCheck(weight, SafeMath.mulAndCheck(trade.getCount(), item.getTemplate().getWeight()));
			if (!item.isStackable() || receiver.getInventory().getItemByItemId(item.getItemId()) == null)
				slots++;
		}
		if (!receiver.getInventory().validateWeight(weight))
		{
			receiver.sendPacket(SystemMsg.YOU_HAVE_EXCEEDED_THE_WEIGHT_LIMIT);
			return false;
		}
		if (!receiver.getInventory().validateCapacity(slots))
		{
			receiver.sendPacket(SystemMsg.YOUR_INVENTORY_IS_FULL);
			return false;
		}
		return true;
	}

	private static void moveAll(Player from, Player to, List<TradeItem> list, List<ItemActionLog> logs)
	{
		if (list == null)
			return;
		for (TradeItem trade : list)
		{
			ItemInstance oldItem = from.getInventory().getItemByObjectId(trade.getObjectId());
			if (oldItem == null)
				throw new IllegalStateException("missing trade item");
			logs.add(new ItemActionLog(ItemStateLog.EXCHANGE_LOSE, "Trade", from, oldItem, trade.getCount()));
			ItemInstance moved = from.getInventory().removeItemByObjectId(trade.getObjectId(), trade.getCount(), null);
			ItemInstance gained = to.getInventory().addItem(moved, null);
			logs.add(new ItemActionLog(ItemStateLog.EXCHANGE_GAIN, "Trade", to, gained, trade.getCount()));
		}
	}
}
