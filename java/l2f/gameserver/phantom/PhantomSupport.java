package l2f.gameserver.phantom;

import java.util.ArrayDeque;

/**
 * Pure helpers for the phantom social AI: chat cleanup, level-to-grade, and a sliding-window rate limit.
 * No game objects, so the self-check can run without booting the server.
 */
public final class PhantomSupport
{
	private PhantomSupport()
	{
	}

	/**
	 * Retail-ish grade band for a level. 0 = no-grade ... 7 = S84.
	 */
	public static int expectedGrade(int level)
	{
		if (level < 20)
			return 0;
		if (level < 40)
			return 1;
		if (level < 52)
			return 2;
		if (level < 61)
			return 3;
		if (level < 76)
			return 4;
		if (level < 80)
			return 5;
		if (level < 84)
			return 6;
		return 7;
	}

	/**
	 * One chat line safe to put in a Say2 packet: no controls, no markup, bounded length.
	 */
	public static String sanitize(String text, int maxChars)
	{
		if (text == null)
			return "";

		int cap = maxChars < 1 ? 1 : maxChars;
		StringBuilder out = new StringBuilder(Math.min(text.length(), cap));
		boolean space = false;
		for (int i = 0; i < text.length() && out.length() < cap; i++)
		{
			char c = text.charAt(i);
			if (c == '<' || c == '>' || c == '\u0000')
				continue;
			if (c < 32 || c == 127)
			{
				if (!space && out.length() > 0)
				{
					out.append(' ');
					space = true;
				}
				continue;
			}
			if (c == ' ')
			{
				if (space || out.length() == 0)
					continue;
				space = true;
				out.append(' ');
				continue;
			}
			space = false;
			out.append(c);
		}
		return out.toString().trim();
	}

	/**
	 * Allows at most {@code max} acquisitions inside a rolling window.
	 */
	public static final class WindowLimiter
	{
		private final int _max;
		private final long _windowMs;
		private final ArrayDeque<Long> _hits = new ArrayDeque<Long>();

		public WindowLimiter(int max, long windowMs)
		{
			_max = max;
			_windowMs = windowMs < 1L ? 1L : windowMs;
		}

		public synchronized boolean tryAcquire(long now)
		{
			if (_max <= 0)
				return false;
			while (!_hits.isEmpty() && now - _hits.peekFirst().longValue() >= _windowMs)
				_hits.removeFirst();
			if (_hits.size() >= _max)
				return false;
			_hits.addLast(Long.valueOf(now));
			return true;
		}

		public synchronized int size()
		{
			return _hits.size();
		}
	}

	public static void selfCheck()
	{
		if (expectedGrade(1) != 0 || expectedGrade(20) != 1 || expectedGrade(52) != 3 || expectedGrade(85) != 7)
			throw new IllegalStateException("expectedGrade");

		String cleaned = sanitize("  hello\n<world>\tthere  ", 80);
		if (!"hello world there".equals(cleaned))
			throw new IllegalStateException("sanitize: [" + cleaned + "]");
		if (sanitize("abcdef", 3).length() != 3)
			throw new IllegalStateException("sanitize cap");

		WindowLimiter limiter = new WindowLimiter(2, 1000L);
		if (!limiter.tryAcquire(0L) || !limiter.tryAcquire(10L) || limiter.tryAcquire(20L))
			throw new IllegalStateException("limiter reject");
		if (!limiter.tryAcquire(1000L))
			throw new IllegalStateException("limiter window");
	}

	public static void main(String[] args)
	{
		selfCheck();
		System.out.println("PhantomSupport self-check ok");
	}
}
