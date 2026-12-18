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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Attackable;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.npc.AIType;
import org.l2jmobius.gameserver.entity.actor.enums.player.PrivateStoreType;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropGroupHolder;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropHolder;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.instancezone.Instance;
import org.l2jmobius.gameserver.entity.instancezone.InstanceWorld;
import org.l2jmobius.gameserver.entity.item.holders.ItemHolder;
import org.l2jmobius.gameserver.entity.item.type.WeaponType;
import org.l2jmobius.gameserver.entity.spawns.Spawn;
import org.l2jmobius.gameserver.geoengine.GeoEngine;
import org.l2jmobius.gameserver.geoengine.geodata.Cell;
import org.l2jmobius.gameserver.handler.IVoicedCommandHandler;
import org.l2jmobius.gameserver.managers.AiBotManager;
import org.l2jmobius.gameserver.managers.InstanceManager;
import org.l2jmobius.gameserver.mechanics.events.Containers;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.npc.attackable.OnAttackableKill;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.network.serverpackets.ExShowScreenMessage;
import org.l2jmobius.gameserver.network.serverpackets.NpcHtmlMessage;

/**
 * Voiced command (.instance / .inst) for Solo &amp; Party Farm Instances.<br>
 * Supports room levels 5 to 80 (step 5) in four difficulties (random mob pool per spawn/respawn, 30 minutes):<br>
 * - Izi: 10 mobs, x2 HP/EXP/SP/Adena, 20s respawn, 30% champions<br>
 * - Normal: 20 mobs, x4, 17s respawn, 20% champions<br>
 * - Hard: 30 mobs, x8, 15s respawn, 10% champions<br>
 * - Mega Hard: starts with 10 mobs at x1; 30% chance on kill to split into 2 mobs (up to 200); escalates x1->x2->x3->... every 5 min
 */
public class FarmInstance implements IVoicedCommandHandler
{
	private static final Logger LOGGER = Logger.getLogger(FarmInstance.class.getName());
	
	private static final String[] VOICED_COMMANDS =
	{
		"instance",
		"inst"
	};
	
	private static final int DURATION_MINUTES = 30;
	private static final int DURATION_MS = DURATION_MINUTES * 60 * 1000;
	private static final long EMPTY_DESTROY_MS = 5 * 60 * 1000L;
	private static final int MEGA_HARD_MAX_MOBS = 200;
	private static final int MEGA_HARD_SPLIT_CHANCE = 30;
	private static final long MEGA_HARD_STAGE_MS = 5 * 60 * 1000L;
	private static final long MEGA_HARD_SPLIT_DELAY_MS = 1500L;
	
	// Each room level gets its own large Dimensional Rift hall (dimensional_rift.sql, non-boss halls of 1552x896, flat Z=-6752):
	// {xMin, xMax, yMin, yMax}, in the order of levels 5, 10, ... 80. Halls of areas 3 and 6 run along Y, the rest along X.
	private static final int[][] HALLS =
	{
		{-112368, -110816, -181968, -181072}, // 1/8 (the old single hall)
		{-112368, -110816, -181008, -180112}, // 1/6
		{-112368, -110816, -179136, -178240}, // 2/8
		{-112368, -110816, -178192, -177296}, // 2/6
		{-118784, -117248, -179136, -178240}, // 4/8
		{-118784, -117248, -180096, -179200}, // 4/6
		{-118784, -117248, -181968, -181072}, // 5/8
		{-118784, -117248, -182912, -182016}, // 5/6
		{-115248, -114352, -176208, -174672}, // 3/8
		{-116208, -115312, -176208, -174672}, // 3/6
		{-115248, -114352, -185536, -184000}, // 6/8
		{-114304, -113408, -185536, -184000}, // 6/6
		{-114032, -112496, -181968, -181072}, // 1/5
		{-114032, -112496, -179136, -178240}, // 2/5
		{-117104, -115568, -179136, -178240}, // 4/5
		{-117104, -115568, -181968, -181072}, // 5/5
	};
	private static final int HALL_Z = -6752;
	private static final Map<Integer, List<Location>> WALKABLE_SLOTS = new ConcurrentHashMap<>();
	private static final int[][] HALL_DIRECTIONS =
	{
		{1, 0, Cell.NSWE_EAST, Cell.NSWE_WEST},
		{-1, 0, Cell.NSWE_WEST, Cell.NSWE_EAST},
		{0, 1, Cell.NSWE_SOUTH, Cell.NSWE_NORTH},
		{0, -1, Cell.NSWE_NORTH, Cell.NSWE_SOUTH},
	};

	private record HallCell(int x, int y, int z)
	{
	}
	
	private static int[] hallFor(int level)
	{
		return HALLS[Math.max(0, Math.min(HALLS.length - 1, (level / 5) - 1))];
	}
	
	/** A point of a hall in its own axes: along = from the entry wall down the long side, across = from the side wall. */
	private static Location hallPoint(int[] hall, int along, int across)
	{
		final boolean alongX = (hall[1] - hall[0]) >= (hall[3] - hall[2]);
		return alongX ? new Location(hall[0] + along, hall[2] + across, HALL_Z) : new Location(hall[0] + across, hall[2] + along, HALL_Z);
	}
	
	private static Location entryPoint(int level)
	{
		final int[] hall = hallFor(level);
		final boolean alongX = (hall[1] - hall[0]) >= (hall[3] - hall[2]);
		return hallPoint(hall, 168, (alongX ? (hall[3] - hall[2]) : (hall[1] - hall[0])) / 2);
	}

