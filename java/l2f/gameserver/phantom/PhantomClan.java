package l2f.gameserver.phantom;

import java.util.Collection;

import l2f.commons.util.Rnd;
import l2f.gameserver.Config;
import l2f.gameserver.ThreadPoolManager;
import l2f.gameserver.data.xml.holder.SkillAcquireHolder;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.Request;
import l2f.gameserver.model.Request.L2RequestType;
import l2f.gameserver.model.Skill;
import l2f.gameserver.model.SkillLearn;
import l2f.gameserver.model.World;
import l2f.gameserver.model.base.AcquireType;
import l2f.gameserver.model.pledge.Alliance;
import l2f.gameserver.model.pledge.Clan;
import l2f.gameserver.model.pledge.UnitMember;
import l2f.gameserver.network.serverpackets.AskJoinAlliance;
import l2f.gameserver.network.serverpackets.AskJoinPledge;
import l2f.gameserver.network.serverpackets.PledgeShowInfoUpdate;
import l2f.gameserver.network.serverpackets.SystemMessage2;
import l2f.gameserver.network.serverpackets.components.ChatType;
import l2f.gameserver.network.serverpackets.components.SystemMsg;
import l2f.gameserver.tables.ClanTable;
import l2f.gameserver.tables.SkillTable;
import l2f.gameserver.utils.SiegeUtils;
import l2f.gameserver.utils.Util;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Clan life using {@link ClanTable} and the same costs the village master charges.
 * Phantoms do not dismiss real players unless that flag is on, and they never ban accounts.
 */
public final class PhantomClan
{
	private static final String[] NAMES = new String[] { "Dawnwatch", "Ironvale", "Nightbloom", "Stormcrest", "Ashenwolves", "Goldenhart", "Silverpine", "Redbanner", "Moonharbor", "Oakenshield", "Winterborn", "Sunspire" };

	private PhantomClan()
	{
	}

	public static void onInvited(Player phantom, Player inviter)
	{
		if (!Config.PHANTOM_AI_ENABLED || !Config.PHANTOM_AI_CLAN || phantom == null || !phantom.isPhantom() || inviter == null)
			return;
		if (!Config.PHANTOM_AI_CLAN_ACCEPT_REALS && !inviter.isPhantom())
			return;
		ThreadPoolManager.getInstance().schedule(() -> answerPledge(phantom, inviter), 800L + Rnd.get(2500));
	}

	public static void onAllyInvited(Player phantom, Player inviter)
	{
		if (!Config.PHANTOM_AI_ENABLED || !Config.PHANTOM_AI_CLAN || phantom == null || !phantom.isPhantom() || inviter == null)
			return;
		ThreadPoolManager.getInstance().schedule(() -> answerAlly(phantom, inviter), 800L + Rnd.get(2000));
	}

	public static void onChatInterest(Player phantom, Player speaker, Mind mind)
	{
		if (!Config.PHANTOM_AI_CLAN || phantom == null || speaker == null || phantom.getClan() == null || !phantom.isClanLeader())
			return;
		if (phantom.isInCombat() || speaker.getClan() != null)
			return;
		long now = System.currentTimeMillis();
		if (now - mind.lastClan < 20000L)
			return;
		if (!speaker.isPhantom() && !Config.PHANTOM_AI_CLAN_INVITE_REALS)
		{
			PhantomChat.tell(phantom, speaker, PhantomLines.line(mind.profile.getTone(), "clan", speaker.getName()));
			mind.lastClan = now;
			return;
		}
		if (invite(phantom, speaker))
			mind.lastClan = now;
	}

	public static void consider(Player player, Mind mind)
	{
		if (!Config.PHANTOM_AI_CLAN || player == null || mind == null)
			return;
		if (player.isInOlympiadMode() || player.isInFightClub() || player.isInStoreMode() || player.isAlikeDead())
			return;
		long now = System.currentTimeMillis();
		if (now - mind.lastClan < 45000L)
			return;

		if (player.getClan() == null)
		{
			if (mind.profile.likesToLead() && player.getLevel() >= Config.PHANTOM_AI_CLAN_MIN_LEVEL && player.canCreateClan() && Rnd.chance(12))
			{
				if (create(player))
				{
					mind.lastClan = now;
					shoutRecruit(player, mind);
				}
			}
			return;
		}

		if (!player.isClanLeader())
		{
			mind.lastClan = now;
			return;
		}

		promoteOfficers(player.getClan());
		if (tryLevelUp(player))
			PhantomChat.say(player, ChatType.CLAN, PhantomLines.line(mind.profile.getTone(), "clan", null));
		tryLearnSkill(player);
		if (player.getClan().getLevel() >= 5 && player.getClan().getAllyId() == 0 && player.getClan().canCreateAlly())
			tryCreateAlly(player);
		else if (player.isAllyLeader())
			inviteAlly(player);

		if (Rnd.chance(30))
			recruitOne(player, mind);
		if (Config.PHANTOM_AI_CLAN_KICK_REALS)
			dismissTroublemaker(player);
		mind.lastClan = now;
	}

