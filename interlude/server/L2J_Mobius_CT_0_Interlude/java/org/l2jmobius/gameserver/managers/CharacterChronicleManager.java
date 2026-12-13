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
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.entity.actor.Attackable;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;
import org.l2jmobius.gameserver.entity.item.holders.ItemHolder;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.mechanics.events.Containers;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDeath;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.OnPlayerLevelChanged;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;

/**
 * Tracks persistent RPG Passport &amp; Character Chronicle biography data:<br>
 * mobs/champions/raids killed, best drop, max enchant, deaths &amp; nemesis killers, and milestone timeline events.
 */
public class CharacterChronicleManager
{
	private static final Logger LOGGER = Logger.getLogger(CharacterChronicleManager.class.getName());
	private static final DateTimeFormatter EVENT_DATE_FMT = DateTimeFormatter.ofPattern("dd.MM");
	private static final int MAX_EVENTS_PER_CHAR = 10;
	
	private static final String CREATE_MAIN_TABLE = "CREATE TABLE IF NOT EXISTS `character_chronicle` ("
		+ "`char_id` INT UNSIGNED NOT NULL PRIMARY KEY, "
		+ "`mobs_killed` BIGINT UNSIGNED NOT NULL DEFAULT 0, "
		+ "`champions_killed` INT UNSIGNED NOT NULL DEFAULT 0, "
		+ "`raids_killed` INT UNSIGNED NOT NULL DEFAULT 0, "
		+ "`deaths` INT UNSIGNED NOT NULL DEFAULT 0, "
		+ "`last_killer` VARCHAR(64) NOT NULL DEFAULT '', "
		+ "`best_drop_item_id` INT UNSIGNED NOT NULL DEFAULT 0, "
		+ "`best_drop_name` VARCHAR(96) NOT NULL DEFAULT '', "
		+ "`best_drop_icon` VARCHAR(96) NOT NULL DEFAULT '', "
		+ "`best_drop_count` BIGINT UNSIGNED NOT NULL DEFAULT 0, "
		+ "`best_drop_score` BIGINT UNSIGNED NOT NULL DEFAULT 0, "
		+ "`best_drop_from` VARCHAR(64) NOT NULL DEFAULT '', "
		+ "`max_enchant` TINYINT UNSIGNED NOT NULL DEFAULT 0, "
		+ "`max_enchant_item` VARCHAR(96) NOT NULL DEFAULT '', "
		+ "`max_enchant_icon` VARCHAR(96) NOT NULL DEFAULT ''"
		+ ")";
	
	private static final String CREATE_KILLERS_TABLE = "CREATE TABLE IF NOT EXISTS `character_chronicle_killers` ("
		+ "`char_id` INT UNSIGNED NOT NULL, "
		+ "`killer_name` VARCHAR(64) NOT NULL, "
		+ "`kill_count` INT UNSIGNED NOT NULL DEFAULT 1, "
		+ "PRIMARY KEY (`char_id`, `killer_name`)"
		+ ")";
	
	private static final String CREATE_EVENTS_TABLE = "CREATE TABLE IF NOT EXISTS `character_chronicle_events` ("
		+ "`id` INT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY, "
		+ "`char_id` INT UNSIGNED NOT NULL, "
		+ "`event_date` VARCHAR(16) NOT NULL, "
		+ "`event_text` VARCHAR(128) NOT NULL, "
		+ "INDEX `idx_char_id` (`char_id`, `id`)"
		+ ")";
	
	private static final String UPSERT_MAIN_SQL = "REPLACE INTO `character_chronicle` "
		+ "(`char_id`, `mobs_killed`, `champions_killed`, `raids_killed`, `deaths`, `last_killer`, "
		+ "`best_drop_item_id`, `best_drop_name`, `best_drop_icon`, `best_drop_count`, `best_drop_score`, `best_drop_from`, "
		+ "`max_enchant`, `max_enchant_item`, `max_enchant_icon`) "
		+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
	
