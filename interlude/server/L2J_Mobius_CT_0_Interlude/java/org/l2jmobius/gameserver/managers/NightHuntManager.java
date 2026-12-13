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
package org.l2jmobius.gameserver.managers;

import java.util.function.Consumer;
import java.util.logging.Logger;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.mechanics.events.Containers;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.events.holders.OnDayNightChange;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.taskmanagers.GameTimeTaskManager;

/**
 * Manages the Day / Night Hunt cycle.<br>
 * At night: monsters gain +15% Max HP and +15% P.Atk/M.Atk, grant +35% EXP/SP, and have 2x Champion spawn chance.
 */
public class NightHuntManager
{
	private static final Logger LOGGER = Logger.getLogger(NightHuntManager.class.getName());
	
	public static final double HP_MULTIPLIER = 1.15;
	public static final double ATK_MULTIPLIER = 1.15;
	public static final double EXP_SP_MULTIPLIER = 1.35;
	public static final double CHAMPION_CHANCE_MULTIPLIER = 2.0;
	
	private boolean _initialized = false;
	
	protected NightHuntManager()
	{
	}
	
	public void init()
	{
		if (_initialized)
		{
			return;
		}
		_initialized = true;
		
		Containers.Global().addListener(new ConsumerEventListener(Containers.Global(), EventType.ON_DAY_NIGHT_CHANGE, (Consumer<OnDayNightChange>) this::onDayNightChange, this));
		LOGGER.info("NightHuntManager: Active (current phase: " + (isNightHuntActive() ? "NIGHT HUNT" : "DAYTIME") + ").");
	}
	
	private void onDayNightChange(OnDayNightChange event)
	{
		if (event == null)
		{
			return;
		}
		
		if (event.isNight())
		{
			World.broadcastToAllOnlinePlayers("[Night Hunt] Night has fallen! Monsters are +15% stronger, grant +35% EXP/SP, and have 2x Champion chance!");
			World.broadcastToAllOnlinePlayersOnScreen("Night Hunt Active! (+35% EXP/SP, 2x Champions)");
		}
		else
		{
			World.broadcastToAllOnlinePlayers("[Night Hunt] Dawn has broken! Night Hunt bonuses have ended.");
		}
	}
	
	public boolean isNightHuntActive()
	{
		return GameTimeTaskManager.getInstance().isNight();
	}
	
	public static NightHuntManager getInstance()
	{
		return SingletonHolder.INSTANCE;
	}
	
	private static class SingletonHolder
	{
		protected static final NightHuntManager INSTANCE = new NightHuntManager();
	}
}
