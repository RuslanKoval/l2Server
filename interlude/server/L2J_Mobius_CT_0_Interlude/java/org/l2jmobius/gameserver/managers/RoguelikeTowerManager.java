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

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.cache.HtmCache;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Attackable;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.enums.player.PrivateStoreType;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.entity.instancezone.Instance;
import org.l2jmobius.gameserver.entity.instancezone.InstanceWorld;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.spawns.Spawn;
import org.l2jmobius.gameserver.handler.CommunityBoardHandler;
import org.l2jmobius.gameserver.mechanics.events.Containers;
import org.l2jmobius.gameserver.mechanics.events.EventType;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.creature.OnCreatureDeath;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.npc.attackable.OnAttackableKill;
import org.l2jmobius.gameserver.mechanics.events.holders.actor.player.OnPlayerLogout;
import org.l2jmobius.gameserver.mechanics.events.listeners.ConsumerEventListener;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.network.serverpackets.ExShowScreenMessage;
import org.l2jmobius.gameserver.network.serverpackets.MagicSkillUse;
import org.l2jmobius.gameserver.network.serverpackets.ShowBoard;
import org.l2jmobius.gameserver.util.FormatUtil;

/**
 * 30-Floor Roguelike Tower dynamic instance with Alt+B 1-of-3 modifier draft between floors.
 */
public class RoguelikeTowerManager
{
	private static final Logger LOGGER = Logger.getLogger(RoguelikeTowerManager.class.getName());
	
	public static final int MAX_FLOORS = 30;
	private static final int DURATION_MINUTES = 45;
	private static final int DURATION_MS = DURATION_MINUTES * 60 * 1000;
	private static final long EMPTY_DESTROY_MS = 3 * 60 * 1000L;
	private static final String NAVIGATION_PATH = "data/html/CommunityBoard/Custom/navigation.html";
	public static final String VAR_BEST_FLOOR = "TOWER_BEST_FLOOR";
	
	// Dimensional Rift Large Hall (flat geodata Z=-6752).
	private static final Location ENTRY_POINT = new Location(-112200, -181520, -6752);
	private static final Location ARENA_CENTER = new Location(-111550, -181520, -6752);
	private static final Location RETURN_FALLBACK = new Location(83400, 148600, -3405);
	
	private static final int FESTIVAL_ADENA = 6673;
	
	public enum TowerModifier
	{
		GLASS_CANNON("Glass Cannon", "+40% Crit Rate, -20% Max HP", "E06C75"),
		VAMPIRIC("Vampiric Aura", "Vampiric +15% HP Drain on hit", "5CE19A"),
		AOE_CLEAVE("AoE Cleave", "Attacks splash 35% dmg to nearby foes", "E2C285"),
		BERSERK_POWER("Berserk Power", "+25% P.Atk & M.Atk, -10% P.Def", "E06C75"),
		TITAN_VITALITY("Titan Vitality", "+30% Max HP & +15% P.Def/M.Def", "6EC1FF"),
		FURY_SPEED("Fury Speed", "+20% Atk.Spd & Cast.Spd", "5CE19A"),
		EXECUTIONER("Executioner", "+30% Bonus Dmg to foes below 40% HP", "E2C285"),
		ARCANE_MIGHT("Martial & Arcane", "+20% M.Atk & +15% P.Atk", "6EC1FF"),
		LUCKY_LOOT("Treasure Hunter", "+25% Tower Reward Bonus", "E2C285"),
		THORNS("Spiked Armor", "Reflect 20% Dmg & +15% Max HP", "6EC1FF");
		
		private final String _title;
		private final String _description;
		private final String _color;
		
		TowerModifier(String title, String description, String color)
		{
			_title = title;
			_description = description;
			_color = color;
		}
		
		public String getTitle()
		{
			return _title;
		}
		
		public String getDescription()
		{
			return _description;
		}
		
		public String getColor()
		{
			return _color;
		}
	}
	
	private static final Map<Integer, int[]> MOB_POOLS = new LinkedHashMap<>();
	static
	{
		MOB_POOLS.put(5, new int[] { 20003, 20121, 20319, 20442 });
		MOB_POOLS.put(10, new int[] { 20092, 20093, 20095, 20343 });
		MOB_POOLS.put(15, new int[] { 20010, 20023, 20026, 20103 });
		MOB_POOLS.put(20, new int[] { 20048, 20049, 20050, 20203 });
		MOB_POOLS.put(25, new int[] { 20066, 20067, 20206, 20356 });
		MOB_POOLS.put(30, new int[] { 20078, 20168, 20199, 20253 });
		MOB_POOLS.put(35, new int[] { 20176, 20192, 20234, 20577 });
		MOB_POOLS.put(40, new int[] { 20135, 20148, 20167, 20213 });
		MOB_POOLS.put(45, new int[] { 20218, 20235, 20279, 20560 });
		MOB_POOLS.put(50, new int[] { 20136, 20146, 20194, 20280 });
		MOB_POOLS.put(55, new int[] { 20244, 20283, 20347, 20576 });
		MOB_POOLS.put(60, new int[] { 20651, 20809, 20810, 20852 });
		MOB_POOLS.put(65, new int[] { 20624, 20658, 20674, 20676 });
		MOB_POOLS.put(70, new int[] { 20629, 20774, 20828, 20857 });
		MOB_POOLS.put(75, new int[] { 20862, 20971, 20972, 21070 });
	}
	
