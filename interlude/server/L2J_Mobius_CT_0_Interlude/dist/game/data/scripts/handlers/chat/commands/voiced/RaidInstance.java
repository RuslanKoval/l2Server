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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Attackable;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PrivateStoreType;
import org.l2jmobius.gameserver.entity.actor.instance.RaidBoss;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.instancezone.Instance;
import org.l2jmobius.gameserver.entity.instancezone.InstanceWorld;
import org.l2jmobius.gameserver.entity.spawns.Spawn;
import org.l2jmobius.gameserver.handler.IVoicedCommandHandler;
import org.l2jmobius.gameserver.managers.AiBotManager;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.mechanics.events.Containers;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.npc.attackable.OnAttackableKill;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.network.serverpackets.ExShowScreenMessage;
import org.l2jmobius.gameserver.network.serverpackets.NpcHtmlMessage;

/**
 * Voiced command (.rb / .raid) for Solo &amp; Party Instanced Raid Bosses (Lv.20 - Lv.80).<br>
 * 30-minute dynamic instance, 5-minute per-player per-boss cooldown, retail + Adena/FA/Scroll drops.
 */
public class RaidInstance implements IVoicedCommandHandler
{
	private static final Logger LOGGER = Logger.getLogger(RaidInstance.class.getName());
	
	private static final String[] VOICED_COMMANDS =
	{
		"rb",
		"raid"
	};
	
	private static final int DURATION_MINUTES = 30;
	private static final int DURATION_MS = DURATION_MINUTES * 60 * 1000;
	private static final long EMPTY_DESTROY_MS = 5 * 60 * 1000L;
	private static final long COOLDOWN_MS = 5 * 60 * 1000L;
	private static final long VICTORY_CLOSE_MS = 60 * 1000L;
	
	// Dimensional Rift Large Hall (flat geodata Z=-6752).
	private static final Location ENTRY_POINT = new Location(-112200, -181520, -6752);
	private static final Location BOSS_SPAWN = new Location(-111550, -181520, -6752);
	private static final Location RETURN_FALLBACK = new Location(83400, 148600, -3405);
	
