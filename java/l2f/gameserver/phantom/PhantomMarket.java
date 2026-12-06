package l2f.gameserver.phantom;

import java.util.concurrent.ConcurrentHashMap;

import l2f.gameserver.model.items.ItemInstance;
import l2f.gameserver.templates.item.ItemTemplate;

/**
 * Remembers the last price a phantom asked for an item id and blends it into the next quote.
 */
public final class PhantomMarket
{
	private static final ConcurrentHashMap<Integer, Long> PRICES = new ConcurrentHashMap<Integer, Long>();

	private PhantomMarket()
	{
	}

	public static long quote(ItemInstance item, long referenceQuote)
	{
		if (item == null || item.getItemId() == ItemTemplate.ITEM_ID_ADENA)
			return Math.max(1L, referenceQuote);
		Long known = PRICES.get(Integer.valueOf(item.getItemId()));
		if (known == null || known.longValue() < 1L)
			return Math.max(1L, referenceQuote);
		long market = known.longValue();
		long blended = market * 70L / 100L + Math.max(1L, referenceQuote) * 30L / 100L;
		return Math.max(1L, blended);
	}

	public static void remember(int itemId, long price)
	{
		if (itemId > 0 && itemId != ItemTemplate.ITEM_ID_ADENA && price > 0L)
			PRICES.put(Integer.valueOf(itemId), Long.valueOf(price));
	}
}