	private static final String UPSERT_KILLER_SQL = "REPLACE INTO `character_chronicle_killers` (`char_id`, `killer_name`, `kill_count`) VALUES (?, ?, ?)";
	private static final String INSERT_EVENT_SQL = "INSERT INTO `character_chronicle_events` (`char_id`, `event_date`, `event_text`) VALUES (?, ?, ?)";
	
	public static final class ChronicleData
	{
		public long mobsKilled;
		public int championsKilled;
		public int raidsKilled;
		public int deaths;
		public String lastKiller = "";
		public int bestDropItemId;
		public String bestDropName = "";
		public String bestDropIcon = "";
		public long bestDropCount;
		public long bestDropScore;
		public String bestDropFrom = "";
		public int maxEnchant;
		public String maxEnchantItem = "";
		public String maxEnchantIcon = "";
		public volatile boolean dirty;
	}
	
	public static final class ChronicleEvent
	{
		public final String date;
		public final String text;
		
		ChronicleEvent(String date, String text)
		{
			this.date = date;
			this.text = text;
		}
	}
	
	private final Map<Integer, ChronicleData> _chronicles = new ConcurrentHashMap<>();
	private final Map<Integer, Map<String, Integer>> _killers = new ConcurrentHashMap<>();
	private final Map<Integer, Deque<ChronicleEvent>> _events = new ConcurrentHashMap<>();
	private volatile boolean _initialized = false;
	
	protected CharacterChronicleManager()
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
			st.execute(CREATE_MAIN_TABLE);
			st.execute(CREATE_KILLERS_TABLE);
			st.execute(CREATE_EVENTS_TABLE);
			
			try (ResultSet rs = st.executeQuery("SELECT * FROM `character_chronicle`"))
			{
				while (rs.next())
				{
					final int charId = rs.getInt("char_id");
					final ChronicleData d = new ChronicleData();
					d.mobsKilled = rs.getLong("mobs_killed");
					d.championsKilled = rs.getInt("champions_killed");
					d.raidsKilled = rs.getInt("raids_killed");
					d.deaths = rs.getInt("deaths");
					d.lastKiller = safeStr(rs.getString("last_killer"));
					d.bestDropItemId = rs.getInt("best_drop_item_id");
					d.bestDropName = safeStr(rs.getString("best_drop_name"));
					d.bestDropIcon = safeStr(rs.getString("best_drop_icon"));
					d.bestDropCount = rs.getLong("best_drop_count");
					d.bestDropScore = rs.getLong("best_drop_score");
					d.bestDropFrom = safeStr(rs.getString("best_drop_from"));
					d.maxEnchant = rs.getInt("max_enchant");
					d.maxEnchantItem = safeStr(rs.getString("max_enchant_item"));
					d.maxEnchantIcon = safeStr(rs.getString("max_enchant_icon"));
					_chronicles.put(charId, d);
				}
			}
			
			try (ResultSet rs = st.executeQuery("SELECT `char_id`, `killer_name`, `kill_count` FROM `character_chronicle_killers`"))
			{
				while (rs.next())
				{
					final int charId = rs.getInt("char_id");
					final String killer = safeStr(rs.getString("killer_name"));
					final int count = rs.getInt("kill_count");
					_killers.computeIfAbsent(charId, k -> new ConcurrentHashMap<>()).put(killer, count);
				}
			}
			