	private static List<Location> collectWalkableSlots(int level)
	{
		final GeoEngine geo = GeoEngine.getInstance();
		final int[] hall = hallFor(level);
		final Location entry = entryPoint(level);
		final int x = GeoEngine.getGeoX(entry.getX());
		final int y = GeoEngine.getGeoY(entry.getY());
		if (!geo.hasGeoPos(x, y))
		{
			return List.of();
		}

		final HallCell start = new HallCell(x, y, geo.getNearestZ(x, y, HALL_Z));
		final ArrayDeque<HallCell> frontier = new ArrayDeque<>();
		final Set<HallCell> visited = new HashSet<>();
		final List<Location> slots = new ArrayList<>();
		frontier.add(start);
		visited.add(start);
		while (!frontier.isEmpty())
		{
			final HallCell cell = frontier.removeFirst();
			final int worldX = GeoEngine.getWorldX(cell.x());
			final int worldY = GeoEngine.getWorldY(cell.y());
			if ((worldX >= (hall[0] + 32)) && (worldX <= (hall[1] - 32))
				&& (worldY >= (hall[2] + 32)) && (worldY <= (hall[3] - 32))
				&& geo.checkNearestNswe(cell.x(), cell.y(), cell.z(), Cell.NSWE_ALL))
			{
				slots.add(new Location(worldX, worldY, cell.z()));
			}
			for (int[] direction : HALL_DIRECTIONS)
			{
				if (!geo.checkNearestNswe(cell.x(), cell.y(), cell.z(), direction[2]))
				{
					continue;
				}
				final int nextX = cell.x() + direction[0];
				final int nextY = cell.y() + direction[1];
				final int nextWorldX = GeoEngine.getWorldX(nextX);
				final int nextWorldY = GeoEngine.getWorldY(nextY);
				if ((nextWorldX < hall[0]) || (nextWorldX >= hall[1]) || (nextWorldY < hall[2]) || (nextWorldY >= hall[3]) || !geo.hasGeoPos(nextX, nextY))
				{
					continue;
				}
				final int nextZ = geo.getNearestZ(nextX, nextY, cell.z());
				final HallCell next = new HallCell(nextX, nextY, nextZ);
				if ((Math.abs(nextZ - cell.z()) <= 40) && (Math.abs(nextZ - HALL_Z) <= 80)
					&& geo.checkNearestNswe(nextX, nextY, nextZ, direction[3]) && visited.add(next))
				{
					frontier.addLast(next);
				}
			}
		}
		return slots;
	}

	private static Location nearestWalkableSlot(List<Location> slots, Location desired)
	{
		Location nearest = null;
		int distance = Integer.MAX_VALUE;
		for (Location slot : slots)
		{
			final int x = slot.getX() - desired.getX();
			final int y = slot.getY() - desired.getY();
			final int squared = (x * x) + (y * y);
			if (squared < distance)
			{
				nearest = slot;
				distance = squared;
			}
		}
		return nearest;
	}

	private static final Location RETURN_FALLBACK = new Location(83400, 148600, -3405);
	
	private static Location safeReturnLocation(Location loc)
	{
		if ((loc == null) || ((loc.getX() < -105000) && (loc.getY() < -175000)))
		{
			return RETURN_FALLBACK;
		}
		return loc;
	}
	
	private static void onMobKill(OnAttackableKill event)
	{
		final Attackable target = event.getTarget();
		final Player killer = event.getAttacker();
		if ((target == null) || (killer == null) || (target.getInstanceId() <= 0))
		{
			return;
		}
		
		final FarmWorld world = ACTIVE_WORLDS.get(target.getInstanceId());
		if (world == null)
		{
			return;
		}
		
		final Location slot = world.mobSlots.remove(target.getObjectId());
		if ((slot != null) && (System.currentTimeMillis() < world.endTime))
		{
			if ((world.difficulty == Difficulty.MEGA_HARD) && (Rnd.get(100) < MEGA_HARD_SPLIT_CHANCE) && tryReserveExtraSlot(world))
			{
				final ScheduledFuture<?>[] ref = new ScheduledFuture<?>[1];
				final ScheduledFuture<?> f = ThreadPool.schedule(() ->
				{
					world.respawnTasks.remove(ref[0]);
					if (!ACTIVE_WORLDS.containsKey(world.getInstanceId()) || (System.currentTimeMillis() >= world.endTime))
					{
						return;
					}
					final Instance inst = InstanceManager.getInstance().getInstance(world.getInstanceId());
					if (inst != null)
					{
						for (int i = 0; i < 2; i++)
						{
							if (!spawnRandomMobAtSlot(inst, world, jitteredWalkableSlot(world.level, slot)))
							{
								world.activeSlots.decrementAndGet();
							}
						}
					}
				}, MEGA_HARD_SPLIT_DELAY_MS);
				ref[0] = f;
				world.respawnTasks.add(f);
			}
			else
			{
				final ScheduledFuture<?>[] ref = new ScheduledFuture<?>[1];
				final ScheduledFuture<?> f = ThreadPool.schedule(() ->
				{
					world.respawnTasks.remove(ref[0]);
					if (!ACTIVE_WORLDS.containsKey(world.getInstanceId()) || (System.currentTimeMillis() >= world.endTime))
					{
						return;
					}
					final Instance inst = InstanceManager.getInstance().getInstance(world.getInstanceId());
					if (inst != null)
					{
						if (!spawnRandomMobAtSlot(inst, world, slot) && (world.difficulty == Difficulty.MEGA_HARD))
						{
							world.activeSlots.decrementAndGet();
						}
					}
				}, world.difficulty.respawnSec * 1000L);
				ref[0] = f;
				world.respawnTasks.add(f);
			}
		}
		
		final int ssId;
		final int bssId;
		if (world.level < 20)
		{
			ssId = 1835;
			bssId = 3947;
		}
		else if (world.level < 40)
		{
			ssId = 1463;
			bssId = 3948;
		}
		else if (world.level < 52)
		{
			ssId = 1464;
			bssId = 3949;
		}
		else if (world.level < 61)
		{
			ssId = 1465;
			bssId = 3950;
		}
		else if (world.level < 76)
		{
			ssId = 1466;
			bssId = 3951;
		}
		else
		{
			ssId = 1467;
			bssId = 3952;
		}
		final int ssCount = Rnd.get(1, 5);
		final int bssCount = Rnd.get(1, 5);
		
		final ItemHolder ssDrop = new ItemHolder(ssId, ssCount);
		final ItemHolder bssDrop = new ItemHolder(bssId, bssCount);
		if (PlayerConfig.AUTO_LOOT)
		{
			killer.doAutoLoot(target, ssDrop);
			killer.doAutoLoot(target, bssDrop);
		}
		else
		{
			target.dropItem(killer, ssDrop);
			target.dropItem(killer, bssDrop);
		}
		
		final int extra = world.currentMultiplier() - 1;
		if (extra > 0)
		{
			final long bonusExp = (long) (target.getExpReward(killer.getLevel()) * extra);
			final long bonusSp = (long) (target.getSpReward(killer.getLevel()) * extra);
			if ((bonusExp > 0L) || (bonusSp > 0L))
			{
				final Party party = killer.getParty();
				if (party != null)
				{
					final List<Player> recipients = new ArrayList<>();
					for (Player member : party.getMembers())
					{
						if ((member != null) && member.isOnline() && !member.isDead() && (member.getInstanceId() == world.getInstanceId()) && member.isInsideRadius3D(target, 1500))
						{
							recipients.add(member);
						}
					}
					if (recipients.isEmpty())
					{
						killer.addExpAndSp(bonusExp, bonusSp);
					}
					else
					{
						final double shareExp = (double) bonusExp / recipients.size();
						final double shareSp = (double) bonusSp / recipients.size();
						for (Player member : recipients)
						{
							member.addExpAndSp(shareExp, shareSp);
						}
					}
				}
				else
				{
					killer.addExpAndSp(bonusExp, bonusSp);
				}
			}
			
			final int bonusAdena = rollBonusAdena(target.getTemplate(), extra);
			if (bonusAdena > 0)
			{
				final ItemHolder adenaDrop = new ItemHolder(57, bonusAdena);
				if (PlayerConfig.AUTO_LOOT)
				{
					killer.doAutoLoot(target, adenaDrop);
				}
				else
				{
					target.dropItem(killer, adenaDrop);
				}
			}
		}
	}
	
