package l2f.gameserver.phantom;

import l2f.commons.util.Rnd;
import l2f.gameserver.Config;
import l2f.gameserver.ThreadPoolManager;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.World;
import l2f.gameserver.network.serverpackets.Say2;
import l2f.gameserver.network.serverpackets.components.ChatType;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Context-aware chat. Real players hear normal Say2 packets. Replies to them can go through the
 * optional LLM; everything else is canned and rate limited.
 */
public final class PhantomChat
{
	private PhantomChat()
	{
	}

	public static void onPlayerMessage(Player speaker, ChatType type, String text, Player receiver)
	{
		if (!Config.PHANTOM_AI_ENABLED || !Config.PHANTOM_AI_CHAT)
			return;
		if (speaker == null || speaker.isPhantom() || type == null || text == null)
			return;
		String trimmed = text.trim();
		if (trimmed.length() < 2 || trimmed.charAt(0) == '.')
			return;

		// Keep the packet thread free. The handler itself only scans nearby players.
		ThreadPoolManager.getInstance().schedule(() -> handleIncoming(speaker, type, trimmed, receiver), 400L + Rnd.get(900));
	}

	public static void ambient(Player speaker, Mind mind, String context)
	{
		if (!Config.PHANTOM_AI_CHAT || speaker == null || mind == null)
			return;
		if (speaker.isInCombat() && !"low_hp".equals(context))
			return;
		long now = System.currentTimeMillis();
		int minMs = Math.max(5, Config.PHANTOM_AI_CHAT_MIN_INTERVAL) * 1000;
		if (now - mind.lastChat < minMs)
			return;
		// chattiness 15-85 -> roughly one ambient line every few minutes, not every think
		if (!Rnd.chance(Math.max(1, mind.profile.getChattiness() / 12)))
			return;

		ChatType channel = ChatType.ALL;
		if ("lfg".equals(context))
			channel = ChatType.SHOUT;
		else if ("trade_open".equals(context))
			channel = Rnd.chance(50) ? ChatType.TRADE : ChatType.ALL;
		else if ("low_hp".equals(context) && speaker.isInParty())
			channel = ChatType.PARTY;

		say(speaker, mind, channel, PhantomLines.line(mind.profile.getTone(), context, null), null);
	}

	public static void say(Player speaker, ChatType type, String text)
	{
		Mind mind = PhantomSocial.mindOf(speaker);
		say(speaker, mind, type, text, null);
	}

	public static void tell(Player speaker, Player target, String text)
	{
		Mind mind = PhantomSocial.mindOf(speaker);
		say(speaker, mind, ChatType.TELL, text, target);
	}

	static void say(Player speaker, Mind mind, ChatType type, String text, Player tellTarget)
	{
		if (speaker == null || speaker.isDeleted() || type == null)
			return;
		String clean = PhantomSupport.sanitize(text, 100);
		if (clean.isEmpty())
			return;

		long now = System.currentTimeMillis();
		if (mind != null)
		{
			if (type == ChatType.SHOUT || type == ChatType.TRADE)
			{
				if (now - mind.lastShout < 90000L)
					return;
				mind.lastShout = now;
			}
			else if (type == ChatType.TELL)
			{
				if (now - mind.lastReply < 4000L)
					return;
				mind.lastReply = now;
			}
			else if (now - mind.lastChat < 4000L)
				return;
			mind.lastChat = now;
		}

		broadcast(speaker, type, clean, tellTarget);
	}

	private static void handleIncoming(Player speaker, ChatType type, String text, Player receiver)
	{
		try
		{
			if (speaker == null || !speaker.isOnline())
				return;

			Player phantom = pickListener(speaker, type, text, receiver);
			if (phantom == null)
				return;

			Mind mind = PhantomSocial.mindOf(phantom);
			if (mind == null)
				return;

			String lower = text.toLowerCase();
			boolean partyTalk = containsAny(lower, "party", "invite", " lfg", "pt ", " pt", "group");
			boolean tradeTalk = containsAny(lower, "trade", "sell", "wts", "wtb", "adena", "buy ", "shop");
			boolean buffTalk = containsAny(lower, "buff", "rebuff");
			boolean clanTalk = containsAny(lower, "clan", "pledge", "recruit", "alliance");
			boolean warTalk = containsAny(lower, "war", "siege", "castle");
			boolean olyTalk = containsAny(lower, "olympiad", "oly", "hero", "noble");

			if (clanTalk && Config.PHANTOM_AI_CLAN)
				PhantomClan.onChatInterest(phantom, speaker, mind);
			else if (partyTalk && Config.PHANTOM_AI_PARTY)
				PhantomParty.onChatInterest(phantom, speaker, mind);
			else if (tradeTalk && Config.PHANTOM_AI_TRADE)
				PhantomTrade.onChatInterest(phantom, speaker, mind);

			String context = clanTalk ? "clan" : warTalk ? "war" : olyTalk ? "olympiad" : partyTalk ? "lfg" : tradeTalk ? "trade_open" : buffTalk ? "buff" : "reply";
			String fallback = PhantomLines.line(mind.profile.getTone(), context, speaker.getName());
			ChatType replyChannel = type == ChatType.PARTY ? ChatType.PARTY : type == ChatType.TELL ? ChatType.TELL : ChatType.ALL;

			boolean directed = type == ChatType.TELL || type == ChatType.PARTY || lower.contains(phantom.getName().toLowerCase());
			if (directed && PhantomLlmClient.isActive() && mind.llm.tryAcquire(System.currentTimeMillis()))
			{
				PhantomLlmClient.requestReply(phantom, mind.profile, replyChannel, text, fallback, line -> {
					if (phantom.isOnline() && !phantom.isAlikeDead())
						say(phantom, mind, replyChannel, line, type == ChatType.TELL ? speaker : null);
				});
				return;
			}

			say(phantom, mind, replyChannel, fallback, type == ChatType.TELL ? speaker : null);
		}
		catch (Exception e)
		{
			// Chat must never break because a phantom failed to answer.
		}
	}

