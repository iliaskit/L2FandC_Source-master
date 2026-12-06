# Phantom social AI

Phantoms are the server's fake players. Their original AI already walks towns, buffs, and farms. This adds a social layer on top of that: parties, chat, trading, and a few smarter combat choices.

The layer is off unless `PhantomAiEnabled` is `True`. With it left at `False` (the default) phantoms behave exactly as they did before.

## Turn it on

Edit `dist/gameserver/config/phantom/Phantoms.ini` (the file the gameserver reads as `config/phantom/Phantoms.ini`).

```ini
PhantomAiEnabled = True
```

Restart the gameserver, or reload configs and respawn phantoms. Already running phantoms pick the flag up on their next AI start (spawn or restart). Changing the flag does not rewrite characters.

`PhantomPlayersEnabled` still has to be on, and a GM still has to spawn them the usual way. This feature does not spawn extra bots.

## What they do

Each phantom gets a personality from its character id. The same character keeps the same tone, bravery, greed, and play style across restarts. Nothing is written to the database.

- **Party.** A phantom that likes to lead invites nearby phantoms and builds a small group: one tank, one healer, then damage. Members follow the leader, copy the leader's monster target, and catch up if they fall behind. A real player's party invite is answered after a short delay. Level gap and role are checked, so a second healer usually declines. Phantoms also invite a real player who asks for a party in chat, when the phantom is free to lead.
- **Chat.** Ambient lines (hunting, looking for group, shop) are canned and vary by tone: casual, formal, cocky, shy, merchant, gruff. They answer a real player who whispers them, says their name, asks a nearby question, or talks in the party. Words like "party", "trade", or "buff" change the reply. Say, shout, trade, party, and whisper are all used.
- **Trade.** In town, merchant-leaning phantoms open a private sell store with spare gear (wrong weapon type, weaker than what they have equipped). They buy one upgrade from a nearby store when they can afford it without spending most of their adena. They also use the trade window with each other and with real players: a request is accepted or refused, items are judged against reference price (enchant counts), and a bad offer is cancelled.
- **Hunting and danger.** While farming they prefer monsters close to their level. If a spot stays empty they move to a hunting ground that fits. Under the configured HP percent they drink a potion; if they are very low, or a player is hitting a timid phantom, they run and call for a heal in party chat.

Combat skill choice is still the original phantom AI. The new code only nudges the target, the move, and what they do between pulls.

## Performance

There is one shared ticker, not a new task per bot. `PhantomAiThinksPerSecond` is how many phantoms may take a social decision each second. With the default of 40, a crowd of 400 thinks about every 10 seconds; a crowd of 2000 thinks about every 50 seconds. Raise the cap if large populations feel slow. The fast combat tick only does party follow and the flee check, and it does no world search.

Chat and trades are rate limited per phantom. Shout and trade chat stay inside nearby regions instead of walking every player on the server.

## Optional LLM

Canned lines are the default and work with no network. To let replies to real players come from an OpenAI-compatible chat API:

```ini
PhantomLlmEnabled = True
PhantomLlmEndpoint = https://api.openai.com/v1
PhantomLlmModel = gpt-4o-mini
PhantomLlmApiKey =
PhantomLlmApiKeyEnv = PHANTOM_LLM_API_KEY
```

Leave `PhantomLlmApiKey` empty and export the key in the gameserver process:

```bash
export PHANTOM_LLM_API_KEY=sk-...
```

Any service that implements `POST {endpoint}/chat/completions` with a bearer token works. Set `PhantomLlmEndpoint` to that server's `/v1` base (the client appends `/chat/completions` if it is missing).

Calls run on a separate daemon pool with a connect/read timeout (`PhantomLlmTimeoutMs`). They are capped per minute for the whole server and again per phantom (`PhantomLlmMaxCallsPerMinute`, `PhantomLlmMaxCallsPerBotPerMinute`). Identical prompts are cached. If the key is missing, the host is down, or the cap is hit, the phantom sends the canned line instead. The gameserver thread does not wait on the HTTP call.

Do not put a real key in the ini file or commit one.

## Config reference