	private static final Map<Integer, BossConfig> BOSS_CONFIGS = new LinkedHashMap<>();
	static
	{
		// Custom instance bosses (50601-50610, tuned for solo/party) plus instance copies of retail world raid bosses
		// (50611+, stats/npcs/custom/raid_instance_retail.xml: own ids so kills never touch world respawn timers), sorted by level.
		BOSS_CONFIGS.put(50601, new BossConfig(50601, 20, "Farakelsus"));
		BOSS_CONFIGS.put(50611, new BossConfig(50611, 20, "Discarded Guardian")); // retail copy of 25372
		BOSS_CONFIGS.put(50612, new BossConfig(50612, 21, "Kaysha Herald of Icarus")); // retail copy of 25380
		BOSS_CONFIGS.put(50613, new BossConfig(50613, 24, "Langk Matriarch Rashkos")); // retail copy of 25127
		BOSS_CONFIGS.put(50614, new BossConfig(50614, 25, "Pan Dryad")); // retail copy of 25019
		BOSS_CONFIGS.put(50615, new BossConfig(50615, 25, "Mammon Collector Talos")); // retail copy of 25429
		BOSS_CONFIGS.put(50616, new BossConfig(50616, 29, "Elf Renoa")); // retail copy of 25095
		BOSS_CONFIGS.put(50602, new BossConfig(50602, 30, "Apepi"));
		BOSS_CONFIGS.put(50617, new BossConfig(50617, 30, "Turek Mercenary Captain")); // retail copy of 25004
		BOSS_CONFIGS.put(50618, new BossConfig(50618, 32, "Skyla")); // retail copy of 25401
		BOSS_CONFIGS.put(50619, new BossConfig(50619, 34, "Revenant of Sir Calibus")); // retail copy of 25383
		BOSS_CONFIGS.put(50620, new BossConfig(50620, 35, "Remmel")); // retail copy of 25041
		BOSS_CONFIGS.put(50621, new BossConfig(50621, 35, "Red Eye Captain Trakia")); // retail copy of 25388
		BOSS_CONFIGS.put(50622, new BossConfig(50622, 39, "Nellis' Vengeful Spirit")); // retail copy of 25504
		BOSS_CONFIGS.put(50603, new BossConfig(50603, 40, "Water Spirit Lian"));
		BOSS_CONFIGS.put(50623, new BossConfig(50623, 40, "Wizard of Storm Teruk")); // retail copy of 25064
		BOSS_CONFIGS.put(50624, new BossConfig(50624, 40, "Gwindorr")); // retail copy of 25490
		BOSS_CONFIGS.put(50625, new BossConfig(50625, 44, "Thief Kelbar")); // retail copy of 25438
		BOSS_CONFIGS.put(50626, new BossConfig(50626, 45, "Biconne of Blue Sky")); // retail copy of 25057
		BOSS_CONFIGS.put(50627, new BossConfig(50627, 45, "Fafurion's Henchman Istary")); // retail copy of 25498
		BOSS_CONFIGS.put(50628, new BossConfig(50628, 49, "Mirror of Oblivion")); // retail copy of 25456
		BOSS_CONFIGS.put(50604, new BossConfig(50604, 50, "Carnage Lord Gato"));
		BOSS_CONFIGS.put(50629, new BossConfig(50629, 50, "Ghost of Peasant Leader")); // retail copy of 25013
		BOSS_CONFIGS.put(50630, new BossConfig(50630, 51, "Deadman Ereve")); // retail copy of 25460
		BOSS_CONFIGS.put(50631, new BossConfig(50631, 54, "Paniel the Unicorn")); // retail copy of 25159
		BOSS_CONFIGS.put(50605, new BossConfig(50605, 55, "Ghost Knight Kabed"));
		BOSS_CONFIGS.put(50632, new BossConfig(50632, 55, "Furious Thieles")); // retail copy of 25010
		BOSS_CONFIGS.put(50633, new BossConfig(50633, 55, "Bandit Leader Barda")); // retail copy of 25434
		BOSS_CONFIGS.put(50634, new BossConfig(50634, 59, "Abyss Brukunt")); // retail copy of 25238
		BOSS_CONFIGS.put(50606, new BossConfig(50606, 60, "Lord Ishka"));
		BOSS_CONFIGS.put(50635, new BossConfig(50635, 60, "The 3rd Underwater Guardian")); // retail copy of 25016
		BOSS_CONFIGS.put(50636, new BossConfig(50636, 60, "Ancient Weird Drake")); // retail copy of 25234
		BOSS_CONFIGS.put(50637, new BossConfig(50637, 64, "Gorgolos")); // retail copy of 25467
		BOSS_CONFIGS.put(50607, new BossConfig(50607, 65, "Hekaton Prime"));
		BOSS_CONFIGS.put(50638, new BossConfig(50638, 65, "Rahha")); // retail copy of 25051
		BOSS_CONFIGS.put(50639, new BossConfig(50639, 65, "Shilen's Priest Hisilrome")); // retail copy of 25478
		BOSS_CONFIGS.put(50640, new BossConfig(50640, 69, "Spirit of Andras, the Betrayer")); // retail copy of 25233
		BOSS_CONFIGS.put(50608, new BossConfig(50608, 70, "Cabrio"));
		BOSS_CONFIGS.put(50641, new BossConfig(50641, 70, "Korim")); // retail copy of 25092
		BOSS_CONFIGS.put(50642, new BossConfig(50642, 71, "Immortal Savior Mardil")); // retail copy of 25447
		BOSS_CONFIGS.put(50643, new BossConfig(50643, 74, "Krokian Padisha Sobekk")); // retail copy of 25202
		BOSS_CONFIGS.put(50609, new BossConfig(50609, 75, "Kernon"));
		BOSS_CONFIGS.put(50644, new BossConfig(50644, 75, "Storm Winged Naga")); // retail copy of 25229
		BOSS_CONFIGS.put(50645, new BossConfig(50645, 76, "Ocean Flame Ashakiel")); // retail copy of 25205
		BOSS_CONFIGS.put(50646, new BossConfig(50646, 79, "Cherub Galaxia")); // retail copy of 25450
		BOSS_CONFIGS.put(50610, new BossConfig(50610, 80, "Queen Shyeed"));
		BOSS_CONFIGS.put(50647, new BossConfig(50647, 80, "Ketra's Hero Hekaton")); // retail copy of 25299
		BOSS_CONFIGS.put(50648, new BossConfig(50648, 84, "Ketra's Commander Tayr")); // retail copy of 25302
		BOSS_CONFIGS.put(50649, new BossConfig(50649, 84, "Varka's Commander Mos")); // retail copy of 25312
	}
	
