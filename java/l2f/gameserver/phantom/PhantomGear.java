package l2f.gameserver.phantom;

import java.util.ArrayList;
import java.util.List;

import l2f.gameserver.Config;
import l2f.gameserver.model.PhantomPlayers;
import l2f.gameserver.model.Player;
import l2f.gameserver.model.items.Inventory;
import l2f.gameserver.model.items.ItemInstance;
import l2f.gameserver.templates.item.ItemTemplate;
import l2f.gameserver.templates.item.WeaponTemplate;
import l2f.gameserver.templates.item.WeaponTemplate.WeaponType;
import l2f.gameserver.phantom.PhantomSocial.Mind;

/**
 * Keep, sell, or equip. Uses gear the phantom already owns and, when naked, the existing
 * shop-list equip helpers. Does not invent enchants or multisell purchases on its own.
 */
public final class PhantomGear
{
	private PhantomGear()
	{
	}

	public static void consider(Player player, Mind mind)
	{
		if (player == null || mind == null || player.isInStoreMode() || player.isInOlympiadMode())
			return;
		if (player.isCastingNow() || player.isAttackingNow())
			return;

		long now = System.currentTimeMillis();
		int desired = desiredGrade(player);
		boolean changed = equipBetterFromInventory(player, desired);

		if (player.getActiveWeaponInstance() == null && now - mind.lastGear > 120000L)
		{
			mind.lastGear = now;
			PhantomPlayers.equipWeapon(player, Math.min(desired, Config.PHANTOM_MAX_WEAPON_GRADE));
			if (player.getInventory().getPaperdollItem(Inventory.PAPERDOLL_CHEST) == null)
				PhantomPlayers.equipArmor(player, Math.min(desired, Config.PHANTOM_MAX_ARMOR_GRADE));
			changed = player.getActiveWeaponInstance() != null;
		}

		if (changed && now - mind.lastChat > 20000L)
			PhantomChat.ambient(player, mind, "hunt");
	}

	private static boolean equip(Player player, ItemInstance item)
	{
		try
		{
			player.getInventory().equipItem(item);
			return item.isEquipped();
		}
		catch (Exception e)
		{
			return false;
		}
	}

	public static int desiredGrade(Player player)
	{
		int expected = PhantomSupport.expectedGrade(player.getLevel());
		int cap = Config.PHANTOM_MAX_WEAPON_GRADE;
		if (player.getClassId().isMage())
			cap = Math.min(cap, Config.PHANTOM_MAX_ARMOR_GRADE);
		return Math.max(0, Math.min(expected, cap));
	}

	/**
	 * @return true when something was equipped
	 */
	public static boolean equipBetterFromInventory(Player player, int desiredGrade)
	{
		WeaponType wanted = PhantomPlayers.getAppropreateWeaponType(player);
		ItemInstance equippedWeapon = player.getActiveWeaponInstance();
		int weaponGrade = equippedWeapon == null ? -1 : equippedWeapon.getCrystalType().ordinal();
		ItemInstance chest = player.getInventory().getPaperdollItem(Inventory.PAPERDOLL_CHEST);
		int armorGrade = chest == null ? -1 : chest.getCrystalType().ordinal();
		boolean equipped = false;
		int scanned = 0;

		for (ItemInstance item : player.getInventory().getItems())
		{
			if (item == null || item.isEquipped())
				continue;
			if (++scanned > 80)
				break;
			if (item.isWeapon())
			{
				WeaponTemplate weapon = (WeaponTemplate) item.getTemplate();
				if (weapon.getItemType() != wanted)
					continue;
				int grade = item.getCrystalType().ordinal();
				if (grade > desiredGrade || grade > Config.PHANTOM_MAX_WEAPON_GRADE)
					continue;
				if (grade > weaponGrade && equip(player, item))
				{
					weaponGrade = grade;
					equipped = true;
				}
			}
			else if (item.isArmor() && !item.isAccessory())
			{
				int grade = item.getCrystalType().ordinal();
				int body = item.getBodyPart();
				if (body != ItemTemplate.SLOT_CHEST && body != ItemTemplate.SLOT_FULL_ARMOR)
					continue;
				if (grade > desiredGrade || grade > Config.PHANTOM_MAX_ARMOR_GRADE)
					continue;
				if (grade > armorGrade && equip(player, item))
				{
					armorGrade = grade;
					equipped = true;
				}
			}
		}
		return equipped;
	}

	/**
	 * Unequipped gear this phantom does not need. Equipped items, adena, shots and the best
	 * class weapon stay in the bag.
	 */
	public static ItemInstance findSurplus(Player player)
	{
		List<ItemInstance> all = collectSurplus(player, 1);
		return all.isEmpty() ? null : all.get(0);
	}

