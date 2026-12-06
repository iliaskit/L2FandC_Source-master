package l2f.gameserver.phantom;

import l2f.commons.util.Rnd;
import l2f.gameserver.Config;
import l2f.gameserver.ThreadPoolManager;
import l2f.gameserver.model.Party;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.Request;
import l2f.gameserver.model.Request.L2RequestType;
import l2f.gameserver.model.World;
import l2f.gameserver.network.serverpackets.AskJoinParty;
import l2f.gameserver.network.serverpackets.JoinParty;
import l2f.gameserver.network.serverpackets.SystemMessage2;
import l2f.gameserver.network.serverpackets.components.ChatType;
import l2f.gameserver.network.serverpackets.components.SystemMsg;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Phantoms form their own parties and answer invites, including invites from real players.
 * Combat targeting stays in {@link PhantomHunt}; this class only manages membership.
 */
public final class PhantomParty
{
	private PhantomParty()
	{
	}

	public static void onInvited(Player phantom, Player inviter)
	{
		if (!Config.PHANTOM_AI_ENABLED || !Config.PHANTOM_AI_PARTY || phantom == null || inviter == null)
			return;
		if (!phantom.isPhantom())
			return;
		if (!Config.PHANTOM_AI_ACCEPT_REAL_INVITES && !inviter.isPhantom())
			return;
		ThreadPoolManager.getInstance().schedule(() -> answer(phantom, inviter), 700L + Rnd.get(2800));
	}

	public static void consider(Player player, Mind mind)
	{
		if (!Config.PHANTOM_AI_PARTY || player == null || mind == null)
			return;
		if (player.isInStoreMode() || player.isInOlympiadMode() || player.isInCombat() || player.isAlikeDead())
			return;

		long now = System.currentTimeMillis();
		if (now - mind.lastParty < 20000L)
			return;

		int cap = maxSize();
		if (player.isInParty())
		{
			if (!player.getParty().isLeader(player))
				return;
			if (player.getParty().getMemberCount() >= targetSize(mind, cap) || player.getParty().isFull())
				return;
			if (!Rnd.chance(40))
				return;
		}
		else
		{
			if (!mind.profile.likesToLead() && !Rnd.chance(Math.max(4, mind.profile.getLeadership() / 5)))
				return;
		}

		Player candidate = bestCandidate(player);
		if (candidate == null)
			return;
		if (invite(player, candidate))
		{
			mind.lastParty = now;
			if (!player.isInParty() && Rnd.chance(mind.profile.getChattiness() / 2))
				PhantomChat.ambient(player, mind, "lfg");
		}
	}

	/**
	 * A real player talked about grouping. Leaders with room invite them; solos ask for an invite.
	 */
	public static void onChatInterest(Player phantom, Player speaker, Mind mind)
	{
		if (!Config.PHANTOM_AI_PARTY || phantom == null || speaker == null || mind == null)
			return;
		if (phantom == speaker || phantom.isInCombat() || phantom.isInStoreMode())
			return;
		long now = System.currentTimeMillis();
		if (now - mind.lastParty < 15000L)
			return;
		if (!levelOk(phantom, speaker))
		{
			PhantomChat.tell(phantom, speaker, PhantomLines.line(mind.profile.getTone(), "party_no", speaker.getName()));
			mind.lastParty = now;
			return;
		}

		if (!phantom.isInParty() && !speaker.isInParty() && (mind.profile.likesToLead() || Rnd.chance(40)))
		{
			if (invite(phantom, speaker))
				mind.lastParty = now;
			return;
		}

		if (phantom.isInParty() && phantom.getParty().isLeader(phantom) && !speaker.isInParty() && !phantom.getParty().isFull())
		{
			if (invite(phantom, speaker))
				mind.lastParty = now;
			return;
		}

		if (!phantom.isInParty() && speaker.isInParty() && !speaker.getParty().isFull())
		{
			PhantomChat.tell(phantom, speaker, PhantomLines.line(mind.profile.getTone(), "lfg", speaker.getName()));
			mind.lastParty = now;
		}
	}

	public static boolean invite(Player leader, Player target)
	{
		if (leader == null || target == null || leader == target)
			return false;
		if (!leader.isPhantom() && !target.isPhantom())
			return false;
		if (leader.isProcessingRequest() || target.isProcessingRequest())
			return false;
		if (target.isInParty() || target.isAlikeDead() || leader.isAlikeDead() || target.isInStoreMode())
			return false;
		if (leader.isInParty())
		{
			if (!leader.getParty().isLeader(leader))
				return false;
			if (leader.getParty().isFull() || leader.getParty().getMemberCount() >= maxSize())
				return false;
		}
		if (!levelOk(leader, target) || !roleFits(leader, target))
			return false;

		new Request(L2RequestType.PARTY, leader, target).setTimeout(10000L).set("itemDistribution", Party.ITEM_RANDOM);
		target.sendPacket(new AskJoinParty(leader.getName(), Party.ITEM_RANDOM));
		leader.sendPacket(new SystemMessage2(SystemMsg.C1_HAS_BEEN_INVITED_TO_THE_PARTY).addName(target));
		if (target.isPhantom())
			onInvited(target, leader);
		return true;
	}