	public static boolean invite(Player leader, Player target)
	{
		if (leader == null || target == null || leader == target || leader.getClan() == null || !leader.isClanLeader())
			return false;
		if (target.getClan() != null || !target.canJoinClan() || target.isAlikeDead())
			return false;
		if (!target.isPhantom() && !Config.PHANTOM_AI_CLAN_INVITE_REALS)
			return false;
		if (leader.isProcessingRequest() || target.isProcessingRequest())
			return false;
		Clan clan = leader.getClan();
		if (!clan.canInvite() || clan.isPlacedForDisband())
			return false;
		if (clan.getUnitMembersSize(Clan.SUBUNIT_MAIN_CLAN) >= clan.getSubPledgeLimit(Clan.SUBUNIT_MAIN_CLAN))
			return false;

		Request request = new Request(L2RequestType.CLAN, leader, target).setTimeout(10000L);
		request.set("pledgeType", Clan.SUBUNIT_MAIN_CLAN);
		target.sendPacket(new AskJoinPledge(leader.getObjectId(), clan.getName()));
		leader.sendMessage(target.getName() + " has been invited to the clan.");
		if (target.isPhantom())
			onInvited(target, leader);
		return true;
	}

	private static void recruitOne(Player leader, Mind mind)
	{
		int seen = 0;
		Player best = null;
		for (Player around : World.getAroundPlayers(leader, 900, 350))
		{
			if (around == null || around == leader || around.getClan() != null || around.isAlikeDead() || around.isInStoreMode())
				continue;
			if (!around.isPhantom() && !Config.PHANTOM_AI_CLAN_INVITE_REALS)
				continue;
			if (++seen > 8)
				break;
			if (around.getLevel() + 15 < leader.getLevel())
				continue;
			best = around;
			break;
		}
		if (best != null && invite(leader, best))
			shoutRecruit(leader, mind);
	}

	private static void shoutRecruit(Player leader, Mind mind)
	{
		if (leader.getClan() == null)
			return;
		String fallback = PhantomLines.line(mind.profile.getTone(), "clan", leader.getClan().getName());
		if (PhantomLlmClient.isActive() && mind.llm.tryAcquire(System.currentTimeMillis()))
		{
			PhantomLlmClient.requestReply(leader, mind.profile, ChatType.SHOUT, "Invite players to join the clan " + leader.getClan().getName(), fallback, line -> {
				if (leader.isOnline())
					PhantomChat.say(leader, mind, ChatType.SHOUT, line, null);
			});
			return;
		}
		PhantomChat.say(leader, mind, ChatType.SHOUT, fallback, null);
	}

	private static boolean create(Player player)
	{
		String name = null;
		for (int i = 0; i < 8 && name == null; i++)
		{
			String candidate = NAMES[Math.floorMod(player.getObjectId() + i, NAMES.length)];
			if (i > 0)
				candidate = candidate + (Math.floorMod(player.getObjectId(), 90) + i);
			if (candidate.length() > 16)
				candidate = candidate.substring(0, 16);
			if (!Util.isMatchingRegexp(candidate, Config.CLAN_NAME_TEMPLATE))
				continue;
			if (ClanTable.getInstance().getClanByName(candidate) == null)
				name = candidate;
		}
		if (name == null)
			return false;

		Clan clan = ClanTable.getInstance().createClan(player, name);
		if (clan == null)
			return false;
		player.updatePledgeClass();
		player.broadcastCharInfo();
		player.sendPacket(new PledgeShowInfoUpdate(clan));
		if (Config.ALT_CLAN_LEVEL_CREATE > 0)
		{
			clan.setLevel(Config.ALT_CLAN_LEVEL_CREATE);
			clan.updateClanInDB();
			if (clan.getLevel() >= 4)
				SiegeUtils.addSiegeSkills(player);
			player.updatePledgeClass();
		}
		clan.setRankPrivs(5, Clan.CP_CL_INVITE_CLAN);
		return true;
	}