	private static final int HTML_PAGE_SIZE = 12;
	
	private static final Map<Integer, RaidWorld> ACTIVE_WORLDS = new ConcurrentHashMap<>();
	private static final Map<String, Long> COOLDOWNS = new ConcurrentHashMap<>();
	
	private static void onBossKill(OnAttackableKill event)
	{
		final Attackable target = event.getTarget();
		if ((target == null) || (target.getInstanceId() <= 0))
		{
			return;
		}
		
		final RaidWorld world = ACTIVE_WORLDS.get(target.getInstanceId());
		if ((world == null) || (target.getId() != world.boss.npcId) || world.bossKilled)
		{
			return;
		}
		
		world.bossKilled = true;
		final long cdEnd = System.currentTimeMillis() + COOLDOWN_MS;
		
		final Instance instance = InstanceManager.getInstance().getInstance(world.getInstanceId());
		if (instance != null)
		{
			for (Integer objId : new ArrayList<>(instance.getPlayers()))
			{
				COOLDOWNS.put(cooldownKey(objId, world.boss.npcId), cdEnd);
				final Player member = World.getPlayer(objId);
				if ((member != null) && (member.getInstanceId() == world.getInstanceId()))
				{
					member.sendPacket(new ExShowScreenMessage(world.boss.name + " DEFEATED! Closing in 60s.", 6000));
					member.sendMessage("Raid Boss " + world.boss.name + " defeated! Room will close in 60 seconds.");
				}
			}
		}
		
		if (world.cleanupTask != null)
		{
			world.cleanupTask.cancel(false);
		}
		world.endTime = System.currentTimeMillis() + VICTORY_CLOSE_MS;
		world.cleanupTask = ThreadPool.schedule(() -> destroyWorld(world), VICTORY_CLOSE_MS);
	}
	
	public RaidInstance()
	{
		Containers.Monsters().addListener(new ConsumerEventListener(Containers.Monsters(), EventType.ON_ATTACKABLE_KILL, (Consumer<OnAttackableKill>) RaidInstance::onBossKill, this));
	}
	
	private static final class BossConfig
	{
		final int npcId;
		final int level;
		final String name;
		
		BossConfig(int npcId, int level, String name)
		{
			this.npcId = npcId;
			this.level = level;
			this.name = name;
		}
	}
	
	private static final class RaidWorld extends InstanceWorld
	{
		final int ownerId;
		final BossConfig boss;
		final Map<Integer, Location> returnLocations = new ConcurrentHashMap<>();
		volatile long endTime;
		volatile boolean bossKilled;
		Spawn bossSpawn;
		ScheduledFuture<?> cleanupTask;
		
		RaidWorld(int ownerId, BossConfig boss, long endTime)
		{
			this.ownerId = ownerId;
			this.boss = boss;
			this.endTime = endTime;
		}
	}
	
