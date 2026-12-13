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

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.entity.actor.Attackable;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.network.serverpackets.ExShowScreenMessage;
import org.l2jmobius.gameserver.network.serverpackets.MagicSkillUse;

/**
 * Tracks Weapon Mastery XP per equipped weapon instance (Lv 1 -> 5), granting +P.Atk, +M.Atk, +Crit,
 * and evolving visual enchant glow across levels.
 */
public class WeaponMasteryManager
{
	private static final Logger LOGGER = Logger.getLogger(WeaponMasteryManager.class.getName());
	
	public static final int MAX_LEVEL = 5;
	public static final int[] KILL_THRESHOLDS =
	{
		0,
		50,
		150,
		350,
		700,
		1200
	};
	public static final double[] PATK_MULTIPLIERS =
	{
		1.00,
		1.03,
		1.06,
		1.10,
		1.15,
		1.22
	};
	public static final double[] MATK_MULTIPLIERS =
	{
		1.00,
		1.03,
		1.06,
		1.10,
		1.15,
		1.22
	};
	public static final int[] CRIT_BONUSES =
	{
		0,
		10,
		20,
		35,
		50,
		75
	};
	public static final int[] MCRIT_BONUSES =
	{
		0,
		10,
		20,
		35,
		50,
		75
	};
	public static final int[] GLOW_FLOORS =
	{
		0,
		4,
		7,
		11,
		14,
		16
	};
	
	private static final String CREATE_TABLE_SQL = "CREATE TABLE IF NOT EXISTS `weapon_mastery` (`item_object_id` INT UNSIGNED NOT NULL PRIMARY KEY, `kills` INT UNSIGNED NOT NULL DEFAULT 0, `mastery_level` TINYINT UNSIGNED NOT NULL DEFAULT 0)";
	private static final String SELECT_ALL_SQL = "SELECT `item_object_id`, `kills`, `mastery_level` FROM `weapon_mastery`";
	private static final String UPSERT_SQL = "REPLACE INTO `weapon_mastery` (`item_object_id`, `kills`, `mastery_level`) VALUES (?, ?, ?)";
	
	private final Map<Integer, MasteryData> _data = new ConcurrentHashMap<>();
	private volatile boolean _initialized = false;
	
	public static final class MasteryData
	{
		public int kills;
		public int level;
		public volatile boolean dirty;
		
		MasteryData(int kills, int level, boolean dirty)
		{
			this.kills = kills;
			this.level = level;
			this.dirty = dirty;
		}
	}
	
	protected WeaponMasteryManager()
	{
	}
	
