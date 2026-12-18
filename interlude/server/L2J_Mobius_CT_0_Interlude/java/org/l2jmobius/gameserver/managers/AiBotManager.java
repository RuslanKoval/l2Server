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
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.custom.AiBotsConfig;
import org.l2jmobius.gameserver.config.custom.AutoPotionsConfig;
import org.l2jmobius.gameserver.data.sql.CharInfoTable;
import org.l2jmobius.gameserver.data.xml.ExperienceData;
import org.l2jmobius.gameserver.data.xml.InitialEquipmentData;
import org.l2jmobius.gameserver.data.xml.PlayerTemplateData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.appearance.PlayerAppearance;
import org.l2jmobius.gameserver.entity.actor.enums.creature.Race;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.enums.player.PrivateStoreType;
import org.l2jmobius.gameserver.entity.actor.templates.PlayerTemplate;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.groups.PartyDistributionType;
import org.l2jmobius.gameserver.entity.groups.PartyMessageType;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.holders.InitialEquipment;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.type.CrystalType;
import org.l2jmobius.gameserver.entity.item.type.WeaponType;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.mechanics.effects.EffectType;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.holders.SkillLearn;
import org.l2jmobius.gameserver.network.GameClient;
import org.l2jmobius.gameserver.network.enums.ChatType;
import org.l2jmobius.gameserver.network.holders.TradeList;
import org.l2jmobius.gameserver.network.serverpackets.CreatureSay;
import org.l2jmobius.gameserver.network.serverpackets.JoinParty;
import org.l2jmobius.gameserver.network.serverpackets.PrivateStoreMsgBuy;
import org.l2jmobius.gameserver.network.serverpackets.PrivateStoreMsgSell;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager;
import org.l2jmobius.gameserver.taskmanagers.AutoPotionTaskManager;
import org.l2jmobius.gameserver.taskmanagers.AutoUseTaskManager;

/**
 * Manages autonomous real-player AI bots that start at Level 1 in their native racial towns,
 * level up with server rates, trade in private stores or direct trades, chat, and join player parties.
 */
public class AiBotManager
{
	private static final Logger LOGGER = Logger.getLogger(AiBotManager.class.getName());
	
	private static final int[] STARTER_CLASS_IDS =
	{
		0,  // Human Fighter
		10, // Human Mystic
		18, // Elven Fighter
		25, // Elven Mystic
		31, // Dark Fighter
		38, // Dark Mystic
		44, // Orc Fighter
		10, // Human Mystic (converted from Orc Mystic to boost Bishop pool)
		53  // Dwarf Fighter
	};
	
	private static final String[] BOT_NAMES =
	{
		"Koval", "Borys", "Svitlana", "Taras", "Olena", "Maksym", "Nadia", "Danylo",
		"Iryna", "Yaroslav", "Kateryna", "Bogdan", "Oksana", "Stepan", "Solomiya",
		"Nazar", "Zoryana", "Hryhoriy", "Vira", "Mykola", "Daria", "Ostap", "Lesia",
		"Roman", "Roksolana", "Vasyl", "Mariya", "Lev", "Sofiya", "Pavlo",
		"Aurelius", "Selena", "Valkor", "Lyra", "Kaelen", "Korgath", "Bram", "Evi",
		"Andriy", "Dmytro", "Yulia", "Ksenia", "Oleh", "Ihor", "Viktoria", "Marta",
		"Rostyslav", "Polina", "Serhiy", "Alina", "Yevhen", "Zoya", "Mykhailo", "Diana",
		"Artem", "Olesya", "Vitaliy", "Lilia", "Tymofiy", "Valeria", "Kyrylo", "Veronika",
		"Hanna", "Denys", "Kalyna", "Svyatoslav", "Milana", "Yarema", "Nazarin", "Zlata",
		"Lukas", "Freya", "Dorian", "Theron"
	};
	
	private static final String[] AMBIENT_FARM_CHAT =
	{
		"Хто в паті на кач?",
		"Тут хороший спот, можна пофармити разом.",
		"Повільно йде експа на x0.1, але в паті веселіше!",
		"Шукаю паті або хіла на кач.",
		"Хто поруч — кидайте паті!"
	};
	
	private static final String[] AMBIENT_TRADE_SELL_CHAT =
	{
		"Продам соски, банки HP/MP і ресурси! Сідаю на торг.",
		"Свіжі банки та SoE на продажі — підходьте!",
		"WTS Mana Potions / Soulshots / Materials!"
	};
	
	private static final String[] AMBIENT_TRADE_BUY_CHAT =
	{
		"Куплю ресурси (Bone, Stem, Varnish, Iron Ore, Coal) і Festival Adena!",
		"Скуповую матеріали та дроп за адену — підходьте до лавки!",
		"WTB Animal Bone, Stem, Varnish, Iron Ore!"
	};
	
	/** Set by a script: sends a solo farming bot somewhere to farm, true when it took care of the bot this tick. */
	public static volatile Predicate<Player> SOLO_FARM_HOOK;
	
	private static final Location GIRAN_MARKET = new Location(82850, 148050, -3469);
	
	/** Player variable with the skill ids a bot uses while in a human-led party ("-" = none). Absent = default behaviour. */
	private static final String VAR_PARTY_SKILLS = "AIBOT_PARTY_SKILLS";
	/** Player variable with the party-member HP percent below which the bot heals. */
	private static final String VAR_PARTY_HEAL_PCT = "AIBOT_PARTY_HEAL_PCT";
	public static final int DEFAULT_PARTY_HEAL_PCT = 70;
	
	/** Soul Ore: bots whose skills burn it buy it at the Telegram shop price. */
	private static final int SOUL_ORE_ID = 1785;
	private static final int SOUL_ORE_PRICE = 250;
	private static final int SOUL_ORE_MIN = 20;
	private static final int SOUL_ORE_TARGET = 100;
	
	/** Account name reserved for on-demand temporary party bots. */
	private static final String TEMP_BOT_ACCOUNT_NAME = "aibots_tmp";
	private static final String[] TEMP_HEALER_PREFIXES =
	{
		"Bishop", "Cleric", "Healer", "Saint", "Mercy", "Grace"
	};
	private static final String[] TEMP_DPS_PREFIXES =
	{
		"Hunter", "Slayer", "Striker", "Blade", "Shadow", "Ranger", "Storm", "Fury"
	};
	private static final PlayerClass[] TEMP_DPS_T3 =
	{
		PlayerClass.SAGITTARIUS, PlayerClass.MOONLIGHT_SENTINEL, PlayerClass.GHOST_SENTINEL,
		PlayerClass.ADVENTURER, PlayerClass.WIND_RIDER, PlayerClass.GHOST_HUNTER,
		PlayerClass.DUELIST, PlayerClass.DREADNOUGHT, PlayerClass.TITAN, PlayerClass.GRAND_KHAVATARI,
		PlayerClass.ARCHMAGE, PlayerClass.SOULTAKER, PlayerClass.MYSTIC_MUSE, PlayerClass.STORM_SCREAMER
	};
	private static final PlayerClass[] TEMP_DPS_T2 =
	{
		PlayerClass.HAWKEYE, PlayerClass.SILVER_RANGER, PlayerClass.PHANTOM_RANGER,
		PlayerClass.TREASURE_HUNTER, PlayerClass.PLAINS_WALKER, PlayerClass.ABYSS_WALKER,
		PlayerClass.GLADIATOR, PlayerClass.WARLORD, PlayerClass.DESTROYER, PlayerClass.TYRANT,
		PlayerClass.SORCERER, PlayerClass.NECROMANCER, PlayerClass.SPELLSINGER, PlayerClass.SPELLHOWLER
	};
	private static final PlayerClass[] TEMP_DPS_T1 =
	{
		PlayerClass.ROGUE, PlayerClass.ELVEN_SCOUT, PlayerClass.ASSASSIN,
		PlayerClass.WARRIOR, PlayerClass.ORC_RAIDER, PlayerClass.ORC_MONK,
		PlayerClass.WIZARD, PlayerClass.ELVEN_WIZARD, PlayerClass.DARK_WIZARD
	};
	private static final PlayerClass[] TEMP_DPS_T0 =
	{
		PlayerClass.FIGHTER, PlayerClass.ELVEN_FIGHTER, PlayerClass.DARK_FIGHTER,
		PlayerClass.ORC_FIGHTER, PlayerClass.MAGE, PlayerClass.ELVEN_MAGE, PlayerClass.DARK_MAGE
	};
	
	private final Map<Integer, Player> _bots = new ConcurrentHashMap<>();
	private final Set<Integer> _traderBotIds = ConcurrentHashMap.newKeySet();
	private final Set<Integer> _tempBotIds = ConcurrentHashMap.newKeySet();
	private final Map<Integer, Long> _lastZoneMove = new ConcurrentHashMap<>();
	private final Map<Integer, Long> _lastChatTime = new ConcurrentHashMap<>();
	private final Map<Integer, Long> _lastStoreTime = new ConcurrentHashMap<>();
	private volatile long _lastGlobalChatTime = 0L;
	
	protected AiBotManager()
	{
	}
	
