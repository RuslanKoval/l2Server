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

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.handler.IVoicedCommandHandler;
import org.l2jmobius.gameserver.managers.WeaponMasteryManager;
import org.l2jmobius.gameserver.network.serverpackets.NpcHtmlMessage;

/**
 * Voiced command (.wm / .mastery) displaying equipped Weapon Mastery progress and tier bonuses.
 */
public class WeaponMastery implements IVoicedCommandHandler
{
	private static final String[] VOICED_COMMANDS =
	{
		"wm",
		"mastery"
	};
	
	@Override
	public boolean onCommand(String command, Player activeChar, String params)
	{
		if (activeChar == null)
		{
			return false;
		}
		
		showHtml(activeChar);
		return true;
	}
	
	private void showHtml(Player player)
	{
		final WeaponMasteryManager mgr = WeaponMasteryManager.getInstance();
		final Item wpn = player.getActiveWeaponInstance();
		
		final StringBuilder sb = new StringBuilder(3072);
		sb.append("<html><title>Weapon Mastery</title><body><center>");
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=266 align=\"center\"><font color=\"E2C285\">WEAPON MASTERY (Lv.1 - Lv.5)</font></td></tr>");
		sb.append("<tr><td fixwidth=266 align=\"center\"><font color=\"8E95A5\">Weapons gain XP per monster kill (+3 Champ, +15 Raid)</font></td></tr>");
		sb.append("<tr><td fixwidth=266 align=\"center\"><img src=\"L2UI.SquareGray\" width=266 height=1></td></tr>");
		sb.append("</table>");
		
		if (wpn == null)
		{
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=4 bgcolor=\"1D212B\">");
			sb.append("<tr><td fixwidth=262 align=\"center\"><font color=\"E06C75\">Equip a weapon to view its mastery progress.</font></td></tr>");
			sb.append("</table>");
		}
		else
		{
			final int lvl = mgr.getMasteryLevel(wpn);
			final int kills = mgr.getKills(wpn);
			final int next = (lvl < WeaponMasteryManager.MAX_LEVEL) ? WeaponMasteryManager.KILL_THRESHOLDS[lvl + 1] : WeaponMasteryManager.KILL_THRESHOLDS[WeaponMasteryManager.MAX_LEVEL];
			final int pct = (lvl >= WeaponMasteryManager.MAX_LEVEL) ? 100 : (int) Math.min(100, Math.round((kills * 100.0) / next));
			final int atkPct = (int) Math.round((WeaponMasteryManager.PATK_MULTIPLIERS[lvl] - 1.0) * 100);
			final double critPct = WeaponMasteryManager.CRIT_BONUSES[lvl] / 10.0;
			final int glow = WeaponMasteryManager.GLOW_FLOORS[lvl];
			
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=3 bgcolor=\"1D212B\">");
			sb.append("<tr><td fixwidth=262><font color=\"E6E8EC\">").append(wpn.getName()).append("</font> <font color=\"E2C285\">[Lv.").append(lvl).append("]</font></td></tr>");
			sb.append("<tr><td fixwidth=262><font color=\"8E95A5\">XP:</font> <font color=\"5CE19A\">").append(kills).append(" / ").append(next).append("</font> <font color=\"8E95A5\">(").append(pct).append("%)</font></td></tr>");
			sb.append("<tr><td fixwidth=262><font color=\"8E95A5\">Active:</font> <font color=\"6EC1FF\">+").append(atkPct).append("% P/M.Atk, +").append(critPct).append("% Crit, Glow +").append(glow).append("</font></td></tr>");
			sb.append("</table>");
		}
		
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1F242E\">");
		sb.append("<tr><td fixwidth=266><font color=\"B89B67\">MASTERY TIERS</font></td></tr></table>");
		for (int i = 1; i <= WeaponMasteryManager.MAX_LEVEL; i++)
		{
			final String bg = ((i % 2) == 1) ? "171A21" : "1D212B";
			final int atkPct = (int) Math.round((WeaponMasteryManager.PATK_MULTIPLIERS[i] - 1.0) * 100);
			final double critPct = WeaponMasteryManager.CRIT_BONUSES[i] / 10.0;
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"").append(bg).append("\"><tr>");
			sb.append("<td fixwidth=42><font color=\"E2C285\">Lv.").append(i).append("</font></td>");
			sb.append("<td fixwidth=60><font color=\"8E95A5\">").append(WeaponMasteryManager.KILL_THRESHOLDS[i]).append(" XP</font></td>");
			sb.append("<td fixwidth=164><font color=\"5CE19A\">+").append(atkPct).append("% Atk, +").append(critPct).append("% Crit, +").append(WeaponMasteryManager.GLOW_FLOORS[i]).append(" Glow</font></td>");
			sb.append("</tr></table>");
		}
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
