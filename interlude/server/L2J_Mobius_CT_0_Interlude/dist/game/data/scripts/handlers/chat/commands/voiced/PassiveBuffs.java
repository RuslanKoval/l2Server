/*
 * Copyright (c) 2013 L2jMobius
 * 
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 * 
 * The above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 * 
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
 * WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR
 * IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package handlers.chat.commands.voiced;

import java.util.Map;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.handler.IVoicedCommandHandler;
import org.l2jmobius.gameserver.managers.PassiveBuffManager;
import org.l2jmobius.gameserver.network.serverpackets.NpcHtmlMessage;

/**
 * Voiced command (.pbuff) to view and switch mutually exclusive passive buffs.
 */
public class PassiveBuffs implements IVoicedCommandHandler
{
	private static final String[] VOICED_COMMANDS =
	{
		"pbuff"
	};
	
	private static String getPassiveIcon(int skillId)
	{
		switch (skillId)
		{
			case 50060:
				return "icon.skill1363";
			case 50061:
				return "icon.skill1355";
			case 50062:
				return "icon.skill1356";
			case 50063:
				return "icon.skill1357";
			case 50064:
				return "icon.skill1413";
			case 50065:
				return "icon.skill1414";
			case 50066:
				return "icon.skill1388";
			case 50067:
				return "icon.skill1389";
			case 50068:
				return "icon.skill4699";
			case 50069:
				return "icon.skill4700";
			case 50070:
				return "icon.skill4702";
			case 50071:
				return "icon.skill4703";
			case 50072:
				return "icon.skill1354";
			case 50073:
				return "icon.skill1362";
			case 50074:
				return "icon.skill1062";
			default:
				return "icon.skill1040";
		}
	}
	
	@Override
	public boolean onCommand(String command, Player activeChar, String params)
	{
		if (activeChar == null)
		{
			return false;
		}
		
		final PassiveBuffManager manager = PassiveBuffManager.getInstance();
		if ((params != null) && !params.isEmpty())
		{
			final String[] args = params.trim().split("\\s+");
			if ((args.length == 3) && "set".equalsIgnoreCase(args[0]))
			{
				try
				{
					manager.selectExclusiveBuff(activeChar, args[1].toUpperCase(), Integer.parseInt(args[2]));
				}
				catch (NumberFormatException ignored)
				{
				}
			}
			else if ((args.length == 2) && "preset".equalsIgnoreCase(args[0]))
			{
				manager.applyPreset(activeChar, "mage".equalsIgnoreCase(args[1]));
			}
			else if ("berserk".equalsIgnoreCase(args[0]))
			{
				manager.toggleBerserker(activeChar);
			}
			else if ("refresh".equalsIgnoreCase(args[0]))
			{
				manager.ensurePassiveBuffs(activeChar);
				activeChar.sendMessage("Passive buffs synchronized.");
			}
		}
		else
		{
			manager.ensurePassiveBuffs(activeChar);
		}
		
		showHtml(activeChar, manager);
		return true;
	}
	
	private void showHtml(Player player, PassiveBuffManager manager)
	{
		final StringBuilder sb = new StringBuilder(4096);
		sb.append("<html><title>Passive Buffs (Lv.1+)</title><body><center>");
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=266 align=\"center\"><img src=\"L2UI.SquareBlank\" width=1 height=2></td></tr>");
		sb.append("<tr><td fixwidth=266 align=\"center\"><font color=\"E2C285\">PASSIVE BUFFS (Lv.1+)</font></td></tr>");
		sb.append("<tr><td fixwidth=266 align=\"center\"><font color=\"8E95A5\">1 active buff per exclusive group</font></td></tr>");
		sb.append("<tr><td fixwidth=266 align=\"center\"><img src=\"L2UI.SquareGray\" width=266 height=1></td></tr>");
		sb.append("</table>");
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=3 bgcolor=\"1D212B\"><tr>");
		sb.append("<td fixwidth=88 align=center><button value=\"Fighter\" action=\"bypass voice .pbuff preset fighter\" width=82 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
		sb.append("<td fixwidth=88 align=center><button value=\"Mage\" action=\"bypass voice .pbuff preset mage\" width=82 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
		sb.append("<td fixwidth=88 align=center><button value=\"Refresh\" action=\"bypass voice .pbuff refresh\" width=82 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
		sb.append("</tr></table>");
		
		for (Map.Entry<String, int[]> entry : manager.getExclusiveGroups().entrySet())
		{
			final String group = entry.getKey();
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1F242E\"><tr><td fixwidth=266><font color=\"E2C285\">");
			sb.append(manager.getGroupTitle(group));
			sb.append("</font></td></tr></table>");
			int row = 0;
			for (int id : entry.getValue())
			{
				final boolean active = player.getKnownSkill(id) != null;
				final String label = manager.getLabel(id);
				final String bg = ((row++ % 2) == 0) ? "171A21" : "1D212B";
				sb.append("<table width=270 border=0 cellspacing=0 cellpadding=1 bgcolor=\"").append(bg).append("\"><tr>");
				sb.append("<td fixwidth=22><img src=\"").append(getPassiveIcon(id)).append("\" width=16 height=16></td>");
				sb.append("<td fixwidth=174>");
				sb.append(active ? "<font color=\"5CE19A\">" : "<font color=\"E6E8EC\">").append(label).append("</font>");
				sb.append("</td><td fixwidth=66 align=right>");
				if (active)
				{
					sb.append("<font color=\"5CE19A\">ACTIVE</font>");
				}
				else
				{
					sb.append("<button value=\"Select\" action=\"bypass voice .pbuff set ").append(group).append(' ').append(id).append("\" width=62 height=20 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\">");
				}
				sb.append("</td></tr></table>");
			}
		}
		
		final boolean berserkOn = player.getKnownSkill(PassiveBuffManager.BERSERKER_PASSIVE_ID) != null;
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1F242E\"><tr>");
		sb.append("<td fixwidth=22><img src=\"icon.skill1062\" width=16 height=16></td>");
		sb.append("<td fixwidth=174><font color=\"E2C285\">Berserker Spirit:</font> ");
		sb.append(berserkOn ? "<font color=\"5CE19A\">ON</font>" : "<font color=\"E06C75\">OFF</font>");
		sb.append("</td><td fixwidth=66 align=right><button value=\"");
		sb.append(berserkOn ? "Disable" : "Enable");
		sb.append("\" action=\"bypass voice .pbuff berserk\" width=62 height=20 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\"></td></tr></table>");
		sb.append("</center></body></html>");
		
		final NpcHtmlMessage html = new NpcHtmlMessage();
		html.setHtml(sb.toString());
		player.sendPacket(html);
	}
	
	@Override
	public String[] getCommandList()
	{
		return VOICED_COMMANDS;
	}
}