| Key | Default | Meaning |
| --- | --- | --- |
| `PhantomAiEnabled` | `False` | Master switch. |
| `PhantomAiThinkInterval` | `12` | Seconds between social decisions for one phantom, before the population cap. |
| `PhantomAiThinksPerSecond` | `40` | Social decisions processed per second. |
| `PhantomAiPartyEnabled` | `True` | Form parties and answer invites. |
| `PhantomAiPartyMaxSize` | `7` | Also limited by the server party cap. |
| `PhantomAiPartyMaxLevelGap` | `8` | Maximum level difference inside a party. |
| `PhantomAiAcceptRealInvites` | `True` | Answer party invites from real players. |
| `PhantomAiChatEnabled` | `True` | Ambient chat and replies. |
| `PhantomAiChatMinInterval` | `20` | Minimum seconds between ambient lines. |
| `PhantomAiChatRadius` | `1500` | White-chat range. |
| `PhantomAiTradeEnabled` | `True` | Trade window and store logic. |
| `PhantomAiPrivateStoreEnabled` | `True` | Allow sitting stores. Still requires the server `AllowStores` flag and a legal trade spot. |
| `PhantomAiStoreDuration` | `8` | Minutes a store stays open. |
| `PhantomAiSmartHuntEnabled` | `True` | Level-based targets, follow, relocate. |
| `PhantomAiFleeHpPercent` | `25` | Potion and flee threshold. `0` disables it. |
| `PhantomLlmEnabled` | `False` | LLM replies. |
| `PhantomLlmEndpoint` | OpenAI `/v1` | API base URL. |
| `PhantomLlmModel` | `gpt-4o-mini` | Model name sent in the request. |
| `PhantomLlmApiKey` | empty | Prefer the env var. |
| `PhantomLlmApiKeyEnv` | `PHANTOM_LLM_API_KEY` | Environment variable read when the ini key is empty. |
| `PhantomLlmTimeoutMs` | `2500` | Connect and read timeout. |
| `PhantomLlmMaxCallsPerMinute` | `20` | Server-wide cap. |
| `PhantomLlmMaxCallsPerBotPerMinute` | `2` | Per-phantom cap. |
| `PhantomLlmMaxResponseChars` | `80` | Reply length cap. |

Sub-flags only apply while `PhantomAiEnabled` is true.

## Limits

- Personalities are not editable per character. They are a hash of the object id.
- Gear decisions use what is already in the inventory, plus the old equip-from-shop helper when a phantom has no weapon. Armor "surplus" is compared to the chest grade, not slot by slot. Prices are reference price times greed, not a living market.
- Private stores only open where the server already allows a store, and not while the phantom is in a party.
- Shout and trade chat reach nearby map regions, not the full classic shout radius. That is deliberate with thousands of bots.
- They do not sit in the party-matching room UI. A real player invites them (or asks in chat).
- The LLM writes chat only. It does not pick skills or move the character. Recruitment, war, and olympiad lines use it when it is enabled, and fall back to canned text.
- Empty or abusive model output is dropped and replaced with a canned line. Model text is stripped of line breaks and markup before it is shown.

## Phase 3

Class roles, the High Five zone route, market-based store prices, and optional quest starts are described in `docs/highfive-and-this-server.md`. Gemini setup is in `docs/gemini-setup.md`. Player auto mode is `.auto` and the community bypass `_bbsauto`, configured in `config/automode/AutoMode.ini`. `RetailPreset` in `rates.ini` applies 1x rates in memory and does not rewrite the owner's numbers.

New phantom flags, all requiring `PhantomAiEnabled`:

| Key | Default | Meaning |
| --- | --- | --- |
| `PhantomLlmProvider` | `gemini` | `gemini` or `openai`. |
| `PhantomAiClassRole` | `True` | Tank, healer, buffer, and assist behaviour. |
| `PhantomAiRetailRoute` | `True` | Level-band hunting zones. |
| `PhantomAiQuests` | `False` | Start Fate's Whisper, Mimir's Elixir, and Precious Soul 1 only. |

## Life loop (clans, wars, sieges, olympiad, events)

These flags stay **off** even after `PhantomAiEnabled` is turned on. Set only the parts you want. The same shared ticker runs them, and each phantom keeps a daily rhythm: quiet farming at night, clan and gear in the morning, war or olympiad in the evening. A live siege, olympiad match, or event overrides the clock.

```ini
PhantomAiEnabled = True
PhantomAiClanEnabled = True
PhantomAiWarEnabled = True
PhantomAiSiegeEnabled = True
PhantomAiOlympiadEnabled = True
PhantomAiEventsEnabled = True
PhantomAiProgressEnabled = True
```

What they do:

