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
- They do not run clan politics, olympiad, or the party-matching room UI. A real player invites them (or asks in chat); they do not sit in the party-matching list.
- The LLM is for chat replies only. It does not pick skills or move the character.
- Empty or abusive model output is dropped and replaced with a canned line. Model text is stripped of line breaks and markup before it is shown.