	@Override
	public boolean onCommand(String command, Player activeChar, String params)
	{
		if (activeChar == null)
		{
			return false;
		}
		
		if ((params != null) && !params.trim().isEmpty())
		{
			final String[] parts = params.trim().toLowerCase().split("\\s+");
			switch (parts[0])
			{
				case "enter":
				{
					if (parts.length < 2)
					{
						activeChar.sendMessage("Usage: .rb enter <bossId>");
						showHtml(activeChar);
						return true;
					}
					final int bossId;
					try
					{
						bossId = Integer.parseInt(parts[1]);
					}
					catch (NumberFormatException e)
					{
						activeChar.sendMessage("Invalid Raid Boss ID.");
						showHtml(activeChar);
						return true;
					}
					handleEnter(activeChar, bossId);
					return true;
				}
				case "rejoin":
				{
					handleRejoin(activeChar);
					return true;
				}
				case "pull":
				{
					handlePull(activeChar);
					return true;
				}
				case "exit":
				{
					handleExit(activeChar);
					return true;
				}
				case "close":
				{
					handleClose(activeChar);
					return true;
				}
				case "page":
				{
					int page = 0;
					try
					{
						page = (parts.length > 1) ? Integer.parseInt(parts[1]) : 0;
					}
					catch (NumberFormatException e)
					{
						page = 0;
					}
					showHtml(activeChar, page);
					return true;
				}
			}
		}
		
		showHtml(activeChar);
		return true;
	}
	
	private void handleEnter(Player player, int bossId)
	{
		final BossConfig cfg = BOSS_CONFIGS.get(bossId);
		if (cfg == null)
		{
			player.sendMessage("Unknown Raid Boss selection.");
			showHtml(player);
			return;
		}
		
		if (!canEnter(player, true))
		{
			return;
		}
		
		final RaidWorld existing = findWorldForPlayer(player);
		if (existing != null)
		{
			player.sendMessage("You or your party already have an active Raid Instance (" + existing.boss.name + "). Use Rejoin or Close Room first.");
			showHtml(player);
			return;
		}
		
		final Party party = player.getParty();
		if ((party != null) && !party.isLeader(player))
		{
			player.sendMessage("Only the Party Leader can start a new Raid Instance.");
			showHtml(player);
			return;
		}
		
		final long remCd = getRemainingCooldownMs(player.getObjectId(), bossId);
		if (remCd > 0)
		{
			player.sendMessage("Raid Boss " + cfg.name + " is on cooldown (" + formatTime(remCd) + " left).");
			showHtml(player);
			return;
		}
		
		final Instance instance = InstanceManager.getInstance().createDynamicInstance(0);
		if (instance == null)
		{
			player.sendMessage("Could not create Raid Instance. Try again.");
			return;
		}
		
		final Location ownerReturn = new Location(player.getX(), player.getY(), player.getZ());
		instance.setAllowSummon(false);
		instance.setPvP(false);
		instance.setExitLoc(ownerReturn);
		instance.setEmptyDestroyTime(EMPTY_DESTROY_MS);
		instance.setDuration(DURATION_MS);
		
		final long endTime = System.currentTimeMillis() + DURATION_MS;
		final RaidWorld world = new RaidWorld(player.getObjectId(), cfg, endTime);
		world.setInstance(instance);
		InstanceManager.getInstance().addWorld(world);
		ACTIVE_WORLDS.put(instance.getId(), world);
		
		if (!spawnRaidBoss(instance, world, cfg))
		{
			destroyWorld(world);
			player.sendMessage("Failed to spawn Raid Boss " + cfg.name + ".");
			return;
		}
		
		COOLDOWNS.put(cooldownKey(player.getObjectId(), bossId), System.currentTimeMillis() + COOLDOWN_MS);
		world.cleanupTask = ThreadPool.schedule(() -> destroyWorld(world), DURATION_MS - 1000L);
		
		final String banner = "Raid Instance: Lv." + cfg.level + " " + cfg.name + " (" + DURATION_MINUTES + " min)";
		if (party != null)
		{
			for (Player member : party.getMembers())
			{
				teleportMemberIntoRoom(member, world, ownerReturn, banner);
			}
		}
		else
		{
			teleportMemberIntoRoom(player, world, ownerReturn, banner);
		}
	}
	
