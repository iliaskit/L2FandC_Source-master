package l2f.gameserver.handler.bbs;

import l2f.gameserver.automode.AutoMode;
import l2f.gameserver.model.Player;

public class AutoModeBoard implements ICommunityBoardHandler
{
	private static final String[] BYPASSES = new String[] { "_bbsauto" };

	@Override
	public String[] getBypassCommands()
	{
		return BYPASSES;
	}

	@Override
	public void onBypassCommand(Player player, String bypass)
	{
		if (player == null || bypass == null)
			return;
		String rest = bypass.startsWith("_bbsauto") ? bypass.substring("_bbsauto".length()) : "";
		rest = rest.startsWith("_") ? rest.substring(1) : rest;
		if (rest.isEmpty())
			AutoMode.showBoard(player);
		else
		{
			AutoMode.toggle(player, rest);
			AutoMode.showBoard(player);
		}
	}

	@Override
	public void onWriteCommand(Player player, String bypass, String arg1, String arg2, String arg3, String arg4, String arg5)
	{
	}
}