- **Clans.** A leader-type phantom at `PhantomAiClanMinLevel` creates a clan with a letter name that matches `ClanNameTemplate`. They recruit other phantoms, pay the village-master adena, SP, item, and reputation costs to level the clan, learn one available clan skill when they can afford the reputation, set officer ranks, and form an alliance at clan level 5. Real players are invited only when `PhantomAiClanInviteRealPlayers` is true, or when they ask in chat. A real player's clan invite is accepted when `PhantomAiClanAcceptRealInvites` is true.
- **Wars.** A clan leader declares through the real clan-war table. The target must meet `PhantomAiWarMinMembers` (15, matching retail) and clan level 3. Wars are declared on phantom-led clans unless `PhantomAiWarDeclareOnRealClans` is true. If a real clan declares on them, they still answer. While at war they call clanmates and, outside town, attack phantom enemies.
- **Sieges.** A level-5 clan with no castle registers as an attacker on one castle whose registration is open. When a castle, fortress, or clan-hall siege they are already in is live, members move to the residence and fight. Taking a castle does not script manor crops. If the tax is still 0, they set `PhantomAiCastleTax` (capped at 15).
- **Olympiad.** A third-class phantom on their main class can be made noble (`PhantomAiOlympiadGrantNoble`) and is inserted into the olympiad noble list with the default points. While the competition period is open they queue for a classed or class-irrelevant match. The existing combat AI fights whoever is in the stadium with them. Hero status is not granted. The olympiad period end still picks heroes.
- **Events.** While a Fight Club event (TvT and the other auto events in this pack) has registration open, some phantoms sign up through the real event rooms. `PhantomAiEventJoinChance` is the percent. Inside the event they attack opponents and ignore friends.
- **Progression.** With `PhantomAiProgressEnabled`, a phantom enchants the equipped weapon only while the scroll in their bag would be a guaranteed success, and never past the safe enchant or `PhantomMaxEnchantWeap`. `PhantomAiSubclassEnabled` adds one subclass through the village-master checks, including the subclass quest when the server requires it, then swaps back to the main class. `PhantomAiRaidEnabled` attacks a raid boss that is already nearby and not being fought by a real player. They do not teleport across the world to an epic.

`PhantomAiAttackRealPlayers` defaults to false. Olympiad and registered events still fight the real players those systems match them with. Siege fighting of real opponents also needs this flag, except when that real player's clan is already at war with them.

`PhantomAiClanKickRealPlayers` defaults to false. Phantoms never ban an account or HWID. When the flag is true, a clan leader may dismiss one online member who has karma, is not a GM, and is not in olympiad or an event.

| Key | Default | Meaning |
| --- | --- | --- |
| `PhantomAiClanEnabled` | `False` | Create, recruit, level, skills, alliances. |
| `PhantomAiClanMinLevel` | `40` | Minimum level to found a clan. |
| `PhantomAiClanInviteRealPlayers` | `False` | Invite nearby real players who did not ask. |
| `PhantomAiClanAcceptRealInvites` | `True` | Accept a real player's clan invite. |
| `PhantomAiClanKickRealPlayers` | `False` | Dismiss a karma member. Never an account ban. |
| `PhantomAiWarEnabled` | `False` | Declare and fight clan wars. |
| `PhantomAiWarMinMembers` | `15` | Members required on both clans. |
| `PhantomAiWarDeclareOnRealClans` | `False` | Allow declaring on a real-led clan. |
| `PhantomAiSiegeEnabled` | `False` | Castle registration and siege movement. |
| `PhantomAiCastleTax` | `5` | Tax set once when a phantom castle's tax is 0. `-1` leaves tax alone. Capped at 15. |
| `PhantomAiOlympiadEnabled` | `False` | Queue for Olympiad. |
| `PhantomAiOlympiadGrantNoble` | `True` | Used only when olympiad is enabled. Grants noble status instead of playing the quest. |
| `PhantomAiEventsEnabled` | `False` | Fight Club event registration. |
| `PhantomAiEventJoinChance` | `25` | Percent chance to sign up when registration is open. |
| `PhantomAiProgressEnabled` | `False` | Safe enchant, and the subclass/raid flags below. |
| `PhantomAiSubclassEnabled` | `False` | One subclass, then back to the main class. |
| `PhantomAiRaidEnabled` | `False` | Nearby raid bosses only. |
| `PhantomAiAttackRealPlayers` | `False` | PvP outside the match systems above. |

### Still not played

- Noble, subclass, and other quests are not walked step by step. Subclass creation still obeys the server's quest requirement unless the server itself disables that requirement.
- Enchanting that can crystallize or drop the enchant level is not used.
- Crafting, manor crops, dominion sieges, and fortress registration are not scripted. A fortress or clan hall is fought only when the clan is already on that siege.
- Clan crests are not uploaded.
- Hero aura is not forced.
- Subclasses are created and then left inactive. Phantoms do not level the subclass on its own.
- Olympiad and event combat uses the existing skill picker. It does not kite, buff in the countdown, or play a class-specific rotation beyond that picker.