	public static List<ItemInstance> collectSurplus(Player player, int max)
	{
		List<ItemInstance> found = new ArrayList<ItemInstance>();
		if (player == null || max < 1)
			return found;

		int desired = desiredGrade(player);
		WeaponType wanted = PhantomPlayers.getAppropreateWeaponType(player);
		ItemInstance equippedWeapon = player.getActiveWeaponInstance();
		int weaponGrade = equippedWeapon == null ? -1 : equippedWeapon.getCrystalType().ordinal();
		ItemInstance chestItem = player.getInventory().getPaperdollItem(Inventory.PAPERDOLL_CHEST);
		int wornGrade = chestItem == null ? -1 : chestItem.getCrystalType().ordinal();
		int scanned = 0;

		for (ItemInstance item : player.getInventory().getItems())
		{
			if (item == null || item.isEquipped() || item.getCount() < 1)
				continue;
			if (++scanned > 80)
				break;
			if (item.getItemId() == ItemTemplate.ITEM_ID_ADENA || item.isArrow() || item.isShadowItem())
				continue;
			if (!item.canBeTraded(player))
				continue;

			boolean sell = false;
			if (item.isWeapon())
			{
				WeaponTemplate weapon = (WeaponTemplate) item.getTemplate();
				int grade = item.getCrystalType().ordinal();
				if (weapon.getItemType() != wanted)
					sell = true;
				else if (grade < weaponGrade)
					sell = true;
				else if (grade == weaponGrade && equippedWeapon != null)
					sell = true;
			}
			else if (item.isArmor() || item.isAccessory())
			{
				int grade = item.getCrystalType().ordinal();
				if (wornGrade >= 0 && grade <= wornGrade && grade <= desired)
					sell = true;
			}

			if (!sell)
				continue;

			found.add(item);
			if (found.size() >= max)
				break;
		}
		return found;
	}

	public static boolean isUpgradeFor(Player player, ItemInstance item)
	{
		if (player == null || item == null || item.isEquipped())
			return false;
		int desired = desiredGrade(player);
		int grade = item.getCrystalType().ordinal();
		if (grade > desired)
			return false;
		if (item.isWeapon())
		{
			WeaponType wanted = PhantomPlayers.getAppropreateWeaponType(player);
			if (((WeaponTemplate) item.getTemplate()).getItemType() != wanted)
				return false;
			if (grade > Config.PHANTOM_MAX_WEAPON_GRADE)
				return false;
			ItemInstance equipped = player.getActiveWeaponInstance();
			int have = equipped == null ? -1 : equipped.getCrystalType().ordinal();
			return grade > have;
		}
		if (item.isArmor() && !item.isAccessory())
		{
			if (grade > Config.PHANTOM_MAX_ARMOR_GRADE)
				return false;
			ItemInstance chest = player.getInventory().getPaperdollItem(Inventory.PAPERDOLL_CHEST);
			int have = chest == null ? -1 : chest.getCrystalType().ordinal();
			return grade > have;
		}
		return false;
	}

	public static long itemValue(ItemInstance item)
	{
		if (item == null)
			return 0L;
		if (item.getItemId() == ItemTemplate.ITEM_ID_ADENA)
			return item.getCount();
		long ref = item.getReferencePrice();
		if (ref < 1L)
			ref = 1L;
		long enchant = 100L + (long) item.getEnchantLevel() * 40L;
		long count = item.getCount() < 1L ? 1L : item.getCount();
		if (ref > Long.MAX_VALUE / enchant)
			return Long.MAX_VALUE / 4L;
		long each = ref * enchant / 100L;
		if (count > 1L && each > Long.MAX_VALUE / count)
			return Long.MAX_VALUE / 4L;
		return each * count;
	}

	public static long tradeValue(Player owner, l2f.gameserver.model.items.TradeItem tradeItem)
	{
		if (tradeItem == null)
			return 0L;
		if (tradeItem.getItemId() == ItemTemplate.ITEM_ID_ADENA)
			return tradeItem.getCount();
		if (owner != null)
		{
			ItemInstance real = owner.getInventory().getItemByObjectId(tradeItem.getObjectId());
			if (real != null)
			{
				long one = itemValue(real);
				if (real.getCount() > 0 && tradeItem.getCount() != real.getCount())
				{
					if (one > Long.MAX_VALUE / 4L)
						return one;
					return one / Math.max(1L, real.getCount()) * tradeItem.getCount();
				}
				return one;
			}
		}
		long ref = tradeItem.getReferencePrice();
		if (ref < 1L)
			ref = 1L;
		long enchant = 100L + (long) tradeItem.getEnchantLevel() * 40L;
		return ref * enchant / 100L * Math.max(1L, tradeItem.getCount());
	}
}