	private static void answer(Player phantom, Player inviter)
	{
		try
		{
			if (phantom == null || inviter == null || !phantom.isOnline() || !inviter.isOnline())
				return;
			Request request = phantom.getRequest();
			if (request == null || !request.isTypeOf(L2RequestType.PARTY) || !request.isInProgress())
				return;
			if (request.getRequestor() != inviter)
				return;

			Mind mind = PhantomSocial.mindOf(phantom);
			if (!shouldAccept(phantom, inviter, mind))
			{
				request.cancel();
				inviter.sendPacket(JoinParty.FAIL);
				if (mind != null && Rnd.chance(50))
					PhantomChat.tell(phantom, inviter, PhantomLines.line(mind.profile.getTone(), "party_no", inviter.getName()));
				return;
			}

			int distribution = Party.ITEM_RANDOM;
			try
			{
				distribution = request.getInteger("itemDistribution", Party.ITEM_RANDOM);
			}
			catch (Exception ignored)
			{
				distribution = Party.ITEM_RANDOM;
			}

			Party party = inviter.getParty();
			if (party != null && (party.isFull() || party.getMemberCount() >= maxSize()))
			{
				request.cancel();
				inviter.sendPacket(JoinParty.FAIL);
				phantom.sendPacket(SystemMsg.THE_PARTY_IS_FULL);
				return;
			}
			if (party == null)
				inviter.setParty(party = new Party(inviter, distribution));

			phantom.joinParty(party);
			inviter.sendPacket(JoinParty.SUCCESS);
			request.done();
			if (mind != null)
			{
				mind.lastParty = System.currentTimeMillis();
				PhantomChat.say(phantom, ChatType.PARTY, PhantomLines.line(mind.profile.getTone(), "party_yes", inviter.getName()));
			}
		}
		catch (Exception e)
		{
			// A bad answer must not stick the inviter. The request timeout still cleans up.
		}
	}

	private static boolean shouldAccept(Player phantom, Player inviter, Mind mind)
	{
		if (phantom.isInParty() || phantom.isInStoreMode() || phantom.isInOlympiadMode() || phantom.isAlikeDead())
			return false;
		if (inviter.isAlikeDead())
			return false;
		if (!levelOk(phantom, inviter))
			return false;
		if (!roleFits(inviter, phantom))
			return false;
		if (phantom.isInCombat() && (mind == null || mind.profile.getBravery() < 35))
			return false;
		if (mind != null && mind.profile.getTone() == PhantomProfile.Tone.SHY && !needsRole(inviter, PhantomRole.of(phantom)))
			return Rnd.chance(55);
		return true;
	}

	private static Player bestCandidate(Player leader)
	{
		Player best = null;
		int bestScore = 0;
		int seen = 0;
		for (Player around : World.getAroundPlayers(leader, 900, 350))
		{
			if (around == null || !around.isPhantom() || around == leader || around.isInParty() || around.isInStoreMode() || around.isAlikeDead())
				continue;
			if (around.isInCombat() || around.isProcessingRequest())
				continue;
			if (++seen > 10)
				break;
			if (!levelOk(leader, around) || !roleFits(leader, around))
				continue;

			PhantomRole role = PhantomRole.of(around);
			int score = 12 - Math.abs(leader.getLevel() - around.getLevel());
			if (needsRole(leader, role))
				score += role == PhantomRole.HEALER ? 50 : 35;
			else if (role.isDamage())
				score += 18;
			if (score > bestScore)
			{
				bestScore = score;
				best = around;
			}
		}
		return best;
	}

	private static boolean needsRole(Player leader, PhantomRole role)
	{
		if (role != PhantomRole.HEALER && role != PhantomRole.TANK)
			return false;
		if (!leader.isInParty())
			return true;
		int count = 0;
		for (Player member : leader.getParty().getMembers())
		{
			if (PhantomRole.of(member) == role)
				count++;
		}
		if (role == PhantomRole.HEALER)
			return count == 0;
		return count == 0;
	}

	private static boolean roleFits(Player leader, Player candidate)
	{
		if (!leader.isInParty())
			return true;
		PhantomRole role = PhantomRole.of(candidate);
		int healers = 0;
		int tanks = 0;
		for (Player member : leader.getParty().getMembers())
		{
			PhantomRole memberRole = PhantomRole.of(member);
			if (memberRole == PhantomRole.HEALER)
				healers++;
			else if (memberRole == PhantomRole.TANK)
				tanks++;
		}
		if (role == PhantomRole.HEALER && healers >= 1)
			return false;
		if (role == PhantomRole.TANK && tanks >= 2)
			return false;
		return true;
	}

	private static boolean levelOk(Player a, Player b)
	{
		int gap = Math.abs(a.getLevel() - b.getLevel());
		return gap <= Math.max(1, Config.PHANTOM_AI_PARTY_LEVEL_GAP);
	}

	private static int maxSize()
	{
		int configured = Config.PHANTOM_AI_PARTY_MAX_SIZE;
		if (configured < 2)
			configured = 2;
		return Math.min(configured, Party.MAX_SIZE);
	}

	private static int targetSize(Mind mind, int cap)
	{
		int wanted = 3 + mind.profile.getLeadership() / 25;
		if (wanted < 2)
			wanted = 2;
		return Math.min(cap, wanted);
	}
}
