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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.custom.AutoPotionsConfig;
import org.l2jmobius.gameserver.data.holders.ArmorSet;
import org.l2jmobius.gameserver.data.sql.CharInfoTable;
import org.l2jmobius.gameserver.data.xml.ArmorSetData;
import org.l2jmobius.gameserver.data.xml.ClassListData;
import org.l2jmobius.gameserver.data.xml.EnchantItemData;
import org.l2jmobius.gameserver.data.xml.HennaData;
import org.l2jmobius.gameserver.data.xml.InitialEquipmentData;
import org.l2jmobius.gameserver.data.xml.ItemData;
import org.l2jmobius.gameserver.data.xml.MapRegionData;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.PlayerTemplateData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.data.xml.SkillTreeData;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.mechanics.sevensigns.DimensionalRiftRoom;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.WorldObject;
import org.l2jmobius.gameserver.ai.Intention;
import org.l2jmobius.gameserver.entity.actor.Attackable;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.appearance.PlayerAppearance;
import org.l2jmobius.gameserver.entity.actor.enums.npc.RaidBossStatus;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.enums.player.PrivateStoreType;
import org.l2jmobius.gameserver.entity.actor.holders.player.ClassInfoHolder;
import org.l2jmobius.gameserver.entity.actor.holders.player.SubClassHolder;
import org.l2jmobius.gameserver.entity.actor.holders.player.PlayerChatHistory;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.entity.actor.templates.PlayerTemplate;
import org.l2jmobius.gameserver.entity.clan.Clan;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.item.Henna;
import org.l2jmobius.gameserver.entity.groups.PartyDistributionType;
import org.l2jmobius.gameserver.entity.groups.PartyMessageType;
import org.l2jmobius.gameserver.entity.item.ItemTemplate;
import org.l2jmobius.gameserver.entity.item.Weapon;
import org.l2jmobius.gameserver.entity.item.enchant.EnchantResultType;
import org.l2jmobius.gameserver.entity.item.enchant.EnchantScroll;
import org.l2jmobius.gameserver.entity.item.enums.BodyPart;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.holders.InitialEquipment;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.type.CrystalType;
import org.l2jmobius.gameserver.entity.item.type.WeaponType;
import org.l2jmobius.gameserver.handler.EffectHandler;
import org.l2jmobius.gameserver.handler.IItemHandler;
import org.l2jmobius.gameserver.handler.IVoicedCommandHandler;
import org.l2jmobius.gameserver.handler.ItemHandler;
import org.l2jmobius.gameserver.handler.VoicedCommandHandler;
import org.l2jmobius.gameserver.managers.AiBotManager;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.managers.PassiveBuffManager;
import org.l2jmobius.gameserver.managers.RaidBossSpawnManager;
import org.l2jmobius.gameserver.managers.DimensionalRiftManager;
import org.l2jmobius.gameserver.mechanics.effects.EffectType;
import org.l2jmobius.gameserver.mechanics.events.Containers;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDamageDealt;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDeath;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureSkillUse;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.npc.attackable.OnAttackableKill;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.OnPlayerChat;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.OnPlayerLevelChanged;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.inventory.OnPlayerItemAdd;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.inventory.OnPlayerItemDestroy;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.mechanics.skill.BuffInfo;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.mechanics.skill.holders.SkillHolder;
import org.l2jmobius.gameserver.mechanics.skill.holders.SkillLearn;
import org.l2jmobius.gameserver.mechanics.stats.Stat;
import org.l2jmobius.gameserver.mechanics.variables.PlayerVariables;
import org.l2jmobius.gameserver.network.GameClient;
import org.l2jmobius.gameserver.network.enums.ChatType;
import org.l2jmobius.gameserver.network.holders.RequestTrade;
import org.l2jmobius.gameserver.network.holders.TradeItem;
import org.l2jmobius.gameserver.network.holders.TradeList;
import org.l2jmobius.gameserver.network.serverpackets.AskJoinParty;
import org.l2jmobius.gameserver.config.GeneralConfig;
import org.l2jmobius.gameserver.config.ServerConfig;
import org.l2jmobius.gameserver.handler.ChatHandler;
import org.l2jmobius.gameserver.handler.IChatHandler;
import org.l2jmobius.gameserver.network.serverpackets.InventoryUpdate;
import org.l2jmobius.gameserver.taskmanagers.AutoPlayTaskManager;
import org.l2jmobius.gameserver.taskmanagers.AutoPotionTaskManager;
import org.l2jmobius.gameserver.taskmanagers.AutoUseTaskManager;
import org.l2jmobius.gameserver.util.StatSet;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Multi-user HTTP bridge for l2-tgbot-rs &amp; Telegram Mini App.<br>
 * Supports up to 3 characters per Telegram user (tg_&lt;tgId&gt;), gear shop, Auction House,
 * direct transfers, live in-world private stores, per-character farming, radar, analytics &amp; alerts.
 */
public class TelegramBridge
{
	private static final Logger LOGGER = Logger.getLogger(TelegramBridge.class.getName());
	
	private static final int PORT = 8085;
	private static final int PAGE_SIZE = 40;
	private static final int ADENA_ID = 57;
	private static final int GOLD_BAR_ID = 3470;
	private static final int FESTIVAL_ADENA_ID = 6673;
	private static final int ANCIENT_ADENA_ID = 5575;
	private static final int MANA_POTION_ID = 728;
	/** Per-character "drink a Mana Potion when MP drops below N%" threshold (0 = off). Replaces the global AutoMp config. */
	private static final String AUTO_MP_VAR = "TG_AUTO_MP_PCT";
	private static final int AUTO_MP_DEFAULT = 70;
	private static final int MAX_EVENTS = 500;
	private static final int MAX_DROP_LOG = 150;
	private static final int MAX_DMG_LOG = 32;
	private static final long DMG_TTL_MS = 5000L;
	private static final long MOB_DEATH_TTL_MS = 4500L;
	private static final int MAX_MOB_DEATHS = 384;
	private record RadarMobDeath(int oid, int instanceId, int x, int y, int z, int heading, long time) {}
	private final Deque<RadarMobDeath> _mobDeaths = new ArrayDeque<>();
	private static final int MAX_CHARS_PER_USER = 3;
	private static final long ALERT_COOLDOWN_MS = 30L * 60L * 1000L;
	private static final Location TOWN = new Location(83400, 148600, -3405);
	
	private static final Set<Integer> STARTER_CLASS_IDS = Set.of(0, 10, 18, 25, 31, 38, 44, 49, 53);
	
	private static final Map<String, Location> TOWNS = new LinkedHashMap<>();
	static
	{
		TOWNS.put("giran", new Location(83400, 148600, -3405));
		TOWNS.put("aden", new Location(147450, 27120, -2205));
		TOWNS.put("goddard", new Location(147928, -55281, -2728));
		TOWNS.put("dion", new Location(15670, 142983, -2705));
		TOWNS.put("gludio", new Location(-14225, 123540, -3121));
		TOWNS.put("oren", new Location(82321, 55139, -1529));
		TOWNS.put("heine", new Location(111382, 219360, -3543));
		TOWNS.put("rune", new Location(43799, -47727, -798));
		TOWNS.put("schuttgart", new Location(87386, -143246, -1293));
		// villages: their teleporter destinations (teleporters/*.xml)
		TOWNS.put("talking_island", new Location(-84141, 244623, -3729));
		TOWNS.put("gludin", new Location(-80749, 149834, -3043));
		TOWNS.put("floran", new Location(17430, 170103, -3506));
		TOWNS.put("hunter", new Location(117110, 76883, -2670));
		TOWNS.put("elf", new Location(46890, 51531, -2976));
		TOWNS.put("darkelf", new Location(9716, 15502, -4500));
		TOWNS.put("orc", new Location(-45186, -112459, -236));
		TOWNS.put("dwarf", new Location(115120, -178112, -916));
	}
	
	private static final class ShopEntry
	{
		final int itemId;
		final String category;
		final int unitPrice;
		final int packCount;
		
		ShopEntry(int itemId, String category, int unitPrice, int packCount)
		{
			this.itemId = itemId;
			this.category = category;
			this.unitPrice = unitPrice;
			this.packCount = packCount;
		}
	}
	
	private static final List<ShopEntry> SHOP_CATALOG = List.of(
		new ShopEntry(1835, "shots", 7, 500),
		new ShopEntry(1463, "shots", 10, 500),
		new ShopEntry(1464, "shots", 15, 500),
		new ShopEntry(1465, "shots", 50, 500),
		new ShopEntry(1466, "shots", 80, 500),
		new ShopEntry(1467, "shots", 100, 500),
		new ShopEntry(3947, "shots", 14, 500),
		new ShopEntry(3948, "shots", 25, 500),
		new ShopEntry(3949, "shots", 45, 500),
		new ShopEntry(3950, "shots", 100, 500),
		new ShopEntry(3951, "shots", 150, 500),
		new ShopEntry(3952, "shots", 200, 500),
		new ShopEntry(1539, "pots", 300, 50),
		new ShopEntry(728, "pots", 500, 50),
		new ShopEntry(736, "scrolls", 400, 10),
		new ShopEntry(1538, "scrolls", 25000, 5),
		new ShopEntry(17, "arrows", 2, 1000),
		new ShopEntry(1341, "arrows", 4, 1000),
		new ShopEntry(1342, "arrows", 6, 1000),
		new ShopEntry(8972, "shadow", 50000, 1),
		new ShopEntry(1785, "mats", 250, 100), // Soul Ore
		new ShopEntry(3031, "mats", 400, 100) // Spirit Ore
	);
	
	/**
	 * Festival Adena shop: price is in Festival Adena per pack of {@code packCount} items.
	 * Scroll rates: Weapon D=5, C=10, B=20, A=40, S=80; Armor = ceil(Weapon / 2); Blessed = 3x normal (packCount = 1).
	 */
	private static final List<ShopEntry> FA_SHOP = List.of(
		new ShopEntry(955, "scrolls", 5, 1), // Scroll: Enchant Weapon (D)
		new ShopEntry(956, "scrolls", 3, 1), // Scroll: Enchant Armor (D)
		new ShopEntry(951, "scrolls", 10, 1), // Scroll: Enchant Weapon (C)
		new ShopEntry(952, "scrolls", 5, 1), // Scroll: Enchant Armor (C)
		new ShopEntry(947, "scrolls", 20, 1), // Scroll: Enchant Weapon (B)
		new ShopEntry(948, "scrolls", 10, 1), // Scroll: Enchant Armor (B)
		new ShopEntry(729, "scrolls", 40, 1), // Scroll: Enchant Weapon (A)
		new ShopEntry(730, "scrolls", 20, 1), // Scroll: Enchant Armor (A)
		new ShopEntry(959, "scrolls", 80, 1), // Scroll: Enchant Weapon (S)
		new ShopEntry(960, "scrolls", 40, 1), // Scroll: Enchant Armor (S)
		// Blessed: on failure the enchant drops to +0 instead of crystallizing (3x normal scroll price; D Armor rounded half-up; B/A/S match custom multisell 600033).
		new ShopEntry(6575, "blessed", 15, 1), // Blessed Scroll: Enchant Weapon (D)
		new ShopEntry(6576, "blessed", 8, 1), // Blessed Scroll: Enchant Armor (D)
		new ShopEntry(6573, "blessed", 30, 1), // Blessed Scroll: Enchant Weapon (C)
		new ShopEntry(6574, "blessed", 15, 1), // Blessed Scroll: Enchant Armor (C)
		new ShopEntry(6571, "blessed", 60, 1), // Blessed Scroll: Enchant Weapon (B)
		new ShopEntry(6572, "blessed", 30, 1), // Blessed Scroll: Enchant Armor (B)
		new ShopEntry(6569, "blessed", 120, 1), // Blessed Scroll: Enchant Weapon (A)
		new ShopEntry(6570, "blessed", 60, 1), // Blessed Scroll: Enchant Armor (A)
		new ShopEntry(6577, "blessed", 240, 1), // Blessed Scroll: Enchant Weapon (S)
		new ShopEntry(6578, "blessed", 120, 1), // Blessed Scroll: Enchant Armor (S)
		new ShopEntry(1539, "pots", 1, 500), // Greater Healing Potion x500
		new ShopEntry(728, "pots", 1, 150), // Mana Potion x150
		new ShopEntry(5592, "pots", 1, 100) // Greater CP Potion x100
	);

	private static final Set<Integer> SHOT_IDS = Set.of(
		1835, 1463, 1464, 1465, 1466, 1467,
		2509, 2510, 2511, 2512, 2513, 2514,
		3947, 3948, 3949, 3950, 3951, 3952
	);
	
	private static final Set<Integer> KEEP_CONSUMABLE_IDS = Set.of(
		57, 3470, 6673, 5575, 1835, 1463, 1464, 1465, 1466, 1467,
		2509, 2510, 2511, 2512, 2513, 2514,
		3947, 3948, 3949, 3950, 3951, 3952,
		1539, 1061, 1060, 728, 726, 736, 1538, 1829,
		17, 1341, 1342, 1343, 1344, 1345
	);
	
	private static final class BridgeEvent
	{
		final long id;
		final long ts;
		final long tgId;
		final String type;
		final String charName;
		final String jsonPayload;
		
		BridgeEvent(long id, long ts, long tgId, String type, String charName, String jsonPayload)
		{
			this.id = id;
			this.ts = ts;
			this.tgId = tgId;
			this.type = type;
			this.charName = charName;
			this.jsonPayload = jsonPayload;
		}
	}
	
	private static final class Sample
	{
		final long ts;
		final long exp;
		final long adena;
		final int level;
		final int kills;
		
		Sample(long ts, long exp, long adena, int level, int kills)
		{
			this.ts = ts;
			this.exp = exp;
			this.adena = adena;
			this.level = level;
			this.kills = kills;
		}
	}
	
	private static final class LootEntry
	{
		final int itemId;
		final String name;
		final String icon;
		final int refPrice;
		long count;
		long lastTs;
		
		LootEntry(int itemId, String name, String icon, int refPrice)
		{
			this.itemId = itemId;
			this.name = name;
			this.icon = icon;
			this.refPrice = refPrice;
		}
	}
	
	private static final class DropLogEntry
	{
		final long seq;
		final long ts;
		final String kind;
		final String who;
		final boolean isBot;
		final boolean isSelf;
		final String by;
		final String mob;
		final int itemId;
		final String name;
		final String icon;
		final String grade;
		final long count;
		final boolean rare;
		
		DropLogEntry(long seq, long ts, String kind, String who, boolean isBot, boolean isSelf, String by, String mob, int itemId, String name, String icon, String grade, long count, boolean rare)
		{
			this.seq = seq;
			this.ts = ts;
			this.kind = kind;
			this.who = who;
			this.isBot = isBot;
			this.isSelf = isSelf;
			this.by = by;
			this.mob = mob;
			this.itemId = itemId;
			this.name = name;
			this.icon = icon;
			this.grade = grade;
			this.count = count;
			this.rare = rare;
		}
	}
	
	private static final class DamageHit
	{
		final long seq;
		final long ts;
		final int targetObjId;
		final int dmg;
		final boolean crit;
		final String skill; // empty = auto attack
		
		DamageHit(long seq, long ts, int targetObjId, int dmg, boolean crit, String skill)
		{
			this.seq = seq;
			this.ts = ts;
			this.targetObjId = targetObjId;
			this.dmg = dmg;
			this.crit = crit;
			this.skill = skill;
		}
	}
	
	private static final class SkillUse
	{
		final long seq;
		final long ts;
		final int skillId;
		final String name;
		final String icon;
		final String target;
		/** Damage this cast dealt (direct hits plus damage-over-time ticks), attributed from damage events. */
		final AtomicLong dmg = new AtomicLong();
		final AtomicInteger hits = new AtomicInteger();
		volatile boolean crit;
		
		SkillUse(long seq, long ts, int skillId, String name, String icon, String target)
		{
			this.seq = seq;
			this.ts = ts;
			this.skillId = skillId;
			this.name = name;
			this.icon = icon;
			this.target = target;
		}
	}
	
	private static final int MAX_SKILL_LOG = 20;
	
	/** Adds a skill hit to the latest logged cast of that skill (within 30 s, so damage-over-time ticks count too). */
	private static void attributeSkillDamage(SessionTracker tr, int skillId, int dmg, boolean crit)
	{
		final long now = System.currentTimeMillis();
		final java.util.Iterator<SkillUse> it = tr.skillLog.descendingIterator();
		while (it.hasNext())
		{
			final SkillUse u = it.next();
			if ((now - u.ts) > 30000L) return;
			if (u.skillId == skillId)
			{
				u.dmg.addAndGet(dmg);
				u.hits.incrementAndGet();
				if (crit) u.crit = true;
				return;
			}
		}
	}
	/** Potion skill id -> 0 HP, 1 MP, 2 CP; built lazily from item templates. */
	private static volatile Map<Integer, Integer> POTION_SKILLS = null;
	
	private static final class ReflectGuard
	{
		int monsterObjId;
		int playerObjId;
		int expectedDmg;
		long nanoTs;
	}
	
	private static final ThreadLocal<ReflectGuard> REFLECT_GUARD = ThreadLocal.withInitial(ReflectGuard::new);
	
	private static final class SessionTracker
	{
		long startTs;
		long startExp;
		long startAdena;
		int kills;
		int deaths;
		final Deque<Sample> samples = new ArrayDeque<>();
		final Map<Integer, LootEntry> loot = new ConcurrentHashMap<>();
		final Map<String, Long> alertCooldowns = new ConcurrentHashMap<>();
		final Deque<DropLogEntry> dropLog = new ConcurrentLinkedDeque<>();
		final AtomicLong dropSeq = new AtomicLong(0);
		final Deque<DamageHit> dmgLog = new ConcurrentLinkedDeque<>();
		final AtomicLong dmgSeq = new AtomicLong(0);
		final Deque<SkillUse> skillLog = new ConcurrentLinkedDeque<>();
		final AtomicLong skillSeq = new AtomicLong(0);
		final AtomicInteger potHp = new AtomicInteger();
		final AtomicInteger potMp = new AtomicInteger();
		final AtomicInteger potCp = new AtomicInteger();
		volatile String lastMobName = "";
		volatile long lastMobTs = 0L;
		volatile int dropTotal;
		volatile int dropSpoilCount;
		volatile int dropNormalCount;
		volatile int dropRareCount;
		volatile long dropAdenaTotal;
		volatile long suppressItemAlertUntil = 0L;
		
		SessionTracker(Player p)
		{
			reset(p);
		}
		
		synchronized void reset(Player p)
		{
			final long now = System.currentTimeMillis();
			startTs = now;
			startExp = p.getExp();
			startAdena = p.getAdena();
			kills = 0;
			deaths = 0;
			potHp.set(0);
			potMp.set(0);
			potCp.set(0);
			skillLog.clear();
			samples.clear();
			loot.clear();
			samples.addLast(new Sample(now, startExp, startAdena, p.getLevel(), 0));
		}
		
		synchronized void recordSample(Player p)
		{
			final long now = System.currentTimeMillis();
			samples.addLast(new Sample(now, p.getExp(), p.getAdena(), p.getLevel(), kills));
			while (samples.size() > 1440)
			{
				samples.removeFirst();
			}
		}
		
		boolean canAlert(String key, long now)
		{
			return canAlert(key, now, ALERT_COOLDOWN_MS);
		}
		
		boolean canAlert(String key, long now, long cooldownMs)
		{
			final Long prev = alertCooldowns.get(key);
			if ((prev != null) && ((now - prev.longValue()) < cooldownMs))
			{
				return false;
			}
			alertCooldowns.put(key, Long.valueOf(now));
			return true;
		}
	}
	
	private final String _token;
	private final String _character;
	private final AtomicLong _eventSeq = new AtomicLong(0);
	private final Deque<BridgeEvent> _events = new ConcurrentLinkedDeque<>();
	private final Map<String, SessionTracker> _sessions = new ConcurrentHashMap<>();
	private final Map<Integer, Map<Integer, Long>> _lastInvCounts = new ConcurrentHashMap<>();
	private final Map<Integer, RaidBossStatus> _lastRbStatus = new ConcurrentHashMap<>();
	private volatile long _lastSampleTs = 0L;
	private volatile java.lang.reflect.Field _sweepsField;
	
	public TelegramBridge() throws IOException
	{
		final Map<String, String> cfg = loadConfig();
		_token = cfg.getOrDefault("token", "");
		_character = cfg.getOrDefault("character", "harley");
		loadLinkedAccounts(cfg.getOrDefault("linkedaccounts", ""));
		if (_token.length() < 16)
		{
			LOGGER.warning("TelegramBridge: Token missing/too short in config/Custom/TelegramBridge.ini - bridge disabled.");
			return;
		}
		
		initDatabase();
		initRatingTable();
		PlayerChatHistory.setEnabledFor(p -> ownerTgId(p) > 0);
		registerListeners();
		ThreadPool.scheduleAtFixedRate(this::telemetryTick, 15000L, 15000L);
		ThreadPool.scheduleAtFixedRate(TelegramBridge::raidLootTick, 5000L, 2000L);
		ThreadPool.scheduleAtFixedRate(TelegramBridge::autoMpTick, 7000L, 1000L);
		ThreadPool.scheduleAtFixedRate(TelegramBridge::botPartyTick, 8000L, 1000L);
		ThreadPool.scheduleAtFixedRate(this::restockTick, 20000L, 20000L);
		ThreadPool.scheduleAtFixedRate(TelegramBridge::ratingTick, 30000L, 120000L);
		
		final HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
		server.createContext("/", this::handle);
		server.setExecutor(Executors.newFixedThreadPool(4));
		server.start();
		LOGGER.info("TelegramBridge: listening on :" + PORT + " (multi-user + default " + _character + ")");
	}
	
	private static void initDatabase()
	{
		try (Connection con = DatabaseFactory.getConnection();
			Statement st = con.createStatement())
		{
			st.executeUpdate(
				"CREATE TABLE IF NOT EXISTS tg_market ("
				+ "id INT AUTO_INCREMENT PRIMARY KEY, "
				+ "seller_char_id INT NOT NULL, "
				+ "seller_tg_id BIGINT NOT NULL, "
				+ "seller_name VARCHAR(35) NOT NULL, "
				+ "item_id INT NOT NULL, "
				+ "item_name VARCHAR(120) NOT NULL, "
				+ "icon VARCHAR(80) NOT NULL, "
				+ "grade VARCHAR(8) NOT NULL, "
				+ "enchant INT NOT NULL DEFAULT 0, "
				+ "count INT NOT NULL DEFAULT 1, "
				+ "price INT NOT NULL, "
				+ "created_at BIGINT NOT NULL)");
			st.executeUpdate(
				"CREATE TABLE IF NOT EXISTS tg_payouts ("
				+ "id INT AUTO_INCREMENT PRIMARY KEY, "
				+ "char_id INT NOT NULL, "
				+ "tg_id BIGINT NOT NULL, "
				+ "adena INT NOT NULL, "
				+ "reason VARCHAR(160) NOT NULL)");
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "TelegramBridge: DB init failed", e);
		}
	}
	
	private void registerListeners()
	{
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_PLAYER_LEVEL_CHANGED, (Consumer<OnPlayerLevelChanged>) this::onLevelChanged, this));
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_CREATURE_DEATH, (Consumer<OnCreatureDeath>) this::onPlayerDeath, this));
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_PLAYER_ITEM_ADD, (Consumer<OnPlayerItemAdd>) this::onItemAdded, this));
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_PLAYER_ITEM_DESTROY, (Consumer<OnPlayerItemDestroy>) this::onItemDestroyed, this));
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_PLAYER_CHAT, (Consumer<OnPlayerChat>) this::onPlayerChat, this));
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_CREATURE_DAMAGE_DEALT, (Consumer<OnCreatureDamageDealt>) this::onDamageDealt, this));
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_CREATURE_SKILL_USE, (Consumer<OnCreatureSkillUse>) this::onPlayerSkillUse, this));
		Containers.Monsters().addListener(new ConsumerEventListener(Containers.Monsters(), EventType.ON_CREATURE_DAMAGE_DEALT, (Consumer<OnCreatureDamageDealt>) this::onMonsterDamageDealt, this));
		Containers.Monsters().addListener(new ConsumerEventListener(Containers.Monsters(), EventType.ON_CREATURE_DEATH, (Consumer<OnCreatureDeath>) this::onRadarMobDeath, this));
		Containers.Monsters().addListener(new ConsumerEventListener(Containers.Monsters(), EventType.ON_ATTACKABLE_KILL, (Consumer<OnAttackableKill>) this::onMonsterKilled, this));
	}
	
	private static String accountFor(long tgId)
	{
		return "tg_" + tgId;
	}
	
	/** Game accounts (lower-case) linked to a Telegram user in TelegramBridge.ini: LinkedAccounts = tgId:account[,tgId:account...] */
	private static final Map<String, Long> LINKED_ACCOUNTS = new ConcurrentHashMap<>();
	
	private static void loadLinkedAccounts(String raw)
	{
		LINKED_ACCOUNTS.clear();
		for (String part : raw.split("[,;\\s]+"))
		{
			final int idx = part.indexOf(':');
			if (idx <= 0)
			{
				continue;
			}
			try
			{
				final long tgId = Long.parseLong(part.substring(0, idx).trim());
				final String acc = part.substring(idx + 1).trim().toLowerCase(Locale.ROOT);
				if ((tgId > 0) && !acc.isEmpty() && !acc.startsWith("tg_"))
				{
					LINKED_ACCOUNTS.put(acc, tgId);
				}
			}
			catch (NumberFormatException ignored)
			{
			}
		}
		if (!LINKED_ACCOUNTS.isEmpty())
		{
			LOGGER.info("TelegramBridge: linked game accounts " + LINKED_ACCOUNTS);
		}
	}
	
	/** All game accounts a Telegram user owns: the auto-created tg_<id> account first, then linked ones. */
	private static List<String> ownedAccounts(long tgId)
	{
		final List<String> list = new ArrayList<>();
		if (tgId <= 0)
		{
			return list;
		}
		list.add(accountFor(tgId));
		for (Map.Entry<String, Long> e : LINKED_ACCOUNTS.entrySet())
		{
			if (e.getValue() == tgId)
			{
				list.add(e.getKey());
			}
		}
		return list;
	}
	
	private static boolean isLinkedAccount(String acc)
	{
		return (acc != null) && LINKED_ACCOUNTS.containsKey(acc.toLowerCase(Locale.ROOT));
	}
	
	/** Character names owned by a Telegram user, ordered: tg_ account characters first, then linked accounts. */
	private static List<String> ownedCharNames(long tgId)
	{
		final List<String> names = new ArrayList<>();
		final List<String> accs = ownedAccounts(tgId);
		if (accs.isEmpty())
		{
			return names;
		}
		final String in = String.join(",", Collections.nCopies(accs.size(), "?"));
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement("SELECT char_name FROM characters WHERE LOWER(account_name) IN (" + in + ") ORDER BY (account_name LIKE 'tg\\_%') DESC, charId ASC"))
		{
			for (int i = 0; i < accs.size(); i++)
			{
				ps.setString(i + 1, accs.get(i).toLowerCase(Locale.ROOT));
			}
			try (ResultSet rs = ps.executeQuery())
			{
				while (rs.next())
				{
					names.add(rs.getString("char_name"));
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "TelegramBridge: owned characters query failed", e);
		}
		return names;
	}
	
	public static long ownerTgId(Player p)
	{
		if (p == null)
		{
			return 0L;
		}
		final String acc = p.getAccountName();
		if (isLinkedAccount(acc))
		{
			return LINKED_ACCOUNTS.get(acc.toLowerCase(Locale.ROOT));
		}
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
		return 0L;
	}
	
	private static Object reflectField(Object o, String name)
	{
		for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass())
		{
			try
			{
				final java.lang.reflect.Field f = c.getDeclaredField(name);
				f.setAccessible(true);
				return f.get(o);
			}
			catch (NoSuchFieldException e)
			{
				continue;
			}
			catch (Exception e)
			{
				return null;
			}
		}
		return null;
	}
	
	/**
	 * Describes the instance a player is in: farm room level, difficulty, time left and alive mobs.
	 * Farm/raid worlds live in voiced-command scripts, so their fields are read reflectively.
	 */
	private static String instanceJson(Player p)
	{
		final int instId = (p == null) ? 0 : p.getInstanceId();
		if (instId <= 0)
		{
			return "null";
		}
		final StringBuilder sb = new StringBuilder(160);
		sb.append("{\"id\":").append(instId);
		try
		{
			final Object world = InstanceManager.getInstance().getWorld(instId);
			String kind = "instance";
			if (world != null)
			{
				final String cls = world.getClass().getSimpleName();
				kind = cls.contains("Farm") ? "farm" : cls.contains("Raid") ? "raid" : "instance";
				final Object level = reflectField(world, "level");
				final Object diff = reflectField(world, "difficulty");
				final Object mult = reflectField(world, "currentMultiplier");
				final Object end = reflectField(world, "endTime");
				if (level instanceof Integer)
				{
					sb.append(",\"level\":").append(level);
				}
				if (diff instanceof Enum)
				{
					sb.append(",\"diff\":").append(str(((Enum<?>) diff).name()));
				}
				if (mult instanceof Integer)
				{
					sb.append(",\"mult\":").append(mult);
				}
				final Object boss = reflectField(world, "boss");
				if (boss != null)
				{
					sb.append(",\"boss\":").append(str(String.valueOf(reflectField(boss, "name"))));
					sb.append(",\"level\":").append(intField(boss, "level"));
				}
				if (end instanceof Long)
				{
					sb.append(",\"leftSec\":").append(Math.max(0L, ((Long) end - System.currentTimeMillis()) / 1000L));
				}
			}
			sb.append(",\"kind\":").append(str(kind));
			final org.l2jmobius.gameserver.entity.instancezone.Instance inst = InstanceManager.getInstance().getInstance(instId);
			if (inst != null)
			{
				int alive = 0;
				for (org.l2jmobius.gameserver.entity.actor.Npc npc : inst.getNpcs())
				{
					if ((npc instanceof Attackable) && !npc.isDead())
					{
						alive++;
					}
				}
				sb.append(",\"alive\":").append(alive);
			}
		}
		catch (Exception e)
		{
			sb.append(",\"kind\":\"instance\"");
		}
		return sb.append('}').toString();
	}
	
	private static boolean canControl(Player p, long tgId, boolean isAdmin)
	{
		if (isAdmin)
		{
			return true;
		}
		if ((p == null) || (tgId <= 0) || (p.getAccountName() == null))
		{
			return false;
		}
		return accountFor(tgId).equalsIgnoreCase(p.getAccountName()) || (ownerTgId(p) == tgId);
	}
	
	private boolean isTracked(Player p)
	{
		if ((p == null) || AiBotManager.getInstance().isBot(p))
		{
			return false;
		}
		if ((p.getAccountName() != null) && (p.getAccountName().startsWith("tg_") || isLinkedAccount(p.getAccountName())))
		{
			return true;
		}
		if (_character.equalsIgnoreCase(p.getName()))
		{
			return true;
		}
		for (String k : AutoOfflineKeeper.getKeptCharacters())
		{
			if (k.equalsIgnoreCase(p.getName()))
			{
				return true;
			}
		}
		return !p.isFakePlayer() && (p.getClient() != null) && !p.getClient().isDetached();
	}
	
	private SessionTracker tracker(Player p)
	{
		return _sessions.computeIfAbsent(p.getName().toLowerCase(Locale.ROOT), k -> new SessionTracker(p));
	}
	
	private void suppressItemAlerts(Player p)
	{
		if (p != null)
		{
			tracker(p).suppressItemAlertUntil = System.currentTimeMillis() + 3000L;
		}
	}
	
	private void pushEvent(long tgId, String type, String charName, String payloadJson)
	{
		final long id = _eventSeq.incrementAndGet();
		_events.addLast(new BridgeEvent(id, System.currentTimeMillis(), tgId, type, charName, payloadJson));
		while (_events.size() > MAX_EVENTS)
		{
			_events.pollFirst();
		}
	}
	
	private void onLevelChanged(OnPlayerLevelChanged ev)
	{
		try
		{
			final Player p = ev.getPlayer();
			if (!isTracked(p) || (ev.getNewLevel() <= ev.getOldLevel()))
			{
				return;
			}
			final boolean classReady = !getNextClasses(p).isEmpty();
			final String payload = "\"oldLevel\":" + ev.getOldLevel()
				+ ",\"newLevel\":" + ev.getNewLevel()
				+ ",\"classReady\":" + classReady
				+ ",\"class\":" + str(p.getPlayerClass().name());
			pushEvent(ownerTgId(p), "level_up", p.getName(), payload);
		}
		catch (Exception ignored)
		{
		}
	}
	
	private void onPlayerDeath(OnCreatureDeath ev)
	{
		try
		{
			final Creature target = ev.getTarget();
			if ((target == null) || !target.isPlayer())
			{
				return;
			}
			final Player victim = target.asPlayer();
			final String attackerName = ev.getAttacker() != null ? ev.getAttacker().getName() : "unknown";
			if (isTracked(victim))
			{
				final SessionTracker tr = tracker(victim);
				tr.deaths++;
				if (tr.canAlert("death", System.currentTimeMillis(), 60000L))
				{
					pushEvent(ownerTgId(victim), "death", victim.getName(), "\"attacker\":" + str(attackerName) + ",\"level\":" + victim.getLevel());
				}
				return;
			}
			final Party party = victim.getParty();
			if (party != null)
			{
				for (Player m : party.getMembers())
				{
					if (isTracked(m))
					{
						if (tracker(m).canAlert("party_death", System.currentTimeMillis(), 120000L))
						{
							pushEvent(ownerTgId(m), "party_death", m.getName(), "\"member\":" + str(victim.getName()) + ",\"attacker\":" + str(attackerName));
						}
						break;
					}
				}
			}
		}
		catch (Exception ignored)
		{
		}
	}
	
	private void onMonsterDamageDealt(OnCreatureDamageDealt ev)
	{
		try
		{
			if ((ev.getSkill() != null) || ev.isDamageOverTime())
			{
				return;
			}
			final Creature attacker = ev.getAttacker();
			final Creature target = ev.getTarget();
			if ((attacker == null) || (target == null) || !target.isPlayer())
			{
				return;
			}
			final Player p = target.asPlayer();
			if (!isTracked(p))
			{
				return;
			}
			final Weapon w = attacker.getActiveWeaponItem();
			if ((w != null) && (w.getItemType() == WeaponType.BOW))
			{
				return;
			}
			final double reflectPct = p.getStat().calcStat(Stat.REFLECT_DAMAGE_PERCENT, 0, null, null);
			if (reflectPct <= 0)
			{
				return;
			}
			final int exp = Math.min(p.getMaxHp(), (int) ((reflectPct / 100.0) * ev.getDamage()));
			if (exp <= 0)
			{
				return;
			}
			final ReflectGuard g = REFLECT_GUARD.get();
			g.monsterObjId = attacker.getObjectId();
			g.playerObjId = p.getObjectId();
			g.expectedDmg = exp;
			g.nanoTs = System.nanoTime();
		}
		catch (Exception ignored)
		{
		}
	}
	
	private static Map<Integer, Integer> potionSkills()
	{
		Map<Integer, Integer> m = POTION_SKILLS;
		if (m != null)
		{
			return m;
		}
		m = new HashMap<>();
		for (ItemTemplate tpl : ItemData.getInstance().getAllItems())
		{
			if ((tpl == null) || (tpl.getSkills() == null) || (tpl.getName() == null))
			{
				continue;
			}
			final String nm = tpl.getName().toLowerCase(Locale.ROOT);
			if (!nm.contains("potion") && !nm.contains("elixir"))
			{
				continue;
			}
			final int kind = nm.contains("mana") ? 1 : (nm.contains("cp") ? 2 : (nm.contains("heal") || nm.contains("life") ? 0 : -1));
			if (kind < 0)
			{
				continue;
			}
			for (SkillHolder sh : tpl.getSkills())
			{
				if (sh != null)
				{
					m.putIfAbsent(sh.getSkillId(), kind);
				}
			}
		}
		POTION_SKILLS = m;
		return m;
	}
	
	private void onPlayerSkillUse(OnCreatureSkillUse ev)
	{
		try
		{
			final Creature caster = ev.getCaster();
			final Skill skill = ev.getSkill();
			if ((caster == null) || !caster.isPlayer() || (skill == null) || skill.isPassive())
			{
				return;
			}
			final Player p = caster.asPlayer();
			if (!isTracked(p))
			{
				return;
			}
			final SessionTracker tr = tracker(p);
			final Integer pot = potionSkills().get(skill.getId());
			if (pot != null)
			{
				(pot == 0 ? tr.potHp : pot == 1 ? tr.potMp : tr.potCp).incrementAndGet();
				return;
			}
			if (ev.isSimultaneously())
			{
				return; // herbs and other item effects
			}
			final Creature t = ev.getTarget();
			final String tName = ((t == null) || (t == p)) ? "" : t.getName();
			tr.skillLog.addLast(new SkillUse(tr.skillSeq.incrementAndGet(), System.currentTimeMillis(), skill.getId(), skill.getName(), cleanIcon(skill.getIcon()), tName == null ? "" : tName));
			while (tr.skillLog.size() > MAX_SKILL_LOG)
			{
				tr.skillLog.pollFirst();
			}
		}
		catch (Exception ignored)
		{
		}
	}
	
	private void onDamageDealt(OnCreatureDamageDealt ev)
	{
		try
		{
			if (ev.isDamageOverTime())
			{
				return;
			}
			final Creature attacker = ev.getAttacker();
			final Creature target = ev.getTarget();
			if ((attacker == null) || !attacker.isPlayer() || (target == null) || (target == attacker))
			{
				return;
			}
			final int dmg = (int) Math.round(ev.getDamage());
			if (dmg <= 0)
			{
				return;
			}
			final Player p = attacker.asPlayer();
			if (!isTracked(p))
			{
				return;
			}
			if (ev.getSkill() != null)
			{
				attributeSkillDamage(tracker(p), ev.getSkill().getId(), dmg, ev.isCritical());
			}
			if (ev.getSkill() == null)
			{
				final ReflectGuard g = REFLECT_GUARD.get();
				if ((g.monsterObjId == target.getObjectId()) && (g.playerObjId == p.getObjectId()) && (g.expectedDmg == dmg) && ((System.nanoTime() - g.nanoTs) < 5_000_000L))
				{
					g.monsterObjId = 0;
					return;
				}
			}
			final WorldObject curTgt = p.getTarget();
			if ((curTgt == null) || (curTgt.getObjectId() != target.getObjectId()))
			{
				return;
			}
			final SessionTracker tr = tracker(p);
			tr.dmgLog.addLast(new DamageHit(tr.dmgSeq.incrementAndGet(), System.currentTimeMillis(), target.getObjectId(), dmg, ev.isCritical(), (ev.getSkill() == null) ? "" : ev.getSkill().getName()));
			while (tr.dmgLog.size() > MAX_DMG_LOG)
			{
				tr.dmgLog.pollFirst();
			}
		}
		catch (Exception ignored)
		{
		}
	}
	
	private void onMonsterKilled(OnAttackableKill ev)
	{
		try
		{
			final Player killer = ev.getAttacker();
			final Attackable mob = ev.getTarget();
			if ((killer == null) || (mob == null))
			{
				return;
			}
			Player owner = isTracked(killer) ? killer : null;
			if ((owner == null) && (killer.getParty() != null))
			{
				for (Player m : killer.getParty().getMembers())
				{
					if (isTracked(m))
					{
						owner = m;
						break;
					}
				}
			}
			if (ev.isSuperChampionSpawned())
			{
				final Player recipient = ownerTgId(killer) > 0 ? killer : owner;
				if (recipient != null)
				{
					pushEvent(ownerTgId(recipient), "super_champion_spawn", recipient.getName(), "\"mob\":" + str(mob.getName()) + ",\"level\":" + mob.getLevel());
				}
			}
			if (owner == null)
			{
				return;
			}
			final SessionTracker ownerTr = tracker(owner);
			ownerTr.kills++;
			ownerTr.lastMobName = mob.getName();
			ownerTr.lastMobTs = System.currentTimeMillis();
			seedInvCounts(owner);
			if (killer.getParty() != null)
			{
				for (Player m : killer.getParty().getMembers())
				{
					if ((m != null) && (m != owner))
					{
						seedInvCounts(m);
					}
				}
			}
			if (mob.isChampion() && ownerTr.canAlert("champ", System.currentTimeMillis(), 120000L))
			{
				pushEvent(ownerTgId(owner), "champion_kill", owner.getName(), "\"mob\":" + str(mob.getName()) + ",\"level\":" + mob.getLevel());
			}
		}
		catch (Exception ignored)
		{
		}
	}
	
	private Map<Integer, Long> seedInvCounts(Player p)
	{
		if (p == null)
		{
			return null;
		}
		return _lastInvCounts.computeIfAbsent(p.getObjectId(), k ->
		{
			final Map<Integer, Long> map = new ConcurrentHashMap<>();
			for (Item it : p.getInventory().getItems())
			{
				if ((it != null) && it.isStackable())
				{
					map.merge(it.getId(), Long.valueOf(it.getCount()), Long::sum);
				}
			}
			return map;
		});
	}
	
	@SuppressWarnings("unchecked")
	private Object[] matchRecentSweep(Player recipient, int itemId)
	{
		try
		{
			if (_sweepsField == null)
			{
				Class<?> cls = EffectHandler.getInstance().getHandler("Sweeper");
				if (cls == null)
				{
					cls = Class.forName("handlers.skill.effects.Sweeper");
				}
				_sweepsField = cls.getDeclaredField("RECENT_SWEEPS");
				_sweepsField.setAccessible(true);
			}
			final Deque<Object[]> q = (Deque<Object[]>) _sweepsField.get(null);
			if ((q == null) || q.isEmpty())
			{
				return null;
			}
			final long now = System.currentTimeMillis();
			final int recId = recipient.getObjectId();
			final int leaderId = recipient.isInParty() ? recipient.getParty().getLeaderObjectId() : recId;
			final java.util.Iterator<Object[]> it = q.iterator();
			while (it.hasNext())
			{
				final Object[] e = it.next();
				final long ts = ((Long) e[0]).longValue();
				if ((now - ts) > 5000L)
				{
					it.remove();
					continue;
				}
				if (((now - ts) <= 3500L) && (((Integer) e[3]).intValue() == itemId))
				{
					final int sweeperId = ((Integer) e[1]).intValue();
					final int sweepLeaderId = ((Integer) e[2]).intValue();
					if ((sweeperId == recId) || (recipient.isInParty() && (sweepLeaderId == leaderId)))
					{
						it.remove();
						return e;
					}
				}
			}
		}
		catch (Exception ignored)
		{
		}
		return null;
	}
	
	private void onItemDestroyed(OnPlayerItemDestroy ev)
	{
		try
		{
			final Player p = ev.getPlayer();
			final Item item = ev.getItem();
			if ((p == null) || (item == null) || !item.isStackable())
			{
				return;
			}
			final Map<Integer, Long> cmap = _lastInvCounts.get(p.getObjectId());
			if (cmap != null)
			{
				final int id = item.getId();
				cmap.put(id, Long.valueOf(p.getInventory().getInventoryItemCount(id, -1)));
			}
		}
		catch (Exception ignored)
		{
		}
	}
	
	private void onItemAdded(OnPlayerItemAdd ev)
	{
		try
		{
			final Player p = ev.getPlayer();
			final Item item = ev.getItem();
			if ((p == null) || (item == null))
			{
				return;
			}
			final List<Player> owners = new ArrayList<>(2);
			if (isTracked(p))
			{
				owners.add(p);
			}
			final Party party = p.getParty();
			if (party != null)
			{
				for (Player m : party.getMembers())
				{
					if ((m != null) && (m != p) && isTracked(m) && !owners.contains(m))
					{
						owners.add(m);
					}
				}
			}
			if (owners.isEmpty())
			{
				return;
			}
			
			final int id = item.getId();
			final long now = System.currentTimeMillis();
			long delta;
			if (!item.isStackable())
			{
				delta = 1L;
			}
			else
			{
				final boolean wasSeeded = _lastInvCounts.containsKey(p.getObjectId());
				final Map<Integer, Long> cmap = wasSeeded ? _lastInvCounts.get(p.getObjectId()) : seedInvCounts(p);
				final long curTotal = p.getInventory().getInventoryItemCount(id, -1);
				final Long prevObj = cmap.put(id, Long.valueOf(curTotal));
				if (!wasSeeded)
				{
					delta = 0L;
				}
				else
				{
					delta = (prevObj == null) ? curTotal : Math.max(0L, curTotal - prevObj.longValue());
				}
			}
			
			final Object[] sweep = matchRecentSweep(p, id);
			final String kind;
			final String by;
			String mobName = "";
			if (sweep != null)
			{
				kind = "spoil";
				delta = ((Integer) sweep[4]).longValue();
				mobName = (String) sweep[5];
				by = (String) sweep[6];
			}
			else if (delta > 0L)
			{
				kind = (id == ADENA_ID) ? "adena" : (SHOT_IDS.contains(id) ? "shots" : "drop");
				by = "";
			}
			else
			{
				kind = "";
				by = "";
			}
			
			final String icon = cleanIcon(item.getTemplate().getIcon());
			final boolean isScroll = EnchantItemData.getInstance().getEnchantScroll(item) != null;
			final boolean isRecipe = item.getItemType().toString().toUpperCase(Locale.ROOT).contains("RECIPE");
			final CrystalType ct = item.getTemplate().getCrystalType();
			final boolean highGradeGear = (item.isWeapon() || item.isArmor()) && ((ct == CrystalType.C) || (ct == CrystalType.B) || (ct == CrystalType.A) || (ct == CrystalType.S));
			final boolean rareRecipe = isRecipe && (item.getReferencePrice() >= 50000);
			final boolean highRef = (item.getReferencePrice() >= 200000) && !KEEP_CONSUMABLE_IDS.contains(id);
			final boolean rare = highGradeGear || isScroll || rareRecipe || highRef;
			
			if (delta > 0L)
			{
				final boolean pIsBot = AiBotManager.getInstance().isBot(p);
				final String grade = ct.name();
				final String itemName = item.getItemName();
				for (Player owner : owners)
				{
					final SessionTracker ownerTr = tracker(owner);
					if ((owner.getObjectId() == p.getObjectId()) && (now < ownerTr.suppressItemAlertUntil))
					{
						continue;
					}
					final String resolvedMob = !mobName.isEmpty() ? mobName : (((now - ownerTr.lastMobTs) <= 4500L) ? ownerTr.lastMobName : "");
					final long seq = ownerTr.dropSeq.incrementAndGet();
					final DropLogEntry entry = new DropLogEntry(seq, now, kind, p.getName(), pIsBot, owner.getObjectId() == p.getObjectId(), by, resolvedMob, id, itemName, icon, grade, delta, rare);
					ownerTr.dropLog.addLast(entry);
					while (ownerTr.dropLog.size() > MAX_DROP_LOG)
					{
						ownerTr.dropLog.pollFirst();
					}
					ownerTr.dropTotal++;
					if ("spoil".equals(kind)) ownerTr.dropSpoilCount++;
					else if ("adena".equals(kind)) ownerTr.dropAdenaTotal += delta;
					else if ("drop".equals(kind)) ownerTr.dropNormalCount++;
					if (rare) ownerTr.dropRareCount++;
				}
			}
			
			if (!isTracked(p))
			{
				return;
			}
			final SessionTracker tr = tracker(p);
			if (id != ADENA_ID)
			{
				final LootEntry le = tr.loot.computeIfAbsent(id, k -> new LootEntry(id, item.getItemName(), icon, item.getReferencePrice()));
				le.count += Math.max(1L, delta > 0L ? delta : item.getCount());
				le.lastTs = now;
			}
			if (now < tr.suppressItemAlertUntil)
			{
				return;
			}
			if (rare && tr.canAlert("drop:" + id, now, 60000L))
			{
				final String payload = "\"itemId\":" + id
					+ ",\"name\":" + str(item.getItemName())
					+ ",\"icon\":" + str(icon)
					+ ",\"count\":" + Math.max(1L, delta > 0L ? delta : item.getCount())
					+ ",\"grade\":" + str(ct.name());
				pushEvent(ownerTgId(p), "rare_drop", p.getName(), payload);
			}
		}
		catch (Exception ignored)
		{
		}
	}
	
	private void onPlayerChat(OnPlayerChat ev)
	{
		try
		{
			final Player sender = ev.getPlayer();
			final ChatType ct = ev.getChatType();
			if ((sender == null) || (ct == null) || AiBotManager.getInstance().isBot(sender))
			{
				return;
			}
			if (ct == ChatType.WHISPER)
			{
				final Player target = ev.getTarget();
				if (isTracked(target) && (target != sender))
				{
					pushEvent(ownerTgId(target), "chat", target.getName(), "\"chatType\":\"WHISPER\",\"from\":" + str(sender.getName()) + ",\"text\":" + str(ev.getText()));
				}
			}
			else if ((ct == ChatType.PARTY) && (sender.getParty() != null))
			{
				for (Player m : sender.getParty().getMembers())
				{
					if (isTracked(m) && (m != sender))
					{
						pushEvent(ownerTgId(m), "chat", m.getName(), "\"chatType\":\"PARTY\",\"from\":" + str(sender.getName()) + ",\"text\":" + str(ev.getText()));
					}
				}
			}
			else if ((ct == ChatType.CLAN) && (sender.getClan() != null))
			{
				for (Player m : sender.getClan().getOnlineMembers(0))
				{
					if (isTracked(m) && (m != sender))
					{
						pushEvent(ownerTgId(m), "chat", m.getName(), "\"chatType\":\"CLAN\",\"from\":" + str(sender.getName()) + ",\"text\":" + str(ev.getText()));
					}
				}
			}
		}
		catch (Exception ignored)
		{
		}
	}
	
	private void telemetryTick()
	{
		try
		{
			final long now = System.currentTimeMillis();
			final boolean doSample = (now - _lastSampleTs) >= 55000L;
			if (doSample)
			{
				_lastSampleTs = now;
			}
			
			for (Player p : World.getPlayers())
			{
				if (!isTracked(p) || !p.isOnline())
				{
					continue;
				}
				final SessionTracker tr = tracker(p);
				if (doSample)
				{
					tr.recordSample(p);
				}
				
				final Item wpn = p.getActiveWeaponInstance();
				if (wpn != null)
				{
					final int shotId = p.isMageClass() ? spiritShotFor(wpn.getTemplate().getCrystalType()) : soulShotFor(wpn.getTemplate().getCrystalType());
					final long cnt = p.getInventory().getInventoryItemCount(shotId, -1);
					if ((cnt < 500) && tr.canAlert("low_shots", now))
					{
						pushEvent(ownerTgId(p), "low_shots", p.getName(), "\"itemId\":" + shotId + ",\"count\":" + cnt);
					}
					if (wpn.isShadowItem() && (wpn.getMana() <= 30) && tr.canAlert("low_shadow", now))
					{
						pushEvent(ownerTgId(p), "low_shadow", p.getName(), "\"weapon\":" + str(wpn.getItemName()) + ",\"mana\":" + wpn.getMana());
					}
				}
				
				final int invSlots = p.getInventory().getSize();
				final int invLimit = Math.max(1, p.getInventoryLimit());
				final int loadPct = p.getMaxLoad() > 0 ? (p.getCurrentLoad() * 100) / p.getMaxLoad() : 0;
				final int slotPct = (invSlots * 100) / invLimit;
				if (((loadPct >= 85) || (slotPct >= 85)) && tr.canAlert("bag_full", now))
				{
					pushEvent(ownerTgId(p), "bag_full", p.getName(), "\"loadPct\":" + loadPct + ",\"slots\":" + invSlots + ",\"limit\":" + invLimit);
				}
			}
			
			drainPendingPayouts();
			
			final RaidBossSpawnManager rbm = RaidBossSpawnManager.getInstance();
			for (Integer bossId : rbm.getSpawns().keySet())
			{
				final RaidBossStatus cur = rbm.getRaidBossStatusId(bossId);
				final RaidBossStatus prev = _lastRbStatus.put(bossId, cur);
				if ((prev == RaidBossStatus.DEAD) && (cur == RaidBossStatus.ALIVE))
				{
					final NpcTemplate tpl = NpcData.getInstance().getTemplate(bossId);
					final String bname = tpl != null ? tpl.getName() : ("Boss #" + bossId);
					final int blvl = tpl != null ? tpl.getLevel() : 0;
					pushEvent(0L, "rb_spawn", _character, "\"bossId\":" + bossId + ",\"name\":" + str(bname) + ",\"level\":" + blvl);
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.FINE, "TelegramBridge: telemetryTick error", e);
		}
	}
	
	private void drainPendingPayouts()
	{
		try (Connection con = DatabaseFactory.getConnection();
			Statement st = con.createStatement();
			ResultSet rs = st.executeQuery("SELECT id, char_id, tg_id, adena, reason FROM tg_payouts"))
		{
			final List<Integer> paidIds = new ArrayList<>();
			while (rs.next())
			{
				final int pid = rs.getInt("id");
				final int charId = rs.getInt("char_id");
				final int adena = rs.getInt("adena");
				final Player seller = World.getPlayer(charId);
				if ((seller != null) && seller.isOnline())
				{
					seller.addAdena(ItemProcessType.SELL, adena, seller, true);
					seller.storeMe();
					paidIds.add(pid);
				}
			}
			if (!paidIds.isEmpty())
			{
				try (PreparedStatement del = con.prepareStatement("DELETE FROM tg_payouts WHERE id=?"))
				{
					for (int id : paidIds)
					{
						del.setInt(1, id);
						del.addBatch();
					}
					del.executeBatch();
				}
			}
		}
		catch (Exception ignored)
		{
		}
	}
	
	private static int soulShotFor(CrystalType g)
	{
		switch (g)
		{
			case D: return 1463;
			case C: return 1464;
			case B: return 1465;
			case A: return 1466;
			case S: return 1467;
			default: return 1835;
		}
	}
	
	private static int spiritShotFor(CrystalType g)
	{
		switch (g)
		{
			case D: return 3948;
			case C: return 3949;
			case B: return 3950;
			case A: return 3951;
			case S: return 3952;
			default: return 3947;
		}
	}
	
	private static Map<String, String> loadConfig()
	{
		final Map<String, String> map = new HashMap<>();
		try
		{
			final Path path = Paths.get("config/Custom/TelegramBridge.ini");
			try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8))
			{
				String line;
				while ((line = reader.readLine()) != null)
				{
					line = line.trim();
					if (line.isEmpty() || line.startsWith("#") || !line.contains("="))
					{
						continue;
					}
					final int idx = line.indexOf('=');
					map.put(line.substring(0, idx).trim().toLowerCase(), line.substring(idx + 1).trim());
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "TelegramBridge: cannot read config", e);
		}
		return map;
	}
	
	private void handle(HttpExchange ex) throws IOException
	{
		String body;
		int code = 200;
		try
		{
			if (!_token.equals(ex.getRequestHeaders().getFirst("X-Token")))
			{
				code = 401;
				body = "{\"ok\":false,\"error\":\"unauthorized\"}";
			}
			else
			{
				final Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
				final String path = ex.getRequestURI().getPath();
				final boolean post = "POST".equalsIgnoreCase(ex.getRequestMethod());
				body = route(path, q, post);
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "TelegramBridge: request failed", e);
			code = 500;
			body = "{\"ok\":false,\"error\":" + str(String.valueOf(e)) + "}";
		}
		
		final byte[] out = body.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
		ex.sendResponseHeaders(code, out.length);
		try (OutputStream os = ex.getResponseBody())
		{
			os.write(out);
		}
	}
	
	private String route(String path, Map<String, String> q, boolean post)
	{
		final long tgId = longOf(q.get("tgId"), 0L);
		final boolean isAdmin = (tgId == 0L) || "1".equals(q.get("admin"));
		
		// Global / account-level endpoints
		switch (path)
		{
			case "/account/roster":
				return accountRoster(tgId, isAdmin);
			case "/account/create":
				return post ? onGame(() -> createCharacter(tgId, intOf(q.get("classId"), 0), "1".equals(q.get("female")), q.getOrDefault("name", ""))) : err("use POST");
			case "/chars":
				return chars(tgId, isAdmin);
			case "/events":
				return events(longOf(q.get("since"), 0L));
			case "/raidbosses":
				return raidbosses(intOf(q.get("page"), 0), q.getOrDefault("filter", "all"), q.getOrDefault("q", ""));
			case "/market":
				return marketList(intOf(q.get("page"), 0), "1".equals(q.get("mine")), tgId, q.getOrDefault("q", ""));
			case "/stores":
				return liveStores(intOf(q.get("page"), 0));
			case "/top":
				return leaderboard(tgId, intOf(q.get("limit"), 100));
			case "/admin":
				return isAdmin ? admin() : err("admin only");
			case "/admin/announce":
				return isAdmin ? (post ? adminAnnounce(q.getOrDefault("text", "")) : err("use POST")) : err("admin only");
			default:
				break;
		}
		
		final String charName = q.get("char");
		final String targetName = (charName != null && !charName.isBlank()) ? charName.trim() : (isAdmin ? _character : firstOwnedChar(tgId));
		if (targetName == null || targetName.isBlank())
		{
			return err("У тебе ще немає персонажів. Створи першого героя!");
		}
		
		Player p = player(targetName);
		if (p == null)
		{
			if (path.startsWith("/chat/") && ownedCharNames(tgId).stream().noneMatch(targetName::equalsIgnoreCase))
			{
				return err("Чат доступний лише для власного персонажа");
			}
			// Auto-wake user's offline character if it exists in DB
			final int cid = CharInfoTable.getInstance().getIdByName(targetName);
			if (cid > 0)
			{
				p = onGamePlayer(() -> AutoOfflineKeeper.spawnOfflineKeeper(cid));
			}
		}
		if (p == null)
		{
			return err("character not online");
		}
		if (!canControl(p, tgId, isAdmin))
		{
			return err("forbidden: character belongs to another user");
		}
		final Player charPlayer = p;
		
		switch (path)
		{
			case "/status":
				return status(charPlayer);
			case "/inventory":
				return inventory(charPlayer, intOf(q.get("page"), 0), q.getOrDefault("cat", "all"), q.getOrDefault("sort", "name"), q.getOrDefault("q", ""));
			case "/equipment":
				return equipment(charPlayer);
			case "/item":
			{
				final Item it = charPlayer.getInventory().getItemByObjectId(intOf(q.get("objId"), -1));
				return ((it == null) || (it.getOwnerId() != charPlayer.getObjectId())) ? err("item not found") : ("{\"ok\":true,\"item\":" + itemJson(it) + ",\"details\":" + itemDetailJson(it.getTemplate(), it, charPlayer) + "}");
			}
			case "/itemtpl":
			{
				final ItemTemplate tpl = ItemData.getInstance().getTemplate(intOf(q.get("itemId"), -1));
				return (tpl == null) ? err("item not found") : ("{\"ok\":true,\"details\":" + itemDetailJson(tpl, null, charPlayer) + "}");
			}
			case "/party":
				return party(charPlayer);
			case "/party/bots":
				return partyBots(charPlayer);
			case "/party/botskills":
				return botSkills(charPlayer, q);
			case "/skills":
				return skills(charPlayer);
			case "/radar":
				return radar(charPlayer, Math.max(500, Math.min(4000, intOf(q.get("range"), 2500))));
			case "/analytics":
				return analytics(charPlayer, q.getOrDefault("window", "1h"));
			case "/drops":
				return dropsInfo(charPlayer, longOf(q.get("since"), 0L), q.getOrDefault("filter", "all"), q.getOrDefault("scope", "party"), intOf(q.get("limit"), 60));
			case "/farm":
				return farmInfo(charPlayer);
			case "/buffs":
				return buffsInfo(charPlayer);
			case "/warehouse":
				return warehouse(charPlayer, intOf(q.get("page"), 0));
			case "/shop":
				return shopInfo(charPlayer, q.getOrDefault("cat", "consume"), q.getOrDefault("grade", "NG"), intOf(q.get("page"), 0), q.getOrDefault("sub", "all"));
			case "/upgrade":
				if (!post) return upgradeInfo(charPlayer);
				break;
			case "/classchange":
				if (!post) return classChangeInfo(charPlayer);
				break;
			case "/enchant":
				if (!post) return enchantInfo(charPlayer);
				break;
			case "/subclass":
				if (!post) return onGame(() -> subclassInfo(charPlayer));
				break;
			case "/fashop":
				return faShopInfo(charPlayer);
			case "/sa":
				return saInfo(charPlayer);
			case "/tattoo":
				return tattooInfo(charPlayer);
			case "/raid":
				if (!post)
				{
					return onGame(() -> raidInfo(charPlayer));
				}
				break;
			default:
				break;
		}
		
		if (!post)
		{
			return err("use POST for " + path);
		}
		
		switch (path)
		{
			case "/account/delete":
				return onGame(() -> deleteCharacter(charPlayer, tgId, isAdmin));
			case "/pause":
				return onGame(() -> pause(charPlayer, true));
			case "/resume":
				return onGame(() -> pause(charPlayer, false));
			case "/townport":
				return onGame(() ->
				{
					final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(charPlayer.getObjectId());
					cfg.paused = true;
					AutoOfflineKeeper.saveConfig(charPlayer.getObjectId(), ownerTgId(charPlayer), cfg);
					syncGlobalMirror(charPlayer, cfg);
					AutoPlayTaskManager.getInstance().stopAutoPlay(charPlayer);
					charPlayer.abortAttack();
					charPlayer.abortCast();
					charPlayer.setTarget(null);
					charPlayer.setInstanceId(0);
					charPlayer.teleToLocation(TOWN, 0, 80);
					charPlayer.onTeleported();
					return ok(charPlayer.getName() + " у місті, фарм на паузі");
				});
			case "/revive":
				return onGame(() ->
				{
					if (!charPlayer.isDead())
					{
						return err("character is alive");
					}
					charPlayer.doRevive();
					charPlayer.setCurrentHpMp(charPlayer.getMaxHp(), charPlayer.getMaxMp());
					charPlayer.setCurrentCp(charPlayer.getMaxCp());
					return ok("revived");
				});
			case "/equip":
			case "/unequip":
				return onGame(() -> equipToggle(charPlayer, intOf(q.get("objId"), -1), path.equals("/equip")));
			case "/use":
				return onGame(() -> useItem(charPlayer, intOf(q.get("objId"), -1)));
			case "/farm/config":
				return onGame(() -> configFarm(charPlayer, q));
			case "/farm/start_at":
				return onGame(() -> startFarmAt(charPlayer, q));
			case "/drops/clear":
				return onGame(() -> clearDrops(charPlayer));
			case "/instance":
				return onGame(() -> controlInstance(charPlayer, q));
			case "/raid":
				return onGame(() -> controlRaid(charPlayer, q));
			case "/teleport":
				return onGame(() -> teleportTo(charPlayer, q.getOrDefault("dest", "giran")));
			case "/autoplay":
				return onGame(() -> controlAutoPlay(charPlayer, q));
			case "/move":
				return onGame(() -> moveTo(charPlayer, intOf(q.get("x"), 0), intOf(q.get("y"), 0), intOf(q.get("z"), Integer.MIN_VALUE)));
			case "/restock":
				return onGame(() -> controlRestock(charPlayer, q));
			case "/party/manage":
				return onGame(() -> manageParty(charPlayer, q));
			case "/party/botskills/set":
				return onGame(() -> setBotSkills(charPlayer, q));
			case "/pbuff":
				return onGame(() -> managePassiveBuffs(charPlayer, q));
			case "/warehouse/deposit":
				return onGame(() -> warehouseTransfer(charPlayer, intOf(q.get("objId"), -1), intOf(q.get("count"), 0), true));
			case "/warehouse/withdraw":
				return onGame(() -> warehouseTransfer(charPlayer, intOf(q.get("objId"), -1), intOf(q.get("count"), 0), false));
			case "/warehouse/deposit_mats":
				return onGame(() -> warehouseDepositMats(charPlayer));
			case "/item/sell":
				return onGame(() -> sellItem(charPlayer, intOf(q.get("objId"), -1), intOf(q.get("count"), 0)));
			case "/item/sell_many":
				return onGame(() -> sellMany(charPlayer, q.getOrDefault("objIds", "")));
			case "/inventory/sell_trash":
				return onGame(() -> sellTrash(charPlayer));
			case "/bank":
				return onGame(() -> bankAction(charPlayer, q.getOrDefault("action", "")));
			case "/shop/buy":
				return onGame(() -> shopBuy(charPlayer, intOf(q.get("itemId"), -1), intOf(q.get("count"), 1), "1".equals(q.get("equip"))));
			case "/sa/insert":
				return onGame(() -> saInsert(charPlayer, intOf(q.get("objId"), -1), intOf(q.get("productId"), -1), "fa".equals(q.get("pay"))));
			case "/tattoo/add":
				return onGame(() -> tattooAdd(charPlayer, intOf(q.get("dyeId"), -1)));
			case "/tattoo/remove":
				return onGame(() -> tattooRemove(charPlayer, intOf(q.get("slot"), -1)));
			case "/fa/exchange":
				return onGame(() -> faExchange(charPlayer, intOf(q.get("count"), 1)));
			case "/fa/sell":
				return onGame(() -> faSell(charPlayer, intOf(q.get("count"), 1)));
			case "/fashop/buy":
				return onGame(() -> faShopBuy(charPlayer, intOf(q.get("itemId"), -1), intOf(q.get("packs"), 1)));
			case "/shop/buy_set":
				return onGame(() -> shopBuySet(charPlayer, intOf(q.get("chestId"), -1), "1".equals(q.get("equip")), "1".equals(q.get("missingOnly"))));
			case "/upgrade":
				return onGame(() -> doWeaponUpgrade(charPlayer, intOf(q.get("objId"), -1)));
			case "/market/list":
				return onGame(() -> marketCreate(charPlayer, tgId, intOf(q.get("objId"), -1), intOf(q.get("count"), 0), intOf(q.get("price"), 0)));
			case "/market/buy":
				return onGame(() -> marketBuy(charPlayer, tgId, intOf(q.get("listingId"), -1)));
			case "/market/cancel":
				return onGame(() -> marketCancel(charPlayer, tgId, isAdmin, intOf(q.get("listingId"), -1)));
			case "/trade/send":
				return onGame(() -> tradeSend(charPlayer, intOf(q.get("objId"), -1), intOf(q.get("count"), 0), intOf(q.get("adena"), 0), q.getOrDefault("to", "")));
			case "/stores/buy":
				return onGame(() -> storeBuy(charPlayer, q.getOrDefault("seller", ""), intOf(q.get("objId"), -1), intOf(q.get("count"), 1)));
			case "/classchange":
				return onGame(() -> doClassChange(charPlayer, intOf(q.get("classId"), -1)));
			case "/subclass/add":
				return onGame(() -> subclassAdd(charPlayer, intOf(q.get("classId"), -1)));
			case "/subclass/switch":
				return onGame(() -> subclassSwitch(charPlayer, intOf(q.get("index"), -1)));
			case "/enchant":
				return onGame(() -> doEnchant(charPlayer, intOf(q.get("itemObjId"), -1), intOf(q.get("scrollObjId"), -1)));
			case "/chat/history":
				return canControl(charPlayer, tgId, false) ? chatHistory(charPlayer) : err("Чат доступний лише для власного персонажа");
			case "/chat/send":
				if (!post) return err("use POST");
				if (!canControl(charPlayer, tgId, false)) return err("Чат доступний лише для власного персонажа");
				return onGame(() -> sendChat(charPlayer, q.getOrDefault("type", "pm"), q.getOrDefault("target", ""), q.getOrDefault("text", "")));
			default:
				return err("unknown endpoint " + path);
		}
	}
	
	private static String firstOwnedChar(long tgId)
	{
		if (tgId <= 0)
		{
			return null;
		}
		final List<String> owned = ownedCharNames(tgId);
		return owned.isEmpty() ? null : owned.get(0);
	}
	
	private Player player(String name)
	{
		final int charId = CharInfoTable.getInstance().getIdByName(name);
		return charId > 0 ? World.getPlayer(charId) : null;
	}
	
	private static String cleanIcon(String icon)
	{
		return icon == null ? "" : icon.toLowerCase(Locale.ROOT).replaceFirst("^icon\\.", "");
	}
	
	private String accountRoster(long tgId, boolean isAdmin)
	{
		final List<String> names = ownedCharNames(tgId);
		if (isAdmin && names.isEmpty())
		{
			if (CharInfoTable.getInstance().getIdByName(_character) > 0)
			{
				names.add(_character);
			}
		}
		
		final StringBuilder sb = new StringBuilder(1024);
		// Characters of linked game accounts do not take Telegram slots.
		final int linkedChars = (tgId > 0) ? Math.max(0, names.size() - CharInfoTable.getInstance().getAccountCharacterCount(accountFor(tgId))) : 0;
		sb.append("{\"ok\":true,\"maxSlots\":").append(MAX_CHARS_PER_USER + linkedChars)
			.append(",\"account\":").append(str(tgId > 0 ? accountFor(tgId) : "admin"))
			.append(",\"chars\":[");
		boolean first = true;
		for (String name : names)
		{
			final Player p = player(name);
			if (!first) sb.append(',');
			first = false;
			if (p != null)
			{
				final long exp = p.getExp();
				final long ls = p.getStat().getExpForLevel(p.getLevel());
				final long le = p.getStat().getExpForLevel(p.getLevel() + 1);
				final double pct = (le > ls) ? Math.max(0, Math.min(100, ((exp - ls) * 100.0) / (le - ls))) : 0;
				final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
				final Item wpn = p.getActiveWeaponInstance();
				sb.append("{\"charId\":").append(p.getObjectId())
					.append(",\"name\":").append(str(p.getName()))
					.append(",\"online\":true")
					.append(",\"level\":").append(p.getLevel())
					.append(",\"class\":").append(str(p.getPlayerClass().name()))
					.append(",\"hp\":").append((int) p.getCurrentHp()).append(",\"maxHp\":").append(p.getMaxHp())
					.append(",\"mp\":").append((int) p.getCurrentMp()).append(",\"maxMp\":").append(p.getMaxMp())
					.append(",\"expPct\":").append(String.format(Locale.ROOT, "%.2f", pct))
					.append(",\"adena\":").append(p.getAdena())
					.append(",\"town\":").append(str(MapRegionData.getInstance().getClosestTownName(p)))
					.append(",\"instanceId\":").append(p.getInstanceId())
					.append(",\"instance\":").append(instanceJson(p))
					.append(",\"paused\":").append(cfg.paused)
					.append(",\"dead\":").append(p.isDead())
					.append(",\"farmMode\":").append(str(cfg.farmMode))
					.append(",\"classReady\":").append(!getNextClasses(p).isEmpty())
					.append(",\"kills\":").append(tracker(p).kills)
					.append(",\"weaponIcon\":").append(str(wpn != null ? cleanIcon(wpn.getTemplate().getIcon()) : "weapon_small_sword_i00"))
					.append('}');
			}
			else
			{
				sb.append("{\"charId\":").append(CharInfoTable.getInstance().getIdByName(name))
					.append(",\"name\":").append(str(name))
					.append(",\"online\":false,\"level\":1,\"class\":\"\",\"hp\":0,\"maxHp\":1,\"mp\":0,\"maxMp\":1,\"expPct\":0,\"adena\":0,\"town\":\"Offline\",\"instanceId\":0,\"paused\":true,\"dead\":false,\"farmMode\":\"auto\",\"classReady\":false,\"kills\":0,\"weaponIcon\":\"weapon_small_sword_i00\"}");
			}
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private String createCharacter(long tgId, int classId, boolean female, String rawName)
	{
		if (tgId <= 0)
		{
			return err("invalid tgId");
		}
		final String name = rawName == null ? "" : rawName.trim();
		if (!name.matches("^[A-Za-z0-9]{3,16}$"))
		{
			return err("Ім'я має містити 3–16 латинських літер або цифр без пробілів");
		}
		if (!STARTER_CLASS_IDS.contains(classId))
		{
			return err("невірний стартовий клас");
		}
		final String account = accountFor(tgId);
		final PlayerTemplate tpl = PlayerTemplateData.getInstance().getTemplate(classId);
		if (tpl == null)
		{
			return err("template not found");
		}
		
		final Player newChar;
		synchronized (CharInfoTable.getInstance())
		{
			if (CharInfoTable.getInstance().getAccountCharacterCount(account) >= MAX_CHARS_PER_USER)
			{
				return err("Досягнуто ліміт: максимум 3 персонажі на акаунт");
			}
			if (CharInfoTable.getInstance().doesCharNameExist(name))
			{
				return err("Ім'я '" + name + "' вже зайняте, обери інше");
			}
			try (Connection con = DatabaseFactory.getConnection();
				PreparedStatement ps = con.prepareStatement("INSERT IGNORE INTO accounts (login, password, lastactive, accessLevel) VALUES (?, '', 0, 0)"))
			{
				ps.setString(1, account);
				ps.executeUpdate();
			}
			catch (Exception e)
			{
				return err("DB account error: " + e.getMessage());
			}
			newChar = Player.create(tpl, account, name, new PlayerAppearance((byte) 0, (byte) 0, (byte) 0, female));
			if (newChar == null)
			{
				return err("Не вдалося створити персонажа");
			}
		}
		
		newChar.setCurrentHp(newChar.getMaxHp());
		newChar.setCurrentMp(newChar.getMaxMp());
		final Location startLoc = tpl.getCreationPoint();
		newChar.setXYZInvisible(startLoc.getX(), startLoc.getY(), startLoc.getZ());
		suppressItemAlerts(newChar);
		
		final Collection<InitialEquipment> classEquipment = InitialEquipmentData.getInstance().getClassEquipment(newChar.getPlayerClass());
		if (classEquipment != null)
		{
			for (InitialEquipment eq : classEquipment)
			{
				final Item item = newChar.getInventory().addItem(ItemProcessType.REWARD, eq.getId(), eq.getCount(), newChar, null);
				if ((item != null) && item.isEquipable() && eq.isEquipped())
				{
					newChar.getInventory().equipItem(item);
				}
			}
		}
		for (SkillLearn sl : SkillTreeData.getInstance().getAvailableSkills(newChar, newChar.getPlayerClass(), false, true))
		{
			final Skill sk = SkillData.getInstance().getSkill(sl.getSkillId(), sl.getSkillLevel());
			if (sk != null)
			{
				newChar.addSkill(sk, true);
			}
		}
		// Starter pack: 25,000 Adena + 500 shots + 30 Greater Healing Potions
		newChar.addAdena(ItemProcessType.REWARD, 25000, newChar, false);
		newChar.getInventory().addItem(ItemProcessType.REWARD, newChar.isMageClass() ? 3947 : 1835, 500, newChar, null);
		newChar.getInventory().addItem(ItemProcessType.REWARD, 1539, 30, newChar, null);
		
		PassiveBuffManager.getInstance().ensurePassiveBuffs(newChar);
		newChar.storeMe();
		newChar.setOnlineStatus(true, false);
		newChar.spawnMe(startLoc.getX(), startLoc.getY(), startLoc.getZ());
		newChar.setOfflinePlay(true);
		newChar.setOnlineStatus(true, true);
		newChar.setRunning();
		
		final AutoOfflineKeeper.CharFarmConfig cfg = new AutoOfflineKeeper.CharFarmConfig();
		cfg.tgId = tgId;
		cfg.paused = true; // Paused until player picks hunting location in wizard!
		AutoOfflineKeeper.registerManaged(newChar.getObjectId(), tgId, cfg);
		
		return "{\"ok\":true,\"name\":" + str(newChar.getName())
			+ ",\"charId\":" + newChar.getObjectId()
			+ ",\"level\":" + newChar.getLevel()
			+ ",\"class\":" + str(newChar.getPlayerClass().name()) + "}";
	}
	
	private String deleteCharacter(Player p, long tgId, boolean isAdmin)
	{
		if (!canControl(p, tgId, isAdmin))
		{
			return err("forbidden");
		}
		if ((p.getAccountName() == null) || !p.getAccountName().startsWith("tg_"))
		{
			return err("Цього героя можна видалити лише з ігрового клієнта");
		}
		final int cid = p.getObjectId();
		final String name = p.getName();
		AutoOfflineKeeper.unregisterManaged(cid);
		AutoPlayTaskManager.getInstance().stopAutoPlay(p);
		AutoUseTaskManager.getInstance().stopAutoUseTask(p);
		if (p.isInParty())
		{
			p.getParty().removePartyMember(p, PartyMessageType.NONE);
		}
		p.deleteMe();
		GameClient.deleteCharByObjId(cid);
		CharInfoTable.getInstance().removeName(cid);
		return ok("Персонаж " + name + " видалений");
	}
	
	private String chars(long tgId, boolean isAdmin)
	{
		final Set<String> names = new LinkedHashSet<>(ownedCharNames(tgId));
		if (isAdmin)
		{
			names.add(_character);
			names.addAll(AutoOfflineKeeper.getKeptCharacters());
			for (Player p : World.getPlayers())
			{
				if ((p != null) && !AiBotManager.getInstance().isBot(p) && !p.isFakePlayer())
				{
					names.add(p.getName());
				}
			}
		}
		final StringBuilder sb = new StringBuilder(512);
		sb.append("{\"ok\":true,\"defaultChar\":").append(str(isAdmin ? _character : names.stream().findFirst().orElse(""))).append(",\"chars\":[");
		boolean first = true;
		for (String name : names)
		{
			final Player p = player(name);
			if (!first) sb.append(',');
			first = false;
			sb.append("{\"name\":").append(str(p != null ? p.getName() : name));
			sb.append(",\"online\":").append(p != null);
			if (p != null)
			{
				sb.append(",\"level\":").append(p.getLevel());
				sb.append(",\"class\":").append(str(p.getPlayerClass().name()));
				sb.append(",\"offlinePlay\":").append(p.isOfflinePlay());
				sb.append(",\"dead\":").append(p.isDead());
				sb.append(",\"town\":").append(str(MapRegionData.getInstance().getClosestTownName(p)));
			}
			else
			{
				sb.append(",\"level\":0,\"class\":\"\",\"offlinePlay\":false,\"dead\":false,\"town\":\"Offline\"");
			}
			sb.append('}');
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private String events(long since)
	{
		final StringBuilder sb = new StringBuilder(1024);
		sb.append("{\"ok\":true,\"lastId\":").append(_eventSeq.get()).append(",\"events\":[");
		boolean first = true;
		for (BridgeEvent ev : _events)
		{
			if (ev.id <= since) continue;
			if (!first) sb.append(',');
			first = false;
			sb.append("{\"id\":").append(ev.id)
				.append(",\"ts\":").append(ev.ts)
				.append(",\"tgId\":").append(ev.tgId)
				.append(",\"type\":").append(str(ev.type))
				.append(",\"char\":").append(str(ev.charName));
			if ((ev.jsonPayload != null) && !ev.jsonPayload.isEmpty())
			{
				sb.append(',').append(ev.jsonPayload);
			}
			sb.append('}');
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private String status(Player p)
	{
		final long exp = p.getExp();
		final long lvlStart = p.getStat().getExpForLevel(p.getLevel());
		final long lvlEnd = p.getStat().getExpForLevel(p.getLevel() + 1);
		final double pct = (lvlEnd > lvlStart) ? Math.max(0, Math.min(100, ((exp - lvlStart) * 100.0) / (lvlEnd - lvlStart))) : 0;
		
		final SessionTracker tr = tracker(p);
		final long elapsedMs = Math.max(1000L, System.currentTimeMillis() - tr.startTs);
		final double hours = elapsedMs / 3600000.0;
		final long expGain = Math.max(0L, exp - tr.startExp);
		final long adenaGain = p.getAdena() - tr.startAdena;
		final long expPerHr = (long) (expGain / hours);
		final long adenaPerHr = (long) (adenaGain / hours);
		final long etaSec = (expPerHr > 0 && lvlEnd > exp) ? ((lvlEnd - exp) * 3600L) / expPerHr : -1L;
		
		final WorldObject tgt = p.getTarget();
		int tgtObjId = 0;
		String tgtName = "";
		int tgtLvl = 0;
		int tgtHp = 0;
		int tgtMaxHp = 0;
		int tgtHpPct = 0;
		boolean tgtChamp = false;
		if ((tgt != null) && tgt.isCreature())
		{
			final Creature tc = tgt.asCreature();
			tgtObjId = tc.getObjectId();
			tgtName = tc.getName();
			tgtLvl = tc.getLevel();
			tgtMaxHp = tc.getMaxHp();
			tgtHp = Math.min(tgtMaxHp, Math.max(0, (int) Math.ceil(tc.getCurrentHp())));
			tgtHpPct = tgtMaxHp > 0 ? Math.max(0, Math.min(100, (int) ((tc.getCurrentHp() * 100) / tgtMaxHp))) : 0;
			tgtChamp = tc.isChampion();
		}
		
		final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
		final Item wpn = p.getActiveWeaponInstance();
		final StringBuilder sb = new StringBuilder(1024);
		sb.append('{').append("\"ok\":true");
		sb.append(",\"name\":").append(str(p.getName()));
		sb.append(",\"level\":").append(p.getLevel());
		sb.append(",\"class\":").append(str(p.getPlayerClass().name()));
		sb.append(",\"exp\":").append(exp);
		sb.append(",\"expPct\":").append(String.format(Locale.ROOT, "%.2f", pct));
		sb.append(",\"sp\":").append(p.getSp());
		sb.append(",\"hp\":").append((int) p.getCurrentHp()).append(",\"maxHp\":").append(p.getMaxHp());
		sb.append(",\"mp\":").append((int) p.getCurrentMp()).append(",\"maxMp\":").append(p.getMaxMp());
		sb.append(",\"cp\":").append((int) p.getCurrentCp()).append(",\"maxCp\":").append(p.getMaxCp());
		sb.append(",\"pAtk\":").append((int) p.getPAtk(null));
		sb.append(",\"pDef\":").append((int) p.getPDef(null));
		sb.append(",\"mAtk\":").append((int) p.getMAtk(null, null));
		sb.append(",\"mDef\":").append((int) p.getMDef(null, null));
		sb.append(",\"pAtkSpd\":").append((int) p.getPAtkSpd());
		sb.append(",\"mAtkSpd\":").append(p.getMAtkSpd());
		sb.append(",\"accuracy\":").append(p.getAccuracy());
		sb.append(",\"evasion\":").append(p.getEvasionRate(null));
		sb.append(",\"crit\":").append(p.getCriticalHit(null, null));
		sb.append(",\"speed\":").append((int) p.getRunSpeed());
		sb.append(",\"weaponIcon\":").append(str(wpn != null ? cleanIcon(wpn.getTemplate().getIcon()) : ""));
		sb.append(",\"weaponName\":").append(str(wpn != null ? wpn.getItemName() : ""));
		sb.append(",\"weaponMana\":").append((wpn != null && wpn.isShadowItem()) ? wpn.getMana() : -1);
		sb.append(",\"adena\":").append(p.getAdena());
		sb.append(",\"goldBars\":").append(p.getInventory().getInventoryItemCount(GOLD_BAR_ID, -1));
		sb.append(",\"load\":").append(p.getCurrentLoad()).append(",\"maxLoad\":").append(p.getMaxLoad());
		sb.append(",\"invSlots\":").append(p.getInventory().getSize()).append(",\"invLimit\":").append(p.getInventoryLimit());
		sb.append(",\"x\":").append(p.getX()).append(",\"y\":").append(p.getY()).append(",\"z\":").append(p.getZ());
		sb.append(",\"town\":").append(str(MapRegionData.getInstance().getClosestTownName(p)));
		sb.append(",\"instanceId\":").append(p.getInstanceId());
		sb.append(",\"instance\":").append(instanceJson(p));
		sb.append(",\"offlinePlay\":").append(p.isOfflinePlay());
		sb.append(",\"autoPlaying\":").append(p.isAutoPlaying());
		sb.append(",\"dead\":").append(p.isDead());
		sb.append(",\"paused\":").append(cfg.paused);
		sb.append(",\"partySize\":").append(p.getParty() == null ? 1 : p.getParty().getMemberCount());
		sb.append(",\"classReady\":").append(!getNextClasses(p).isEmpty());
		final int[] cr = refreshRating(p);
		sb.append(",\"combatRating\":").append(cr[0]);
		sb.append(",\"ratingParts\":{\"level\":").append(cr[1]).append(",\"gear\":").append(cr[2]).append(",\"stats\":").append(cr[3]).append(",\"subs\":").append(cr[4]).append('}');
		sb.append(",\"ratingRank\":").append(isRankable(p) ? rankOf(p.getObjectId()) : 0);
		sb.append(",\"subclassCount\":").append(p.getTotalSubClasses());
		sb.append(",\"subclassActive\":").append(p.isSubClassActive());
		sb.append(",\"baseClassName\":").append(str(className(p.getBaseClass())));
		sb.append(",\"targetObjId\":").append(tgtObjId);
		sb.append(",\"targetName\":").append(str(tgtName));
		sb.append(",\"targetLevel\":").append(tgtLvl);
		sb.append(",\"targetHp\":").append(tgtHp);
		sb.append(",\"targetMaxHp\":").append(tgtMaxHp);
		sb.append(",\"targetHpPct\":").append(tgtHpPct);
		sb.append(",\"targetChampion\":").append(tgtChamp);
		final long nowMs = System.currentTimeMillis();
		while (true)
		{
			final DamageHit head = tr.dmgLog.peekFirst();
			if ((head == null) || ((nowMs - head.ts) <= DMG_TTL_MS))
			{
				break;
			}
			tr.dmgLog.pollFirst();
		}
		sb.append(",\"recentHits\":[");
		boolean firstHit = true;
		for (DamageHit h : tr.dmgLog)
		{
			if ((nowMs - h.ts) > DMG_TTL_MS)
			{
				continue;
			}
			if (!firstHit)
			{
				sb.append(',');
			}
			firstHit = false;
			sb.append("{\"id\":").append(h.seq)
				.append(",\"d\":").append(h.dmg)
				.append(",\"c\":").append(h.crit ? 1 : 0)
				.append(",\"t\":").append(h.targetObjId)
				.append(",\"s\":").append(str(h.skill))
				.append('}');
		}
		sb.append(']');
		sb.append(",\"potHp\":").append(tr.potHp.get());
		sb.append(",\"potMp\":").append(tr.potMp.get());
		sb.append(",\"potCp\":").append(tr.potCp.get());
		sb.append(",\"expOff\":").append(p.getVariables().getBoolean("EXPOFF", false));
		sb.append(",\"skillLog\":[");
		boolean firstUse = true;
		for (SkillUse u : tr.skillLog)
		{
			if (!firstUse)
			{
				sb.append(',');
			}
			firstUse = false;
			sb.append("{\"id\":").append(u.seq)
				.append(",\"ago\":").append(Math.max(0L, nowMs - u.ts))
				.append(",\"sid\":").append(u.skillId)
				.append(",\"n\":").append(str(u.name))
				.append(",\"i\":").append(str(u.icon))
				.append(",\"t\":").append(str(u.target))
				.append(",\"d\":").append(u.dmg.get())
				.append(",\"h\":").append(u.hits.get())
				.append(",\"c\":").append(u.crit)
				.append('}');
		}
		sb.append(']');
		sb.append(",\"kills\":").append(tr.kills);
		sb.append(",\"deaths\":").append(tr.deaths);
		sb.append(",\"expPerHr\":").append(expPerHr);
		sb.append(",\"adenaPerHr\":").append(adenaPerHr);
		sb.append(",\"etaSec\":").append(etaSec);
		sb.append(",\"sessionSec\":").append(elapsedMs / 1000L);
		sb.append('}');
		return sb.toString();
	}
	
	private static String itemCategory(Item it)
	{
		if (it.isWeapon() || it.isArmor()) return "equip";
		final String t = it.getItemType().toString().toUpperCase(Locale.ROOT);
		if (t.contains("RECIPE")) return "recipe";
		if (it.isPotion() || KEEP_CONSUMABLE_IDS.contains(it.getId()) || EnchantItemData.getInstance().getEnchantScroll(it) != null || t.contains("SCROLL") || t.contains("SHOT") || t.contains("ARROW"))
		{
			return "consume";
		}
		return "mats";
	}
	
	private String inventory(Player p, int page, String cat, String sort, String query)
	{
		final String qLower = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
		final List<Item> items = new ArrayList<>();
		for (Item it : p.getInventory().getItems())
		{
			if (!"all".equalsIgnoreCase(cat) && !itemCategory(it).equalsIgnoreCase(cat)) continue;
			if (!qLower.isEmpty() && !it.getItemName().toLowerCase(Locale.ROOT).contains(qLower)) continue;
			items.add(it);
		}
		Comparator<Item> cmp = Comparator.comparingInt((Item i) -> i.getId() == ADENA_ID ? 0 : 1);
		if ("count".equalsIgnoreCase(sort))
		{
			cmp = cmp.thenComparing(Comparator.comparingInt(Item::getCount).reversed()).thenComparing(Item::getItemName);
		}
		else if ("grade".equalsIgnoreCase(sort))
		{
			cmp = cmp.thenComparing(Comparator.comparingInt((Item i) -> i.getTemplate().getCrystalType().ordinal()).reversed()).thenComparing(Item::getItemName);
		}
		else
		{
			cmp = cmp.thenComparing(Item::getItemName);
		}
		items.sort(cmp);
		
		final int pages = Math.max(1, (items.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		final int pg = Math.max(0, Math.min(pages - 1, page));
		final StringBuilder sb = new StringBuilder(2048);
		sb.append("{\"ok\":true,\"page\":").append(pg).append(",\"pages\":").append(pages).append(",\"total\":").append(items.size())
			.append(",\"adena\":").append(p.getAdena()).append(",\"goldBars\":").append(p.getInventory().getInventoryItemCount(GOLD_BAR_ID, -1)).append(",\"items\":[");
		boolean first = true;
		for (int i = pg * PAGE_SIZE; (i < items.size()) && (i < ((pg + 1) * PAGE_SIZE)); i++)
		{
			if (!first) sb.append(',');
			first = false;
			sb.append(itemJson(items.get(i)));
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private String equipment(Player p)
	{
		final StringBuilder sb = new StringBuilder(1536);
		sb.append("{\"ok\":true,\"items\":[");
		boolean first = true;
		final Map<String, Item> bySlot = new LinkedHashMap<>();
		for (Item item : p.getInventory().getItems())
		{
			if (!item.isEquipped()) continue;
			if (!first) sb.append(',');
			first = false;
			sb.append(itemJson(item));
			bySlot.putIfAbsent(item.getTemplate().getBodyPart().name(), item);
		}
		sb.append("],\"paperdoll\":{");
		boolean pf = true;
		for (Map.Entry<String, Item> e : bySlot.entrySet())
		{
			if (!pf) sb.append(',');
			pf = false;
			sb.append(str(e.getKey())).append(':').append(itemJson(e.getValue()));
		}
		// What the 3D viewer needs to pick the body model: base race, sex, and fighter vs mystic root class.
		final org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass root = p.getBaseTemplate().getPlayerClass().getRootClass();
		sb.append("},\"look\":{\"race\":").append(str(p.getBaseTemplate().getRace().name()))
			.append(",\"female\":").append(p.getAppearance().isFemale())
			.append(",\"mystic\":").append(root.isMage())
			.append(",\"cls\":").append(str(p.getPlayerClass().name()))
			.append(",\"name\":").append(str(p.getName()))
			.append(",\"level\":").append(p.getLevel())
			.append("}}");
		return sb.toString();
	}
	
	private static String itemJson(Item item)
	{
		final String type = item.isWeapon() ? "weapon" : (item.isArmor() ? "armor" : "etc");
		final boolean isScroll = EnchantItemData.getInstance().getEnchantScroll(item) != null;
		final StringBuilder sb = new StringBuilder(220);
		sb.append("{\"objId\":").append(item.getObjectId());
		sb.append(",\"itemId\":").append(item.getId());
		sb.append(",\"name\":").append(str(item.getItemName()));
		sb.append(",\"count\":").append(item.getCount());
		sb.append(",\"enchant\":").append(item.getEnchantLevel());
		sb.append(",\"equipped\":").append(item.isEquipped());
		sb.append(",\"equipable\":").append(item.isEquipable());
		sb.append(",\"enchantable\":").append(item.isEnchantable());
		sb.append(",\"isScroll\":").append(isScroll);
		sb.append(",\"grade\":").append(str(item.getTemplate().getCrystalType().name()));
		sb.append(",\"refPrice\":").append(item.getReferencePrice());
		sb.append(",\"sellPrice\":").append(item.getReferencePrice() / 2);
		sb.append(",\"shadowMana\":").append(item.isShadowItem() ? item.getMana() : -1);
		sb.append(",\"slot\":").append(str(item.getTemplate().getBodyPart().name()));
		sb.append(",\"icon\":").append(str(cleanIcon(item.getTemplate().getIcon())));
		sb.append(",\"type\":\"").append(type).append("\"}");
		return sb.toString();
	}
	
	// ---------------------------------------------------------------- Item details (stats, skills, set, compare)
	
	/**
	 * Final item stats the way the game applies them: every stat function of the item, in order, from 0.
	 * Without an item instance (shop/market preview) enchant functions are skipped.
	 */
	@SuppressWarnings("unchecked")
	private static Map<org.l2jmobius.gameserver.mechanics.stats.Stat, Double> itemStats(ItemTemplate tpl, Item item, Player p)
	{
		final List<org.l2jmobius.gameserver.mechanics.stats.functions.AbstractFunction> funcs = new ArrayList<>();
		if (item != null)
		{
			funcs.addAll(tpl.getStatFuncs(item, p));
		}
		else
		{
			final Object tpls = reflectField(tpl, "_funcTemplates");
			if (tpls instanceof List)
			{
				for (Object t : (List<Object>) tpls)
				{
					try
					{
						final org.l2jmobius.gameserver.mechanics.stats.functions.AbstractFunction f = ((org.l2jmobius.gameserver.mechanics.stats.functions.FuncTemplate) t).getFunc(p, p, (Item) null, (Object) tpl);
						if (f != null)
						{
							funcs.add(f);
						}
					}
					catch (Exception e)
					{
						// condition needing a real item: skip
					}
				}
			}
		}
		funcs.sort(Comparator.comparingInt(org.l2jmobius.gameserver.mechanics.stats.functions.AbstractFunction::getOrder));
		final Map<org.l2jmobius.gameserver.mechanics.stats.Stat, Double> out = new LinkedHashMap<>();
		for (org.l2jmobius.gameserver.mechanics.stats.functions.AbstractFunction f : funcs)
		{
			try
			{
				final double cur = out.getOrDefault(f.getStat(), 0d);
				out.put(f.getStat(), f.calc(p, p, null, cur));
			}
			catch (Exception e)
			{
				// enchant function without an item instance
			}
		}
		out.values().removeIf(v -> Math.abs(v) < 0.0001);
		return out;
	}
	
	private static void appendStats(StringBuilder sb, Map<org.l2jmobius.gameserver.mechanics.stats.Stat, Double> stats)
	{
		sb.append('[');
		boolean first = true;
		for (Map.Entry<org.l2jmobius.gameserver.mechanics.stats.Stat, Double> e : stats.entrySet())
		{
			if (!first)
			{
				sb.append(',');
			}
			first = false;
			sb.append("{\"k\":").append(str(e.getKey().name())).append(",\"v\":").append(Math.round(e.getValue() * 100) / 100.0).append('}');
		}
		sb.append(']');
	}
	
	private static void appendSkill(StringBuilder sb, org.l2jmobius.gameserver.mechanics.skill.Skill sk, String kind, boolean active)
	{
		sb.append("{\"name\":").append(str(sk.getName())).append(",\"level\":").append(sk.getLevel()).append(",\"kind\":").append(str(kind)).append(",\"active\":").append(active);
		sb.append(",\"fx\":");
		appendSkillFx(sb, sk);
		sb.append('}');
	}
	
	/**
	 * What a passive item/set skill changes: its stat functions as {stat, op (add/sub/mul/div/set), value, conditional}.
	 */
	@SuppressWarnings("unchecked")
	private static void appendSkillFx(StringBuilder sb, org.l2jmobius.gameserver.mechanics.skill.Skill sk)
	{
		final List<Object> templates = new ArrayList<>();
		final Object own = reflectField(sk, "_funcTemplates");
		if (own instanceof List)
		{
			templates.addAll((List<Object>) own);
		}
		for (org.l2jmobius.gameserver.mechanics.skill.EffectScope scope : org.l2jmobius.gameserver.mechanics.skill.EffectScope.values())
		{
			final List<org.l2jmobius.gameserver.mechanics.effects.AbstractEffect> effects = sk.getEffects(scope);
			if (effects == null) continue;
			for (org.l2jmobius.gameserver.mechanics.effects.AbstractEffect e : effects)
			{
				if ((e != null) && (e.getFuncTemplates() != null))
				{
					templates.addAll(e.getFuncTemplates());
				}
			}
		}
		sb.append('[');
		boolean first = true;
		for (Object o : templates)
		{
			if (!(o instanceof org.l2jmobius.gameserver.mechanics.stats.functions.FuncTemplate)) continue;
			final org.l2jmobius.gameserver.mechanics.stats.functions.FuncTemplate t = (org.l2jmobius.gameserver.mechanics.stats.functions.FuncTemplate) o;
			String op = "add";
			final Object ctor = reflectField(t, "_constructor");
			if (ctor instanceof java.lang.reflect.Constructor)
			{
				op = ((java.lang.reflect.Constructor<?>) ctor).getDeclaringClass().getSimpleName().replace("Func", "").toLowerCase(Locale.ROOT);
			}
			if (!first) sb.append(',');
			first = false;
			sb.append("{\"k\":").append(str(t.getStat().name())).append(",\"op\":").append(str(op)).append(",\"v\":").append(Math.round(t.getValue() * 1000) / 1000.0);
			sb.append(",\"cond\":").append(reflectField(t, "_applyCond") != null).append('}');
		}
		sb.append(']');
	}
	
	/**
	 * The item worn where this body part goes; two-handed, full-armor and paired-jewel parts have no direct paperdoll slot.
	 */
	private static Item wornForSlot(Player p, BodyPart part)
	{
		final org.l2jmobius.gameserver.entity.itemcontainer.Inventory inv = p.getInventory();
		switch (part.name())
		{
			case "R_HAND":
			case "LR_HAND":
				return inv.getPaperdollItem(org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_RHAND);
			case "FULL_ARMOR":
			case "ALLDRESS":
				return inv.getPaperdollItem(org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_CHEST);
			case "R_EAR":
			case "L_EAR":
			case "LR_EAR":
			{
				final Item r = inv.getPaperdollItem(org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_REAR);
				return (r != null) ? r : inv.getPaperdollItem(org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_LEAR);
			}
			case "R_FINGER":
			case "L_FINGER":
			case "LR_FINGER":
			{
				final Item r = inv.getPaperdollItem(org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_RFINGER);
				return (r != null) ? r : inv.getPaperdollItem(org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_LFINGER);
			}
			default:
				return inv.getPaperdollItemByBodyPart(part);
		}
	}
	
	private static String itemDetailJson(ItemTemplate tpl, Item item, Player p)
	{
		final StringBuilder sb = new StringBuilder(768);
		final int enchant = (item == null) ? 0 : item.getEnchantLevel();
		sb.append("{\"itemId\":").append(tpl.getId());
		sb.append(",\"name\":").append(str(tpl.getName()));
		sb.append(",\"icon\":").append(str(cleanIcon(tpl.getIcon())));
		sb.append(",\"grade\":").append(str(tpl.getCrystalType().name()));
		sb.append(",\"type\":").append(str(tpl.isWeapon() ? "weapon" : tpl.isArmor() ? "armor" : "etc"));
		sb.append(",\"kind\":").append(str(String.valueOf(tpl.getItemType())));
		sb.append(",\"slot\":").append(str(tpl.getBodyPart().name()));
		sb.append(",\"weight\":").append(tpl.getWeight());
		sb.append(",\"refPrice\":").append(tpl.getReferencePrice());
		sb.append(",\"crystals\":").append(tpl.isCrystallizable() ? tpl.getCrystalCount(enchant) : 0);
		sb.append(",\"tradeable\":").append(tpl.isTradeable());
		sb.append(",\"dropable\":").append(tpl.isDropable());
		sb.append(",\"sellable\":").append(tpl.isSellable());
		sb.append(",\"depositable\":").append(tpl.isDepositable());
		sb.append(",\"stats\":");
		appendStats(sb, itemStats(tpl, item, p));
		if (tpl instanceof org.l2jmobius.gameserver.entity.item.Weapon)
		{
			final org.l2jmobius.gameserver.entity.item.Weapon w = (org.l2jmobius.gameserver.entity.item.Weapon) tpl;
			sb.append(",\"weapon\":{\"ss\":").append(w.getSoulShotCount()).append(",\"sps\":").append(w.getSpiritShotCount());
			sb.append(",\"mp\":").append(w.getMpConsume()).append(",\"range\":").append(w.getBaseAttackRange()).append(",\"magic\":").append(w.isMagicWeapon()).append('}');
		}
		
		// Item skills: passive bonuses, SA, and the +4 enchant skill.
		sb.append(",\"skills\":[");
		boolean first = true;
		final org.l2jmobius.gameserver.mechanics.skill.holders.SkillHolder[] skills = tpl.getSkills();
		if (skills != null)
		{
			for (org.l2jmobius.gameserver.mechanics.skill.holders.SkillHolder h : skills)
			{
				final org.l2jmobius.gameserver.mechanics.skill.Skill sk = (h == null) ? null : h.getSkill();
				if (sk == null) continue;
				if (!first) sb.append(',');
				first = false;
				appendSkill(sb, sk, "item", true);
			}
		}
		final org.l2jmobius.gameserver.mechanics.skill.Skill e4 = tpl.getEnchant4Skill();
		if (e4 != null)
		{
			if (!first) sb.append(',');
			appendSkill(sb, e4, "enchant4", enchant >= 4);
		}
		sb.append(']');
		
		// Armor set the item belongs to (via the chest itself, or the chest the hero wears).
		org.l2jmobius.gameserver.data.holders.ArmorSet set = null;
		final org.l2jmobius.gameserver.data.xml.ArmorSetData asd = org.l2jmobius.gameserver.data.xml.ArmorSetData.getInstance();
		if (asd.isArmorSet(tpl.getId()))
		{
			set = asd.getSet(tpl.getId());
		}
		else
		{
			final int slot = org.l2jmobius.gameserver.entity.itemcontainer.Inventory.getPaperdollIndex(tpl.getBodyPart());
			final Item chest = p.getInventory().getPaperdollItem(org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_CHEST);
			if ((chest != null) && (slot >= 0) && asd.isArmorSet(chest.getId()))
			{
				final org.l2jmobius.gameserver.data.holders.ArmorSet cs = asd.getSet(chest.getId());
				if (cs.containItem(slot, tpl.getId()) || ((tpl.getBodyPart() == BodyPart.L_HAND) && cs.containShield(tpl.getId())))
				{
					set = cs;
				}
			}
		}
		if (set != null)
		{
			final boolean complete = set.containAll(p);
			sb.append(",\"set\":{\"complete\":").append(complete);
			final ItemTemplate chestTpl = ItemData.getInstance().getTemplate(set.getChestId());
			sb.append(",\"chest\":").append(str(chestTpl == null ? "?" : chestTpl.getName()));
			sb.append(",\"str\":").append(set.getSTR()).append(",\"dex\":").append(set.getDEX()).append(",\"con\":").append(set.getCON());
			sb.append(",\"int\":").append(set.getINT()).append(",\"men\":").append(set.getMEN()).append(",\"wit\":").append(set.getWIT());
			sb.append(",\"skills\":[");
			boolean f2 = true;
			for (org.l2jmobius.gameserver.mechanics.skill.holders.SkillHolder h : set.getSkills())
			{
				final org.l2jmobius.gameserver.mechanics.skill.Skill sk = h.getSkill();
				if (sk == null) continue;
				if (!f2) sb.append(',');
				f2 = false;
				appendSkill(sb, sk, "set", complete);
			}
			for (org.l2jmobius.gameserver.mechanics.skill.holders.SkillHolder h : set.getShieldSkillId())
			{
				final org.l2jmobius.gameserver.mechanics.skill.Skill sk = h.getSkill();
				if (sk == null) continue;
				if (!f2) sb.append(',');
				f2 = false;
				appendSkill(sb, sk, "shield", complete && set.containShield(p));
			}
			for (org.l2jmobius.gameserver.mechanics.skill.holders.SkillHolder h : set.getEnchant6skillId())
			{
				final org.l2jmobius.gameserver.mechanics.skill.Skill sk = h.getSkill();
				if (sk == null) continue;
				if (!f2) sb.append(',');
				f2 = false;
				appendSkill(sb, sk, "enchant6", complete && set.isEnchanted6(p));
			}
			sb.append("]}");
		}
		
		// What the hero wears in that slot now, to compare.
		if (tpl.isEquipable() && ((item == null) || !item.isEquipped()))
		{
			final Item worn = wornForSlot(p, tpl.getBodyPart());
			if ((worn != null) && (worn != item))
			{
				sb.append(",\"compare\":{\"name\":").append(str(worn.getItemName())).append(",\"enchant\":").append(worn.getEnchantLevel());
				sb.append(",\"grade\":").append(str(worn.getTemplate().getCrystalType().name())).append(",\"stats\":");
				appendStats(sb, itemStats(worn.getTemplate(), worn, p));
				sb.append('}');
			}
		}
		return sb.append('}').toString();
	}
	
	private String party(Player p)
	{
		final Party party = p.getParty();
		final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
		final PartyDistributionType dist = (party != null) ? party.getDistributionType() : AutoOfflineKeeper.resolveLootType(cfg.partyLoot);
		final StringBuilder sb = new StringBuilder(768);
		sb.append("{\"ok\":true,\"targetSize\":").append(cfg.targetPartySize)
			.append(",\"autoParty\":").append(cfg.autoParty)
			.append(",\"ownCharsFirst\":").append(cfg.ownCharsFirst)
			.append(",\"savedPartyCount\":").append(cfg.savedPartyMembers.size())
			.append(",\"loot\":").append(dist.getId())
			.append(",\"lootName\":").append(str(dist.name()))
			.append(",\"isLeader\":").append((party == null) || party.isLeader(p))
			.append(",\"members\":[");
		if (party != null)
		{
			boolean first = true;
			for (Player m : party.getMembers())
			{
				if (m == null) continue;
				if (!first) sb.append(',');
				first = false;
				sb.append("{\"objId\":").append(m.getObjectId())
					.append(",\"name\":").append(str(m.getName()))
					.append(",\"level\":").append(m.getLevel())
					.append(",\"class\":").append(str(m.getPlayerClass().name()))
					.append(",\"hpPct\":").append(m.getMaxHp() > 0 ? (int) ((m.getCurrentHp() * 100) / m.getMaxHp()) : 0)
					.append(",\"mpPct\":").append(m.getMaxMp() > 0 ? (int) ((m.getCurrentMp() * 100) / m.getMaxMp()) : 0)
					.append(",\"dead\":").append(m.isDead())
					.append(",\"leader\":").append(party.isLeader(m))
					.append(",\"healer\":").append(hasHealSkill(m))
					.append(",\"inSameInstance\":").append(m.getInstanceId() == p.getInstanceId())
					.append(",\"isBot\":").append(AiBotManager.getInstance().isBot(m)).append('}');
			}
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private String partyBots(Player p)
	{
		final Party myParty = p.getParty();
		final List<Player> list = new ArrayList<>();
		for (Player bot : AiBotManager.getInstance().getBots())
		{
			if ((bot == null) || !bot.isOnline() || bot.isDead() || bot.isInStoreMode() || AiBotManager.getInstance().isTempBot(bot)) continue;
			if (Math.abs(bot.getLevel() - p.getLevel()) > 9) continue;
			list.add(bot);
		}
		list.sort(Comparator.comparingInt((Player b) -> Math.abs(b.getLevel() - p.getLevel())).thenComparing(Player::getName));
		final StringBuilder sb = new StringBuilder(1024);
		sb.append("{\"ok\":true,\"bots\":[");
		boolean first = true;
		int shown = 0;
		for (Player b : list)
		{
			if (shown++ >= 24) break;
			if (!first) sb.append(',');
			first = false;
			final boolean inMine = (myParty != null) && (b.getParty() == myParty);
			sb.append("{\"name\":").append(str(b.getName()))
				.append(",\"level\":").append(b.getLevel())
				.append(",\"class\":").append(str(b.getPlayerClass().name()))
				.append(",\"healer\":").append(hasHealSkill(b))
				.append(",\"inMyParty\":").append(inMine)
				.append(",\"busy\":").append(b.isInParty() && !inMine).append('}');
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private static Player findPartyBot(Player p, Map<String, String> q)
	{
		final Player bot = World.getPlayer(intOf(q.get("bot"), -1));
		if ((bot == null) || !AiBotManager.getInstance().isBot(bot) || (p.getParty() == null) || (bot.getParty() != p.getParty()))
		{
			return null;
		}
		return bot;
	}
	
	private String botSkills(Player p, Map<String, String> q)
	{
		final Player bot = findPartyBot(p, q);
		if (bot == null) return err("Цього бота немає у твоєму паті");
		final AiBotManager manager = AiBotManager.getInstance();
		final StringBuilder sb = new StringBuilder(2048);
		sb.append("{\"ok\":true,\"bot\":{\"objId\":").append(bot.getObjectId())
			.append(",\"name\":").append(str(bot.getName()))
			.append(",\"level\":").append(bot.getLevel())
			.append(",\"class\":").append(str(bot.getPlayerClass().name())).append('}')
			.append(",\"custom\":").append(manager.getCustomPartySkills(bot) != null)
			.append(",\"healPct\":").append(manager.getPartyHealPercent(bot))
			.append(",\"skills\":[");
		boolean first = true;
		for (Skill s : manager.getConfigurableSkills(bot))
		{
			if (!first) sb.append(',');
			first = false;
			sb.append("{\"id\":").append(s.getId())
				.append(",\"name\":").append(str(s.getName()))
				.append(",\"level\":").append(s.getLevel())
				.append(",\"role\":").append(str(AiBotManager.getSkillRole(s)))
				.append(",\"on\":").append(manager.isPartySkillEnabled(bot, s))
				.append(",\"desc\":").append(str(skillDesc(s.getId(), s.getLevel())))
				.append(",\"icon\":").append(str(cleanIcon(s.getIcon()))).append('}');
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private String setBotSkills(Player p, Map<String, String> q)
	{
		final Player bot = findPartyBot(p, q);
		if (bot == null) return err("Цього бота немає у твоєму паті");
		final AiBotManager manager = AiBotManager.getInstance();
		switch (q.getOrDefault("action", ""))
		{
			case "toggle":
			{
				final Skill skill = bot.getKnownSkill(intOf(q.get("skill"), -1));
				if ((skill == null) || !AiBotManager.isConfigurableSkill(skill)) return err("Бот не знає цього скіла");
				manager.togglePartySkill(bot, skill.getId());
				bot.getVariables().saveNow();
				return ok(skill.getName() + (manager.isPartySkillEnabled(bot, skill) ? ": увімкнено" : ": вимкнено"));
			}
			case "all":
				manager.setAllPartySkills(bot, true);
				bot.getVariables().saveNow();
				return ok(bot.getName() + ": усі скіли увімкнено");
			case "none":
				manager.setAllPartySkills(bot, false);
				bot.getVariables().saveNow();
				return ok(bot.getName() + ": усі скіли вимкнено");
			case "reset":
				manager.resetPartySkills(bot);
				bot.getVariables().saveNow();
				return ok(bot.getName() + ": стандартні скіли");
			case "heal":
				manager.setPartyHealPercent(bot, intOf(q.get("pct"), AiBotManager.DEFAULT_PARTY_HEAL_PCT));
				bot.getVariables().saveNow();
				return ok(bot.getName() + ": хіл при HP < " + manager.getPartyHealPercent(bot) + "%");
			default:
				return err("Невідома дія");
		}
	}
	
	private static boolean hasHealSkill(Player p)
	{
		if (p == null) return false;
		for (Skill skill : p.getAllSkills())
		{
			if ((skill != null) && skill.isActive() && !skill.isToggle() && skill.hasEffectType(EffectType.HEAL))
			{
				return true;
			}
		}
		return false;
	}
	
	private String skills(Player p)
	{
		final StringBuilder sb = new StringBuilder(1536);
		sb.append("{\"ok\":true,\"skills\":[");
		boolean first = true;
		for (Skill s : p.getAllSkills())
		{
			if (s == null) continue;
			if (!first) sb.append(',');
			first = false;
			sb.append("{\"id\":").append(s.getId())
				.append(",\"name\":").append(str(s.getName()))
				.append(",\"level\":").append(s.getLevel())
				.append(",\"passive\":").append(!s.isActive())
				.append(",\"buff\":").append((s.getId() >= 50000) && (s.getId() <= 50099))
				.append(",\"toggle\":").append(s.isToggle())
				.append(",\"mpConsume\":").append(s.getMpConsume())
				.append(",\"autoUse\":").append(p.getAutoUseSettings().isAutoSkill(s.getId()))
				.append(",\"hpConsume\":").append(s.getHpConsume())
				.append(",\"reuse\":").append(s.getReuseDelay())
				.append(",\"range\":").append(s.getCastRange())
				.append(",\"cast\":").append(s.getHitTime())
				.append(",\"duration\":").append(s.getAbnormalTime())
				.append(",\"desc\":").append(str(skillDesc(s.getId(), s.getLevel())))
				.append(",\"icon\":").append(str(cleanIcon(s.getIcon()))).append('}');
		}
		sb.append("]}");
		return sb.toString();
	}
	
	/** Skill descriptions exported from the client's skillname-e.dat (id, first level a text applies to, text). */
	private static volatile Map<Integer, java.util.TreeMap<Integer, String>> SKILL_DESC;
	
	private static String skillDesc(int id, int level)
	{
		Map<Integer, java.util.TreeMap<Integer, String>> m = SKILL_DESC;
		if (m == null)
		{
			m = new HashMap<>();
			try
			{
				for (String line : Files.readAllLines(Paths.get("data/scripts/custom/TelegramBridge_skilldesc.tsv"), StandardCharsets.UTF_8))
				{
					if (line.isEmpty() || (line.charAt(0) == '#')) continue;
					final String[] f = line.split("\t", 3);
					if (f.length < 3) continue;
					m.computeIfAbsent(Integer.parseInt(f[0]), k -> new java.util.TreeMap<>()).put(Integer.parseInt(f[1]), f[2]);
				}
			}
			catch (Exception e)
			{
				LOGGER.warning("Skill descriptions: " + e);
			}
			SKILL_DESC = m;
		}
		final java.util.TreeMap<Integer, String> byLvl = m.get(id);
		if (byLvl == null) return "";
		final Map.Entry<Integer, String> e = byLvl.floorEntry(level);
		return e != null ? e.getValue() : byLvl.firstEntry().getValue();
	}
	
	/** Extra per-creature state for the 3D scene: height, facing, current target, action. */
	private static String castKind(Skill skill)
	{
		return !skill.hasNegativeEffect() ? "b" : (skill.isMagic() ? "m" : "p");
	}

	private static void appendLive(StringBuilder sb, Creature c, Creature self)
	{
		final WorldObject t = c.getTarget();
		final Skill cast = c.isCastingNow() ? c.getLastSkillCast() : null;
		final String act = c.isDead() ? "dead" : (cast != null ? "cast" : (c.isAttackingNow() ? "atk" : (c.isMoving() ? "move" : (c.isInCombat() ? "fight" : "idle"))));
		sb.append(",\"oid\":").append(c.getObjectId())
			.append(",\"dz\":").append(c.getZ() - self.getZ())
			.append(",\"h\":").append(c.getHeading())
			.append(",\"tgt\":").append((t == null) ? 0 : t.getObjectId())
			.append(",\"act\":").append(str(act))
			.append(",\"cast\":").append(str(cast == null ? "" : cast.getName()))
			.append(",\"skillId\":").append(cast == null ? 0 : cast.getDisplayId())
			.append(",\"skillLevel\":").append(cast == null ? 0 : cast.getDisplayLevel())
			.append(",\"ck\":").append(str(cast == null ? "" : castKind(cast)))
			.append(",\"hp\":").append(c.getMaxHp() > 0 ? (int) ((c.getCurrentHp() * 100) / c.getMaxHp()) : 0);
		if (c.isPlayer() && c.isRunning() && c.isMoving())
		{
			final double moveRate = c.getMovementSpeedMultiplier();
			if (Double.isFinite(moveRate) && (moveRate > 0))
			{
				sb.append(",\"moveRate\":").append(moveRate);
			}
		}
		if (c.isPlayer() && "atk".equals(act))
		{
			final long end = c.getAttackEndTime();
			final long left = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime());
			final int cycle = c.calculateTimeBetweenAttacks();
			final int duration = c.getAttackType() == WeaponType.BOW ? ((cycle + c.calculateReuseTime(c.getActiveWeaponItem())) / 2) : cycle;
			if ((left > 0) && (left <= duration))
			{
				sb.append(",\"attack\":{\"id\":").append(str(Long.toString(end)))
					.append(",\"left\":").append(left).append(",\"ms\":").append(duration).append('}');
			}
		}
		sb.append(",\"casts\":[");
		final long now = System.currentTimeMillis();
		boolean first = true;
		for (Creature.RecentCast event : c.getRecentCasts())
		{
			final long age = Math.max(0, now - event.startedAt());
			if ((event.instanceId() != c.getInstanceId()) || (age > Math.max(2000, event.duration())))
			{
				continue;
			}
			if (!first)
			{
				sb.append(',');
			}
			first = false;
			sb.append("{\"id\":").append(event.sequence())
				.append(",\"n\":").append(str(event.skill().getName()))
				.append(",\"skillId\":").append(event.skill().getDisplayId())
				.append(",\"skillLevel\":").append(event.skill().getDisplayLevel())
				.append(",\"ck\":").append(str(castKind(event.skill())))
				.append(",\"tgt\":").append(event.targetId())
				.append(",\"ms\":").append(event.duration())
				.append(",\"age\":").append(age).append('}');
		}
		sb.append(']');
	}
	
	private static String selfLive(Player p)
	{
		final StringBuilder sb = new StringBuilder(160);
		sb.append(",\"autoPlaying\":").append(p.isAutoPlaying());
		appendLive(sb, p, p);
		return sb.toString();
	}
	
	/** Compact look of a player for the 3D battle view: base race/sex/mystic and worn item icons. */
	private static String lookJson(Player pl)
	{
		final org.l2jmobius.gameserver.entity.itemcontainer.Inventory inv = pl.getInventory();
		final StringBuilder sb = new StringBuilder(260);
		sb.append(",\"lk\":{\"r\":").append(str(pl.getBaseTemplate().getRace().name()))
			.append(",\"f\":").append(pl.getAppearance().isFemale() ? 1 : 0)
			.append(",\"m\":").append(pl.getBaseTemplate().getPlayerClass().getRootClass().isMage() ? 1 : 0);
		final int[] slots = { org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_CHEST, org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_LEGS, org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_GLOVES, org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_FEET, org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_RHAND, org.l2jmobius.gameserver.entity.itemcontainer.Inventory.PAPERDOLL_LHAND };
		final String[] keys = { "c", "l", "g", "b", "w", "s" };
		for (int i = 0; i < slots.length; i++)
		{
			final Item it = inv.getPaperdollItem(slots[i]);
			if (it == null) continue;
			if ((i == 5) && it.isWeapon()) continue; // two-handed weapon also sits in the left hand slot
			sb.append(",\"").append(keys[i]).append("\":{\"n\":").append(str(it.getItemName())).append(",\"i\":").append(str(cleanIcon(it.getTemplate().getIcon())));
			if ((i == 4) && (it.getEnchantLevel() > 0)) sb.append(",\"e\":").append(it.getEnchantLevel());
			sb.append('}');
		}
		return sb.append('}').toString();
	}
	
	private void onRadarMobDeath(OnCreatureDeath event)
	{
		if (!(event.getTarget() instanceof Monster mob))
		{
			return;
		}
		synchronized (_mobDeaths)
		{
			_mobDeaths.addLast(new RadarMobDeath(mob.getObjectId(), mob.getInstanceId(), mob.getX(), mob.getY(), mob.getZ(), mob.getHeading(), System.currentTimeMillis()));
			if (_mobDeaths.size() > MAX_MOB_DEATHS)
			{
				_mobDeaths.removeFirst();
			}
		}
	}

	private String radarMobDeaths(Player p, int range)
	{
		final StringBuilder result = new StringBuilder();
		final long cutoff = System.currentTimeMillis() - MOB_DEATH_TTL_MS;
		final long rangeSquared = (long) range * range;
		synchronized (_mobDeaths)
		{
			while (!_mobDeaths.isEmpty() && (_mobDeaths.peekFirst().time() < cutoff))
			{
				_mobDeaths.removeFirst();
			}
			for (RadarMobDeath death : _mobDeaths)
			{
				if (death.instanceId() != p.getInstanceId()) continue;
				final long dx = (long) death.x() - p.getX();
				final long dy = (long) death.y() - p.getY();
				if (((dx * dx) + (dy * dy)) > rangeSquared) continue;
				if (!result.isEmpty()) result.append(',');
				result.append("{\"oid\":").append(death.oid()).append(",\"dx\":").append(dx).append(",\"dy\":").append(dy)
					.append(",\"dz\":").append(death.z() - p.getZ()).append(",\"h\":").append(death.heading()).append('}');
			}
		}
		return result.toString();
	}

	private String radar(Player p, int range)
	{
		final StringBuilder mobs = new StringBuilder(1024);
		final StringBuilder party = new StringBuilder(512);
		final StringBuilder others = new StringBuilder(512);
		final StringBuilder drops = new StringBuilder(512);
		final boolean[] mf = { true }, pf = { true }, of = { true }, df = { true };
		final int[] counts = { 0, 0, 0, 0, 0 };
		final Party myParty = p.getParty();
		
		World.forEachVisibleObjectInRange(p, Creature.class, range, c ->
		{
			if ((c == null) || (c == p) || (c.getInstanceId() != p.getInstanceId())) return;
			final int dx = c.getX() - p.getX();
			final int dy = c.getY() - p.getY();
			if (c instanceof Monster)
			{
				final Monster m = (Monster) c;
				if (m.isDead() || (counts[0] >= 120)) return;
				counts[0]++;
				final boolean champ = m.isChampion();
				if (champ) counts[1]++;
				final int hpPct = m.getMaxHp() > 0 ? (int) ((m.getCurrentHp() * 100) / m.getMaxHp()) : 0;
				if (!mf[0]) mobs.append(',');
				mf[0] = false;
				mobs.append("{\"id\":").append(m.getObjectId()).append(",\"dx\":").append(dx).append(",\"dy\":").append(dy)
					.append(",\"name\":").append(str(m.isSuperChampion() ? m.getName() + " [×200]" : m.getName())).append(",\"level\":").append(m.getLevel())
					.append(",\"hpPct\":").append(hpPct).append(",\"champ\":").append(champ).append(",\"raid\":").append(m.isRaid()).append(",\"nid\":").append(m.getId());
				appendLive(mobs, m, p);
				mobs.append('}');
			}
			else if (c.isPlayer())
			{
				final Player pl = c.asPlayer();
				final boolean inParty = (myParty != null) && (pl.getParty() == myParty);
				final StringBuilder dst = inParty ? party : others;
				final boolean[] flg = inParty ? pf : of;
				if (inParty) counts[2]++; else counts[3]++;
				if (!flg[0]) dst.append(',');
				flg[0] = false;
				dst.append("{\"dx\":").append(dx).append(",\"dy\":").append(dy)
					.append(",\"name\":").append(str(pl.getName())).append(",\"level\":").append(pl.getLevel())
					.append(",\"dead\":").append(pl.isDead()).append(",\"bot\":").append(AiBotManager.getInstance().isBot(pl))
					.append(",\"cls\":").append(str(pl.getPlayerClass().name())).append(lookJson(pl));
				appendLive(dst, pl, p);
				dst.append('}');
			}
		});
		
		World.forEachVisibleObjectInRange(p, Item.class, range, it ->
		{
			if ((it == null) || (it.getInstanceId() != p.getInstanceId()) || (counts[4] >= 60)) return;
			counts[4]++;
			if (!df[0]) drops.append(',');
			df[0] = false;
			drops.append("{\"dx\":").append(it.getX() - p.getX()).append(",\"dy\":").append(it.getY() - p.getY())
				.append(",\"name\":").append(str(it.getItemName())).append(",\"count\":").append(it.getCount()).append('}');
		});
		
		final WorldObject tgt = p.getTarget();
		final StringBuilder tgtJson = new StringBuilder();
		if ((tgt != null) && tgt.isCreature())
		{
			final Creature tc = tgt.asCreature();
			final int hpPct = tc.getMaxHp() > 0 ? (int) ((tc.getCurrentHp() * 100) / tc.getMaxHp()) : 0;
			tgtJson.append("{\"name\":").append(str(tc.getName()))
				.append(",\"level\":").append(tc.getLevel())
				.append(",\"hpPct\":").append(hpPct)
				.append(",\"dx\":").append(tc.getX() - p.getX())
				.append(",\"dy\":").append(tc.getY() - p.getY())
				.append(",\"champ\":").append(tc.isChampion())
				.append(",\"id\":").append(tc.getObjectId()).append('}');
		}
		else
		{
			tgtJson.append("null");
		}
		
		return "{\"ok\":true,\"range\":" + range
			+ ",\"self\":{\"name\":" + str(p.getName()) + ",\"x\":" + p.getX() + ",\"y\":" + p.getY() + ",\"z\":" + p.getZ() + ",\"heading\":" + p.getHeading() + ",\"town\":" + str(MapRegionData.getInstance().getClosestTownName(p)) + ",\"instanceId\":" + p.getInstanceId()
			+ ",\"cls\":" + str(p.getPlayerClass().name()) + ",\"mp\":" + (p.getMaxMp() > 0 ? (int) ((p.getCurrentMp() * 100) / p.getMaxMp()) : 0) + lookJson(p) + selfLive(p) + "}"
			+ ",\"target\":" + tgtJson
			+ ",\"mobDeaths\":[" + radarMobDeaths(p, range) + "]"
			+ ",\"counts\":{\"mobs\":" + counts[0] + ",\"champs\":" + counts[1] + ",\"party\":" + counts[2] + ",\"players\":" + counts[3] + ",\"drops\":" + counts[4] + "}"
			+ ",\"mobs\":[" + mobs + "],\"party\":[" + party + "],\"players\":[" + others + "],\"drops\":[" + drops + "]}";
	}
	
	private String analytics(Player p, String window)
	{
		final SessionTracker tr = tracker(p);
		final long now = System.currentTimeMillis();
		final long winMs = "24h".equalsIgnoreCase(window) ? 86400000L : ("6h".equalsIgnoreCase(window) ? 21600000L : 3600000L);
		final long cutoff = now - winMs;
		
		final long durMs = Math.max(1000L, now - tr.startTs);
		final double hrs = durMs / 3600000.0;
		final long expGained = Math.max(0L, p.getExp() - tr.startExp);
		final long adenaGained = p.getAdena() - tr.startAdena;
		final long expPerHr = (long) (expGained / hrs);
		final long adenaPerHr = (long) (adenaGained / hrs);
		final long killsPerHr = (long) (tr.kills / hrs);
		final long lvlEnd = p.getStat().getExpForLevel(p.getLevel() + 1);
		final long etaSec = (expPerHr > 0 && lvlEnd > p.getExp()) ? ((lvlEnd - p.getExp()) * 3600L) / expPerHr : -1L;
		
		final List<Sample> all;
		synchronized (tr)
		{
			all = new ArrayList<>();
			for (Sample s : tr.samples)
			{
				if (s.ts >= cutoff) all.add(s);
			}
			if (all.isEmpty() && !tr.samples.isEmpty()) all.add(tr.samples.peekFirst());
		}
		
		final List<String> points = new ArrayList<>();
		final int step = Math.max(1, all.size() / 48);
		for (int i = 0; i < all.size(); i += step)
		{
			final Sample cur = all.get(i);
			final Sample prev = (i > 0) ? all.get(Math.max(0, i - step)) : cur;
			final double dtHrs = Math.max(1.0 / 60.0, (cur.ts - prev.ts) / 3600000.0);
			final long rExp = (i == 0) ? expPerHr : (long) (Math.max(0L, cur.exp - prev.exp) / dtHrs);
			final long rAd = (i == 0) ? adenaPerHr : (long) ((cur.adena - prev.adena) / dtHrs);
			points.add("{\"ts\":" + cur.ts + ",\"expPerHr\":" + rExp + ",\"adenaPerHr\":" + rAd + "}");
		}
		
		final List<LootEntry> loot = new ArrayList<>(tr.loot.values());
		loot.sort(Comparator.comparingLong((LootEntry l) -> Math.max(1L, l.refPrice) * l.count).reversed());
		final StringBuilder lsb = new StringBuilder(1024);
		int lc = 0;
		for (LootEntry l : loot)
		{
			if (lc++ >= 12) break;
			if (lc > 1) lsb.append(',');
			lsb.append("{\"itemId\":").append(l.itemId)
				.append(",\"name\":").append(str(l.name))
				.append(",\"icon\":").append(str(l.icon))
				.append(",\"count\":").append(l.count).append('}');
		}
		
		return "{\"ok\":true,\"window\":" + str(window)
			+ ",\"durationSec\":" + (durMs / 1000L)
			+ ",\"kills\":" + tr.kills
			+ ",\"killsPerHr\":" + killsPerHr
			+ ",\"deaths\":" + tr.deaths
			+ ",\"expGained\":" + expGained
			+ ",\"expPerHr\":" + expPerHr
			+ ",\"adenaGained\":" + adenaGained
			+ ",\"adenaPerHr\":" + adenaPerHr
			+ ",\"etaSec\":" + etaSec
			+ ",\"series\":[" + String.join(",", points) + "]"
			+ ",\"topLoot\":[" + lsb + "]}";
	}
	
	private String dropsInfo(Player p, long since, String filter, String scope, int limit)
	{
		final SessionTracker tr = tracker(p);
		final int maxItems = Math.max(1, Math.min(MAX_DROP_LOG, limit));
		final long now = System.currentTimeMillis();
		final boolean selfOnly = "self".equalsIgnoreCase(scope);
		final String flt = (filter == null) ? "all" : filter.toLowerCase(Locale.ROOT);
		
		final List<DropLogEntry> matched = new ArrayList<>();
		for (DropLogEntry e : tr.dropLog)
		{
			if (e.seq <= since) continue;
			if (selfOnly && !e.isSelf) continue;
			if ("spoil".equals(flt) && !"spoil".equals(e.kind)) continue;
			if ("rare".equals(flt) && !e.rare) continue;
			if ("drop".equals(flt) && !"drop".equals(e.kind) && !"adena".equals(e.kind)) continue;
			matched.add(e);
		}
		
		final StringBuilder sb = new StringBuilder(2048);
		sb.append("{\"ok\":true,\"lastSeq\":").append(tr.dropSeq.get())
			.append(",\"stats\":{\"total\":").append(tr.dropTotal)
			.append(",\"spoil\":").append(tr.dropSpoilCount)
			.append(",\"drop\":").append(tr.dropNormalCount)
			.append(",\"rare\":").append(tr.dropRareCount)
			.append(",\"adena\":").append(tr.dropAdenaTotal)
			.append("},\"items\":[");
		
		int written = 0;
		for (int i = matched.size() - 1; (i >= 0) && (written < maxItems); i--)
		{
			final DropLogEntry e = matched.get(i);
			if (written > 0) sb.append(',');
			written++;
			sb.append("{\"seq\":").append(e.seq)
				.append(",\"ts\":").append(e.ts)
				.append(",\"agoSec\":").append(Math.max(0L, (now - e.ts) / 1000L))
				.append(",\"kind\":").append(str(e.kind))
				.append(",\"who\":").append(str(e.who))
				.append(",\"bot\":").append(e.isBot)
				.append(",\"self\":").append(e.isSelf)
				.append(",\"by\":").append(str(e.by))
				.append(",\"mob\":").append(str(e.mob))
				.append(",\"itemId\":").append(e.itemId)
				.append(",\"name\":").append(str(e.name))
				.append(",\"icon\":").append(str(e.icon))
				.append(",\"grade\":").append(str(e.grade))
				.append(",\"count\":").append(e.count)
				.append(",\"rare\":").append(e.rare).append('}');
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private String clearDrops(Player p)
	{
		final SessionTracker tr = tracker(p);
		tr.dropLog.clear();
		tr.dropTotal = 0;
		tr.dropSpoilCount = 0;
		tr.dropNormalCount = 0;
		tr.dropRareCount = 0;
		tr.dropAdenaTotal = 0L;
		return ok("Лог дропу очищено");
	}
	
	private String farmInfo(Player p)
	{
		final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
		final StringBuilder sb = new StringBuilder(1024);
		sb.append("{\"ok\":true");
		sb.append(",\"paused\":").append(cfg.paused);
		sb.append(",\"mode\":").append(str(cfg.farmMode));
		sb.append(",\"prefRoom\":").append(cfg.prefRoom);
		sb.append(",\"prefDiff\":").append(str(cfg.prefDiff));
		sb.append(",\"prefTier\":").append(cfg.prefTier);
		sb.append(",\"targetPartySize\":").append(cfg.targetPartySize);
		sb.append(",\"autoParty\":").append(cfg.autoParty);
		sb.append(",\"ownCharsFirst\":").append(cfg.ownCharsFirst);
		sb.append(",\"instanceId\":").append(p.getInstanceId());
		sb.append(",\"instance\":").append(instanceJson(p));
		sb.append(",\"town\":").append(str(MapRegionData.getInstance().getClosestTownName(p)));
		sb.append(",\"autoPlaying\":").append(p.isAutoPlaying());
		sb.append(",\"pickup\":").append(p.getAutoPlaySettings().doPickup());
		sb.append(",\"shortRange\":").append(p.getAutoPlaySettings().isShortRange());
		sb.append(",\"respectful\":").append(p.getAutoPlaySettings().isRespectfulHunting());
		sb.append(",\"noMove\":").append(p.getAutoPlaySettings().isNoMove());
		sb.append(",\"nextTargetMode\":").append(p.getAutoPlaySettings().getNextTargetMode());
		sb.append(",\"autoPotionPercent\":").append(p.getAutoPlaySettings().getAutoPotionPercent());
		sb.append(",\"autoMpPercent\":").append(p.getVariables().getInt(AUTO_MP_VAR, AUTO_MP_DEFAULT));
		sb.append(",\"manaPotions\":").append(p.getInventory().getInventoryItemCount(MANA_POTION_ID, -1));
		sb.append(",\"restock\":").append(restockJson(p));
		sb.append(",\"autoSkills\":[");
		boolean sf = true;
		for (Integer sid : p.getAutoUseSettings().getAutoSkills())
		{
			final Skill sk = p.getKnownSkill(sid);
			if (sk == null) continue;
			if (!sf) sb.append(',');
			sf = false;
			sb.append("{\"id\":").append(sid).append(",\"name\":").append(str(sk.getName())).append(",\"icon\":").append(str(cleanIcon(sk.getIcon()))).append('}');
		}
		sb.append("],\"zones\":[");
		for (int i = 0; i < AutoOfflineKeeper.HUNTING_ZONE_NAMES.length; i++)
		{
			if (i > 0) sb.append(',');
			sb.append(str(AutoOfflineKeeper.HUNTING_ZONE_NAMES[i]));
		}
		sb.append("],\"rooms\":[5,10,15,20,25,30,35,40,45,50,55,60,65,70,75,80]}");
		return sb.toString();
	}
	
	private String buffsInfo(Player p)
	{
		final StringBuilder act = new StringBuilder(1024);
		boolean af = true;
		for (BuffInfo bi : p.getEffectList().getBuffs())
		{
			if ((bi == null) || (bi.getSkill() == null)) continue;
			final Skill sk = bi.getSkill();
			if (!af) act.append(',');
			af = false;
			act.append("{\"id\":").append(sk.getId())
				.append(",\"name\":").append(str(sk.getName()))
				.append(",\"level\":").append(sk.getLevel())
				.append(",\"timeSec\":").append(bi.getTime())
				.append(",\"icon\":").append(str(cleanIcon(sk.getIcon()))).append('}');
		}
		
		final PassiveBuffManager pbm = PassiveBuffManager.getInstance();
		final StringBuilder grp = new StringBuilder(1024);
		boolean gf = true;
		for (Map.Entry<String, int[]> e : pbm.getExclusiveGroups().entrySet())
		{
			if (!gf) grp.append(',');
			gf = false;
			grp.append("{\"key\":").append(str(e.getKey())).append(",\"title\":").append(str(pbm.getGroupTitle(e.getKey()))).append(",\"options\":[");
			boolean of = true;
			for (int id : e.getValue())
			{
				if (!of) grp.append(',');
				of = false;
				final Skill sk = p.getKnownSkill(id);
				grp.append("{\"id\":").append(id)
					.append(",\"label\":").append(str(pbm.getLabel(id)))
					.append(",\"active\":").append(sk != null)
					.append(",\"icon\":").append(str(passiveIcon(id))).append('}');
			}
			grp.append("]}");
		}
		final boolean berserk = p.getKnownSkill(PassiveBuffManager.BERSERKER_PASSIVE_ID) != null;
		return "{\"ok\":true,\"berserk\":" + berserk + ",\"active\":[" + act + "],\"groups\":[" + grp + "]}";
	}
	
	private static String passiveIcon(int skillId)
	{
		switch (skillId)
		{
			case 50060: return "skill1363";
			case 50061: return "skill1355";
			case 50062: return "skill1356";
			case 50063: return "skill1357";
			case 50064: return "skill1413";
			case 50065: return "skill1414";
			case 50066: return "skill1388";
			case 50067: return "skill1389";
			case 50068: return "skill4699";
			case 50069: return "skill4700";
			case 50070: return "skill4702";
			case 50071: return "skill4703";
			case 50072: return "skill1354";
			case 50073: return "skill1362";
			case 50074: return "skill1062";
			default: return "skill1040";
		}
	}
	
	private String warehouse(Player p, int page)
	{
		final List<Item> items = new ArrayList<>(p.getWarehouse().getItems());
		items.sort(Comparator.comparingInt((Item i) -> i.getId() == ADENA_ID ? 0 : 1).thenComparing(Item::getItemName));
		final int pages = Math.max(1, (items.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		final int pg = Math.max(0, Math.min(pages - 1, page));
		final StringBuilder sb = new StringBuilder(1536);
		sb.append("{\"ok\":true,\"page\":").append(pg).append(",\"pages\":").append(pages).append(",\"total\":").append(items.size())
			.append(",\"adena\":").append(p.getWarehouse().getAdena()).append(",\"items\":[");
		boolean first = true;
		for (int i = pg * PAGE_SIZE; (i < items.size()) && (i < ((pg + 1) * PAGE_SIZE)); i++)
		{
			if (!first) sb.append(',');
			first = false;
			sb.append(itemJson(items.get(i)));
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private static boolean isJewelPart(BodyPart bp)
	{
		return (bp == BodyPart.NECK) || (bp == BodyPart.R_EAR) || (bp == BodyPart.L_EAR) || (bp == BodyPart.LR_EAR)
			|| (bp == BodyPart.R_FINGER) || (bp == BodyPart.L_FINGER) || (bp == BodyPart.LR_FINGER);
	}
	
	private static CrystalType parseGrade(String g)
	{
		if (g == null) return CrystalType.NONE;
		switch (g.trim().toUpperCase(Locale.ROOT))
		{
			case "D": return CrystalType.D;
			case "C": return CrystalType.C;
			case "B": return CrystalType.B;
			case "A": return CrystalType.A;
			case "S": return CrystalType.S;
			default: return CrystalType.NONE;
		}
	}
	
	private static boolean isPetPart(BodyPart bp)
	{
		switch (bp.name())
		{
			case "WOLF":
			case "HATCHLING":
			case "STRIDER":
			case "BABYPET":
			case "GREATWOLF":
				return true;
			default:
				return false;
		}
	}
	
	private static int gradeOrder(CrystalType g)
	{
		if ((g == null) || (g == CrystalType.NONE)) return 0;
		if (g == CrystalType.D) return 1;
		if (g == CrystalType.C) return 2;
		return 3;
	}
	
	private static String gradeLabel(CrystalType g)
	{
		return ((g == null) || (g == CrystalType.NONE)) ? "NG" : g.name();
	}
	
	private static final class UpgradeNode
	{
		final int itemId;
		final String name;
		final String icon;
		final CrystalType grade;
		final int pAtk;
		final int mAtk;
		final int price;
		final boolean magic;
		final String weaponType;
		final boolean twoHand;
		
		UpgradeNode(int itemId, String name, String icon, CrystalType grade, int pAtk, int mAtk, int price, boolean magic, String weaponType, boolean twoHand)
		{
			this.itemId = itemId;
			this.name = name;
			this.icon = icon;
			this.grade = grade;
			this.pAtk = pAtk;
			this.mAtk = mAtk;
			this.price = price;
			this.magic = magic;
			this.weaponType = weaponType;
			this.twoHand = twoHand;
		}
		
		int primary()
		{
			return magic ? mAtk : pAtk;
		}
	}
	
	private static volatile Map<String, List<UpgradeNode>> UPGRADE_LADDERS = null;
	
	private static String weaponLadderKey(Weapon w)
	{
		if (w == null) return null;
		final WeaponType wt = w.getItemType();
		if ((wt == null) || (wt == WeaponType.NONE) || (wt == WeaponType.ETC) || (wt == WeaponType.FISHINGROD) || (wt == WeaponType.FLAG) || (wt == WeaponType.OWNTHING))
		{
			return null;
		}
		String wtName = wt.name();
		final boolean twoHand;
		if (wt == WeaponType.FIST)
		{
			wtName = "DUALFIST";
			twoHand = true;
		}
		else
		{
			final BodyPart bp = w.getBodyPart();
			if ((bp != BodyPart.R_HAND) && (bp != BodyPart.LR_HAND)) return null;
			twoHand = (bp == BodyPart.LR_HAND);
		}
		return wtName + "|" + (twoHand ? "2H" : "1H") + "|" + (w.isMagicWeapon() ? "M" : "P");
	}
	
	private static boolean isExcludedUpgradeWeapon(ItemTemplate tpl)
	{
		if (!(tpl instanceof Weapon)) return true;
		final String nm = tpl.getName();
		if ((nm == null) || (nm.length() < 3) || nm.contains(" - ") || nm.contains("NPC") || nm.contains("Test") || nm.contains("Wolf")) return true;
		if (nm.startsWith("Shadow ") || nm.startsWith("Sealed ") || nm.startsWith("Monster Only") || nm.startsWith("Event ")
			|| nm.startsWith("For NPC") || nm.startsWith("Test ") || nm.startsWith("Chrono ") || nm.startsWith("Frintezza") || nm.startsWith("Doll "))
		{
			return true;
		}
		final String ic = (tpl.getIcon() == null) ? "" : tpl.getIcon().toLowerCase(Locale.ROOT);
		return !ic.startsWith("icon.weapon_") || ic.contains("etc_pet_") || ic.contains("pet_");
	}
	
	private static synchronized Map<String, List<UpgradeNode>> getUpgradeLadders(Player p)
	{
		if (UPGRADE_LADDERS != null) return UPGRADE_LADDERS;
		final Map<String, List<UpgradeNode>> raw = new HashMap<>();
		for (ItemTemplate tpl : ItemData.getInstance().getAllItems())
		{
			if ((tpl == null) || isExcludedUpgradeWeapon(tpl)) continue;
			final CrystalType g = tpl.getCrystalType();
			if (gradeOrder(g) > 2) continue;
			if (!tpl.isTradeable() || !tpl.isSellable() || tpl.isHeroItem() || (tpl.getDuration() > 0)) continue;
			final int price = tpl.getReferencePrice();
			if ((price < 500) || (price > 7000000) || ((g == CrystalType.NONE) && (price > 350000))) continue;
			final Weapon w = (Weapon) tpl;
			final String key = weaponLadderKey(w);
			if (key == null) continue;
			final Map<Stat, Double> st = itemStats(tpl, null, p);
			final int pAtk = (int) Math.round(st.getOrDefault(Stat.POWER_ATTACK, 0d));
			final int mAtk = (int) Math.round(st.getOrDefault(Stat.MAGIC_ATTACK, 0d));
			final int primary = w.isMagicWeapon() ? mAtk : pAtk;
			if (primary <= 0) continue;
			final boolean twoHand = key.contains("|2H|");
			final String wtName = key.substring(0, key.indexOf('|'));
			raw.computeIfAbsent(key, k -> new ArrayList<>())
				.add(new UpgradeNode(tpl.getId(), tpl.getName(), cleanIcon(tpl.getIcon()), g, pAtk, mAtk, price, w.isMagicWeapon(), wtName, twoHand));
		}
		final Map<String, List<UpgradeNode>> out = new LinkedHashMap<>();
		for (Map.Entry<String, List<UpgradeNode>> e : raw.entrySet())
		{
			final List<UpgradeNode> list = e.getValue();
			list.sort(Comparator.comparingInt((UpgradeNode n) -> gradeOrder(n.grade))
				.thenComparingInt(UpgradeNode::primary)
				.thenComparingInt(n -> n.price)
				.thenComparingInt(n -> n.itemId));
			final List<UpgradeNode> dedup = new ArrayList<>();
			int lastGrade = -1;
			int lastPrimary = -1;
			int lastPrice = -1;
			for (UpgradeNode n : list)
			{
				final int gOrd = gradeOrder(n.grade);
				final int prim = n.primary();
				if ((gOrd == lastGrade) && (prim == lastPrimary)) continue;
				if ((prim <= lastPrimary) || (n.price < lastPrice)) continue;
				dedup.add(n);
				lastGrade = gOrd;
				lastPrimary = prim;
				lastPrice = n.price;
			}
			if (!dedup.isEmpty())
			{
				out.put(e.getKey(), Collections.unmodifiableList(dedup));
			}
		}
		UPGRADE_LADDERS = out;
		return out;
	}
	
	private static final class UpgradeCandidate
	{
		final boolean eligible;
		final boolean maxed;
		final String reason;
		final List<UpgradeNode> chain;
		final int curIndex;
		final UpgradeNode next;
		final long cost;
		final int pAtk;
		final int mAtk;
		
		UpgradeCandidate(boolean eligible, boolean maxed, String reason, List<UpgradeNode> chain, int curIndex, UpgradeNode next, long cost, int pAtk, int mAtk)
		{
			this.eligible = eligible;
			this.maxed = maxed;
			this.reason = reason;
			this.chain = chain;
			this.curIndex = curIndex;
			this.next = next;
			this.cost = cost;
			this.pAtk = pAtk;
			this.mAtk = mAtk;
		}
	}
	
	private static UpgradeCandidate analyzeWeaponUpgrade(Player p, Item item)
	{
		if ((item == null) || !(item.getTemplate() instanceof Weapon))
		{
			return new UpgradeCandidate(false, false, "Не є зброєю", Collections.emptyList(), -1, null, 0L, 0, 0);
		}
		final Weapon w = (Weapon) item.getTemplate();
		final Map<Stat, Double> st = itemStats(w, null, p);
		final int pAtk = (int) Math.round(st.getOrDefault(Stat.POWER_ATTACK, 0d));
		final int mAtk = (int) Math.round(st.getOrDefault(Stat.MAGIC_ATTACK, 0d));
		final CrystalType curGrade = w.getCrystalType();
		final int curOrd = gradeOrder(curGrade);
		if (curOrd > 2)
		{
			return new UpgradeCandidate(false, false, "Покращення доступне лише NG → D → C (B/A/S не покращуються)", Collections.emptyList(), -1, null, 0L, pAtk, mAtk);
		}
		if (item.isHeroItem() || item.isShadowItem() || (w.getDuration() > 0) || item.isQuestItem())
		{
			return new UpgradeCandidate(false, false, "Особлива або тимчасова зброя не покращується", Collections.emptyList(), -1, null, 0L, pAtk, mAtk);
		}
		final String key = weaponLadderKey(w);
		final List<UpgradeNode> chain = (key == null) ? null : getUpgradeLadders(p).get(key);
		if ((chain == null) || chain.isEmpty())
		{
			return new UpgradeCandidate(false, false, "Для цього типу зброї немає гілки покращення", Collections.emptyList(), -1, null, 0L, pAtk, mAtk);
		}
		final int curPrim = w.isMagicWeapon() ? mAtk : pAtk;
		int curIdx = -1;
		UpgradeNode next = null;
		for (int i = 0; i < chain.size(); i++)
		{
			final UpgradeNode n = chain.get(i);
			if (n.itemId == w.getId())
			{
				curIdx = i;
			}
			if ((next == null) && ((gradeOrder(n.grade) > curOrd) || ((gradeOrder(n.grade) == curOrd) && (n.primary() > curPrim))))
			{
				next = n;
			}
		}
		if (next == null)
		{
			return new UpgradeCandidate(true, true, "Досягнуто максимум гілки C-grade!", chain, curIdx >= 0 ? curIdx : (chain.size() - 1), null, 0L, pAtk, mAtk);
		}
		final long credit = (w.isSellable() && (w.getReferencePrice() > 0)) ? ((long) w.getReferencePrice() * 70L / 100L) : 0L;
		final long cost = Math.max(500L, next.price - credit);
		return new UpgradeCandidate(true, false, "", chain, curIdx, next, cost, pAtk, mAtk);
	}
	
	private String upgradeInfo(Player p)
	{
		final List<Item> weapons = new ArrayList<>();
		for (Item it : p.getInventory().getItems())
		{
			if ((it != null) && it.isWeapon() && !it.isQuestItem())
			{
				weapons.add(it);
			}
		}
		final Map<Integer, UpgradeCandidate> analysis = new HashMap<>();
		for (Item w : weapons)
		{
			analysis.put(w.getObjectId(), analyzeWeaponUpgrade(p, w));
		}
		weapons.sort((a, b) ->
		{
			final int eq = Boolean.compare(b.isEquipped(), a.isEquipped());
			if (eq != 0) return eq;
			final UpgradeCandidate ca = analysis.get(a.getObjectId());
			final UpgradeCandidate cb = analysis.get(b.getObjectId());
			final int ua = (ca.eligible && !ca.maxed) ? 0 : (ca.eligible ? 1 : 2);
			final int ub = (cb.eligible && !cb.maxed) ? 0 : (cb.eligible ? 1 : 2);
			if (ua != ub) return Integer.compare(ua, ub);
			return Integer.compare(a.getTemplate().getCrystalType().ordinal(), b.getTemplate().getCrystalType().ordinal());
		});
		
		final long adena = p.getAdena();
		final StringBuilder sb = new StringBuilder(4096);
		sb.append("{\"ok\":true,\"adena\":").append(adena)
			.append(",\"goldBars\":").append(p.getInventory().getInventoryItemCount(GOLD_BAR_ID, -1))
			.append(",\"weapons\":[");
		boolean first = true;
		for (Item it : weapons)
		{
			final Weapon w = (Weapon) it.getTemplate();
			final UpgradeCandidate uc = analysis.get(it.getObjectId());
			if (!first) sb.append(',');
			first = false;
			final UpgradeNode nx = uc.next;
			final boolean canAfford = (nx != null) && (uc.cost <= Integer.MAX_VALUE) && (adena >= uc.cost);
			final boolean gradeJump = (nx != null) && (nx.grade != w.getCrystalType());
			sb.append("{\"objId\":").append(it.getObjectId())
				.append(",\"itemId\":").append(w.getId())
				.append(",\"name\":").append(str(w.getName()))
				.append(",\"icon\":").append(str(cleanIcon(w.getIcon())))
				.append(",\"grade\":").append(str(gradeLabel(w.getCrystalType())))
				.append(",\"type\":").append(str(String.valueOf(w.getItemType())))
				.append(",\"twoHand\":").append(w.getBodyPart() == BodyPart.LR_HAND)
				.append(",\"magic\":").append(w.isMagicWeapon())
				.append(",\"enchant\":").append(it.getEnchantLevel())
				.append(",\"equipped\":").append(it.isEquipped())
				.append(",\"pAtk\":").append(uc.pAtk)
				.append(",\"mAtk\":").append(uc.mAtk)
				.append(",\"eligible\":").append(uc.eligible)
				.append(",\"maxed\":").append(uc.maxed)
				.append(",\"reason\":").append(str(uc.reason))
				.append(",\"stepIndex\":").append(uc.curIndex)
				.append(",\"totalSteps\":").append(uc.chain.size())
				.append(",\"cost\":").append(uc.cost)
				.append(",\"credit\":").append((nx == null) ? 0L : (nx.price - uc.cost))
				.append(",\"canAfford\":").append(canAfford)
				.append(",\"gradeJump\":").append(gradeJump);
			if (nx != null)
			{
				sb.append(",\"next\":{\"itemId\":").append(nx.itemId)
					.append(",\"name\":").append(str(nx.name))
					.append(",\"icon\":").append(str(nx.icon))
					.append(",\"grade\":").append(str(gradeLabel(nx.grade)))
					.append(",\"pAtk\":").append(nx.pAtk)
					.append(",\"mAtk\":").append(nx.mAtk)
					.append(",\"price\":").append(nx.price).append('}');
			}
			else
			{
				sb.append(",\"next\":null");
			}
			sb.append(",\"chain\":[");
			// Cumulative Adena needed to reach each node from the current weapon, step by step.
			long cum = 0L;
			UpgradeNode prevNode = null;
			for (int i = 0; i < uc.chain.size(); i++)
			{
				if (i > 0) sb.append(',');
				final UpgradeNode cn = uc.chain.get(i);
				final String state;
				if ((uc.curIndex >= 0) && (i == uc.curIndex)) state = "current";
				else if ((nx != null) && (cn.itemId == nx.itemId)) state = "next";
				else if ((uc.curIndex >= 0) && (i < uc.curIndex)) state = "done";
				else if ((uc.curIndex < 0) && ((nx == null) || (gradeOrder(cn.grade) < gradeOrder(nx.grade)) || ((gradeOrder(cn.grade) == gradeOrder(nx.grade)) && (cn.primary() < nx.primary())))) state = "done";
				else state = "future";
				long reach = 0L;
				if (cn == nx)
				{
					cum = uc.cost;
					prevNode = cn;
					reach = cum;
				}
				else if (prevNode != null)
				{
					cum += Math.max(500L, cn.price - ((long) prevNode.price * 70L / 100L));
					prevNode = cn;
					reach = cum;
				}
				final boolean nodeAfford = (reach > 0) && (adena >= reach);
				sb.append("{\"step\":").append(i + 1)
					.append(",\"itemId\":").append(cn.itemId)
					.append(",\"name\":").append(str(cn.name))
					.append(",\"icon\":").append(str(cn.icon))
					.append(",\"grade\":").append(str(gradeLabel(cn.grade)))
					.append(",\"pAtk\":").append(cn.pAtk)
					.append(",\"mAtk\":").append(cn.mAtk)
					.append(",\"price\":").append(cn.price)
					.append(",\"state\":").append(str(state))
					.append(",\"cost\":").append(reach)
					.append(",\"canAfford\":").append((cn == nx) ? canAfford : nodeAfford).append('}');
			}
			sb.append("]}");
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private String doWeaponUpgrade(Player p, int objId)
	{
		final Item item = p.getInventory().getItemByObjectId(objId);
		if ((item == null) || (item.getOwnerId() != p.getObjectId())) return err("Зброю не знайдено");
		final UpgradeCandidate uc = analyzeWeaponUpgrade(p, item);
		if (!uc.eligible || uc.next == null) return err(uc.reason.isEmpty() ? "Цю зброю не можна покращити" : uc.reason);
		if ((uc.cost <= 0) || (uc.cost > Integer.MAX_VALUE) || (p.getAdena() < uc.cost))
		{
			return err("Недостатньо Adena (потрібно " + uc.cost + ")");
		}
		final boolean wasEquipped = item.isEquipped();
		final String oldName = item.getItemName();
		final String oldGrade = gradeLabel(item.getTemplate().getCrystalType());
		final int keepEnchant = item.getEnchantLevel();
		final UpgradeNode nx = uc.next;
		if (wasEquipped)
		{
			p.getInventory().unEquipItemInSlot(item.getLocationSlot());
		}
		if (!p.reduceAdena(ItemProcessType.BUY, (int) uc.cost, p, true)) return err("Помилка списання Adena");
		if (p.getInventory().destroyItem(ItemProcessType.FEE, item, 1, p, null) == null) return err("Не вдалося забрати стару зброю");
		suppressItemAlerts(p);
		final Item created = p.getInventory().addItem(ItemProcessType.BUY, nx.itemId, 1, p, true);
		if (created == null) return err("Помилка створення нової зброї");
		// The enchant level carries over to the upgraded weapon.
		if (keepEnchant > 0)
		{
			created.setEnchantLevel(keepEnchant);
			created.updateDatabase();
		}
		if (wasEquipped && created.isEquipable())
		{
			p.useEquippableItem(created, true);
			final boolean isMage = nx.magic || p.isMageClass();
			final int shotId = isMage
				? (nx.grade == CrystalType.D ? 3948 : nx.grade == CrystalType.C ? 3949 : 3947)
				: (nx.grade == CrystalType.D ? 1463 : nx.grade == CrystalType.C ? 1464 : 1835);
			if (p.getInventory().getInventoryItemCount(shotId, -1) > 0)
			{
				if (!p.getAutoSoulShot().contains(shotId)) p.addAutoSoulShot(shotId);
				p.rechargeShots(!isMage, isMage);
			}
		}
		p.sendItemList(false);
		p.broadcastUserInfo();
		final String newGrade = gradeLabel(nx.grade);
		final boolean gradeJump = !oldGrade.equals(newGrade);
		return "{\"ok\":true,\"message\":" + str("Покращено: " + oldName + " → " + nx.name + (keepEnchant > 0 ? " +" + keepEnchant : "") + (gradeJump ? " [" + newGrade + "]" : ""))
			+ ",\"newObjId\":" + created.getObjectId()
			+ ",\"oldName\":" + str(oldName)
			+ ",\"newName\":" + str(nx.name)
			+ ",\"newIcon\":" + str(nx.icon)
			+ ",\"oldGrade\":" + str(oldGrade)
			+ ",\"newGrade\":" + str(newGrade)
			+ ",\"gradeJump\":" + gradeJump
			+ ",\"cost\":" + uc.cost
			+ ",\"adena\":" + p.getAdena()
			+ ",\"pAtkBefore\":" + uc.pAtk
			+ ",\"pAtkAfter\":" + nx.pAtk
			+ ",\"mAtkBefore\":" + uc.mAtk
			+ ",\"mAtkAfter\":" + nx.mAtk + "}";
	}
	
	@SuppressWarnings("unchecked")
	private static int firstValidSetPart(Object listObj)
	{
		if (!(listObj instanceof List)) return -1;
		for (Object o : (List<Object>) listObj)
		{
			if (!(o instanceof Integer)) continue;
			final int id = (Integer) o;
			final ItemTemplate tpl = ItemData.getInstance().getTemplate(id);
			if ((tpl != null) && tpl.isTradeable() && !tpl.isHeroItem() && (tpl.getDuration() <= 0) && (tpl.getReferencePrice() > 0))
			{
				return id;
			}
		}
		return -1;
	}
	
	private static List<ItemTemplate> armorSetParts(ArmorSet set)
	{
		final List<ItemTemplate> out = new ArrayList<>();
		if (set == null) return out;
		final int[] ids =
		{
			set.getChestId(),
			firstValidSetPart(reflectField(set, "_legs")),
			firstValidSetPart(reflectField(set, "_head")),
			firstValidSetPart(reflectField(set, "_gloves")),
			firstValidSetPart(reflectField(set, "_feet"))
		};
		for (int id : ids)
		{
			if (id <= 0) continue;
			final ItemTemplate tpl = ItemData.getInstance().getTemplate(id);
			if ((tpl != null) && tpl.isTradeable() && !tpl.isHeroItem() && (tpl.getDuration() <= 0) && (tpl.getReferencePrice() > 0))
			{
				out.add(tpl);
			}
		}
		return out;
	}
	
	private static ItemTemplate armorSetShield(ArmorSet set)
	{
		if (set == null) return null;
		final int id = firstValidSetPart(reflectField(set, "_shield"));
		return (id > 0) ? ItemData.getInstance().getTemplate(id) : null;
	}
	
	private static String cleanSetName(String chestName)
	{
		if (chestName == null) return "Armor Set";
		final String[] suffixes =
		{
			" Breastplate", " Leather Armor", " Leather Shirt", " Plate Armor", " Tunic", " Shirt", " Robe", " Mail", " Doublet"
		};
		String res = chestName;
		for (String sf : suffixes)
		{
			if (res.endsWith(sf) && (res.length() > sf.length() + 2))
			{
				res = res.substring(0, res.length() - sf.length());
				break;
			}
		}
		return res + " Set";
	}
	
	private String shopInfo(Player p, String cat, String gradeStr, int page, String subStr)
	{
		final String c = cat == null ? "consume" : cat.toLowerCase(Locale.ROOT);
		final String sub = subStr == null ? "all" : subStr.trim().toLowerCase(Locale.ROOT);
		final long adena = p.getAdena();
		if ("consume".equals(c))
		{
			final StringBuilder sb = new StringBuilder(1536);
			sb.append("{\"ok\":true,\"cat\":\"consume\",\"grade\":\"ALL\",\"page\":0,\"pages\":2,\"adena\":").append(adena)
				.append(",\"goldBars\":").append(p.getInventory().getInventoryItemCount(GOLD_BAR_ID, -1)).append(",\"items\":[");
			boolean first = true;
			for (ShopEntry se : SHOP_CATALOG)
			{
				final ItemTemplate tpl = ItemData.getInstance().getTemplate(se.itemId);
				if (tpl == null) continue;
				if (!first) sb.append(',');
				first = false;
				final long packPrice = (long) se.unitPrice * se.packCount;
				sb.append("{\"itemId\":").append(se.itemId)
					.append(",\"name\":").append(str(tpl.getName()))
					.append(",\"icon\":").append(str(cleanIcon(tpl.getIcon())))
					.append(",\"category\":").append(str(se.category))
					.append(",\"grade\":").append(str(gradeLabel(tpl.getCrystalType())))
					.append(",\"unitPrice\":").append(se.unitPrice)
					.append(",\"packCount\":").append(se.packCount)
					.append(",\"packPrice\":").append(packPrice)
					.append(",\"canAfford\":").append(adena >= packPrice)
					.append(",\"equipable\":false")
					.append(",\"owned\":").append(p.getInventory().getInventoryItemCount(se.itemId, -1)).append('}');
			}
			sb.append("]}");
			return sb.toString();
		}
		
		final CrystalType grade = parseGrade(gradeStr);
		if ("sets".equals(c))
		{
			final ArmorSetData asd = ArmorSetData.getInstance();
			final List<ItemTemplate> chestList = new ArrayList<>();
			for (ItemTemplate tpl : ItemData.getInstance().getAllItems())
			{
				if ((tpl == null) || !tpl.isArmor() || (tpl.getCrystalType() != grade) || !asd.isArmorSet(tpl.getId())) continue;
				if (!tpl.isTradeable() || tpl.isHeroItem() || (tpl.getDuration() > 0) || (tpl.getReferencePrice() <= 0)) continue;
				final String armorType = String.valueOf(tpl.getItemType()).toLowerCase(Locale.ROOT);
				if (!"all".equals(sub) && !sub.equals(armorType)) continue;
				chestList.add(tpl);
			}
			final Map<Integer, Long> setPrices = new HashMap<>();
			final Map<Integer, List<ItemTemplate>> setPartsMap = new HashMap<>();
			for (ItemTemplate chest : chestList)
			{
				final List<ItemTemplate> parts = armorSetParts(asd.getSet(chest.getId()));
				long sum = 0L;
				for (ItemTemplate pt : parts) sum += Math.max(100, pt.getReferencePrice());
				setPartsMap.put(chest.getId(), parts);
				setPrices.put(chest.getId(), sum);
			}
			chestList.sort(Comparator.comparingLong((ItemTemplate t) -> setPrices.getOrDefault(t.getId(), 0L)).thenComparing(ItemTemplate::getName));
			
			final int perPage = 10;
			final int pages = Math.max(1, (chestList.size() + perPage - 1) / perPage);
			final int pg = Math.max(0, Math.min(pages - 1, page));
			final StringBuilder setsJson = new StringBuilder(4096);
			final StringBuilder itemsJson = new StringBuilder(2048);
			boolean first = true;
			for (int i = pg * perPage; (i < chestList.size()) && (i < ((pg + 1) * perPage)); i++)
			{
				final ItemTemplate chest = chestList.get(i);
				final ArmorSet set = asd.getSet(chest.getId());
				final List<ItemTemplate> parts = setPartsMap.get(chest.getId());
				final ItemTemplate shield = armorSetShield(set);
				final long fullPrice = setPrices.getOrDefault(chest.getId(), 0L);
				long missingPrice = 0L;
				int ownedCount = 0;
				final StringBuilder pSb = new StringBuilder(512);
				pSb.append('[');
				for (int j = 0; j < parts.size(); j++)
				{
					if (j > 0) pSb.append(',');
					final ItemTemplate pt = parts.get(j);
					final int pr = Math.max(100, pt.getReferencePrice());
					final int ow = p.getInventory().getInventoryItemCount(pt.getId(), -1);
					if (ow > 0) ownedCount++;
					else missingPrice += pr;
					pSb.append("{\"itemId\":").append(pt.getId())
						.append(",\"name\":").append(str(pt.getName()))
						.append(",\"icon\":").append(str(cleanIcon(pt.getIcon())))
						.append(",\"slot\":").append(str(pt.getBodyPart().name()))
						.append(",\"price\":").append(pr)
						.append(",\"owned\":").append(ow)
						.append(",\"canAfford\":").append(adena >= pr).append('}');
				}
				pSb.append(']');
				
				final List<String> bonuses = new ArrayList<>();
				if (set.getSTR() != 0) bonuses.add("STR " + (set.getSTR() > 0 ? "+" : "") + set.getSTR());
				if (set.getDEX() != 0) bonuses.add("DEX " + (set.getDEX() > 0 ? "+" : "") + set.getDEX());
				if (set.getCON() != 0) bonuses.add("CON " + (set.getCON() > 0 ? "+" : "") + set.getCON());
				if (set.getINT() != 0) bonuses.add("INT " + (set.getINT() > 0 ? "+" : "") + set.getINT());
				if (set.getWIT() != 0) bonuses.add("WIT " + (set.getWIT() > 0 ? "+" : "") + set.getWIT());
				if (set.getMEN() != 0) bonuses.add("MEN " + (set.getMEN() > 0 ? "+" : "") + set.getMEN());
				for (org.l2jmobius.gameserver.mechanics.skill.holders.SkillHolder sh : set.getSkills())
				{
					if ((sh != null) && (sh.getSkillId() != 3006) && (sh.getSkill() != null))
					{
						bonuses.add(sh.getSkill().getName());
					}
				}
				
				final String setName = cleanSetName(chest.getName());
				final String armorType = String.valueOf(chest.getItemType());
				if (!first)
				{
					setsJson.append(',');
					itemsJson.append(',');
				}
				first = false;
				setsJson.append("{\"chestId\":").append(chest.getId())
					.append(",\"name\":").append(str(setName))
					.append(",\"icon\":").append(str(cleanIcon(chest.getIcon())))
					.append(",\"grade\":").append(str(gradeLabel(grade)))
					.append(",\"armorType\":").append(str(armorType))
					.append(",\"fullPrice\":").append(fullPrice)
					.append(",\"missingPrice\":").append(missingPrice)
					.append(",\"totalPieces\":").append(parts.size())
					.append(",\"ownedPieces\":").append(ownedCount)
					.append(",\"canAffordFull\":").append(adena >= fullPrice)
					.append(",\"canAffordMissing\":").append((missingPrice > 0) && (adena >= missingPrice))
					.append(",\"pieces\":").append(pSb);
				if (shield != null)
				{
					final int shPrice = Math.max(100, shield.getReferencePrice());
					setsJson.append(",\"shield\":{\"itemId\":").append(shield.getId())
						.append(",\"name\":").append(str(shield.getName()))
						.append(",\"icon\":").append(str(cleanIcon(shield.getIcon())))
						.append(",\"price\":").append(shPrice)
						.append(",\"owned\":").append(p.getInventory().getInventoryItemCount(shield.getId(), -1))
						.append(",\"canAfford\":").append(adena >= shPrice).append('}');
				}
				else
				{
					setsJson.append(",\"shield\":null");
				}
				setsJson.append(",\"bonuses\":[");
				for (int b = 0; b < bonuses.size(); b++)
				{
					if (b > 0) setsJson.append(',');
					setsJson.append(str(bonuses.get(b)));
				}
				setsJson.append("]}");
				
				itemsJson.append("{\"itemId\":").append(chest.getId())
					.append(",\"chestId\":").append(chest.getId())
					.append(",\"name\":").append(str(setName))
					.append(",\"icon\":").append(str(cleanIcon(chest.getIcon())))
					.append(",\"category\":\"sets\"")
					.append(",\"grade\":").append(str(gradeLabel(grade)))
					.append(",\"unitPrice\":").append(fullPrice)
					.append(",\"packCount\":").append(parts.size())
					.append(",\"packPrice\":").append(fullPrice)
					.append(",\"missingPrice\":").append(missingPrice)
					.append(",\"canAfford\":").append(adena >= fullPrice)
					.append(",\"equipable\":true")
					.append(",\"owned\":").append(ownedCount).append('}');
			}
			return "{\"ok\":true,\"cat\":\"sets\",\"grade\":" + str(gradeLabel(grade)) + ",\"page\":" + pg + ",\"pages\":" + pages
				+ ",\"total\":" + chestList.size() + ",\"adena\":" + adena + ",\"goldBars\":" + p.getInventory().getInventoryItemCount(GOLD_BAR_ID, -1)
				+ ",\"sets\":[" + setsJson + "],\"items\":[" + itemsJson + "]}";
		}
		
		final List<ItemTemplate> matching = new ArrayList<>();
		for (ItemTemplate tpl : ItemData.getInstance().getAllItems())
		{
			if ((tpl == null) || !tpl.isTradeable() || tpl.isHeroItem() || (tpl.getDuration() > 0) || (tpl.getReferencePrice() <= 0))
			{
				continue;
			}
			if (tpl.getCrystalType() != grade)
			{
				continue;
			}
			final String nm = tpl.getName();
			if ((nm == null) || nm.startsWith("Shadow ") || nm.startsWith("Sealed ") || nm.startsWith("Monster Only") || nm.startsWith("Event ") || (tpl.getReferencePrice() < 500))
			{
				continue;
			}
			final BodyPart bp = tpl.getBodyPart();
			// Pet gear (wolf / hatchling / strider / baby pet armor and weapons) is useless to heroes.
			// They use player slots (chest / rhand), so they are recognised by their pet icons.
			if (isPetPart(bp) || (tpl.isWeapon() && "PET".equals(String.valueOf(tpl.getItemType()))) || ((tpl.getIcon() != null) && tpl.getIcon().toLowerCase(Locale.ROOT).contains("etc_pet_"))) continue;
			if ("weapon".equals(c) && !tpl.isWeapon()) continue;
			if ("jewel".equals(c) && (!tpl.isArmor() || !isJewelPart(bp))) continue;
			if ("armor".equals(c) && (!tpl.isArmor() || isJewelPart(bp) || bp == BodyPart.HAIR || bp == BodyPart.HAIR2 || bp == BodyPart.HAIRALL || bp == BodyPart.UNDERWEAR)) continue;
			if (!"all".equals(sub))
			{
				final String kind = String.valueOf(tpl.getItemType()).toLowerCase(Locale.ROOT);
				if ("weapon".equals(c) && !kind.equals(sub)) continue;
				if ("armor".equals(c))
				{
					switch (sub)
					{
						case "heavy":
						case "light":
						case "magic":
							if (!kind.equals(sub)) continue;
							break;
						case "shield":
							if ((bp != BodyPart.L_HAND) && !"shield".equals(kind)) continue;
							break;
						case "chest":
							if ((bp != BodyPart.CHEST) && (bp != BodyPart.FULL_ARMOR)) continue;
							break;
						case "legs":
							if (bp != BodyPart.LEGS) continue;
							break;
						case "head":
							if (bp != BodyPart.HEAD) continue;
							break;
						case "gloves":
							if (bp != BodyPart.GLOVES) continue;
							break;
						case "feet":
							if (bp != BodyPart.FEET) continue;
							break;
						default:
							break;
					}
				}
			}
			matching.add(tpl);
		}
		matching.sort(Comparator.comparingInt(ItemTemplate::getReferencePrice).thenComparing(ItemTemplate::getName));
		
		final int perPage = 10;
		final int pages = Math.max(1, (matching.size() + perPage - 1) / perPage);
		final int pg = Math.max(0, Math.min(pages - 1, page));
		final StringBuilder sb = new StringBuilder(2048);
		sb.append("{\"ok\":true,\"cat\":").append(str(c)).append(",\"grade\":").append(str(gradeLabel(grade)))
			.append(",\"page\":").append(pg).append(",\"pages\":").append(pages).append(",\"total\":").append(matching.size())
			.append(",\"adena\":").append(adena).append(",\"goldBars\":").append(p.getInventory().getInventoryItemCount(GOLD_BAR_ID, -1)).append(",\"items\":[");
		boolean first = true;
		for (int i = pg * perPage; (i < matching.size()) && (i < ((pg + 1) * perPage)); i++)
		{
			final ItemTemplate tpl = matching.get(i);
			if (!first) sb.append(',');
			first = false;
			final int price = Math.max(100, tpl.getReferencePrice());
			final Map<Stat, Double> st = itemStats(tpl, null, p);
			sb.append("{\"itemId\":").append(tpl.getId())
				.append(",\"name\":").append(str(tpl.getName()))
				.append(",\"icon\":").append(str(cleanIcon(tpl.getIcon())))
				.append(",\"category\":").append(str(c))
				.append(",\"grade\":").append(str(gradeLabel(grade)))
				.append(",\"slot\":").append(str(tpl.getBodyPart().name()))
				.append(",\"subType\":").append(str(String.valueOf(tpl.getItemType())))
				.append(",\"pAtk\":").append((int) Math.round(st.getOrDefault(Stat.POWER_ATTACK, 0d)))
				.append(",\"mAtk\":").append((int) Math.round(st.getOrDefault(Stat.MAGIC_ATTACK, 0d)))
				.append(",\"pDef\":").append((int) Math.round(st.getOrDefault(Stat.POWER_DEFENCE, 0d)))
				.append(",\"mDef\":").append((int) Math.round(st.getOrDefault(Stat.MAGIC_DEFENCE, 0d)))
				.append(",\"unitPrice\":").append(price)
				.append(",\"packCount\":1")
				.append(",\"packPrice\":").append(price)
				.append(",\"canAfford\":").append(adena >= price)
				.append(",\"equipable\":true")
				.append(",\"owned\":").append(p.getInventory().getInventoryItemCount(tpl.getId(), -1)).append('}');
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private static List<PlayerClass> getNextClasses(Player p)
	{
		final PlayerClass cur = p.getPlayerClass();
		final int lvl = p.getLevel();
		final int curTier = cur.level();
		final boolean eligible = ((curTier == 0) && (lvl >= 20)) || ((curTier == 1) && (lvl >= 40)) || ((curTier == 2) && (lvl >= 76));
		final List<PlayerClass> out = new ArrayList<>();
		if (!eligible) return out;
		for (PlayerClass pc : PlayerClass.values())
		{
			if ((pc.level() == (curTier + 1)) && (pc.getParent() == cur))
			{
				out.add(pc);
			}
		}
		return out;
	}
	
	// ===================== Combat rating / leaderboard / subclasses =====================
	
	private static final int SUBCLASS_MIN_LEVEL = 40;
	
	/** Last known combat rating per character (charId), refreshed from live players and persisted in tg_combat_rating. */
	private static final class RatingRow
	{
		int charId;
		String name;
		int level;
		int classId;
		int rating;
		int gear;
		int stats;
		long updated;
		boolean online;
		boolean estimated;
		boolean dirty;
	}
	
	private static final Map<Integer, RatingRow> RATINGS = new ConcurrentHashMap<>();
	private static volatile List<RatingRow> _topCache = Collections.emptyList();
	private static volatile long _topCacheTs = 0L;
	private static volatile boolean _ratingsLoaded = false;
	
	private static void initRatingTable()
	{
		try (Connection con = DatabaseFactory.getConnection();
			Statement st = con.createStatement())
		{
			st.executeUpdate(
				"CREATE TABLE IF NOT EXISTS tg_combat_rating ("
				+ "char_id INT PRIMARY KEY, "
				+ "char_name VARCHAR(35) NOT NULL, "
				+ "level INT NOT NULL DEFAULT 1, "
				+ "class_id INT NOT NULL DEFAULT 0, "
				+ "rating INT NOT NULL DEFAULT 0, "
				+ "gear INT NOT NULL DEFAULT 0, "
				+ "stats INT NOT NULL DEFAULT 0, "
				+ "updated_at BIGINT NOT NULL DEFAULT 0)");
			try (ResultSet rs = st.executeQuery("SELECT * FROM tg_combat_rating"))
			{
				while (rs.next())
				{
					final RatingRow r = new RatingRow();
					r.charId = rs.getInt("char_id");
					r.name = rs.getString("char_name");
					r.level = rs.getInt("level");
					r.classId = rs.getInt("class_id");
					r.rating = rs.getInt("rating");
					r.gear = rs.getInt("gear");
					r.stats = rs.getInt("stats");
					r.updated = rs.getLong("updated_at");
					RATINGS.putIfAbsent(r.charId, r);
				}
			}
			_ratingsLoaded = true;
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "TelegramBridge: rating table init failed", e);
		}
	}
	
	/** Points for one equipped item: crystal grade, slot weight and enchant level. */
	private static double gearPoints(ItemTemplate tpl, int enchant)
	{
		if (tpl == null)
		{
			return 0;
		}
		final int g = tpl.getCrystalType() == null ? 0 : tpl.getCrystalType().getLevel();
		final double w;
		if (tpl instanceof Weapon)
		{
			w = 3.0;
		}
		else
		{
			final BodyPart bp = tpl.getBodyPart();
			switch (bp == null ? BodyPart.NONE : bp)
			{
				case FULL_ARMOR:
				case ALLDRESS:
					w = 2.0;
					break;
				case CHEST:
				case LEGS:
					w = 1.0;
					break;
				case HEAD:
				case GLOVES:
				case FEET:
				case L_HAND:
					w = 0.6;
					break;
				case R_EAR:
				case L_EAR:
				case LR_EAR:
				case NECK:
				case R_FINGER:
				case L_FINGER:
				case LR_FINGER:
					w = 0.5;
					break;
				default:
					w = 0.2;
					break;
			}
		}
		final int e = Math.max(0, enchant);
		final double base = ((g * g * 40) + (g * 60) + 20) * w;
		final double ench = ((e * (g + 1) * 15) + (Math.max(0, e - 3) * (g + 1) * 10)) * w;
		return base + ench;
	}
	
	private static double levelPoints(int level)
	{
		return (level * level * 1.2) + (level * 20);
	}
	
	private static boolean isRankable(Player p)
	{
		return (p != null) && !p.isFakePlayer() && !AiBotManager.getInstance().isBot(p) && !"aibots".equalsIgnoreCase(p.getAccountName());
	}
	
	/** Combat rating of a live character: {total, level part, gear part, stats part, subclass part}. */
	private static int[] combatRatingParts(Player p)
	{
		final double lvl = levelPoints(p.getLevel());
		double gear = 0;
		for (Item it : p.getInventory().getPaperdollItems())
		{
			if ((it != null) && (it.isWeapon() || it.isArmor()))
			{
				gear += gearPoints(it.getTemplate(), it.getEnchantLevel());
			}
		}
		final double stats = (p.getPAtk(null) * 1.0) + (p.getMAtk(null, null) * 0.7) + (p.getPDef(null) * 1.0) + (p.getMDef(null, null) * 1.0)
			+ (p.getMaxHp() * 0.3) + (p.getMaxCp() * 0.1) + (p.getMaxMp() * 0.1)
			+ (p.getPAtkSpd() * 0.5) + (p.getMAtkSpd() * 0.3) + (p.getCriticalHit(null, null) * 1.5)
			+ (p.getAccuracy() * 4) + (p.getEvasionRate(null) * 4) + p.getRunSpeed();
		double subs = 0;
		for (SubClassHolder sc : p.getSubClasses().values())
		{
			subs += 300 + (sc.getLevel() * 10);
		}
		final int total = (int) Math.round(lvl + gear + stats + subs);
		return new int[]
		{
			total,
			(int) Math.round(lvl),
			(int) Math.round(gear),
			(int) Math.round(stats),
			(int) Math.round(subs)
		};
	}
	
	/** Computes and remembers the rating of a live character; returns the parts. */
	private static int[] refreshRating(Player p)
	{
		final int[] parts = combatRatingParts(p);
		if (isRankable(p))
		{
			final RatingRow r = RATINGS.computeIfAbsent(p.getObjectId(), k -> new RatingRow());
			synchronized (r)
			{
				if ((r.rating != parts[0]) || (r.level != p.getLevel()) || (r.classId != p.getPlayerClass().getId()) || !p.getName().equals(r.name))
				{
					r.dirty = true;
				}
				r.charId = p.getObjectId();
				r.name = p.getName();
				r.level = p.getLevel();
				r.classId = p.getPlayerClass().getId();
				r.rating = parts[0];
				r.gear = parts[2];
				r.stats = parts[3];
				r.updated = System.currentTimeMillis();
				r.estimated = false;
			}
		}
		return parts;
	}
	
	/** Every 2 min: refresh ratings of all live real characters and persist changed rows. */
	private static void ratingTick()
	{
		try
		{
			if (!_ratingsLoaded)
			{
				initRatingTable();
			}
			for (Player p : World.getPlayers())
			{
				if (isRankable(p))
				{
					try
					{
						refreshRating(p);
					}
					catch (Exception e)
					{
						// stats may be mid-update; try next tick
					}
				}
			}
			try (Connection con = DatabaseFactory.getConnection();
				PreparedStatement ps = con.prepareStatement("REPLACE INTO tg_combat_rating (char_id,char_name,level,class_id,rating,gear,stats,updated_at) VALUES (?,?,?,?,?,?,?,?)"))
			{
				int n = 0;
				for (RatingRow r : RATINGS.values())
				{
					if (!r.dirty || r.estimated)
					{
						continue;
					}
					synchronized (r)
					{
						ps.setInt(1, r.charId);
						ps.setString(2, r.name);
						ps.setInt(3, r.level);
						ps.setInt(4, r.classId);
						ps.setInt(5, r.rating);
						ps.setInt(6, r.gear);
						ps.setInt(7, r.stats);
						ps.setLong(8, r.updated);
						r.dirty = false;
					}
					ps.addBatch();
					n++;
				}
				if (n > 0)
				{
					ps.executeBatch();
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "TelegramBridge: rating tick failed", e);
		}
	}
	
	private static String className(int classId)
	{
		final PlayerClass pc = PlayerClass.getPlayerClass(classId);
		if (pc == null)
		{
			return "";
		}
		final ClassInfoHolder info = ClassListData.getInstance().getClass(pc);
		return info != null ? info.getClassName() : pc.name();
	}
	
	/** All rankable characters: live ratings, stored ratings, and a DB-based estimate (level + equipped gear) for characters never rated. */
	private static List<RatingRow> buildLeaderboard()
	{
		final long now = System.currentTimeMillis();
		if ((now - _topCacheTs) < 30000L)
		{
			return _topCache;
		}
		if (!_ratingsLoaded)
		{
			initRatingTable();
		}
		final Map<Integer, RatingRow> all = new HashMap<>();
		try (Connection con = DatabaseFactory.getConnection())
		{
			final Map<Integer, double[]> gearByChar = new HashMap<>();
			try (PreparedStatement ps = con.prepareStatement("SELECT i.owner_id, i.item_id, i.enchant_level FROM items i JOIN characters c ON c.charId=i.owner_id WHERE i.loc='PAPERDOLL' AND c.account_name<>'aibots' AND c.accesslevel>=0");
				ResultSet rs = ps.executeQuery())
			{
				while (rs.next())
				{
					final ItemTemplate tpl = ItemData.getInstance().getTemplate(rs.getInt(2));
					if ((tpl == null) || !((tpl instanceof Weapon) || tpl.isArmor()))
					{
						continue;
					}
					gearByChar.computeIfAbsent(rs.getInt(1), k -> new double[1])[0] += gearPoints(tpl, rs.getInt(3));
				}
			}
			catch (Exception e)
			{
				LOGGER.log(Level.FINE, "TelegramBridge: leaderboard gear query failed", e);
			}
			try (PreparedStatement ps = con.prepareStatement("SELECT charId, char_name, level, classid, maxHp FROM characters WHERE account_name<>'aibots' AND accesslevel>=0");
				ResultSet rs = ps.executeQuery())
			{
				while (rs.next())
				{
					final int id = rs.getInt(1);
					final RatingRow known = RATINGS.get(id);
					final RatingRow r = new RatingRow();
					r.charId = id;
					if ((known != null) && (known.rating > 0))
					{
						synchronized (known)
						{
							r.name = known.name;
							r.level = known.level;
							r.classId = known.classId;
							r.rating = known.rating;
							r.gear = known.gear;
							r.stats = known.stats;
							r.updated = known.updated;
						}
						r.name = rs.getString(2);
					}
					else
					{
						final int lvl = rs.getInt(3);
						final double[] g = gearByChar.get(id);
						r.name = rs.getString(2);
						r.level = lvl;
						r.classId = rs.getInt(4);
						r.gear = (int) Math.round(g == null ? 0 : g[0]);
						// No live stats known: approximate them from level and stored max HP.
						r.stats = (int) Math.round((rs.getInt(5) * 0.3) + (lvl * lvl * 0.9) + 400);
						r.rating = (int) Math.round(levelPoints(lvl)) + r.gear + r.stats;
						r.estimated = true;
					}
					all.put(id, r);
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "TelegramBridge: leaderboard query failed", e);
		}
		// Live characters always win over stored data.
		for (Player p : World.getPlayers())
		{
			if (!isRankable(p))
			{
				continue;
			}
			try
			{
				final int[] parts = refreshRating(p);
				final RatingRow r = new RatingRow();
				r.charId = p.getObjectId();
				r.name = p.getName();
				r.level = p.getLevel();
				r.classId = p.getPlayerClass().getId();
				r.rating = parts[0];
				r.gear = parts[2];
				r.stats = parts[3];
				r.updated = now;
				r.online = true;
				all.put(r.charId, r);
			}
			catch (Exception e)
			{
				// skip
			}
		}
		final List<RatingRow> list = new ArrayList<>(all.values());
		list.sort(Comparator.comparingInt((RatingRow r) -> r.rating).reversed().thenComparing(r -> r.name == null ? "" : r.name));
		_topCache = list;
		_topCacheTs = now;
		return list;
	}
	
	private static int rankOf(int charId)
	{
		final List<RatingRow> list = buildLeaderboard();
		for (int i = 0; i < list.size(); i++)
		{
			if (list.get(i).charId == charId)
			{
				return i + 1;
			}
		}
		return 0;
	}
	
	private String leaderboard(long tgId, int limit)
	{
		final List<RatingRow> list = buildLeaderboard();
		final Set<String> mine = new java.util.HashSet<>();
		for (String n : ownedCharNames(tgId))
		{
			mine.add(n.toLowerCase(Locale.ROOT));
		}
		final int lim = Math.max(1, Math.min(100, limit));
		final StringBuilder sb = new StringBuilder(8192);
		sb.append("{\"ok\":true,\"total\":").append(list.size()).append(",\"top\":[");
		final StringBuilder my = new StringBuilder(256);
		boolean first = true;
		boolean firstMine = true;
		for (int i = 0; i < list.size(); i++)
		{
			final RatingRow r = list.get(i);
			final boolean isMine = (r.name != null) && mine.contains(r.name.toLowerCase(Locale.ROOT));
			final String j = "{\"rank\":" + (i + 1) + ",\"name\":" + str(r.name) + ",\"level\":" + r.level + ",\"classId\":" + r.classId + ",\"class\":" + str(className(r.classId))
				+ ",\"rating\":" + r.rating + ",\"gear\":" + r.gear + ",\"stats\":" + r.stats + ",\"online\":" + r.online + ",\"estimated\":" + r.estimated + ",\"mine\":" + isMine + "}";
			if (i < lim)
			{
				if (!first) sb.append(',');
				first = false;
				sb.append(j);
			}
			if (isMine)
			{
				if (!firstMine) my.append(',');
				firstMine = false;
				my.append(j);
			}
		}
		sb.append("],\"mine\":[").append(my).append("]}");
		return sb.toString();
	}
	
	// ----- Subclasses (no quest, level 40+, up to MaxSubclass) -----
	
	private static final Set<PlayerClass> SUB_NEVER = java.util.EnumSet.of(PlayerClass.OVERLORD, PlayerClass.WARSMITH);
	private static final List<Set<PlayerClass>> SUB_EXCLUSIVE_SETS = List.of(
		java.util.EnumSet.of(PlayerClass.DARK_AVENGER, PlayerClass.PALADIN, PlayerClass.TEMPLE_KNIGHT, PlayerClass.SHILLIEN_KNIGHT),
		java.util.EnumSet.of(PlayerClass.TREASURE_HUNTER, PlayerClass.ABYSS_WALKER, PlayerClass.PLAINS_WALKER),
		java.util.EnumSet.of(PlayerClass.HAWKEYE, PlayerClass.SILVER_RANGER, PlayerClass.PHANTOM_RANGER),
		java.util.EnumSet.of(PlayerClass.WARLOCK, PlayerClass.ELEMENTAL_SUMMONER, PlayerClass.PHANTOM_SUMMONER),
		java.util.EnumSet.of(PlayerClass.SORCERER, PlayerClass.SPELLSINGER, PlayerClass.SPELLHOWLER));
	
	/** Same rules as the village master (with subclass-everywhere): 2nd-profession classes, minus base line, taken lines, elf/dark-elf clash and exclusive sets. */
	private static List<PlayerClass> availableSubClasses(Player p)
	{
		final List<PlayerClass> out = new ArrayList<>();
		final PlayerClass base = PlayerClass.getPlayerClass(p.getBaseClass());
		if ((base == null) || (base.level() < 2))
		{
			return out;
		}
		final PlayerClass base2 = base.level() > 2 ? base.getParent() : base;
		final org.l2jmobius.gameserver.data.xml.CategoryData cat = org.l2jmobius.gameserver.data.xml.CategoryData.getInstance();
		final org.l2jmobius.gameserver.entity.actor.enums.creature.Race race = p.getRace();
		Set<PlayerClass> excl = null;
		for (Set<PlayerClass> s : SUB_EXCLUSIVE_SETS)
		{
			if (s.contains(base2))
			{
				excl = s;
				break;
			}
		}
		for (PlayerClass pc : PlayerClass.values())
		{
			if (!cat.isInCategory(org.l2jmobius.gameserver.data.enums.CategoryType.THIRD_CLASS_GROUP, pc.getId()) || SUB_NEVER.contains(pc) || (pc == base2))
			{
				continue;
			}
			if ((excl != null) && excl.contains(pc))
			{
				continue;
			}
			if ((race == org.l2jmobius.gameserver.entity.actor.enums.creature.Race.ELF) && (pc.getRace() == org.l2jmobius.gameserver.entity.actor.enums.creature.Race.DARK_ELF))
			{
				continue;
			}
			if ((race == org.l2jmobius.gameserver.entity.actor.enums.creature.Race.DARK_ELF) && (pc.getRace() == org.l2jmobius.gameserver.entity.actor.enums.creature.Race.ELF))
			{
				continue;
			}
			if (base.equalsOrChildOf(pc) || p.getPlayerClass().equalsOrChildOf(pc))
			{
				continue;
			}
			boolean taken = false;
			for (SubClassHolder sc : p.getSubClasses().values())
			{
				final PlayerClass sp = PlayerClass.getPlayerClass(sc.getId());
				if ((sp != null) && sp.equalsOrChildOf(pc))
				{
					taken = true;
					break;
				}
			}
			if (!taken)
			{
				out.add(pc);
			}
		}
		out.sort(Comparator.comparing(pc -> className(pc.getId())));
		return out;
	}
	
	/** Why a new subclass cannot be added right now, or null if it can. */
	private static String subclassBlockReason(Player p)
	{
		if (p.getTotalSubClasses() >= PlayerConfig.MAX_SUBCLASS)
		{
			return "Вже максимум сабкласів (" + PlayerConfig.MAX_SUBCLASS + ")";
		}
		if (p.getStat().getBaseLevel() < SUBCLASS_MIN_LEVEL)
		{
			return "Основний клас має бути " + SUBCLASS_MIN_LEVEL + "+ рівня";
		}
		final PlayerClass base = PlayerClass.getPlayerClass(p.getBaseClass());
		if ((base == null) || (base.level() < 2))
		{
			return "Спершу отримай 2-гу професію основним класом";
		}
		for (SubClassHolder sc : p.getSubClasses().values())
		{
			if (sc.getLevel() < SUBCLASS_MIN_LEVEL)
			{
				return "Усі сабкласи мають бути " + SUBCLASS_MIN_LEVEL + "+ рівня";
			}
		}
		if (p.isDead())
		{
			return "Персонаж мертвий";
		}
		if (p.isInOlympiadMode())
		{
			return "Персонаж на Олімпіаді";
		}
		return null;
	}
	
	private String subclassInfo(Player p)
	{
		final StringBuilder sb = new StringBuilder(1024);
		final String block = subclassBlockReason(p);
		sb.append("{\"ok\":true,\"name\":").append(str(p.getName()))
			.append(",\"baseClassId\":").append(p.getBaseClass())
			.append(",\"baseClass\":").append(str(className(p.getBaseClass())))
			.append(",\"baseLevel\":").append(p.getStat().getBaseLevel())
			.append(",\"activeIndex\":").append(p.getClassIndex())
			.append(",\"activeClass\":").append(str(className(p.getActiveClass())))
			.append(",\"max\":").append(PlayerConfig.MAX_SUBCLASS)
			.append(",\"minLevel\":").append(SUBCLASS_MIN_LEVEL)
			.append(",\"canAdd\":").append(block == null)
			.append(",\"reason\":").append(str(block == null ? "" : block))
			.append(",\"subs\":[");
		boolean first = true;
		final List<Integer> idx = new ArrayList<>(p.getSubClasses().keySet());
		Collections.sort(idx);
		for (int i : idx)
		{
			final SubClassHolder sc = p.getSubClasses().get(i);
			if (sc == null) continue;
			if (!first) sb.append(',');
			first = false;
			sb.append("{\"index\":").append(i).append(",\"classId\":").append(sc.getId()).append(",\"name\":").append(str(className(sc.getId())))
				.append(",\"level\":").append(sc.getLevel()).append(",\"active\":").append(p.getClassIndex() == i).append('}');
		}
		sb.append("],\"available\":[");
		first = true;
		if (p.getTotalSubClasses() < PlayerConfig.MAX_SUBCLASS)
		{
			for (PlayerClass pc : availableSubClasses(p))
			{
				if (!first) sb.append(',');
				first = false;
				sb.append("{\"id\":").append(pc.getId()).append(",\"name\":").append(str(className(pc.getId()))).append(",\"enum\":").append(str(pc.name())).append('}');
			}
		}
		sb.append("]}");
		return sb.toString();
	}
	
	/** Stops farming actions and moves the character out of instances before a class swap (the new class has a different level). */
	private static void prepareClassSwap(Player p)
	{
		AutoPlayTaskManager.getInstance().stopAutoPlay(p);
		p.abortAttack();
		p.abortCast();
		p.setTarget(null);
		if (p.getInstanceId() != 0)
		{
			p.setInstanceId(0);
			p.teleToLocation(TOWN, 0, 80);
			p.onTeleported();
		}
	}
	
	private static void afterClassSwap(Player p)
	{
		if (PlayerConfig.AUTO_LEARN_SKILLS)
		{
			p.giveAvailableSkills(PlayerConfig.AUTO_LEARN_FS_SKILLS, true, PlayerConfig.AUTO_LEARN_SKILLS_WITHOUT_ITEMS);
		}
		PassiveBuffManager.getInstance().ensurePassiveBuffs(p);
		p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
		p.setCurrentCp(p.getMaxCp());
		p.broadcastUserInfo();
		p.storeMe();
		_topCacheTs = 0L;
	}
	
	private static String subclassAdd(Player p, int classId)
	{
		final String block = subclassBlockReason(p);
		if (block != null)
		{
			return err(block);
		}
		final PlayerClass target = PlayerClass.getPlayerClass(classId);
		if ((target == null) || !availableSubClasses(p).contains(target))
		{
			return err("Цей клас не можна взяти сабкласом");
		}
		final int newIndex = p.getTotalSubClasses() + 1;
		prepareClassSwap(p);
		if (!p.addSubClass(classId, newIndex))
		{
			return err("Не вдалося додати сабклас (спробуй ще раз)");
		}
		p.setActiveClass(newIndex);
		afterClassSwap(p);
		return ok("Сабклас " + className(classId) + " додано і активовано (рівень " + p.getLevel() + ")");
	}
	
	private static String subclassSwitch(Player p, int index)
	{
		if ((index != 0) && !p.getSubClasses().containsKey(index))
		{
			return err("Немає такого сабкласу");
		}
		if (p.getClassIndex() == index)
		{
			return err("Цей клас уже активний");
		}
		if (p.isDead())
		{
			return err("Персонаж мертвий");
		}
		if (p.isInOlympiadMode())
		{
			return err("Персонаж на Олімпіаді");
		}
		prepareClassSwap(p);
		p.setActiveClass(index);
		if (p.getClassIndex() != index)
		{
			return err("Не вдалося змінити клас (спробуй ще раз)");
		}
		afterClassSwap(p);
		return ok("Активний клас: " + className(p.getActiveClass()) + " (рівень " + p.getLevel() + ")");
	}
	
	private String classChangeInfo(Player p)
	{
		final List<PlayerClass> next = getNextClasses(p);
		final StringBuilder sb = new StringBuilder(512);
		sb.append("{\"ok\":true,\"currentClass\":").append(str(p.getPlayerClass().name()))
			.append(",\"level\":").append(p.getLevel()).append(",\"options\":[");
		boolean first = true;
		for (PlayerClass pc : next)
		{
			if (!first) sb.append(',');
			first = false;
			final ClassInfoHolder info = ClassListData.getInstance().getClass(pc);
			final String cname = info != null ? info.getClassName() : pc.name();
			sb.append("{\"id\":").append(pc.getId()).append(",\"name\":").append(str(cname)).append(",\"enum\":").append(str(pc.name())).append('}');
		}
		sb.append("]}");
		return sb.toString();
	}
	
	/** Festival-shop scrolls that fit {@code t}: {"n": normal, "b": blessed}, each with FA price and the success chance. */
	private static String faScrollOptions(Player p, Item t)
	{
		String n = null, b = null;
		for (ShopEntry se : FA_SHOP)
		{
			EnchantScroll es = null;
			for (EnchantScroll x : EnchantItemData.getInstance().getScrolls())
			{
				if (x.getId() == se.itemId)
				{
					es = x;
					break;
				}
			}
			if ((es == null) || es.isSafe() || !es.isValid(t)) continue;
			if (es.isBlessed() ? (b != null) : (n != null)) continue;
			final double base = es.getChance(p, t);
			if (base < 0) continue;
			final ItemTemplate tpl = ItemData.getInstance().getTemplate(se.itemId);
			final String j = "{\"id\":" + se.itemId + ",\"name\":" + str(tpl != null ? tpl.getName() : "") + ",\"price\":" + se.unitPrice + ",\"pack\":" + se.packCount
				+ ",\"blessed\":" + es.isBlessed() + ",\"c\":" + (Math.round(Math.max(0, Math.min(100, base + es.getBonusRate())) * 10) / 10.0) + "}";
			if (es.isBlessed()) b = j;
			else n = j;
		}
		return "{" + (n != null ? "\"n\":" + n : "") + ((n != null) && (b != null) ? "," : "") + (b != null ? "\"b\":" + b : "") + "}";
	}
	
	private String enchantInfo(Player p)
	{
		final StringBuilder items = new StringBuilder(1024);
		final StringBuilder scrolls = new StringBuilder(512);
		boolean itf = true, scf = true;
		final List<Item> targets = new ArrayList<>();
		for (Item it : p.getInventory().getItems())
		{
			if ((it.isWeapon() || it.isArmor()) && it.isEnchantable())
			{
				targets.add(it);
				if (!itf) items.append(',');
				itf = false;
				final String ij = itemJson(it);
				items.append(ij, 0, ij.length() - 1).append(",\"fa\":").append(faScrollOptions(p, it)).append('}');
			}
		}
		for (Item it : p.getInventory().getItems())
		{
			final EnchantScroll es = EnchantItemData.getInstance().getEnchantScroll(it);
			if (es == null) continue;
			// Which of the player's items this scroll can enchant, with the real success chance for each.
			// (Scroll items themselves carry no crystal grade, so the grade must come from the scroll definition.)
			final StringBuilder fits = new StringBuilder(64);
			boolean ff = true;
			for (Item t : targets)
			{
				if (!es.isValid(t)) continue;
				if (PlayerConfig.DISABLE_OVER_ENCHANTING && (t.getEnchantLevel() >= es.getMaxEnchantLevel())) continue;
				final double base = es.getChance(p, t);
				if (base < 0) continue;
				final double chance = Math.max(0, Math.min(100, base + es.getBonusRate()));
				if (!ff) fits.append(',');
				ff = false;
				fits.append("{\"o\":").append(t.getObjectId()).append(",\"c\":").append(Math.round(chance * 10) / 10.0).append('}');
			}
			if (!scf) scrolls.append(',');
			scf = false;
			scrolls.append("{\"objId\":").append(it.getObjectId())
				.append(",\"itemId\":").append(it.getId())
				.append(",\"name\":").append(str(it.getItemName()))
				.append(",\"count\":").append(it.getCount())
				.append(",\"safe\":").append(es.isSafe())
				.append(",\"blessed\":").append(es.isBlessed())
				.append(",\"weapon\":").append(es.isWeapon())
				.append(",\"grade\":").append(str(es.getGrade().name()))
				.append(",\"fits\":[").append(fits).append(']')
				.append(",\"icon\":").append(str(cleanIcon(it.getTemplate().getIcon()))).append('}');
		}
		return "{\"ok\":true,\"faHave\":" + p.getInventory().getInventoryItemCount(FESTIVAL_ADENA_ID, -1) + ",\"items\":[" + items + "],\"scrolls\":[" + scrolls + "]}";
	}
	
	private String marketList(int page, boolean mine, long tgId, String query)
	{
		final List<String> rows = new ArrayList<>();
		final String qLike = "%" + (query == null ? "" : query.trim().toLowerCase(Locale.ROOT)) + "%";
		int total = 0;
		try (Connection con = DatabaseFactory.getConnection())
		{
			final String sql = mine
				? "SELECT * FROM tg_market WHERE seller_tg_id=? ORDER BY id DESC"
				: "SELECT * FROM tg_market WHERE LOWER(item_name) LIKE ? ORDER BY id DESC";
			try (PreparedStatement ps = con.prepareStatement(sql))
			{
				if (mine) ps.setLong(1, tgId);
				else ps.setString(1, qLike);
				try (ResultSet rs = ps.executeQuery())
				{
					final int perPage = 10;
					final int skip = Math.max(0, page) * perPage;
					while (rs.next())
					{
						if (total >= skip && rows.size() < perPage)
						{
							rows.add("{\"id\":" + rs.getInt("id")
								+ ",\"sellerCharId\":" + rs.getInt("seller_char_id")
								+ ",\"sellerTgId\":" + rs.getLong("seller_tg_id")
								+ ",\"seller\":" + str(rs.getString("seller_name"))
								+ ",\"itemId\":" + rs.getInt("item_id")
								+ ",\"name\":" + str(rs.getString("item_name"))
								+ ",\"icon\":" + str(rs.getString("icon"))
								+ ",\"grade\":" + str(rs.getString("grade"))
								+ ",\"enchant\":" + rs.getInt("enchant")
								+ ",\"count\":" + rs.getInt("count")
								+ ",\"price\":" + rs.getInt("price") + "}");
						}
						total++;
					}
				}
			}
		}
		catch (Exception e)
		{
			return err("market db error: " + e.getMessage());
		}
		final int pages = Math.max(1, (total + 9) / 10);
		return "{\"ok\":true,\"page\":" + Math.min(page, pages - 1) + ",\"pages\":" + pages + ",\"total\":" + total + ",\"items\":[" + String.join(",", rows) + "]}";
	}
	
	private String marketCreate(Player p, long tgId, int objId, int count, int price)
	{
		if (price <= 0)
		{
			return err("Ціна має бути > 0 Adena");
		}
		final Item it = p.getInventory().getItemByObjectId(objId);
		if ((it == null) || (it.getOwnerId() != p.getObjectId()))
		{
			return err("Предмет не знайдено");
		}
		if (it.isEquipped() || !it.isTradeable() || it.isQuestItem() || it.getId() == ADENA_ID)
		{
			return err("Цей предмет не можна виставити на аукціон");
		}
		final int qty = (count <= 0) ? it.getCount() : Math.min(count, it.getCount());
		final int itemId = it.getId();
		final String name = it.getItemName();
		final String icon = cleanIcon(it.getTemplate().getIcon());
		final String grade = it.getTemplate().getCrystalType().name();
		final int enchant = it.getEnchantLevel();
		
		if (p.getInventory().destroyItem(ItemProcessType.FEE, it, qty, p, null) == null)
		{
			return err("Не вдалося забрати предмет із сумки");
		}
		p.sendItemList(false);
		
		try (Connection con = DatabaseFactory.getConnection();
			PreparedStatement ps = con.prepareStatement(
				"INSERT INTO tg_market (seller_char_id, seller_tg_id, seller_name, item_id, item_name, icon, grade, enchant, count, price, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"))
		{
			ps.setInt(1, p.getObjectId());
			ps.setLong(2, tgId > 0 ? tgId : ownerTgId(p));
			ps.setString(3, p.getName());
			ps.setInt(4, itemId);
			ps.setString(5, name);
			ps.setString(6, icon);
			ps.setString(7, grade);
			ps.setInt(8, enchant);
			ps.setInt(9, qty);
			ps.setInt(10, price);
			ps.setLong(11, System.currentTimeMillis());
			ps.executeUpdate();
		}
		catch (Exception e)
		{
			final Item restored = p.getInventory().addItem(ItemProcessType.COMPENSATE, itemId, qty, p, null);
			if ((restored != null) && (enchant > 0))
			{
				restored.setEnchantLevel(enchant);
				restored.updateDatabase();
			}
			return err("DB error: " + e.getMessage());
		}
		return ok("Виставлено на аукціон: " + name + " x" + qty + " за " + price + " Adena");
	}
	
	private String marketBuy(Player buyer, long buyerTgId, int listingId)
	{
		try (Connection con = DatabaseFactory.getConnection())
		{
			int sellerCharId = 0, itemId = 0, enchant = 0, count = 0, price = 0;
			long sellerTgId = 0;
			String sellerName = "", itemName = "";
			try (PreparedStatement ps = con.prepareStatement("SELECT * FROM tg_market WHERE id=?"))
			{
				ps.setInt(1, listingId);
				try (ResultSet rs = ps.executeQuery())
				{
					if (!rs.next()) return err("Лот вже проданий або знятий");
					sellerCharId = rs.getInt("seller_char_id");
					sellerTgId = rs.getLong("seller_tg_id");
					sellerName = rs.getString("seller_name");
					itemId = rs.getInt("item_id");
					itemName = rs.getString("item_name");
					enchant = rs.getInt("enchant");
					count = rs.getInt("count");
					price = rs.getInt("price");
				}
			}
			if (sellerCharId == buyer.getObjectId())
			{
				return err("Це твій власний лот (натисни Скасувати щоб забрати)");
			}
			if (buyer.getAdena() < price)
			{
				return err("Недостатньо Adena (потрібно " + price + ")");
			}
			try (PreparedStatement del = con.prepareStatement("DELETE FROM tg_market WHERE id=?"))
			{
				del.setInt(1, listingId);
				if (del.executeUpdate() != 1)
				{
					return err("Лот вже куплено кимось іншим");
				}
			}
			if (!buyer.reduceAdena(ItemProcessType.BUY, price, buyer, true))
			{
				return err("Помилка списання Adena");
			}
			suppressItemAlerts(buyer);
			final Item bought = buyer.getInventory().addItem(ItemProcessType.BUY, itemId, count, buyer, null);
			if ((bought != null) && (enchant > 0))
			{
				bought.setEnchantLevel(enchant);
				bought.updateDatabase();
			}
			buyer.sendItemList(false);
			
			final Player seller = World.getPlayer(sellerCharId);
			if ((seller != null) && seller.isOnline())
			{
				seller.addAdena(ItemProcessType.SELL, price, seller, true);
				seller.storeMe();
			}
			else
			{
				try (PreparedStatement pay = con.prepareStatement("INSERT INTO tg_payouts (char_id, tg_id, adena, reason) VALUES (?, ?, ?, ?)"))
				{
					pay.setInt(1, sellerCharId);
					pay.setLong(2, sellerTgId);
					pay.setInt(3, price);
					pay.setString(4, "Auction sale: " + itemName);
					pay.executeUpdate();
				}
			}
			pushEvent(sellerTgId, "market_sold", sellerName, "\"name\":" + str(itemName) + ",\"count\":" + count + ",\"price\":" + price);
			return ok("Куплено " + itemName + " x" + count + " за " + price + " Adena!");
		}
		catch (Exception e)
		{
			return err("Market buy error: " + e.getMessage());
		}
	}
	
	private String marketCancel(Player p, long tgId, boolean isAdmin, int listingId)
	{
		try (Connection con = DatabaseFactory.getConnection())
		{
			int sellerCharId = 0, itemId = 0, enchant = 0, count = 0;
			long sellerTgId = 0;
			String itemName = "";
			try (PreparedStatement ps = con.prepareStatement("SELECT * FROM tg_market WHERE id=?"))
			{
				ps.setInt(1, listingId);
				try (ResultSet rs = ps.executeQuery())
				{
					if (!rs.next()) return err("Лот не знайдено");
					sellerCharId = rs.getInt("seller_char_id");
					sellerTgId = rs.getLong("seller_tg_id");
					itemId = rs.getInt("item_id");
					itemName = rs.getString("item_name");
					enchant = rs.getInt("enchant");
					count = rs.getInt("count");
				}
			}
			if (!isAdmin && (sellerTgId != tgId) && (sellerCharId != p.getObjectId()))
			{
				return err("Цей лот належить іншому гравцю");
			}
			try (PreparedStatement del = con.prepareStatement("DELETE FROM tg_market WHERE id=?"))
			{
				del.setInt(1, listingId);
				if (del.executeUpdate() != 1) return err("Не вдалося зняти лот");
			}
			suppressItemAlerts(p);
			final Item returned = p.getInventory().addItem(ItemProcessType.COMPENSATE, itemId, count, p, null);
			if ((returned != null) && (enchant > 0))
			{
				returned.setEnchantLevel(enchant);
				returned.updateDatabase();
			}
			p.sendItemList(false);
			return ok("Повернено з аукціону: " + itemName + " x" + count);
		}
		catch (Exception e)
		{
			return err("Cancel error: " + e.getMessage());
		}
	}
	
	private String tradeSend(Player from, int objId, int count, int adenaAmt, String targetName)
	{
		final String dstName = targetName == null ? "" : targetName.trim();
		if (dstName.isEmpty())
		{
			return err("Вкажи нік отримувача");
		}
		Player dst = player(dstName);
		if (dst == null)
		{
			final int cid = CharInfoTable.getInstance().getIdByName(dstName);
			if (cid > 0)
			{
				dst = AutoOfflineKeeper.spawnOfflineKeeper(cid);
			}
		}
		if (dst == null)
		{
			return err("Персонаж '" + dstName + "' не знайдений або офлайн");
		}
		if (dst.getObjectId() == from.getObjectId())
		{
			return err("Не можна передавати самому собі");
		}
		if (adenaAmt > 0)
		{
			if (from.getAdena() < adenaAmt) return err("Недостатньо Adena");
			if (!from.reduceAdena(ItemProcessType.TRANSFER, adenaAmt, dst, true)) return err("Не вдалося списати Adena");
			dst.addAdena(ItemProcessType.TRANSFER, adenaAmt, from, true);
			dst.storeMe();
			pushEvent(ownerTgId(dst), "trade_received", dst.getName(), "\"from\":" + str(from.getName()) + ",\"what\":" + str(adenaAmt + " Adena"));
			return ok("Передано " + adenaAmt + " Adena -> " + dst.getName());
		}
		final Item it = from.getInventory().getItemByObjectId(objId);
		if ((it == null) || (it.getOwnerId() != from.getObjectId()))
		{
			return err("Предмет не знайдено");
		}
		if (it.isEquipped() || !it.isTradeable() || it.isQuestItem())
		{
			return err("Цей предмет не можна передати (або спершу зніми його)");
		}
		final int qty = (count <= 0) ? it.getCount() : Math.min(count, it.getCount());
		final String iname = it.getItemName();
		suppressItemAlerts(dst);
		if (from.getInventory().transferItem(ItemProcessType.TRANSFER, objId, qty, dst.getInventory(), from, dst) == null)
		{
			return err("Не вдалося передати предмет");
		}
		from.sendItemList(false);
		dst.sendItemList(false);
		dst.storeMe();
		pushEvent(ownerTgId(dst), "trade_received", dst.getName(), "\"from\":" + str(from.getName()) + ",\"what\":" + str(iname + " x" + qty));
		return ok("Передано " + iname + " x" + qty + " -> " + dst.getName());
	}
	
	private String liveStores(int page)
	{
		final List<String> cards = new ArrayList<>();
		for (Player seller : World.getPlayers())
		{
			if ((seller == null) || !seller.isOnline() || seller.getPrivateStoreType() != PrivateStoreType.SELL)
			{
				continue;
			}
			final TradeList sl = seller.getSellList();
			if (sl == null || sl.getItems().isEmpty()) continue;
			final String town = MapRegionData.getInstance().getClosestTownName(seller);
			for (TradeItem ti : sl.getItems())
			{
				final ItemTemplate tpl = ti.getItem();
				if (tpl == null) continue;
				cards.add("{\"id\":" + ti.getObjectId()
					+ ",\"seller\":" + str(seller.getName())
					+ ",\"town\":" + str(town)
					+ ",\"itemId\":" + tpl.getId()
					+ ",\"name\":" + str(tpl.getName())
					+ ",\"icon\":" + str(cleanIcon(tpl.getIcon()))
					+ ",\"grade\":" + str(tpl.getCrystalType().name())
					+ ",\"enchant\":" + ti.getEnchant()
					+ ",\"count\":" + ti.getCount()
					+ ",\"price\":" + ti.getPrice() + "}");
			}
		}
		final int perPage = 10;
		final int pages = Math.max(1, (cards.size() + perPage - 1) / perPage);
		final int pg = Math.max(0, Math.min(pages - 1, page));
		final List<String> slice = cards.subList(pg * perPage, Math.min(cards.size(), (pg + 1) * perPage));
		return "{\"ok\":true,\"page\":" + pg + ",\"pages\":" + pages + ",\"total\":" + cards.size() + ",\"items\":[" + String.join(",", slice) + "]}";
	}
	
	private String storeBuy(Player buyer, String sellerName, int itemObjId, int count)
	{
		final Player seller = World.getPlayer(sellerName);
		if ((seller == null) || !seller.isOnline() || seller.getPrivateStoreType() != PrivateStoreType.SELL)
		{
			return err("Лавка продавця вже закрита");
		}
		final TradeList sl = seller.getSellList();
		TradeItem found = null;
		for (TradeItem ti : sl.getItems())
		{
			if (ti.getObjectId() == itemObjId)
			{
				found = ti;
				break;
			}
		}
		if (found == null)
		{
			return err("Товар вже розкупили");
		}
		final int qty = Math.max(1, Math.min(count, found.getCount()));
		suppressItemAlerts(buyer);
		final int res = sl.privateStoreBuy(buyer, Set.of(new RequestTrade(itemObjId, qty, found.getPrice())));
		if (res != 0)
		{
			return err("Помилка покупки (можливо не вистачає Adena)");
		}
		if (sl.getItems().isEmpty())
		{
			seller.setPrivateStoreType(PrivateStoreType.NONE);
			seller.standUp();
			seller.broadcastUserInfo();
		}
		return ok("Куплено у " + seller.getName() + ": " + found.getItem().getName() + " x" + qty);
	}
	
	private String raidbosses(int page, String filter, String query)
	{
		final RaidBossSpawnManager rbm = RaidBossSpawnManager.getInstance();
		final String qLower = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
		final long now = System.currentTimeMillis();
		
		final List<Map.Entry<Integer, NpcTemplate>> rows = new ArrayList<>();
		for (Integer id : rbm.getSpawns().keySet())
		{
			final NpcTemplate tpl = NpcData.getInstance().getTemplate(id);
			if (tpl == null) continue;
			final RaidBossStatus st = rbm.getRaidBossStatusId(id);
			if ("alive".equalsIgnoreCase(filter) && (st != RaidBossStatus.ALIVE)) continue;
			if ("dead".equalsIgnoreCase(filter) && (st != RaidBossStatus.DEAD)) continue;
			if (!qLower.isEmpty() && !tpl.getName().toLowerCase(Locale.ROOT).contains(qLower)) continue;
			rows.add(Map.entry(id, tpl));
		}
		rows.sort(Comparator.comparingInt((Map.Entry<Integer, NpcTemplate> e) -> e.getValue().getLevel()).thenComparing(e -> e.getValue().getName()));
		
		final int perPage = 16;
		final int pages = Math.max(1, (rows.size() + perPage - 1) / perPage);
		final int pg = Math.max(0, Math.min(pages - 1, page));
		
		final StringBuilder sb = new StringBuilder(2048);
		sb.append("{\"ok\":true,\"page\":").append(pg).append(",\"pages\":").append(pages).append(",\"total\":").append(rows.size()).append(",\"bosses\":[");
		boolean first = true;
		for (int i = pg * perPage; (i < rows.size()) && (i < ((pg + 1) * perPage)); i++)
		{
			final int id = rows.get(i).getKey();
			final NpcTemplate tpl = rows.get(i).getValue();
			final RaidBossStatus st = rbm.getRaidBossStatusId(id);
			final RaidBoss live = rbm.getBosses().get(id);
			final StatSet info = rbm.getStoredInfo().get(id);
			final long respTime = info != null ? info.getLong("respawnTime", 0L) : 0L;
			final long respMs = (st == RaidBossStatus.DEAD && respTime > now) ? (respTime - now) : 0L;
			final int hpPct = (live != null && live.getMaxHp() > 0) ? (int) ((live.getCurrentHp() * 100) / live.getMaxHp()) : (st == RaidBossStatus.ALIVE ? 100 : 0);
			final String town = live != null ? MapRegionData.getInstance().getClosestTownName(live) : "Respawning";
			if (!first) sb.append(',');
			first = false;
			sb.append("{\"id\":").append(id)
				.append(",\"name\":").append(str(tpl.getName()))
				.append(",\"level\":").append(tpl.getLevel())
				.append(",\"status\":").append(str(st.name()))
				.append(",\"hpPct\":").append(hpPct)
				.append(",\"respawnMs\":").append(respMs)
				.append(",\"town\":").append(str(town)).append('}');
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private String admin()
	{
		int onlineReal = 0, offlinePlay = 0, aiBots = 0;
		final List<Player> nonBots = new ArrayList<>();
		for (Player p : World.getPlayers())
		{
			if ((p == null) || !p.isOnline()) continue;
			if (AiBotManager.getInstance().isBot(p)) aiBots++;
			else if (p.isOfflinePlay()) { offlinePlay++; nonBots.add(p); }
			else { onlineReal++; nonBots.add(p); }
		}
		nonBots.sort(Comparator.comparingInt(Player::getLevel).reversed().thenComparing(Player::getName));
		final Runtime rt = Runtime.getRuntime();
		final long heapUsed = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
		final long heapMax = rt.maxMemory() / (1024L * 1024L);
		final long uptimeSec = Math.max(0L, (System.currentTimeMillis() - GameServer.getStartTime()) / 1000L);
		final double loadAvg = ManagementFactory.getOperatingSystemMXBean().getSystemLoadAverage();
		
		final StringBuilder psb = new StringBuilder(1024);
		boolean first = true;
		int shown = 0;
		for (Player p : nonBots)
		{
			if (shown++ >= 16) break;
			if (!first) psb.append(',');
			first = false;
			psb.append("{\"name\":").append(str(p.getName()))
				.append(",\"level\":").append(p.getLevel())
				.append(",\"class\":").append(str(p.getPlayerClass().name()))
				.append(",\"town\":").append(str(MapRegionData.getInstance().getClosestTownName(p)))
				.append(",\"offlinePlay\":").append(p.isOfflinePlay())
				.append(",\"dead\":").append(p.isDead()).append('}');
		}
		return "{\"ok\":true,\"uptimeSec\":" + uptimeSec + ",\"onlineReal\":" + onlineReal + ",\"offlinePlay\":" + offlinePlay
			+ ",\"aiBots\":" + aiBots + ",\"totalOnline\":" + (onlineReal + offlinePlay + aiBots)
			+ ",\"heapUsedMb\":" + heapUsed + ",\"heapMaxMb\":" + heapMax
			+ ",\"cpus\":" + rt.availableProcessors() + ",\"loadAvg\":" + String.format(Locale.ROOT, "%.2f", Math.max(0.0, loadAvg))
			+ ",\"players\":[" + psb + "]}";
	}
	
	private String adminAnnounce(String text)
	{
		final String msg = text == null ? "" : text.trim();
		if (msg.isEmpty()) return err("empty announcement");
		return onGame(() ->
		{
			World.broadcastToAllOnlinePlayers(msg, true);
			return ok("announced: " + msg);
		});
	}
	
	private void syncGlobalMirror(Player p, AutoOfflineKeeper.CharFarmConfig cfg)
	{
		if (_character.equalsIgnoreCase(p.getName()))
		{
			AutoOfflineKeeper.PAUSED = cfg.paused;
			AutoOfflineKeeper.FARM_MODE = cfg.farmMode;
			AutoOfflineKeeper.PREFERRED_INSTANCE_ROOM = cfg.prefRoom;
			AutoOfflineKeeper.PREFERRED_INSTANCE_DIFF = cfg.prefDiff;
			AutoOfflineKeeper.PREFERRED_OPEN_TIER = cfg.prefTier;
			AutoOfflineKeeper.TARGET_PARTY_SIZE_CFG = cfg.targetPartySize;
		}
	}
	
	private String pause(Player p, boolean pause)
	{
		final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
		cfg.paused = pause;
		AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
		syncGlobalMirror(p, cfg);
		if (pause)
		{
			AutoPlayTaskManager.getInstance().stopAutoPlay(p);
			p.abortAttack();
			p.abortCast();
			p.setTarget(null);
		}
		return ok(pause ? "Фарм поставлено на паузу" : "Фарм відновлено (запуститься до 15с)");
	}
	
	private String configFarm(Player p, Map<String, String> q)
	{
		final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
		if (q.containsKey("mode"))
		{
			final String m = q.get("mode").toLowerCase(Locale.ROOT);
			// The open world has no monsters: "open" falls back to choosing an instance.
			if (m.equals("auto") || m.equals("instance")) cfg.farmMode = m;
			else if (m.equals("open")) cfg.farmMode = "auto";
		}
		if (q.containsKey("room"))
		{
			final int r = intOf(q.get("room"), -1);
			if (r == 0 || ((r >= 5) && (r <= 80) && ((r % 5) == 0))) cfg.prefRoom = r;
		}
		if (q.containsKey("diff"))
		{
			final String d = q.get("diff").toLowerCase(Locale.ROOT);
			if (d.equals("auto") || d.equals("easy") || d.equals("normal") || d.equals("hard")) cfg.prefDiff = d;
			else if (d.equals("mega_hard") || d.equals("megahard") || d.equals("mega") || d.equals("mega-hard")) cfg.prefDiff = "mega_hard";
		}
		if (q.containsKey("tier"))
		{
			final int t = intOf(q.get("tier"), -99);
			if (t >= -1 && t < AutoOfflineKeeper.HUNTING_ZONES.length) cfg.prefTier = t;
		}
		if (q.containsKey("partySize"))
		{
			cfg.targetPartySize = Math.max(1, Math.min(9, intOf(q.get("partySize"), 7)));
		}
		AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
		syncGlobalMirror(p, cfg);
		if ("1".equals(q.get("resetStats"))) tracker(p).reset(p);
		return ok("Налаштування фарму збережено");
	}
	
	private String startFarmAt(Player p, Map<String, String> q)
	{
		// The open world has no monsters: every start goes to a farm instance.
		final String kind = "instance";
		final Party party = p.getParty();
		if ((party != null) && !party.isLeader(p))
		{
			return err("Ти в паті — відкрити інсту може лише лідер паті (" + (party.getLeader() != null ? party.getLeader().getName() : "лідер") + ")");
		}
		final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
		cfg.paused = false;
		PassiveBuffManager.getInstance().ensurePassiveBuffs(p);
		
		String msg;
		if ("instance".equals(kind))
		{
			final int room = intOf(q.get("room"), Math.max(5, AutoOfflineKeeper.getFarmInstanceRoomLevel(p.getLevel())));
			final String diff = diffKey(q.get("diff"));
			cfg.farmMode = "instance";
			cfg.prefRoom = room;
			cfg.prefDiff = diff;
			AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
			syncGlobalMirror(p, cfg);
			
			final IVoicedCommandHandler h = VoicedCommandHandler.getInstance().getHandler("instance");
			if (h != null)
			{
				h.onCommand("instance", p, "close");
				h.onCommand("instance", p, "enter " + room + " " + diff);
			}
			if (p.getInstanceId() == 0)
			{
				return err("Не вдалося зайти в Farm Instance Lv." + room + " [" + diff.toUpperCase() + "]");
			}
			msg = p.getName() + " зайшов у Farm Instance Lv." + room + " [" + diff.toUpperCase() + "] і почав кач!";
		}
		else
		{
			final int tier = Math.max(0, Math.min(AutoOfflineKeeper.HUNTING_ZONES.length - 1, intOf(q.get("tier"), AutoOfflineKeeper.getZoneTier(p.getLevel()))));
			cfg.farmMode = "open";
			cfg.prefTier = tier;
			cfg.prefRoom = 0;
			AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
			syncGlobalMirror(p, cfg);
			
			if (p.getInstanceId() > 0)
			{
				final IVoicedCommandHandler h = VoicedCommandHandler.getInstance().getHandler("instance");
				if (h != null) h.onCommand("instance", p, "close");
			}
			final Location loc = AutoOfflineKeeper.HUNTING_ZONES[tier];
			p.abortAttack();
			p.abortCast();
			p.setTarget(null);
			p.setInstanceId(0);
			p.teleToLocation(loc, 0, 60);
			p.onTeleported();
			msg = p.getName() + " відправлений у " + AutoOfflineKeeper.HUNTING_ZONE_NAMES[tier] + " і почав кач!";
		}
		
		AutoOfflineKeeper.applyAutoPlayPrefs(p, cfg);
		if (!p.isMageClass() && !p.getAutoUseSettings().getAutoActions().contains(2))
		{
			p.getAutoUseSettings().getAutoActions().add(2);
		}
		if (!p.isAutoPlaying())
		{
			AutoPlayTaskManager.getInstance().startAutoPlay(p);
			AutoUseTaskManager.getInstance().startAutoUseTask(p);
		}
		if (AutoPotionsConfig.AUTO_POTIONS_ENABLED && !AutoPotionTaskManager.getInstance().hasPlayer(p))
		{
			AutoPotionTaskManager.getInstance().add(p);
		}
		return ok(msg);
	}
	
	// ---------------------------------------------------------------- Raid loot: who got what
	// Every raid room is watched: inventories of everyone inside are snapshotted on arrival and diffed
	// when the room closes (or 50s after the kill, once the floor drop has been picked up).
	
	private static final class RaidTrack
	{
		String boss = "?";
		int level;
		long killedAt;
		long finishedAt;
		final Map<Integer, Map<Integer, Long>> snap = new ConcurrentHashMap<>();
		final Map<Integer, String> names = new ConcurrentHashMap<>();
		String lootJson;
	}
	
	private static final Map<Integer, RaidTrack> RAID_TRACKS = new ConcurrentHashMap<>();
	private static final Map<Integer, RaidTrack> LAST_RAID_LOOT = new ConcurrentHashMap<>();
	private static final long RAID_LOOT_KEEP_MS = 60 * 60 * 1000L;
	
	private static Map<Integer, Long> inventoryCounts(Player p)
	{
		final Map<Integer, Long> m = new HashMap<>();
		for (Item it : p.getInventory().getItems())
		{
			m.merge(it.getId(), (long) it.getCount(), Long::sum);
		}
		return m;
	}
	
	private static void raidLootTick()
	{
		try
		{
			final IVoicedCommandHandler h = raidHandler();
			final Object worlds = (h == null) ? null : raidStatic(h, "ACTIVE_WORLDS");
			final long now = System.currentTimeMillis();
			if (worlds instanceof Map)
			{
				for (Map.Entry<?, ?> e : ((Map<?, ?>) worlds).entrySet())
				{
					final int instId = (Integer) e.getKey();
					final Object world = e.getValue();
					final RaidTrack t = RAID_TRACKS.computeIfAbsent(instId, k ->
					{
						final RaidTrack nt = new RaidTrack();
						final Object boss = reflectField(world, "boss");
						nt.boss = String.valueOf(reflectField(boss, "name"));
						nt.level = intField(boss, "level");
						return nt;
					});
					if (t.lootJson != null)
					{
						continue;
					}
					final org.l2jmobius.gameserver.entity.instancezone.Instance inst = InstanceManager.getInstance().getInstance(instId);
					if ((inst != null) && (t.killedAt == 0))
					{
						for (Integer objId : inst.getPlayers())
						{
							final Player m = World.getPlayer(objId);
							if ((m != null) && (m.getInstanceId() == instId) && !t.snap.containsKey(objId))
							{
								t.snap.put(objId, inventoryCounts(m));
								t.names.put(objId, m.getName());
							}
						}
					}
					if (Boolean.TRUE.equals(reflectField(world, "bossKilled")) && (t.killedAt == 0))
					{
						t.killedAt = now;
					}
					// The drop falls on the floor and autoplay picks it up over the next seconds; the room closes 60s after the kill.
					if ((t.killedAt > 0) && ((now - t.killedAt) >= 50000L))
					{
						finishRaidLoot(t, now);
					}
				}
			}
			// Rooms closed before the diff ran (e.g. killed right before closing): finish what was killed, drop the rest.
			for (Map.Entry<Integer, RaidTrack> e : RAID_TRACKS.entrySet())
			{
				final RaidTrack t = e.getValue();
				final boolean active = (worlds instanceof Map) && ((Map<?, ?>) worlds).containsKey(e.getKey());
				if (!active)
				{
					if ((t.lootJson == null) && (t.killedAt > 0))
					{
						finishRaidLoot(t, now);
					}
					RAID_TRACKS.remove(e.getKey());
				}
			}
			LAST_RAID_LOOT.values().removeIf(t -> (now - t.finishedAt) > RAID_LOOT_KEEP_MS);
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "TelegramBridge: raid loot tick failed", e);
		}
	}
	
	private static void finishRaidLoot(RaidTrack t, long now)
	{
		final StringBuilder sb = new StringBuilder(512);
		sb.append('[');
		boolean first = true;
		for (Map.Entry<Integer, Map<Integer, Long>> e : t.snap.entrySet())
		{
			final Player m = World.getPlayer(e.getKey());
			if (m == null)
			{
				continue;
			}
			final Map<Integer, Long> before = e.getValue();
			final Map<Integer, Long> after = inventoryCounts(m);
			for (Map.Entry<Integer, Long> a : after.entrySet())
			{
				final long gained = a.getValue() - before.getOrDefault(a.getKey(), 0L);
				if (gained <= 0)
				{
					continue;
				}
				final ItemTemplate tpl = ItemData.getInstance().getTemplate(a.getKey());
				if (tpl == null)
				{
					continue;
				}
				// Shots and potions burnt and restocked during the fight are not loot.
				if (KEEP_CONSUMABLE_IDS.contains(a.getKey()) && (a.getKey() != 57) && (a.getKey() != 3470))
				{
					continue;
				}
				if (!first)
				{
					sb.append(',');
				}
				first = false;
				sb.append("{\"who\":").append(str(t.names.getOrDefault(e.getKey(), m.getName())));
				sb.append(",\"bot\":").append(AiBotManager.getInstance().isBot(m));
				sb.append(",\"itemId\":").append(a.getKey());
				sb.append(",\"name\":").append(str(tpl.getName()));
				sb.append(",\"count\":").append(gained);
				sb.append(",\"grade\":").append(str(tpl.getCrystalType().name()));
				sb.append(",\"icon\":").append(str(cleanIcon(tpl.getIcon()))).append('}');
			}
		}
		sb.append(']');
		t.lootJson = sb.toString();
		t.finishedAt = now;
		for (Integer objId : t.snap.keySet())
		{
			LAST_RAID_LOOT.put(objId, t);
		}
	}

	// ---------------------------------------------------------------- Raid Instance (.rb)
	// RaidInstance keeps its bosses, rooms and cooldowns in private statics, so they are read reflectively.
	
	private static IVoicedCommandHandler raidHandler()
	{
		return VoicedCommandHandler.getInstance().getHandler("rb");
	}
	
	private static Object raidStatic(IVoicedCommandHandler h, String name)
	{
		try
		{
			final java.lang.reflect.Field f = h.getClass().getDeclaredField(name);
			f.setAccessible(true);
			return f.get(null);
		}
		catch (Exception e)
		{
			return null;
		}
	}
	
	private static Object raidWorldFor(IVoicedCommandHandler h, Player p)
	{
		try
		{
			final java.lang.reflect.Method m = h.getClass().getDeclaredMethod("findWorldForPlayer", Player.class);
			m.setAccessible(true);
			return m.invoke(null, p);
		}
		catch (Exception e)
		{
			return null;
		}
	}
	
	private static long raidCooldownSec(IVoicedCommandHandler h, Player p, int bossId)
	{
		final Object cds = raidStatic(h, "COOLDOWNS");
		if (!(cds instanceof Map))
		{
			return 0L;
		}
		final Object end = ((Map<?, ?>) cds).get(p.getObjectId() + ":" + bossId);
		return (end instanceof Long) ? Math.max(0L, ((Long) end - System.currentTimeMillis()) / 1000L) : 0L;
	}
	
	private static int intField(Object o, String name)
	{
		final Object v = (o == null) ? null : reflectField(o, name);
		return (v instanceof Integer) ? (Integer) v : 0;
	}
	
	private static String raidInfo(Player p)
	{
		final IVoicedCommandHandler h = raidHandler();
		if (h == null)
		{
			return err("Raid Instance недоступна на сервері");
		}
		final Object configs = raidStatic(h, "BOSS_CONFIGS");
		final Party party = p.getParty();
		final StringBuilder sb = new StringBuilder(1024);
		sb.append("{\"ok\":true,\"level\":").append(p.getLevel());
		sb.append(",\"partySize\":").append(party == null ? 1 : party.getMemberCount());
		sb.append(",\"leader\":").append((party == null) || party.isLeader(p));
		sb.append(",\"inInstance\":").append(p.getInstanceId() > 0);
		sb.append(",\"bosses\":[");
		if (configs instanceof Map)
		{
			boolean first = true;
			for (Object cfg : ((Map<?, ?>) configs).values())
			{
				final int id = intField(cfg, "npcId");
				if (!first)
				{
					sb.append(',');
				}
				first = false;
				final Object name = reflectField(cfg, "name");
				sb.append("{\"id\":").append(id).append(",\"level\":").append(intField(cfg, "level"));
				sb.append(",\"name\":").append(str(String.valueOf(name)));
				sb.append(",\"cdSec\":").append(raidCooldownSec(h, p, id)).append('}');
			}
		}
		sb.append("],\"loot\":");
		boolean pending = false;
		for (RaidTrack t : RAID_TRACKS.values())
		{
			if ((t.killedAt > 0) && (t.lootJson == null) && t.snap.containsKey(p.getObjectId()))
			{
				pending = true;
			}
		}
		sb.append(pending ? "{\"pending\":true}" : "");
		final RaidTrack last = pending ? null : LAST_RAID_LOOT.get(p.getObjectId());
		if (pending)
		{
			// already written
		}
		else if ((last == null) || (last.lootJson == null))
		{
			sb.append("null");
		}
		else
		{
			sb.append("{\"boss\":").append(str(last.boss)).append(",\"level\":").append(last.level);
			sb.append(",\"agoSec\":").append((System.currentTimeMillis() - last.killedAt) / 1000L);
			sb.append(",\"items\":").append(last.lootJson).append('}');
		}
		sb.append(",\"active\":");
		final Object world = raidWorldFor(h, p);
		if (world == null)
		{
			sb.append("null");
		}
		else
		{
			final Object boss = reflectField(world, "boss");
			final int bossId = intField(boss, "npcId");
			final int instId = ((org.l2jmobius.gameserver.entity.instancezone.InstanceWorld) world).getInstanceId();
			final Object end = reflectField(world, "endTime");
			final Object killed = reflectField(world, "bossKilled");
			int hpPct = 0;
			final org.l2jmobius.gameserver.entity.instancezone.Instance inst = InstanceManager.getInstance().getInstance(instId);
			int inside = 0;
			if (inst != null)
			{
				for (org.l2jmobius.gameserver.entity.actor.Npc npc : inst.getNpcs())
				{
					if ((npc.getId() == bossId) && !npc.isDead() && (npc.getMaxHp() > 0))
					{
						hpPct = (int) Math.ceil((npc.getCurrentHp() * 100) / npc.getMaxHp());
					}
				}
				inside = inst.getPlayers().size();
			}
			sb.append("{\"bossId\":").append(bossId);
			sb.append(",\"name\":").append(str(String.valueOf(reflectField(boss, "name"))));
			sb.append(",\"level\":").append(intField(boss, "level"));
			sb.append(",\"leftSec\":").append((end instanceof Long) ? Math.max(0L, ((Long) end - System.currentTimeMillis()) / 1000L) : 0L);
			sb.append(",\"killed\":").append(Boolean.TRUE.equals(killed));
			sb.append(",\"hp\":").append(hpPct);
			sb.append(",\"players\":").append(inside);
			sb.append(",\"here\":").append(p.getInstanceId() == instId);
			sb.append(",\"owner\":").append(intField(world, "ownerId") == p.getObjectId());
			sb.append('}');
		}
		return sb.append('}').toString();
	}
	
	private static void raidAfterTeleport(Player p)
	{
		final Party party = p.getParty();
		final List<Player> members = (party == null) ? Collections.singletonList(p) : party.getMembers();
		for (Player m : members)
		{
			if ((m != null) && ((m.getClient() == null) || m.getClient().isDetached()) && m.isTeleporting())
			{
				m.onTeleported();
			}
		}
		AutoOfflineKeeper.syncRaidTargetMode(p);
	}
	
	private static String controlRaid(Player p, Map<String, String> q)
	{
		final IVoicedCommandHandler h = raidHandler();
		if (h == null)
		{
			return err("Raid Instance недоступна на сервері");
		}
		final String act = q.getOrDefault("action", "").toLowerCase(Locale.ROOT);
		final Object world = raidWorldFor(h, p);
		final Party party = p.getParty();
		final boolean leader = (party == null) || party.isLeader(p);
		switch (act)
		{
			case "enter":
			{
				final int bossId = intOf(q.get("bossId"), 0);
				final Object configs = raidStatic(h, "BOSS_CONFIGS");
				final Object cfg = (configs instanceof Map) ? ((Map<?, ?>) configs).get(bossId) : null;
				if (cfg == null)
				{
					return err("Невідомий рейд-бос");
				}
				if (world != null)
				{
					return err("Вже є активна рейд-кімната (" + reflectField(reflectField(world, "boss"), "name") + "). Повернись у неї або закрий.");
				}
				if (!leader)
				{
					return err("Почати рейд може тільки лідер паті");
				}
				final long cd = raidCooldownSec(h, p, bossId);
				if (cd > 0)
				{
					return err("Кулдаун ще " + (cd / 60) + "хв " + (cd % 60) + "с");
				}
				if (p.isInOlympiadMode() || p.isInDuel())
				{
					return err("Зараз не можна увійти в рейд");
				}
				// A farm room blocks entry: leave it first (the keeper re-opens it after the raid).
				if (p.getInstanceId() > 0)
				{
					final IVoicedCommandHandler farm = VoicedCommandHandler.getInstance().getHandler("instance");
					if (farm != null)
					{
						farm.onCommand("instance", p, "close");
					}
					if (p.getInstanceId() > 0)
					{
						p.setInstanceId(0);
						p.teleToLocation(new Location(83400, 148600, -3405), 0, 40);
						p.onTeleported();
					}
				}
				final AutoOfflineKeeper.CharFarmConfig fc = AutoOfflineKeeper.getConfig(p.getObjectId());
				fc.paused = false;
				PassiveBuffManager.getInstance().ensurePassiveBuffs(p);
				if (p.isDead())
				{
					p.doRevive();
				}
				p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
				p.setCurrentCp(p.getMaxCp());
				h.onCommand("rb", p, "enter " + bossId);
				if (!AutoOfflineKeeper.isInRaidInstance(p))
				{
					return err("Не вдалося відкрити рейд-кімнату");
				}
				raidAfterTeleport(p);
				AutoOfflineKeeper.applyAutoPlayPrefs(p, fc);
				if (!p.isMageClass() && !p.getAutoUseSettings().getAutoActions().contains(2))
				{
					p.getAutoUseSettings().getAutoActions().add(2);
				}
				if (!p.isAutoPlaying())
				{
					AutoPlayTaskManager.getInstance().startAutoPlay(p);
					AutoUseTaskManager.getInstance().startAutoUseTask(p);
				}
				if (AutoPotionsConfig.AUTO_POTIONS_ENABLED && !AutoPotionTaskManager.getInstance().hasPlayer(p))
				{
					AutoPotionTaskManager.getInstance().add(p);
				}
				final int members = (p.getParty() == null) ? 1 : p.getParty().getMemberCount();
				return ok(p.getName() + " зайшов до " + reflectField(cfg, "name") + (members > 1 ? " з паті (" + members + ")" : " соло") + ". Бій почався!");
			}
			case "rejoin":
			{
				if (world == null)
				{
					return err("Активної рейд-кімнати немає");
				}
				if ((p.getInstanceId() > 0) && !AutoOfflineKeeper.isInRaidInstance(p))
				{
					final IVoicedCommandHandler farm = VoicedCommandHandler.getInstance().getHandler("instance");
					if (farm != null)
					{
						farm.onCommand("instance", p, "close");
					}
				}
				h.onCommand("rb", p, "rejoin");
				if (leader && (party != null))
				{
					h.onCommand("rb", p, "pull");
				}
				raidAfterTeleport(p);
				return AutoOfflineKeeper.isInRaidInstance(p) ? ok("Повернувся в рейд-кімнату") : err("Не вдалося повернутися");
			}
			case "close":
			{
				if (world == null)
				{
					return err("Активної рейд-кімнати немає");
				}
				if ((intField(world, "ownerId") == p.getObjectId()) || ((party != null) && party.isLeader(p)))
				{
					h.onCommand("rb", p, "close");
				}
				else
				{
					h.onCommand("rb", p, "exit");
				}
				raidAfterTeleport(p);
				return ok("Рейд-кімнату закрито, герой повертається до фарму");
			}
			default:
				return err("unknown raid action");
		}
	}
	
	private static String diffKey(String value)
	{
		if ("mega_hard".equalsIgnoreCase(value) || "megahard".equalsIgnoreCase(value) || "mega".equalsIgnoreCase(value) || "mega-hard".equalsIgnoreCase(value)) return "mega_hard";
		if ("hard".equalsIgnoreCase(value)) return "hard";
		return ("easy".equalsIgnoreCase(value) || "izi".equalsIgnoreCase(value)) ? "easy" : "normal";
	}
	
	private static final long ADENA_PER_FA = 100000L;
	
	private static String faExchange(Player p, int count)
	{
		final int n = Math.max(1, Math.min(10000, count));
		final long cost = n * ADENA_PER_FA;
		if ((cost > Integer.MAX_VALUE) || (p.getAdena() < cost)) return err("Недостатньо Adena (потрібно " + cost + ")");
		if (!p.reduceAdena(ItemProcessType.FEE, (int) cost, p, true)) return err("Помилка списання Adena");
		p.getInventory().addItem(ItemProcessType.BUY, FESTIVAL_ADENA_ID, n, p, true);
		p.sendItemList(false);
		return ok("Обміняно " + cost + " Adena на " + n + " Festival Adena");
	}
	
	private static String faSell(Player p, int count)
	{
		final int n = Math.max(1, Math.min(10000, count));
		final long gain = n * ADENA_PER_FA;
		if (p.getInventory().getInventoryItemCount(FESTIVAL_ADENA_ID, -1) < n) return err("Недостатньо Festival Adena (потрібно " + n + ")");
		if ((p.getAdena() + gain) > org.l2jmobius.gameserver.entity.itemcontainer.Inventory.MAX_ADENA) return err("Забагато Adena в сумці");
		if (!p.destroyItemByItemId(ItemProcessType.FEE, FESTIVAL_ADENA_ID, n, p, true)) return err("Помилка списання Festival Adena");
		p.addAdena(ItemProcessType.BUY, (int) gain, p, true);
		p.sendItemList(false);
		return ok("Обміняно " + n + " Festival Adena на " + gain + " Adena");
	}
	
	private static String controlInstance(Player p, Map<String, String> q)
	{
		final IVoicedCommandHandler h = VoicedCommandHandler.getInstance().getHandler("instance");
		if (h == null) return err("FarmInstance handler unavailable");
		final String act = q.getOrDefault("action", "").toLowerCase(Locale.ROOT);
		switch (act)
		{
			case "enter":
			{
				final Party party = p.getParty();
				if ((party != null) && !party.isLeader(p))
				{
					return err("Ти в паті — відкрити інсту може лише лідер паті (" + (party.getLeader() != null ? party.getLeader().getName() : "лідер") + ")");
				}
				final int room = intOf(q.get("room"), 10);
				final String diff = diffKey(q.get("diff"));
				final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
				cfg.farmMode = "instance";
				cfg.prefRoom = room;
				cfg.prefDiff = diff;
				AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
				h.onCommand("instance", p, "close");
				h.onCommand("instance", p, "enter " + room + " " + diff);
				if (p.getInstanceId() == 0)
				{
					return err("Не вдалося зайти в інстанс Lv." + room + " (" + diff + ")");
				}
				return ok("entered instance Lv." + room + " (" + diff + ")");
			}
			case "rejoin":
			case "pull":
			case "exit":
			case "close":
				h.onCommand("instance", p, act);
				return ok("instance " + act + " done");
			default:
				return err("unknown instance action");
		}
	}
	
	private static String teleportTo(Player p, String dest)
	{
		final String key = dest == null ? "" : dest.trim().toLowerCase(Locale.ROOT);
		Location loc = TOWNS.get(key);
		if ((loc == null) && key.startsWith("spot"))
		{
			final int idx = intOf(key.substring(4), -1);
			if ((idx >= 0) && (idx < AutoOfflineKeeper.HUNTING_ZONES.length)) loc = AutoOfflineKeeper.HUNTING_ZONES[idx];
		}
		if (loc == null) return err("unknown destination: " + dest);
		p.abortAttack();
		p.abortCast();
		p.setTarget(null);
		p.setInstanceId(0);
		p.teleToLocation(loc, 0, 60);
		p.onTeleported();
		return ok("teleported to " + key);
	}
	
	/** Tap on the ground in the 3D battle: the hero runs there. Auto-hunt is paused, otherwise it would pull the hero straight back. */
	private static String moveTo(Player p, int x, int y, int z)
	{
		if (p.isAlikeDead()) return err("Персонаж мертвий");
		if (p.isSitting()) return err("Персонаж сидить");
		if (p.isMovementDisabled() || p.isCastingNow()) return err("Зараз не можна рухатися");
		if (Math.hypot(x - p.getX(), y - p.getY()) > 3000) return err("Задалеко");
		if (z == Integer.MIN_VALUE) z = p.getZ();
		if (!canMoveInRift(p, x, y, z)) return err("Прохід перекрито");
		final boolean wasAuto = p.isAutoPlaying();
		if (wasAuto) AutoPlayTaskManager.getInstance().stopAutoPlay(p);
		if (p.isAttackingNow()) p.abortAttack();
		p.setTarget(null);
		p.setRunning();
		p.getAI().setIntentionMoveTo(new Location(x, y, z));
		return "{\"ok\":true,\"autoStopped\":" + wasAuto + "}";
	}
	
	private static boolean canMoveInRift(Player p, int x, int y, int z)
	{
		final DimensionalRiftManager manager = DimensionalRiftManager.getInstance();
		final DimensionalRiftRoom bounds = manager.getRoom((byte) 0, (byte) 1);
		if ((bounds == null) || !bounds.checkIfInZone(p.getX(), p.getY(), p.getZ()))
		{
			return true;
		}
		for (byte type = 0; type <= 6; type++)
		{
			for (byte id = (byte) (type == 0 ? 0 : 1); id <= (type == 0 ? 0 : 9); id++)
			{
				final DimensionalRiftRoom room = manager.getRoom(type, id);
				if ((room == null) || !room.checkIfInZone(p.getX(), p.getY(), p.getZ()))
				{
					continue;
				}
				if (!room.checkIfInZone(x, y, z))
				{
					return false;
				}
				final Location valid = GeoEngine.getInstance().getValidLocation(p.getX(), p.getY(), p.getZ(), x, y, z, p.getInstanceId());
				return Math.hypot(valid.getX() - x, valid.getY() - y) <= 16;
			}
		}
		return false;
	}

	private String controlAutoPlay(Player p, Map<String, String> q)
	{
		final String toggle = q.getOrDefault("toggle", "");
		switch (toggle)
		{
			case "active":
			{
				final String enabled = q.get("enabled");
				if ((enabled != null) && !"true".equals(enabled) && !"false".equals(enabled))
				{
					return err("Некоректний стан автобою");
				}
				final boolean start = enabled == null ? !p.isAutoPlaying() : Boolean.parseBoolean(enabled);
				if (!start)
				{
					if (enabled == null)
					{
						AutoPlayTaskManager.getInstance().stopAutoPlay(p);
						return ok("AutoPlay stopped");
					}
					pause(p, true);
					return "{\"ok\":true,\"autoPlaying\":false}";
				}
				if (enabled != null)
				{
					if (p.isAlikeDead() || p.isSitting())
					{
						return err("Зараз не можна запустити автобій");
					}
					pause(p, false);
					if (!p.isAutoPlaying() && p.isMoving() && (p.getAI().getIntention() == Intention.MOVE_TO))
					{
						p.stopMove(null);
						p.getAI().setIntentionActive();
					}
				}
				AutoPlayTaskManager.getInstance().startAutoPlay(p);
				AutoUseTaskManager.getInstance().startAutoUseTask(p);
				if (AutoPotionsConfig.AUTO_POTIONS_ENABLED && !AutoPotionTaskManager.getInstance().hasPlayer(p))
				{
					AutoPotionTaskManager.getInstance().add(p);
				}
				return enabled == null ? ok("AutoPlay started") : "{\"ok\":true,\"autoPlaying\":" + p.isAutoPlaying() + "}";
			}
			case "pickup":
			{
				final boolean next = !p.getAutoPlaySettings().doPickup();
				p.getAutoPlaySettings().setPickup(next);
				final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
				cfg.pickup = next;
				AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
				return ok("Pickup: " + next);
			}
			case "shortRange":
			{
				final boolean next = !p.getAutoPlaySettings().isShortRange();
				p.getAutoPlaySettings().setShortRange(next);
				final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
				cfg.shortRange = next;
				AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
				return ok("Range: " + (next ? "Short" : "Long"));
			}
			case "respectful":
			{
				final boolean next = !p.getAutoPlaySettings().isRespectfulHunting();
				p.getAutoPlaySettings().setRespectfulHunting(next);
				final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
				cfg.respectful = next;
				AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
				return ok("Respectful: " + next);
			}
			case "noMove":
			{
				final boolean next = !p.getAutoPlaySettings().isNoMove();
				p.getAutoPlaySettings().setNoMove(next);
				if (next && p.isAutoPlaying() && p.isMoving())
				{
					p.stopMove(null);
					p.getAI().setIntentionIdle();
				}
				final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
				cfg.noMove = next;
				AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
				return ok(next ? "Не рухатись: увімкнено" : "Не рухатись: вимкнено");
			}
			case "exp":
			{
				final boolean off = !p.getVariables().getBoolean("EXPOFF", false);
				p.getVariables().set("EXPOFF", off);
				p.getVariables().saveNow();
				p.enableExpGain();
				if (off) p.disableExpGain();
				return ok(off ? "Досвід зупинено: рівень не росте" : "Досвід знову набирається");
			}
			case "nextTarget":
			{
				final int next = (p.getAutoPlaySettings().getNextTargetMode() + 1) % 4;
				p.getAutoPlaySettings().setNextTargetMode(next);
				final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
				cfg.nextTargetMode = next;
				AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
				return ok("NextTargetMode: " + next);
			}
			default:
				break;
		}
		if (q.containsKey("mpPotionPct"))
		{
			final int pct = Math.max(0, Math.min(95, intOf(q.get("mpPotionPct"), AUTO_MP_DEFAULT)));
			p.getVariables().set(AUTO_MP_VAR, pct);
			p.getVariables().saveNow();
			return ok(pct > 0 ? "Автобанки MP: нижче " + pct + "%" : "Автобанки MP вимкнено");
		}
		if (q.containsKey("potionPct"))
		{
			final int pct = Math.max(0, Math.min(95, intOf(q.get("potionPct"), 50)));
			p.getAutoPlaySettings().setAutoPotionPercent(pct);
			final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
			cfg.autoPotionPercent = pct;
			AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
			return ok("AutoPotion threshold: " + pct + "%");
		}
		if (q.containsKey("skillId"))
		{
			final int sid = intOf(q.get("skillId"), -1);
			final Skill sk = p.getKnownSkill(sid);
			if (sk == null || !sk.isActive()) return err("active skill not known");
			final List<Integer> list = p.getAutoUseSettings().getAutoSkills();
			final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
			final List<Integer> varDisabled = new ArrayList<>(p.getVariables().getIntegerList("AUTO_USE_DISABLED_SKILLS"));
			if (list.contains(sid))
			{
				list.remove(Integer.valueOf(sid));
				cfg.enabledAutoSkills.remove(sid);
				cfg.disabledAutoSkills.add(sid);
				if (!varDisabled.contains(sid))
				{
					varDisabled.add(sid);
				}
				p.getVariables().setIntegerList("AUTO_USE_DISABLED_SKILLS", varDisabled);
				p.getVariables().setIntegerList(PlayerVariables.AUTO_USE_SKILLS, new ArrayList<>(list));
				p.getVariables().saveNow();
				AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
				return ok("Removed " + sk.getName() + " from AutoUse");
			}
			list.add(sid);
			cfg.enabledAutoSkills.add(sid);
			cfg.disabledAutoSkills.remove(sid);
			varDisabled.remove(Integer.valueOf(sid));
			p.getVariables().setIntegerList("AUTO_USE_DISABLED_SKILLS", varDisabled);
			p.getVariables().setIntegerList(PlayerVariables.AUTO_USE_SKILLS, new ArrayList<>(list));
			p.getVariables().saveNow();
			AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
			return ok("Added " + sk.getName() + " to AutoUse");
		}
		return err("nothing changed");
	}
	
	private String manageParty(Player p, Map<String, String> q)
	{
		final String act = q.getOrDefault("action", "");
		Party party = p.getParty();
		switch (act)
		{
			case "auto":
			{
				final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
				final String on = q.get("on");
				cfg.autoParty = (on == null) ? !cfg.autoParty : "1".equals(on);
				AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
				return ok(cfg.autoParty ? "Автозбір паті увімкнено" : "Автозбір паті вимкнено: паті збираєш сам");
			}
			case "own_first":
			{
				final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
				final String on = q.get("on");
				cfg.ownCharsFirst = (on == null) ? !cfg.ownCharsFirst : "1".equals(on);
				if (cfg.ownCharsFirst)
				{
					cfg.excludedOwnIds.clear();
					if (party != null)
					{
						for (Player m : party.getMembers())
						{
							if ((m != null) && (m != p) && AutoOfflineKeeper.isSameOwner(p, m))
							{
								cfg.savedPartyMembers.add(m.getObjectId());
							}
						}
					}
				}
				AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
				if (cfg.ownCharsFirst)
				{
					final int ownCount = AutoOfflineKeeper.assembleOwnParty(p, cfg);
					return ok("Свої персонажі в першу чергу: увімкнено" + (ownCount > 0 ? " (в паті своїх: " + ownCount + ")" : ""));
				}
				return ok("Свої персонажі в першу чергу: вимкнено");
			}
			case "loot":
			{
				final int lootId = intOf(q.get("loot"), -1);
				final PartyDistributionType type = PartyDistributionType.findById(lootId);
				if (type == null) return err("Невідомий режим розподілу дропу");
				if ((party != null) && !party.isLeader(p)) return err("Змінити розподіл дропу може лише лідер паті");
				final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
				cfg.partyLoot = type.getId();
				AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
				if (party != null)
				{
					AutoOfflineKeeper.applyPartyLoot(party, type);
				}
				return ok("Розподіл дропу: " + lootLabel(type));
			}
			case "size":
			{
				final int sz = Math.max(1, Math.min(9, intOf(q.get("size"), 7)));
				final AutoOfflineKeeper.CharFarmConfig cfg = AutoOfflineKeeper.getConfig(p.getObjectId());
				cfg.targetPartySize = sz;
				AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), cfg);
				syncGlobalMirror(p, cfg);
				return ok("Target party size set to " + sz);
			}
			case "pull":
			{
				final IVoicedCommandHandler h = VoicedCommandHandler.getInstance().getHandler("instance");
				if (h != null) h.onCommand("instance", p, "pull");
				return ok("pulled party into instance");
			}
			case "leave":
			case "rebuild":
			{
				if (party != null)
				{
					for (Player m : new ArrayList<>(party.getMembers()))
					{
						if ((m != null) && (m != p) && AiBotManager.getInstance().isBot(m))
						{
							if (AiBotManager.getInstance().isTempBot(m))
							{
								party.removePartyMember(m, PartyMessageType.NONE);
								AiBotManager.getInstance().dismissTemporaryBot(m);
							}
							else
							{
								if (m.getInstanceId() > 0)
								{
									m.setInstanceId(0);
									m.teleToLocation(TOWN, 0, 80);
									m.onTeleported();
								}
								party.removePartyMember(m, PartyMessageType.NONE);
							}
						}
					}
				}
				return ok(act.equals("rebuild") ? "party cleared (keeper will rebuild)" : "bots dismissed");
			}
			case "kick":
			{
				final String target = q.getOrDefault("target", "");
				if (party == null) return err("not in party");
				for (Player m : new ArrayList<>(party.getMembers()))
				{
					if ((m != null) && (m != p) && m.getName().equalsIgnoreCase(target))
					{
						if (AiBotManager.getInstance().isTempBot(m))
						{
							party.removePartyMember(m, PartyMessageType.EXPELLED);
							AiBotManager.getInstance().dismissTemporaryBot(m);
							return ok("Видалено тимчасового бота " + m.getName());
						}
						if (m.getInstanceId() > 0)
						{
							m.setInstanceId(0);
							m.teleToLocation(TOWN, 0, 80);
							m.onTeleported();
						}
						if (AutoOfflineKeeper.isSameOwner(p, m))
						{
							final AutoOfflineKeeper.CharFarmConfig leaderCfg = AutoOfflineKeeper.getConfig(p.getObjectId());
							leaderCfg.savedPartyMembers.remove(m.getObjectId());
							leaderCfg.excludedOwnIds.add(m.getObjectId());
							AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), leaderCfg);
						}
						party.removePartyMember(m, PartyMessageType.EXPELLED);
						return ok("kicked " + m.getName());
					}
				}
				return err("member not found: " + target);
			}
			case "invite":
			{
				final String name = q.getOrDefault("target", "").trim();
				if (name.isEmpty()) return err("Вкажи нік");
				final Player t = World.getPlayer(name);
				if ((t == null) || !t.isOnline()) return err("Персонажа " + name + " немає в грі");
				if (t == p) return err("Це ти сам");
				if ((party != null) && (t.getParty() == party)) return err(t.getName() + " вже в паті");
				if ((party != null) && !party.isLeader(p)) return err("Запрошувати може лише лідер паті");
				if ((party != null) && (party.getMemberCount() >= 9)) return err("Паті повна (9/9)");
				if (t.isInStoreMode()) return err(t.getName() + " сидить у лавці");
				if (t.isInOlympiadMode()) return err(t.getName() + " на олімпіаді");
				final long myOwner = ownerTgId(p);
				final boolean mine = ((myOwner != 0) && (ownerTgId(t) == myOwner)) || ((p.getAccountName() != null) && p.getAccountName().equalsIgnoreCase(t.getAccountName()));
				final boolean bot = AiBotManager.getInstance().isBot(t);
				if (AiBotManager.getInstance().isTempBot(t)) return err(t.getName() + " — тимчасовий бот іншої паті");
				if (mine || bot)
				{
					if (bot && t.isInParty() && !AiBotManager.getInstance().isBot(t.getParty().getLeader())) return err(t.getName() + " вже в паті іншого гравця");
					if (t.isInParty()) t.getParty().removePartyMember(t, PartyMessageType.LEFT);
					if (mine && (t.getInstanceId() > 0) && (t.getInstanceId() != p.getInstanceId()) && !AutoOfflineKeeper.isInRaidInstance(t))
					{
						final IVoicedCommandHandler ih = VoicedCommandHandler.getInstance().getHandler("instance");
						if (ih != null) ih.onCommand("instance", t, "close");
					}
					if (party == null)
					{
						party = new Party(p, AutoOfflineKeeper.resolveLootType(AutoOfflineKeeper.getConfig(p.getObjectId()).partyLoot));
						p.setParty(party);
					}
					t.joinParty(party);
					if (t.getParty() != party) return err("Не вдалося додати " + t.getName());
					PassiveBuffManager.getInstance().ensurePassiveBuffs(t);
					if (mine)
					{
						final AutoOfflineKeeper.CharFarmConfig leaderCfg = AutoOfflineKeeper.getConfig(p.getObjectId());
						leaderCfg.excludedOwnIds.remove(t.getObjectId());
						leaderCfg.savedPartyMembers.add(t.getObjectId());
						AutoOfflineKeeper.saveConfig(p.getObjectId(), ownerTgId(p), leaderCfg);
						AutoOfflineKeeper.saveConfig(t.getObjectId(), ownerTgId(t), AutoOfflineKeeper.getConfig(t.getObjectId()));
					}
					if (p.getInstanceId() > 0)
					{
						final IVoicedCommandHandler h = VoicedCommandHandler.getInstance().getHandler("instance");
						if (h != null) h.onCommand("instance", p, "pull");
					}
					else if ((t.getInstanceId() != p.getInstanceId()) || !t.isInsideRadius3D(p, 1500))
					{
						t.setInstanceId(p.getInstanceId());
						t.teleToLocation(p.getLocation(), 0, 60);
						t.onTeleported();
					}
					return ok(t.getName() + " у паті" + (mine ? " (твій персонаж)" : ""));
				}
				if ((t.getClient() == null) || t.getClient().isDetached()) return err(t.getName() + " фармить офлайн і не може прийняти запрошення");
				if (t.isInParty()) return err(t.getName() + " вже в іншій паті");
				if (t.isProcessingRequest()) return err(t.getName() + " зайнятий, спробуй пізніше");
				final PartyDistributionType type = (party != null) ? party.getDistributionType() : AutoOfflineKeeper.resolveLootType(AutoOfflineKeeper.getConfig(p.getObjectId()).partyLoot);
				if (party != null)
				{
					if (party.getPendingInvitation() && !party.isInvitationRequestExpired()) return err("Вже чекаємо відповіді на інше запрошення");
					p.onTransactionRequest(t);
					t.sendPacket(new AskJoinParty(p.getName(), type));
					party.setPendingInvitation(true);
				}
				else
				{
					t.sendPacket(new AskJoinParty(p.getName(), type));
					t.setActiveRequester(p);
					p.onTransactionRequest(t);
					p.setPartyDistributionType(type);
				}
				return ok("Запрошення надіслано " + t.getName() + " — чекаємо, поки прийме в грі");
			}
			case "recruit_healer":
			case "recruit_dps":
			{
				if ((party != null) && !party.isLeader(p)) return err("Запрошувати може лише лідер паті");
				if ((party != null) && (party.getMemberCount() >= 9)) return err("party is full (9/9)");
				final boolean wantHealer = act.equals("recruit_healer");
				final String specific = q.getOrDefault("target", "").trim();
				if (specific.isEmpty())
				{
					final PartyDistributionType lootType = AutoOfflineKeeper.resolveLootType(AutoOfflineKeeper.getConfig(p.getObjectId()).partyLoot);
					final Player tempBot = AiBotManager.getInstance().spawnTemporaryBot(p, wantHealer, lootType);
					if (tempBot == null) return err("Не вдалося згенерувати тимчасового бота");
					return ok("Згенеровано " + (wantHealer ? "біша " : "ДД ") + tempBot.getName() + " (" + tempBot.getPlayerClass().name() + ", Lv." + tempBot.getLevel() + ")");
				}
				final List<Player> cands = new ArrayList<>();
				for (Player bot : AiBotManager.getInstance().getBots())
				{
					if ((bot == null) || !bot.isOnline() || bot.isDead() || bot.isInStoreMode() || AiBotManager.getInstance().isTempBot(bot)) continue;
					if (!bot.getName().equalsIgnoreCase(specific)) continue;
					if ((party != null) && (bot.getParty() == party)) continue;
					if (bot.isInParty() && !AiBotManager.getInstance().isBot(bot.getParty().getLeader())) continue;
					cands.add(bot);
				}
				if (cands.isEmpty()) return err("no matching AI bot available");
				cands.sort(Comparator.comparingInt(b -> Math.abs(b.getLevel() - p.getLevel())));
				final Player bot = cands.get(0);
				if (bot.isInParty()) bot.getParty().removePartyMember(bot, PartyMessageType.NONE);
				if (party == null)
				{
					party = new Party(p, AutoOfflineKeeper.resolveLootType(AutoOfflineKeeper.getConfig(p.getObjectId()).partyLoot));
					p.setParty(party);
				}
				bot.joinParty(party);
				PassiveBuffManager.getInstance().ensurePassiveBuffs(bot);
				return ok("recruited " + bot.getName() + " (Lv." + bot.getLevel() + ")");
			}
			default:
				return err("unknown party action");
		}
	}
	
	private static String lootLabel(PartyDistributionType type)
	{
		switch (type)
		{
			case FINDERS_KEEPERS: return "Хто підняв";
			case RANDOM: return "Випадково";
			case RANDOM_INCLUDING_SPOIL: return "Випадково + Спойл";
			case BY_TURN: return "По черзі";
			case BY_TURN_INCLUDING_SPOIL: return "По черзі + Спойл";
			default: return type.name();
		}
	}
	
	private static String managePassiveBuffs(Player p, Map<String, String> q)
	{
		final PassiveBuffManager mgr = PassiveBuffManager.getInstance();
		final String act = q.getOrDefault("action", "");
		switch (act)
		{
			case "preset_fighter":
				mgr.applyPreset(p, false);
				p.getVariables().saveNow();
				return ok("Applied Fighter passive preset");
			case "preset_mage":
				mgr.applyPreset(p, true);
				p.getVariables().saveNow();
				return ok("Applied Mage passive preset");
			case "berserk":
				mgr.toggleBerserker(p);
				p.getVariables().saveNow();
				return ok("Toggled Berserker Spirit");
			case "refresh":
				mgr.ensurePassiveBuffs(p);
				return ok("Passive buffs refreshed");
			case "set":
			{
				final String grp = q.getOrDefault("group", "").toUpperCase(Locale.ROOT);
				final int sid = intOf(q.get("skillId"), -1);
				if (grp.isEmpty() || sid <= 0) return err("invalid group/skillId");
				mgr.selectExclusiveBuff(p, grp, sid);
				p.getVariables().saveNow();
				return ok("Selected " + mgr.getLabel(sid));
			}
			default:
				return err("unknown pbuff action");
		}
	}
	
	private static String equipToggle(Player p, int objId, boolean equip)
	{
		final Item item = p.getInventory().getItemByObjectId(objId);
		if ((item == null) || (item.getOwnerId() != p.getObjectId())) return err("item not found");
		if (!item.isEquipable()) return err("item is not equipable");
		if (item.isEquipped() == equip) return err(equip ? "already equipped" : "already unequipped");
		p.useEquippableItem(item, true);
		return ok((equip ? "equipped " : "unequipped ") + item.getItemName());
	}
	
	private static String useItem(Player p, int objId)
	{
		final Item item = p.getInventory().getItemByObjectId(objId);
		if ((item == null) || (item.getOwnerId() != p.getObjectId())) return err("item not found");
		if (!item.isEtcItem()) return err("only consumables can be used");
		final IItemHandler handler = ItemHandler.getInstance().getHandler(item.getEtcItem());
		if (handler == null) return err("item has no use handler");
		final boolean used = handler.onItemUse(p, item, false);
		return used ? ok("used " + item.getItemName()) : err("item could not be used now");
	}
	
	private String warehouseTransfer(Player p, int objId, int count, boolean deposit)
	{
		final Item src = deposit ? p.getInventory().getItemByObjectId(objId) : p.getWarehouse().getItemByObjectId(objId);
		if (src == null) return err("item not found");
		if (deposit && src.isEquipped()) return err("unequip item before depositing");
		final int qty = (count <= 0) ? src.getCount() : Math.min(count, src.getCount());
		if (!deposit)
		{
			suppressItemAlerts(p);
		}
		final Item res = deposit
			? p.getInventory().transferItem(ItemProcessType.TRANSFER, objId, qty, p.getWarehouse(), p, null)
			: p.getWarehouse().transferItem(ItemProcessType.TRANSFER, objId, qty, p.getInventory(), p, null);
		if (res == null) return err("transfer failed");
		p.sendItemList(false);
		return ok((deposit ? "deposited " : "withdrew ") + qty + "x " + src.getItemName());
	}
	
	private static String warehouseDepositMats(Player p)
	{
		int moved = 0;
		for (Item it : new ArrayList<>(p.getInventory().getItems()))
		{
			if (it.isEquipped() || it.isWeapon() || it.isArmor() || it.isQuestItem()) continue;
			if (KEEP_CONSUMABLE_IDS.contains(it.getId()) || EnchantItemData.getInstance().getEnchantScroll(it) != null) continue;
			if (p.getInventory().transferItem(ItemProcessType.TRANSFER, it.getObjectId(), it.getCount(), p.getWarehouse(), p, null) != null) moved++;
		}
		p.sendItemList(false);
		return ok("moved " + moved + " material stack(s) to warehouse");
	}
	
	/**
	 * Sells up to {@code qty} of {@code it} into players' private buy stores, best price first and only where they pay more than the NPC.
	 * @return {sold count, adena gained}
	 */
	private static long[] sellToBuyStores(Player p, Item it, int qty)
	{
		long sold = 0, gained = 0;
		if ((qty <= 0) || !it.isTradeable() || it.isEquipped() || (it.getEnchantLevel() > 0)) return new long[] { 0, 0 };
		final long npcEach = Math.max(1L, it.getReferencePrice() / 2);
		final int itemId = it.getId();
		for (int guard = 0; (guard < 20) && (sold < qty); guard++)
		{
			Player best = null;
			TradeItem bestTi = null;
			for (Player b : World.getPlayers())
			{
				if ((b == null) || (b == p) || !b.isOnline() || (b.getPrivateStoreType() != PrivateStoreType.BUY)) continue;
				final TradeList bl = b.getBuyList();
				if ((bl == null) || bl.isLocked()) continue;
				for (TradeItem ti : bl.getItems())
				{
					if ((ti.getItem().getId() != itemId) || (ti.getCount() <= 0) || (ti.getPrice() <= npcEach) || (b.getAdena() < ti.getPrice())) continue;
					if ((bestTi == null) || (ti.getPrice() > bestTi.getPrice()))
					{
						best = b;
						bestTi = ti;
					}
				}
			}
			if (bestTi == null) break;
			final Item cur = p.getInventory().getItemByObjectId(it.getObjectId());
			if (cur == null) break;
			final long canPay = best.getAdena() / bestTi.getPrice();
			final int n = (int) Math.min(Math.min(qty - sold, bestTi.getCount()), Math.min(canPay, cur.getCount()));
			if (n <= 0) break;
			final long adenaBefore = p.getAdena();
			final long countBefore = cur.getCount();
			if (!best.getBuyList().privateStoreSell(p, new RequestTrade[] { new RequestTrade(cur.getObjectId(), itemId, n, bestTi.getPrice()) })) break;
			final Item after = p.getInventory().getItemByObjectId(it.getObjectId());
			final long moved = countBefore - ((after == null) ? 0 : after.getCount());
			if (moved <= 0) break;
			sold += moved;
			gained += p.getAdena() - adenaBefore;
			if (best.getBuyList().getItems().isEmpty())
			{
				best.setPrivateStoreType(PrivateStoreType.NONE);
				best.standUp();
				best.broadcastUserInfo();
			}
		}
		return new long[] { sold, gained };
	}
	
	/** Sells one stack: buy stores first (when they pay more), the rest to the NPC. acc = {store qty, store adena, npc qty, npc adena}. */
	private static String sellStack(Player p, Item it, int count, long[] acc)
	{
		if ((it == null) || (it.getOwnerId() != p.getObjectId())) return "item not found";
		if (it.isEquipped() || it.getId() == ADENA_ID || it.getId() == GOLD_BAR_ID || it.isQuestItem()) return "cannot sell this item";
		final int qty = (count <= 0) ? it.getCount() : Math.min(count, it.getCount());
		final long[] st = sellToBuyStores(p, it, qty);
		acc[0] += st[0];
		acc[1] += st[1];
		final int rest = (int) (qty - st[0]);
		if (rest <= 0) return null;
		final Item cur = p.getInventory().getItemByObjectId(it.getObjectId());
		if (cur == null) return null;
		final long priceEach = Math.max(1L, cur.getReferencePrice() / 2);
		final long total = Math.min(Integer.MAX_VALUE, priceEach * Math.min(rest, cur.getCount()));
		if (p.getInventory().destroyItem(ItemProcessType.SELL, cur, Math.min(rest, cur.getCount()), p, null) == null) return "failed to sell item";
		p.addAdena(ItemProcessType.SELL, (int) total, p, true);
		acc[2] += rest;
		acc[3] += total;
		return null;
	}
	
	private static String sellSummary(long[] acc)
	{
		final StringBuilder m = new StringBuilder();
		if (acc[0] > 0) m.append("гравцям ").append(acc[0]).append(" шт. за ").append(acc[1]).append(" Adena");
		if (acc[2] > 0)
		{
			if (m.length() > 0) m.append(", ");
			m.append("NPC ").append(acc[2]).append(" шт. за ").append(acc[3]).append(" Adena");
		}
		return m.toString();
	}
	
	private static String sellItem(Player p, int objId, int count)
	{
		final Item it = p.getInventory().getItemByObjectId(objId);
		final String name = it != null ? it.getItemName() : "";
		final long[] acc = new long[4];
		final String e = sellStack(p, it, count, acc);
		if (e != null) return err(e);
		p.sendItemList(false);
		return ok("Продано " + name + ": " + sellSummary(acc));
	}
	
	private static String sellMany(Player p, String objIds)
	{
		final long[] acc = new long[4];
		int stacks = 0, skipped = 0;
		for (String part : objIds.split(","))
		{
			final int objId = intOf(part.trim(), -1);
			if (objId <= 0) continue;
			final Item it = p.getInventory().getItemByObjectId(objId);
			if (sellStack(p, it, 0, acc) == null) stacks++;
			else skipped++;
			if (stacks + skipped >= 200) break;
		}
		if (stacks == 0) return err("Нічого не продано" + (skipped > 0 ? " (одягнене / квестове не продається)" : ""));
		p.sendItemList(false);
		return ok("Продано " + stacks + " поз.: " + sellSummary(acc) + (skipped > 0 ? ". Пропущено " + skipped : ""));
	}
	
	private static String sellTrash(Player p)
	{
		int soldStacks = 0;
		long gained = 0, storeQty = 0, storeAdena = 0;
		for (Item it : new ArrayList<>(p.getInventory().getItems()))
		{
			if (it.isEquipped() || it.isQuestItem() || it.getEnchantLevel() > 0) continue;
			if (it.getId() == FESTIVAL_ADENA_ID || it.getId() == ANCIENT_ADENA_ID) continue;
			if (KEEP_CONSUMABLE_IDS.contains(it.getId()) || EnchantItemData.getInstance().getEnchantScroll(it) != null) continue;
			final boolean isRecipe = "recipe".equals(itemCategory(it));
			if ((it.isWeapon() || it.isArmor()) && it.getTemplate().getCrystalType().ordinal() > CrystalType.D.ordinal()) continue;
			if (!isRecipe && !it.isWeapon() && !it.isArmor() && it.getReferencePrice() >= 50000) continue;
			final long[] st = sellToBuyStores(p, it, it.getCount());
			storeQty += st[0];
			storeAdena += st[1];
			final Item rest = p.getInventory().getItemByObjectId(it.getObjectId());
			if (rest == null)
			{
				if (st[0] > 0) soldStacks++;
				continue;
			}
			final long total = Math.max(1L, (long) (rest.getReferencePrice() / 2) * rest.getCount());
			if (gained + total > Integer.MAX_VALUE) break;
			if (p.getInventory().destroyItem(ItemProcessType.SELL, rest, rest.getCount(), p, null) != null)
			{
				soldStacks++;
				gained += total;
			}
		}
		if (gained > 0)
		{
			p.addAdena(ItemProcessType.SELL, (int) gained, p, true);
		}
		if ((gained > 0) || (storeQty > 0)) p.sendItemList(false);
		return ok("Продано " + soldStacks + " поз. треша за " + (gained + storeAdena) + " Adena" + (storeQty > 0 ? " (з них гравцям " + storeQty + " шт. за " + storeAdena + ")" : ""));
	}
	
	private static String bankAction(Player p, String action)
	{
		if (!"deposit".equals(action) && !"withdraw".equals(action)) return err("use deposit or withdraw");
		final IVoicedCommandHandler h = VoicedCommandHandler.getInstance().getHandler(action);
		if (h == null) return err("Banking handler unavailable");
		h.onCommand(action, p, "");
		return ok("bank " + action + " done (Adena: " + p.getAdena() + ", GB: " + p.getInventory().getInventoryItemCount(GOLD_BAR_ID, -1) + ")");
	}
	
	private String shopBuy(Player p, int itemId, int count, boolean equipNow)
	{
		int unitPrice = -1;
		for (ShopEntry se : SHOP_CATALOG)
		{
			if (se.itemId == itemId)
			{
				unitPrice = se.unitPrice;
				break;
			}
		}
		final ItemTemplate tpl = ItemData.getInstance().getTemplate(itemId);
		if (unitPrice < 0)
		{
			if ((tpl == null) || !tpl.isTradeable() || tpl.isHeroItem() || (tpl.getDuration() > 0) || (tpl.getReferencePrice() <= 0) || (!tpl.isWeapon() && !tpl.isArmor()))
			{
				return err("item not in shop");
			}
			unitPrice = Math.max(100, tpl.getReferencePrice());
		}
		final int qty = (tpl != null && (tpl.isWeapon() || tpl.isArmor())) ? 1 : Math.max(1, Math.min(10000, count));
		final long totalCost = (long) unitPrice * qty;
		if (totalCost > Integer.MAX_VALUE || p.getAdena() < totalCost) return err("Недостатньо Adena (потрібно " + totalCost + ")");
		if (!p.reduceAdena(ItemProcessType.BUY, (int) totalCost, p, true)) return err("payment failed");
		suppressItemAlerts(p);
		final Item added = p.getInventory().addItem(ItemProcessType.BUY, itemId, qty, p, true);
		String extra = "";
		if (equipNow && (added != null) && added.isEquipable())
		{
			p.useEquippableItem(added, true);
			extra = " і одягнено!";
		}
		p.sendItemList(false);
		return ok("Куплено " + qty + "x " + (added != null ? added.getItemName() : ("#" + itemId)) + " за " + totalCost + " Adena" + extra);
	}
	
	/* ---------- Special Ability (SA) insertion: same recipes as the Blacksmith / Blacksmith of Mammon ---------- */
	private static final class SaRecipe
	{
		final int baseId, crystalId, gemId, gemCount, productId;
		final long adena;
		
		SaRecipe(int baseId, int crystalId, int gemId, int gemCount, long adena, int productId)
		{
			this.baseId = baseId;
			this.crystalId = crystalId;
			this.gemId = gemId;
			this.gemCount = gemCount;
			this.adena = adena;
			this.productId = productId;
		}
	}
	
	/** 1005 = C/B weapons (Blacksmith), 311262510 = A, 311262501 = S (Blacksmith of Mammon). */
	private static final String[] SA_MULTISELLS = { "data/multisell/1005.xml", "data/multisell/311262510.xml", "data/multisell/311262501.xml" };
	private static volatile Map<Integer, List<SaRecipe>> SA_RECIPES;
	
	private static Map<Integer, List<SaRecipe>> saRecipes()
	{
		Map<Integer, List<SaRecipe>> m = SA_RECIPES;
		if (m != null) return m;
		m = new HashMap<>();
		final java.util.regex.Pattern itemRx = java.util.regex.Pattern.compile("<item>(.*?)</item>", java.util.regex.Pattern.DOTALL);
		final java.util.regex.Pattern ingRx = java.util.regex.Pattern.compile("<(ingredient|production)\\s+(?:count=\"(\\d+)\"\\s+id=\"(\\d+)\"|id=\"(\\d+)\"\\s+count=\"(\\d+)\")\\s*/>");
		for (String file : SA_MULTISELLS)
		{
			try
			{
				final String xml = new String(Files.readAllBytes(Paths.get(file)), StandardCharsets.UTF_8);
				final java.util.regex.Matcher im = itemRx.matcher(xml);
				while (im.find())
				{
					int base = -1, crystal = -1, gem = -1, gemCnt = 0, product = -1;
					long adena = 0;
					final java.util.regex.Matcher gm = ingRx.matcher(im.group(1));
					while (gm.find())
					{
						final int id = Integer.parseInt(gm.group(3) != null ? gm.group(3) : gm.group(4));
						final long cnt = Long.parseLong(gm.group(2) != null ? gm.group(2) : gm.group(5));
						if ("production".equals(gm.group(1))) product = id;
						else if (id == ADENA_ID) adena = cnt;
						else if ((id >= 2130) && (id <= 2134)) { gem = id; gemCnt = (int) cnt; }
						else if (base < 0) base = id;
						else crystal = id;
					}
					if ((base > 0) && (crystal > 0) && (product > 0)) m.computeIfAbsent(base, k -> new ArrayList<>()).add(new SaRecipe(base, crystal, gem, gemCnt, adena, product));
				}
			}
			catch (Exception e)
			{
				LOGGER.warning("SA recipes: cannot read " + file + ": " + e);
			}
		}
		SA_RECIPES = m;
		return m;
	}
	
	/** SA weapon id -> its plain (no SA) weapon id, so an SA can be swapped for another one. */
	private static volatile Map<Integer, Integer> SA_BASE;
	
	private static int saBaseOf(int itemId)
	{
		Map<Integer, Integer> m = SA_BASE;
		if (m == null)
		{
			m = new HashMap<>();
			for (List<SaRecipe> rs : saRecipes().values())
			{
				for (SaRecipe r : rs) m.put(r.productId, r.baseId);
			}
			SA_BASE = m;
		}
		return m.getOrDefault(itemId, itemId);
	}
	
	/** Festival Adena price of inserting / replacing an SA: C 100, B 200, A 300, S 400. */
	private static int saFaCost(CrystalType g)
	{
		if (g == null) return 0;
		switch (g)
		{
			case C:
				return 100;
			case B:
				return 200;
			case A:
				return 300;
			case S:
				return 400;
			default:
				return 0;
		}
	}
	
	private static String saSuffix(String productName)
	{
		final int i = productName.lastIndexOf(" - ");
		return i >= 0 ? productName.substring(i + 3) : productName;
	}
	
	private static String saInfo(Player p)
	{
		final Map<Integer, List<SaRecipe>> all = saRecipes();
		final StringBuilder sb = new StringBuilder(4096);
		final long fa = p.getInventory().getInventoryItemCount(FESTIVAL_ADENA_ID, -1);
		sb.append("{\"ok\":true,\"adena\":").append(p.getAdena()).append(",\"fa\":").append(fa).append(",\"weapons\":[");
		boolean fw = true;
		for (Item it : p.getInventory().getItems())
		{
			if (!it.isWeapon()) continue;
			final int baseId = saBaseOf(it.getId());
			final boolean hasSa = baseId != it.getId();
			final List<SaRecipe> rs = all.get(baseId);
			if ((rs == null) || rs.isEmpty()) continue;
			final int faCost = saFaCost(it.getTemplate().getCrystalType());
			if (!fw) sb.append(',');
			fw = false;
			sb.append("{\"objId\":").append(it.getObjectId())
				.append(",\"itemId\":").append(it.getId())
				.append(",\"name\":").append(str(it.getItemName()))
				.append(",\"icon\":").append(str(cleanIcon(it.getTemplate().getIcon())))
				.append(",\"grade\":").append(str(gradeLabel(it.getTemplate().getCrystalType())))
				.append(",\"enchant\":").append(it.getEnchantLevel())
				.append(",\"equipped\":").append(it.isEquipped())
				.append(",\"augmented\":").append(it.isAugmented())
				.append(",\"curSa\":").append(str(hasSa ? saSuffix(it.getItemName()) : ""))
				.append(",\"faCost\":").append(faCost)
				.append(",\"options\":[");
			boolean fo = true;
			for (SaRecipe r : rs)
			{
				if (r.productId == it.getId()) continue; // the SA it already has
				final ItemTemplate prod = ItemData.getInstance().getTemplate(r.productId);
				final ItemTemplate cry = ItemData.getInstance().getTemplate(r.crystalId);
				final ItemTemplate gem = r.gemId > 0 ? ItemData.getInstance().getTemplate(r.gemId) : null;
				if ((prod == null) || (cry == null)) continue;
				final int haveCry = p.getInventory().getInventoryItemCount(r.crystalId, -1);
				final int haveGem = r.gemId > 0 ? p.getInventory().getInventoryItemCount(r.gemId, -1) : 0;
				final boolean can = !hasSa && (haveCry >= 1) && (haveGem >= r.gemCount) && (p.getAdena() >= r.adena) && !it.isAugmented();
				final boolean canFa = (faCost > 0) && (fa >= faCost) && !it.isAugmented();
				if (!fo) sb.append(',');
				fo = false;
				sb.append("{\"productId\":").append(r.productId)
					.append(",\"name\":").append(str(prod.getName()))
					.append(",\"sa\":").append(str(saSuffix(prod.getName())))
					.append(",\"icon\":").append(str(cleanIcon(prod.getIcon())))
					.append(",\"crystalId\":").append(r.crystalId)
					.append(",\"crystal\":").append(str(cry.getName()))
					.append(",\"crystalIcon\":").append(str(cleanIcon(cry.getIcon())))
					.append(",\"haveCrystal\":").append(haveCry)
					.append(",\"gem\":").append(str(gem != null ? gem.getName() : ""))
					.append(",\"gemIcon\":").append(str(gem != null ? cleanIcon(gem.getIcon()) : ""))
					.append(",\"gemCount\":").append(r.gemCount)
					.append(",\"haveGem\":").append(haveGem)
					.append(",\"adena\":").append(r.adena)
					.append(",\"can\":").append(can)
					.append(",\"canFa\":").append(canFa).append('}');
			}
			sb.append("]}");
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private String saInsert(Player p, int objId, int productId, boolean payFa)
	{
		final Item item = p.getInventory().getItemByObjectId(objId);
		if ((item == null) || (item.getOwnerId() != p.getObjectId()) || !item.isWeapon()) return err("Зброю не знайдено");
		if (item.isAugmented()) return err("Зброя з аугментацією — спершу зніми аугмент");
		if (productId == item.getId()) return err("Цей СА вже вставлено");
		final boolean hasSa = saBaseOf(item.getId()) != item.getId();
		if (hasSa && !payFa) return err("Замінити СА можна лише за Festival Adena");
		SaRecipe r = null;
		for (SaRecipe x : saRecipes().getOrDefault(saBaseOf(item.getId()), List.of()))
		{
			if (x.productId == productId)
			{
				r = x;
				break;
			}
		}
		if (r == null) return err("Цей СА не підходить до цієї зброї");
		final int faCost = saFaCost(item.getTemplate().getCrystalType());
		if (payFa)
		{
			if (faCost <= 0) return err("Для цього грейду СА за FA недоступне");
			if (p.getInventory().getInventoryItemCount(FESTIVAL_ADENA_ID, -1) < faCost) return err("Недостатньо Festival Adena (потрібно " + faCost + ")");
		}
		else
		{
			if (p.getInventory().getInventoryItemCount(r.crystalId, -1) < 1) return err("Немає потрібного Soul Crystal");
			if ((r.gemId > 0) && (p.getInventory().getInventoryItemCount(r.gemId, -1) < r.gemCount)) return err("Недостатньо Gemstone (потрібно " + r.gemCount + ")");
			if ((r.adena > Integer.MAX_VALUE) || (p.getAdena() < r.adena)) return err("Недостатньо Adena (потрібно " + r.adena + ")");
		}
		final boolean wasEquipped = item.isEquipped();
		final int enchant = item.getEnchantLevel();
		final String oldName = item.getItemName();
		if (wasEquipped) p.getInventory().unEquipItemInSlot(item.getLocationSlot());
		if (payFa)
		{
			if (!p.destroyItemByItemId(ItemProcessType.FEE, FESTIVAL_ADENA_ID, faCost, p, true)) return err("Не вдалося списати Festival Adena");
		}
		else
		{
			if ((r.adena > 0) && !p.reduceAdena(ItemProcessType.FEE, (int) r.adena, p, true)) return err("Помилка списання Adena");
			if (!p.destroyItemByItemId(ItemProcessType.FEE, r.crystalId, 1, p, true)) return err("Не вдалося забрати Soul Crystal");
			if ((r.gemId > 0) && !p.destroyItemByItemId(ItemProcessType.FEE, r.gemId, r.gemCount, p, true)) return err("Не вдалося забрати Gemstone");
		}
		if (p.getInventory().destroyItem(ItemProcessType.FEE, item, 1, p, null) == null) return err("Не вдалося забрати зброю");
		suppressItemAlerts(p);
		final Item created = p.getInventory().addItem(ItemProcessType.BUY, r.productId, 1, p, true);
		if (created == null) return err("Помилка створення зброї з СА");
		if (enchant > 0)
		{
			created.setEnchantLevel(enchant);
			created.updateDatabase();
		}
		if (wasEquipped && created.isEquipable()) p.useEquippableItem(created, true);
		p.sendItemList(false);
		p.broadcastUserInfo();
		return "{\"ok\":true,\"message\":" + str((hasSa ? "СА замінено: " : "СА вставлено: ") + created.getItemName() + (enchant > 0 ? " +" + enchant : ""))
			+ ",\"newObjId\":" + created.getObjectId()
			+ ",\"oldName\":" + str(oldName)
			+ ",\"newName\":" + str(created.getItemName())
			+ ",\"sa\":" + str(saSuffix(created.getItemName()))
			+ ",\"icon\":" + str(cleanIcon(created.getTemplate().getIcon()))
			+ ",\"enchant\":" + enchant + "}";
	}
	
	/* ---------- Tattoos (henna) for Festival Adena: +1-1 100, +2-2 200, +3-3 300, +4-4 400, custom +5 without penalty (dyeId > 1000) 1000 ---------- */
	private static int[] hennaStats(Henna h)
	{
		return new int[] { h.getStatSTR(), h.getStatCON(), h.getStatDEX(), h.getStatINT(), h.getStatMEN(), h.getStatWIT() };
	}
	
	private static final String[] HENNA_STAT_NAMES = { "STR", "CON", "DEX", "INT", "MEN", "WIT" };
	
	/** Tier of a balanced dye (+N/-N) or of a custom +5, or 0 for the classic unbalanced ones (+1-3 etc.) which are not sold here. */
	private static int hennaTier(Henna h)
	{
		int pos = 0, neg = 0;
		for (int v : hennaStats(h))
		{
			if (v > 0) pos = v;
			else if (v < 0) neg = -v;
		}
		if ((pos >= 5) && (neg == 0)) return 5; // custom +5 tattoo without a penalty
		return ((pos > 0) && (pos == neg)) ? pos : 0;
	}
	
	private static int hennaFaCost(int tier)
	{
		return tier >= 5 ? 1000 : tier * 100;
	}
	
	private static String hennaLabel(Henna h)
	{
		final StringBuilder sb = new StringBuilder();
		final int[] st = hennaStats(h);
		for (int i = 0; i < st.length; i++)
		{
			if (st[i] > 0) sb.insert(0, HENNA_STAT_NAMES[i] + "+" + st[i] + " ");
			else if (st[i] < 0) sb.append(HENNA_STAT_NAMES[i]).append(st[i]);
		}
		return sb.toString().trim();
	}
	
	private static void hennaJson(StringBuilder sb, Henna h)
	{
		final ItemTemplate dye = ItemData.getInstance().getTemplate(h.getDyeItemId());
		sb.append("{\"dyeId\":").append(h.getDyeId())
			.append(",\"label\":").append(str(hennaLabel(h)))
			.append(",\"tier\":").append(hennaTier(h))
			.append(",\"icon\":").append(str(dye != null ? cleanIcon(dye.getIcon()) : ""));
	}
	
	private static String tattooInfo(Player p)
	{
		final long fa = p.getInventory().getInventoryItemCount(FESTIVAL_ADENA_ID, -1);
		final StringBuilder sb = new StringBuilder(4096);
		sb.append("{\"ok\":true,\"fa\":").append(fa)
			.append(",\"free\":").append(p.getHennaEmptySlots())
			.append(",\"stats\":{\"STR\":").append(p.getHennaStatSTR()).append(",\"CON\":").append(p.getHennaStatCON())
			.append(",\"DEX\":").append(p.getHennaStatDEX()).append(",\"INT\":").append(p.getHennaStatINT())
			.append(",\"MEN\":").append(p.getHennaStatMEN()).append(",\"WIT\":").append(p.getHennaStatWIT()).append('}')
			.append(",\"slots\":[");
		for (int i = 1; i <= 3; i++)
		{
			if (i > 1) sb.append(',');
			final Henna h = p.getHenna(i);
			if (h == null) sb.append("null");
			else
			{
				hennaJson(sb, h);
				sb.append(",\"slot\":").append(i).append('}');
			}
		}
		sb.append("],\"options\":[");
		boolean first = true;
		for (Henna h : HennaData.getInstance().getHennaList(p.getPlayerClass()))
		{
			final int tier = hennaTier(h);
			if (tier <= 0) continue;
			final int cost = hennaFaCost(tier);
			if (!first) sb.append(',');
			first = false;
			hennaJson(sb, h);
			sb.append(",\"cost\":").append(cost)
				.append(",\"can\":").append((fa >= cost) && (p.getHennaEmptySlots() > 0)).append('}');
		}
		sb.append("]}");
		return sb.toString();
	}
	
	private String tattooAdd(Player p, int dyeId)
	{
		final Henna h = HennaData.getInstance().getHenna(dyeId);
		if ((h == null) || !h.isAllowedClass(p.getPlayerClass())) return err("Це тату недоступне для твого класу");
		final int tier = hennaTier(h);
		if (tier <= 0) return err("Це тату не продається за FA");
		if (p.getHennaEmptySlots() <= 0) return err("Усі 3 слоти тату зайняті — спершу зніми одне");
		final int cost = hennaFaCost(tier);
		if (p.getInventory().getInventoryItemCount(FESTIVAL_ADENA_ID, -1) < cost) return err("Недостатньо Festival Adena (потрібно " + cost + ")");
		if (!p.destroyItemByItemId(ItemProcessType.FEE, FESTIVAL_ADENA_ID, cost, p, true)) return err("Не вдалося списати Festival Adena");
		if (!p.addHenna(h))
		{
			p.getInventory().addItem(ItemProcessType.REFUND, FESTIVAL_ADENA_ID, cost, p, null);
			return err("Не вдалося нанести тату");
		}
		p.broadcastUserInfo();
		return ok("Тату нанесено: " + hennaLabel(h) + " за " + cost + " FA");
	}
	
	/** Removing is free here: the dyes the game hands back and the Adena fee it takes are both undone. */
	private String tattooRemove(Player p, int slot)
	{
		final Henna h = p.getHenna(slot);
		if (h == null) return err("У цьому слоті немає тату");
		final long adenaBefore = p.getAdena();
		final long dyesBefore = p.getInventory().getInventoryItemCount(h.getDyeItemId(), -1);
		if (!p.removeHenna(slot)) return err("Не вдалося зняти тату");
		final long dyesGot = p.getInventory().getInventoryItemCount(h.getDyeItemId(), -1) - dyesBefore;
		if (dyesGot > 0) p.destroyItemByItemId(ItemProcessType.FEE, h.getDyeItemId(), (int) dyesGot, p, false);
		final long fee = adenaBefore - p.getAdena();
		if (fee > 0) p.addAdena(ItemProcessType.REFUND, (int) fee, p, false);
		p.sendItemList(false);
		p.broadcastUserInfo();
		return ok("Тату знято: " + hennaLabel(h));
	}
	
	/* ---------- Auto-restock of consumables (shots, HP / MP potions) bought from the Telegram shop prices ---------- */
	private static final String RS_ON_VAR = "TG_RS_ON";
	private static final String RS_KEEP_VAR = "TG_RS_KEEP";
	private static final long RS_KEEP_DEFAULT = 100000L;
	private static final int RS_HP_ID = 1539; // Greater Healing Potion
	private static final int SPIRIT_ORE_ID = 3031;
	private static final String[] RS_KEYS = { "shot", "hp", "mp", "ore" };
	private static final int[][] RS_DEFAULTS = { { 1000, 5000 }, { 50, 300 }, { 50, 300 }, { 50, 300 } };
	private static final int[] RS_MAX = { 100000, 5000, 5000, 20000 };
	
	private static final class RestockStat
	{
		volatile long lastTs;
		volatile String last = "";
		volatile boolean lastFail;
		final AtomicLong spent = new AtomicLong();
	}
	
	private static final Map<Integer, RestockStat> RS_STATS = new ConcurrentHashMap<>();
	
	private static RestockStat rsStat(Player p)
	{
		return RS_STATS.computeIfAbsent(p.getObjectId(), k -> new RestockStat());
	}
	
	/** Item id restocked for slot {@code i}: the shot matching the equipped weapon, or a fixed potion; -1 when nothing applies. */
	private static int rsItemId(Player p, int i)
	{
		if (i == 0)
		{
			final Item wpn = p.getActiveWeaponInstance();
			if (wpn == null) return -1;
			final CrystalType g = wpn.getTemplate().getCrystalType();
			return p.isMageClass() ? spiritShotFor(g) : soulShotFor(g);
		}
		if (i == 3) return SPIRIT_ORE_ID;
		return i == 1 ? RS_HP_ID : MANA_POTION_ID;
	}
	
	/** @return {@code true} when the character knows a skill that burns Spirit Ore (Major Heal, chants, prophecies...). */
	private static boolean usesSpiritOre(Player p)
	{
		for (Skill s : p.getAllSkills())
		{
			if ((s != null) && (s.getItemConsumeId() == SPIRIT_ORE_ID)) return true;
		}
		return false;
	}
	
	private static int[] rsLimits(Player p, int i)
	{
		final String v = p.getVariables().getString("TG_RS_" + RS_KEYS[i].toUpperCase(), "");
		final String[] parts = v.split(",");
		if (parts.length == 2)
		{
			final int min = intOf(parts[0], RS_DEFAULTS[i][0]);
			final int to = intOf(parts[1], RS_DEFAULTS[i][1]);
			return new int[] { Math.max(0, min), Math.max(0, to) };
		}
		// Spirit Ore is only bought by default for characters whose skills consume it.
		if ((i == 3) && !usesSpiritOre(p)) return new int[] { 0, 0 };
		return RS_DEFAULTS[i].clone();
	}
	
	private static int shopUnitPrice(int itemId)
	{
		for (ShopEntry se : SHOP_CATALOG)
		{
			if (se.itemId == itemId) return se.unitPrice;
		}
		return -1;
	}
	
	private static String restockJson(Player p)
	{
		final RestockStat st = rsStat(p);
		final StringBuilder sb = new StringBuilder(512);
		sb.append("{\"on\":").append(p.getVariables().getBoolean(RS_ON_VAR, false));
		sb.append(",\"keep\":").append(p.getVariables().getLong(RS_KEEP_VAR, RS_KEEP_DEFAULT));
		sb.append(",\"adena\":").append(p.getAdena());
		sb.append(",\"spent\":").append(st.spent.get());
		sb.append(",\"last\":").append(str(st.last));
		sb.append(",\"lastFail\":").append(st.lastFail);
		sb.append(",\"lastAgo\":").append(st.lastTs > 0 ? (System.currentTimeMillis() - st.lastTs) / 1000 : -1);
		sb.append(",\"items\":[");
		for (int i = 0; i < RS_KEYS.length; i++)
		{
			if (i > 0) sb.append(',');
			final int id = rsItemId(p, i);
			final int[] lim = rsLimits(p, i);
			final ItemTemplate tpl = id > 0 ? ItemData.getInstance().getTemplate(id) : null;
			sb.append("{\"k\":").append(str(RS_KEYS[i]));
			sb.append(",\"id\":").append(id);
			sb.append(",\"name\":").append(str(tpl != null ? tpl.getName() : ""));
			sb.append(",\"icon\":").append(str(tpl != null ? cleanIcon(tpl.getIcon()) : ""));
			sb.append(",\"have\":").append(id > 0 ? p.getInventory().getInventoryItemCount(id, -1) : 0);
			sb.append(",\"min\":").append(lim[0]);
			sb.append(",\"to\":").append(lim[1]);
			sb.append(",\"max\":").append(RS_MAX[i]);
			sb.append(",\"price\":").append(id > 0 ? Math.max(0, shopUnitPrice(id)) : 0);
			sb.append('}');
		}
		sb.append("]}");
		return sb.toString();
	}
	
	/**
	 * Tops every enabled slot up to its target when the stock fell below its threshold, never spending below the Adena reserve.
	 * @return a short Ukrainian summary of what was bought or why nothing could be (empty when nothing was needed)
	 */
	private String restockNow(Player p, boolean force)
	{
		final long keep = p.getVariables().getLong(RS_KEEP_VAR, RS_KEEP_DEFAULT);
		final RestockStat st = rsStat(p);
		final List<String> bought = new ArrayList<>();
		final List<String> missing = new ArrayList<>();
		long spentNow = 0;
		for (int i = 0; i < RS_KEYS.length; i++)
		{
			final int id = rsItemId(p, i);
			final int[] lim = rsLimits(p, i);
			if ((id <= 0) || (lim[0] <= 0) || (lim[1] <= 0)) continue;
			final long have = p.getInventory().getInventoryItemCount(id, -1);
			if (force ? (have >= lim[1]) : (have >= lim[0])) continue;
			final int price = shopUnitPrice(id);
			if (price <= 0) continue;
			final ItemTemplate tpl = ItemData.getInstance().getTemplate(id);
			final String name = tpl != null ? tpl.getName() : ("#" + id);
			final long want = lim[1] - have;
			final long budget = p.getAdena() - keep;
			final long qty = Math.min(want, Math.max(0, budget) / price);
			if (qty <= 0)
			{
				missing.add(name);
				continue;
			}
			final long cost = qty * price;
			if ((cost > Integer.MAX_VALUE) || !p.reduceAdena(ItemProcessType.BUY, (int) cost, p, false))
			{
				missing.add(name);
				continue;
			}
			suppressItemAlerts(p);
			p.getInventory().addItem(ItemProcessType.BUY, id, (int) qty, p, null);
			spentNow += cost;
			bought.add(qty + "× " + name + (qty < want ? " (не вистачило на всі)" : ""));
			if ((i == 0) && !p.getAutoSoulShot().contains(id))
			{
				p.addAutoSoulShot(id);
				p.rechargeShots(!p.isMageClass(), p.isMageClass());
			}
		}
		if (bought.isEmpty() && missing.isEmpty()) return "";
		if (!bought.isEmpty())
		{
			p.sendItemList(false);
			st.spent.addAndGet(spentNow);
		}
		final StringBuilder msg = new StringBuilder();
		if (!bought.isEmpty()) msg.append("Докуплено: ").append(String.join(", ", bought)).append(" за ").append(spentNow).append(" Adena");
		if (!missing.isEmpty())
		{
			if (msg.length() > 0) msg.append(". ");
			msg.append("Не вистачає Adena (резерв ").append(keep).append("): ").append(String.join(", ", missing));
		}
		st.last = msg.toString();
		st.lastFail = bought.isEmpty();
		st.lastTs = System.currentTimeMillis();
		if (!missing.isEmpty())
		{
			final SessionTracker tr = tracker(p);
			if (tr.canAlert("restock_fail", System.currentTimeMillis(), 1800000L))
			{
				pushEvent(ownerTgId(p), "restock_fail", p.getName(), "\"items\":" + str(String.join(", ", missing)) + ",\"adena\":" + p.getAdena() + ",\"keep\":" + keep);
			}
		}
		return st.last;
	}
	
	private void restockTick()
	{
		try
		{
			for (Player p : World.getPlayers())
			{
				if ((p == null) || !isTracked(p)) continue;
				ensureExpOff(p);
				if (!p.getVariables().getBoolean(RS_ON_VAR, false) || p.isInOlympiadMode()) continue;
				restockNow(p, false);
			}
		}
		catch (Exception e)
		{
			LOGGER.warning("restockTick: " + e);
		}
	}
	
	/** Offline-kept characters skip EnterWorld, so re-apply the persisted "EXPOFF" exp lock (idempotent). */
	private static void ensureExpOff(Player p)
	{
		if (!p.getVariables().getBoolean("EXPOFF", false)) return;
		for (org.l2jmobius.gameserver.mechanics.events.listeners.AbstractEventListener l : p.getListeners(EventType.ON_PLAYABLE_EXP_CHANGED))
		{
			if (l.getOwner() == p) return;
		}
		p.disableExpGain();
	}
	
	private String controlRestock(Player p, Map<String, String> q)
	{
		if (q.containsKey("on"))
		{
			final boolean on = "1".equals(q.get("on")) || "true".equals(q.get("on"));
			p.getVariables().set(RS_ON_VAR, on);
			p.getVariables().saveNow();
			if (on)
			{
				final String r = restockNow(p, false);
				return ok("Автодокуп увімкнено" + (r.isEmpty() ? "" : ". " + r));
			}
			return ok("Автодокуп вимкнено");
		}
		if (q.containsKey("keep"))
		{
			final long keep = Math.max(0L, Math.min(2000000000L, longOf(q.get("keep"), RS_KEEP_DEFAULT)));
			p.getVariables().set(RS_KEEP_VAR, keep);
			p.getVariables().saveNow();
			return ok("Резерв Adena: " + keep);
		}
		if (q.containsKey("slot"))
		{
			int i = -1;
			for (int k = 0; k < RS_KEYS.length; k++)
			{
				if (RS_KEYS[k].equals(q.get("slot"))) i = k;
			}
			if (i < 0) return err("unknown slot");
			final int[] cur = rsLimits(p, i);
			int min = Math.max(0, Math.min(RS_MAX[i], intOf(q.get("min"), cur[0])));
			int to = Math.max(0, Math.min(RS_MAX[i], intOf(q.get("to"), cur[1])));
			if ((min > 0) && (to <= min)) to = Math.min(RS_MAX[i], min * 2);
			p.getVariables().set("TG_RS_" + RS_KEYS[i].toUpperCase(), min + "," + to);
			p.getVariables().saveNow();
			return ok(min > 0 ? ("Купувати, коли менше " + min + ", до " + to) : "Цей розхідник не докуповується");
		}
		if (q.containsKey("now"))
		{
			final String r = restockNow(p, true);
			return r.isEmpty() ? ok("Усього вистачає") : (rsStat(p).lastFail ? err(r) : ok(r));
		}
		return "{\"ok\":true,\"restock\":" + restockJson(p) + "}";
	}
	
	/** Drinks a Mana Potion for Telegram-managed characters whose MP fell below their own threshold. */
	private static void autoMpTick()
	{
		try
		{
			final AutoPotionTaskManager mgr = AutoPotionTaskManager.getInstance();
			for (Player p : World.getPlayers())
			{
				if ((p == null) || !mgr.hasPlayer(p) || p.isAlikeDead() || p.isInOlympiadMode() || (p.getMaxMp() <= 0)) continue;
				final int pct = p.getVariables().getInt(AUTO_MP_VAR, AUTO_MP_DEFAULT);
				if ((pct <= 0) || (((p.getStatus().getCurrentMp() * 100.0) / p.getMaxMp()) >= pct)) continue;
				final Item pot = p.getInventory().getItemByItemId(MANA_POTION_ID);
				if ((pot == null) || (pot.getCount() <= 0) || (pot.getEtcItem() == null)) continue;
				final IItemHandler h = ItemHandler.getInstance().getHandler(pot.getEtcItem());
				if (h != null) h.onItemUse(p, pot, false);
			}
		}
		catch (Exception e)
		{
			LOGGER.warning("autoMpTick: " + e);
		}
	}
	
	/* ---------- Party bots: Spirit Ore restock and a fast, smarter party healer ---------- */
	private static final int BOT_ORE_MIN = 20;
	private static final int BOT_ORE_TARGET = 100;
	private static final int BOT_HEAL_RANGE = 1500;
	
	/** Runs every second: the bot manager itself only ticks every 10 s, far too slow for healing. */
	private static void botPartyTick()
	{
		try
		{
			final AiBotManager mgr = AiBotManager.getInstance();
			for (Player bot : mgr.getBots())
			{
				if ((bot == null) || !bot.isOnline() || bot.isAlikeDead()) continue;
				botBuySpiritOre(bot);
				final Party party = bot.getParty();
				if ((party != null) && mgr.isInHumanParty(bot))
				{
					botHeal(mgr, bot, party);
					botRaidAssist(bot, party);
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.warning("botPartyTick: " + e);
		}
	}
	
	/** The raid boss the party is fighting: the leader's target first, then any member's, then one hitting a member. */
	private static Attackable partyRaidTarget(Party party, Player bot)
	{
		Attackable best = null;
		for (Player m : party.getMembers())
		{
			if ((m == null) || (m == bot)) continue;
			final WorldObject t = m.getTarget();
			if ((t instanceof Attackable) && ((Attackable) t).isRaid() && !((Attackable) t).isAlikeDead())
			{
				if (m == party.getLeader()) return (Attackable) t;
				if (best == null) best = (Attackable) t;
			}
		}
		return best;
	}
	
	/**
	 * Auto-play hunts in "Monsters" mode, which skips raid bosses: it drops a raid as target on every tick, so bots in a
	 * player's party barely hit a boss. While the party fights a raid the bot switches to "Any target" and is put on it.
	 */
	private static void botRaidAssist(Player bot, Party party)
	{
		final Attackable raid = partyRaidTarget(party, bot);
		if ((raid == null) || (raid.getInstanceId() != bot.getInstanceId()) || (bot.calculateDistance3D(raid) > 2000))
		{
			if (bot.getAutoPlaySettings().getNextTargetMode() == 0) bot.getAutoPlaySettings().setNextTargetMode(1);
			return;
		}
		bot.getAutoPlaySettings().setNextTargetMode(0);
		if (bot.isCastingNow() || bot.isDisabled()) return;
		if (bot.getTarget() != raid) bot.setTarget(raid);
		if (bot.getAutoUseSettings().getAutoActions().contains(2) && !bot.isAttackingNow() && (bot.getAI().getIntention() != Intention.ATTACK))
		{
			bot.getAI().setIntentionAttack(raid);
		}
	}
	
	/** Bots whose skills burn Spirit Ore buy it at the Telegram shop price, like they already do for Soul Ore. */
	private static void botBuySpiritOre(Player bot)
	{
		if (!usesSpiritOre(bot)) return;
		final long have = bot.getInventory().getInventoryItemCount(SPIRIT_ORE_ID, -1);
		if (have >= BOT_ORE_MIN) return;
		final int price = Math.max(1, shopUnitPrice(SPIRIT_ORE_ID));
		final int qty = (int) Math.min(BOT_ORE_TARGET - have, bot.getAdena() / price);
		if ((qty > 0) && bot.reduceAdena(ItemProcessType.BUY, qty * price, bot, false))
		{
			bot.getInventory().addItem(ItemProcessType.BUY, SPIRIT_ORE_ID, qty, bot, null);
		}
	}
	
	private static boolean isPartyHeal(Skill s)
	{
		final String t = String.valueOf(s.getTargetType());
		return t.startsWith("PARTY") || t.equals("TARGET_PARTY");
	}
	
	/** A heal the bot can cast right now: off cooldown, with enough MP and the consumed item (e.g. Spirit Ore for Major Heal). */
	private static boolean canCastHeal(Player bot, Skill s, Set<Integer> custom)
	{
		if ((s == null) || !s.isActive() || s.isToggle() || !s.hasEffectType(EffectType.HEAL) || s.isDebuff() || s.hasNegativeEffect()) return false;
		if ((custom != null) && !custom.contains(s.getId())) return false;
		if (bot.isSkillDisabled(s)) return false;
		if (bot.getStatus().getCurrentMp() < (s.getMpConsume() + s.getMpInitialConsume())) return false;
		return (s.getItemConsumeId() <= 0) || (bot.getInventory().getInventoryItemCount(s.getItemConsumeId(), -1) >= s.getItemConsumeCount());
	}
	
	private static void botHeal(AiBotManager mgr, Player bot, Party party)
	{
		final double limit = mgr.getPartyHealPercent(bot) / 100.0;
		Player worst = null;
		double worstPct = 1;
		int low = 0;
		for (Player m : party.getMembers())
		{
			if ((m == null) || m.isDead() || (m.getMaxHp() <= 0) || (m.getInstanceId() != bot.getInstanceId()) || (bot.calculateDistance3D(m) > BOT_HEAL_RANGE)) continue;
			final double pct = m.getCurrentHp() / m.getMaxHp();
			if (pct >= limit) continue;
			low++;
			if (pct < worstPct)
			{
				worstPct = pct;
				worst = m;
			}
		}
		if (worst == null) return;
		if (bot.isCastingNow())
		{
			// Someone is about to die: drop an attack cast in favour of a heal.
			final Skill cur = bot.getLastSkillCast();
			if ((worstPct >= 0.4) || ((cur != null) && cur.hasEffectType(EffectType.HEAL))) return;
			bot.abortCast();
		}
		if (bot.isDisabled()) return;
		final Set<Integer> custom = mgr.getCustomPartySkills(bot);
		Skill best = null;
		int bestScore = Integer.MIN_VALUE;
		for (Skill s : bot.getAllSkills())
		{
			if (!canCastHeal(bot, s, custom)) continue;
			final boolean group = isPartyHeal(s);
			if (group && (low < 2)) continue;
			if (!group && "SELF".equals(String.valueOf(s.getTargetType())) && (worst != bot)) continue;
			final int score = s.getMagicLevel() + (group ? 100 : 0);
			if (score > bestScore)
			{
				bestScore = score;
				best = s;
			}
		}
		if (best == null) return;
		bot.setTarget(isPartyHeal(best) ? bot : worst);
		bot.useMagic(best, false, false);
	}
	
	private static String faShopInfo(Player p)
	{
		final long fa = p.getInventory().getInventoryItemCount(FESTIVAL_ADENA_ID, -1);
		final StringBuilder sb = new StringBuilder(2048);
		sb.append("{\"ok\":true,\"fa\":").append(fa).append(",\"items\":[");
		boolean first = true;
		for (ShopEntry se : FA_SHOP)
		{
			final ItemTemplate tpl = ItemData.getInstance().getTemplate(se.itemId);
			if (tpl == null) continue;
			final String name = tpl.getName();
			final int gi = name.indexOf("(Grade ");
			final String grade = gi >= 0 ? name.substring(gi + 7, gi + 8) : "NONE";
			if (!first) sb.append(',');
			first = false;
			sb.append("{\"itemId\":").append(se.itemId)
				.append(",\"cat\":").append(str(se.category))
				.append(",\"name\":").append(str(name))
				.append(",\"icon\":").append(str(cleanIcon(tpl.getIcon())))
				.append(",\"grade\":").append(str(grade))
				.append(",\"weapon\":").append(name.contains("Weapon"))
				.append(",\"price\":").append(se.unitPrice)
				.append(",\"pack\":").append(se.packCount)
				.append(",\"owned\":").append(p.getInventory().getInventoryItemCount(se.itemId, -1))
				.append(",\"canAfford\":").append(fa >= se.unitPrice).append('}');
		}
		sb.append("]}");
		return sb.toString();
	}

	private String faShopBuy(Player p, int itemId, int packs)
	{
		ShopEntry entry = null;
		for (ShopEntry se : FA_SHOP)
		{
			if (se.itemId == itemId)
			{
				entry = se;
				break;
			}
		}
		if (entry == null) return err("Цього товару немає в Festival-магазині");
		final int n = Math.max(1, Math.min(100, packs));
		final int cost = entry.unitPrice * n;
		final int qty = entry.packCount * n;
		if (p.getInventory().getInventoryItemCount(FESTIVAL_ADENA_ID, -1) < cost) return err("Недостатньо Festival Adena (потрібно " + cost + ")");
		if (!p.destroyItemByItemId(ItemProcessType.FEE, FESTIVAL_ADENA_ID, cost, p, true)) return err("payment failed");
		suppressItemAlerts(p);
		final Item added = p.getInventory().addItem(ItemProcessType.BUY, itemId, qty, p, true);
		p.sendItemList(false);
		return ok("Куплено " + qty + "x " + (added != null ? added.getItemName() : ("#" + itemId)) + " за " + cost + " Festival Adena");
	}

	private String shopBuySet(Player p, int chestId, boolean equipNow, boolean missingOnly)
	{
		final ArmorSetData asd = ArmorSetData.getInstance();
		if (!asd.isArmorSet(chestId)) return err("Сет не знайдено");
		final ArmorSet set = asd.getSet(chestId);
		final List<ItemTemplate> allParts = armorSetParts(set);
		if (allParts.isEmpty()) return err("Сет порожній");
		final List<ItemTemplate> toBuy = new ArrayList<>();
		long totalCost = 0L;
		for (ItemTemplate pt : allParts)
		{
			if (missingOnly && (p.getInventory().getInventoryItemCount(pt.getId(), -1) > 0)) continue;
			toBuy.add(pt);
			totalCost += Math.max(100, pt.getReferencePrice());
		}
		if (toBuy.isEmpty()) return err("Усі частини цього сету вже є в сумці");
		if ((totalCost > Integer.MAX_VALUE) || (p.getAdena() < totalCost))
		{
			return err("Недостатньо Adena (потрібно " + totalCost + ")");
		}
		if (!p.reduceAdena(ItemProcessType.BUY, (int) totalCost, p, true)) return err("payment failed");
		suppressItemAlerts(p);
		int bought = 0;
		for (ItemTemplate pt : toBuy)
		{
			final Item added = p.getInventory().addItem(ItemProcessType.BUY, pt.getId(), 1, p, true);
			if (added != null)
			{
				bought++;
				if (equipNow && added.isEquipable())
				{
					p.useEquippableItem(added, true);
				}
			}
		}
		p.sendItemList(false);
		p.broadcastUserInfo();
		final ItemTemplate chest = ItemData.getInstance().getTemplate(chestId);
		final String setName = cleanSetName(chest != null ? chest.getName() : ("#" + chestId));
		return ok("Куплено " + setName + " (" + bought + " предм.) за " + totalCost + " Adena" + (equipNow ? " і одягнено!" : ""));
	}
	
	private static String doClassChange(Player p, int classId)
	{
		final PlayerClass target = PlayerClass.getPlayerClass(classId);
		if ((target == null) || !getNextClasses(p).contains(target)) return err("not eligible for classId " + classId);
		p.setPlayerClass(classId);
		if (p.isSubClassActive()) p.getSubClasses().get(p.getClassIndex()).setPlayerClass(p.getActiveClass());
		else p.setBaseClass(p.getActiveClass());
		if (PlayerConfig.AUTO_LEARN_SKILLS) p.giveAvailableSkills(PlayerConfig.AUTO_LEARN_FS_SKILLS, true, PlayerConfig.AUTO_LEARN_SKILLS_WITHOUT_ITEMS);
		PassiveBuffManager.getInstance().ensurePassiveBuffs(p);
		p.broadcastUserInfo();
		p.storeMe();
		final ClassInfoHolder info = ClassListData.getInstance().getClass(target);
		return ok("Професія змінена на " + (info != null ? info.getClassName() : target.name()));
	}
	
	private static String doEnchant(Player p, int itemObjId, int scrollObjId)
	{
		final Item item = p.getInventory().getItemByObjectId(itemObjId);
		final Item scroll = p.getInventory().getItemByObjectId(scrollObjId);
		if ((item == null) || (scroll == null) || (item.getOwnerId() != p.getObjectId()) || (scroll.getOwnerId() != p.getObjectId())) return err("item or scroll not found");
		final EnchantScroll st = EnchantItemData.getInstance().getEnchantScroll(scroll);
		if ((st == null) || !st.isValid(item) || (PlayerConfig.DISABLE_OVER_ENCHANTING && (item.getEnchantLevel() >= st.getMaxEnchantLevel()))) return err("scroll cannot enchant this item");
		final int oldEnch = item.getEnchantLevel();
		final String itemName = item.getItemName();
		final String icon = cleanIcon(item.getTemplate().getIcon());
		if (p.getInventory().destroyItem(ItemProcessType.FEE, scroll.getObjectId(), 1, p, item) == null) return err("failed to consume scroll");
		final EnchantResultType res = st.calculateSuccess(p, item);
		String outcome;
		int newEnch = oldEnch;
		int crystals = 0;
		if (res == EnchantResultType.SUCCESS)
		{
			newEnch = oldEnch + 1;
			item.setEnchantLevel(newEnch);
			item.updateDatabase();
			outcome = "SUCCESS";
		}
		else if (st.isSafe())
		{
			outcome = "SAFE_FAIL";
		}
		else
		{
			if (item.isEquipped())
			{
				final InventoryUpdate unequipUpdate = new InventoryUpdate();
				for (Item itm : p.getInventory().unEquipItemInSlotAndRecord(item.getLocationSlot())) unequipUpdate.addModifiedItem(itm);
				p.flushInventoryUpdate();
				p.sendPacket(unequipUpdate);
			}
			if (st.isBlessed())
			{
				newEnch = 0;
				item.setEnchantLevel(0);
				item.updateDatabase();
				outcome = "BLESSED_FAIL";
			}
			else
			{
				final int cryId = item.getTemplate().getCrystalItemId();
				crystals = item.getCrystalCount();
				p.getInventory().destroyItem(ItemProcessType.DESTROY, item, p, null);
				if ((cryId > 0) && (crystals > 0)) p.getInventory().addItem(ItemProcessType.COMPENSATE, cryId, crystals, p, true);
				newEnch = -1;
				outcome = "CRYSTALLIZED";
			}
		}
		p.sendItemList(false);
		p.broadcastUserInfo();
		return "{\"ok\":true,\"result\":" + str(outcome)
			+ ",\"oldEnchant\":" + oldEnch + ",\"newEnchant\":" + newEnch
			+ ",\"crystals\":" + crystals + ",\"itemName\":" + str(itemName)
			+ ",\"itemIcon\":" + str(icon) + ",\"scrollsLeft\":" + p.getInventory().getInventoryItemCount(scroll.getId(), -1) + "}";
	}
	
	private static String chatHistory(Player p)
	{
		final StringBuilder out = new StringBuilder("{\"ok\":true,\"messages\":[");
		boolean first = true;
		for (PlayerChatHistory.Message msg : p.getChatHistory().messages())
		{
			if (!first) out.append(',');
			first = false;
			out.append("{\"id\":").append(msg.id())
				.append(",\"time\":").append(msg.time())
				.append(",\"channel\":").append(str(msg.channel().name()))
				.append(",\"name\":").append(str(msg.name()))
				.append(",\"text\":").append(str(msg.text()))
				.append(",\"outgoing\":").append(msg.outgoing()).append('}');
		}
		return out.append("]}").toString();
	}

	private static String sendChat(Player p, String type, String target, String text)
	{
		final String msg = text.strip();
		if (msg.isEmpty() || (msg.length() > 105) || msg.chars().anyMatch(Character::isISOControl)) return err("Введи повідомлення до 105 символів без переносів рядка");
		if (p.isChatBanned()) return err("Чат для персонажа заблоковано");
		final ChatType channel = switch (type.toLowerCase(Locale.ROOT))
		{
			case "all" -> ChatType.GENERAL;
			case "party" -> ChatType.PARTY;
			case "clan" -> ChatType.CLAN;
			case "pm" -> ChatType.WHISPER;
			default -> null;
		};
		if (channel == null) return err("Невідомий канал");
		if ((channel == ChatType.GENERAL) && msg.startsWith(".")) return err("Введи текст повідомлення");
		if ((channel == ChatType.GENERAL) && (p.getLevel() < GeneralConfig.MINIMUM_CHAT_LEVEL) && !p.isGM()) return err("Загальний чат доступний з рівня " + GeneralConfig.MINIMUM_CHAT_LEVEL);
		if ((channel == ChatType.PARTY) && !p.isInParty()) return err("Ти не в паті");
		if ((channel == ChatType.CLAN) && (p.getClan() == null)) return err("Ти не в клані");
		if ((channel == ChatType.WHISPER) && target.isBlank()) return err("Вкажи нік отримувача");
		final IChatHandler handler = ChatHandler.getInstance().getHandler(channel);
		if (handler == null) return err("Канал недоступний");
		if (!p.getChatHistory().reserveSend()) return err("Зачекай перед наступним повідомленням");
		String filtered = msg;
		if (GeneralConfig.USE_SAY_FILTER)
		{
			for (String pattern : ServerConfig.FILTER_LIST)
			{
				filtered = filtered.replaceAll("(?i)" + pattern, GeneralConfig.CHAT_FILTER_CHARS);
			}
		}
		final String sent = filtered;
		final long before = p.getChatHistory().lastId();
		handler.onChat(channel, p, target.strip(), sent);
		final boolean delivered = p.getChatHistory().messages().stream().anyMatch(line -> (line.id() > before) && line.outgoing() && (line.channel() == channel) && line.text().equals(sent));
		return delivered ? ok("Надіслано") : err("Ігровий чат відхилив повідомлення");
	}

	private static String onGame(Callable<String> action)
	{
		try
		{
			return java.util.concurrent.CompletableFuture.supplyAsync(() ->
			{
				try
				{
					return action.call();
				}
				catch (Exception e)
				{
					LOGGER.log(Level.WARNING, "TelegramBridge: action error", e);
					return err(String.valueOf(e));
				}
			}, ThreadPool::execute).get(8, TimeUnit.SECONDS);
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "TelegramBridge: action failed", e);
			return err(String.valueOf(e));
		}
	}
	
	private static Player onGamePlayer(Callable<Player> action)
	{
		try
		{
			return java.util.concurrent.CompletableFuture.supplyAsync(() ->
			{
				try
				{
					return action.call();
				}
				catch (Exception e)
				{
					return null;
				}
			}, ThreadPool::execute).get(8, TimeUnit.SECONDS);
		}
		catch (Exception e)
		{
			return null;
		}
	}
	
	private static Map<String, String> parseQuery(String raw)
	{
		final Map<String, String> map = new HashMap<>();
		if (raw == null) return map;
		for (String pair : raw.split("&"))
		{
			final int idx = pair.indexOf('=');
			if (idx > 0)
			{
				map.put(pair.substring(0, idx), java.net.URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8));
			}
		}
		return map;
	}
	
	private static int intOf(String s, int def)
	{
		try { return Integer.parseInt(s); } catch (Exception e) { return def; }
	}
	
	private static long longOf(String s, long def)
	{
		try { return Long.parseLong(s); } catch (Exception e) { return def; }
	}
	
	private static String ok(String msg)
	{
		return "{\"ok\":true,\"message\":" + str(msg) + "}";
	}
	
	private static String err(String msg)
	{
		return "{\"ok\":false,\"error\":" + str(msg) + "}";
	}
	
	private static String str(String s)
	{
		if (s == null) return "null";
		final StringBuilder sb = new StringBuilder(s.length() + 2).append('"');
		for (int i = 0; i < s.length(); i++)
		{
			final char c = s.charAt(i);
			switch (c)
			{
				case '"': sb.append("\\\""); break;
				case '\\': sb.append("\\\\"); break;
				case '\n': sb.append("\\n"); break;
				case '\r': break;
				case '\t': sb.append("\\t"); break;
				default:
					if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
					else sb.append(c);
			}
		}
		return sb.append('"').toString();
	}
	
	public static void main(String[] args)
	{
		try
		{
			new TelegramBridge();
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "TelegramBridge: failed to start", e);
		}
	}
}
