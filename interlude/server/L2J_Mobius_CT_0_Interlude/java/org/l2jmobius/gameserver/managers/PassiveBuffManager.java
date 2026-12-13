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

import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.enums.SkillFinishType;

/**
 * Manages passive full buffs available from Level 1 with strict 1-per-group mutual exclusion
 * and protection against active buff double-stacking.
 */
public class PassiveBuffManager
{
	public static final int BERSERKER_PASSIVE_ID = 50074;
	private static final String VAR_INIT = "PBUFF_INIT";
	
	private static final int[] BASE_PASSIVE_IDS =
	{
		50001, 50002, 50003, 50004, 50005, 50006, 50007, 50008, 50009, 50010,
		50011, 50012, 50013, 50014, 50015, 50016, 50017, 50018, 50019, 50020,
		50021, 50022, 50023, 50024, 50025, 50026, 50027, 50028, 50029, 50030,
		50031, 50032, 50033, 50034, 50035, 50036, 50037, 50038, 50039, 50040,
		50041, 50042, 50043, 50044, 50045, 50046, 50047, 50048, 50049, 50050,
		50051, 50052, 50053, 50054, 50055, 50056, 50057, 50058, 50059
	};
	
	private static final Map<String, int[]> EXCLUSIVE_GROUPS = new LinkedHashMap<>();
	private static final Map<String, String> GROUP_TITLES = new LinkedHashMap<>();
	private static final Map<Integer, String> PASSIVE_LABELS = new HashMap<>();
	private static final Map<Integer, AbnormalType> PASSIVE_TO_ABNORMAL = new HashMap<>();
	private static final Map<AbnormalType, int[]> ABNORMAL_TO_PASSIVES = new EnumMap<>(AbnormalType.class);
	