	/**
	 * Initializes, loads or creates all AI bots and starts their background behavior loops.
	 */
	public void init()
	{
		if (!AiBotsConfig.ENABLE_AI_BOTS)
		{
			return;
		}
		
		ensureAccountExists(AiBotsConfig.AI_BOT_ACCOUNT_NAME);
		ensureAccountExists(TEMP_BOT_ACCOUNT_NAME);
		purgeOrphanTempBots();
		
		final List<Integer> existingIds = loadBotCharIds(AiBotsConfig.AI_BOT_ACCOUNT_NAME);
		int count = 0;
		for (int charId : existingIds)
		{
			if (count >= AiBotsConfig.AI_BOT_COUNT)
			{
				break;
			}
			final Player bot = loadExistingBot(charId);
			if (bot != null)
			{
				_bots.put(bot.getObjectId(), bot);
				count++;
			}
		}
		
		while (count < AiBotsConfig.AI_BOT_COUNT)
		{
			final int classId = STARTER_CLASS_IDS[count % STARTER_CLASS_IDS.length];
			final Player bot = createNewBot(classId, count);
			if (bot == null)
			{
				break;
			}
			_bots.put(bot.getObjectId(), bot);
			count++;
		}
		
		// Designate up to AI_BOT_TRADER_COUNT lowest-level bots as traders so leveled farmers stay active.
		final List<Player> sortedForTraders = new ArrayList<>(_bots.values());
		sortedForTraders.sort(Comparator.comparingInt(Player::getLevel).thenComparingLong(Player::getExp).thenComparingInt(Player::getObjectId));
		int tradersAssigned = 0;
		for (Player bot : sortedForTraders)
		{
			if (tradersAssigned >= AiBotsConfig.AI_BOT_TRADER_COUNT)
			{
				break;
			}
			_traderBotIds.add(bot.getObjectId());
			tradersAssigned++;
		}
		
		for (Player bot : _bots.values())
		{
			PassiveBuffManager.getInstance().ensurePassiveBuffs(bot);
			if (_traderBotIds.contains(bot.getObjectId()))
			{
				openPrivateStore(bot);
			}
			else
			{
				configureAutoPlay(bot);
			}
		}
		
		ThreadPool.scheduleAtFixedRate(this::tickBots, 5000L, AiBotsConfig.AI_BOT_TICK_SECONDS * 1000L);
		if (AiBotsConfig.AI_BOT_CHAT_ENABLED)
		{
			final long intervalMs = AiBotsConfig.AI_BOT_CHAT_INTERVAL_SECONDS * 1000L;
			ThreadPool.scheduleAtFixedRate(this::ambientChat, 30000L, intervalMs);
		}
		
		LOGGER.info("AiBotManager: Active " + _bots.size() + " autonomous Level-1+ AI bots (" + _traderBotIds.size() + " traders).");
	}
	
	/**
	 * Saves all active AI bots cleanly on server shutdown.
	 */
	public void storeAllBots()
	{
		for (Integer tempId : new ArrayList<>(_tempBotIds))
		{
			final Player tempBot = _bots.get(tempId);
			if (tempBot != null)
			{
				dismissTemporaryBot(tempBot);
			}
			else
			{
				_tempBotIds.remove(tempId);
				GameClient.deleteCharByObjId(tempId);
			}
		}
		
		if (_bots.isEmpty())
		{
			return;
		}
		
		for (Player bot : _bots.values())
		{
			try
			{
				AutoPlayTaskManager.getInstance().stopAutoPlay(bot);
				AutoUseTaskManager.getInstance().stopAutoUseTask(bot);
				bot.storeMe();
			}
			catch (Exception e)
			{
				LOGGER.log(Level.WARNING, "AiBotManager: Failed storing bot " + bot.getName(), e);
			}
		}
		LOGGER.info("AiBotManager: Stored " + _bots.size() + " AI bots.");
	}
	
	public boolean isBot(Player player)
	{
		return (player != null) && _bots.containsKey(player.getObjectId());
	}
	
	public boolean isTempBot(Player player)
	{
		return (player != null) && _tempBotIds.contains(player.getObjectId());
	}
	
	/**
	 * Removes any leftover temporary bot rows from previous runs.
	 */
	private void purgeOrphanTempBots()
	{
		final List<Integer> orphans = loadBotCharIds(TEMP_BOT_ACCOUNT_NAME);
		if (orphans.isEmpty())
		{
			return;
		}
		for (int cid : orphans)
		{
			GameClient.deleteCharByObjId(cid);
		}
		LOGGER.info("AiBotManager: Purged " + orphans.size() + " orphan temporary bot records.");
	}
	
	/**
	 * Generates, spawns, equips, and adds an on-demand temporary healer or DD bot matching the leader's level.
	 */
	public Player spawnTemporaryBot(Player leader, boolean healer, PartyDistributionType lootType)
	{
		if ((leader == null) || !leader.isOnline() || leader.isInOlympiadMode())
		{
			return null;
		}
		Party party = leader.getParty();
		if ((party != null) && (!party.isLeader(leader) || (party.getMemberCount() >= 9)))
		{
			return null;
		}
		
		final int targetLevel = Math.max(1, Math.min(ExperienceData.getInstance().getMaxLevel(), leader.getLevel()));
		final PlayerClass chosen = pickTemporaryBotClass(targetLevel, healer);
		final PlayerClass starter = chosen.getRootClass();
		final PlayerTemplate template = PlayerTemplateData.getInstance().getTemplate(starter.getId());
		if (template == null)
		{
			return null;
		}
		
		final String name = pickUniqueTempBotName(healer);
		final boolean female = Rnd.nextBoolean();
		final PlayerAppearance app = new PlayerAppearance((byte) Rnd.get(3), (byte) Rnd.get(4), (byte) Rnd.get(female ? 7 : 5), female);
		final Player bot = Player.create(template, TEMP_BOT_ACCOUNT_NAME, name, app);
		if (bot == null)
		{
			return null;
		}
		
		_tempBotIds.add(bot.getObjectId());
		_bots.put(bot.getObjectId(), bot);
		
		try
		{
			final long pXp = bot.getExp();
			final long tXp = ExperienceData.getInstance().getExpForLevel(targetLevel);
			if (tXp > pXp)
			{
				bot.addExpAndSp(tXp - pXp, 0);
			}
			if (chosen != starter)
			{
				bot.setPlayerClass(chosen.getId());
				bot.setBaseClass(chosen.getId());
			}
			bot.giveAvailableSkills(PlayerConfig.AUTO_LEARN_FS_SKILLS, true, PlayerConfig.AUTO_LEARN_SKILLS_WITHOUT_ITEMS);
			if (healer && !hasAnyHealSkill(bot))
			{
				final Skill heal = SkillData.getInstance().getSkill(1011, 1);
				if (heal != null)
				{
					bot.addSkill(heal, false);
				}
			}
			PassiveBuffManager.getInstance().ensurePassiveBuffs(bot);
			
			final int sx = leader.getX() + Rnd.get(-40, 40);
			final int sy = leader.getY() + Rnd.get(-40, 40);
			final int sz = leader.getZ();
			bot.setInstanceId(leader.getInstanceId());
			bot.setXYZInvisible(sx, sy, sz);
			bot.setOnlineStatus(true, false);
			bot.spawnMe(sx, sy, sz);
			bot.setOfflinePlay(true);
			bot.setOnlineStatus(true, true);
			bot.setRunning();
			
			maintainSuppliesAndGear(bot);
			bot.setCurrentHpMp(bot.getMaxHp(), bot.getMaxMp());
			bot.setCurrentCp(bot.getMaxCp());
			
			party = leader.getParty();
			if (party == null)
			{
				party = new Party(leader, (lootType != null) ? lootType : PartyDistributionType.RANDOM);
				leader.setParty(party);
			}
			bot.joinParty(party);
			if (bot.getParty() != party)
			{
				dismissTemporaryBot(bot);
				return null;
			}
			
			configureAutoPlay(bot);
			bot.broadcastUserInfo();
			LOGGER.info("AiBotManager: Spawned temporary " + (healer ? "healer" : "DD") + " bot " + bot.getName() + " (" + bot.getPlayerClass() + " Lv." + bot.getLevel() + ") for " + leader.getName());
			return bot;
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiBotManager: Failed spawning temporary bot for " + leader.getName(), e);
			dismissTemporaryBot(bot);
			return null;
		}
	}
	
	/**
	 * Immediately despawns and deletes a temporary bot from the game and database.
	 */
	public void dismissTemporaryBot(Player bot)
	{
		if (bot == null)
		{
			return;
		}
		final int cid = bot.getObjectId();
		if (!_tempBotIds.remove(cid))
		{
			return;
		}
		_bots.remove(cid);
		_lastZoneMove.remove(cid);
		_lastChatTime.remove(cid);
		_lastStoreTime.remove(cid);
		try
		{
			AutoPlayTaskManager.getInstance().stopAutoPlay(bot);
			AutoUseTaskManager.getInstance().stopAutoUseTask(bot);
			AutoPotionTaskManager.getInstance().remove(bot);
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiBotManager: Failed stopping tasks for temp bot " + bot.getName(), e);
		}
		try
		{
			final Party party = bot.getParty();
			if (party != null)
			{
				party.removePartyMember(bot, PartyMessageType.NONE);
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiBotManager: Failed removing temp bot from party " + bot.getName(), e);
		}
		try
		{
			bot.deleteMe();
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiBotManager: Failed despawning temp bot " + bot.getName(), e);
		}
		try
		{
			GameClient.deleteCharByObjId(cid);
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiBotManager: Failed deleting temp bot DB row charId=" + cid, e);
		}
		LOGGER.info("AiBotManager: Dismissed and removed temporary bot " + bot.getName() + " (charId=" + cid + ").");
	}
	
	private static PlayerClass pickTemporaryBotClass(int level, boolean healer)
	{
		if (healer)
		{
			if (level >= 76)
			{
				return PlayerClass.CARDINAL;
			}
			if (level >= 40)
			{
				return PlayerClass.BISHOP;
			}
			if (level >= 20)
			{
				return PlayerClass.CLERIC;
			}
			return PlayerClass.MAGE;
		}
		final PlayerClass[] pool = (level >= 76) ? TEMP_DPS_T3 : (level >= 40) ? TEMP_DPS_T2 : (level >= 20) ? TEMP_DPS_T1 : TEMP_DPS_T0;
		return pool[Rnd.get(pool.length)];
	}
	
	private static boolean hasAnyHealSkill(Player bot)
	{
		for (Skill skill : bot.getAllSkills())
		{
			if ((skill != null) && skill.isActive() && !skill.isToggle() && skill.hasEffectType(EffectType.HEAL))
			{
				return true;
			}
		}
		return false;
	}
	
	private String pickUniqueTempBotName(boolean healer)
	{
		final String[] prefixes = healer ? TEMP_HEALER_PREFIXES : TEMP_DPS_PREFIXES;
		for (int i = 0; i < 64; i++)
		{
			final String prefix = prefixes[Rnd.get(prefixes.length)];
			final String candidate = prefix + Rnd.get(10, 9999);
			if ((candidate.length() <= 16) && !CharInfoTable.getInstance().doesCharNameExist(candidate) && (World.getPlayer(candidate) == null))
			{
				return candidate;
			}
		}
		return (healer ? "Heal" : "Dps") + Rnd.get(100000, 999999);
	}
	
	public Collection<Player> getBots()
	{
		return _bots.values();
	}
	
	private void ensureAccountExists(String accountName)
	{
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement("INSERT IGNORE INTO accounts (login, password, lastactive, accessLevel) VALUES (?, '', 0, 0)"))
		{
			ps.setString(1, accountName);
			ps.executeUpdate();
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiBotManager: Could not ensure account " + accountName, e);
		}
	}
	