	private static final class TowerWorld extends InstanceWorld
	{
		final int ownerId;
		final int baseLevel;
		final long endTime;
		int currentFloor = 1;
		int mobsRemaining = 0;
		boolean awaitingChoice = false;
		boolean finished = false;
		final List<TowerModifier> pendingChoices = new ArrayList<>(3);
		final Map<TowerModifier, Integer> activeModifiers = new EnumMap<>(TowerModifier.class);
		final Map<Integer, Location> returnLocations = new ConcurrentHashMap<>();
		final List<Npc> floorMobs = new ArrayList<>();
		long bankAdena = 0;
		int bankFa = 0;
		int bankScrolls = 0;
		ScheduledFuture<?> timeoutTask;
		
		TowerWorld(int ownerId, int baseLevel, long endTime)
		{
			this.ownerId = ownerId;
			this.baseLevel = baseLevel;
			this.endTime = endTime;
		}
	}
	
	private final Map<Integer, TowerWorld> _worlds = new ConcurrentHashMap<>();
	private final Map<Integer, TowerWorld> _playerWorld = new ConcurrentHashMap<>();
	private final ThreadLocal<Boolean> _inProc = ThreadLocal.withInitial(() -> Boolean.FALSE);
	private boolean _initialized = false;
	
	protected RoguelikeTowerManager()
	{
	}
	