	static
	{
		EXCLUSIVE_GROUPS.put("PROPHECY", new int[] { 50060, 50061, 50062, 50063, 50064, 50065 });
		EXCLUSIVE_GROUPS.put("GREATER", new int[] { 50066, 50067 });
		EXCLUSIVE_GROUPS.put("CAT", new int[] { 50068, 50069 });
		EXCLUSIVE_GROUPS.put("UNICORN", new int[] { 50070, 50071 });
		EXCLUSIVE_GROUPS.put("DISPEL_RESIST", new int[] { 50072, 50073 });
		
		GROUP_TITLES.put("PROPHECY", "Prophecy / Chant of Victory (1 max)");
		GROUP_TITLES.put("GREATER", "Greater Might / Greater Shield (1 max)");
		GROUP_TITLES.put("CAT", "Queen of Cat (1 max)");
		GROUP_TITLES.put("UNICORN", "Unicorn Seraphim (1 max)");
		GROUP_TITLES.put("DISPEL_RESIST", "Debuff / Dispel Resist (1 max)");
		
		PASSIVE_LABELS.put(50060, "Chant of Victory");
		PASSIVE_LABELS.put(50061, "Prophecy of Water");
		PASSIVE_LABELS.put(50062, "Prophecy of Fire");
		PASSIVE_LABELS.put(50063, "Prophecy of Wind");
		PASSIVE_LABELS.put(50064, "Magnus' Chant");
		PASSIVE_LABELS.put(50065, "Victories of Pa'agrio");
		PASSIVE_LABELS.put(50066, "Greater Might");
		PASSIVE_LABELS.put(50067, "Greater Shield");
		PASSIVE_LABELS.put(50068, "Blessing of Queen");
		PASSIVE_LABELS.put(50069, "Gift of Queen");
		PASSIVE_LABELS.put(50070, "Blessing of Seraphim");
		PASSIVE_LABELS.put(50071, "Gift of Seraphim");
		PASSIVE_LABELS.put(50072, "Arcane Protection");
		PASSIVE_LABELS.put(50073, "Chant of Spirit");
		PASSIVE_LABELS.put(50074, "Berserker Spirit");
		
		// Base buffs & resists (1-to-1 with retail AbnormalType)
		map(50001, AbnormalType.PA_UP);
		map(50002, AbnormalType.PD_UP);
		map(50003, AbnormalType.MD_UP);
		map(50004, AbnormalType.ATTACK_TIME_DOWN);
		map(50005, AbnormalType.CASTING_TIME_DOWN);
		map(50006, AbnormalType.MA_UP);
		map(50007, AbnormalType.SPEED_UP);
		map(50008, AbnormalType.CRITICAL_PROB_UP);
		map(50009, AbnormalType.CRITICAL_DMG_UP);
		map(50010, AbnormalType.HIT_UP);
		map(50011, AbnormalType.AVOID_UP);
		map(50012, AbnormalType.VAMPIRIC_ATTACK);
		map(50013, AbnormalType.MAX_HP_UP);
		map(50014, AbnormalType.MAX_MP_UP);
		map(50015, AbnormalType.CANCEL_PROB_DOWN);
		map(50016, AbnormalType.MAGIC_CRITICAL_UP);
		map(50017, AbnormalType.CHEAP_MAGIC);
		map(50018, AbnormalType.HP_REGEN_UP);
		map(50019, AbnormalType.HOLY_ATTACK);
		map(50020, AbnormalType.SHIELD_PROB_UP);
		map(50021, AbnormalType.SHIELD_DEFENCE_UP);
		map(50022, AbnormalType.DMG_SHIELD);
		map(50023, AbnormalType.RESIST_DERANGEMENT);
		map(50024, AbnormalType.RESIST_SHOCK);
		map(50025, AbnormalType.RESIST_POISON);
		map(50026, AbnormalType.RESIST_BLEEDING);
		map(50027, AbnormalType.ARMOR_WATER);
		map(50028, AbnormalType.ARMOR_WIND);
		map(50029, AbnormalType.ARMOR_FIRE);
		map(50030, AbnormalType.ARMOR_HOLY);
		map(50031, AbnormalType.ARMOR_UNHOLY);
		map(50032, AbnormalType.MD_UP_ATTR);
		map(50033, AbnormalType.RESIST_HOLY_UNHOLY);
		
		// All 12 Dances
		map(50034, AbnormalType.DANCE_OF_WARRIOR);
		map(50035, AbnormalType.DANCE_OF_INSPIRATION);
		map(50036, AbnormalType.DANCE_OF_MYSTIC);
		map(50037, AbnormalType.DANCE_OF_FIRE);
		map(50038, AbnormalType.DANCE_OF_FURY);
		map(50039, AbnormalType.DANCE_OF_CONCENTRATION);
		map(50040, AbnormalType.DANCE_OF_LIGHT);
		map(50041, AbnormalType.DANCE_OF_AQUA_GUARD);
		map(50042, AbnormalType.DANCE_OF_EARTH_GUARD);
		map(50043, AbnormalType.DANCE_OF_VAMPIRE);
		map(50044, AbnormalType.DANCE_OF_PROTECTION);
		map(50045, AbnormalType.DANCE_OF_SIREN);
		
		// All 14 Songs
		map(50046, AbnormalType.SONG_OF_EARTH);
		map(50047, AbnormalType.SONG_OF_LIFE);
		map(50048, AbnormalType.SONG_OF_WATER);
		map(50049, AbnormalType.SONG_OF_WARDING);
		map(50050, AbnormalType.SONG_OF_WIND);
		map(50051, AbnormalType.SONG_OF_HUNTER);
		map(50052, AbnormalType.SONG_OF_INVOCATION);
		map(50053, AbnormalType.SONG_OF_VITALITY);
		map(50054, AbnormalType.SONG_OF_VENGEANCE);
		map(50055, AbnormalType.SONG_OF_FLAME_GUARD);
		map(50056, AbnormalType.SONG_OF_STORM_GUARD);
		map(50057, AbnormalType.SONG_OF_RENEWAL);
		map(50058, AbnormalType.SONG_OF_MEDITATION);
		map(50059, AbnormalType.SONG_OF_CHAMPION);
		
		// Exclusive groups
		mapGroup(AbnormalType.MULTI_BUFF, 50060, 50061, 50062, 50063, 50064, 50065);
		mapGroup(AbnormalType.PA_PD_UP, 50066, 50067);
		mapGroup(AbnormalType.BUFF_QUEEN_OF_CAT, 50068, 50069);
		mapGroup(AbnormalType.BUFF_UNICORN_SERAPHIM, 50070, 50071);
		mapGroup(AbnormalType.RESIST_DEBUFF_DISPEL, 50072, 50073);
		map(BERSERKER_PASSIVE_ID, AbnormalType.BERSERKER);
	}
	
