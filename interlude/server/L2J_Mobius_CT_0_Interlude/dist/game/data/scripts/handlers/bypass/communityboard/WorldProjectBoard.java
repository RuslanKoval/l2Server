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
package handlers.bypass.communityboard;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.handler.IParseBoardHandler;
import org.l2jmobius.gameserver.managers.WorldProjectManager;

/**
 * Community Board handler for the World Project (_bbsworld).
 */
public class WorldProjectBoard implements IParseBoardHandler
{
	private static final String[] COMMANDS =
	{
		"_bbsworld"
	};
	
	@Override
	public String[] getCommandList()
	{
		return COMMANDS;
	}
	
	@Override
	public boolean onCommand(String command, Player player)
	{
		if (player == null)
		{
			return false;
		}
		
		final WorldProjectManager mgr = WorldProjectManager.getInstance();
		if (command.equals("_bbsworld"))
		{
			mgr.showBoard(player);
		}
		else if (command.equals("_bbsworld;mats"))
		{
			mgr.donateAllBasicMats(player);
		}
		else if (command.equals("_bbsworld;tpboss"))
		{
			mgr.teleportToBoss(player);
		}
		else if (command.startsWith("_bbsworld;adena;"))
		{
			try
			{
				final long amount = Long.parseLong(command.substring("_bbsworld;adena;".length()).trim());
				mgr.donateAdena(player, amount);
			}
			catch (NumberFormatException ignored)
			{
				mgr.showBoard(player);
			}
		}
		else if (command.startsWith("_bbsworld;fa;"))
		{
			try
			{
				final long amount = Long.parseLong(command.substring("_bbsworld;fa;".length()).trim());
				mgr.donateFa(player, amount);
			}
			catch (NumberFormatException ignored)
			{
				mgr.showBoard(player);
			}
		}
		return true;
	}
}