	private static void answerPledge(Player phantom, Player inviter)
	{
		try
		{
			if (phantom == null || inviter == null || !phantom.isOnline() || phantom.getClan() != null)
				return;
			Request request = phantom.getRequest();
			if (request == null || !request.isTypeOf(L2RequestType.CLAN) || !request.isInProgress() || request.getRequestor() != inviter)
				return;
			if (inviter.getClan() == null || !phantom.canJoinClan())
			{
				request.cancel();
				inviter.sendPacket(new SystemMessage2(SystemMsg.S1_DECLINED_YOUR_CLAN_INVITATION).addName(phantom));
				return;
			}
			Mind mind = PhantomSocial.mindOf(phantom);
			boolean decline = mind != null && mind.profile.likesToLead() && phantom.getLevel() >= Config.PHANTOM_AI_CLAN_MIN_LEVEL && Rnd.chance(45);
			if (decline || phantom.isInOlympiadMode())
			{
				request.cancel();
				inviter.sendPacket(new SystemMessage2(SystemMsg.S1_DECLINED_YOUR_CLAN_INVITATION).addName(phantom));
				if (mind != null)
					PhantomChat.tell(phantom, inviter, PhantomLines.line(mind.profile.getTone(), "party_no", inviter.getName()));
				return;
			}
			int pledgeType = Clan.SUBUNIT_MAIN_CLAN;
			try
			{
				pledgeType = request.getInteger("pledgeType", Clan.SUBUNIT_MAIN_CLAN);
			}
			catch (Exception ignored)
			{
				pledgeType = Clan.SUBUNIT_MAIN_CLAN;
			}
			inviter.getClan().addMember(phantom, pledgeType);
			request.done();
			if (mind != null)
				PhantomChat.say(phantom, ChatType.CLAN, PhantomLines.line(mind.profile.getTone(), "party_yes", inviter.getName()));
		}
		catch (Exception e)
		{
			// The request timeout still clears a stuck invite.
		}
	}

	private static void promoteOfficers(Clan clan)
	{
		int officers = 0;
		for (Player member : clan.getOnlineMembers(clan.getLeaderId()))
		{
			if (member == null || member.isClanLeader())
				continue;
			UnitMember unitMember = clan.getAnyMember(member.getObjectId());
			if (unitMember == null)
				continue;
			PhantomRole role = PhantomRole.of(member);
			int grade = (role == PhantomRole.TANK || role == PhantomRole.HEALER) && officers < 2 ? 5 : 4;
			if (unitMember.getPowerGrade() != grade && unitMember.getPowerGrade() < 6)
			{
				unitMember.setPowerGrade(grade);
				officers++;
			}
		}
	}

	private static boolean tryLevelUp(Player player)
	{
		Clan clan = player.getClan();
		if (clan == null || !player.isClanLeader() || clan.isPlacedForDisband() || clan.getLevel() >= 11)
			return false;
		boolean up = false;
		switch (clan.getLevel())
		{
			case 0:
				if (player.getSp() >= 20000L && player.getAdena() >= 650000L && player.reduceAdena(650000L, true, "Clan Level"))
				{
					player.setSp(player.getSp() - 20000L);
					up = true;
				}
				break;
			case 1:
				if (player.getSp() >= 100000L && player.getAdena() >= 2500000L && player.reduceAdena(2500000L, true, "Clan Level"))
				{
					player.setSp(player.getSp() - 100000L);
					up = true;
				}
				break;
			case 2:
				if (player.getSp() >= 350000L && player.getInventory().destroyItemByItemId(1419, 1, "Clan Level"))
				{
					player.setSp(player.getSp() - 350000L);
					up = true;
				}
				break;
			case 3:
				if (player.getSp() >= 1000000L && player.getInventory().destroyItemByItemId(3874, 1, "Clan Level"))
				{
					player.setSp(player.getSp() - 1000000L);
					up = true;
				}
				break;
			case 4:
				if (player.getSp() >= 2500000L && player.getInventory().destroyItemByItemId(3870, 1, "Clan Level"))
				{
					player.setSp(player.getSp() - 2500000L);
					up = true;
				}
				break;
			case 5:
				up = payReputation(clan, Config.CLAN_LEVEL_6_COST, Config.CLAN_LEVEL_6_REQUIREMEN);
				break;
			case 6:
				up = payReputation(clan, Config.CLAN_LEVEL_7_COST, Config.CLAN_LEVEL_7_REQUIREMEN);
				break;
			case 7:
				up = payReputation(clan, Config.CLAN_LEVEL_8_COST, Config.CLAN_LEVEL_8_REQUIREMEN);
				break;
			default:
				up = false;
				break;
		}
		if (!up)
			return false;
		clan.setLevel(clan.getLevel() + 1);
		clan.updateClanInDB();
		if (clan.getLevel() >= 4)
			SiegeUtils.addSiegeSkills(player);
		for (Player member : clan.getOnlineMembers(0))
		{
			member.updatePledgeClass();
			member.broadcastCharInfo();
		}
		return true;
	}

	private static boolean payReputation(Clan clan, int cost, int members)
	{
		if (clan.getReputationScore() < cost || clan.getAllSize() < members)
			return false;
		clan.incReputation(-cost, false, "PhantomClanLevel");
		return true;
	}