	private static void map(int passiveId, AbnormalType type)
	{
		PASSIVE_TO_ABNORMAL.put(passiveId, type);
		ABNORMAL_TO_PASSIVES.put(type, new int[] { passiveId });
	}
	
	private static void mapGroup(AbnormalType type, int... passiveIds)
	{
		for (int id : passiveIds)
		{
			PASSIVE_TO_ABNORMAL.put(id, type);
		}
		ABNORMAL_TO_PASSIVES.put(type, passiveIds);
	}
	
	protected PassiveBuffManager()
	{
	}
	
	/**
	 * Ensures the player has all base passive buffs, strictly one passive per exclusive group,
	 * and removes any active buffs that overlap with passive buffs.
	 * @param player target player
	 */
	public void ensurePassiveBuffs(Player player)
	{
		if (player == null)
		{
			return;
		}
		
		boolean changed = false;
		final SkillData skillData = SkillData.getInstance();
		
		for (int id : BASE_PASSIVE_IDS)
		{
			if (player.getKnownSkill(id) == null)
			{
				final Skill skill = skillData.getSkill(id, 1);
				if (skill != null)
				{
					player.addSkill(skill, true);
					changed = true;
				}
			}
		}
		
		final boolean mage = player.isMageClass();
		for (Map.Entry<String, int[]> entry : EXCLUSIVE_GROUPS.entrySet())
		{
			final String group = entry.getKey();
			final int[] ids = entry.getValue();
			int keptId = -1;
			for (int id : ids)
			{
				final Skill existing = player.getKnownSkill(id);
				if (existing != null)
				{
					if (keptId == -1)
					{
						keptId = id;
					}
					else
					{
						player.removeSkill(existing, true);
						changed = true;
					}
				}
			}
			
			if (keptId == -1)
			{
				final int defaultId = getDefaultForGroup(group, mage);
				final Skill skill = skillData.getSkill(defaultId, 1);
				if (skill != null)
				{
					player.addSkill(skill, true);
					changed = true;
				}
			}
		}
		
		if (!player.getVariables().getBoolean(VAR_INIT, false))
		{
			player.getVariables().set(VAR_INIT, true);
			if (player.getKnownSkill(BERSERKER_PASSIVE_ID) == null)
			{
				final Skill berserk = skillData.getSkill(BERSERKER_PASSIVE_ID, 1);
				if (berserk != null)
				{
					player.addSkill(berserk, true);
					changed = true;
				}
			}
		}
		
		// Remove any active buffs already covered by passive skills so there is zero double-stacking.
		for (Map.Entry<Integer, AbnormalType> entry : PASSIVE_TO_ABNORMAL.entrySet())
		{
			if (player.getKnownSkill(entry.getKey()) != null)
			{
				player.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, entry.getValue());
			}
		}
		
