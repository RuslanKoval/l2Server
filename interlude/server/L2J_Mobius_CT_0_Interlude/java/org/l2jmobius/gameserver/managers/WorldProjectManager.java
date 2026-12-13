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
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.cache.HtmCache;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Attackable;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.spawns.Spawn;
import org.l2jmobius.gameserver.handler.CommunityBoardHandler;
import org.l2jmobius.gameserver.network.serverpackets.ExShowScreenMessage;
import org.l2jmobius.gameserver.util.FormatUtil;

/**
 * Server-wide collaborative World Project tracked in Alt+B.<br>
 * Both real players and AI bots contribute kills and resources; reaching 100% spawns the World Boss
 * and activates a 2-hour server-wide +50% EXP/SP and Drop event.
 */
public class WorldProjectManager
{
	private static final Logger LOGGER = Logger.getLogger(WorldProjectManager.class.getName());
	
	public static final long KILL_GOAL = 10000L;
	public static final long RESOURCE_GOAL = 50000L;
	public static final double EVENT_EXP_SP_MULTIPLIER = 1.50;
	public static final double EVENT_DROP_MULTIPLIER = 1.50;
	private static final long EVENT_DURATION_MS = 2 * 60 * 60 * 1000L;
	
	private static final int WORLD_BOSS_ID = 50701;
	private static final Location BOSS_SPAWN_LOC = new Location(149500, 46719, -3413);
	private static final Location BOSS_TELEPORT_LOC = new Location(148850, 46719, -3413);
	private static final int FESTIVAL_ADENA = 6673;
	private static final int[] BASIC_MAT_IDS =
	{
		1864, // Stem
		1865, // Varnish
		1866, // Suede
		1867, // Animal Skin
		1868, // Thread
		1869, // Iron Ore
		1870, // Coal
		1871, // Charcoal
		1872  // Animal Bone
	};
	
	private static final String VAR_CYCLE = "WP_CYCLE";
	private static final String VAR_KILLS = "WP_KILLS";
	private static final String VAR_RESOURCES = "WP_RESOURCES";
	private static final String VAR_EVENT_END = "WP_EVENT_END";
	private static final String VAR_PLAYER_CONTRIB = "WP_CONTRIB";
	private static final String NAVIGATION_PATH = "data/html/CommunityBoard/Custom/navigation.html";
	
	private int _cycle = 1;
	private long _kills = 0;
	private long _resources = 0;
	private long _eventEndTime = 0;
	private Npc _activeBoss = null;
	private ScheduledFuture<?> _resetTask = null;
	private final Map<String, Long> _contributors = new ConcurrentHashMap<>();
	private volatile boolean _initialized = false;
	
	protected WorldProjectManager()
	{
	}
	
	public void init()
	{
		if (_initialized)
		{
			return;
		}
		_initialized = true;
		
		final GlobalVariablesManager globals = GlobalVariablesManager.getInstance();
		_cycle = Math.max(1, globals.getInt(VAR_CYCLE, 1));
		_kills = Math.max(0L, globals.getLong(VAR_KILLS, 0L));
		_resources = Math.max(0L, globals.getLong(VAR_RESOURCES, 0L));
		_eventEndTime = Math.max(0L, globals.getLong(VAR_EVENT_END, 0L));
		
		final long now = System.currentTimeMillis();
		if (_eventEndTime > now)
		{
			final long remaining = _eventEndTime - now;
			spawnWorldBoss(remaining);
			_resetTask = ThreadPool.schedule(this::endEventAndResetCycle, remaining);
		}
		else if (_eventEndTime > 0)
		{
			// Previous event expired while server was offline.
			_cycle++;
			_kills = 0;
			_resources = 0;
			_eventEndTime = 0;
			saveToGlobals();
		}
		
		// Periodic AI bot contribution every 5 minutes + global save.
		ThreadPool.scheduleAtFixedRate(this::periodicTick, 300000L, 300000L);
		LOGGER.info("WorldProjectManager: Cycle #" + _cycle + " loaded (Kills: " + _kills + "/" + KILL_GOAL + ", Resources: " + _resources + "/" + RESOURCE_GOAL + ").");
	}
	