	private void handleRejoin(Player player)
	{
		final RaidWorld world = findWorldForPlayer(player);
		if (world == null)
		{
			player.sendMessage("No active Raid Instance found.");
			showHtml(player);
			return;
		}
		
		if (!canEnter(player, true))
		{
			return;
		}
		
		final String banner = "Rejoined Raid Instance: " + world.boss.name;
		final Location fallback = new Location(player.getX(), player.getY(), player.getZ());
		final Party party = player.getParty();
		if ((party != null) && party.isLeader(player))
		{
			for (Player member : party.getMembers())
			{
				teleportMemberIntoRoom(member, world, fallback, banner);
			}
		}
		else
		{
			teleportMemberIntoRoom(player, world, fallback, banner);
		}
	}
	
	private void handlePull(Player player)
	{
		final RaidWorld world = findWorldForPlayer(player);
		if (world == null)
		{
			player.sendMessage("No active Raid Instance found.");
			showHtml(player);
			return;
		}
		
		final Party party = player.getParty();
		if (party == null)
		{
			player.sendMessage("You are not in a party.");
			showHtml(player);
			return;
		}
		
		final String banner = "Raid Instance: " + world.boss.name;
		final Location fallback = world.returnLocations.getOrDefault(player.getObjectId(), RETURN_FALLBACK);
		int pulled = 0;
		for (Player member : party.getMembers())
		{
			if ((member != null) && (member.getInstanceId() != world.getInstanceId()))
			{
				teleportMemberIntoRoom(member, world, fallback, banner);
				pulled++;
			}
		}
		player.sendMessage(pulled > 0 ? ("Pulled " + pulled + " party member(s) into the Raid Instance.") : "All party members are already inside the Raid Instance.");
		showHtml(player);
	}
	
	private static void teleportMemberIntoRoom(Player member, RaidWorld world, Location fallbackReturn, String banner)
	{
		if ((member == null) || !member.isOnline() || member.isInOlympiadMode())
		{
			return;
		}
		
		world.addAllowed(member);
		if (member.getInstanceId() == world.getInstanceId())
		{
			return;
		}
		
		final Location retLoc = (member.getInstanceId() == 0) ? new Location(member.getX(), member.getY(), member.getZ()) : fallbackReturn;
		world.returnLocations.putIfAbsent(member.getObjectId(), retLoc);
		
		if (member.isInStoreMode())
		{
			member.setPrivateStoreType(PrivateStoreType.NONE);
			member.standUp();
			member.broadcastUserInfo();
		}
		else if (member.isSitting())
		{
			member.standUp();
		}
		
		if (member.isDead())
		{
			member.doRevive();
			member.setCurrentHpMp(member.getMaxHp(), member.getMaxMp());
			member.setCurrentCp(member.getMaxCp());
		}
		
		member.abortAttack();
		member.abortCast();
		member.setTarget(null);
		member.teleToLocation(ENTRY_POINT, world.getInstanceId(), 40);
		if (AiBotManager.getInstance().isBot(member) || (member.getClient() == null) || member.getClient().isDetached())
		{
			member.onTeleported();
		}
		member.sendPacket(new ExShowScreenMessage(banner, 5000));
		member.sendMessage("Entered " + banner + ".");
	}
	
	private void handleExit(Player player)
	{
		final int instId = player.getInstanceId();
		if (instId <= 0)
		{
			player.sendMessage("You are not inside a Raid Instance.");
			showHtml(player);
			return;
		}
		
		final RaidWorld world = ACTIVE_WORLDS.get(instId);
		final Location exitLoc = (world != null) ? world.returnLocations.getOrDefault(player.getObjectId(), RETURN_FALLBACK) : RETURN_FALLBACK;
		player.teleToLocation(exitLoc, 0, 20);
		player.sendMessage("You exited the Raid Instance. Use .rb to rejoin or manage the room.");
	}
	