		if (changed)
		{
			player.sendSkillList();
			player.broadcastUserInfo();
		}
	}
	
	private int getDefaultForGroup(String group, boolean mage)
	{
		switch (group)
		{
			case "PROPHECY":
			{
				return mage ? 50061 : 50060; // PoW : CoV
			}
			case "GREATER":
			{
				return mage ? 50067 : 50066; // Greater Shield : Greater Might
			}
			case "CAT":
			{
				return mage ? 50069 : 50068; // Gift of Queen : Blessing of Queen
			}
			case "UNICORN":
			{
				return mage ? 50071 : 50070; // Gift of Seraphim : Blessing of Seraphim
			}
			default:
			{
				return 50072; // Arcane Protection
			}
		}
	}
	
	/**
	 * Replaces any existing passive buff in {@code group} with {@code chosenPassiveId}.
	 * @param player target player
	 * @param group exclusive group key
	 * @param chosenPassiveId passive skill ID to activate
	 */
	public void selectExclusiveBuff(Player player, String group, int chosenPassiveId)
	{
		if (player == null)
		{
			return;
		}
		
		final int[] ids = EXCLUSIVE_GROUPS.get(group);
		if (ids == null)
		{
			return;
		}
		
		boolean valid = false;
		for (int id : ids)
		{
			if (id == chosenPassiveId)
			{
				valid = true;
				break;
			}
		}
		if (!valid)
		{
			return;
		}
		
		for (int id : ids)
		{
			if (id != chosenPassiveId)
			{
				final Skill oldSkill = player.getKnownSkill(id);
				if (oldSkill != null)
				{
					player.removeSkill(oldSkill, true);
				}
			}
		}
		
		if (player.getKnownSkill(chosenPassiveId) == null)
		{
			final Skill newSkill = SkillData.getInstance().getSkill(chosenPassiveId, 1);
			if (newSkill != null)
			{
				player.addSkill(newSkill, true);
			}
		}
		
		final AbnormalType type = PASSIVE_TO_ABNORMAL.get(chosenPassiveId);
		if (type != null)
		{
			player.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, type);
		}
		
		player.sendSkillList();
		player.broadcastUserInfo();
		player.sendMessage("Passive buff switched to: " + getLabel(chosenPassiveId) + ".");
	}
	
	/**
	 * Toggles passive Berserker Spirit on or off.
	 * @param player target player
	 */
	public void toggleBerserker(Player player)
	{
		if (player == null)
		{
			return;
		}
		
		final Skill existing = player.getKnownSkill(BERSERKER_PASSIVE_ID);
		if (existing != null)
		{
			player.removeSkill(existing, true);
			player.sendMessage("Passive Berserker Spirit: OFF.");
		}
		else
		{
			final Skill skill = SkillData.getInstance().getSkill(BERSERKER_PASSIVE_ID, 1);
			if (skill != null)
			{
				player.addSkill(skill, true);
				player.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, AbnormalType.BERSERKER);
			}
			player.sendMessage("Passive Berserker Spirit: ON.");
		}
		
		player.sendSkillList();
		player.broadcastUserInfo();
	}
	
	/**
	 * Applies a 1-click Fighter or Mage passive buff preset.
	 * @param player target player
	 * @param mage true for Mage preset, false for Fighter preset
	 */
	public void applyPreset(Player player, boolean mage)
	{
		if (player == null)
		{
			return;
		}
		
		ensurePassiveBuffs(player);
		selectExclusiveBuff(player, "PROPHECY", mage ? 50061 : 50060);
		selectExclusiveBuff(player, "GREATER", mage ? 50067 : 50066);
		selectExclusiveBuff(player, "CAT", mage ? 50069 : 50068);
		selectExclusiveBuff(player, "UNICORN", mage ? 50071 : 50070);
		selectExclusiveBuff(player, "DISPEL_RESIST", 50072);
		
		if (player.getKnownSkill(BERSERKER_PASSIVE_ID) == null)
		{
			final Skill berserk = SkillData.getInstance().getSkill(BERSERKER_PASSIVE_ID, 1);
			if (berserk != null)
			{
				player.addSkill(berserk, true);
				player.getEffectList().stopSkillEffects(SkillFinishType.REMOVED, AbnormalType.BERSERKER);
			}
		}
		
		player.sendSkillList();
		player.broadcastUserInfo();
		player.sendMessage("Applied " + (mage ? "Mage" : "Fighter") + " passive buff preset.");
	}
	
	/**
	 * Checks whether {@code abnormalType} is currently covered by one of the player's passive buff skills.
	 * @param player target player
	 * @param abnormalType abnormal type of an incoming active buff
	 * @return true if an equivalent passive buff is already active on {@code player}
	 */
	public boolean isCoveredByPassive(Player player, AbnormalType abnormalType)
	{
		if ((player == null) || (abnormalType == null) || abnormalType.isNone())
		{
			return false;
		}
		
		final int[] passiveIds = ABNORMAL_TO_PASSIVES.get(abnormalType);
		if (passiveIds == null)
		{
			return false;
		}
		
		for (int id : passiveIds)
		{
			if (player.getKnownSkill(id) != null)
			{
				return true;
			}
		}
		return false;
	}
	
	public Map<String, int[]> getExclusiveGroups()
	{
		return Collections.unmodifiableMap(EXCLUSIVE_GROUPS);
	}
	
	public String getGroupTitle(String group)
	{
		return GROUP_TITLES.getOrDefault(group, group);
	}
	
	public String getLabel(int passiveId)
	{
		return PASSIVE_LABELS.getOrDefault(passiveId, "Skill " + passiveId);
	}
	
	public static PassiveBuffManager getInstance()
	{
		return SingletonHolder.INSTANCE;
	}
	
	private static class SingletonHolder
	{
		protected static final PassiveBuffManager INSTANCE = new PassiveBuffManager();
	}
}