	private void periodicTick()
	{
		try
		{
			if (!isBonusEventActive())
			{
				int botCount = 0;
				long botRes = 0;
				for (Player p : World.getPlayers())
				{
					if (AiBotManager.getInstance().isBot(p) && p.isOnline())
					{
						botCount++;
						final long pts = Rnd.get(20, 60);
						botRes += pts;
						recordContrib(p, pts);
					}
				}
				if ((botCount > 0) && (botRes > 0))
				{
					synchronized (this)
					{
						_resources = Math.min(RESOURCE_GOAL, _resources + botRes);
						checkCompletionLocked();
					}
				}
			}
			saveToGlobals();
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "WorldProjectManager: Periodic tick error.", e);
		}
	}
	
	public void onMobKill(Player killer, Attackable mob)
	{
		if ((killer == null) || (mob == null) || !mob.isMonster() || isBonusEventActive())
		{
			return;
		}
		
		final long weight = mob.isRaid() ? 25L : (mob.isChampion() ? 5L : 1L);
		final long contribGain;
		synchronized (this)
		{
			if (isBonusEventActive())
			{
				return;
			}
			if (_kills < KILL_GOAL)
			{
				_kills = Math.min(KILL_GOAL, _kills + weight);
				contribGain = weight * 2L;
			}
			else
			{
				// Overflow rule: kills after 10,000 also convert into +5 resource progress each.
				_resources = Math.min(RESOURCE_GOAL, _resources + (weight * 5L));
				contribGain = weight * 5L;
			}
			recordContrib(killer, contribGain);
			checkCompletionLocked();
		}
	}
	
	public void donateAdena(Player player, long amount)
	{
		if ((player == null) || (amount < 1000L) || isBonusEventActive())
		{
			return;
		}
		if (player.getAdena() < amount)
		{
			player.sendMessage("Not enough Adena.");
			showBoard(player);
			return;
		}
		final int adenaCount = (int) Math.min(Integer.MAX_VALUE, amount);
		if (!player.destroyItemByItemId(ItemProcessType.FEE, 57, adenaCount, player, true))
		{
			return;
		}
		
		final long points = (amount / 1000L) * 10L;
		addResourceContribution(player, points);
		player.sendMessage("[World Project] Donated " + FormatUtil.formatAdena(amount) + " Adena (+" + points + " pts).");
		showBoard(player);
	}
	
	public void donateFa(Player player, long amount)
	{
		if ((player == null) || (amount < 1L) || isBonusEventActive())
		{
			return;
		}
		if (player.getInventory().getInventoryItemCount(FESTIVAL_ADENA, -1) < amount)
		{
			player.sendMessage("Not enough Festival Adena.");
			showBoard(player);
			return;
		}
		final int faCount = (int) Math.min(Integer.MAX_VALUE, amount);
		if (!player.destroyItemByItemId(ItemProcessType.FEE, FESTIVAL_ADENA, faCount, player, true))
		{
			return;
		}
		
		final long points = amount * 50L;
		addResourceContribution(player, points);
		player.sendMessage("[World Project] Donated " + amount + " Festival Adena (+" + points + " pts).");
		showBoard(player);
	}
	
	public void donateAllBasicMats(Player player)
	{
		if ((player == null) || isBonusEventActive())
		{
			return;
		}
		
		long totalUnits = 0;
		for (int itemId : BASIC_MAT_IDS)
		{
			final int count = player.getInventory().getInventoryItemCount(itemId, -1);
			if ((count > 0) && player.destroyItemByItemId(ItemProcessType.FEE, itemId, count, player, true))
			{
				totalUnits += count;
			}
		}
		
		if (totalUnits <= 0)
		{
			player.sendMessage("You have no basic crafting materials to donate.");
			showBoard(player);
			return;
		}
		
		final long points = totalUnits * 10L;
		addResourceContribution(player, points);
		player.sendMessage("[World Project] Donated " + totalUnits + " crafting materials (+" + points + " pts).");
		showBoard(player);
	}
	
	private void addResourceContribution(Player player, long points)
	{
		synchronized (this)
		{
			if (isBonusEventActive())
			{
				return;
			}
			_resources = Math.min(RESOURCE_GOAL, _resources + points);
			recordContrib(player, points);
			checkCompletionLocked();
		}
	}
	
	private void recordContrib(Player player, long delta)
	{
		if ((player == null) || (delta <= 0))
		{
			return;
		}
		final long total = player.getVariables().getLong(VAR_PLAYER_CONTRIB, 0L) + delta;
		player.getVariables().set(VAR_PLAYER_CONTRIB, total);
		_contributors.put(player.getName(), total);
	}
	
	private void checkCompletionLocked()
	{
		if ((_kills >= KILL_GOAL) && (_resources >= RESOURCE_GOAL) && !isBonusEventActive())
		{
			triggerWorldEventLocked();
		}
	}
	
	private void triggerWorldEventLocked()
	{
		_eventEndTime = System.currentTimeMillis() + EVENT_DURATION_MS;
		saveToGlobals();
		
		spawnWorldBoss(EVENT_DURATION_MS);
		
		// Reward top 3 online contributors.
		final List<Map.Entry<String, Long>> top = getTopContributors(3);
		final int[] rewards =
		{
			30,
			20,
			10
		};
		for (int i = 0; i < top.size(); i++)
		{
			final Player p = World.getPlayer(top.get(i).getKey());
			if ((p != null) && p.isOnline() && !AiBotManager.getInstance().isBot(p))
			{
				p.addItem(ItemProcessType.REWARD, FESTIVAL_ADENA, rewards[i], p, true);
				p.sendMessage("[World Project] Top #" + (i + 1) + " Contributor Reward: +" + rewards[i] + " Festival Adena!");
			}
		}
		
		World.broadcastToAllOnlinePlayers("[World Project] Cycle #" + _cycle + " COMPLETE! Ancient Titan Kronos spawned at Coliseum + 2h Server Event (+50% EXP/SP & Drop)!");
		World.broadcastToAllOnlinePlayersOnScreen("WORLD PROJECT 100%! World Boss at Coliseum + 2h +50% Event!");
		
		if (_resetTask != null)
		{
			_resetTask.cancel(false);
		}
		_resetTask = ThreadPool.schedule(this::endEventAndResetCycle, EVENT_DURATION_MS);
	}
	
	private void spawnWorldBoss(long despawnAfterMs)
	{
		try
		{
			if ((_activeBoss != null) && !_activeBoss.isDead() && _activeBoss.isSpawned())
			{
				return;
			}
			final Spawn spawn = new Spawn(WORLD_BOSS_ID);
			spawn.setXYZ(BOSS_SPAWN_LOC.getX(), BOSS_SPAWN_LOC.getY(), BOSS_SPAWN_LOC.getZ());
			spawn.setAmount(1);
			spawn.setHeading(0);
			spawn.setInstanceId(0);
			spawn.stopRespawn();
			_activeBoss = spawn.doSpawn(false);
			if (_activeBoss != null)
			{
				final Npc bossRef = _activeBoss;
				ThreadPool.schedule(() ->
				{
					if ((bossRef != null) && !bossRef.isDead() && bossRef.isSpawned())
					{
						bossRef.deleteMe();
					}
				}, despawnAfterMs);
			}
		}
		catch (Exception e)
		{
			LOGGER.log(Level.WARNING, "WorldProjectManager: Failed spawning World Boss " + WORLD_BOSS_ID, e);
		}
	}
	
	private synchronized void endEventAndResetCycle()
	{
		if ((_activeBoss != null) && !_activeBoss.isDead() && _activeBoss.isSpawned())
		{
			_activeBoss.deleteMe();
		}
		_activeBoss = null;
		_cycle++;
		_kills = 0;
		_resources = 0;
		_eventEndTime = 0;
		_contributors.clear();
		saveToGlobals();
		World.broadcastToAllOnlinePlayers("[World Project] Bonus event ended! Cycle #" + _cycle + " has begun!");
	}
	
	public void teleportToBoss(Player player)
	{
		if (player == null)
		{
			return;
		}
		if (!isBossAlive())
		{
			player.sendMessage("World Boss is not currently alive.");
			showBoard(player);
			return;
		}
		if (player.isInCombat() || player.isInOlympiadMode() || player.isInDuel() || (player.getInstanceId() > 0))
		{
			player.sendMessage("You cannot teleport to the World Boss right now.");
			return;
		}
		player.sendPacket(new org.l2jmobius.gameserver.network.serverpackets.ShowBoard());
		player.teleToLocation(BOSS_TELEPORT_LOC, 0, 50);
	}
	
	public boolean isBossAlive()
	{
		return (_activeBoss != null) && !_activeBoss.isDead() && _activeBoss.isSpawned();
	}
	
	public boolean isBonusEventActive()
	{
		return (_eventEndTime > 0) && (System.currentTimeMillis() < _eventEndTime);
	}
	
	public double getOverallPercent()
	{
		if (isBonusEventActive())
		{
			return 100.0;
		}
		final double kRatio = Math.min(1.0, (double) _kills / KILL_GOAL);
		final double rRatio = Math.min(1.0, (double) _resources / RESOURCE_GOAL);
		return ((kRatio * 50.0) + (rRatio * 50.0));
	}
	
	public String formatDashboardSummary()
	{
		if (isBonusEventActive())
		{
			final long remMin = Math.max(1L, (_eventEndTime - System.currentTimeMillis()) / 60000L);
			return "<font color=\"5CE19A\">EVENT ACTIVE (" + remMin + "m)</font>";
		}
		return "<font color=\"E2C285\">Cycle #" + _cycle + " (" + String.format("%.1f%%", getOverallPercent()) + ")</font>";
	}
	
	public synchronized void saveToGlobals()
	{
		final GlobalVariablesManager globals = GlobalVariablesManager.getInstance();
		globals.set(VAR_CYCLE, _cycle);
		globals.set(VAR_KILLS, _kills);
		globals.set(VAR_RESOURCES, _resources);
		globals.set(VAR_EVENT_END, _eventEndTime);
	}
	
	private List<Map.Entry<String, Long>> getTopContributors(int limit)
	{
		final List<Map.Entry<String, Long>> list = new ArrayList<>(_contributors.entrySet());
		list.sort(Map.Entry.<String, Long> comparingByValue(Comparator.reverseOrder()));
		return list.size() > limit ? list.subList(0, limit) : list;
	}
	
	private static String renderBar(long current, long goal, int totalWidth)
	{
		final double pct = goal > 0 ? Math.min(1.0, (double) current / goal) : 0.0;
		final int fill = (int) Math.round(pct * totalWidth);
		final int empty = totalWidth - fill;
		final StringBuilder sb = new StringBuilder(192);
		sb.append("<table width=").append(totalWidth).append(" border=0 cellspacing=0 cellpadding=0><tr>");
		if (fill > 0)
		{
			sb.append("<td width=").append(fill).append(" bgcolor=\"5CE19A\"><img src=\"L2UI.SquareBlank\" width=").append(fill).append(" height=8></td>");
		}
		if (empty > 0)
		{
			sb.append("<td width=").append(empty).append(" bgcolor=\"2A303E\"><img src=\"L2UI.SquareBlank\" width=").append(empty).append(" height=8></td>");
		}
		sb.append("</tr></table>");
		return sb.toString();
	}
	
	public void showBoard(Player player)
	{
		if ((player == null) || AiBotManager.getInstance().isBot(player) || player.isInOfflineMode())
		{
			return;
		}
		
		final String nav = HtmCache.getInstance().getHtm(player, NAVIGATION_PATH);
		final boolean eventOn = isBonusEventActive();
		final long myContrib = player.getVariables().getLong(VAR_PLAYER_CONTRIB, 0L);
		
		final StringBuilder sb = new StringBuilder(6144);
		sb.append("<html><body><table width=600 border=0 cellspacing=0 cellpadding=0>");
		sb.append("<tr><td fixwidth=120 valign=top>").append(nav != null ? nav : "").append("</td>");
		sb.append("<td fixwidth=8><img src=\"L2UI.SquareBlank\" width=8 height=1></td>");
		sb.append("<td fixwidth=472 valign=top>");
		
		sb.append("<table width=468 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=464 align=center><font color=\"E2C285\">WORLD PROJECT - CYCLE #").append(_cycle).append("</font></td></tr>");
		sb.append("<tr><td fixwidth=464 align=center><font color=\"8E95A5\">Players &amp; AI Bots unite! 100% spawns World Boss + 2h +50% EXP/SP &amp; Drop</font></td></tr>");
		sb.append("<tr><td fixwidth=464 align=center><img src=\"L2UI.SquareGray\" width=464 height=1></td></tr>");
		sb.append("</table><img src=\"L2UI.SquareBlank\" width=1 height=6>");
		
		sb.append("<table width=468 border=0 cellspacing=0 cellpadding=3 bgcolor=\"1D212B\">");
		sb.append("<tr><td fixwidth=234><font color=\"8E95A5\">Server Progress:</font> <font color=\"5CE19A\">").append(String.format("%.1f%%", getOverallPercent())).append("</font></td>");
		sb.append("<td fixwidth=230 align=right><font color=\"8E95A5\">Your Contribution:</font> <font color=\"E2C285\">").append(FormatUtil.formatAdena(myContrib)).append(" pts</font></td></tr>");
		sb.append("</table>");
		
		sb.append("<table width=468 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=180><font color=\"E6E8EC\">Monster Kills</font></td><td fixwidth=280 align=right><font color=\"5CE19A\">").append(FormatUtil.formatAdena(_kills)).append(" / ").append(FormatUtil.formatAdena(KILL_GOAL)).append("</font></td></tr>");
		sb.append("</table>");
		sb.append("<table width=468 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=460>").append(renderBar(_kills, KILL_GOAL, 456)).append("</td></tr>");
		sb.append("</table>");
		sb.append("<table width=468 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=180><font color=\"E6E8EC\">War Resources</font></td><td fixwidth=280 align=right><font color=\"6EC1FF\">").append(FormatUtil.formatAdena(_resources)).append(" / ").append(FormatUtil.formatAdena(RESOURCE_GOAL)).append("</font></td></tr>");
		sb.append("</table>");
		sb.append("<table width=468 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=460>").append(renderBar(_resources, RESOURCE_GOAL, 456)).append("</td></tr>");
		sb.append("</table><img src=\"L2UI.SquareBlank\" width=1 height=6>");
		
		if (eventOn)
		{
			final long remMin = Math.max(1L, (_eventEndTime - System.currentTimeMillis()) / 60000L);
			sb.append("<table width=468 border=0 cellspacing=0 cellpadding=4 bgcolor=\"1F242E\">");
			sb.append("<tr><td fixwidth=460 align=center><font color=\"5CE19A\">BONUS EVENT ACTIVE! +50% EXP/SP &amp; DROP (").append(remMin).append(" min left)</font></td></tr>");
			if (isBossAlive())
			{
				sb.append("<tr><td fixwidth=460 align=center><font color=\"E2C285\">World Boss Ancient Titan Kronos is ALIVE at Coliseum!</font></td></tr>");
				sb.append("<tr><td fixwidth=460 align=center><button value=\"Teleport to World Boss\" action=\"bypass _bbsworld;tpboss\" width=180 height=24 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td></tr>");
			}
			else
			{
				sb.append("<tr><td fixwidth=460 align=center><font color=\"8E95A5\">World Boss defeated! Enjoy the remaining server buff time.</font></td></tr>");
			}
			sb.append("</table><img src=\"L2UI.SquareBlank\" width=1 height=6>");
		}
		else
		{
			sb.append("<table width=468 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
			sb.append("<tr><td fixwidth=460><font color=\"B89B67\">DONATE TO WAR RESOURCES</font></td></tr>");
			sb.append("</table>");
			sb.append("<table width=468 border=0 cellspacing=0 cellpadding=3 bgcolor=\"171A21\">");
			sb.append("<tr>");
			sb.append("<td fixwidth=154 align=center><button value=\"10k Adena (+100)\" action=\"bypass _bbsworld;adena;10000\" width=142 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
			sb.append("<td fixwidth=154 align=center><button value=\"100k Adena (+1k)\" action=\"bypass _bbsworld;adena;100000\" width=142 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
			sb.append("<td fixwidth=154 align=center><button value=\"5 FA (+250)\" action=\"bypass _bbsworld;fa;5\" width=142 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
			sb.append("</tr></table>");
			sb.append("<table width=468 border=0 cellspacing=0 cellpadding=3 bgcolor=\"171A21\">");
			sb.append("<tr>");
			sb.append("<td fixwidth=308 align=center><button value=\"Donate All Basic Mats (+10/unit)\" action=\"bypass _bbsworld;mats\" width=280 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
			sb.append("<td fixwidth=154 align=center><button value=\"Refresh\" action=\"bypass _bbsworld\" width=142 height=22 back=\"L2UI_CH3.Btn1_normalOn\" fore=\"L2UI_CH3.Btn1_normal\"></td>");
			sb.append("</tr></table><img src=\"L2UI.SquareBlank\" width=1 height=6>");
		}
		
		sb.append("<table width=468 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=460><font color=\"B89B67\">TOP CONTRIBUTORS (CYCLE #").append(_cycle).append(")</font></td></tr>");
		final List<Map.Entry<String, Long>> top = getTopContributors(5);
		if (top.isEmpty())
		{
			sb.append("<tr><td fixwidth=460><font color=\"8E95A5\">No contributions recorded yet in this cycle.</font></td></tr>");
		}
		else
		{
			for (int i = 0; i < top.size(); i++)
			{
				final Map.Entry<String, Long> e = top.get(i);
				sb.append("<tr><td fixwidth=460><font color=\"E2C285\">#").append(i + 1).append(" ").append(e.getKey()).append("</font> <font color=\"5CE19A\">- ").append(FormatUtil.formatAdena(e.getValue())).append(" pts</font></td></tr>");
			}
		}
		sb.append("</table></td></tr></table></body></html>");
		
		final String html = sb.toString().replace("%online_count%", Integer.toString(World.getPlayers().size()));
		CommunityBoardHandler.separateAndSend(html, player);
	}
	
	public static WorldProjectManager getInstance()
	{
		return SingletonHolder.INSTANCE;
	}
	
	private static class SingletonHolder
	{
		protected static final WorldProjectManager INSTANCE = new WorldProjectManager();
	}
}