	private void handleClose(Player player)
	{
		final RaidWorld world = findWorldForPlayer(player);
		if (world == null)
		{
			player.sendMessage("No active Raid Instance found.");
			showHtml(player);
			return;
		}
		
		final Party party = player.getParty();
		final boolean isOwner = world.ownerId == player.getObjectId();
		final boolean isLeader = (party != null) && party.isLeader(player);
		if (!isOwner && !isLeader)
		{
			player.sendMessage("Only the room owner or Party Leader can close the Raid Instance.");
			showHtml(player);
			return;
		}
		
		destroyWorld(world);
		player.sendMessage("Raid Instance closed.");
	}
	
	private static boolean canEnter(Player player, boolean notify)
	{
		if (!player.isOnline())
		{
			return false;
		}
		if (player.getInstanceId() > 0)
		{
			if (notify)
			{
				player.sendMessage("You are already inside an instance.");
			}
			return false;
		}
		if (player.isInDuel() || player.isInOlympiadMode())
		{
			if (notify)
			{
				player.sendMessage("You cannot enter a Raid Instance right now.");
			}
			return false;
		}
		return true;
	}
	
	private static RaidWorld findWorldForPlayer(Player player)
	{
		for (RaidWorld world : ACTIVE_WORLDS.values())
		{
			if ((InstanceManager.getInstance().getInstance(world.getInstanceId()) == null) || (System.currentTimeMillis() >= world.endTime))
			{
				stopSpawns(world);
				ACTIVE_WORLDS.remove(world.getInstanceId());
			}
		}
		
		final int currentInstId = player.getInstanceId();
		if ((currentInstId > 0) && ACTIVE_WORLDS.containsKey(currentInstId))
		{
			return ACTIVE_WORLDS.get(currentInstId);
		}
		
		for (RaidWorld world : ACTIVE_WORLDS.values())
		{
			if ((world.ownerId == player.getObjectId()) || world.isAllowed(player))
			{
				return world;
			}
		}
		
		final Party party = player.getParty();
		if (party != null)
		{
			for (Player member : party.getMembers())
			{
				if (member == null)
				{
					continue;
				}
				for (RaidWorld world : ACTIVE_WORLDS.values())
				{
					if ((world.ownerId == member.getObjectId()) || world.isAllowed(member))
					{
						return world;
					}
				}
			}
		}
		
		return null;
	}
	