			try (ResultSet rs = st.executeQuery("SELECT `char_id`, `event_date`, `event_text` FROM `character_chronicle_events` ORDER BY `id` ASC"))
			{
				while (rs.next())
				{
					final int charId = rs.getInt("char_id");
					final String date = safeStr(rs.getString("event_date"));
					final String text = safeStr(rs.getString("event_text"));
					final Deque<ChronicleEvent> q = _events.computeIfAbsent(charId, k -> new ArrayDeque<>());
					synchronized (q)
					{
						q.addFirst(new ChronicleEvent(date, text));
						while (q.size() > MAX_EVENTS_PER_CHAR)
						{
							q.removeLast();
						}
					}
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "CharacterChronicleManager: Failed initializing DB tables.", e);
		}
		
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_CREATURE_DEATH, (Consumer<OnCreatureDeath>) this::onPlayerDeath, this));
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_PLAYER_LEVEL_CHANGED, (Consumer<OnPlayerLevelChanged>) this::onLevelChanged, this));
		ThreadPool.scheduleAtFixedRate(this::storeDirty, 60000L, 60000L);
		LOGGER.info("CharacterChronicleManager: Loaded " + _chronicles.size() + " character chronicle(s).");
	}
	
	private void onPlayerDeath(OnCreatureDeath event)
	{
		if ((event == null) || (event.getTarget() == null) || !event.getTarget().isPlayer())
		{
			return;
		}
		
		final Player victim = event.getTarget().asPlayer();
		final int charId = victim.getObjectId();
		final Creature attacker = event.getAttacker();
		String killerName = "Unknown";
		if (attacker != null)
		{
			if (attacker.isSummon() && (attacker.asPlayer() != null))
			{
				killerName = attacker.asPlayer().getName();
			}
			else if (attacker.getName() != null)
			{
				killerName = attacker.getName();
			}
		}
		killerName = truncate(killerName, 60);
		
		final ChronicleData data = _chronicles.computeIfAbsent(charId, k -> new ChronicleData());
		synchronized (data)
		{
			data.deaths++;
			data.lastKiller = killerName;
			data.dirty = true;
		}
		
		final Map<String, Integer> killerMap = _killers.computeIfAbsent(charId, k -> new ConcurrentHashMap<>());
		final int updatedCount = killerMap.merge(killerName, 1, Integer::sum);
		final String finalKiller = killerName;
		ThreadPool.execute(() -> saveKiller(charId, finalKiller, updatedCount));
		addEvent(charId, "Загинув від " + killerName);
	}
	
	private void onLevelChanged(OnPlayerLevelChanged event)
	{
		if ((event == null) || (event.getPlayer() == null))
		{
			return;
		}
		final int lvl = event.getNewLevel();
		if (event.getOldLevel() >= lvl)
		{
			return;
		}
		if ((lvl == 10) || (lvl == 20) || (lvl == 30) || (lvl == 40) || (lvl == 52) || (lvl == 61) || (lvl == 70) || (lvl == 76) || (lvl == 80))
		{
			addEvent(event.getPlayer().getObjectId(), "Досягнуто Lv." + lvl);
		}
	}
	
	public void onMobKill(Player player, Attackable mob)
	{
		if ((player == null) || (mob == null) || !mob.isMonster())
		{
			return;
		}
		
		final int charId = player.getObjectId();
		final ChronicleData data = _chronicles.computeIfAbsent(charId, k -> new ChronicleData());
		final long kills;
		synchronized (data)
		{
			data.mobsKilled++;
			if (mob.isChampion())
			{
				data.championsKilled++;
			}
			if (mob.isRaid())
			{
				data.raidsKilled++;
			}
			kills = data.mobsKilled;
			data.dirty = true;
		}
		
		if (mob.isRaid() && !mob.isRaidMinion())
		{
			addEvent(charId, "Повалено боса " + truncate(mob.getName(), 42));
		}
		else if ((kills == 100L) || (kills == 1000L) || (kills == 5000L) || (kills == 10000L) || (kills == 50000L))
		{
			addEvent(charId, "Вбито " + kills + " монстрів");
		}
	}
	
	public void onItemDrop(Player player, Attackable mob, ItemHolder drop)
	{
		if ((player == null) || (mob == null) || (drop == null) || (drop.getCount() <= 0))
		{
			return;
		}
		
		final ItemTemplate template = ItemData.getInstance().getTemplate(drop.getId());
		if ((template == null) || template.hasExImmediateEffect())
		{
			return; // Ignore herbs.
		}
		
		final long score = scoreDrop(template, drop.getCount());
		final int charId = player.getObjectId();
		final ChronicleData data = _chronicles.computeIfAbsent(charId, k -> new ChronicleData());
		boolean updated = false;
		synchronized (data)
		{
			if ((score > data.bestDropScore) || ((drop.getId() == data.bestDropItemId) && (drop.getCount() > data.bestDropCount)))
			{
				data.bestDropItemId = drop.getId();
				data.bestDropName = truncate(template.getName(), 92);
				data.bestDropIcon = normalizeIcon(template.getIcon());
				data.bestDropCount = drop.getCount();
				data.bestDropScore = score;
				data.bestDropFrom = truncate(mob.getName(), 60);
				data.dirty = true;
				updated = true;
			}
		}
		
		if (updated && (score >= 2_000_000L))
		{
			final String suffix = (drop.getCount() > 1) ? (" x" + drop.getCount()) : "";
			addEvent(charId, "Дроп: " + truncate(template.getName(), 50) + suffix);
		}
	}
	
	public void onEnchantSuccess(Player player, Item item)
	{
		if ((player == null) || (item == null) || (item.getEnchantLevel() <= 0))
		{
			return;
		}
		
		final int charId = player.getObjectId();
		final ChronicleData data = _chronicles.computeIfAbsent(charId, k -> new ChronicleData());
		final int ench = item.getEnchantLevel();
		boolean updated = false;
		synchronized (data)
		{
			if (ench > data.maxEnchant)
			{
				data.maxEnchant = ench;
				data.maxEnchantItem = truncate(item.getItemName(), 92);
				data.maxEnchantIcon = normalizeIcon(item.getTemplate().getIcon());
				data.dirty = true;
				updated = true;
			}
		}
		
		if (updated && (ench >= 3))
		{
			addEvent(charId, "Заточено " + truncate(item.getItemName(), 45) + " +" + ench);
		}
	}
	
	private static long scoreDrop(ItemTemplate template, long count)
	{
		final int id = template.getId();
		if (template.isWeapon() || template.isArmor())
		{
			return 10_000_000L + (template.getCrystalType().ordinal() * 5_000_000L) + Math.max(1L, template.getReferencePrice());
		}
		if (((id >= 6569) && (id <= 6578)) || ((id >= 8723) && (id <= 8762)) || (id == 6622))
		{
			return 8_000_000L + Math.max(1L, template.getReferencePrice());
		}
		if ((id == 729) || (id == 730) || (id == 947) || (id == 948) || (id == 951) || (id == 952) || (id == 955) || (id == 956) || (id == 959) || (id == 960) || (id == 6673))
		{
			return 2_000_000L + (count * 50_000L);
		}
		return Math.max(1L, template.getReferencePrice()) * count;
	}
	
	public ChronicleData getOrCreate(Player player)
	{
		if (player == null)
		{
			return new ChronicleData();
		}
		final ChronicleData data = _chronicles.computeIfAbsent(player.getObjectId(), k -> new ChronicleData());
		// Seed max enchant from current inventory if an item already exceeds recorded value.
		int invMax = 0;
		Item invBest = null;
		for (Item it : player.getInventory().getItems())
		{
			if ((it != null) && (it.getEnchantLevel() > invMax))
			{
				invMax = it.getEnchantLevel();
				invBest = it;
			}
		}
		if ((invBest != null) && (invMax > data.maxEnchant))
		{
			synchronized (data)
			{
				if (invMax > data.maxEnchant)
				{
					data.maxEnchant = invMax;
					data.maxEnchantItem = truncate(invBest.getItemName(), 92);
					data.maxEnchantIcon = normalizeIcon(invBest.getTemplate().getIcon());
					data.dirty = true;
				}
			}
		}
		return data;
	}
	
	public Map.Entry<String, Integer> getNemesis(int charId)
	{
		final Map<String, Integer> map = _killers.get(charId);
		if ((map == null) || map.isEmpty())
		{
			return null;
		}
		Map.Entry<String, Integer> best = null;
		for (Map.Entry<String, Integer> e : map.entrySet())
		{
			if ((best == null) || (e.getValue() > best.getValue()))
			{
				best = e;
			}
		}
		return best;
	}
	
	public List<ChronicleEvent> getRecentEvents(int charId, int limit)
	{
		final Deque<ChronicleEvent> q = _events.get(charId);
		if ((q == null) || q.isEmpty())
		{
			return List.of();
		}
		final List<ChronicleEvent> out = new ArrayList<>(limit);
		synchronized (q)
		{
			for (ChronicleEvent ev : q)
			{
				out.add(ev);
				if (out.size() >= limit)
				{
					break;
				}
			}
		}
		return out;
	}
	
	private void addEvent(int charId, String text)
	{
		final String date = LocalDate.now().format(EVENT_DATE_FMT);
		final String clean = truncate(text, 120);
		final Deque<ChronicleEvent> q = _events.computeIfAbsent(charId, k -> new ArrayDeque<>());
		synchronized (q)
		{
			q.addFirst(new ChronicleEvent(date, clean));
			while (q.size() > MAX_EVENTS_PER_CHAR)
			{
				q.removeLast();
			}
		}
		ThreadPool.execute(() -> saveEvent(charId, date, clean));
	}
	
	private static void saveKiller(int charId, String killerName, int count)
	{
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement(UPSERT_KILLER_SQL))
		{
			ps.setInt(1, charId);
			ps.setString(2, killerName);
			ps.setInt(3, count);
			ps.executeUpdate();
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "CharacterChronicleManager: Failed saving killer stat.", e);
		}
	}
	
	private static void saveEvent(int charId, String date, String text)
	{
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement(INSERT_EVENT_SQL))
		{
			ps.setInt(1, charId);
			ps.setString(2, date);
			ps.setString(3, text);
			ps.executeUpdate();
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "CharacterChronicleManager: Failed saving chronicle event.", e);
		}
	}
	
	public void storeDirty()
	{
		if (_chronicles.isEmpty())
		{
			return;
		}
		
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement(UPSERT_MAIN_SQL))
		{
			int count = 0;
			for (Map.Entry<Integer, ChronicleData> entry : _chronicles.entrySet())
			{
				final ChronicleData d = entry.getValue();
				if (!d.dirty)
				{
					continue;
				}
				
				synchronized (d)
				{
					ps.setInt(1, entry.getKey());
					ps.setLong(2, d.mobsKilled);
					ps.setInt(3, d.championsKilled);
					ps.setInt(4, d.raidsKilled);
					ps.setInt(5, d.deaths);
					ps.setString(6, safeStr(d.lastKiller));
					ps.setInt(7, d.bestDropItemId);
					ps.setString(8, safeStr(d.bestDropName));
					ps.setString(9, safeStr(d.bestDropIcon));
					ps.setLong(10, d.bestDropCount);
					ps.setLong(11, d.bestDropScore);
					ps.setString(12, safeStr(d.bestDropFrom));
					ps.setInt(13, d.maxEnchant);
					ps.setString(14, safeStr(d.maxEnchantItem));
					ps.setString(15, safeStr(d.maxEnchantIcon));
					d.dirty = false;
				}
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
			LOGGER.log(Level.WARNING, "CharacterChronicleManager: Failed saving chronicle records.", e);
		}
	}
	
	private static String normalizeIcon(String icon)
	{
		return (icon == null) ? "" : icon.toLowerCase().replaceFirst("^icon\\.", "");
	}
	
	private static String safeStr(String s)
	{
		return (s == null) ? "" : s;
	}
	
	private static String truncate(String s, int maxLen)
	{
		if (s == null)
		{
			return "";
		}
		return (s.length() > maxLen) ? s.substring(0, maxLen) : s;
	}
	
	public static CharacterChronicleManager getInstance()
	{
		return SingletonHolder.INSTANCE;
	}
	
	private static class SingletonHolder
	{
		protected static final CharacterChronicleManager INSTANCE = new CharacterChronicleManager();
	}
}
