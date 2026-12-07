package l2f.gameserver.handler.voicecommands.impl;

import l2f.gameserver.automode.AutoMode;
import l2f.gameserver.handler.voicecommands.IVoicedCommandHandler;
import l2f.gameserver.model.Player;
import l2f.gameserver.network.serverpackets.NpcHtmlMessage;

public class AutoModeVoice implements IVoicedCommandHandler
{
	private static final String[] COMMANDS = new String[] { "auto" };

	@Override
	public boolean useVoicedCommand(String command, Player player, String args)
	{
		if (player == null || !"auto".equalsIgnoreCase(command))
			return false;
		String flag = args == null ? "" : args.trim().toLowerCase();
		if (flag.isEmpty() || "page".equals(flag) || "status".equals(flag))
		{
			NpcHtmlMessage html = new NpcHtmlMessage(0);
			html.setHtml(AutoMode.page(player));
			player.sendPacket(html);
			return true;
		}
		AutoMode.toggle(player, flag);
		return true;
	}

	@Override
	public String[] getVoicedCommandList()
	{
		return COMMANDS;
	}
}