	public void init()
	{
		if (_initialized)
		{
			return;
		}
		_initialized = true;
		
		try (Connection con = DatabaseFactory.getConnection();
			Statement st = con.createStatement())
		{
			st.execute(CREATE_TABLE_SQL);
			try (ResultSet rs = st.executeQuery(SELECT_ALL_SQL))
			{
				while (rs.next())
				{
					final int itemId = rs.getInt("item_object_id");
					final int kills = rs.getInt("kills");
					final int lvl = Math.max(0, Math.min(MAX_LEVEL, rs.getInt("mastery_level")));
					_data.put(itemId, new MasteryData(kills, lvl, false));
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "WeaponMasteryManager: Failed to initialize DB table.", e);
		}
		
		ThreadPool.scheduleAtFixedRate(this::storeDirty, 60000L, 60000L);
		LOGGER.info("WeaponMasteryManager: Loaded " + _data.size() + " weapon mastery records.");
	}
	
	public void onMobKill(Player player, Attackable mob)
	{
		if ((player == null) || (mob == null) || !mob.isMonster())
		{
			return;
		}
		
		final Item weapon = player.getActiveWeaponInstance();
		if (weapon == null)
		{
			return;
		}
		
		if (!mob.isTowerMob() && (mob.getInstanceId() == 0) && (player.getLevel() > (mob.getLevel() + 12)))
		{
			return;
		}
		
		final int gained = mob.isRaid() ? 15 : (mob.isChampion() ? 3 : 1);
		final MasteryData entry = _data.computeIfAbsent(weapon.getObjectId(), k -> new MasteryData(0, 0, false));
		final int oldLevel;
		final int newLevel;
		final int totalKills;
		synchronized (entry)
		{
			oldLevel = entry.level;
			entry.kills += gained;
			totalKills = entry.kills;
			newLevel = computeLevel(totalKills);
			entry.level = newLevel;
			entry.dirty = true;
		}
		
		if (newLevel > oldLevel)
		{
			ThreadPool.execute(() -> storeSingle(weapon.getObjectId(), totalKills, newLevel));
			player.broadcastUserInfo();
			if (!AiBotManager.getInstance().isBot(player) && !player.isInOfflineMode())
			{
				player.broadcastPacket(new MagicSkillUse(player, player, 2025, 1, 500, 0));
				player.sendPacket(new ExShowScreenMessage("Weapon Mastery Lv." + newLevel + "! " + weapon.getName(), 4000));
				player.sendMessage("[Weapon Mastery] " + weapon.getName() + " reached Lv." + newLevel + "! (+" + (int) Math.round((PATK_MULTIPLIERS[newLevel] - 1.0) * 100) + "% P.Atk/M.Atk, +" + (CRIT_BONUSES[newLevel] / 10.0) + "% Crit, Glow +" + GLOW_FLOORS[newLevel] + ")");
			}
		}
		else if ((newLevel < MAX_LEVEL) && ((totalKills % 25) == 0) && !AiBotManager.getInstance().isBot(player) && !player.isInOfflineMode())
		{
			player.sendMessage("[Weapon Mastery] " + weapon.getName() + " Lv." + newLevel + " (" + totalKills + "/" + KILL_THRESHOLDS[newLevel + 1] + " XP)");
		}
	}
	
	private static int computeLevel(int kills)
	{
		for (int lvl = MAX_LEVEL; lvl >= 1; lvl--)
		{
			if (kills >= KILL_THRESHOLDS[lvl])
			{
				return lvl;
			}
		}
		return 0;
	}
	
	private void storeSingle(int itemObjectId, int kills, int level)
	{
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement(UPSERT_SQL))
		{
			ps.setInt(1, itemObjectId);
			ps.setInt(2, kills);
			ps.setInt(3, level);
			ps.executeUpdate();
			final MasteryData entry = _data.get(itemObjectId);
			if (entry != null)
			{
				synchronized (entry)
				{
					if (entry.kills == kills)
					{
						entry.dirty = false;
					}
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "WeaponMasteryManager: Failed storing single record.", e);
		}
	}
	
	public void storeDirty()
	{
		if (_data.isEmpty())
		{
			return;
		}
		
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement(UPSERT_SQL))
		{
			int count = 0;
			for (Map.Entry<Integer, MasteryData> mapEntry : _data.entrySet())
			{
				final MasteryData entry = mapEntry.getValue();
				if (!entry.dirty)
				{
					continue;
				}
				
				final int kills;
				final int level;
				synchronized (entry)
				{
					kills = entry.kills;
					level = entry.level;
					entry.dirty = false;
				}
				
				ps.setInt(1, mapEntry.getKey());
				ps.setInt(2, kills);
				ps.setInt(3, level);
				ps.addBatch();
				count++;
			}
			
			if (count > 0)
			{
				ps.executeBatch();
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "WeaponMasteryManager: Failed saving dirty records.", e);
		}
	}
	
	public int getMasteryLevel(Item weapon)
	{
		if (weapon == null)
		{
			return 0;
		}
		final MasteryData entry = _data.get(weapon.getObjectId());
		return (entry != null) ? entry.level : 0;
	}
	
	public int getKills(Item weapon)
	{
		if (weapon == null)
		{
			return 0;
		}
		final MasteryData entry = _data.get(weapon.getObjectId());
		return (entry != null) ? entry.kills : 0;
	}
	
	public int getGlowLevel(Item weapon)
	{
		return GLOW_FLOORS[getMasteryLevel(weapon)];
	}
	
	public double getPAtkMultiplier(Player player)
	{
		if (player == null)
		{
			return 1.0;
		}
		return PATK_MULTIPLIERS[getMasteryLevel(player.getActiveWeaponInstance())];
	}
	
	public double getMAtkMultiplier(Player player)
	{
		if (player == null)
		{
			return 1.0;
		}
		return MATK_MULTIPLIERS[getMasteryLevel(player.getActiveWeaponInstance())];
	}
	
	public int getCritBonus(Player player)
	{
		if (player == null)
		{
			return 0;
		}
		return CRIT_BONUSES[getMasteryLevel(player.getActiveWeaponInstance())];
	}
	
	public int getMCritBonus(Player player)
	{
		if (player == null)
		{
			return 0;
		}
		return MCRIT_BONUSES[getMasteryLevel(player.getActiveWeaponInstance())];
	}
	
	public String formatSummary(Player player)
	{
		if (player == null)
		{
			return "None";
		}
		final Item wpn = player.getActiveWeaponInstance();
		if (wpn == null)
		{
			return "<font color=\"8E95A5\">No weapon equipped</font>";
		}
		final int lvl = getMasteryLevel(wpn);
		final int kills = getKills(wpn);
		if (lvl >= MAX_LEVEL)
		{
			return "<font color=\"E2C285\">Lv.5 MAX</font> <font color=\"5CE19A\">(" + kills + " kills)</font>";
		}
		final int next = KILL_THRESHOLDS[lvl + 1];
		return "<font color=\"E2C285\">Lv." + lvl + "</font> <font color=\"8E95A5\">(" + kills + "/" + next + ")</font>";
	}
	
	public static WeaponMasteryManager getInstance()
	{
		return SingletonHolder.INSTANCE;
	}
	
	private static class SingletonHolder
	{
		protected static final WeaponMasteryManager INSTANCE = new WeaponMasteryManager();
	}
}