	private static Player pickListener(Player speaker, ChatType type, String text, Player receiver)
	{
		if (type == ChatType.TELL)
			return receiver != null && receiver.isPhantom() && !receiver.isAlikeDead() ? receiver : null;

		if (type == ChatType.PARTY)
		{
			if (!speaker.isInParty())
				return null;
			String lower = text.toLowerCase();
			Player named = null;
			Player any = null;
			for (Player member : speaker.getParty().getMembers())
			{
				if (member == null || !member.isPhantom() || member.isAlikeDead())
					continue;
				if (lower.contains(member.getName().toLowerCase()))
					named = member;
				else if (any == null)
					any = member;
			}
			return named != null ? named : any;
		}

		if (type != ChatType.ALL && type != ChatType.SHOUT && type != ChatType.TRADE)
			return null;

		int radius = type == ChatType.ALL ? Config.PHANTOM_AI_CHAT_RADIUS : Config.PHANTOM_AI_CHAT_RADIUS + 800;
		String lower = text.toLowerCase();
		Player named = null;
		Player closestQuestion = null;
		double closest = Double.MAX_VALUE;
		int seen = 0;
		for (Player around : World.getAroundPlayers(speaker, radius, 500))
		{
			if (around == null || !around.isPhantom() || around.isAlikeDead())
				continue;
			if (++seen > 12)
				break;
			if (lower.contains(around.getName().toLowerCase()))
			{
				named = around;
				break;
			}
			if (type == ChatType.ALL && text.indexOf('?') >= 0)
			{
				double dist = speaker.getDistance(around);
				if (dist < closest)
				{
					closest = dist;
					closestQuestion = around;
				}
			}
		}
		if (named != null)
			return named;
		if (closestQuestion != null && Rnd.chance(35))
			return closestQuestion;
		return null;
	}

	private static void broadcast(Player speaker, ChatType type, String text, Player tellTarget)
	{
		Say2 packet = new Say2(speaker.getObjectId(), type, speaker.getName(), text);
		switch (type)
		{
			case TELL:
				if (tellTarget == null || tellTarget == speaker)
					return;
				tellTarget.sendPacket(packet);
				speaker.sendPacket(new Say2(speaker.getObjectId(), ChatType.TELL, "->" + tellTarget.getName(), text));
				break;
			case CLAN:
				if (speaker.getClan() != null)
					speaker.getClan().broadcastToOnlineMembers(packet);
				break;
			case PARTY:
				if (speaker.isInParty())
					speaker.getParty().sendPacket(packet);
				break;
			case SHOUT:
			case TRADE:
				// Nearby regions only. A full-world shout per bot would not scale.
				for (Player around : World.getAroundPlayers(speaker))
				{
					if (around == null || around == speaker || around.getReflection() != speaker.getReflection())
						continue;
					if (around.isBlockAll() || around.isInBlockList(speaker))
						continue;
					around.sendPacket(packet);
				}
				break;
			case ALL:
			default:
				int radius = Math.max(300, Config.PHANTOM_AI_CHAT_RADIUS);
				for (Player around : World.getAroundPlayers(speaker, radius, 400))
				{
					if (around == null || around == speaker || around.getReflection() != speaker.getReflection())
						continue;
					if (around.isBlockAll() || around.isInBlockList(speaker))
						continue;
					around.sendPacket(packet);
				}
				break;
		}
	}

	private static boolean containsAny(String text, String... needles)
	{
		for (int i = 0; i < needles.length; i++)
		{
			if (text.contains(needles[i]))
				return true;
		}
		return false;
	}
}
