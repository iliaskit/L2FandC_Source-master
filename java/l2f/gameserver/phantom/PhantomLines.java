package l2f.gameserver.phantom;

import l2f.commons.util.Rnd;
import l2f.gameserver.phantom.PhantomProfile.Tone;

/**
 * Canned lines, varied by tone. The LLM path is optional; this is the fallback and the default voice.
 */
public final class PhantomLines
{
	private PhantomLines()
	{
	}

	public static String line(Tone tone, String context, String name)
	{
		String who = name == null || name.isEmpty() ? "friend" : name;
		String[] pool = pool(tone == null ? Tone.CASUAL : tone, context);
		String raw = pool[Rnd.get(pool.length)];
		return raw.replace("{name}", who);
	}

	private static String[] pool(Tone tone, String context)
	{
		if (context == null)
			context = "reply";

		if ("lfg".equals(context))
			return byTone(tone,
				new String[]{"lfg farm, need a healer", "anyone for a party?", "spot is free, come", "pt me if you are around"},
				new String[]{"Looking for a party.", "Would anyone care to group?", "I am seeking companions."},
				new String[]{"my party would carry you", "come, I am already pulling", "you are late, we are farming"},
				new String[]{"um, party?", "if you want... I can invite", "is anyone lf a group"},
				new String[]{"party and we split the drops", "group up, better loot", "seats open, decent spot"},
				new String[]{"pt", "need bodies", "come farm"});

		if ("party_yes".equals(context))
			return byTone(tone,
				new String[]{"on my way", "yeah I'll come", "invite accepted"},
				new String[]{"I accept. Lead on.", "Gladly.", "I shall join you."},
				new String[]{"fine, try to keep up", "don't wipe", "about time"},
				new String[]{"oh, ok", "I'll try", "thanks for the invite"},
				new String[]{"in. call the drops", "joined, let's make adena", "good, more targets"},
				new String[]{"in", "ok", "coming"});

		if ("party_no".equals(context))
			return byTone(tone,
				new String[]{"not now, sorry", "I'm good, thanks", "maybe later"},
				new String[]{"I must decline.", "Another time, perhaps.", "I am occupied."},
				new String[]{"nope", "find someone else", "I'm busy carrying"},
				new String[]{"sorry...", "I don't think so", "maybe not this one"},
				new String[]{"pass, bad split", "not worth it", "I'll stay solo"},
				new String[]{"no", "busy", "later"});

		if ("trade_open".equals(context))
			return byTone(tone,
				new String[]{"wts spare gear", "shop open, have a look", "selling what I don't use"},
				new String[]{"Spare equipment for sale.", "My shop is open.", "Reasonable prices on extra gear."},
				new String[]{"wts, you won't find better", "buy before it's gone", "my junk is your upgrade"},
				new String[]{"selling a few things...", "shop is up, if you want", "extra gear, cheap I hope"},
				new String[]{"wts, make an offer", "spare weapons in the shop", "adena wanted, gear for sale"},
				new String[]{"wts", "shop open", "selling gear"});

		if ("trade_yes".equals(context))
			return byTone(tone,
				new String[]{"deal", "ok, that's fair", "trade done"},
				new String[]{"Agreed.", "A fair trade.", "Pleasure doing business."},
				new String[]{"easy money", "you got lucky", "deal, don't cry later"},
				new String[]{"ok... deal", "if you're sure", "alright"},
				new String[]{"sold", "adena first, then it's yours", "good trade"},
				new String[]{"deal", "ok", "taken"});

		if ("trade_no".equals(context))
			return byTone(tone,
				new String[]{"no thanks", "not a fair trade", "I'll keep it"},
				new String[]{"I must refuse.", "That offer is too low.", "No, thank you."},
				new String[]{"insulting offer", "not even close", "keep your junk"},
				new String[]{"sorry, no", "I don't think so", "maybe not"},
				new String[]{"price is wrong", "I can't take that", "pass"},
				new String[]{"no", "no deal", "nope"});

		if ("low_hp".equals(context))
			return byTone(tone,
				new String[]{"low hp!", "need a heal", "I'm dropping"},
				new String[]{"I require healing.", "My health is low.", "Please assist."},
				new String[]{"heal me, now", "this is nothing... ok heal", "still standing. barely"},
				new String[]{"help, please", "I might die", "ah, low hp"},
				new String[]{"don't let me drop the loot", "heal, I'll pay you back", "this pull hurts"},
				new String[]{"heal", "low", "help"});

		if ("hunt".equals(context))
			return byTone(tone,
				new String[]{"this spot is ok", "mobs are a bit slow", "farming here for a while"},
				new String[]{"A suitable hunting ground.", "The creatures here match my level.", "I shall remain here."},
				new String[]{"too easy", "they melt", "next spot will be harder"},
				new String[]{"is this spot taken?", "I'll farm quietly", "hope this is fine"},
				new String[]{"drops better be worth it", "adena per hour looks ok", "I'll stay if the loot is good"},
				new String[]{"farming", "this'll do", "pulling"});

		if ("spot".equals(context))
			return byTone(tone,
				new String[]{"moving to a better spot", "these mobs are wrong for me", "heading somewhere my level"},
				new String[]{"Relocating to a proper hunting ground.", "This area is no longer suitable.", "I will seek better prey."},
				new String[]{"waste of time here", "watch me find a real spot", "too weak, I'm leaving"},
				new String[]{"this place feels wrong", "I'll go somewhere safer", "changing spots"},
				new String[]{"bad exp here", "new spot, better drops", "not worth the durability"},
				new String[]{"moving", "bad spot", "leaving"});

		if ("clan".equals(context))
			return byTone(tone,
				new String[]{"recruiting for {name}", "clan {name} is open", "join {name}, we farm and siege"},
				new String[]{"The clan {name} is accepting members.", "Join {name}.", "We are recruiting."},
				new String[]{"{name} takes the strong", "get in {name} or stay weak", "my clan {name} is winning"},
				new String[]{"um, {name} has room", "want to join {name}?", "clan invite, if you want"},
				new String[]{"{name} recruits, good drops", "join {name}, we share spots", "clan {name} is hiring"},
				new String[]{"{name} recruiting", "join {name}", "clan open"});

		if ("war".equals(context))
			return byTone(tone,
				new String[]{"war on {name}", "clan {name} is our enemy", "fight {name}"},
				new String[]{"We are at war with {name}.", "Clan {name} is opposed to us.", "Prepare for war."},
				new String[]{"{name} will fall", "war. come at us", "I declared on {name}"},
				new String[]{"we... declared on {name}", "please be careful", "war with {name}"},
				new String[]{"war means loot", "{name} picked a fight", "enemy clan {name}"},
				new String[]{"war {name}", "enemy", "fight"});

		if ("siege".equals(context))
			return byTone(tone,
				new String[]{"siege at {name}, gather up", "moving to the siege", "castle time"},
				new String[]{"Assemble for the siege of {name}.", "We march on {name}.", "The siege has begun."},
				new String[]{"{name} is ours", "don't be late to the siege", "I am taking {name}"},
				new String[]{"siege... I'll try", "meet at {name}", "please come"},
				new String[]{"siege loot at {name}", "castle tax later", "gather for {name}"},
				new String[]{"siege", "gather", "{name}"});

		if ("olympiad".equals(context))
			return byTone(tone,
				new String[]{"olympiad time", "queueing olympiad", "see you in the stadium"},
				new String[]{"I shall enter the Olympiad.", "The Grand Olympiad is open.", "Wish me fortune."},
				new String[]{"olympiad, easy points", "who wants to lose", "stadium bound"},
				new String[]{"going to olympiad...", "hope I don't lose", "olympiad queue"},
				new String[]{"olympiad points to farm", "stadium queue", "noble fights pay"},
				new String[]{"olympiad", "queue", "stadium"});

		if ("event".equals(context))
			return byTone(tone,
				new String[]{"joining {name}", "event time", "see you in the event"},
				new String[]{"I have registered for {name}.", "An event is open.", "I will attend {name}."},
				new String[]{"{name}, I am carrying", "event. try to keep up", "registered"},
				new String[]{"signed for {name}", "event, if that's ok", "I'll join"},
				new String[]{"event rewards at {name}", "registered for {name}", "free rewards"},
				new String[]{"event", "{name}", "in"});

		if ("gear".equals(context))
			return byTone(tone,
				new String[]{"new enchant", "weapon feels better", "gearing up"},
				new String[]{"My weapon is stronger.", "Enchant successful.", "Equipment improved."},
				new String[]{"plus one", "this weapon slaps", "enchanted"},
				new String[]{"it worked...", "small upgrade", "enchanted, I think"},
				new String[]{"enchant paid off", "better weapon, better drops", "upgrade done"},
				new String[]{"enchanted", "upgrade", "better"});

		if ("greet".equals(context))
			return byTone(tone,
				new String[]{"hey {name}", "yo {name}", "hi"},
				new String[]{"Greetings, {name}.", "Well met.", "Good day."},
				new String[]{"{name}. try to keep up", "oh it's you", "sup"},
				new String[]{"hi {name}", "hello...", "oh, hi"},
				new String[]{"{name}, buying or selling?", "hey, need gear?", "welcome"},
				new String[]{"hey", "{name}", "yo"});

		if ("buff".equals(context))
			return byTone(tone,
				new String[]{"need buffs first", "rebuff then I pull", "buffs are thin"},
				new String[]{"I should renew my buffs.", "A moment for buffs.", "Buffs before battle."},
				new String[]{"can't buff yourself?", "I'm fully buffed, you?", "buffs make this trivial"},
				new String[]{"I should buff...", "one moment", "buffs please"},
				new String[]{"buffs pay for themselves", "rebuff, then back to drops", "time for a rebuff"},
				new String[]{"buffs", "rebuff", "sec"});

		// reply and anything unknown
		return byTone(tone,
			new String[]{"yeah?", "what do you need {name}", "say again?", "I'm here", "lol ok", "hmm"},
			new String[]{"Yes?", "How may I help you, {name}?", "I am listening.", "Indeed."},
			new String[]{"speak up {name}", "make it quick", "heh", "and?", "obviously"},
			new String[]{"um", "sorry, what?", "oh", "ok {name}", "...hi"},
			new String[]{"buying?", "I might have something", "adena talks", "what's the offer {name}"},
			new String[]{"what", "hm", "ok", "{name}", "yeah"});
	}

	private static String[] byTone(Tone tone, String[] casual, String[] formal, String[] cocky, String[] shy, String[] merchant, String[] gruff)
	{
		switch (tone)
		{
			case FORMAL:
				return formal;
			case COCKY:
				return cocky;
			case SHY:
				return shy;
			case MERCHANT:
				return merchant;
			case GRUFF:
				return gruff;
			case CASUAL:
			default:
				return casual;
		}
	}
}
