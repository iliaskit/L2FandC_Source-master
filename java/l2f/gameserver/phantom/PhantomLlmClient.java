package l2f.gameserver.phantom;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import l2f.gameserver.Config;
import l2f.gameserver.ThreadPoolManager;
import l2f.gameserver.model.Player;
import l2f.gameserver.network.serverpackets.components.ChatType;
import l2f.gameserver.phantom.PhantomSupport.WindowLimiter;

/**
 * Optional OpenAI-compatible chat client. Calls go out on a private daemon pool so a slow API
 * cannot stall the game thread. Every failure falls back to canned lines.
 */
public final class PhantomLlmClient
{
	private static final Logger _log = LoggerFactory.getLogger(PhantomLlmClient.class);
	private static final int CACHE_SIZE = 128;
	private static final ExecutorService HTTP = Executors.newFixedThreadPool(2, r -> {
		Thread thread = new Thread(r, "phantom-llm");
		thread.setDaemon(true);
		return thread;
	});

	private static final Map<String, String> CACHE = Collections.synchronizedMap(new LinkedHashMap<String, String>(CACHE_SIZE, 0.75f, true)
	{
		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<String, String> eldest)
		{
			return size() > CACHE_SIZE;
		}
	});

	private static final AtomicBoolean _loggedMissingKey = new AtomicBoolean();

	private PhantomLlmClient()
	{
	}

	public static boolean isActive()
	{
		return Config.PHANTOM_AI_ENABLED && Config.PHANTOM_LLM_ENABLED && !apiKey().isEmpty();
	}

	/**
	 * Asks the model for one short reply. {@code onLine} runs on the game thread pool and is never given an empty string;
	 * on any failure the canned fallback is used instead.
	 */
	public static void requestReply(Player speaker, PhantomProfile profile, ChatType channel, String incoming, String fallback, ReplyConsumer onLine)
	{
		String safeFallback = PhantomSupport.sanitize(fallback, Config.PHANTOM_LLM_MAX_CHARS);
		if (!isActive() || incoming == null || incoming.isEmpty() || (speaker == null && !incoming.startsWith("Plan")))
		{
			deliver(onLine, safeFallback);
			return;
		}

		String cacheKey = profile.getTone().name() + "|" + channel.name() + "|" + incoming.trim().toLowerCase();
		String cached = CACHE.get(cacheKey);
		if (cached != null && !cached.isEmpty())
		{
			deliver(onLine, cached);
			return;
		}

		if (!GLOBAL_HOLDER.limiter(Config.PHANTOM_LLM_MAX_CALLS_PER_MINUTE).tryAcquire(System.currentTimeMillis()))
		{
			deliver(onLine, safeFallback);
			return;
		}

		try
		{
			HTTP.execute(() -> {
				String line = safeFallback;
				try
				{
					String generated = call(speaker, profile, channel, incoming);
					generated = PhantomSupport.sanitize(generated, Config.PHANTOM_LLM_MAX_CHARS);
					if (!generated.isEmpty())
					{
						line = generated;
						CACHE.put(cacheKey, line);
					}
				}
				catch (Exception e)
				{
					_log.warn("Phantom LLM reply failed, using canned line: " + e.toString());
				}
				final String chosen = line;
				ThreadPoolManager.getInstance().execute(() -> deliver(onLine, chosen));
			});
		}
		catch (Exception e)
		{
			_log.warn("Phantom LLM queue rejected a call, using canned line.");
			deliver(onLine, safeFallback);
		}
	}

	private static void deliver(ReplyConsumer onLine, String line)
	{
		if (onLine == null || line == null || line.isEmpty())
			return;
		try
		{
			onLine.accept(line);
		}
		catch (Exception e)
		{
			_log.warn("Phantom LLM consumer failed: " + e.toString());
		}
	}

	private static String call(Player speaker, PhantomProfile profile, ChatType channel, String incoming) throws Exception
	{
		String key = apiKey();
		if (key.isEmpty())
		{
			if (_loggedMissingKey.compareAndSet(false, true))
				_log.info("Phantom LLM is enabled but no API key is set. Chat stays on canned lines.");
			return "";
		}

		String endpoint = endpoint();
		if (endpoint.endsWith("/"))
			endpoint = endpoint.substring(0, endpoint.length() - 1);
		if (!endpoint.endsWith("/chat/completions"))
			endpoint = endpoint + "/chat/completions";

		JSONObject body = new JSONObject();
		body.put("model", model());
		body.put("max_tokens", 40);
		body.put("temperature", 0.8);
		JSONArray messages = new JSONArray();
		JSONObject system = new JSONObject();
		system.put("role", "system");
		String name = speaker == null ? "leader" : speaker.getName();
		String className = speaker == null ? "party leader" : speaker.getClassId().getName();
		int level = speaker == null ? 1 : speaker.getLevel();
		system.put("content", "You are a Lineage 2 player named " + name
			+ ", class " + className
			+ ", level " + level
			+ ". Tone: " + profile.getTone().name().toLowerCase()
			+ ". Reply with one short in-game chat line under " + Config.PHANTOM_LLM_MAX_CHARS
			+ " characters. No quotes, no emoji, no mention of being a bot or an AI.");
		JSONObject user = new JSONObject();
		user.put("role", "user");
		user.put("content", "Channel: " + channel.name().toLowerCase() + ". They said: " + incoming);
		messages.put(system);
		messages.put(user);
		body.put("messages", messages);

		HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
		connection.setConnectTimeout(Config.PHANTOM_LLM_TIMEOUT_MS);
		connection.setReadTimeout(Config.PHANTOM_LLM_TIMEOUT_MS);
		connection.setRequestMethod("POST");
		connection.setRequestProperty("Content-Type", "application/json");
		connection.setRequestProperty("Authorization", "Bearer " + key);
		connection.setDoOutput(true);
		byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
		connection.setFixedLengthStreamingMode(payload.length);
		try (OutputStream out = connection.getOutputStream())
		{
			out.write(payload);
		}

		int status = connection.getResponseCode();
		InputStream stream = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
		String response = readAll(stream);
		if (status < 200 || status >= 300)
			throw new IllegalStateException("HTTP " + status);

		JSONObject root = new JSONObject(response);
		return root.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
	}

	private static String readAll(InputStream stream) throws Exception
	{
		if (stream == null)
			return "";
		StringBuilder builder = new StringBuilder();
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)))
		{
			String line;
			while ((line = reader.readLine()) != null)
			{
				if (builder.length() > 0)
					builder.append('\n');
				builder.append(line);
				if (builder.length() > 20000)
					break;
			}
		}
		return builder.toString();
	}

	public static void requestPlan(final PhantomSocial.Mind mind, String situation)
	{
		if (!isActive() || mind == null)
			return;
		String fallback = "";
		requestReply(null, mind.profile, ChatType.ALL, "Plan one word only, nothing else: farm, clan, war, siege, olympiad, trade, gear. Situation: " + situation, fallback, new ReplyConsumer()
		{
			@Override
			public void accept(String line)
			{
				String word = line == null ? "" : line.trim().toLowerCase();
				if (word.startsWith("farm") || word.startsWith("clan") || word.startsWith("war") || word.startsWith("siege") || word.startsWith("olympiad") || word.startsWith("trade") || word.startsWith("gear"))
				{
					int space = word.indexOf(' ');
					mind.llmPlan = space < 0 ? word : word.substring(0, space);
				}
			}
		});
	}

	static String endpoint()
	{
		String configured = Config.PHANTOM_LLM_ENDPOINT == null ? "" : Config.PHANTOM_LLM_ENDPOINT.trim();
		if (isGemini() && (configured.isEmpty() || configured.contains("api.openai.com")))
			return "https://generativelanguage.googleapis.com/v1beta/openai";
		return configured;
	}

	static String model()
	{
		String configured = Config.PHANTOM_LLM_MODEL == null ? "" : Config.PHANTOM_LLM_MODEL.trim();
		if (isGemini() && (configured.isEmpty() || "gpt-4o-mini".equals(configured)))
			return "gemini-2.5-flash";
		return configured.isEmpty() ? "gpt-4o-mini" : configured;
	}

	static boolean isGemini()
	{
		return Config.PHANTOM_LLM_PROVIDER != null && "gemini".equalsIgnoreCase(Config.PHANTOM_LLM_PROVIDER.trim());
	}

	static String apiKey()
	{
		if (isGemini())
		{
			String gemini = env("GEMINI_API_KEY");
			if (!gemini.isEmpty())
				return gemini;
			String fileKey = localFileKey();
			if (!fileKey.isEmpty())
				return fileKey;
			String shared = env("PHANTOM_LLM_API_KEY");
			if (!shared.isEmpty())
				return shared;
			return "";
		}
		String configured = Config.PHANTOM_LLM_API_KEY == null ? "" : Config.PHANTOM_LLM_API_KEY.trim();
		if (!configured.isEmpty())
			return configured;
		String envName = Config.PHANTOM_LLM_API_KEY_ENV == null || Config.PHANTOM_LLM_API_KEY_ENV.isEmpty() ? "PHANTOM_LLM_API_KEY" : Config.PHANTOM_LLM_API_KEY_ENV;
		return env(envName);
	}

	private static String env(String name)
	{
		String value = System.getenv(name);
		return value == null ? "" : value.trim();
	}

	private static String localFileKey()
	{
		String[] paths = new String[] { "config/phantom/gemini.local.ini", "dist/gameserver/config/phantom/gemini.local.ini" };
		for (int i = 0; i < paths.length; i++)
		{
			File file = new File(paths[i]);
			if (!file.isFile())
				continue;
			FileInputStream in = null;
			try
			{
				in = new FileInputStream(file);
				byte[] data = new byte[(int) Math.min(file.length(), 4096)];
				int read = in.read(data);
				if (read <= 0)
					continue;
				String text = new String(data, 0, read, StandardCharsets.UTF_8);
				int idx = text.indexOf("GeminiApiKey=");
				if (idx < 0)
					continue;
				String value = text.substring(idx + "GeminiApiKey=".length());
				int end = value.indexOf('\n');
				if (end >= 0)
					value = value.substring(0, end);
				value = value.trim();
				if (!value.isEmpty() && !value.startsWith("#"))
					return value;
			}
			catch (Exception ignored)
			{
				// A bad local file must not break chat.
			}
			finally
			{
				if (in != null)
				{
					try
					{
						in.close();
					}
					catch (Exception ignored)
					{
					}
				}
			}
		}
		return "";
	}

	public interface ReplyConsumer
	{
		void accept(String line);
	}

	/**
	 * Holds the global limiter so a config reload can replace the cap without leaking permits forever.
	 */
	private static final class GLOBAL_HOLDER
	{
		private static WindowLimiter _limiter = new WindowLimiter(20, 60_000L);
		private static int _max = 20;

		static synchronized WindowLimiter limiter(int max)
		{
			if (max != _max)
			{
				_max = max;
				_limiter = new WindowLimiter(max, 60_000L);
			}
			return _limiter;
		}
	}
}
