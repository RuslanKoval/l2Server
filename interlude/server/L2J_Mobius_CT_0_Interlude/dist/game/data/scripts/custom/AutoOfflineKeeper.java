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

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.custom.AutoPotionsConfig;
import org.l2jmobius.gameserver.config.custom.OfflinePlayConfig;
import org.l2jmobius.gameserver.data.sql.CharInfoTable;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.groups.PartyDistributionType;
import org.l2jmobius.gameserver.entity.groups.PartyMessageType;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.type.CrystalType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.handler.IVoicedCommandHandler;
import org.l2jmobius.gameserver.handler.VoicedCommandHandler;
import org.l2jmobius.gameserver.managers.AiBotManager;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.managers.PassiveBuffManager;
import org.l2jmobius.gameserver.mechanics.effects.EffectType;
import org.l2jmobius.gameserver.mechanics.events.Containers;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.OnPlayerLogin;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.OnPlayerLogout;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.variables.PlayerVariables;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager;
import org.l2jmobius.gameserver.taskmanagers.AutoPotionTaskManager;
import org.l2jmobius.gameserver.taskmanagers.AutoUseTaskManager;

/**
 * Keeps configured &amp; Telegram-created player characters farming automatically in offline auto-play mode
 * whenever their owner is not actively logged in via the desktop client.
 */
public class AutoOfflineKeeper
{
	private static final Logger LOGGER = Logger.getLogger(AutoOfflineKeeper.class.getName());
	
	private static final Set<String> KEPT_CHARACTERS = Set.of("harley");
	
	public static final class CharFarmConfig
	{
		public volatile long tgId = 0L;
		public volatile boolean paused = false;
		public volatile String farmMode = "auto";
		public volatile int prefRoom = 0;
		public volatile String prefDiff = "auto";
		public volatile int prefTier = -1;
		public volatile int targetPartySize = 7;
		/** When false the keeper never recruits/prunes AI bots: the party is managed by the player only. */
		public volatile boolean autoParty = true;
		/** When true the keeper prioritizes the owner's own characters and restores saved own party members after restarts. */
		public volatile boolean ownCharsFirst = false;
		public volatile int partyLoot = PartyDistributionType.RANDOM.getId();
		/** Skill IDs explicitly toggled off by the user so periodic sync does not re-add them. */
		public final Set<Integer> disabledAutoSkills = ConcurrentHashMap.newKeySet();
		/** Skill IDs explicitly enabled by the user (e.g. AOE / fighter active skills) so restarts restore them. */
		public final Set<Integer> enabledAutoSkills = ConcurrentHashMap.newKeySet();
		public volatile boolean pickup = true;
		public volatile boolean shortRange = false;
		public volatile boolean respectful = true;
		public volatile boolean noMove = false;
		public volatile int nextTargetMode = 1;
		public volatile int autoPotionPercent = 50;
		/** Persisted character IDs of the owner's own characters belonging to this leader's party. */
		public final Set<Integer> savedPartyMembers = new CopyOnWriteArraySet<>();
		/** Session-only exclusions for own characters explicitly kicked from the party. */
		public final Set<Integer> excludedOwnIds = ConcurrentHashMap.newKeySet();
	}
	
	private static final Map<Integer, CharFarmConfig> CHAR_CONFIGS = new ConcurrentHashMap<>();
	private static final Set<Integer> MANAGED_CHAR_IDS = ConcurrentHashMap.newKeySet();
	
	// Legacy global mirrors kept for backward compatibility
	public static volatile boolean PAUSED = false;
	public static volatile int TARGET_PARTY_SIZE_CFG = 7;
	public static volatile String FARM_MODE = "auto";
	public static volatile int PREFERRED_INSTANCE_ROOM = 0;
	public static volatile String PREFERRED_INSTANCE_DIFF = "auto";
	public static volatile int PREFERRED_OPEN_TIER = -1;
	
	private static final long TICK_MS = 15000L;
	private static final long LOGOUT_GRACE_MS = 15000L;
	private static final int AUTO_ATTACK_ACTION_ID = 2;
	private static final Location SAFE_TOWN_FALLBACK = new Location(83400, 148600, -3405);
	private static final String INSTANCE_DIFFICULTY_PARTY = "hard";
	private static final String INSTANCE_DIFFICULTY_SMALL_PARTY = "normal";
	private static final String INSTANCE_DIFFICULTY_SOLO = "easy";
	private static final int MIN_PARTY_FOR_HARD = 5;
	private static final int MAX_PARTY_LEVEL_GAP = 9;
	private static final int MAX_PARTY_HEALERS = 2;
	
	public static final String[] HUNTING_ZONE_NAMES =
	{
		"Elven Forest (1-14)",
		"Neutral Zone (15-19)",
		"Dion Plains (20-27)",
		"Execution Ground (28-34)",
		"Hardin's Academy (35-42)",
		"Alligator Island (43-52)",
		"Enchanted Valley (53-61)",
		"Valley of Saints (62-70)",
		"Ketra Orc Outpost (71-80)"
	};
	
	public static final Location[] HUNTING_ZONES =
	{
		new Location(37491, 58731, -3610),    // Tier 0: Lv 1-14  Elven Forest
		new Location(4753, 81796, -3514),     // Tier 1: Lv 15-19 Neutral Zone
		new Location(14307, 123866, -3531),   // Tier 2: Lv 20-27 Dion Plains
		new Location(44298, 142519, -3083),   // Tier 3: Lv 28-34 Execution Ground
		new Location(93939, 101346, -3236),   // Tier 4: Lv 35-42 Hardin's Academy
		new Location(113260, 184699, -3509),  // Tier 5: Lv 43-52 Alligator Island
		new Location(123888, 45857, -3648),   // Tier 6: Lv 53-61 Enchanted Valley
		new Location(85972, -80126, -3509),   // Tier 7: Lv 62-70 Valley of Saints
		new Location(137734, -90378, -3610)   // Tier 8: Lv 71-80 Ketra Orc Outpost
	};
	
	public static Set<String> getKeptCharacters()
	{
		return KEPT_CHARACTERS;
	}
	
	public static CharFarmConfig getConfig(int charId)
	{
		return CHAR_CONFIGS.computeIfAbsent(charId, k -> new CharFarmConfig());
	}
	
	private static String formatDisabledSkills(Set<Integer> ids)
	{
		if ((ids == null) || ids.isEmpty())
		{
			return "";
		}
		final List<Integer> sorted = new ArrayList<>(ids);
		sorted.sort(Integer::compareTo);
		final StringBuilder sb = new StringBuilder();
		for (int i = 0; i < sorted.size(); i++)
		{
			if (i > 0)
			{
				sb.append(',');
			}
			sb.append(sorted.get(i));
		}
		return sb.toString();
	}
	
	private static void parseDisabledSkills(String raw, Set<Integer> target)
	{
		target.clear();
		if ((raw == null) || raw.isBlank())
		{
			return;
		}
		for (String part : raw.split(","))
		{
			final String trimmed = part.trim();
			if (trimmed.isEmpty())
			{
				continue;
			}
			try
			{
				final int id = Integer.parseInt(trimmed);
				if (id > 0)
				{
					target.add(id);
				}
			}
			catch (NumberFormatException ignored)
			{
			}
		}
	}
	