	public void init()
	{
		if (_initialized)
		{
			return;
		}
		_initialized = true;
		
		Containers.Monsters().addListener(new ConsumerEventListener(Containers.Monsters(), EventType.ON_ATTACKABLE_KILL, (Consumer<OnAttackableKill>) this::onMonsterKill, this));
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_CREATURE_DEATH, (Consumer<OnCreatureDeath>) this::onPlayerDeath, this));
		Containers.Players().addListener(new ConsumerEventListener(Containers.Players(), EventType.ON_PLAYER_LOGOUT, (Consumer<OnPlayerLogout>) this::onPlayerLogout, this));
		LOGGER.info("RoguelikeTowerManager: 30-Floor Roguelike Tower initialized.");
	}
	
	public void showBoard(Player player)
	{
		if ((player == null) || AiBotManager.getInstance().isBot(player) || player.isInOfflineMode())
		{
			return;
		}
		
		final String nav = HtmCache.getInstance().getHtm(player, NAVIGATION_PATH);
		final TowerWorld world = findWorldForPlayer(player);
		final int bestFloor = player.getVariables().getInt(VAR_BEST_FLOOR, 0);
		
		final StringBuilder sb = new StringBuilder(6144);
		sb.append("<html><body><table width=600 border=0 cellspacing=0 cellpadding=0>");
		sb.append("<tr><td fixwidth=120 valign=top>").append(nav != null ? nav : "").append("</td>");
		sb.append("<td fixwidth=8><img src=\"L2UI.SquareBlank\" width=8 height=1></td>");
		sb.append("<td fixwidth=472 valign=top>");
		
		sb.append("<table width=468 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=464 align=center><font color=\"E2C285\">ROGUELIKE TOWER (30 FLOORS)</font></td></tr>");
		sb.append("<tr><td fixwidth=464 align=center><font color=\"8E95A5\">Climb 30 floors, draft 1 of 3 powerups after each floor, cash out anytime</font></td></tr>");
		sb.append("<tr><td fixwidth=464 align=center><img src=\"L2UI.SquareGray\" width=464 height=1></td></tr>");
		sb.append("</table><img src=\"L2UI.SquareBlank\" width=1 height=6>");
		
		sb.append("<table width=468 border=0 cellspacing=0 cellpadding=3 bgcolor=\"1D212B\">");
		sb.append("<tr><td fixwidth=234><font color=\"8E95A5\">Best Record:</font> <font color=\"E2C285\">Floor ").append(bestFloor).append(" / ").append(MAX_FLOORS).append("</font></td>");
		if (world != null)
		{
			final long remSec = Math.max(0L, (world.endTime - System.currentTimeMillis()) / 1000L);
			sb.append("<td fixwidth=230 align=right><font color=\"8E95A5\">Status:</font> <font color=\"5CE19A\">Floor ").append(world.currentFloor).append("/").append(MAX_FLOORS).append("</font> <font color=\"8E95A5\">(").append(String.format("%02d:%02d", remSec / 60L, remSec % 60L)).append(")</font></td></tr>");
			sb.append("<tr><td fixwidth=234><font color=\"8E95A5\">Banked Adena:</font> <font color=\"E6E8EC\">").append(FormatUtil.formatAdena(world.bankAdena)).append("</font></td>");
			sb.append("<td fixwidth=230 align=right><font color=\"8E95A5\">Banked FA / Scrolls:</font> <font color=\"E2C285\">").append(world.bankFa).append(" FA</font> <font color=\"6EC1FF\">(+").append(world.bankScrolls).append(" Scrolls)</font></td></tr>");
		}
		else
		{
			final int tier = resolveLevelTier(player.getLevel());
			sb.append("<td fixwidth=230 align=right><font color=\"8E95A5\">Your Tier:</font> <font color=\"6EC1FF\">Lv.").append(tier).append(" Scaling</font></td></tr>");
		}
		sb.append("</table><img src=\"L2UI.SquareBlank\" width=1 height=6>");
		
		if (world == null)
		{
			sb.append("<table width=468 border=0 cellspacing=0 cellpadding=4 bgcolor=\"171A21\">");
			sb.append("<tr><td fixwidth=460><font color=\"B89B67\">RULES &amp; REWARDS</font></td></tr>");
			sb.append("<tr><td fixwidth=460><font color=\"8E95A5\">- Solo or Party (Leader starts). Scaled to your current level tier.</font></td></tr>");
			sb.append("<tr><td fixwidth=460><font color=\"8E95A5\">- Every 5th floor is a Boss Champion Floor with extra Festival Adena.</font></td></tr>");
			sb.append("<tr><td fixwidth=460><font color=\"8E95A5\">- Death in the Tower yields 25% of banked rewards. Cash out early for 100%!</font></td></tr>");
			sb.append("<tr><td fixwidth=460 align=center><img src=\"L2UI.SquareBlank\" width=1 height=6></td></tr>");
			sb.append("<tr><td fixwidth=460 align=center><button value=\"Enter Roguelike Tower\" action=\"bypass _bbstower;enter\" width=180 height=26 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td></tr>");
			sb.append("</table>");
		}
		else
		{
			if (world.awaitingChoice && !world.pendingChoices.isEmpty())
			{
				sb.append("<table width=468 border=0 cellspacing=0 cellpadding=3 bgcolor=\"1F242E\">");
				sb.append("<tr><td fixwidth=460 align=center><font color=\"5CE19A\">FLOOR ").append(world.currentFloor).append(" CLEARED! CHOOSE 1 MODIFIER FOR FLOOR ").append(world.currentFloor + 1).append("</font></td></tr>");
				sb.append("</table>");
				for (int i = 0; i < world.pendingChoices.size(); i++)
				{
					final TowerModifier mod = world.pendingChoices.get(i);
					final int curStacks = world.activeModifiers.getOrDefault(mod, 0);
					final String bg = ((i % 2) == 0) ? "171A21" : "1D212B";
					sb.append("<table width=468 border=0 cellspacing=0 cellpadding=3 bgcolor=\"").append(bg).append("\"><tr>");
					sb.append("<td fixwidth=350><font color=\"").append(mod.getColor()).append("\">").append(mod.getTitle());
					if (curStacks > 0)
					{
						sb.append(" (x").append(curStacks + 1).append(")");
					}
					sb.append("</font><br1><font color=\"8E95A5\">").append(mod.getDescription()).append("</font></td>");
					sb.append("<td fixwidth=110 align=right><button value=\"Pick\" action=\"bypass _bbstower;pick;").append(i).append("\" width=96 height=24 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
					sb.append("</tr></table>");
				}
				sb.append("<img src=\"L2UI.SquareBlank\" width=1 height=6>");
			}
			else
			{
				sb.append("<table width=468 border=0 cellspacing=0 cellpadding=3 bgcolor=\"171A21\">");
				sb.append("<tr><td fixwidth=460 align=center><font color=\"E2C285\">Floor ").append(world.currentFloor).append(" in progress - Mobs left: </font><font color=\"5CE19A\">").append(world.mobsRemaining).append("</font></td></tr>");
				sb.append("</table><img src=\"L2UI.SquareBlank\" width=1 height=6>");
			}
			
			sb.append("<table width=468 border=0 cellspacing=0 cellpadding=3 bgcolor=\"171A21\">");
			sb.append("<tr><td fixwidth=460><font color=\"B89B67\">ACTIVE STACKED MODIFIERS</font></td></tr>");
			if (world.activeModifiers.isEmpty())
			{
				sb.append("<tr><td fixwidth=460><font color=\"8E95A5\">None yet - clear Floor 1 to draft your first powerup.</font></td></tr>");
			}
			else
			{
				for (Map.Entry<TowerModifier, Integer> e : world.activeModifiers.entrySet())
				{
					sb.append("<tr><td fixwidth=460><font color=\"").append(e.getKey().getColor()).append("\">").append(e.getKey().getTitle()).append(" x").append(e.getValue()).append("</font> <font color=\"8E95A5\">- ").append(e.getKey().getDescription()).append("</font></td></tr>");
				}
			}
			sb.append("</table><img src=\"L2UI.SquareBlank\" width=1 height=6>");
			
			sb.append("<table width=468 border=0 cellspacing=0 cellpadding=3 bgcolor=\"12151B\"><tr>");
			sb.append("<td fixwidth=232 align=center><button value=\"Claim Rewards &amp; Exit\" action=\"bypass _bbstower;cashout\" width=190 height=24 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
			sb.append("<td fixwidth=232 align=center><button value=\"Refresh\" action=\"bypass _bbstower\" width=140 height=24 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
			sb.append("</tr></table>");
		}
		
		sb.append("</td></tr></table></body></html>");
		
		final String html = sb.toString().replace("%online_count%", Integer.toString(World.getPlayers().size()));
		CommunityBoardHandler.separateAndSend(html, player);
	}
	
	public void startTower(Player player)
	{
		if (player == null)
		{
			return;
		}
		
		if ((player.getInstanceId() > 0) || player.isInDuel() || player.isInOlympiadMode() || player.isDead())
		{
			player.sendMessage("You cannot enter the Roguelike Tower right now.");
			showBoard(player);
			return;
		}
		
		if (findWorldForPlayer(player) != null)
		{
			player.sendMessage("You or your party already have an active Roguelike Tower run.");
			showBoard(player);
			return;
		}
		
		final Party party = player.getParty();
		if ((party != null) && !party.isLeader(player))
		{
			player.sendMessage("Only the Party Leader can start a Roguelike Tower run.");
			showBoard(player);
			return;
		}
		
		final Instance instance = InstanceManager.getInstance().createDynamicInstance(0);
		if (instance == null)
		{
			player.sendMessage("Failed to create Roguelike Tower instance.");
			return;
		}
		
		final Location ownerReturn = new Location(player.getX(), player.getY(), player.getZ());
		instance.setAllowSummon(false);
		instance.setPvP(false);
		instance.setExitLoc(ownerReturn);
		instance.setEmptyDestroyTime(EMPTY_DESTROY_MS);
		instance.setDuration(DURATION_MS);
		
		final int tier = resolveLevelTier(player.getLevel());
		final TowerWorld world = new TowerWorld(player.getObjectId(), tier, System.currentTimeMillis() + DURATION_MS);
		world.setInstance(instance);
		InstanceManager.getInstance().addWorld(world);
		_worlds.put(instance.getId(), world);
		
		world.timeoutTask = ThreadPool.schedule(() -> finishAndClose(world, true, false), DURATION_MS - 1000L);
		
		final String banner = "Roguelike Tower Lv." + tier + " - Floor 1/" + MAX_FLOORS;
		if (party != null)
		{
			for (Player member : party.getMembers())
			{
				teleportIntoTower(member, world, ownerReturn, banner);
			}
		}
		else
		{
			teleportIntoTower(player, world, ownerReturn, banner);
		}
		
		if (!AiBotManager.getInstance().isBot(player) && !player.isInOfflineMode())
		{
			player.sendPacket(new ShowBoard());
		}
		
		spawnFloor(world);
	}
	
	private void teleportIntoTower(Player member, TowerWorld world, Location fallback, String banner)
	{
		if ((member == null) || !member.isOnline() || member.isInOlympiadMode())
		{
			return;
		}
		
		world.addAllowed(member);
		_playerWorld.put(member.getObjectId(), world);
		if (member.getInstanceId() == world.getInstanceId())
		{
			return;
		}
		
		final Location ret = (member.getInstanceId() == 0) ? new Location(member.getX(), member.getY(), member.getZ()) : fallback;
		world.returnLocations.putIfAbsent(member.getObjectId(), ret);
		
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
		}
		member.setCurrentHpMp(member.getMaxHp(), member.getMaxMp());
		member.setCurrentCp(member.getMaxCp());
		
		member.abortAttack();
		member.abortCast();
		member.setTarget(null);
		member.teleToLocation(ENTRY_POINT, world.getInstanceId(), 40);
		if (AiBotManager.getInstance().isBot(member) || (member.getClient() == null) || member.getClient().isDetached())
		{
			member.onTeleported();
		}
		else
		{
			member.sendPacket(new ExShowScreenMessage(banner, 4500));
			member.sendMessage("Entered " + banner + ".");
		}
	}
	
	private void spawnFloor(TowerWorld world)
	{
		if ((world == null) || world.finished)
		{
			return;
		}
		
		final Instance instance = InstanceManager.getInstance().getInstance(world.getInstanceId());
		if (instance == null)
		{
			return;
		}
		
		world.floorMobs.clear();
		final int floor = world.currentFloor;
		final boolean bossFloor = (floor % 5) == 0;
		final int mobCount = bossFloor ? 4 : Math.min(10, 3 + (floor / 3));
		final int[] pool = MOB_POOLS.getOrDefault(world.baseLevel, MOB_POOLS.get(40));
		final double baseHpMult = 1.0 + ((floor - 1) * 0.10);
		final double baseAtkMult = 1.0 + ((floor - 1) * 0.06);
		
		int spawned = 0;
		for (int i = 0; i < mobCount; i++)
		{
			final int npcId = pool[i % pool.length];
			final double angle = (2.0 * Math.PI * i) / mobCount;
			final int radius = (bossFloor && (i == 0)) ? 0 : 180;
			final int x = ARENA_CENTER.getX() + (int) Math.round(Math.cos(angle) * radius);
			final int y = ARENA_CENTER.getY() + (int) Math.round(Math.sin(angle) * radius);
			try
			{
				final Spawn spawn = new Spawn(npcId);
				spawn.setXYZ(x, y, ARENA_CENTER.getZ());
				spawn.setAmount(1);
				spawn.setHeading(Rnd.get(65535));
				spawn.setInstanceId(world.getInstanceId());
				spawn.stopRespawn();
				final Npc npc = spawn.doSpawn(false);
				if ((npc != null) && npc.isAttackable())
				{
					final Attackable mob = npc.asAttackable();
					mob.setTowerMob(true);
					final boolean isBoss = bossFloor && (i == 0);
					mob.setTowerScaling(isBoss ? (baseHpMult * 2.2) : baseHpMult, isBoss ? (baseAtkMult * 1.25) : baseAtkMult);
					if (isBoss)
					{
						mob.setChampion(true);
						mob.setTitle("Floor " + floor + " Boss " + mob.getChampionAffix().getTitleTag());
					}
					else
					{
						mob.setChampion(false);
						mob.setTitle("Tower Floor " + floor);
					}
					mob.setCurrentHpMp(mob.getMaxHp(), mob.getMaxMp());
					mob.broadcastInfo();
					world.floorMobs.add(mob);
					spawned++;
				}
			}
			catch (Exception e)
			{
				LOGGER.log(Level.WARNING, "RoguelikeTowerManager: Failed spawning floor mob " + npcId, e);
			}
		}
		
		world.mobsRemaining = spawned;
		final String msg = bossFloor ? ("BOSS FLOOR " + floor + "/" + MAX_FLOORS + "! Defeat the Floor Guardian!") : ("Floor " + floor + "/" + MAX_FLOORS + " - Defeat " + spawned + " enemies!");
		broadcastToWorld(world, msg, true);
	}
	
	private void onMonsterKill(OnAttackableKill event)
	{
		if (event == null)
		{
			return;
		}
		
		final Attackable target = event.getTarget();
		if ((target == null) || !target.isTowerMob() || (target.getInstanceId() <= 0))
		{
			return;
		}
		
		final TowerWorld world = _worlds.get(target.getInstanceId());
		if ((world == null) || world.finished || world.awaitingChoice)
		{
			return;
		}
		
		synchronized (world)
		{
			if (world.finished || world.awaitingChoice)
			{
				return;
			}
			world.mobsRemaining = Math.max(0, world.mobsRemaining - 1);
			if (world.mobsRemaining > 0)
			{
				return;
			}
		}
		
		onFloorCleared(world);
	}
	
	private void onFloorCleared(TowerWorld world)
	{
		final int floor = world.currentFloor;
		final int luckyStacks = world.activeModifiers.getOrDefault(TowerModifier.LUCKY_LOOT, 0);
		final double lootMult = 1.0 + (0.25 * luckyStacks);
		
		final long adenaGain = Math.round((2000L * floor * Math.max(1, world.baseLevel / 10)) * lootMult);
		final int faBase = ((floor % 5) == 0) ? (3 + (floor / 5)) : (1 + (floor / 10));
		final int faGain = (int) Math.max(1, Math.round(faBase * lootMult));
		
		world.bankAdena += adenaGain;
		world.bankFa += faGain;
		if ((floor % 10) == 0)
		{
			world.bankScrolls++;
		}
		
		final Player owner = World.getPlayer(world.ownerId);
		if (owner != null)
		{
			final int prevBest = owner.getVariables().getInt(VAR_BEST_FLOOR, 0);
			if (floor > prevBest)
			{
				owner.getVariables().set(VAR_BEST_FLOOR, floor);
			}
		}
		
		// Restore 35% HP/MP between floors and revive any fallen member.
		for (Player member : getWorldPlayers(world))
		{
			if (member.isDead())
			{
				member.doRevive();
			}
			member.setCurrentHp(Math.min(member.getMaxHp(), member.getCurrentHp() + (member.getMaxHp() * 0.35)));
			member.setCurrentMp(Math.min(member.getMaxMp(), member.getCurrentMp() + (member.getMaxMp() * 0.35)));
		}
		
		if (floor >= MAX_FLOORS)
		{
			world.bankFa += 50;
			world.bankScrolls += 2;
			if (owner != null)
			{
				World.broadcastToAllOnlinePlayers("[Roguelike Tower] " + owner.getName() + " conquered Floor 30 of the Roguelike Tower!");
				if (!AiBotManager.getInstance().isBot(owner) && !owner.isInOfflineMode())
				{
					owner.broadcastPacket(new MagicSkillUse(owner, owner, 2025, 1, 500, 0));
				}
			}
			broadcastToWorld(world, "VICTORY! You conquered all 30 floors! Claiming rewards...", true);
			finishAndClose(world, true, false);
			return;
		}
		
		world.awaitingChoice = true;
		world.pendingChoices.clear();
		final List<TowerModifier> pool = new ArrayList<>();
		Collections.addAll(pool, TowerModifier.values());
		Collections.shuffle(pool);
		for (int i = 0; i < 3; i++)
		{
			world.pendingChoices.add(pool.get(i));
		}
		
		broadcastToWorld(world, "Floor " + floor + " cleared! Pick 1 of 3 powerups in Alt+B (or Cash Out).", true);
		if (owner != null)
		{
			showBoard(owner);
		}
	}
	
	public void pickModifier(Player player, int index)
	{
		if (player == null)
		{
			return;
		}
		
		final TowerWorld world = findWorldForPlayer(player);
		if ((world == null) || world.finished)
		{
			player.sendMessage("No active Roguelike Tower run found.");
			showBoard(player);
			return;
		}
		
		if (world.ownerId != player.getObjectId())
		{
			player.sendMessage("Only the Tower run owner can pick the floor modifier.");
			return;
		}
		
		if (!world.awaitingChoice || (index < 0) || (index >= world.pendingChoices.size()))
		{
			showBoard(player);
			return;
		}
		
		final TowerModifier chosen = world.pendingChoices.get(index);
		world.activeModifiers.merge(chosen, 1, Integer::sum);
		world.pendingChoices.clear();
		world.awaitingChoice = false;
		world.currentFloor++;
		
		for (Player member : getWorldPlayers(world))
		{
			member.broadcastUserInfo();
			if (!AiBotManager.getInstance().isBot(member) && !member.isInOfflineMode())
			{
				member.sendMessage("[Tower] Selected: " + chosen.getTitle() + " (" + chosen.getDescription() + ")");
			}
		}
		
		if (!AiBotManager.getInstance().isBot(player) && !player.isInOfflineMode())
		{
			player.sendPacket(new ShowBoard());
		}
		
		spawnFloor(world);
	}
	
	public void cashOut(Player player)
	{
		if (player == null)
		{
			return;
		}
		
		final TowerWorld world = findWorldForPlayer(player);
		if ((world == null) || world.finished)
		{
			player.sendMessage("No active Roguelike Tower run found.");
			showBoard(player);
			return;
		}
		
		if (world.ownerId != player.getObjectId())
		{
			player.sendMessage("Only the Tower run owner can cash out.");
			return;
		}
		
		if (!AiBotManager.getInstance().isBot(player) && !player.isInOfflineMode())
		{
			player.sendPacket(new ShowBoard());
		}
		finishAndClose(world, true, false);
	}
	
	private void onPlayerDeath(OnCreatureDeath event)
	{
		if ((event == null) || (event.getTarget() == null) || !event.getTarget().isPlayer())
		{
			return;
		}
		
		final Player dead = event.getTarget().asPlayer();
		final TowerWorld world = _worlds.get(dead.getInstanceId());
		if ((world == null) || world.finished)
		{
			return;
		}
		
		for (Player member : getWorldPlayers(world))
		{
			if (!member.isDead())
			{
				return; // At least one party member still fighting.
			}
		}
		
		broadcastToWorld(world, "Defeated on Floor " + world.currentFloor + "! Granting 25% consolation reward...", true);
		ThreadPool.schedule(() -> finishAndClose(world, false, true), 3000L);
	}
	
	private void onPlayerLogout(OnPlayerLogout event)
	{
		if ((event == null) || (event.getPlayer() == null))
		{
			return;
		}
		final Player player = event.getPlayer();
		final TowerWorld world = _playerWorld.remove(player.getObjectId());
		if ((world != null) && !world.finished && (world.ownerId == player.getObjectId()))
		{
			final Instance inst = InstanceManager.getInstance().getInstance(world.getInstanceId());
			if ((inst == null) || (inst.getPlayers().size() <= 1))
			{
				finishAndClose(world, false, false);
			}
		}
	}
	
	private synchronized void finishAndClose(TowerWorld world, boolean fullReward, boolean consolation)
	{
		if ((world == null) || world.finished)
		{
			return;
		}
		world.finished = true;
		
		if (world.timeoutTask != null)
		{
			world.timeoutTask.cancel(false);
			world.timeoutTask = null;
		}
		
		_worlds.remove(world.getInstanceId());
		
		final double mult = fullReward ? 1.0 : (consolation ? 0.25 : 0.0);
		final long adenaReward = Math.round(world.bankAdena * mult);
		final int faReward = (int) Math.round(world.bankFa * mult);
		final int scrollReward = fullReward ? world.bankScrolls : 0;
		
		final List<Player> players = getWorldPlayers(world);
		final List<Player> humanRecipients = new ArrayList<>();
		for (Player p : players)
		{
			if (!AiBotManager.getInstance().isBot(p))
			{
				humanRecipients.add(p);
			}
		}
		if (humanRecipients.isEmpty())
		{
			final Player owner = World.getPlayer(world.ownerId);
			if ((owner != null) && owner.isOnline())
			{
				humanRecipients.add(owner);
			}
		}
		
		if (!humanRecipients.isEmpty() && ((adenaReward > 0) || (faReward > 0) || (scrollReward > 0)))
		{
			final int shareCount = humanRecipients.size();
			final long eachAdena = adenaReward / shareCount;
			final int eachFa = faReward / shareCount;
			final int scrollId = getEnchantScrollForTier(world.baseLevel);
			for (int i = 0; i < shareCount; i++)
			{
				final Player p = humanRecipients.get(i);
				if (eachAdena > 0)
				{
					p.addItem(ItemProcessType.REWARD, 57, (int) Math.min(Integer.MAX_VALUE, eachAdena), p, true);
				}
				if (eachFa > 0)
				{
					p.addItem(ItemProcessType.REWARD, FESTIVAL_ADENA, eachFa, p, true);
				}
				if ((i == 0) && (scrollReward > 0))
				{
					p.addItem(ItemProcessType.REWARD, scrollId, scrollReward, p, true);
				}
			}
		}
		
		for (Npc mob : world.floorMobs)
		{
			if ((mob != null) && !mob.isDead() && mob.isSpawned())
			{
				mob.deleteMe();
			}
		}
		world.floorMobs.clear();
		
		for (Player p : players)
		{
			_playerWorld.remove(p.getObjectId());
			if (p.isDead())
			{
				p.doRevive();
				p.setCurrentHpMp(p.getMaxHp(), p.getMaxMp());
				p.setCurrentCp(p.getMaxCp());
			}
			final Location exitLoc = world.returnLocations.getOrDefault(p.getObjectId(), RETURN_FALLBACK);
			p.teleToLocation(exitLoc, 0, 20);
			p.broadcastUserInfo();
			if (AiBotManager.getInstance().isBot(p) || (p.getClient() == null) || p.getClient().isDetached())
			{
				p.onTeleported();
			}
		}
		
		// Clean up any offline/logged-out tracking entries belonging to this world.
		_playerWorld.entrySet().removeIf(e -> e.getValue() == world);
		
		InstanceManager.getInstance().destroyInstance(world.getInstanceId());
	}
	
	private static int getEnchantScrollForTier(int tier)
	{
		if (tier >= 70)
		{
			return 959; // Scroll: Enchant Weapon (S-Grade)
		}
		if (tier >= 60)
		{
			return 729; // Scroll: Enchant Weapon (A-Grade)
		}
		if (tier >= 50)
		{
			return 947; // Scroll: Enchant Weapon (B-Grade)
		}
		if (tier >= 40)
		{
			return 951; // Scroll: Enchant Weapon (C-Grade)
		}
		return 955; // Scroll: Enchant Weapon (D-Grade)
	}
	
	private static int resolveLevelTier(int level)
	{
		final int snapped = ((level + 2) / 5) * 5;
		return Math.max(5, Math.min(75, snapped));
	}
	
	private TowerWorld findWorldForPlayer(Player player)
	{
		if (player == null)
		{
			return null;
		}
		final TowerWorld direct = _playerWorld.get(player.getObjectId());
		if ((direct != null) && !direct.finished && (InstanceManager.getInstance().getInstance(direct.getInstanceId()) != null))
		{
			return direct;
		}
		final Party party = player.getParty();
		if (party != null)
		{
			for (Player member : party.getMembers())
			{
				final TowerWorld w = _playerWorld.get(member.getObjectId());
				if ((w != null) && !w.finished && (InstanceManager.getInstance().getInstance(w.getInstanceId()) != null))
				{
					return w;
				}
			}
		}
		return null;
	}
	
	private static List<Player> getWorldPlayers(TowerWorld world)
	{
		final List<Player> result = new ArrayList<>();
		final Instance inst = InstanceManager.getInstance().getInstance(world.getInstanceId());
		if (inst != null)
		{
			for (Integer objId : new ArrayList<>(inst.getPlayers()))
			{
				final Player p = World.getPlayer(objId);
				if ((p != null) && p.isOnline())
				{
					result.add(p);
				}
			}
		}
		return result;
	}
	
	private static void broadcastToWorld(TowerWorld world, String message, boolean screen)
	{
		for (Player p : getWorldPlayers(world))
		{
			if (!AiBotManager.getInstance().isBot(p) && !p.isInOfflineMode())
			{
				p.sendMessage(message);
				if (screen)
				{
					p.sendPacket(new ExShowScreenMessage(message, 4000));
				}
			}
		}
	}
	
	private int getStacks(Player player, TowerModifier mod)
	{
		if (player == null)
		{
			return 0;
		}
		final TowerWorld world = _playerWorld.get(player.getObjectId());
		if ((world == null) || world.finished || (player.getInstanceId() != world.getInstanceId()))
		{
			return 0;
		}
		return world.activeModifiers.getOrDefault(mod, 0);
	}
	
	public double getPAtkMultiplier(Player player)
	{
		final int berserk = getStacks(player, TowerModifier.BERSERK_POWER);
		final int arcane = getStacks(player, TowerModifier.ARCANE_MIGHT);
		if ((berserk == 0) && (arcane == 0))
		{
			return 1.0;
		}
		return 1.0 + (0.25 * berserk) + (0.15 * arcane);
	}
	
	public double getMAtkMultiplier(Player player)
	{
		final int berserk = getStacks(player, TowerModifier.BERSERK_POWER);
		final int arcane = getStacks(player, TowerModifier.ARCANE_MIGHT);
		if ((berserk == 0) && (arcane == 0))
		{
			return 1.0;
		}
		return 1.0 + (0.25 * berserk) + (0.20 * arcane);
	}
	
	public double getCritMultiplier(Player player)
	{
		final int stacks = getStacks(player, TowerModifier.GLASS_CANNON);
		return (stacks == 0) ? 1.0 : (1.0 + (0.40 * stacks));
	}
	
	public double getMaxHpMultiplier(Player player)
	{
		final int titan = getStacks(player, TowerModifier.TITAN_VITALITY);
		final int thorns = getStacks(player, TowerModifier.THORNS);
		final int glass = getStacks(player, TowerModifier.GLASS_CANNON);
		if ((titan == 0) && (thorns == 0) && (glass == 0))
		{
			return 1.0;
		}
		return Math.max(0.35, 1.0 + (0.30 * titan) + (0.15 * thorns) - (0.20 * glass));
	}
	
	public double getAtkSpdMultiplier(Player player)
	{
		final int stacks = getStacks(player, TowerModifier.FURY_SPEED);
		return (stacks == 0) ? 1.0 : (1.0 + (0.20 * stacks));
	}
	
	public double getCastSpdMultiplier(Player player)
	{
		final int stacks = getStacks(player, TowerModifier.FURY_SPEED);
		return (stacks == 0) ? 1.0 : (1.0 + (0.20 * stacks));
	}
	
	public double getPDefMultiplier(Player player)
	{
		final int titan = getStacks(player, TowerModifier.TITAN_VITALITY);
		final int berserk = getStacks(player, TowerModifier.BERSERK_POWER);
		if ((titan == 0) && (berserk == 0))
		{
			return 1.0;
		}
		return Math.max(0.4, 1.0 + (0.15 * titan) - (0.10 * berserk));
	}
	
	public double getMDefMultiplier(Player player)
	{
		final int titan = getStacks(player, TowerModifier.TITAN_VITALITY);
		return (titan == 0) ? 1.0 : (1.0 + (0.15 * titan));
	}
	
	public void onDamageDealt(Creature attacker, Creature target, double damage, Skill skill, boolean isDot)
	{
		if (isDot || (damage <= 0) || (attacker == null) || (target == null) || _inProc.get().booleanValue())
		{
			return;
		}
		
		if (attacker.isPlayer() && target.isAttackable() && target.asAttackable().isTowerMob())
		{
			final Player player = attacker.asPlayer();
			final TowerWorld world = _playerWorld.get(player.getObjectId());
			if ((world == null) || world.finished || (player.getInstanceId() != world.getInstanceId()))
			{
				return;
			}
			
			_inProc.set(Boolean.TRUE);
			try
			{
				final int vamp = world.activeModifiers.getOrDefault(TowerModifier.VAMPIRIC, 0);
				if (vamp > 0)
				{
					final double heal = Math.min(player.getMaxHp() - player.getCurrentHp(), damage * 0.15 * vamp);
					if (heal >= 1.0)
					{
						player.setCurrentHp(player.getCurrentHp() + heal);
					}
				}
				
				final int exec = world.activeModifiers.getOrDefault(TowerModifier.EXECUTIONER, 0);
				if ((exec > 0) && !target.isDead() && (target.getCurrentHp() < (target.getMaxHp() * 0.40)))
				{
					target.reduceCurrentHp(damage * 0.30 * exec, player, null);
				}
				
				final int cleave = world.activeModifiers.getOrDefault(TowerModifier.AOE_CLEAVE, 0);
				if (cleave > 0)
				{
					final double splash = damage * Math.min(1.0, 0.35 * cleave);
					int hit = 0;
					for (Attackable other : World.getVisibleObjectsInRange(target, Attackable.class, 160))
					{
						if ((other != target) && !other.isDead() && other.isTowerMob() && (other.getInstanceId() == world.getInstanceId()))
						{
							other.reduceCurrentHp(splash, player, null);
							hit++;
							if (hit >= 4)
							{
								break;
							}
						}
					}
				}
			}
			finally
			{
				_inProc.set(Boolean.FALSE);
			}
		}
		else if (target.isPlayer() && attacker.isAttackable() && attacker.asAttackable().isTowerMob() && !attacker.isDead())
		{
			final Player player = target.asPlayer();
			final int thorns = getStacks(player, TowerModifier.THORNS);
			if (thorns > 0)
			{
				_inProc.set(Boolean.TRUE);
				try
				{
					attacker.reduceCurrentHp(damage * 0.20 * thorns, player, null);
				}
				finally
				{
					_inProc.set(Boolean.FALSE);
				}
			}
		}
	}
	
	public static RoguelikeTowerManager getInstance()
	{
		return SingletonHolder.INSTANCE;
	}
	
	private static class SingletonHolder
	{
		protected static final RoguelikeTowerManager INSTANCE = new RoguelikeTowerManager();
	}
}
