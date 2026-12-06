# Turn on Google Gemini for the bots

The server can ask Google Gemini for chat lines, a party plan, and trade haggling. If Gemini is off, or the key is missing, or Google does not answer in time, the bots keep using the built-in lines. Nothing else stops.

The key is never stored in the public files. Do not paste it into `Phantoms.ini`.

## 1. Get a key

1. On your Mac, open Safari or Chrome.
2. Go to [Google AI Studio](https://aistudio.google.com/apikey).
3. Sign in with the Google account that should own the key.
4. Choose **Create API key**.
5. Copy the key. It looks like a long string starting with `AIza`.

## 2. Put the key on the Mac that runs the server

Open **Terminal** (Applications, Utilities, Terminal).

If the gameserver is started from Terminal, run this in that same window before you start the server. Replace the example with your real key:

```bash
export GEMINI_API_KEY="paste-your-key-here"
```

The quotes stay. There is no space around the `=`.

To set it every time you open Terminal, add that same line to the end of `~/.zshrc`, then run:

```bash
source ~/.zshrc
```

A second option, if you do not want the key in the shell: copy the example file and put the key only in the copy.

```bash
cd /path/to/the/server/gameserver/config/phantom
cp gemini.local.ini.example gemini.local.ini
```

Open `gemini.local.ini` in TextEdit and set:

```ini
GeminiApiKey=paste-your-key-here
```

Save and close. That file is ignored by git. Do not rename it to something that gets uploaded.

`PHANTOM_LLM_API_KEY` is also accepted if `GEMINI_API_KEY` is empty. The server still ignores a key typed into `Phantoms.ini` when the provider is Gemini.

## 3. Turn it on

Edit `gameserver/config/phantom/Phantoms.ini`.

Set these lines:

```ini
PhantomAiEnabled = True
PhantomLlmEnabled = True
PhantomLlmProvider = gemini
PhantomLlmEndpoint = https://generativelanguage.googleapis.com/v1beta/openai/
PhantomLlmModel = gemini-2.5-flash
```

Leave `PhantomLlmApiKey` empty.

Restart the gameserver from the same Terminal where the key is set. In the server log, a missing key is reported once and the bots continue with the built-in lines.

## 4. What Gemini is allowed to do

- Reply when a real player talks to a bot.
- Write a recruitment, war, or Olympiad line.
- Pick one word for a party leader's plan: farm, clan, war, siege, olympiad, trade, or gear. If the word is not one of those, the normal schedule is used.
- Haggle a trade refusal in one short line.

Calls are limited per minute for the whole server and again for each bot. The same question is not sent twice. A slow or failed call never freezes the server.