	private static boolean isAutoSkillDisabled(Player player, CharFarmConfig cfg, int skillId)
	{
		return ((cfg != null) && cfg.disabledAutoSkills.contains(skillId))
			|| ((player != null) && player.getVariables().getIntegerList("AUTO_USE_DISABLED_SKILLS").contains(skillId));
	}
	
	public static PartyDistributionType resolveLootType(int id)
	{
		final PartyDistributionType t = PartyDistributionType.findById(id);
		return (t != null) ? t : PartyDistributionType.RANDOM;
	}
	
	public static void applyPartyLoot(Party party, PartyDistributionType type)
	{
		if ((party == null) || (type == null) || (party.getDistributionType() == type))
		{
			return;
		}
		try
		{
			final java.lang.reflect.Field f = Party.class.getDeclaredField("_distributionType");
			f.setAccessible(true);
			f.set(party, type);
			party.broadcastToPartyMembersNewLeader();
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AutoOfflineKeeper: Failed changing party distribution type", e);
		}
	}
	
	public static void registerManaged(int charId, long tgId, CharFarmConfig cfg)
	{
		cfg.tgId = tgId;
		CHAR_CONFIGS.put(charId, cfg);
		MANAGED_CHAR_IDS.add(charId);
		saveConfig(charId, tgId, cfg);
	}
	