	private static int rollBonusAdena(NpcTemplate tpl, int extra)
	{
		if (tpl == null)
		{
			return 0;
		}
		DropHolder adenaHolder = null;
		final List<DropGroupHolder> groups = tpl.getDropGroups();
		if (groups != null)
		{
			for (DropGroupHolder g : groups)
			{
				for (DropHolder dh : g.getDropList())
				{
					if (dh.getItemId() == 57)
					{
						adenaHolder = dh;
						break;
					}
				}
				if (adenaHolder != null)
				{
					break;
				}
			}
		}
		if ((adenaHolder == null) && (tpl.getDropList() != null))
		{
			for (DropHolder dh : tpl.getDropList())
			{
				if (dh.getItemId() == 57)
				{
					adenaHolder = dh;
					break;
				}
			}
		}
		if (adenaHolder == null)
		{
			return 0;
		}
		final int min = Math.max(1, adenaHolder.getMin());
		final int max = Math.max(min, adenaHolder.getMax());
		final int base = (min == max) ? min : Rnd.get(min, max);
		final float adenaRate = RatesConfig.RATE_DROP_AMOUNT_BY_ID.getOrDefault(57, Float.valueOf(1f)).floatValue();
		final long total = Math.round((double) base * adenaRate * extra);
		return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, total));
	}
	
	public FarmInstance()
	{
		Containers.Monsters().addListener(new ConsumerEventListener(Containers.Monsters(), EventType.ON_ATTACKABLE_KILL, (Consumer<OnAttackableKill>) FarmInstance::onMobKill, this));
		// The open world has no monsters: solo AI bots farm in shared bot rooms, one per room level.
		AiBotManager.SOLO_FARM_HOOK = FarmInstance::farmBotInRoom;
	}
	
	/** Owner id of the shared rooms where solo AI bots farm. */
	private static final int BOT_ROOM_OWNER = 0;
	/** Bots per shared room: a room has 10 mobs on Izi. */
	private static final int BOTS_PER_ROOM = 6;
	/** Live shared bot rooms per room level. */
	private static final Map<Integer, List<FarmWorld>> BOT_WORLDS = new ConcurrentHashMap<>();
	
	private static RoomConfig roomForLevel(int level)
	{
		RoomConfig best = null;
		for (RoomConfig cfg : ROOM_CONFIGS.values())
		{
			if ((level >= cfg.minLevel) && (level <= cfg.maxLevel))
			{
				return cfg;
			}
			if ((best == null) || (Math.abs(cfg.level - level) < Math.abs(best.level - level)))
			{
				best = cfg;
			}
		}
		return best;
	}
	
	private static FarmWorld createWorld(int ownerId, RoomConfig cfg, Difficulty difficulty, Location exit)
	{
		final Instance instance = InstanceManager.getInstance().createDynamicInstance(0);
		if (instance == null)
		{
			return null;
		}
		instance.setAllowSummon(false);
		instance.setPvP(false);
		instance.setExitLoc(exit);
		instance.setEmptyDestroyTime(EMPTY_DESTROY_MS);
		instance.setDuration(DURATION_MS);
		final FarmWorld world = new FarmWorld(ownerId, cfg, difficulty, System.currentTimeMillis() + DURATION_MS);
		world.setInstance(instance);
		InstanceManager.getInstance().addWorld(world);
		ACTIVE_WORLDS.put(instance.getId(), world);
		spawnRoomMobs(instance, world, cfg, difficulty);
		if (difficulty == Difficulty.MEGA_HARD)
		{
			world.stageTask = ThreadPool.scheduleAtFixedRate(() -> escalateMegaHardWorld(world), MEGA_HARD_STAGE_MS, MEGA_HARD_STAGE_MS);
		}
		world.cleanupTask = ThreadPool.schedule(() -> destroyWorld(world), DURATION_MS - 1000L);
		return world;
	}
	
	/**
	 * Keeps a solo AI bot farming in the shared bot room of its level.
	 * @param bot the bot (not in a party led by a real player)
	 * @return true when the bot is in its room or on the way there
	 */
	private static boolean farmBotInRoom(Player bot)
	{
		if (bot.isInDuel() || bot.isInOlympiadMode())
		{
			return false;
		}
		final RoomConfig cfg = roomForLevel(bot.getLevel());
		if (cfg == null)
		{
			return false;
		}
		
		final long now = System.currentTimeMillis();
		final List<FarmWorld> rooms = BOT_WORLDS.computeIfAbsent(cfg.level, k -> new java.util.concurrent.CopyOnWriteArrayList<>());
		rooms.removeIf(w -> !ACTIVE_WORLDS.containsKey(w.getInstanceId()) || (InstanceManager.getInstance().getInstance(w.getInstanceId()) == null));
		for (FarmWorld w : rooms)
		{
			if (bot.getInstanceId() == w.getInstanceId())
			{
				if (now < (w.endTime - 60000L))
				{
					// Inside: pull back a bot that wandered off the hall.
					if (!bot.isInCombat() && (bot.calculateDistance2D(entryPoint(cfg.level)) > 1800))
					{
						bot.teleToLocation(entryPoint(cfg.level), w.getInstanceId(), 40);
						bot.onTeleported();
					}
					return true;
				}
			}
		}
		if (bot.isInCombat() || bot.isCastingNow())
		{
			return true;
		}
		
		FarmWorld world = null;
		synchronized (BOT_WORLDS)
		{
			for (FarmWorld w : rooms)
			{
				final Instance inst = InstanceManager.getInstance().getInstance(w.getInstanceId());
				if ((inst != null) && (now < (w.endTime - 120000L)) && (inst.getPlayers().size() < BOTS_PER_ROOM))
				{
					world = w;
					break;
				}
			}
			if (world == null)
			{
				world = createWorld(BOT_ROOM_OWNER, cfg, Difficulty.EASY, RETURN_FALLBACK);
				if (world == null)
				{
					return false;
				}
				rooms.add(world);
			}
		}
		teleportMemberIntoRoom(bot, world, RETURN_FALLBACK, "Farm Instance Lv." + cfg.level);
		return true;
	}
	
	private enum Difficulty
	{
		EASY("Izi", 5, 2, 20, 2, 10, 30, "5CE19A"),
		NORMAL("Normal", 5, 4, 17, 4, 12, 20, "E2C285"),
		HARD("Hard", 6, 5, 15, 8, 16, 10, "E06C75"),
		MEGA_HARD("Mega Hard", 5, 2, 12, 1, 0, 10, "FF5277");
		
		final String label;
		final int cols;
		final int rows;
		final int respawnSec;
		final int multiplier;
		/** Level of skill 4408 (HP Increase) that equals the multiplier. */
		final int hpSkillLevel;
		final int championChance;
		final String color;
		
		Difficulty(String label, int cols, int rows, int respawnSec, int multiplier, int hpSkillLevel, int championChance, String color)
		{
			this.label = label;
			this.cols = cols;
			this.rows = rows;
			this.respawnSec = respawnSec;
			this.multiplier = multiplier;
			this.hpSkillLevel = hpSkillLevel;
			this.championChance = championChance;
			this.color = color;
		}
		
		int totalMobs()
		{
			return cols * rows;
		}
		
		String badge()
		{
			return label.toUpperCase() + " x" + multiplier;
		}
		
		static int hpSkillLevelForMultiplier(int mult)
		{
			return (mult <= 1) ? 0 : Math.min(20, 8 + mult);
		}
		
		static Difficulty parse(String value)
		{
			if ("mega_hard".equalsIgnoreCase(value) || "megahard".equalsIgnoreCase(value) || "mega".equalsIgnoreCase(value) || "mega-hard".equalsIgnoreCase(value))
			{
				return MEGA_HARD;
			}
			if ("hard".equalsIgnoreCase(value))
			{
				return HARD;
			}
			return ("easy".equalsIgnoreCase(value) || "izi".equalsIgnoreCase(value)) ? EASY : NORMAL;
		}
	}
	
	private static final Map<Integer, RoomConfig> ROOM_CONFIGS = new LinkedHashMap<>();
	private static final Map<Integer, List<Integer>> MOB_POOLS = new ConcurrentHashMap<>();
	private static final Map<Integer, List<Integer>> MELEE_MOB_POOLS = new ConcurrentHashMap<>();
	static
	{
		ROOM_CONFIGS.put(5, new RoomConfig(5, 1, 7, "Lv.1-7 Wilds"));
		ROOM_CONFIGS.put(10, new RoomConfig(10, 8, 12, "Lv.8-12 Outskirts"));
		ROOM_CONFIGS.put(15, new RoomConfig(15, 13, 17, "Lv.13-17 Borderlands"));
		ROOM_CONFIGS.put(20, new RoomConfig(20, 18, 22, "Lv.18-22 Gludio"));
		ROOM_CONFIGS.put(25, new RoomConfig(25, 23, 27, "Lv.23-27 Dion"));
		ROOM_CONFIGS.put(30, new RoomConfig(30, 28, 32, "Lv.28-32 Cruma"));
		ROOM_CONFIGS.put(35, new RoomConfig(35, 33, 37, "Lv.33-37 Execution"));
		ROOM_CONFIGS.put(40, new RoomConfig(40, 38, 42, "Lv.38-42 Hardin"));
		ROOM_CONFIGS.put(45, new RoomConfig(45, 43, 47, "Lv.43-47 Alligator"));
		ROOM_CONFIGS.put(50, new RoomConfig(50, 48, 52, "Lv.48-52 Enchanted"));
		ROOM_CONFIGS.put(55, new RoomConfig(55, 53, 57, "Lv.53-57 Forsaken"));
		ROOM_CONFIGS.put(60, new RoomConfig(60, 58, 62, "Lv.58-62 Valley"));
		ROOM_CONFIGS.put(65, new RoomConfig(65, 63, 67, "Lv.63-67 Saints"));
		ROOM_CONFIGS.put(70, new RoomConfig(70, 68, 72, "Lv.68-72 Hot Springs"));
		ROOM_CONFIGS.put(75, new RoomConfig(75, 73, 77, "Lv.73-77 Ketra/Varka"));
		ROOM_CONFIGS.put(80, new RoomConfig(80, 78, 82, "Lv.78-82 Endgame"));
	}
	
	private static final Map<Integer, FarmWorld> ACTIVE_WORLDS = new ConcurrentHashMap<>();
	
	private static final class RoomConfig
	{
		final int level;
		final int minLevel;
		final int maxLevel;
		final String label;
		
		RoomConfig(int level, int minLevel, int maxLevel, String label)
		{
			this.level = level;
			this.minLevel = minLevel;
			this.maxLevel = maxLevel;
			this.label = label;
		}
	}
	
	private static boolean isMeleeOnlyTemplate(NpcTemplate tpl)
	{
		if ((tpl == null) || (tpl.getAIType() != AIType.FIGHTER) || (tpl.getBaseAttackType() == WeaponType.BOW) || (tpl.getBaseAttackRange() > 100))
		{
			return false;
		}
		final Map<Integer, Skill> skills = tpl.getSkills();
		if (skills != null)
		{
			for (Skill s : skills.values())
			{
				if ((s != null) && s.isActive() && (s.getCastRange() >= 300))
				{
					return false;
				}
			}
		}
		return true;
	}
	
	private static List<Integer> getMobPool(RoomConfig cfg, Difficulty difficulty)
	{
		if (difficulty != Difficulty.MEGA_HARD)
		{
			return getMobPool(cfg);
		}
		return MELEE_MOB_POOLS.computeIfAbsent(cfg.level, k ->
		{
			final List<Integer> ids = new ArrayList<>();
			for (NpcTemplate tpl : NpcData.getInstance().getTemplates(t ->
				(t != null)
					&& "Monster".equals(t.getType())
					&& (t.getId() >= 20000) && (t.getId() < 23000)
					&& (t.getLevel() >= cfg.minLevel) && (t.getLevel() <= cfg.maxLevel)
					&& !t.isQuestMonster() && !t.isUndying()
					&& (t.getExp() > 0) && (t.getBaseHpMax() > 0) && (t.getBaseHpMax() < 150000)
					&& isMeleeOnlyTemplate(t)))
			{
				ids.add(tpl.getId());
			}
			if (ids.isEmpty())
			{
				for (NpcTemplate tpl : NpcData.getInstance().getTemplates(t ->
					(t != null)
						&& "Monster".equals(t.getType())
						&& (t.getId() >= 20000) && (t.getId() < 23000)
						&& (t.getLevel() >= Math.max(1, cfg.minLevel - 5)) && (t.getLevel() <= (cfg.maxLevel + 5))
						&& !t.isQuestMonster() && !t.isUndying()
						&& (t.getExp() > 0) && (t.getBaseHpMax() > 0) && (t.getBaseHpMax() < 150000)
						&& isMeleeOnlyTemplate(t)))
				{
					ids.add(tpl.getId());
				}
			}
			if (ids.isEmpty())
			{
				return getMobPool(cfg);
			}
			LOGGER.info("FarmInstance: Room Lv." + cfg.level + " (" + cfg.minLevel + "-" + cfg.maxLevel + ", MEGA_HARD melee-only) loaded " + ids.size() + " distinct melee monster templates.");
			return ids;
		});
	}
	
	private static List<Integer> getMobPool(RoomConfig cfg)
	{
		return MOB_POOLS.computeIfAbsent(cfg.level, k ->
		{
			final List<Integer> ids = new ArrayList<>();
			for (NpcTemplate tpl : NpcData.getInstance().getTemplates(t ->
				(t != null)
					&& "Monster".equals(t.getType())
					&& (t.getId() >= 20000) && (t.getId() < 23000)
					&& (t.getLevel() >= cfg.minLevel) && (t.getLevel() <= cfg.maxLevel)
					&& !t.isQuestMonster() && !t.isUndying()
					&& (t.getExp() > 0) && (t.getBaseHpMax() > 0) && (t.getBaseHpMax() < 150000)))
			{
				ids.add(tpl.getId());
			}
			if (ids.isEmpty())
			{
				for (NpcTemplate tpl : NpcData.getInstance().getTemplates(t ->
					(t != null)
						&& "Monster".equals(t.getType())
						&& (t.getId() >= 20000) && (t.getId() < 23000)
						&& (t.getLevel() >= Math.max(1, cfg.minLevel - 5)) && (t.getLevel() <= (cfg.maxLevel + 5))
						&& !t.isQuestMonster() && !t.isUndying()
						&& (t.getExp() > 0) && (t.getBaseHpMax() > 0) && (t.getBaseHpMax() < 150000)))
				{
					ids.add(tpl.getId());
				}
			}
			LOGGER.info("FarmInstance: Room Lv." + cfg.level + " (" + cfg.minLevel + "-" + cfg.maxLevel + ") loaded " + ids.size() + " distinct random monster templates.");
			return ids;
		});
	}
	
	private static final class FarmWorld extends InstanceWorld
	{
		final int ownerId;
		final int level;
		final RoomConfig config;
		final Difficulty difficulty;
		final long startTime;
		final long endTime;
		volatile int currentMultiplier;
		final AtomicInteger activeSlots = new AtomicInteger(0);
		final List<Spawn> spawns;
		final Map<Integer, Location> mobSlots = new ConcurrentHashMap<>();
		final Set<ScheduledFuture<?>> respawnTasks = ConcurrentHashMap.newKeySet();
		final Map<Integer, Location> returnLocations = new ConcurrentHashMap<>();
		ScheduledFuture<?> stageTask;
		ScheduledFuture<?> cleanupTask;
		
		FarmWorld(int ownerId, RoomConfig config, Difficulty difficulty, long endTime)
		{
			this.ownerId = ownerId;
			this.level = config.level;
			this.config = config;
			this.difficulty = difficulty;
			startTime = System.currentTimeMillis();
			this.endTime = endTime;
			currentMultiplier = difficulty.multiplier;
			spawns = new ArrayList<>(difficulty.totalMobs());
		}
		
		int currentMultiplier()
		{
			if (difficulty != Difficulty.MEGA_HARD)
			{
				return difficulty.multiplier;
			}
			return Math.max(1, 1 + (int) ((System.currentTimeMillis() - startTime) / MEGA_HARD_STAGE_MS));
		}
		
		int maxMobs()
		{
			return (difficulty == Difficulty.MEGA_HARD) ? MEGA_HARD_MAX_MOBS : difficulty.totalMobs();
		}
	}
	
	@Override
	public boolean onCommand(String command, Player player, String params)
	{
		if (player == null)
		{
			return false;
		}
		
		final String trimmed = (params == null) ? "" : params.trim();
		if (!trimmed.isEmpty())
		{
			final String[] args = trimmed.split("\\s+");
			final String action = args[0].toLowerCase();
			switch (action)
			{
				case "enter":
				{
					if (args.length >= 2)
					{
						try
						{
							final int level = Integer.parseInt(args[1]);
							final Difficulty diff = Difficulty.parse((args.length >= 3) ? args[2] : null);
							handleEnter(player, level, diff);
							return true;
						}
						catch (NumberFormatException ignored)
						{
						}
					}
					break;
				}
				case "rejoin":
				{
					handleRejoin(player);
					return true;
				}
				case "pull":
				{
					handlePull(player);
					return true;
				}
				case "exit":
				{
					handleExit(player);
					return true;
				}
				case "close":
				{
					handleClose(player);
					return true;
				}
				case "all":
				{
					showHtml(player, true);
					return true;
				}
			}
		}
		
		showHtml(player, false);
		return true;
	}
	
	private void handleEnter(Player player, int level, Difficulty difficulty)
	{
		final RoomConfig cfg = ROOM_CONFIGS.get(level);
		if (cfg == null)
		{
			player.sendMessage("Invalid farm instance level. Choose 5 to 80 (step 5).");
			showHtml(player, false);
			return;
		}
		
		if (!canEnter(player, true))
		{
			return;
		}
		
		final FarmWorld existing = findWorldForPlayer(player);
		if (existing != null)
		{
			player.sendMessage("You or your party already have an active Lv." + existing.level + " [" + existing.difficulty.label + "] Farm Instance. Use Rejoin or Close Room first.");
			showHtml(player, false);
			return;
		}
		
		final Party party = player.getParty();
		if ((party != null) && !party.isLeader(player))
		{
			player.sendMessage("Only the Party Leader can start a new Farm Instance.");
			showHtml(player, false);
			return;
		}
		
		final Instance instance = InstanceManager.getInstance().createDynamicInstance(0);
		if (instance == null)
		{
			player.sendMessage("Could not create Farm Instance. Try again.");
			return;
		}
		
		final Location ownerReturn = safeReturnLocation(new Location(player.getX(), player.getY(), player.getZ()));
		instance.setAllowSummon(false);
		instance.setPvP(false);
		instance.setExitLoc(ownerReturn);
		instance.setEmptyDestroyTime(EMPTY_DESTROY_MS);
		instance.setDuration(DURATION_MS);
		
		final long endTime = System.currentTimeMillis() + DURATION_MS;
		final FarmWorld world = new FarmWorld(player.getObjectId(), cfg, difficulty, endTime);
		world.setInstance(instance);
		InstanceManager.getInstance().addWorld(world);
		ACTIVE_WORLDS.put(instance.getId(), world);
		
		spawnRoomMobs(instance, world, cfg, difficulty);
		if (difficulty == Difficulty.MEGA_HARD)
		{
			world.stageTask = ThreadPool.scheduleAtFixedRate(() -> escalateMegaHardWorld(world), MEGA_HARD_STAGE_MS, MEGA_HARD_STAGE_MS);
		}
		
		world.cleanupTask = ThreadPool.schedule(() -> destroyWorld(world), DURATION_MS - 1000L);
		
		final String modeBadge = difficulty.badge();
		final String banner = (difficulty == Difficulty.MEGA_HARD)
			? ("Farm Instance Lv." + cfg.level + " [MEGA HARD x1->x6] (" + DURATION_MINUTES + " min | 10->200 mobs | 30% split)")
			: ("Farm Instance Lv." + cfg.level + " [" + modeBadge + "] (" + DURATION_MINUTES + " min | " + difficulty.totalMobs() + " mobs | " + difficulty.respawnSec + "s respawn)");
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
		final FarmWorld world = findWorldForPlayer(player);
		if (world == null)
		{
			player.sendMessage("No active Farm Instance found.");
			showHtml(player, false);
			return;
		}
		
		if (!canEnter(player, true))
		{
			return;
		}
		
		final String modeBadge = world.difficulty.badge();
		final String banner = "Rejoined Farm Instance Lv." + world.level + " [" + modeBadge + "]";
		final Location fallback = safeReturnLocation(new Location(player.getX(), player.getY(), player.getZ()));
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
		final FarmWorld world = findWorldForPlayer(player);
		if (world == null)
		{
			player.sendMessage("No active Farm Instance found.");
			showHtml(player, false);
			return;
		}
		
		final Party party = player.getParty();
		if (party == null)
		{
			player.sendMessage("You are not in a party.");
			showHtml(player, false);
			return;
		}
		
		final String modeBadge = world.difficulty.badge();
		final String banner = "Farm Instance Lv." + world.level + " [" + modeBadge + "]";
		final Location fallback = safeReturnLocation(world.returnLocations.getOrDefault(player.getObjectId(), RETURN_FALLBACK));
		int pulled = 0;
		for (Player member : party.getMembers())
		{
			if ((member != null) && (member.getInstanceId() != world.getInstanceId()))
			{
				teleportMemberIntoRoom(member, world, fallback, banner);
				pulled++;
			}
		}
		player.sendMessage(pulled > 0 ? ("Pulled " + pulled + " party member(s) into the instance.") : "All party members are already inside the instance.");
		showHtml(player, false);
	}
	
	private static void teleportMemberIntoRoom(Player member, FarmWorld world, Location fallbackReturn, String banner)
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
		
		final Location retLoc = safeReturnLocation((member.getInstanceId() == 0) ? new Location(member.getX(), member.getY(), member.getZ()) : fallbackReturn);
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
		member.teleToLocation(entryPoint(world.level), world.getInstanceId(), 40);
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
			player.sendMessage("You are not inside an instance.");
			showHtml(player, false);
			return;
		}
		
		final FarmWorld world = ACTIVE_WORLDS.get(instId);
		final Location exitLoc = safeReturnLocation((world != null) ? world.returnLocations.getOrDefault(player.getObjectId(), RETURN_FALLBACK) : RETURN_FALLBACK);
		player.teleToLocation(exitLoc, 0, 20);
		player.sendMessage("You exited the Farm Instance. You can rejoin or close it via .instance.");
	}
	
	private void handleClose(Player player)
	{
		final List<FarmWorld> worlds = findAllWorldsForPlayer(player);
		if (worlds.isEmpty())
		{
			player.sendMessage("No active Farm Instance found.");
			showHtml(player, false);
			return;
		}
		
		final Party party = player.getParty();
		final boolean isLeader = (party != null) && party.isLeader(player);
		int closed = 0;
		for (FarmWorld world : worlds)
		{
			if (isLeader || (world.ownerId == player.getObjectId()))
			{
				destroyWorld(world);
				closed++;
			}
		}
		if (closed == 0)
		{
			player.sendMessage("Only the room owner or Party Leader can close the Farm Instance.");
			showHtml(player, false);
			return;
		}
		
		player.sendMessage("Farm Instance closed.");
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
				player.sendMessage("You cannot enter a Farm Instance right now.");
			}
			return false;
		}
		return true;
	}
	
	private static FarmWorld findWorldForPlayer(Player player)
	{
		final List<FarmWorld> worlds = findAllWorldsForPlayer(player);
		return worlds.isEmpty() ? null : worlds.get(0);
	}
	
	private static List<FarmWorld> findAllWorldsForPlayer(Player player)
	{
		// Clean stale entries first if emptyDestroyTime already removed the Instance.
		for (FarmWorld world : ACTIVE_WORLDS.values())
		{
			if ((InstanceManager.getInstance().getInstance(world.getInstanceId()) == null) || (System.currentTimeMillis() >= world.endTime))
			{
				stopSpawns(world);
				ACTIVE_WORLDS.remove(world.getInstanceId());
			}
		}
		
		final Set<FarmWorld> found = new LinkedHashSet<>();
		final int currentInstId = player.getInstanceId();
		if ((currentInstId > 0) && ACTIVE_WORLDS.containsKey(currentInstId) && (ACTIVE_WORLDS.get(currentInstId).ownerId != BOT_ROOM_OWNER))
		{
			found.add(ACTIVE_WORLDS.get(currentInstId));
		}
		
		for (FarmWorld world : ACTIVE_WORLDS.values())
		{
			if ((world.ownerId != BOT_ROOM_OWNER) && ((world.ownerId == player.getObjectId()) || world.isAllowed(player)))
			{
				found.add(world);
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
				for (FarmWorld world : ACTIVE_WORLDS.values())
				{
					if ((world.ownerId != BOT_ROOM_OWNER) && ((world.ownerId == member.getObjectId()) || world.isAllowed(member)))
					{
						found.add(world);
					}
				}
			}
		}
		
		return new ArrayList<>(found);
	}
	
	private static boolean tryReserveExtraSlot(FarmWorld world)
	{
		while (true)
		{
			final int cur = world.activeSlots.get();
			if (cur >= MEGA_HARD_MAX_MOBS)
			{
				return false;
			}
			if (world.activeSlots.compareAndSet(cur, cur + 1))
			{
				return true;
			}
		}
	}
	
	private static Location jitteredWalkableSlot(int level, Location base)
	{
		final List<Location> walkable = WALKABLE_SLOTS.computeIfAbsent(level, FarmInstance::collectWalkableSlots);
		if (walkable.isEmpty())
		{
			return base;
		}
		final Location desired = new Location(base.getX() + Rnd.get(-90, 90), base.getY() + Rnd.get(-90, 90), base.getZ());
		return nearestWalkableSlot(walkable, desired);
	}
	
	private static void escalateMegaHardWorld(FarmWorld world)
	{
		if ((world == null) || !ACTIVE_WORLDS.containsKey(world.getInstanceId()) || (System.currentTimeMillis() >= world.endTime))
		{
			return;
		}
		final Instance inst = InstanceManager.getInstance().getInstance(world.getInstanceId());
		if (inst == null)
		{
			return;
		}
		final int mult = world.currentMultiplier();
		world.currentMultiplier = mult;
		final int hpLvl = Difficulty.hpSkillLevelForMultiplier(mult);
		final Skill hpBoost = (hpLvl > 0) ? SkillData.getInstance().getSkill(4408, hpLvl) : null;
		for (Npc npc : inst.getNpcs())
		{
			if ((npc == null) || npc.isDead() || !npc.isAttackable())
			{
				continue;
			}
			final double ratio = Math.min(1.0, Math.max(0.01, npc.getCurrentHp() / Math.max(1.0, npc.getMaxHp())));
			if (hpBoost != null)
			{
				npc.addSkill(hpBoost);
			}
			else
			{
				npc.removeSkill(4408, true);
			}
			npc.setCurrentHp(Math.max(1.0, npc.getMaxHp() * ratio));
			npc.setTitle(world.difficulty.label + " x" + mult);
			npc.broadcastInfo();
		}
		final int alive = countAliveMobs(world);
		final String msg = "Mega Hard: Mobs escalated to x" + mult + "! (" + alive + " mobs)";
		for (Integer objId : inst.getPlayers())
		{
			final Player member = World.getPlayer(objId);
			if ((member != null) && (member.getInstanceId() == world.getInstanceId()))
			{
				member.sendPacket(new ExShowScreenMessage(msg, 5000));
				member.sendMessage(msg);
			}
		}
	}
	
	private static void spawnRoomMobs(Instance instance, FarmWorld world, RoomConfig cfg, Difficulty diff)
	{
		final List<Location> walkable = WALKABLE_SLOTS.computeIfAbsent(cfg.level, FarmInstance::collectWalkableSlots);
		if (walkable.isEmpty())
		{
			LOGGER.warning("FarmInstance: No walkable spawn slots in hall level " + cfg.level);
			return;
		}
		for (int col = 0; col < diff.cols; col++)
		{
			for (int row = 0; row < diff.rows; row++)
			{
				// same grid as in the first hall: 200 past the entry, 170 apart along, 520 deep across from 123 off the wall
				final int along = 368 + (col * 170) + Rnd.get(-25, 25);
				final int across = 123 + ((row * 520) / Math.max(1, diff.rows - 1)) + Rnd.get(-25, 25);
				final Location desired = hallPoint(hallFor(cfg.level), along, across);
				if (spawnRandomMobAtSlot(instance, world, nearestWalkableSlot(walkable, desired)))
				{
					world.activeSlots.incrementAndGet();
				}
			}
		}
	}
	
	private static boolean spawnRandomMobAtSlot(Instance instance, FarmWorld world, Location slot)
	{
		final List<Integer> pool = getMobPool(world.config, world.difficulty);
		if (pool.isEmpty())
		{
			return false;
		}
		final int npcId = pool.get(Rnd.get(pool.size()));
		try
		{
			final Spawn spawn = new Spawn(npcId);
			spawn.setXYZ(slot.getX(), slot.getY(), slot.getZ());
			spawn.setAmount(1);
			spawn.setHeading(Rnd.get(65535));
			spawn.setRespawnDelay(0);
			spawn.setInstanceId(instance.getId());
			spawn.setRandomWalking(false);
			spawn.stopRespawn();
			final Npc npc = spawn.doSpawn(false);
			if (npc != null)
			{
				final int mult = world.currentMultiplier();
				world.currentMultiplier = mult;
				if (npc.isAttackable())
				{
					npc.asAttackable().setChampion(Rnd.get(100) < world.difficulty.championChance);
				}
				final int hpLvl = Difficulty.hpSkillLevelForMultiplier(mult);
				if (hpLvl > 0)
				{
					final Skill hpBoost = SkillData.getInstance().getSkill(4408, hpLvl);
					if (hpBoost != null)
					{
						npc.addSkill(hpBoost);
					}
				}
				npc.setCurrentHpMp(npc.getMaxHp(), npc.getMaxMp());
				npc.setTitle(world.difficulty.label + " x" + mult);
				npc.broadcastInfo();
				world.mobSlots.put(npc.getObjectId(), slot);
				return true;
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "FarmInstance: Failed to spawn random NPC " + npcId, e);
		}
		return false;
	}
	
	private static void stopSpawns(FarmWorld world)
	{
		if (world.stageTask != null)
		{
			world.stageTask.cancel(false);
			world.stageTask = null;
		}
		if (world.cleanupTask != null)
		{
			world.cleanupTask.cancel(false);
			world.cleanupTask = null;
		}
		for (ScheduledFuture<?> task : world.respawnTasks)
		{
			if (task != null)
			{
				task.cancel(false);
			}
		}
		world.respawnTasks.clear();
		world.mobSlots.clear();
		for (Spawn spawn : world.spawns)
		{
			if (spawn != null)
			{
				spawn.stopRespawn();
			}
		}
		world.spawns.clear();
	}
	
	private static synchronized void destroyWorld(FarmWorld world)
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
					final Location exitLoc = safeReturnLocation(world.returnLocations.getOrDefault(objId, RETURN_FALLBACK));
					member.teleToLocation(exitLoc, 0, 20);
					if (AiBotManager.getInstance().isBot(member) || (member.getClient() == null) || member.getClient().isDetached())
					{
						member.onTeleported();
					}
					member.sendMessage("Farm Instance has ended.");
				}
			}
		}
		
		InstanceManager.getInstance().destroyInstance(world.getInstanceId());
	}
	
	private void showHtml(Player player)
	{
		showHtml(player, false);
	}
	
	private void showHtml(Player player, boolean showAll)
	{
		final Party party = player.getParty();
		final FarmWorld active = findWorldForPlayer(player);
		final String modeText = (party == null) ? "<font color=\"5CE19A\">SOLO</font>" : "<font color=\"6EC1FF\">PARTY (" + party.getMemberCount() + ")</font>";
		final int pLvl = player.getLevel();
		
		final StringBuilder sb = new StringBuilder(5120);
		sb.append("<html><title>Farm Instances</title><body><center>");
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=266 align=\"center\"><img src=\"L2UI.SquareBlank\" width=1 height=2></td></tr>");
		sb.append("<tr><td fixwidth=266 align=\"center\"><font color=\"E2C285\">FARM INSTANCES (Lv.5 - Lv.80)</font></td></tr>");
		sb.append("<tr><td fixwidth=266 align=\"center\"><font color=\"8E95A5\">Izi x2:10 | Norm x4:20 | Hard x8:30 | Mega: 10->200</font></td></tr>");
		sb.append("<tr><td fixwidth=266 align=\"center\"><img src=\"L2UI.SquareGray\" width=266 height=1></td></tr>");
		sb.append("</table>");
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"12151B\"><tr>");
		sb.append("<td fixwidth=133><font color=\"8E95A5\">Mode:</font> ").append(modeText).append("</td>");
		sb.append("<td fixwidth=133 align=\"right\"><font color=\"8E95A5\">Room:</font> ");
		sb.append(active != null ? "<font color=\"" + active.difficulty.color + "\">Lv." + active.level + " " + active.difficulty.label + "</font>" : "<font color=\"8E95A5\">None</font>");
		sb.append("</td></tr></table>");
		
		if (active != null)
		{
			final long remSec = Math.max(0L, (active.endTime - System.currentTimeMillis()) / 1000L);
			final String timeStr = String.format("%02d:%02d", remSec / 60L, remSec % 60L);
			final int alive = countAliveMobs(active);
			final boolean inside = player.getInstanceId() == active.getInstanceId();
			final boolean canClose = (active.ownerId == player.getObjectId()) || ((party != null) && party.isLeader(player));
			
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1D212B\">");
			sb.append("<tr><td fixwidth=266><font color=\"E2C285\">ACTIVE Lv.").append(active.level).append("</font> <font color=\"").append(active.difficulty.color).append("\">[").append(active.difficulty.label.toUpperCase()).append(" x").append(active.currentMultiplier()).append("]</font> <font color=\"8E95A5\">").append(timeStr).append(" | </font><font color=\"5CE19A\">").append(alive).append("/").append(active.maxMobs()).append("</font></td></tr>");
			sb.append("</table>");
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1D212B\"><tr>");
			if (inside)
			{
				sb.append("<td fixwidth=133 align=\"center\"><button value=\"Exit Room\" action=\"bypass voice .instance exit\" width=122 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
			}
			else
			{
				sb.append("<td fixwidth=133 align=\"center\"><button value=\"Rejoin Room\" action=\"bypass voice .instance rejoin\" width=122 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
			}
			sb.append("<td fixwidth=133 align=\"center\">");
			if (canClose)
			{
				sb.append("<button value=\"Close Room\" action=\"bypass voice .instance close\" width=122 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\">");
			}
			sb.append("</td></tr></table>");
			if (inside && (party != null))
			{
				sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1D212B\"><tr><td fixwidth=266 align=\"center\"><button value=\"Pull Party Members\" action=\"bypass voice .instance pull\" width=240 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td></tr></table>");
			}
		}
		
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1F242E\"><tr><td fixwidth=266><font color=\"E2C285\">").append(showAll ? "ALL ROOMS (Lv.5 - Lv.80)" : "FOR YOUR LEVEL (Lv." + pLvl + ")").append("</font></td></tr></table>");
		int row = 0;
		for (RoomConfig cfg : ROOM_CONFIGS.values())
		{
			if (!showAll && (Math.abs(cfg.level - pLvl) > 15) && ((active == null) || (active.level != cfg.level)))
			{
				continue;
			}
			final String bg = ((row++ % 2) == 0) ? "171A21" : "1D212B";
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=1 bgcolor=\"").append(bg).append("\"><tr>");
			sb.append("<td fixwidth=34><font color=\"E2C285\">Lv.").append(cfg.level).append("</font></td>");
			sb.append("<td fixwidth=68><font color=\"E6E8EC\">").append(cfg.label).append("</font></td>");
			sb.append("<td fixwidth=38 align=\"right\"><button value=\"Izi\" action=\"bypass voice .instance enter ").append(cfg.level).append(" easy\" width=36 height=20 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\"></td>");
			sb.append("<td fixwidth=44 align=\"right\"><button value=\"Norm\" action=\"bypass voice .instance enter ").append(cfg.level).append(" normal\" width=42 height=20 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\"></td>");
			sb.append("<td fixwidth=38 align=\"right\"><button value=\"Hard\" action=\"bypass voice .instance enter ").append(cfg.level).append(" hard\" width=36 height=20 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\"></td>");
			sb.append("<td fixwidth=44 align=\"right\"><button value=\"Mega\" action=\"bypass voice .instance enter ").append(cfg.level).append(" mega_hard\" width=42 height=20 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\"></td>");
			sb.append("</tr></table>");
		}
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"12151B\"><tr><td fixwidth=266 align=\"center\">");
		if (showAll)
		{
			sb.append("<button value=\"My Level\" action=\"bypass voice .instance\" width=110 height=20 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\">");
		}
		else
		{
			sb.append("<button value=\"Show All (5-80)\" action=\"bypass voice .instance all\" width=120 height=20 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\">");
		}
		sb.append("</td></tr></table>");
		sb.append("</center></body></html>");
		
		final NpcHtmlMessage html = new NpcHtmlMessage();
		html.setHtml(sb.toString());
		player.sendPacket(html);
	}
	
	private static int countAliveMobs(FarmWorld world)
	{
		final Instance inst = InstanceManager.getInstance().getInstance(world.getInstanceId());
		if (inst == null)
		{
			return 0;
		}
		int count = 0;
		for (Npc npc : inst.getNpcs())
		{
			if ((npc != null) && !npc.isDead())
			{
				count++;
			}
		}
		return count;
	}
	
	@Override
	public String[] getCommandList()
	{
		return VOICED_COMMANDS;
	}
}
