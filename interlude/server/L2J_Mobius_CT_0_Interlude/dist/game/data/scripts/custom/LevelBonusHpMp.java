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
package custom;

import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.mechanics.events.Containers;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.OnPlayerLevelChanged;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.OnPlayerLogin;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.mechanics.skill.Skill;

/**
 * Grants +100 flat Max HP and +100 flat Max MP per character level (after CON/MEN and % buff multipliers).
 */
public class LevelBonusHpMp
{
	private static final Logger LOGGER = Logger.getLogger(LevelBonusHpMp.class.getName());
	
	private static final int SKILL_ID = 50199;
	private static final int MAX_LEVEL = 80;
	private static final long SYNC_INTERVAL_MS = 15000L;
	
	public LevelBonusHpMp()
	{
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_PLAYER_LOGIN, (Consumer<OnPlayerLogin>) e -> sync(e.getPlayer()), this));
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_PLAYER_LEVEL_CHANGED, (Consumer<OnPlayerLevelChanged>) e -> sync(e.getPlayer()), this));
		ThreadPool.scheduleAtFixedRate(this::syncAll, SYNC_INTERVAL_MS, SYNC_INTERVAL_MS);
		LOGGER.info("LevelBonusHpMp: Active flat +100 HP / +100 MP per level (skill " + SKILL_ID + ").");
	}
	
	private void syncAll()
	{
		for (Player player : World.getPlayers())
		{
			try
			{
				sync(player);
			}
			catch (Exception e)
			{
				LOGGER.log(Level.WARNING, "LevelBonusHpMp: Error syncing player", e);
			}
		}
	}
	
	private void sync(Player player)
	{
		if ((player == null) || !player.isOnline())
		{
			return;
		}
		
		final int targetLvl = Math.max(1, Math.min(MAX_LEVEL, player.getLevel()));
		if (player.getSkillLevel(SKILL_ID) == targetLvl)
		{
			return;
		}
		
		final Skill skill = SkillData.getInstance().getSkill(SKILL_ID, targetLvl);
		if (skill == null)
		{
			return;
		}
		
		player.addSkill(skill, false);
		if (player.getCurrentHp() > player.getMaxHp())
		{
			player.setCurrentHp(player.getMaxHp());
		}
		if (player.getCurrentMp() > player.getMaxMp())
		{
			player.setCurrentMp(player.getMaxMp());
		}
		
		if (!player.isInOfflineMode())
		{
			player.sendSkillList();
		}
		player.broadcastUserInfo();
	}
	
	public static void main(String[] args)
	{
		new LevelBonusHpMp();
	}
}