	public static void saveConfig(int charId, long tgId, CharFarmConfig cfg)
	{
		cfg.tgId = tgId;
		CHAR_CONFIGS.put(charId, cfg);
		MANAGED_CHAR_IDS.add(charId);
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement(
				"INSERT INTO tg_char_prefs (char_id, tg_id, paused, farm_mode, pref_room, pref_diff, pref_tier, target_party_size, auto_party, own_chars_first, party_loot, disabled_auto_skills, saved_party, pickup, short_range, respectful, no_move, next_target_mode, auto_potion_pct, enabled_auto_skills) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
				+ "ON DUPLICATE KEY UPDATE tg_id=VALUES(tg_id), paused=VALUES(paused), farm_mode=VALUES(farm_mode), "
				+ "pref_room=VALUES(pref_room), pref_diff=VALUES(pref_diff), pref_tier=VALUES(pref_tier), target_party_size=VALUES(target_party_size), "
				+ "auto_party=VALUES(auto_party), own_chars_first=VALUES(own_chars_first), party_loot=VALUES(party_loot), disabled_auto_skills=VALUES(disabled_auto_skills), saved_party=VALUES(saved_party), "
				+ "pickup=VALUES(pickup), short_range=VALUES(short_range), respectful=VALUES(respectful), no_move=VALUES(no_move), next_target_mode=VALUES(next_target_mode), auto_potion_pct=VALUES(auto_potion_pct), enabled_auto_skills=VALUES(enabled_auto_skills)"))
		{
			ps.setInt(1, charId);
			ps.setLong(2, tgId);
			ps.setInt(3, cfg.paused ? 1 : 0);
			ps.setString(4, cfg.farmMode);
			ps.setInt(5, cfg.prefRoom);
			ps.setString(6, cfg.prefDiff);
			ps.setInt(7, cfg.prefTier);
			ps.setInt(8, cfg.targetPartySize);
			ps.setInt(9, cfg.autoParty ? 1 : 0);
			ps.setInt(10, cfg.ownCharsFirst ? 1 : 0);
			ps.setInt(11, cfg.partyLoot);
			ps.setString(12, formatDisabledSkills(cfg.disabledAutoSkills));
			ps.setString(13, formatDisabledSkills(cfg.savedPartyMembers));
			ps.setInt(14, cfg.pickup ? 1 : 0);
			ps.setInt(15, cfg.shortRange ? 1 : 0);
			ps.setInt(16, cfg.respectful ? 1 : 0);
			ps.setInt(17, cfg.noMove ? 1 : 0);
			ps.setInt(18, Math.max(0, Math.min(3, cfg.nextTargetMode)));
			ps.setInt(19, Math.max(0, Math.min(95, cfg.autoPotionPercent)));
			ps.setString(20, formatDisabledSkills(cfg.enabledAutoSkills));
			ps.executeUpdate();
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AutoOfflineKeeper: Failed saving tg_char_prefs for charId=" + charId, e);
		}
	}
	
	public static void unregisterManaged(int charId)
	{
		MANAGED_CHAR_IDS.remove(charId);
		CHAR_CONFIGS.remove(charId);
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement("DELETE FROM tg_char_prefs WHERE char_id=?"))
		{
			ps.setInt(1, charId);
			ps.executeUpdate();
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AutoOfflineKeeper: Failed deleting tg_char_prefs for charId=" + charId, e);
		}
	}
	
	private static final Map<Integer, Long> _lastRealLogout = new ConcurrentHashMap<>();
	private final Map<Integer, Integer> _lastZoneTier = new ConcurrentHashMap<>();
	private final Map<Integer, Integer> _lastInstanceRoom = new ConcurrentHashMap<>();
	private final Map<Integer, String> _lastInstanceDifficulty = new ConcurrentHashMap<>();
	private final Map<Integer, Set<Integer>> _managedPartyBots = new ConcurrentHashMap<>();
	private final AtomicInteger _tickCounter = new AtomicInteger();
	
	public AutoOfflineKeeper()
	{
		initDatabase();
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_PLAYER_LOGIN, (Consumer<OnPlayerLogin>) this::onPlayerLogin, this));
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_PLAYER_LOGOUT, (Consumer<OnPlayerLogout>) this::onPlayerLogout, this));
		ThreadPool.scheduleAtFixedRate(this::tick, TICK_MS, TICK_MS);
		LOGGER.info("AutoOfflineKeeper: Watching " + KEPT_CHARACTERS + " + " + MANAGED_CHAR_IDS.size() + " Telegram character(s).");
	}
	
	private static void initDatabase()
	{
		try (Connection con = DatabaseFactory.getConnection();
			Statement st = con.createStatement())
		{
			st.executeUpdate(
				"CREATE TABLE IF NOT EXISTS tg_char_prefs ("
				+ "char_id INT PRIMARY KEY, "
				+ "tg_id BIGINT NOT NULL DEFAULT 0, "
				+ "paused TINYINT NOT NULL DEFAULT 0, "
				+ "farm_mode VARCHAR(16) NOT NULL DEFAULT 'auto', "
				+ "pref_room INT NOT NULL DEFAULT 0, "
				+ "pref_diff VARCHAR(16) NOT NULL DEFAULT 'auto', "
				+ "pref_tier INT NOT NULL DEFAULT -1, "
				+ "target_party_size INT NOT NULL DEFAULT 7)");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS auto_party TINYINT NOT NULL DEFAULT 1");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS own_chars_first TINYINT NOT NULL DEFAULT 0");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS party_loot INT NOT NULL DEFAULT 1");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS disabled_auto_skills VARCHAR(255) NOT NULL DEFAULT ''");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS saved_party VARCHAR(255) NOT NULL DEFAULT ''");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS pickup TINYINT NOT NULL DEFAULT 1");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS short_range TINYINT NOT NULL DEFAULT 0");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS respectful TINYINT NOT NULL DEFAULT 1");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS no_move TINYINT NOT NULL DEFAULT 0");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS next_target_mode INT NOT NULL DEFAULT 1");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS auto_potion_pct INT NOT NULL DEFAULT 50");
			st.executeUpdate("ALTER TABLE tg_char_prefs ADD COLUMN IF NOT EXISTS enabled_auto_skills VARCHAR(512) NOT NULL DEFAULT ''");
			
			try (ResultSet rs = st.executeQuery("SELECT * FROM tg_char_prefs"))
			{
				while (rs.next())
				{
					final int cid = rs.getInt("char_id");
					final CharFarmConfig cfg = new CharFarmConfig();
					cfg.tgId = rs.getLong("tg_id");
					cfg.paused = rs.getInt("paused") != 0;
					cfg.farmMode = rs.getString("farm_mode");
					cfg.prefRoom = rs.getInt("pref_room");
					cfg.prefDiff = rs.getString("pref_diff");
					cfg.prefTier = rs.getInt("pref_tier");
					cfg.targetPartySize = Math.max(1, Math.min(9, rs.getInt("target_party_size")));
					cfg.autoParty = rs.getInt("auto_party") != 0;
					cfg.ownCharsFirst = rs.getInt("own_chars_first") != 0;
					cfg.partyLoot = Math.max(0, Math.min(4, rs.getInt("party_loot")));
					parseDisabledSkills(rs.getString("disabled_auto_skills"), cfg.disabledAutoSkills);
					parseDisabledSkills(rs.getString("saved_party"), cfg.savedPartyMembers);
					cfg.pickup = rs.getInt("pickup") != 0;
					cfg.shortRange = rs.getInt("short_range") != 0;
					cfg.respectful = rs.getInt("respectful") != 0;
					cfg.noMove = rs.getInt("no_move") != 0;
					cfg.nextTargetMode = Math.max(0, Math.min(3, rs.getInt("next_target_mode")));
					cfg.autoPotionPercent = Math.max(0, Math.min(95, rs.getInt("auto_potion_pct")));
					parseDisabledSkills(rs.getString("enabled_auto_skills"), cfg.enabledAutoSkills);
					CHAR_CONFIGS.put(cid, cfg);
					MANAGED_CHAR_IDS.add(cid);
				}
			}
			
			// Ensure any existing tg_* characters in DB are registered even if prefs row was missing
			try (ResultSet rs = st.executeQuery("SELECT charId, account_name FROM characters WHERE account_name LIKE 'tg_%'"))
			{
				while (rs.next())
				{
					final int cid = rs.getInt("charId");
					final String acc = rs.getString("account_name");
					MANAGED_CHAR_IDS.add(cid);
					CHAR_CONFIGS.computeIfAbsent(cid, k ->
					{
						final CharFarmConfig cfg = new CharFarmConfig();
						try
						{
							cfg.tgId = Long.parseLong(acc.substring(3));
						}
						catch (Exception ignored)
						{
						}
						return cfg;
					});
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AutoOfflineKeeper: DB init failed", e);
		}
	}
	
	private static boolean isWatched(Player player)
	{
		if (player == null)
		{
			return false;
		}
		if (MANAGED_CHAR_IDS.contains(player.getObjectId()))
		{
			return true;
		}
		for (String name : KEPT_CHARACTERS)
		{
			if (name.equalsIgnoreCase(player.getName()))
			{
				return true;
			}
		}
		return false;
	}
	
	private void onPlayerLogin(OnPlayerLogin event)
	{
		final Player player = event.getPlayer();
		if (!isWatched(player) || player.isOfflinePlay())
		{
			return;
		}
		
		final int charId = player.getObjectId();
		_lastZoneTier.remove(charId);
		_lastInstanceRoom.remove(charId);
		_lastInstanceDifficulty.remove(charId);
		if (isInRiftVoid(player))
		{
			player.teleToLocation(SAFE_TOWN_FALLBACK, 0, 40);
		}
		
		final Set<Integer> prevBots = _managedPartyBots.remove(charId);
		if ((prevBots != null) && !prevBots.isEmpty())
		{
			if (player.getInstanceId() > 0)
			{
				Party party = player.getParty();
				for (Integer botId : prevBots)
				{
					final Player bot = World.getPlayer(botId);
					if ((bot == null) || !bot.isOnline() || (bot.getInstanceId() != player.getInstanceId()))
					{
						continue;
					}
					if (bot.isInParty() && AiBotManager.getInstance().isBot(bot.getParty().getLeader()))
					{
						bot.getParty().removePartyMember(bot, PartyMessageType.NONE);
					}
					if (!bot.isInParty())
					{
						if (party == null)
						{
							party = new Party(player, resolveLootType(getConfig(player.getObjectId()).partyLoot));
							player.setParty(party);
						}
						if (party.getMemberCount() < 9)
						{
							bot.joinParty(party);
						}
					}
				}
				if (player.isInParty())
				{
					player.sendMessage("Your offline farm party (" + player.getParty().getMemberCount() + " members) is with you in the Farm Instance!");
				}
			}
			else
			{
				for (Integer botId : prevBots)
				{
					final Player bot = World.getPlayer(botId);
					if ((bot == null) || !bot.isOnline())
					{
						continue;
					}
					if (bot.isInParty() && AiBotManager.getInstance().isBot(bot.getParty().getLeader()))
					{
						bot.getParty().removePartyMember(bot, PartyMessageType.NONE);
					}
					if (bot.getInstanceId() > 0)
					{
						bot.setInstanceId(0);
						bot.teleToLocation(SAFE_TOWN_FALLBACK, 0, 80);
						bot.onTeleported();
					}
				}
			}
		}
		final CharFarmConfig loginCfg = getConfig(charId);
		applyAutoPlayPrefs(player, loginCfg);
		if (loginCfg.ownCharsFirst)
		{
			assembleOwnParty(player, loginCfg);
		}
	}
	
	private void onPlayerLogout(OnPlayerLogout event)
	{
		final Player player = event.getPlayer();
		if (isWatched(player) && !player.isOfflinePlay())
		{
			_lastRealLogout.put(player.getObjectId(), System.currentTimeMillis());
		}
	}
	
	private void tick()
	{
		try
		{
			final boolean saveTick = (_tickCounter.incrementAndGet() % 4) == 0;
			final long now = System.currentTimeMillis();
			
			final Set<Integer> rawIds = new LinkedHashSet<>(MANAGED_CHAR_IDS);
			for (String name : KEPT_CHARACTERS)
			{
				final int charId = CharInfoTable.getInstance().getIdByName(name);
				if (charId > 0)
				{
					rawIds.add(charId);
				}
			}
			// Leaders with highest priority (active leader > ownCharsFirst+savedParty > ownCharsFirst) tick first so they reclaim own party members before followers open solo instances.
			final List<Integer> ids = new ArrayList<>(rawIds);
			ids.sort((a, b) ->
			{
				final CharFarmConfig ca = getConfig(a);
				final CharFarmConfig cb = getConfig(b);
				final int cmp = Integer.compare(leaderPriorityScore(b, cb), leaderPriorityScore(a, ca));
				return (cmp != 0) ? cmp : Integer.compare(a, b);
			});
			
			for (int charId : ids)
			{
				final Player existing = World.getPlayer(charId);
				if (existing == null)
				{
					final long lastLogout = _lastRealLogout.getOrDefault(charId, 0L);
					if ((now - lastLogout) < LOGOUT_GRACE_MS)
					{
						continue;
					}
					spawnOfflineKeeper(charId);
					continue;
				}
				
				// Real client player is logged in -> hands off.
				if (!existing.isOfflinePlay())
				{
					_lastZoneTier.remove(charId);
					_lastInstanceRoom.remove(charId);
					_lastInstanceDifficulty.remove(charId);
					continue;
				}
				
				maintainOfflinePlayer(existing, saveTick);
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AutoOfflineKeeper: Error in watchdog tick", e);
		}
	}
	
	public static Player spawnOfflineKeeper(int charId)
	{
		try
		{
			final Player player = Player.load(charId);
			if (player == null)
			{
				return null;
			}
			
			player.setOnlineStatus(true, false);
			player.spawnMe(player.getX(), player.getY(), player.getZ());
			player.setOfflinePlay(true);
			player.setOnlineStatus(true, true);
			player.restoreEffects();
			player.setRunning();
			
			if (OfflinePlayConfig.OFFLINE_PLAY_SET_NAME_COLOR)
			{
				player.getAppearance().setNameColor(OfflinePlayConfig.OFFLINE_PLAY_NAME_COLOR);
			}
			
			if (player.isDead())
			{
				player.doRevive();
				player.setCurrentHpMp(player.getMaxHp(), player.getMaxMp());
				player.setCurrentCp(player.getMaxCp());
			}
			
			if (PlayerConfig.AUTO_LEARN_SKILLS)
			{
				player.giveAvailableSkills(PlayerConfig.AUTO_LEARN_FS_SKILLS, true, PlayerConfig.AUTO_LEARN_SKILLS_WITHOUT_ITEMS);
			}
			
			final CharFarmConfig cfg = getConfig(charId);
			PassiveBuffManager.getInstance().ensurePassiveBuffs(player);
			applyAutoPlayPrefs(player, cfg);
			if (player.getVariables().getBoolean("EXPOFF", false))
			{
				player.disableExpGain();
			}
			if (!cfg.paused && !isGlobalDefaultPaused(player))
			{
				ensureFarmingSetupStatic(player, cfg);
			}
			LOGGER.info("AutoOfflineKeeper: Spawned offline player " + player.getName() + " (Lv." + player.getLevel() + ", paused=" + cfg.paused + ").");
			return player;
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "AutoOfflineKeeper: Failed to spawn offline character id " + charId, e);
			return null;
		}
	}
	
	private static boolean isGlobalDefaultPaused(Player p)
	{
		for (String k : KEPT_CHARACTERS)
		{
			if (k.equalsIgnoreCase(p.getName()))
			{
				return PAUSED;
			}
		}
		return false;
	}
	
	private void maintainOfflinePlayer(Player player, boolean saveTick)
	{
		final CharFarmConfig cfg = getConfig(player.getObjectId());
		if (player.isDead())
		{
			player.doRevive();
			player.setCurrentHpMp(player.getMaxHp(), player.getMaxMp());
			player.setCurrentCp(player.getMaxCp());
			PassiveBuffManager.getInstance().ensurePassiveBuffs(player);
			if (player.getInstanceId() == 0)
			{
				relocateToZone(player, getZoneTier(player.getLevel()));
			}
		}
		
		if (!cfg.paused && !isGlobalDefaultPaused(player))
		{
			ensureFarmingSetup(player, cfg);
		}
		
		if (saveTick)
		{
			player.storeMe();
		}
	}
	
	public static void applyAutoPlayPrefs(Player player, CharFarmConfig cfg)
	{
		if ((player == null) || (cfg == null))
		{
			return;
		}
		player.getAutoPlaySettings().setPickup(cfg.pickup);
		player.getAutoPlaySettings().setShortRange(cfg.shortRange);
		player.getAutoPlaySettings().setRespectfulHunting(cfg.respectful);
		player.getAutoPlaySettings().setNoMove(cfg.noMove);
		player.getAutoPlaySettings().setAutoPotionPercent(Math.max(0, Math.min(95, cfg.autoPotionPercent)));
		// Target mode 1 (monsters) skips raid bosses, so inside a raid room use 0 (any NPC).
		player.getAutoPlaySettings().setNextTargetMode(isInRaidInstance(player) ? 0 : Math.max(0, Math.min(3, cfg.nextTargetMode)));
		
		final List<Integer> autoSkills = player.getAutoUseSettings().getAutoSkills();
		autoSkills.removeIf(sid -> isAutoSkillDisabled(player, cfg, sid));
		for (int sid : cfg.enabledAutoSkills)
		{
			if (!isAutoSkillDisabled(player, cfg, sid) && !autoSkills.contains(sid))
			{
				final Skill sk = player.getKnownSkill(sid);
				if ((sk != null) && sk.isActive())
				{
					autoSkills.add(sid);
				}
			}
		}
		if (cfg.enabledAutoSkills.isEmpty())
		{
			for (Integer sid : player.getVariables().getIntegerList(PlayerVariables.AUTO_USE_SKILLS))
			{
				if ((sid != null) && !isAutoSkillDisabled(player, cfg, sid) && !autoSkills.contains(sid))
				{
					final Skill sk = player.getKnownSkill(sid);
					if ((sk != null) && sk.isActive())
					{
						autoSkills.add(sid);
					}
				}
			}
		}
	}
	
	private static void ensureFarmingSetupStatic(Player player, CharFarmConfig cfg)
	{
		PassiveBuffManager.getInstance().ensurePassiveBuffs(player);
		if (PlayerConfig.AUTO_LEARN_SKILLS)
		{
			player.giveAvailableSkills(PlayerConfig.AUTO_LEARN_FS_SKILLS, true, PlayerConfig.AUTO_LEARN_SKILLS_WITHOUT_ITEMS);
		}
		
		applyAutoPlayPrefs(player, cfg);
		// Spoil (254, dwarven spoiler line only): auto-cast unless manually disabled.
		if ((player.getKnownSkill(254) != null) && !isAutoSkillDisabled(player, cfg, 254) && !player.getAutoUseSettings().getAutoSkills().contains(254))
		{
			player.getAutoUseSettings().getAutoSkills().add(254);
		}
		// Festive Sweeper (444, mass sweep): auto-cast unless manually disabled.
		if ((player.getKnownSkill(444) != null) && !isAutoSkillDisabled(player, cfg, 444) && !player.getAutoUseSettings().getAutoSkills().contains(444))
		{
			player.getAutoUseSettings().getAutoSkills().add(444);
		}
		
		if (player.isMageClass())
		{
			final List<Integer> autoSkills = player.getAutoUseSettings().getAutoSkills();
			for (Skill sk : player.getAllSkills())
			{
				if ((sk != null) && sk.isActive() && !sk.isToggle() && !sk.isAOE() && !sk.isSuicideAttack() && sk.isDamage() && !isAutoSkillDisabled(player, cfg, sk.getId()) && !autoSkills.contains(sk.getId()))
				{
					autoSkills.add(sk.getId());
				}
			}
			if (autoSkills.isEmpty() && !player.getAutoUseSettings().getAutoActions().contains(AUTO_ATTACK_ACTION_ID))
			{
				player.getAutoUseSettings().getAutoActions().add(Integer.valueOf(AUTO_ATTACK_ACTION_ID));
			}
			final Item weapon = player.getActiveWeaponInstance();
			final CrystalType grade = (weapon != null) ? weapon.getTemplate().getCrystalType() : CrystalType.NONE;
			final int bssId;
			switch (grade)
			{
				case D: bssId = 3948; break;
				case C: bssId = 3949; break;
				case B: bssId = 3950; break;
				case A: bssId = 3951; break;
				case S: bssId = 3952; break;
				default: bssId = 3947; break;
			}
			if (player.getInventory().getInventoryItemCount(bssId, -1) > 0)
			{
				if (!player.getAutoSoulShot().contains(bssId))
				{
					player.addAutoSoulShot(bssId);
				}
				player.rechargeShots(false, true);
			}
		}
		else
		{
			if (!player.getAutoUseSettings().getAutoActions().contains(AUTO_ATTACK_ACTION_ID))
			{
				player.getAutoUseSettings().getAutoActions().add(Integer.valueOf(AUTO_ATTACK_ACTION_ID));
			}
			final Item weapon = player.getActiveWeaponInstance();
			final CrystalType grade = (weapon != null) ? weapon.getTemplate().getCrystalType() : CrystalType.NONE;
			final int shotId;
			switch (grade)
			{
				case D: shotId = 1463; break;
				case C: shotId = 1464; break;
				case B: shotId = 1465; break;
				case A: shotId = 1466; break;
				case S: shotId = 1467; break;
				default: shotId = 1835; break;
			}
			if (player.getInventory().getInventoryItemCount(shotId, -1) > 0)
			{
				if (!player.getAutoSoulShot().contains(shotId))
				{
					player.addAutoSoulShot(shotId);
				}
				player.rechargeShots(true, false);
			}
		}
		
		if (!player.isAutoPlaying())
		{
			AutoPlayTaskManager.getInstance().startAutoPlay(player);
			AutoUseTaskManager.getInstance().startAutoUseTask(player);
		}
		if (AutoPotionsConfig.AUTO_POTIONS_ENABLED && !AutoPotionTaskManager.getInstance().hasPlayer(player))
		{
			AutoPotionTaskManager.getInstance().add(player);
		}
	}
	
	private static Object readWorldField(int instId, String fieldName)
	{
		if (instId <= 0)
		{
			return null;
		}
		final Object world = InstanceManager.getInstance().getWorld(instId);
		if ((world == null) || !world.getClass().getSimpleName().contains("Farm"))
		{
			return null;
		}
		Class<?> c = world.getClass();
		while (c != null)
		{
			try
			{
				final Field f = c.getDeclaredField(fieldName);
				f.setAccessible(true);
				return f.get(world);
			}
			catch (NoSuchFieldException e)
			{
				c = c.getSuperclass();
			}
			catch (Exception e)
			{
				return null;
			}
		}
		return null;
	}
	
	private static int getActualFarmRoom(int instId)
	{
		final Object v = readWorldField(instId, "level");
		return (v instanceof Integer) ? ((Integer) v).intValue() : 0;
	}
	
	private static String getActualFarmDiff(int instId)
	{
		final Object v = readWorldField(instId, "difficulty");
		return (v instanceof Enum<?>) ? ((Enum<?>) v).name().toLowerCase(Locale.ROOT) : null;
	}
	
	/**
	 * True when the player stands in a RaidInstance room (.rb), whose world class is named RaidWorld.
	 */
	public static boolean isInRaidInstance(Player player)
	{
		final int instId = (player == null) ? 0 : player.getInstanceId();
		if (instId <= 0)
		{
			return false;
		}
		final Object world = InstanceManager.getInstance().getWorld(instId);
		return (world != null) && world.getClass().getSimpleName().contains("Raid");
	}
	
	/**
	 * Party bots hunt monsters only (mode 1), which ignores raid bosses: switch them to mode 0 inside the raid room and back outside.
	 */
	public static void syncRaidTargetMode(Player player)
	{
		final boolean inRaid = isInRaidInstance(player);
		final CharFarmConfig cfg = getConfig(player.getObjectId());
		player.getAutoPlaySettings().setNextTargetMode(inRaid ? 0 : Math.max(0, Math.min(3, cfg.nextTargetMode)));
		final Party party = player.getParty();
		if (party == null)
		{
			return;
		}
		for (Player member : party.getMembers())
		{
			if ((member == null) || (member == player) || !AiBotManager.getInstance().isBot(member))
			{
				continue;
			}
			final boolean memberInRaid = inRaid && (member.getInstanceId() == player.getInstanceId());
			final int want = memberInRaid ? 0 : 1;
			if (member.getAutoPlaySettings().getNextTargetMode() != want)
			{
				member.getAutoPlaySettings().setNextTargetMode(want);
				member.setTarget(null);
			}
		}
	}
	
	private void ensureFarmingSetup(Player player, CharFarmConfig cfg)
	{
		if ("open".equalsIgnoreCase(cfg.farmMode))
		{
			// The open world has no monsters (WorldSpawnPurge): farm in instances.
			cfg.farmMode = "auto";
		}
		ensureFarmingSetupStatic(player, cfg);
		syncRaidTargetMode(player);
		if (isInRaidInstance(player))
		{
			// The raid room is managed by RaidInstance: no party refill, no farm-room or hunting-zone moves until it ends.
			return;
		}
		final Party joined = player.getParty();
		if ("open".equalsIgnoreCase(cfg.farmMode) && (joined != null) && !joined.isLeader(player) && (joined.getLeader() != null) && !AiBotManager.getInstance().isBot(joined.getLeader()) && (joined.getLeader().getInstanceId() > 0))
		{
			// Set to farm in the open world while the leader farms a room: leave, or the leader pulls us back in every tick.
			joined.removePartyMember(player, PartyMessageType.LEFT);
		}
		final Party curParty = player.getParty();
		final boolean isActiveLeader = (curParty != null) && curParty.isLeader(player) && (curParty.getMemberCount() > 1);
		if (!isActiveLeader && isReservedByOwnLeader(player.getObjectId()))
		{
			final boolean inRealLeaderParty = (curParty != null) && !curParty.isLeader(player) && (curParty.getLeader() != null) && !AiBotManager.getInstance().isBot(curParty.getLeader());
			if (!inRealLeaderParty)
			{
				// Wait for the saved own-party leader to assemble us instead of opening a separate instance/bot party.
				return;
			}
		}
		ensureParty(player, cfg);
		final Party ledBy = player.getParty();
		if ((ledBy != null) && !ledBy.isLeader(player) && (ledBy.getLeader() != null) && !AiBotManager.getInstance().isBot(ledBy.getLeader()))
		{
			// Invited into a real character's party: follow the leader (who pulls members into its farm room) instead of opening our own.
			if (isInRiftVoid(player))
			{
				player.teleToLocation(SAFE_TOWN_FALLBACK, 0, 80);
				player.onTeleported();
			}
			return;
		}
		
		final int partySize = (player.getParty() == null) ? 1 : player.getParty().getMemberCount();
		final String prefDiff = cfg.prefDiff;
		final String desiredDiff = ("easy".equalsIgnoreCase(prefDiff) || "normal".equalsIgnoreCase(prefDiff) || "hard".equalsIgnoreCase(prefDiff) || "mega_hard".equalsIgnoreCase(prefDiff))
			? prefDiff.toLowerCase()
			: ((partySize >= MIN_PARTY_FOR_HARD) ? INSTANCE_DIFFICULTY_PARTY : ((partySize > 1) ? INSTANCE_DIFFICULTY_SMALL_PARTY : INSTANCE_DIFFICULTY_SOLO));
		final int desiredRoom;
		if ("open".equalsIgnoreCase(cfg.farmMode))
		{
			desiredRoom = 0;
		}
		else if (cfg.prefRoom > 0)
		{
			desiredRoom = cfg.prefRoom;
		}
		else
		{
			final int autoRoom = getFarmInstanceRoomLevel(player.getLevel());
			desiredRoom = ("instance".equalsIgnoreCase(cfg.farmMode) && (autoRoom == 0)) ? 80 : autoRoom;
		}
		
		final int instId = player.getInstanceId();
		final boolean inLiveInstance = (instId > 0) && (InstanceManager.getInstance().getInstance(instId) != null);
		
		if (desiredRoom > 0)
		{
			if (inLiveInstance)
			{
				final int actualRoom = getActualFarmRoom(instId);
				final String actualDiff = getActualFarmDiff(instId);
				final Integer openedRoom = (actualRoom > 0) ? Integer.valueOf(actualRoom) : _lastInstanceRoom.get(player.getObjectId());
				final String openedDiff = (actualDiff != null) ? actualDiff : _lastInstanceDifficulty.get(player.getObjectId());
				final boolean needRoomChange = ((openedRoom != null) && (openedRoom.intValue() != desiredRoom)) || ((openedDiff != null) && !openedDiff.equalsIgnoreCase(desiredDiff));
				if (needRoomChange)
				{
					final IVoicedCommandHandler instHandler = VoicedCommandHandler.getInstance().getHandler("instance");
					if (instHandler != null)
					{
						instHandler.onCommand("instance", player, "close");
					}
					_lastInstanceRoom.remove(player.getObjectId());
					_lastInstanceDifficulty.remove(player.getObjectId());
					enterFarmInstance(player, desiredRoom, desiredDiff);
				}
				else
				{
					if (actualRoom > 0)
					{
						_lastInstanceRoom.put(player.getObjectId(), Integer.valueOf(actualRoom));
					}
					if (actualDiff != null)
					{
						_lastInstanceDifficulty.put(player.getObjectId(), actualDiff);
					}
					pullMissingPartyMembers(player);
				}
			}
			else
			{
				if (isInRiftVoid(player))
				{
					relocateToZone(player, getZoneTier(player.getLevel()));
				}
				enterFarmInstance(player, desiredRoom, desiredDiff);
				if (player.getInstanceId() == 0)
				{
					ensureOpenWorldZone(player, cfg);
				}
			}
		}
		else
		{
			if (inLiveInstance && (_lastInstanceRoom.remove(player.getObjectId()) != null))
			{
				_lastInstanceDifficulty.remove(player.getObjectId());
				final IVoicedCommandHandler instHandler = VoicedCommandHandler.getInstance().getHandler("instance");
				if (instHandler != null)
				{
					instHandler.onCommand("instance", player, "close");
				}
			}
			ensureOpenWorldZone(player, cfg);
		}
	}
	
	private void ensureParty(Player player, CharFarmConfig cfg)
	{
		Party party = player.getParty();
		if ((party != null) && !party.isLeader(player))
		{
			return;
		}
		if (cfg.ownCharsFirst)
		{
			assembleOwnParty(player, cfg);
			party = player.getParty();
		}
		if (!cfg.autoParty)
		{
			return;
		}
		if (party != null)
		{
			applyPartyLoot(party, resolveLootType(cfg.partyLoot));
		}
		
		if (party != null)
		{
			for (Player member : new ArrayList<>(party.getMembers()))
			{
				if ((member == null) || (member == player) || !AiBotManager.getInstance().isBot(member) || AiBotManager.getInstance().isTempBot(member))
				{
					continue;
				}
				if (!member.isOnline() || (Math.abs(member.getLevel() - player.getLevel()) > MAX_PARTY_LEVEL_GAP))
				{
					if (member.getInstanceId() > 0)
					{
						member.setInstanceId(0);
						member.teleToLocation(SAFE_TOWN_FALLBACK, 0, 80);
						member.onTeleported();
					}
					party.removePartyMember(member, PartyMessageType.NONE);
				}
			}
			party = player.getParty();
		}
		
		final int targetSize = Math.max(1, Math.min(9, cfg.targetPartySize));
		int currentSize = (party == null) ? 1 : party.getMemberCount();
		int healerCount = countPartyHealers(party);
		
		if (currentSize < targetSize)
		{
			final Party currentParty = party;
			final List<Player> candidates = new ArrayList<>();
			for (Player bot : AiBotManager.getInstance().getBots())
			{
				if ((bot == null) || !bot.isOnline() || bot.isDead() || bot.isInStoreMode() || AiBotManager.getInstance().isTempBot(bot))
				{
					continue;
				}
				if (Math.abs(bot.getLevel() - player.getLevel()) > MAX_PARTY_LEVEL_GAP)
				{
					continue;
				}
				if ((bot.getInstanceId() != 0) && (bot.getInstanceId() != player.getInstanceId()))
				{
					continue;
				}
				if (bot.isInParty())
				{
					final Party botParty = bot.getParty();
					if ((botParty == currentParty) || !AiBotManager.getInstance().isBot(botParty.getLeader()))
					{
						continue;
					}
				}
				candidates.add(bot);
			}
			
			candidates.sort(Comparator.comparingInt(b -> Math.abs(b.getLevel() - player.getLevel())));
			
			final List<Player> recruited = new ArrayList<>();
			for (Player bot : candidates)
			{
				if ((currentSize >= targetSize) || (healerCount >= MAX_PARTY_HEALERS))
				{
					break;
				}
				if (hasHealSkill(bot))
				{
					recruited.add(bot);
					healerCount++;
					currentSize++;
				}
			}
			for (Player bot : candidates)
			{
				if (currentSize >= targetSize)
				{
					break;
				}
				if (!recruited.contains(bot))
				{
					recruited.add(bot);
					currentSize++;
				}
			}
			
			for (Player bot : recruited)
			{
				if (bot.isInParty() && AiBotManager.getInstance().isBot(bot.getParty().getLeader()))
				{
					bot.getParty().removePartyMember(bot, PartyMessageType.NONE);
				}
				if (party == null)
				{
					party = new Party(player, resolveLootType(cfg.partyLoot));
					player.setParty(party);
				}
				bot.joinParty(party);
				if (bot.getParty() == party)
				{
					PassiveBuffManager.getInstance().ensurePassiveBuffs(bot);
				}
			}
		}
		
		party = player.getParty();
		if (party != null)
		{
			final Set<Integer> botIds = ConcurrentHashMap.newKeySet();
			for (Player member : party.getMembers())
			{
				if ((member != null) && AiBotManager.getInstance().isBot(member) && !AiBotManager.getInstance().isTempBot(member))
				{
					botIds.add(Integer.valueOf(member.getObjectId()));
				}
			}
			if (botIds.isEmpty())
			{
				_managedPartyBots.remove(player.getObjectId());
			}
			else
			{
				_managedPartyBots.put(player.getObjectId(), botIds);
			}
		}
		else
		{
			_managedPartyBots.remove(player.getObjectId());
		}
	}
	
	private void enterFarmInstance(Player player, int desiredRoom, String desiredDiff)
	{
		final IVoicedCommandHandler instHandler = VoicedCommandHandler.getInstance().getHandler("instance");
		if (instHandler == null)
		{
			return;
		}
		
		instHandler.onCommand("instance", player, "rejoin");
		if (player.getInstanceId() > 0)
		{
			final int actualRoom = getActualFarmRoom(player.getInstanceId());
			final String actualDiff = getActualFarmDiff(player.getInstanceId());
			if (((actualRoom > 0) && (actualRoom != desiredRoom)) || ((actualDiff != null) && !actualDiff.equalsIgnoreCase(desiredDiff)))
			{
				instHandler.onCommand("instance", player, "close");
			}
		}
		if (player.getInstanceId() == 0)
		{
			instHandler.onCommand("instance", player, "close");
			instHandler.onCommand("instance", player, "enter " + desiredRoom + " " + desiredDiff);
		}
		
		if (player.getInstanceId() > 0)
		{
			final int actualRoom = getActualFarmRoom(player.getInstanceId());
			final String actualDiff = getActualFarmDiff(player.getInstanceId());
			_lastInstanceRoom.put(player.getObjectId(), Integer.valueOf((actualRoom > 0) ? actualRoom : desiredRoom));
			_lastInstanceDifficulty.put(player.getObjectId(), (actualDiff != null) ? actualDiff : desiredDiff);
			_lastZoneTier.remove(player.getObjectId());
			pullMissingPartyMembers(player);
		}
	}
	
	private static void pullMissingPartyMembers(Player player)
	{
		final Party party = player.getParty();
		final int instId = player.getInstanceId();
		if ((party == null) || (instId <= 0))
		{
			return;
		}
		
		for (Player member : party.getMembers())
		{
			if ((member != null) && member.isOnline() && (member.getInstanceId() != instId) && !wantsOpenWorld(member))
			{
				final IVoicedCommandHandler instHandler = VoicedCommandHandler.getInstance().getHandler("instance");
				if (instHandler != null)
				{
					instHandler.onCommand("instance", player, "pull");
				}
				break;
			}
		}
	}
	
	private static boolean wantsOpenWorld(Player member)
	{
		final CharFarmConfig cfg = CHAR_CONFIGS.get(member.getObjectId());
		return (cfg != null) && MANAGED_CHAR_IDS.contains(member.getObjectId()) && "open".equalsIgnoreCase(cfg.farmMode);
	}
	
	private static boolean hasHealSkill(Player p)
	{
		if (p == null)
		{
			return false;
		}
		for (Skill skill : p.getAllSkills())
		{
			if ((skill != null) && skill.isActive() && !skill.isToggle() && skill.hasEffectType(EffectType.HEAL))
			{
				return true;
			}
		}
		return false;
	}
	
	private static int countPartyHealers(Party party)
	{
		if (party == null)
		{
			return 0;
		}
		int count = 0;
		for (Player member : party.getMembers())
		{
			if (hasHealSkill(member))
			{
				count++;
			}
		}
		return count;
	}
	
	public static long resolveOwnerTgId(int charId, Player player)
	{
		if (player != null)
		{
			final long bridgeTg = TelegramBridge.ownerTgId(player);
			if (bridgeTg > 0)
			{
				return bridgeTg;
			}
			final String acc = player.getAccountName();
			if ((acc != null) && acc.startsWith("tg_"))
			{
				try
				{
					return Long.parseLong(acc.substring(3));
				}
				catch (Exception ignored)
				{
				}
			}
		}
		final CharFarmConfig cfg = CHAR_CONFIGS.get(charId);
		return (cfg != null) ? cfg.tgId : 0L;
	}
	
	public static boolean isSameOwner(Player a, Player b)
	{
		if ((a == null) || (b == null) || (a == b))
		{
			return false;
		}
		final long ta = resolveOwnerTgId(a.getObjectId(), a);
		final long tb = resolveOwnerTgId(b.getObjectId(), b);
		if ((ta > 0) && (ta == tb))
		{
			return true;
		}
		final String aa = a.getAccountName();
		final String ab = b.getAccountName();
		return (aa != null) && !aa.isEmpty() && aa.equalsIgnoreCase(ab);
	}
	
	private static boolean isInLogoutGrace(int charId)
	{
		final long lastLogout = _lastRealLogout.getOrDefault(charId, 0L);
		return (System.currentTimeMillis() - lastLogout) < LOGOUT_GRACE_MS;
	}
	
	private static int leaderPriorityScore(int charId, CharFarmConfig cfg)
	{
		if ((cfg == null) || !cfg.ownCharsFirst || cfg.paused)
		{
			return 0;
		}
		int score = 1;
		if (!cfg.savedPartyMembers.isEmpty())
		{
			score += 2;
		}
		final Player p = World.getPlayer(charId);
		if (p != null)
		{
			final Party party = p.getParty();
			if ((party != null) && party.isLeader(p) && (party.getMemberCount() > 1))
			{
				score += 4;
			}
		}
		return score;
	}
	
	private static boolean hasHigherLeaderPriority(int candidateLeaderId, CharFarmConfig candCfg, int otherId, CharFarmConfig otherCfg)
	{
		final int scA = leaderPriorityScore(candidateLeaderId, candCfg);
		final int scB = leaderPriorityScore(otherId, otherCfg);
		if (scA != scB)
		{
			return scA > scB;
		}
		return candidateLeaderId < otherId;
	}
	
	private static boolean isReservedByOwnLeader(int charId)
	{
		final CharFarmConfig myCfg = CHAR_CONFIGS.get(charId);
		for (Map.Entry<Integer, CharFarmConfig> e : CHAR_CONFIGS.entrySet())
		{
			final int leaderId = e.getKey().intValue();
			if (leaderId == charId)
			{
				continue;
			}
			final CharFarmConfig lcfg = e.getValue();
			if (lcfg.ownCharsFirst && !lcfg.paused && !lcfg.excludedOwnIds.contains(charId) && lcfg.savedPartyMembers.contains(charId)
				&& hasHigherLeaderPriority(leaderId, lcfg, charId, myCfg))
			{
				return true;
			}
		}
		return false;
	}
	
	private static boolean isOwnPartyLeaderPriority(Player cand)
	{
		if (cand == null)
		{
			return false;
		}
		final CharFarmConfig ccfg = CHAR_CONFIGS.get(cand.getObjectId());
		if ((ccfg == null) || !ccfg.ownCharsFirst)
		{
			return false;
		}
		final Party cp = cand.getParty();
		return (cp != null) && cp.isLeader(cand) && (cp.getMemberCount() > 1);
	}
	
	public static int assembleOwnParty(Player leader, CharFarmConfig cfg)
	{
		if ((leader == null) || !leader.isOnline() || (cfg == null) || !cfg.ownCharsFirst)
		{
			return 0;
		}
		Party party = leader.getParty();
		if ((party != null) && !party.isLeader(leader))
		{
			return 0;
		}
		
		final int baseTarget = cfg.autoParty ? Math.max(1, Math.min(9, cfg.targetPartySize)) : 9;
		final int maxSize = Math.min(9, Math.max(baseTarget, cfg.savedPartyMembers.size() + 1));
		final long myTg = resolveOwnerTgId(leader.getObjectId(), leader);
		
		final List<Player> ordered = new ArrayList<>();
		final Set<Integer> seen = new LinkedHashSet<>();
		seen.add(leader.getObjectId());
		
		// 1. Saved own party members first (spawn offline keepers if restoring after server restart).
		for (Integer cidObj : cfg.savedPartyMembers)
		{
			final int cid = cidObj.intValue();
			if (seen.contains(cid) || cfg.excludedOwnIds.contains(cid))
			{
				continue;
			}
			seen.add(cid);
			Player cand = World.getPlayer(cid);
			if ((cand == null) && !isInLogoutGrace(cid))
			{
				cand = spawnOfflineKeeper(cid);
			}
			if (cand != null)
			{
				ordered.add(cand);
			}
		}
		
		// 2. Other online players of the same owner.
		for (Player cand : World.getPlayers())
		{
			if ((cand == null) || !cand.isOnline() || seen.contains(cand.getObjectId()) || cfg.excludedOwnIds.contains(cand.getObjectId()))
			{
				continue;
			}
			if (AiBotManager.getInstance().isBot(cand) || !isSameOwner(leader, cand))
			{
				continue;
			}
			seen.add(cand.getObjectId());
			ordered.add(cand);
		}
		
		// 3. Other non-paused managed characters of the same owner (spawn offline keeper if needed).
		if (myTg > 0)
		{
			for (Map.Entry<Integer, CharFarmConfig> e : CHAR_CONFIGS.entrySet())
			{
				final int cid = e.getKey().intValue();
				if (seen.contains(cid) || cfg.excludedOwnIds.contains(cid))
				{
					continue;
				}
				final CharFarmConfig ccfg = e.getValue();
				if (ccfg.paused || (resolveOwnerTgId(cid, World.getPlayer(cid)) != myTg))
				{
					continue;
				}
				seen.add(cid);
				Player cand = World.getPlayer(cid);
				if ((cand == null) && !isInLogoutGrace(cid))
				{
					cand = spawnOfflineKeeper(cid);
				}
				if (cand != null)
				{
					ordered.add(cand);
				}
			}
		}
		
		boolean savedChanged = false;
		if (party != null)
		{
			for (Player existing : party.getMembers())
			{
				if ((existing != null) && (existing != leader) && isSameOwner(leader, existing))
				{
					if (cfg.savedPartyMembers.add(existing.getObjectId()))
					{
						savedChanged = true;
					}
				}
			}
		}
		
		for (Player cand : ordered)
		{
			if ((cand == null) || !cand.isOnline() || cand.isDead() || cand.isInStoreMode() || cand.isInOlympiadMode())
			{
				continue;
			}
			party = leader.getParty();
			if (cand.getParty() != null)
			{
				if (cand.getParty() == party)
				{
					if (cfg.savedPartyMembers.add(cand.getObjectId()))
					{
						savedChanged = true;
					}
					continue;
				}
				final Player oldLeader = cand.getParty().getLeader();
				// Do not steal from another real player's party or an active ownCharsFirst leader party.
				if ((oldLeader != null) && (oldLeader != cand) && !AiBotManager.getInstance().isBot(oldLeader))
				{
					continue;
				}
			}
			if (isOwnPartyLeaderPriority(cand))
			{
				continue;
			}
			if ((party != null) && (party.getMemberCount() >= maxSize))
			{
				// Make room by dismissing one AI bot.
				Player botToKick = null;
				for (Player m : party.getMembers())
				{
					if ((m != null) && (m != leader) && AiBotManager.getInstance().isBot(m))
					{
						botToKick = m;
						break;
					}
				}
				if (botToKick == null)
				{
					break;
				}
				if (botToKick.getInstanceId() > 0)
				{
					botToKick.setInstanceId(0);
					botToKick.teleToLocation(SAFE_TOWN_FALLBACK, 0, 80);
					botToKick.onTeleported();
				}
				party.removePartyMember(botToKick, PartyMessageType.NONE);
			}
			if (cand.isInParty())
			{
				cand.getParty().removePartyMember(cand, PartyMessageType.NONE);
			}
			if ((cand.getInstanceId() > 0) && (cand.getInstanceId() != leader.getInstanceId()) && !isInRaidInstance(cand))
			{
				final IVoicedCommandHandler instHandler = VoicedCommandHandler.getInstance().getHandler("instance");
				if (instHandler != null)
				{
					instHandler.onCommand("instance", cand, "close");
				}
			}
			if (party == null)
			{
				party = new Party(leader, resolveLootType(cfg.partyLoot));
				leader.setParty(party);
			}
			cand.joinParty(party);
			if (cand.getParty() == party)
			{
				PassiveBuffManager.getInstance().ensurePassiveBuffs(cand);
				if (cfg.savedPartyMembers.add(cand.getObjectId()))
				{
					savedChanged = true;
				}
				if (leader.getInstanceId() > 0)
				{
					pullMissingPartyMembers(leader);
				}
				else if ((cand.getInstanceId() != 0) || !cand.isInsideRadius3D(leader, 1500))
				{
					cand.setInstanceId(0);
					cand.teleToLocation(leader.getLocation(), 0, 60);
					cand.onTeleported();
				}
			}
		}
		
		if (savedChanged)
		{
			saveConfig(leader.getObjectId(), myTg, cfg);
		}
		
		party = leader.getParty();
		if (party == null)
		{
			return 0;
		}
		int ownCount = 0;
		for (Player m : party.getMembers())
		{
			if ((m != null) && (m != leader) && isSameOwner(leader, m))
			{
				ownCount++;
			}
		}
		return ownCount;
	}
	
	private void ensureOpenWorldZone(Player player, CharFarmConfig cfg)
	{
		final int prefTier = cfg.prefTier;
		final int desiredTier = ((prefTier >= 0) && (prefTier < HUNTING_ZONES.length)) ? prefTier : getZoneTier(player.getLevel());
		final Integer currentTier = _lastZoneTier.get(player.getObjectId());
		final boolean needTierChange = (currentTier == null) || (currentTier.intValue() != desiredTier);
		
		if (player.isInsideZone(ZoneId.PEACE) || isInRiftVoid(player) || needTierChange || !hasLiveMonsterNearby(player))
		{
			relocateToZone(player, desiredTier);
		}
	}
	
	private static boolean isInRiftVoid(Player player)
	{
		return (player.getInstanceId() == 0) && (player.getX() < -105000) && (player.getY() < -175000);
	}
	
	public static int getFarmInstanceRoomLevel(int level)
	{
		final int room = ((level + 2) / 5) * 5;
		return Math.max(5, Math.min(80, room));
	}
	
	private void relocateToZone(Player player, int tier)
	{
		final Location loc = HUNTING_ZONES[Math.max(0, Math.min(HUNTING_ZONES.length - 1, tier))];
		player.abortAttack();
		player.abortCast();
		player.setTarget(null);
		player.setInstanceId(0);
		player.teleToLocation(loc, 0, 80);
		player.onTeleported();
		_lastZoneTier.put(player.getObjectId(), Integer.valueOf(tier));
	}
	
	private static boolean hasLiveMonsterNearby(Player player)
	{
		final boolean[] found = { false };
		World.forEachVisibleObjectInRange(player, Monster.class, 2500, m ->
		{
			if ((m != null) && !m.isDead() && !m.isRaid())
			{
				found[0] = true;
			}
		});
		return found[0];
	}
	
	public static int getZoneTier(int level)
	{
		if (level < 15) return 0;
		if (level < 20) return 1;
		if (level < 28) return 2;
		if (level < 35) return 3;
		if (level < 43) return 4;
		if (level < 53) return 5;
		if (level < 62) return 6;
		if (level < 71) return 7;
		return 8;
	}
	
	public static void main(String[] args)
	{
		new AutoOfflineKeeper();
	}
}
