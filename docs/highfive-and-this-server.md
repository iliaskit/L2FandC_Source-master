# High Five on this server

This server is a **Lineage 2 High Five** pack (client protocol 267, accepted up to 273). The world, classes, and quest scripts match High Five: third class at 76, subclass around 75, noblesse through the Precious Soul quests, S / S80 / S84 gear, and zones through the Gracia and Freya maps.

The live rates are **not** retail. `dist/gameserver/config/rates.ini` currently uses about x20 experience, x20 SP, x15 adena, x12 drops and spoil, and x10 quest rewards. `RetailPreset` (off by default) applies retail 1x rates in memory on startup and leaves this file unchanged, so turning the preset off returns the owner's numbers.

## How retail High Five is played

Levels and class:

- 1 to 20: starting zone for the race (Talking Island, Elven Village, Dark Elf Village, Orc Village, Dwarven Village, Kamael Isle of Souls). First class change at 20 from the race Grand Master.
- 20 to 40: D-grade fields (Ruins of Agony, Elven Fortress, Spider Nest, Immortal Plateau, Forgotten Temple). Second class at 40.
- 40 to 52: C-grade (Cruma, Death Pass, Ivory Tower, Outlaw Forest, Alligator Island).
- 52 to 61: B-grade (Forest of Mirrors, Cemetery, Enchanted Valley, Forsaken Plains, Blazing Swamp).
- 61 to 76: A-grade (Wall of Argos, Hot Springs, Varka, Ketra, Monastery, Imperial Tomb approaches). Third class at 76.
- 76 to 85: S-grade and endgame (Forge of the Gods, Dragon Valley, Isle of Prayer, Frozen Labyrinth, Seed of Destruction / Infinity on a High Five client).

Party roles:

- **Tank** (Knight types) keeps the monster on themselves with Aggression or Hate and stays in front.
- **Healer** (Bishop, Elven Elder, Shillien Elder, Cardinal) heals the lowest party member and restores mana.
- **Buffer** (Prophet, Warcryer, Overlord, Swordsinger, Bladedancer) keeps buffs on the party between pulls.
- **Nuker and archer** attack the leader's target. They do not pull a second monster.
- Everyone carries soulshots or spiritshots, potions, and returns to town when shots run out.

Gear:

- Grade follows level: no-grade, D, C, B, A, S, S80, S84.
- A weapon with a soul crystal (SA) is better than the same weapon without one. Mages want Acumen. Fighters want Focus, Critical Damage, or Health.
- Safe enchant is +3 on weapons and +4 on full-body armor. Above that, the scroll can fail.

Quests that matter:

- Class change is a Grand Master conversation, not a single kill quest.
- Subclass requires Fate's Whisper (`_234_FatesWhisper`, Maestro Reorin) and then Mimir's Elixir (`_235_MimirsElixir`). Retail level is 75.
- Noblesse is the Precious Soul chain: `_241`, `_242`, `_246`, `_247`. It is not granted by a command on retail.

Markets:

- Players sell spare gear in private stores. Prices follow what the last similar item sold for, not the NPC reference price alone.
- Crafting uses recipes and crystals. This phase does not auto-craft.

## What this server already had

- Phantom bots that farm, chat, party, trade, and (when flags are on) do clans, wars, sieges, Olympiad, and Fight Club events.
- Community board, a scheme buffer, offline trade, and premium accounts (`hasBonus()`).
- No player auto-hunt command before this phase. Auto mode is a separate opt-in.

## What the new play layer does with that

Bots and the player auto mode both use the level bands above. Bots additionally play their party role, prefer SA weapons, price stores from a small in-memory market, and can start Fate's Whisper, Mimir's Elixir, and Precious Soul 1 through the quest scripts' own start events. They do not skip raid steps or grant noblesse.