	private static boolean spawnRaidBoss(Instance instance, RaidWorld world, BossConfig cfg)
	{
		try
		{
			final Spawn spawn = new Spawn(cfg.npcId);
			spawn.setXYZ(BOSS_SPAWN.getX(), BOSS_SPAWN.getY(), BOSS_SPAWN.getZ());
			spawn.setAmount(1);
			spawn.setHeading(32768);
			spawn.setRespawnDelay(0);
			spawn.setInstanceId(instance.getId());
			spawn.setRandomWalking(false);
			spawn.stopRespawn();
			final Npc npc = spawn.doSpawn(false);
			if (npc instanceof RaidBoss)
			{
				((RaidBoss) npc).setUseRaidCurse(false);
			}
			world.bossSpawn = spawn;
			return npc != null;
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "RaidInstance: Failed to spawn Raid Boss " + cfg.npcId, e);
			return false;
		}
	}
	
	private static void stopSpawns(RaidWorld world)
	{
		if (world.cleanupTask != null)
		{
			world.cleanupTask.cancel(false);
			world.cleanupTask = null;
		}
		if (world.bossSpawn != null)
		{
			world.bossSpawn.stopRespawn();
			world.bossSpawn = null;
		}
	}
	
	private static synchronized void destroyWorld(RaidWorld world)
	{
		if (world == null)
		{
			return;
		}
		ACTIVE_WORLDS.remove(world.getInstanceId());
		stopSpawns(world);
		
		final Instance instance = InstanceManager.getInstance().getInstance(world.getInstanceId());
		if (instance != null)
		{
			for (Integer objId : new ArrayList<>(instance.getPlayers()))
			{
				final Player member = World.getPlayer(objId);
				if ((member != null) && (member.getInstanceId() == world.getInstanceId()))
				{
					final Location exitLoc = world.returnLocations.getOrDefault(objId, RETURN_FALLBACK);
					member.teleToLocation(exitLoc, 0, 20);
					if (AiBotManager.getInstance().isBot(member) || (member.getClient() == null) || member.getClient().isDetached())
					{
						member.onTeleported();
					}
					member.sendMessage("Raid Instance has ended.");
				}
			}
		}
		
		InstanceManager.getInstance().destroyInstance(world.getInstanceId());
	}
	
	private static String cooldownKey(int playerObjId, int bossId)
	{
		return playerObjId + ":" + bossId;
	}
	
	private static long getRemainingCooldownMs(int playerObjId, int bossId)
	{
		final String key = cooldownKey(playerObjId, bossId);
		final Long end = COOLDOWNS.get(key);
		if (end == null)
		{
			return 0L;
		}
		final long rem = end.longValue() - System.currentTimeMillis();
		if (rem <= 0L)
		{
			COOLDOWNS.remove(key);
			return 0L;
		}
		return rem;
	}
	
	private static String formatTime(long ms)
	{
		final long totalSec = Math.max(0L, ms / 1000L);
		return String.format("%02d:%02d", totalSec / 60L, totalSec % 60L);
	}
	
	private void showHtml(Player player)
	{
		// Open on the page holding the first boss at or above the player's level.
		int index = 0;
		int i = 0;
		for (BossConfig cfg : BOSS_CONFIGS.values())
		{
			if (cfg.level >= (player.getLevel() - 5))
			{
				index = i;
				break;
			}
			index = i++;
		}
		showHtml(player, index / HTML_PAGE_SIZE);
	}
	
	private void showHtml(Player player, int requestedPage)
	{
		final int pages = Math.max(1, (BOSS_CONFIGS.size() + HTML_PAGE_SIZE - 1) / HTML_PAGE_SIZE);
		final int page = Math.max(0, Math.min(pages - 1, requestedPage));
		final Party party = player.getParty();
		final RaidWorld active = findWorldForPlayer(player);
		final String modeText = (party == null) ? "<font color=\"5CE19A\">SOLO</font>" : "<font color=\"6EC1FF\">PARTY (" + party.getMemberCount() + ")</font>";
		
		final StringBuilder sb = new StringBuilder(5120);
		sb.append("<html><title>Raid Boss Instances</title><body><center>");
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=266 align=\"center\"><img src=\"L2UI.SquareBlank\" width=1 height=2></td></tr>");
		sb.append("<tr><td fixwidth=266 align=\"center\"><font color=\"E2C285\">RAID BOSS INSTANCES</font></td></tr>");
		sb.append("<tr><td fixwidth=266 align=\"center\"><font color=\"8E95A5\">Solo &amp; Party | Retail + Adena + FA + Scrolls</font></td></tr>");
		sb.append("<tr><td fixwidth=266 align=\"center\"><img src=\"L2UI.SquareGray\" width=266 height=1></td></tr>");
		sb.append("</table>");
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"12151B\"><tr>");
		sb.append("<td fixwidth=133><font color=\"8E95A5\">Mode:</font> ").append(modeText).append("</td>");
		sb.append("<td fixwidth=133 align=\"right\"><font color=\"8E95A5\">Raid:</font> ");
		sb.append(active != null ? "<font color=\"E2C285\">Lv." + active.boss.level + " " + active.boss.name + "</font>" : "<font color=\"8E95A5\">None</font>");
		sb.append("</td></tr></table>");
		
		if (active != null)
		{
			final long remMs = Math.max(0L, active.endTime - System.currentTimeMillis());
			final String timeStr = formatTime(remMs);
			final boolean inside = player.getInstanceId() == active.getInstanceId();
			final boolean canClose = (active.ownerId == player.getObjectId()) || ((party != null) && party.isLeader(player));
			final String statusText = active.bossKilled ? "<font color=\"5CE19A\">DEFEATED</font>" : "<font color=\"E06C75\">ALIVE</font>";
			
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1D212B\">");
			sb.append("<tr><td fixwidth=266><font color=\"E2C285\">").append(active.boss.name).append("</font> <font color=\"8E95A5\">(").append(timeStr).append(") | </font>").append(statusText).append("</td></tr>");
			sb.append("</table>");
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1D212B\"><tr>");
			if (inside)
			{
				sb.append("<td fixwidth=133 align=\"center\"><button value=\"Exit Room\" action=\"bypass voice .rb exit\" width=122 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
			}
			else
			{
				sb.append("<td fixwidth=133 align=\"center\"><button value=\"Rejoin Room\" action=\"bypass voice .rb rejoin\" width=122 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
			}
			sb.append("<td fixwidth=133 align=\"center\">");
			if (canClose)
			{
				sb.append("<button value=\"Close Room\" action=\"bypass voice .rb close\" width=122 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\">");
			}
			sb.append("</td></tr></table>");
			if (inside && (party != null))
			{
				sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1D212B\"><tr><td fixwidth=266 align=\"center\"><button value=\"Pull Party Members\" action=\"bypass voice .rb pull\" width=240 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td></tr></table>");
			}
		}
		
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1F242E\"><tr><td fixwidth=266><font color=\"E2C285\">SELECT RAID BOSS (5m CD)</font></td></tr></table>");
		int row = 0;
		int idx = 0;
		for (BossConfig cfg : BOSS_CONFIGS.values())
		{
			if ((idx++ / HTML_PAGE_SIZE) != page)
			{
				continue;
			}
			final String bg = ((row++ % 2) == 0) ? "171A21" : "1D212B";
			final long remCd = getRemainingCooldownMs(player.getObjectId(), cfg.npcId);
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=1 bgcolor=\"").append(bg).append("\"><tr>");
			sb.append("<td fixwidth=34><font color=\"E2C285\">Lv.").append(cfg.level).append("</font></td>");
			sb.append("<td fixwidth=166><font color=\"E6E8EC\">").append(cfg.name).append("</font></td>");
			sb.append("<td fixwidth=62 align=\"right\">");
			if (remCd > 0)
			{
				sb.append("<font color=\"E06C75\">").append(formatTime(remCd)).append("</font>");
			}
			else
			{
				sb.append("<button value=\"Enter\" action=\"bypass voice .rb enter ").append(cfg.npcId).append("\" width=56 height=18 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\">");
			}
			sb.append("</td></tr></table>");
		}
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"12151B\"><tr>");
		sb.append("<td fixwidth=80 align=\"left\">");
		if (page > 0)
		{
			sb.append("<button value=\"&lt; Prev\" action=\"bypass voice .rb page ").append(page - 1).append("\" width=70 height=18 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\">");
		}
		sb.append("</td><td fixwidth=106 align=\"center\"><font color=\"8E95A5\">Page ").append(page + 1).append(" / ").append(pages).append("</font></td><td fixwidth=80 align=\"right\">");
		if (page < (pages - 1))
		{
			sb.append("<button value=\"Next &gt;\" action=\"bypass voice .rb page ").append(page + 1).append("\" width=70 height=18 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\">");
		}
		sb.append("</td></tr></table>");
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"12151B\"><tr><td fixwidth=266 align=\"center\"><font color=\"8E95A5\">Command:</font> <font color=\"6EC1FF\">.rb</font> <font color=\"8E95A5\">|</font> <font color=\"6EC1FF\">.raid</font></td></tr></table>");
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