	private static void tryLearnSkill(Player player)
	{
		Clan clan = player.getClan();
		if (clan == null || !player.isClanLeader() || !Config.ALLOW_CLANSKILLS)
			return;
		Collection<SkillLearn> skills = SkillAcquireHolder.getInstance().getAvailableSkills(player, AcquireType.CLAN);
		if (skills == null)
			return;
		for (SkillLearn learn : skills)
		{
			if (learn == null || clan.getReputationScore() < learn.getCost())
				continue;
			if (learn.getItemId() > 0 && player.getInventory().getCountOf(learn.getItemId()) < learn.getItemCount())
				continue;
			Skill skill = SkillTable.getInstance().getInfo(learn.getId(), learn.getLevel());
			if (skill == null)
				continue;
			if (learn.getItemId() > 0 && !player.getInventory().destroyItemByItemId(learn.getItemId(), learn.getItemCount(), "PhantomClanSkill"))
				continue;
			clan.incReputation(-learn.getCost(), false, "PhantomClanSkill");
			clan.addSkill(skill, true);
			clan.broadcastToOnlineMembers(new SystemMessage2(SystemMsg.THE_CLAN_SKILL_S1_HAS_BEEN_ADDED).addSkillName(skill));
			return;
		}
	}

	private static void tryCreateAlly(Player player)
	{
		String allyName = player.getClan().getName();
		if (allyName.length() > 12)
			allyName = allyName.substring(0, 12);
		allyName = allyName + "Ally";
		if (allyName.length() > 16)
			allyName = allyName.substring(0, 16);
		if (!Util.isMatchingRegexp(allyName, Config.ALLY_NAME_TEMPLATE))
			return;
		if (ClanTable.getInstance().getAllyByName(allyName) != null)
			return;
		Alliance alliance = ClanTable.getInstance().createAlliance(player, allyName);
		if (alliance != null)
			player.broadcastCharInfo();
	}

	private static void inviteAlly(Player leader)
	{
		if (leader.getAlliance() == null || !leader.isAllyLeader() || leader.isProcessingRequest())
			return;
		if (leader.getAlliance().getMembersCount() >= Config.ALT_MAX_ALLY_SIZE)
			return;
		int seen = 0;
		for (Player around : World.getAroundPlayers(leader, 1200, 400))
		{
			if (around == null || !around.isPhantom() || !around.isClanLeader() || around.getClan() == null)
				continue;
			if (around.getAlliance() != null || around.getClanId() == leader.getClanId())
				continue;
			if (!around.getClan().canJoinAlly() || around.isProcessingRequest())
				continue;
			if (++seen > 6)
				break;
			new Request(L2RequestType.ALLY, leader, around).setTimeout(10000L);
			around.sendPacket(new SystemMessage2(SystemMsg.S1_LEADER_S2_HAS_REQUESTED_AN_ALLIANCE).addString(leader.getAlliance().getAllyName()).addName(leader));
			around.sendPacket(new AskJoinAlliance(leader.getObjectId(), leader.getName(), leader.getAlliance().getAllyName()));
			onAllyInvited(around, leader);
			return;
		}
	}

	private static void answerAlly(Player phantom, Player inviter)
	{
		try
		{
			if (phantom == null || inviter == null || !phantom.isClanLeader() || phantom.getAlliance() != null)
				return;
			Request request = phantom.getRequest();
			if (request == null || !request.isTypeOf(L2RequestType.ALLY) || !request.isInProgress() || request.getRequestor() != inviter)
				return;
			if (inviter.getAlliance() == null || !phantom.getClan().canJoinAlly())
			{
				request.cancel();
				return;
			}
			Alliance ally = inviter.getAlliance();
			phantom.getClan().setAllyId(inviter.getAllyId());
			phantom.getClan().updateClanInDB();
			ally.addAllyMember(phantom.getClan(), true);
			ally.broadcastAllyStatus();
			request.done();
			Mind mind = PhantomSocial.mindOf(phantom);
			if (mind != null)
				PhantomChat.say(phantom, ChatType.CLAN, PhantomLines.line(mind.profile.getTone(), "party_yes", inviter.getName()));
		}
		catch (Exception e)
		{
			// Leave the alliance request to time out.
		}
	}

	private static void dismissTroublemaker(Player leader)
	{
		Clan clan = leader.getClan();
		if (clan == null)
			return;
		for (Player member : clan.getOnlineMembers(leader.getObjectId()))
		{
			if (member == null || member.isClanLeader() || member.isGM() || member.getKarma() <= 0)
				continue;
			if (!member.isPhantom() && !Config.PHANTOM_AI_CLAN_KICK_REALS)
				continue;
			if (member.isInOlympiadMode() || member.isInFightClub())
				continue;
			clan.removeClanMember(member.getObjectId());
			return;
		}
	}
}