	private List<Integer> loadBotCharIds(String accountName)
	{
		final List<Integer> ids = new ArrayList<>();
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement("SELECT charId FROM characters WHERE account_name=? ORDER BY charId ASC"))
		{
			ps.setString(1, accountName);
			try (ResultSet rs = ps.executeQuery())
			{
				while (rs.next())
				{
					ids.add(rs.getInt("charId"));
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiBotManager: Failed loading bot charIds.", e);
		}
		return ids;
	}
	
	private Player loadExistingBot(int charId)
	{
		try
		{
			final Player bot = Player.load(charId);
			if (bot == null)
			{
				return null;
			}
			bot.setOnlineStatus(true, false);
			bot.spawnMe(bot.getX(), bot.getY(), bot.getZ());
			bot.setOfflinePlay(true);
			bot.setOnlineStatus(true, true);
			bot.restoreEffects();
			bot.setRunning();
			if (PlayerConfig.AUTO_LEARN_SKILLS)
			{
				bot.giveAvailableSkills(PlayerConfig.AUTO_LEARN_FS_SKILLS, true, PlayerConfig.AUTO_LEARN_SKILLS_WITHOUT_ITEMS);
			}
			return bot;
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AiBotManager: Failed loading bot charId=" + charId, e);
			return null;
		}
	}
	
	private Player createNewBot(int classId, int index)
	{
		final PlayerTemplate template = PlayerTemplateData.getInstance().getTemplate(classId);
		if (template == null)
		{
			return null;
		}
		
		final String name = pickUniqueBotName(index);
		final boolean female = Rnd.nextBoolean();
		final PlayerAppearance app = new PlayerAppearance((byte) Rnd.get(3), (byte) Rnd.get(4), (byte) Rnd.get(female ? 7 : 5), female);
		final Player bot = Player.create(template, AiBotsConfig.AI_BOT_ACCOUNT_NAME, name, app);
		if (bot == null)
		{
			return null;
		}
		
		bot.setCurrentHp(bot.getMaxHp());
		bot.setCurrentMp(bot.getMaxMp());
		
		final Location startLoc = template.getCreationPoint();
		bot.setXYZInvisible(startLoc.getX(), startLoc.getY(), startLoc.getZ());
		
		final Collection<InitialEquipment> classEquipment = InitialEquipmentData.getInstance().getClassEquipment(bot.getPlayerClass());
		if (classEquipment != null)
		{
			for (InitialEquipment eq : classEquipment)
			{
				final Item item = bot.getInventory().addItem(ItemProcessType.REWARD, eq.getId(), eq.getCount(), bot, null);
				if ((item != null) && item.isEquipable() && eq.isEquipped())
				{
					bot.getInventory().equipItem(item);
				}
			}
		}
		
		for (SkillLearn sl : SkillTreeData.getInstance().getAvailableSkills(bot, bot.getPlayerClass(), false, true))
		{
			final Skill sk = SkillData.getInstance().getSkill(sl.getSkillId(), sl.getSkillLevel());
			if (sk != null)
			{
				bot.addSkill(sk, true);
			}
		}
		
		bot.storeMe();
		bot.setOnlineStatus(true, false);
		bot.spawnMe(startLoc.getX(), startLoc.getY(), startLoc.getZ());
		bot.setOfflinePlay(true);
		bot.setOnlineStatus(true, true);
		bot.setRunning();
		return bot;
	}
	
	private String pickUniqueBotName(int index)
	{
		final String base = BOT_NAMES[index % BOT_NAMES.length];
		if (!CharInfoTable.getInstance().doesCharNameExist(base))
		{
			return base;
		}
		for (int i = 1; i < 1000; i++)
		{
			final String candidate = base + i;
			if (!CharInfoTable.getInstance().doesCharNameExist(candidate))
			{
				return candidate;
			}
		}
		return "Bot" + Rnd.get(10000, 99999);
	}
	
	private void configureAutoPlay(Player bot)
	{
		bot.getAutoPlaySettings().setNextTargetMode(1); // Monsters
		bot.getAutoPlaySettings().setPickup(true);
		bot.getAutoPlaySettings().setRespectfulHunting(true);
		bot.getAutoPlaySettings().setShortRange(false);
		
		syncCombatSkills(bot);
		
		if (!bot.isMageClass() || bot.getAutoUseSettings().getAutoSkills().isEmpty())
		{
			if (!bot.getAutoUseSettings().getAutoActions().contains(2))
			{
				bot.getAutoUseSettings().getAutoActions().add(2);
			}
		}
		else
		{
			bot.getAutoUseSettings().getAutoActions().remove(Integer.valueOf(2));
		}
		
		AutoPlayTaskManager.getInstance().startAutoPlay(bot);
		AutoUseTaskManager.getInstance().startAutoUseTask(bot);
		if (AutoPotionsConfig.AUTO_POTIONS_ENABLED)
		{
			AutoPotionTaskManager.getInstance().add(bot);
		}
	}
	
	private void syncCombatSkills(Player bot)
	{
		final List<Integer> autoSkills = bot.getAutoUseSettings().getAutoSkills();
		final Collection<Integer> autoBuffs = bot.getAutoUseSettings().getAutoBuffs();
		final Set<Integer> custom = isInHumanParty(bot) ? getCustomPartySkills(bot) : null;
		boolean changed = false;
		
		if (custom == null)
		{
			// Default behaviour: every single-target damage skill, no auto buffs.
			if (!autoBuffs.isEmpty())
			{
				autoBuffs.clear();
			}
			for (Integer id : autoSkills)
			{
				final Skill known = bot.getKnownSkill(id);
				if ((known == null) || !isDefaultCombatSkill(known))
				{
					autoSkills.remove(id);
					changed = true;
				}
			}
			for (Skill skill : bot.getAllSkills())
			{
				if (isDefaultCombatSkill(skill) && !autoSkills.contains(skill.getId()))
				{
					autoSkills.add(skill.getId());
					changed = true;
				}
			}
		}
		else
		{
			// Party owner picked the skills: offensive ones go to the attack rotation, the rest are kept up as buffs.
			for (Integer id : autoSkills)
			{
				final Skill known = bot.getKnownSkill(id);
				if ((known == null) || !custom.contains(id) || !isOffensiveSkill(known))
				{
					autoSkills.remove(id);
					changed = true;
				}
			}
			autoBuffs.removeIf(id ->
			{
				final Skill known = bot.getKnownSkill(id);
				return (known == null) || !custom.contains(id) || isOffensiveSkill(known);
			});
			for (int id : custom)
			{
				final Skill skill = bot.getKnownSkill(id);
				if ((skill == null) || !isConfigurableSkill(skill) || isHealSkill(skill))
				{
					continue;
				}
				if (isOffensiveSkill(skill))
				{
					if (!autoSkills.contains(id))
					{
						autoSkills.add(id);
						changed = true;
					}
				}
				else
				{
					autoBuffs.add(id);
				}
			}
		}
		
		if (changed)
		{
			bot.getAutoUseSettings().resetSkillOrder();
		}
	}
	
	private static boolean isDefaultCombatSkill(Skill skill)
	{
		return skill.isActive() && !skill.isToggle() && !skill.isAOE() && !skill.isSuicideAttack() && skill.isDamage();
	}
	
	private static boolean isOffensiveSkill(Skill skill)
	{
		return skill.isDamage() || skill.isDebuff() || skill.hasNegativeEffect();
	}
	
	private static boolean isHealSkill(Skill skill)
	{
		return skill.hasEffectType(EffectType.HEAL) && !isOffensiveSkill(skill);
	}
	
	/**
	 * @param skill a skill the bot knows
	 * @return {@code true} if the skill can be switched on or off in the party skill settings
	 */
	public static boolean isConfigurableSkill(Skill skill)
	{
		return skill.isActive() && !skill.isToggle() && !skill.isSuicideAttack();
	}
	
	/**
	 * @param skill a configurable skill
	 * @return "ATK", "HEAL" or "BUFF", which tells how the bot will use the skill
	 */
	public static String getSkillRole(Skill skill)
	{
		if (isOffensiveSkill(skill))
		{
			return "ATK";
		}
		return isHealSkill(skill) ? "HEAL" : "BUFF";
	}
	
	public boolean isInHumanParty(Player bot)
	{
		final Party party = bot.getParty();
		return (party != null) && (party.getLeader() != null) && !isBot(party.getLeader());
	}
	
	/**
	 * @param bot the bot
	 * @return the skill ids chosen for party play, or {@code null} when the bot uses its default skills
	 */
	public Set<Integer> getCustomPartySkills(Player bot)
	{
		final String value = bot.getVariables().getString(VAR_PARTY_SKILLS, null);
		if (value == null)
		{
			return null;
		}
		final Set<Integer> ids = new LinkedHashSet<>();
		for (String part : value.split(","))
		{
			try
			{
				ids.add(Integer.parseInt(part.trim()));
			}
			catch (NumberFormatException ignored)
			{
				// "-" marks an empty selection.
			}
		}
		return ids;
	}
	
	private void storeCustomPartySkills(Player bot, Set<Integer> ids)
	{
		final StringBuilder sb = new StringBuilder();
		for (int id : ids)
		{
			if (sb.length() > 0)
			{
				sb.append(',');
			}
			sb.append(id);
		}
		bot.getVariables().set(VAR_PARTY_SKILLS, sb.length() == 0 ? "-" : sb.toString());
		bot.getVariables().storeMe();
	}
	
	/**
	 * @return the skills the party settings window lists, sorted by name
	 */
	public List<Skill> getConfigurableSkills(Player bot)
	{
		final List<Skill> skills = new ArrayList<>();
		for (Skill skill : bot.getAllSkills())
		{
			if (isConfigurableSkill(skill))
			{
				skills.add(skill);
			}
		}
		skills.sort(Comparator.comparing(Skill::getName));
		return skills;
	}
	
	public boolean isPartySkillEnabled(Player bot, Skill skill)
	{
		final Set<Integer> custom = getCustomPartySkills(bot);
		if (custom == null)
		{
			return isDefaultCombatSkill(skill) || isHealSkill(skill);
		}
		return custom.contains(skill.getId());
	}
	
	/**
	 * Switches one skill on or off for party play. The first change copies the default selection.
	 */
	public void togglePartySkill(Player bot, int skillId)
	{
		final Skill skill = bot.getKnownSkill(skillId);
		if ((skill == null) || !isConfigurableSkill(skill))
		{
			return;
		}
		Set<Integer> custom = getCustomPartySkills(bot);
		if (custom == null)
		{
			custom = new LinkedHashSet<>();
			for (Skill s : getConfigurableSkills(bot))
			{
				if (isDefaultCombatSkill(s) || isHealSkill(s))
				{
					custom.add(s.getId());
				}
			}
		}
		if (!custom.remove(skillId))
		{
			custom.add(skillId);
		}
		storeCustomPartySkills(bot, custom);
		applyPartySkills(bot);
	}
	
	public void setAllPartySkills(Player bot, boolean enabled)
	{
		final Set<Integer> custom = new LinkedHashSet<>();
		if (enabled)
		{
			for (Skill s : getConfigurableSkills(bot))
			{
				custom.add(s.getId());
			}
		}
		storeCustomPartySkills(bot, custom);
		applyPartySkills(bot);
	}
	
	public void resetPartySkills(Player bot)
	{
		bot.getVariables().remove(VAR_PARTY_SKILLS);
		bot.getVariables().remove(VAR_PARTY_HEAL_PCT);
		bot.getVariables().storeMe();
		applyPartySkills(bot);
	}
	
	private void applyPartySkills(Player bot)
	{
		syncCombatSkills(bot);
		if (isInHumanParty(bot))
		{
			configureAutoPlay(bot);
		}
	}
	
	public int getPartyHealPercent(Player bot)
	{
		return bot.getVariables().getInt(VAR_PARTY_HEAL_PCT, DEFAULT_PARTY_HEAL_PCT);
	}
	
	public void setPartyHealPercent(Player bot, int percent)
	{
		bot.getVariables().set(VAR_PARTY_HEAL_PCT, Math.max(10, Math.min(95, percent)));
		bot.getVariables().storeMe();
	}
	
	private void tickBots()
	{
		for (Player bot : _bots.values())
		{
			try
			{
				tickSingleBot(bot);
			}
			catch (Exception e)
			{
				LOGGER.log(Level.WARNING, "AiBotManager: Error ticking bot " + bot.getName(), e);
			}
		}
	}
	
	private void tickSingleBot(Player bot)
	{
		final boolean isTemp = _tempBotIds.contains(bot.getObjectId());
		if (isTemp)
		{
			final Party p = bot.getParty();
			if (!bot.isOnline() || (p == null) || (p.getLeader() == null) || !p.getLeader().isOnline() || isBot(p.getLeader()))
			{
				dismissTemporaryBot(bot);
				return;
			}
		}
		
		if (!bot.isOnline())
		{
			return;
		}
		
		if (bot.isTeleporting())
		{
			bot.onTeleported();
		}
		
		if (bot.isDead())
		{
			bot.doRevive();
			bot.setCurrentHpMp(bot.getMaxHp(), bot.getMaxMp());
			bot.setCurrentCp(bot.getMaxCp());
			bot.setTarget(null);
			_lastZoneMove.remove(bot.getObjectId());
			return;
		}
		
		checkClassProgression(bot);
		maintainSuppliesAndGear(bot);
		
		if (!isTemp)
		{
			final long nowMs = System.currentTimeMillis();
			final Long lastStore = _lastStoreTime.get(bot.getObjectId());
			if (lastStore == null)
			{
				_lastStoreTime.put(bot.getObjectId(), nowMs - Rnd.get(60000));
			}
			else if ((nowMs - lastStore) >= 120000L)
			{
				_lastStoreTime.put(bot.getObjectId(), nowMs);
				try
				{
					bot.storeMe();
				}
				catch (Exception e)
				{
					LOGGER.log(Level.WARNING, "AiBotManager: Failed storing bot " + bot.getName(), e);
				}
			}
		}
		
		// Human-led party takes precedence over solo farming or store mode.
		final Party party = bot.getParty();
		if ((party != null) && !isBot(party.getLeader()))
		{
			if (bot.isInStoreMode())
			{
				stopStore(bot);
			}
			configureAutoPlay(bot);
			handlePartyHealer(bot, party);
			
			final Player leader = party.getLeader();
			if ((leader != null) && !bot.isInCombat() && !leader.isInOlympiadMode() && (leader.getInstanceId() == bot.getInstanceId()) && (bot.calculateDistance3D(leader) > 2500))
			{
				bot.teleToLocation(leader, true);
			}
			return;
		}
		
		// Trader bots keep shops open in towns.
		if (_traderBotIds.contains(bot.getObjectId()))
		{
			if (bot.getPrivateStoreType() == PrivateStoreType.NONE)
			{
				openPrivateStore(bot);
			}
			else if (isStoreEmpty(bot))
			{
				stopStore(bot);
				openPrivateStore(bot);
			}
			return;
		}
		
		// A script (FarmInstance) may take solo farming bots into farm rooms instead of the open world.
		final Predicate<Player> soloFarm = SOLO_FARM_HOOK;
		if (soloFarm != null)
		{
			try
			{
				if (soloFarm.test(bot))
				{
					configureAutoPlay(bot);
					return;
				}
			}
			catch (Exception e)
			{
				LOGGER.log(Level.WARNING, "AiBotManager: Solo farm hook failed for " + bot.getName(), e);
			}
		}
		
		// Farming bots travel to level-appropriate hunting zones and auto-farm.
		final Location zone = getHuntingZone(bot);
		final long now = System.currentTimeMillis();
		final long lastMove = _lastZoneMove.getOrDefault(bot.getObjectId(), 0L);
		final double distToZone = bot.calculateDistance2D(zone);
		if ((bot.isInsideZone(ZoneId.PEACE) || (distToZone > 8000) || ((distToZone > 2200) && (bot.getTarget() == null))) && !bot.isInCombat() && ((now - lastMove) >= 60000L))
		{
			bot.teleToLocation(zone, true);
			_lastZoneMove.put(bot.getObjectId(), now);
		}
		configureAutoPlay(bot);
	}
	
	private void checkClassProgression(Player bot)
	{
		final int lvl = bot.getLevel();
		final int tier = bot.getPlayerClass().level();
		if (((lvl >= 20) && (tier == 0)) || ((lvl >= 40) && (tier == 1)) || ((lvl >= 76) && (tier == 2)))
		{
			final Set<PlayerClass> next = bot.getPlayerClass().getNextClasses();
			if ((next == null) || next.isEmpty())
			{
				return;
			}
			final List<PlayerClass> choices = new ArrayList<>(next);
			PlayerClass chosen = choices.get(Rnd.get(choices.size()));
			if (bot.getPlayerClass() == PlayerClass.CLERIC)
			{
				chosen = PlayerClass.BISHOP;
			}
			else if (bot.getPlayerClass() == PlayerClass.ORC_MAGE)
			{
				chosen = PlayerClass.CLERIC;
			}
			else if (bot.getPlayerClass() == PlayerClass.ORC_SHAMAN)
			{
				chosen = PlayerClass.BISHOP;
			}
			else if ((bot.getPlayerClass() == PlayerClass.OVERLORD) || (bot.getPlayerClass() == PlayerClass.WARCRYER))
			{
				chosen = PlayerClass.CARDINAL;
			}
			bot.setPlayerClass(chosen.getId());
			bot.setBaseClass(chosen.getId());
			if (PlayerConfig.AUTO_LEARN_SKILLS)
			{
				bot.giveAvailableSkills(PlayerConfig.AUTO_LEARN_FS_SKILLS, true, PlayerConfig.AUTO_LEARN_SKILLS_WITHOUT_ITEMS);
			}
			syncCombatSkills(bot);
			bot.broadcastUserInfo();
			if (!isTempBot(bot))
			{
				bot.store(false);
			}
		}
	}
	
	private void buySoulOre(Player bot)
	{
		boolean needs = false;
		for (Skill skill : bot.getAllSkills())
		{
			if (skill.getItemConsumeId() == SOUL_ORE_ID)
			{
				needs = true;
				break;
			}
		}
		if (!needs)
		{
			return;
		}
		final long have = bot.getInventory().getInventoryItemCount(SOUL_ORE_ID, -1);
		if (have >= SOUL_ORE_MIN)
		{
			return;
		}
		if (isTempBot(bot))
		{
			bot.getInventory().addItem(ItemProcessType.REWARD, SOUL_ORE_ID, (int) (SOUL_ORE_TARGET - have), bot, null);
			return;
		}
		final int qty = (int) Math.min(SOUL_ORE_TARGET - have, bot.getAdena() / SOUL_ORE_PRICE);
		if ((qty > 0) && bot.reduceAdena(ItemProcessType.BUY, qty * SOUL_ORE_PRICE, bot, false))
		{
			bot.getInventory().addItem(ItemProcessType.BUY, SOUL_ORE_ID, qty, bot, null);
		}
	}
	
	private enum BotWeaponStyle
	{
		MAGE,
		BOW,
		DAGGER,
		DUAL,
		FIST,
		POLEARM,
		TWOHAND_SWORD,
		BLUNT,
		SWORD
	}
	
	private static BotWeaponStyle resolveWeaponStyle(Player bot)
	{
		if (bot.isMageClass())
		{
			return BotWeaponStyle.MAGE;
		}
		switch (bot.getPlayerClass())
		{
			case HAWKEYE:
			case SAGITTARIUS:
			case SILVER_RANGER:
			case MOONLIGHT_SENTINEL:
			case PHANTOM_RANGER:
			case GHOST_SENTINEL:
			{
				return BotWeaponStyle.BOW;
			}
			case TREASURE_HUNTER:
			case ADVENTURER:
			case PLAINS_WALKER:
			case WIND_RIDER:
			case ABYSS_WALKER:
			case GHOST_HUNTER:
			{
				return BotWeaponStyle.DAGGER;
			}
			case ROGUE:
			case ELVEN_SCOUT:
			case ASSASSIN:
			{
				return ((bot.getObjectId() & 1) == 0) ? BotWeaponStyle.BOW : BotWeaponStyle.DAGGER;
			}
			case GLADIATOR:
			case DUELIST:
			case BLADEDANCER:
			case SPECTRAL_DANCER:
			{
				return BotWeaponStyle.DUAL;
			}
			case ORC_FIGHTER:
			case ORC_MONK:
			case TYRANT:
			case GRAND_KHAVATARI:
			{
				return BotWeaponStyle.FIST;
			}
			case WARRIOR:
			case WARLORD:
			case DREADNOUGHT:
			{
				return BotWeaponStyle.POLEARM;
			}
			case ORC_RAIDER:
			case DESTROYER:
			case TITAN:
			{
				return BotWeaponStyle.TWOHAND_SWORD;
			}
			case DWARVEN_FIGHTER:
			case SCAVENGER:
			case BOUNTY_HUNTER:
			case FORTUNE_SEEKER:
			case ARTISAN:
			case WARSMITH:
			case MAESTRO:
			{
				return BotWeaponStyle.BLUNT;
			}
			default:
			{
				return BotWeaponStyle.SWORD;
			}
		}
	}
	
	private static boolean usesShield(PlayerClass playerClass)
	{
		switch (playerClass)
		{
			case KNIGHT:
			case PALADIN:
			case PHOENIX_KNIGHT:
			case DARK_AVENGER:
			case HELL_KNIGHT:
			case ELVEN_KNIGHT:
			case TEMPLE_KNIGHT:
			case EVA_TEMPLAR:
			case SWORDSINGER:
			case SWORD_MUSE:
			case PALUS_KNIGHT:
			case SHILLIEN_KNIGHT:
			case SHILLIEN_TEMPLAR:
			case SCAVENGER:
			case BOUNTY_HUNTER:
			case FORTUNE_SEEKER:
			case ARTISAN:
			case WARSMITH:
			case MAESTRO:
			{
				return true;
			}
			default:
			{
				return false;
			}
		}
	}
	
	private static int pickWeaponId(BotWeaponStyle style, int lvl)
	{
		if (lvl >= 76)
		{
			switch (style)
			{
				case MAGE: return 6579;
				case BOW: return 7575;
				case DAGGER: return 6367;
				case DUAL: return 6580;
				case FIST: return 6371;
				case POLEARM: return 6370;
				case TWOHAND_SWORD: return 6372;
				case BLUNT: return 6365;
				default: return 6364;
			}
		}
		if (lvl >= 61)
		{
			switch (style)
			{
				case MAGE: return 213;
				case BOW: return 289;
				case DAGGER: return 236;
				case DUAL: return 5706;
				case FIST: return 270;
				case POLEARM: return 305;
				case TWOHAND_SWORD: return 81;
				case BLUNT: return 164;
				default: return 2500;
			}
		}
		if (lvl >= 52)
		{
			switch (style)
			{
				case MAGE: return 210;
				case BOW: return 287;
				case DAGGER: return 234;
				case DUAL: return 2626;
				case FIST: return 268;
				case POLEARM: return 97;
				case TWOHAND_SWORD: return 7883;
				case BLUNT: return 171;
				default: return 79;
			}
		}
		if (lvl >= 40)
		{
			switch (style)
			{
				case MAGE: return 84;
				case BOW: return 286;
				case DAGGER: return 228;
				case DUAL: return 2599;
				case FIST: return 266;
				case POLEARM: return 299;
				case TWOHAND_SWORD: return 5286;
				case BLUNT: return 2503;
				default: return 135;
			}
		}
		if (lvl >= 20)
		{
			switch (style)
			{
				case MAGE: return 188;
				case BOW: return 279;
				case DAGGER: return 225;
				case DUAL: return 2548;
				case FIST: return 262;
				case POLEARM: return 297;
				case TWOHAND_SWORD: return 70;
				case BLUNT: return 159;
				default: return 2499;
			}
		}
		if (lvl >= 15)
		{
			switch (style)
			{
				case MAGE: return 177;
				case BOW: return 273;
				case DAGGER: return 219;
				case FIST: return 257;
				case BLUNT: return 87;
				default: return 68;
			}
		}
		if (lvl >= 10)
		{
			switch (style)
			{
				case MAGE: return 176;
				case FIST: return 256;
				case BLUNT: return 87;
				default: return 2;
			}
		}
		if (lvl >= 6)
		{
			switch (style)
			{
				case MAGE: return 9;
				case FIST: return 255;
				case BLUNT: return 4;
				default: return 66;
			}
		}
		switch (style)
		{
			case MAGE: return 8;
			case FIST: return 253;
			case BLUNT: return 4;
			default: return 0;
		}
	}
	
	private static int pickShieldId(Player bot, int lvl)
	{
		if (!usesShield(bot.getPlayerClass()) || (lvl < 20))
		{
			return 0;
		}
		if (lvl >= 76) return 6377;
		if (lvl >= 61) return 2498;
		if (lvl >= 52) return 633;
		if (lvl >= 40) return 2497;
		return 628;
	}
	
	private void maintainSuppliesAndGear(Player bot)
	{
		if (bot.getInventory().getInventoryItemCount(1539, -1) < 10)
		{
			bot.getInventory().addItem(ItemProcessType.REWARD, 1539, 25, bot, null);
		}
		if (bot.getInventory().getInventoryItemCount(728, -1) < 10)
		{
			bot.getInventory().addItem(ItemProcessType.REWARD, 728, 25, bot, null);
		}
		
		buySoulOre(bot);
		syncCombatSkills(bot);
		
		final int lvl = bot.getLevel();
		if (lvl >= 3)
		{
			final boolean mage = bot.isMageClass();
			final BotWeaponStyle style = resolveWeaponStyle(bot);
			final int weaponId = pickWeaponId(style, lvl);
			final int shieldId = pickShieldId(bot, lvl);
			final int[] armorIds;
			final int neckId;
			final int earringId;
			final int ringId;
			
			if (lvl >= 76)
			{
				armorIds = mage ? new int[] { 6383, 6386, 6384, 6385 } : new int[] { 6373, 6374, 6378, 6375, 6376 };
				neckId = 920;
				earringId = 858;
				ringId = 889;
			}
			else if (lvl >= 61)
			{
				armorIds = mage ? new int[] { 2407, 512, 5767, 5779 } : new int[] { 2382, 547, 5768, 5780 };
				neckId = 924;
				earringId = 862;
				ringId = 893;
			}
			else if (lvl >= 52)
			{
				armorIds = mage ? new int[] { 2406, 2415, 5716, 5732 } : new int[] { 358, 2380, 2416, 5718, 5734 };
				neckId = 926;
				earringId = 864;
				ringId = 895;
			}
			else if (lvl >= 40)
			{
				armorIds = mage ? new int[] { 439, 471, 1149, 2454, 2430 } : new int[] { 356, 2414, 2462, 2438 };
				neckId = 915;
				earringId = 855;
				ringId = 883;
			}
			else if (lvl >= 20)
			{
				armorIds = mage ? new int[] { 2396, 2401, 47, 2450, 2426 } : new int[] { 352, 2378, 2411, 2449, 2425 };
				neckId = 913;
				earringId = 850;
				ringId = 881;
			}
			else if (lvl >= 15)
			{
				armorIds = mage ? new int[] { 1101, 1104, 1148, 51, 39 } : new int[] { 26, 34, 1148, 51, 39 };
				neckId = 909;
				earringId = 846;
				ringId = 878;
			}
			else if (lvl >= 10)
			{
				armorIds = mage ? new int[] { 1101, 1104, 1148, 51, 38 } : new int[] { 25, 32, 1148, 51, 38 };
				neckId = 909;
				earringId = 845;
				ringId = 878;
			}
			else if (lvl >= 6)
			{
				armorIds = mage ? new int[] { 429, 464, 44, 50, 37 } : new int[] { 23, 2386, 44, 50, 37 };
				neckId = 906;
				earringId = 113;
				ringId = 876;
			}
			else
			{
				armorIds = mage ? new int[] { 1100, 1103, 43, 1119, 1122 } : new int[] { 22, 29, 43, 1119, 1122 };
				neckId = 1506;
				earringId = 112;
				ringId = 875;
			}
			
			ensureEquip(bot, weaponId, shieldId, armorIds, neckId, earringId, ringId);
			maintainArrows(bot);
			maintainAutoShots(bot);
		}
	}
	
	private void maintainArrows(Player bot)
	{
		final Item weapon = bot.getActiveWeaponInstance();
		if ((weapon == null) || (weapon.getItemType() != WeaponType.BOW))
		{
			return;
		}
		final int arrowId;
		switch (weapon.getTemplate().getCrystalType())
		{
			case D: arrowId = 1341; break;
			case C: arrowId = 1342; break;
			case B: arrowId = 1343; break;
			case A: arrowId = 1344; break;
			case S: arrowId = 1345; break;
			default: arrowId = 17; break;
		}
		if (bot.getInventory().getInventoryItemCount(arrowId, -1) < 200)
		{
			bot.getInventory().addItem(ItemProcessType.REWARD, arrowId, 500, bot, null);
		}
		final Item lhand = bot.getInventory().getPaperdollItem(Inventory.PAPERDOLL_LHAND);
		if ((lhand == null) || (lhand.getId() != arrowId))
		{
			final Item arrow = bot.getInventory().getItemByItemId(arrowId);
			if (arrow != null)
			{
				bot.getInventory().equipItem(arrow);
				bot.broadcastUserInfo();
			}
		}
	}
	
	private void ensureEquip(Player bot, int weaponId, int shieldId, int[] armorIds, int neckId, int earringId, int ringId)
	{
		final int prevPenalty = bot.getExpertiseWeaponPenalty() + bot.getExpertiseArmorPenalty();
		boolean changed = false;
		changed |= ensureSingleEquipped(bot, weaponId);
		changed |= ensureSingleEquipped(bot, shieldId);
		for (int armorId : armorIds)
		{
			changed |= ensureSingleEquipped(bot, armorId);
		}
		changed |= ensureSingleEquipped(bot, neckId);
		changed |= ensurePairedEquipped(bot, earringId, Inventory.PAPERDOLL_LEAR, Inventory.PAPERDOLL_REAR);
		changed |= ensurePairedEquipped(bot, ringId, Inventory.PAPERDOLL_LFINGER, Inventory.PAPERDOLL_RFINGER);
		if (changed || (prevPenalty > 0))
		{
			bot.refreshExpertisePenalty();
		}
		if (changed || ((bot.getExpertiseWeaponPenalty() + bot.getExpertiseArmorPenalty()) != prevPenalty))
		{
			bot.broadcastUserInfo();
		}
	}
	
	private boolean ensureSingleEquipped(Player bot, int itemId)
	{
		if (itemId <= 0)
		{
			return false;
		}
		Item item = null;
		for (Item candidate : bot.getInventory().getAllItemsByItemId(itemId))
		{
			item = candidate;
			if (candidate.isEquipped())
			{
				return false;
			}
		}
		if (item == null)
		{
			item = bot.getInventory().addItem(ItemProcessType.REWARD, itemId, 1, bot, null);
		}
		if ((item != null) && !item.isEquipped())
		{
			bot.getInventory().equipItem(item);
			return true;
		}
		return false;
	}
	
	private boolean ensurePairedEquipped(Player bot, int itemId, int slotA, int slotB)
	{
		if (itemId <= 0)
		{
			return false;
		}
		final Item paperdollA = bot.getInventory().getPaperdollItem(slotA);
		final Item paperdollB = bot.getInventory().getPaperdollItem(slotB);
		if ((paperdollA != null) && (paperdollA.getId() == itemId) && (paperdollB != null) && (paperdollB.getId() == itemId))
		{
			return false;
		}
		
		boolean changed = false;
		if ((paperdollA != null) && (paperdollA.getId() != itemId))
		{
			bot.getInventory().unEquipItemInSlot(slotA);
			changed = true;
		}
		if ((paperdollB != null) && (paperdollB.getId() != itemId))
		{
			bot.getInventory().unEquipItemInSlot(slotB);
			changed = true;
		}
		
		int needed = 0;
		final Item afterA = bot.getInventory().getPaperdollItem(slotA);
		final Item afterB = bot.getInventory().getPaperdollItem(slotB);
		if ((afterA == null) || (afterA.getId() != itemId))
		{
			needed++;
		}
		if ((afterB == null) || (afterB.getId() != itemId))
		{
			needed++;
		}
		
		if (needed > 0)
		{
			final List<Item> unequipped = new ArrayList<>();
			for (Item candidate : bot.getInventory().getAllItemsByItemId(itemId))
			{
				if (!candidate.isEquipped())
				{
					unequipped.add(candidate);
				}
			}
			for (int i = 0; i < needed; i++)
			{
				final Item toEquip = (i < unequipped.size()) ? unequipped.get(i) : bot.getInventory().addItem(ItemProcessType.REWARD, itemId, 1, bot, null);
				if (toEquip != null)
				{
					bot.getInventory().equipItem(toEquip);
					changed = true;
				}
			}
		}
		return changed;
	}
	
	private void maintainAutoShots(Player bot)
	{
		if (_traderBotIds.contains(bot.getObjectId()))
		{
			return;
		}
		
		final Item weapon = bot.getActiveWeaponInstance();
		final CrystalType grade = (weapon != null) ? weapon.getTemplate().getCrystalType() : CrystalType.NONE;
		final boolean useMagicShot = bot.isMageClass() && !bot.getAutoUseSettings().getAutoSkills().isEmpty();
		final int shotId;
		switch (grade)
		{
			case D:
			{
				shotId = useMagicShot ? 3948 : 1463;
				break;
			}
			case C:
			{
				shotId = useMagicShot ? 3949 : 1464;
				break;
			}
			case B:
			{
				shotId = useMagicShot ? 3950 : 1465;
				break;
			}
			case A:
			{
				shotId = useMagicShot ? 3951 : 1466;
				break;
			}
			case S:
			{
				shotId = useMagicShot ? 3952 : 1467;
				break;
			}
			default:
			{
				shotId = useMagicShot ? 3947 : 1835;
				break;
			}
		}
		
		if (bot.getInventory().getInventoryItemCount(shotId, -1) < 50)
		{
			final long adena = bot.getAdena();
			if (adena > 200)
			{
				bot.reduceAdena(ItemProcessType.FEE, (int) Math.min(adena / 5, 250), null, false);
			}
			bot.getInventory().addItem(ItemProcessType.REWARD, shotId, 250, bot, null);
		}
		
		for (int activeShot : new ArrayList<>(bot.getAutoSoulShot()))
		{
			if (activeShot != shotId)
			{
				bot.removeAutoSoulShot(activeShot);
			}
		}
		if (!bot.getAutoSoulShot().contains(shotId))
		{
			bot.addAutoSoulShot(shotId);
		}
		bot.rechargeShots(!useMagicShot, useMagicShot);
	}
	
	private void handlePartyHealer(Player bot, Party party)
	{
		if (bot.isCastingNow() || bot.isDisabled())
		{
			return;
		}
		
		final Set<Integer> custom = getCustomPartySkills(bot);
		Skill healSkill = null;
		for (Skill skill : bot.getAllSkills())
		{
			if (skill.isActive() && !skill.isToggle() && skill.hasEffectType(EffectType.HEAL) && ((custom == null) || custom.contains(skill.getId())))
			{
				if ((healSkill == null) || (skill.getLevel() > healSkill.getLevel()))
				{
					healSkill = skill;
				}
			}
		}
		if (healSkill == null)
		{
			return;
		}
		
		for (Player member : party.getMembers())
		{
			if (!member.isDead() && (member.getCurrentHp() < ((member.getMaxHp() * getPartyHealPercent(bot)) / 100.0)) && (bot.calculateDistance3D(member) <= 900))
			{
				bot.setTarget(member);
				bot.doCast(healSkill);
				return;
			}
		}
	}
	
	private boolean isStoreEmpty(Player bot)
	{
		if (bot.getPrivateStoreType() == PrivateStoreType.BUY)
		{
			return bot.getBuyList().getItems().isEmpty();
		}
		if ((bot.getPrivateStoreType() == PrivateStoreType.SELL) || (bot.getPrivateStoreType() == PrivateStoreType.PACKAGE_SELL))
		{
			return bot.getSellList().getItems().isEmpty();
		}
		return false;
	}
	
	private void openPrivateStore(Player bot)
	{
		AutoPlayTaskManager.getInstance().stopAutoPlay(bot);
		AutoUseTaskManager.getInstance().stopAutoUseTask(bot);
		
		final Location marketSpot = ((bot.getLevel() >= 20) || ((Math.abs(bot.getObjectId()) % 3) == 0))
			? new Location(GIRAN_MARKET.getX() + Rnd.get(-450, 450), GIRAN_MARKET.getY() + Rnd.get(-450, 450), GIRAN_MARKET.getZ())
			: getHomeVillageShopSpot(bot);
		if (bot.calculateDistance2D(marketSpot) > 500)
		{
			bot.teleToLocation(marketSpot, false);
		}
		
		final boolean sellMode = Rnd.nextBoolean();
		if (sellMode)
		{
			final TradeList sellList = bot.getSellList();
			sellList.clear();
			addShopItemToSell(bot, sellList, 728, 100, 1800);
			addShopItemToSell(bot, sellList, 1539, 100, 4500);
			addShopItemToSell(bot, sellList, 736, 20, 900);
			addShopItemToSell(bot, sellList, 1463, 1000, 12);
			addShopItemToSell(bot, sellList, 3948, 1000, 18);
			addShopItemToSell(bot, sellList, 1864, 50, 150);
			addShopItemToSell(bot, sellList, 1865, 50, 250);
			addShopItemToSell(bot, sellList, 1869, 50, 300);
			sellList.setTitle("Potions, Shots & Mats");
			sellList.setPackaged(false);
			
			bot.sitDown();
			bot.setPrivateStoreType(PrivateStoreType.SELL);
			bot.broadcastUserInfo();
			bot.broadcastPacket(new PrivateStoreMsgSell(bot));
		}
		else
		{
			if (bot.getAdena() < 500000)
			{
				bot.addAdena(ItemProcessType.REWARD, 500000 - bot.getAdena(), null, false);
			}
			final TradeList buyList = bot.getBuyList();
			buyList.clear();
			buyList.addItemByItemId(1872, 100, 200);
			buyList.addItemByItemId(1864, 100, 120);
			buyList.addItemByItemId(1865, 100, 220);
			buyList.addItemByItemId(1869, 100, 250);
			buyList.addItemByItemId(1870, 100, 250);
			buyList.addItemByItemId(6673, 20, 10000);
			buyList.setTitle("Buy Mats & Drops");
			
			bot.sitDown();
			bot.setPrivateStoreType(PrivateStoreType.BUY);
			bot.broadcastUserInfo();
			bot.broadcastPacket(new PrivateStoreMsgBuy(bot));
		}
	}
	
	private void addShopItemToSell(Player bot, TradeList sellList, int itemId, int targetCount, int unitPrice)
	{
		final int current = bot.getInventory().getInventoryItemCount(itemId, -1);
		if (current < targetCount)
		{
			bot.getInventory().addItem(ItemProcessType.REWARD, itemId, targetCount - current, bot, null);
		}
		final Item item = bot.getInventory().getItemByItemId(itemId);
		if (item != null)
		{
			sellList.addItem(item.getObjectId(), Math.min(targetCount, item.getCount()), unitPrice);
		}
	}
	
	private void stopStore(Player bot)
	{
		if (bot.getPrivateStoreType() != PrivateStoreType.NONE)
		{
			bot.setPrivateStoreType(PrivateStoreType.NONE);
			bot.standUp();
			bot.broadcastUserInfo();
		}
	}
	
	private Location getHomeVillageShopSpot(Player bot)
	{
		switch (bot.getRace())
		{
			case ELF:
			{
				return new Location(46934 + Rnd.get(-150, 150), 51467 + Rnd.get(-150, 150), -2977);
			}
			case DARK_ELF:
			{
				return new Location(9745 + Rnd.get(-150, 150), 15606 + Rnd.get(-150, 150), -4574);
			}
			case ORC:
			{
				return new Location(-44836 + Rnd.get(-150, 150), -112524 + Rnd.get(-150, 150), -235);
			}
			case DWARF:
			{
				return new Location(115113 + Rnd.get(-150, 150), -178212 + Rnd.get(-150, 150), -901);
			}
			default:
			{
				return new Location(-84176 + Rnd.get(-150, 150), 243382 + Rnd.get(-150, 150), -3729);
			}
		}
	}
	
	private static final Location[] ELF_1_6_SPOTS =
	{
		new Location(43955, 43377, -3602),
		new Location(50556, 46156, -3544),
		new Location(52624, 55138, -3492),
		new Location(51707, 50504, -3534),
		new Location(39663, 54854, -3496)
	};
	private static final Location[] DARK_ELF_1_6_SPOTS =
	{
		new Location(23215, 9051, -3563),
		new Location(22786, 15011, -3591),
		new Location(26534, 18263, -3591),
		new Location(19946, 6930, -3485),
		new Location(30648, 14200, -3541)
	};
	private static final Location[] ORC_1_6_SPOTS =
	{
		new Location(-49644, -110569, -238),
		new Location(-49366, -115720, -206),
		new Location(-39500, -109524, -1840),
		new Location(-37242, -112232, -1908),
		new Location(-40411, -117988, -1724)
	};
	private static final Location[] DWARF_1_6_SPOTS =
	{
		new Location(114965, -172887, -613),
		new Location(116056, -175091, -764),
		new Location(119336, -180368, -2214),
		new Location(119265, -185474, -3071)
	};
	private static final Location[] HUMAN_1_6_SPOTS =
	{
		new Location(-81717, 241040, -3639),
		new Location(-81411, 246563, -3596),
		new Location(-74383, 254367, -3226),
		new Location(-90122, 241149, -3602),
		new Location(-93021, 240230, -3448)
	};
	private static final Location[] ELF_7_14_SPOTS =
	{
		new Location(43073, 56632, -3522),
		new Location(35399, 62904, -3602),
		new Location(44436, 61464, -3638),
		new Location(37491, 58731, -3610),
		new Location(38324, 50214, -3548)
	};
	private static final Location[] DARK_ELF_7_14_SPOTS =
	{
		new Location(-11020, 20373, -3471),
		new Location(-14144, 12620, -3493),
		new Location(-16681, 16988, -3432),
		new Location(-17544, 10659, -3268),
		new Location(-17328, 23071, -3471)
	};
	private static final Location[] ORC_7_14_SPOTS =
	{
		new Location(-26260, -119752, -1848),
		new Location(-23372, -124187, -2564),
		new Location(-12070, -132343, -2724),
		new Location(-5818, -94261, -2484),
		new Location(-18093, -121184, -2252)
	};
	private static final Location[] DWARF_7_14_SPOTS =
	{
		new Location(119021, -215196, -3488),
		new Location(126441, -207105, -3308),
		new Location(128740, -195040, -3456),
		new Location(129036, -188768, -3156),
		new Location(137311, -198794, -3560)
	};
	private static final Location[] HUMAN_7_14_SPOTS =
	{
		new Location(-91428, 252936, -3410),
		new Location(-96626, 233940, -3530),
		new Location(-100366, 252981, -3387),
		new Location(-102211, 240257, -3428),
		new Location(-104374, 226338, -3489)
	};
	private static final Location[] SPOTS_15_22 =
	{
		new Location(-115895, 244947, -3231),
		new Location(-114942, 249410, -3075),
		new Location(4753, 81796, -3514),
		new Location(3184, 62308, -3524),
		new Location(-8606, -92112, -2530),
		new Location(8689, -118742, -1787),
		new Location(165632, -203549, -3592),
		new Location(183615, -205657, -3180)
	};
	private static final Location[] SPOTS_23_30 =
	{
		new Location(4044, 174935, -3283),
		new Location(2932, 187561, -3321),
		new Location(14307, 123866, -3531),
		new Location(13830, 104934, -3531),
		new Location(-94613, 100117, -3390),
		new Location(-93699, 117821, -3226),
		new Location(44298, 142519, -3083),
		new Location(53686, 151138, -2332)
	};
	private static final Location[] SPOTS_31_40 =
	{
		new Location(23101, 188484, -3278),
		new Location(20495, 182924, -3203),
		new Location(27279, 116751, -3531),
		new Location(27906, 109845, -3531),
		new Location(-16635, 188639, -4179),
		new Location(93939, 101346, -3236),
		new Location(88699, 189072, -3608),
		new Location(89120, 194057, -3458)
	};
	private static final Location[] SPOTS_41_50 =
	{
		new Location(113260, 184699, -3509),
		new Location(71306, 68181, -3732),
		new Location(95258, 12468, -3358),
		new Location(61390, 161619, -3079),
		new Location(160096, 28942, -3448),
		new Location(160538, 12690, -3848),
		new Location(133125, 8137, -4112),
		new Location(136386, 10908, -4062)
	};
	private static final Location[] SPOTS_51_60 =
	{
		new Location(90062, -1723, -3484),
		new Location(75910, 1262, -3664),
		new Location(170052, 17710, -3218),
		new Location(170046, 22936, -3322),
		new Location(107570, 45058, -3663),
		new Location(123888, 45857, -3648),
		new Location(173663, -8802, -3064),
		new Location(170623, -11737, -2900)
	};
	private static final Location[] SPOTS_61_70 =
	{
		new Location(185104, 28660, -3408),
		new Location(183984, 6743, -2596),
		new Location(77990, -85267, -3468),
		new Location(85972, -80126, -3509),
		new Location(177621, -22760, -3256),
		new Location(182464, -23364, -2676),
		new Location(148468, -9405, -4288),
		new Location(158748, -9419, -3276)
	};
	private static final Location[] SPOTS_71_PLUS =
	{
		new Location(140695, -14940, -4168),
		new Location(144989, -14986, -3836),
		new Location(143700, -103924, -3462),
		new Location(153917, -105538, -2814),
		new Location(191169, -42086, -2819),
		new Location(193898, -48544, -2807),
		new Location(137734, -90378, -3610),
		new Location(158147, -84788, -3608)
	};
	
	private Location pickSpot(Player bot, Location[] spots)
	{
		return spots[Math.abs(bot.getObjectId()) % spots.length];
	}
	
	private Location getHuntingZone(Player bot)
	{
		final int lvl = bot.getLevel();
		if (lvl <= 6)
		{
			switch (bot.getRace())
			{
				case ELF:
				{
					return pickSpot(bot, ELF_1_6_SPOTS);
				}
				case DARK_ELF:
				{
					return pickSpot(bot, DARK_ELF_1_6_SPOTS);
				}
				case ORC:
				{
					return pickSpot(bot, ORC_1_6_SPOTS);
				}
				case DWARF:
				{
					return pickSpot(bot, DWARF_1_6_SPOTS);
				}
				default:
				{
					return pickSpot(bot, HUMAN_1_6_SPOTS);
				}
			}
		}
		if (lvl <= 14)
		{
			switch (bot.getRace())
			{
				case ELF:
				{
					return pickSpot(bot, ELF_7_14_SPOTS);
				}
				case DARK_ELF:
				{
					return pickSpot(bot, DARK_ELF_7_14_SPOTS);
				}
				case ORC:
				{
					return pickSpot(bot, ORC_7_14_SPOTS);
				}
				case DWARF:
				{
					return pickSpot(bot, DWARF_7_14_SPOTS);
				}
				default:
				{
					return pickSpot(bot, HUMAN_7_14_SPOTS);
				}
			}
		}
		if (lvl <= 22)
		{
			return pickSpot(bot, SPOTS_15_22);
		}
		if (lvl <= 30)
		{
			return pickSpot(bot, SPOTS_23_30);
		}
		if (lvl <= 40)
		{
			return pickSpot(bot, SPOTS_31_40);
		}
		if (lvl <= 50)
		{
			return pickSpot(bot, SPOTS_41_50);
		}
		if (lvl <= 60)
		{
			return pickSpot(bot, SPOTS_51_60);
		}
		if (lvl <= 70)
		{
			return pickSpot(bot, SPOTS_61_70);
		}
		return pickSpot(bot, SPOTS_71_PLUS);
	}
	
	/**
	 * Auto-accepts party invitations sent by real players so bots can join player parties.
	 * @param requestor the inviting player
	 * @param bot the invited AI bot
	 * @param distType party loot distribution type
	 */
	public void onPartyInvite(Player requestor, Player bot, PartyDistributionType distType)
	{
		if (!AiBotsConfig.AI_BOT_AUTO_ACCEPT_PARTY || !isBot(bot) || (requestor == null))
		{
			return;
		}
		
		ThreadPool.schedule(() ->
		{
			if (!requestor.isOnline() || !bot.isOnline() || bot.isInParty() || requestor.isRequestExpired())
			{
				return;
			}
			
			if (bot.isInStoreMode())
			{
				stopStore(bot);
			}
			
			if (requestor.isInParty())
			{
				if (requestor.getParty().getMemberCount() >= 9)
				{
					return;
				}
				bot.joinParty(requestor.getParty());
			}
			else
			{
				final Party newParty = new Party(requestor, distType != null ? distType : PartyDistributionType.FINDERS_KEEPERS);
				requestor.setParty(newParty);
				bot.joinParty(newParty);
			}
			
			requestor.sendPacket(new JoinParty(1));
			bot.setActiveRequester(null);
			requestor.onTransactionResponse();
			if (requestor.isInParty())
			{
				requestor.getParty().setPendingInvitation(false);
			}
			
			configureAutoPlay(bot);
			
			final String greet = "Привіт! Я " + bot.getLevel() + " lvl (" + bot.getPlayerClass().name() + "), готовий качатись! Веди :)";
			if (bot.isInParty())
			{
				bot.getParty().broadcastCreatureSay(new CreatureSay(bot, ChatType.PARTY, bot.getName(), greet), bot);
			}
		}, 1000L);
	}
	
	/**
	 * Auto-accepts direct /trade requests from players.
	 * @param requestor player requesting trade
	 * @param bot target AI bot
	 */
	public void onTradeRequest(Player requestor, Player bot)
	{
		if (!isBot(bot) || (requestor == null))
		{
			return;
		}
		
		ThreadPool.schedule(() ->
		{
			if (!requestor.isOnline() || !bot.isOnline() || bot.isInStoreMode() || requestor.isRequestExpired() || (bot.calculateDistance3D(requestor) > 150))
			{
				return;
			}
			
			bot.startTrade(requestor);
			bot.setActiveRequester(null);
			requestor.onTransactionResponse();
			broadcastGeneral(bot, "Давай поторгуємось!");
		}, 800L);
	}
	
	/**
	 * Auto-confirms direct trade when the human partner clicks Confirm.
	 * @param requestor human trade partner
	 * @param bot AI bot partner
	 */
	public void onTradePlayerConfirmed(Player requestor, Player bot)
	{
		if (!isBot(bot) || (requestor == null))
		{
			return;
		}
		
		ThreadPool.schedule(() ->
		{
			final TradeList trade = bot.getActiveTradeList();
			if ((trade != null) && !trade.isConfirmed())
			{
				trade.confirm();
				broadcastGeneral(bot, "Дякую за трейд!");
			}
		}, 800L);
	}
	
	/**
	 * Handles private whisper messages sent to an AI bot.
	 * @param sender human sender
	 * @param bot AI bot receiver
	 * @param text message text
	 */
	public void onWhisper(Player sender, Player bot, String text)
	{
		if (!AiBotsConfig.AI_BOT_CHAT_ENABLED || !isBot(bot) || (sender == null))
		{
			return;
		}
		
		final int delayMs = Rnd.get(1200, 2500);
		ThreadPool.schedule(() ->
		{
			if (!sender.isOnline() || !bot.isOnline())
			{
				return;
			}
			final String reply = buildReply(bot, sender, text, false);
			sender.sendPacket(new CreatureSay(bot, ChatType.WHISPER, bot.getName(), reply));
		}, delayMs);
	}
	
	/**
	 * Handles nearby general, party, shout, and trade messages from human players.
	 * @param sender human sender
	 * @param type chat channel
	 * @param text message text
	 */
	public void onPlayerChat(Player sender, ChatType type, String text)
	{
		if (!AiBotsConfig.AI_BOT_CHAT_ENABLED || (sender == null) || isBot(sender) || text.startsWith("."))
		{
			return;
		}
		
		final long now = System.currentTimeMillis();
		if ((type == ChatType.PARTY) && sender.isInParty())
		{
			for (Player member : sender.getParty().getMembers())
			{
				if (isBot(member) && ((now - _lastChatTime.getOrDefault(member.getObjectId(), 0L)) >= 4000L))
				{
					_lastChatTime.put(member.getObjectId(), now);
					ThreadPool.schedule(() ->
					{
						if (member.isOnline() && member.isInParty())
						{
							final String reply = buildReply(member, sender, text, true);
							member.getParty().broadcastCreatureSay(new CreatureSay(member, ChatType.PARTY, member.getName(), reply), member);
						}
					}, Rnd.get(1000, 2200));
					break;
				}
			}
			return;
		}
		
		if (type == ChatType.GENERAL)
		{
			final Player nearestBot = World.getNearestVisibleObjectInRange(sender, Player.class, 700, p -> isBot(p) && ((now - _lastChatTime.getOrDefault(p.getObjectId(), 0L)) >= 6000L));
			if (nearestBot != null)
			{
				_lastChatTime.put(nearestBot.getObjectId(), now);
				ThreadPool.schedule(() ->
				{
					if (nearestBot.isOnline())
					{
						broadcastGeneral(nearestBot, buildReply(nearestBot, sender, text, false));
					}
				}, Rnd.get(1000, 2400));
			}
			return;
		}
		
		if (((type == ChatType.SHOUT) || (type == ChatType.TRADE)) && ((now - _lastGlobalChatTime) >= 15000L) && (Rnd.get(100) < 35))
		{
			final List<Player> onlineBots = new ArrayList<>(_bots.values());
			if (!onlineBots.isEmpty())
			{
				_lastGlobalChatTime = now;
				final Player speaker = onlineBots.get(Rnd.get(onlineBots.size()));
				ThreadPool.schedule(() ->
				{
					if (speaker.isOnline())
					{
						broadcastWorldChannel(speaker, type, buildReply(speaker, sender, text, false));
					}
				}, Rnd.get(1500, 3500));
			}
		}
	}
	
	private void ambientChat()
	{
		if (!AiBotsConfig.AI_BOT_CHAT_ENABLED || _bots.isEmpty())
		{
			return;
		}
		
		final List<Player> list = new ArrayList<>(_bots.values());
		final Player bot = list.get(Rnd.get(list.size()));
		if (!bot.isOnline() || isTempBot(bot))
		{
			return;
		}
		
		if (_traderBotIds.contains(bot.getObjectId()) && (bot.getPrivateStoreType() != PrivateStoreType.NONE))
		{
			final String[] pool = (bot.getPrivateStoreType() == PrivateStoreType.BUY) ? AMBIENT_TRADE_BUY_CHAT : AMBIENT_TRADE_SELL_CHAT;
			broadcastWorldChannel(bot, ChatType.TRADE, pool[Rnd.get(pool.length)]);
		}
		else
		{
			final String msg = AMBIENT_FARM_CHAT[Rnd.get(AMBIENT_FARM_CHAT.length)];
			if (Rnd.get(100) < 40)
			{
				broadcastWorldChannel(bot, ChatType.SHOUT, msg);
			}
			else
			{
				broadcastGeneral(bot, msg);
			}
		}
	}
	
	private void broadcastGeneral(Player bot, String text)
	{
		final CreatureSay cs = new CreatureSay(bot, ChatType.GENERAL, bot.getName(), text);
		World.forEachVisibleObjectInRange(bot, Player.class, 1250, p ->
		{
			if (!isBot(p))
			{
				p.sendPacket(cs);
			}
		});
	}
	
	private void broadcastWorldChannel(Player bot, ChatType type, String text)
	{
		final CreatureSay cs = new CreatureSay(bot, type, bot.getName(), text);
		for (Player p : World.getPlayers())
		{
			if (!isBot(p) && (p.getInstanceId() == bot.getInstanceId()))
			{
				p.sendPacket(cs);
			}
		}
	}
	
	private String buildReply(Player bot, Player sender, String text, boolean inParty)
	{
		final String lower = text.toLowerCase();
		if (lower.contains("привіт") || lower.contains("привет") || lower.contains("ку") || lower.contains("hi") || lower.contains("hello"))
		{
			return "Привіт, " + sender.getName() + "! Як кач? Я зараз " + bot.getLevel() + " lvl.";
		}
		if (lower.contains("паті") || lower.contains("пати") || lower.contains("party") || lower.contains("pt") || lower.contains("кач") || lower.contains("exp"))
		{
			return inParty ? "Б'ю по асисту! Норм йде експа." : "Я залюбки! Кидай /invite " + bot.getName() + " (я " + bot.getLevel() + " lvl).";
		}
		if (lower.contains("торг") || lower.contains("продам") || lower.contains("куплю") || lower.contains("trade") || lower.contains("sell") || lower.contains("buy"))
		{
			return _traderBotIds.contains(bot.getObjectId()) ? "Я зараз на лавці з банками/сосками/ресурсами — відкривай магазин або кидай трейд!" : "Можеш глянути моїх торговців у селі або в Гірані, або кинути /trade.";
		}
		if (lower.contains("лвл") || lower.contains("lvl") || lower.contains("level"))
		{
			return "Я вже " + bot.getLevel() + " lvl (" + bot.getPlayerClass().name() + "), качаюсь на x0.1.";
		}
		if (lower.contains("баф") || lower.contains("buff") || lower.contains("хіл") || lower.contains("heal"))
		{
			return "Бафи можна взяти через Alt+B -> Buffer на 2 години, або бери мене в паті!";
		}
		if (lower.contains("дякую") || lower.contains("спс") || lower.contains("thx") || lower.contains("thanks"))
		{
			return "Будь ласка! Удачного фарму!";
		}
		if (lower.contains("де ти") || lower.contains("where"))
		{
			return "Я зараз біля (" + bot.getX() + ", " + bot.getY() + "), фармлю мобів.";
		}
		return inParty ? "Прийняв! Продовжуємо фарм." : "Удачі на споті, " + sender.getName() + "! Якщо що — бери в паті.";
	}
	
	public static AiBotManager getInstance()
	{
		return SingletonHolder.INSTANCE;
	}
	
	private static class SingletonHolder
	{
		protected static final AiBotManager INSTANCE = new AiBotManager();
	}
}
