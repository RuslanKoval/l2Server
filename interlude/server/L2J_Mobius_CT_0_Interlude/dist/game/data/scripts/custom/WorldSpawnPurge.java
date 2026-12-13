/*
 * This file is part of the L2J Mobius project.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package custom;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.data.SpawnTable;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.entity.spawns.Spawn;
import org.l2jmobius.gameserver.managers.RaidBossSpawnManager;

/**
 * Keeps the open world free of monsters: farming happens only in Farm Instances and instanced raids.<br>
 * Static world spawns of monsters, chests, feedable beasts, friendly mobs and raid bosses are stopped and removed
 * (town NPCs, guards and grand bosses stay). Spawns inside instances, quest and event spawns without respawn are untouched.
 */
public class WorldSpawnPurge
{
	private static final Logger LOGGER = Logger.getLogger(WorldSpawnPurge.class.getName());
	private static final Set<String> MOB_TYPES = Set.of("Monster", "Chest", "FeedableBeast", "FriendlyMob", "RaidBoss");

	private WorldSpawnPurge()
	{
		// Server startup spawns the world after the scripts load: sweep until it is done, then keep it clean.
		ThreadPool.schedule(() -> purge(true), 30_000);
		ThreadPool.schedule(() -> purge(true), 120_000);
		ThreadPool.scheduleAtFixedRate(() -> purge(false), 300_000, 300_000);
	}

	private static boolean isWorldMob(Spawn spawn)
	{
		final NpcTemplate template = spawn.getTemplate();
		return (spawn.getInstanceId() == 0) && (template != null) && MOB_TYPES.contains(template.getType());
	}

	private static int despawn(Spawn spawn)
	{
		spawn.stopRespawn();
		int removed = 0;
		final List<Npc> npcs = new ArrayList<>(spawn.getSpawnedNpcs());
		final Npc last = spawn.getLastSpawn();
		if ((last != null) && !npcs.contains(last))
		{
			npcs.add(last);
		}
		for (Npc npc : npcs)
		{
			if ((npc != null) && !npc.isDecayed() && (npc.getInstanceId() == 0))
			{
				npc.deleteMe();
				removed++;
			}
		}
		return removed;
	}

	private static synchronized void purge(boolean log)
	{
		int spawns = 0;
		int npcs = 0;
		int raids = 0;
		try
		{
			final RaidBossSpawnManager raidManager = RaidBossSpawnManager.getInstance();
			for (Spawn spawn : new ArrayList<>(raidManager.getSpawns().values()))
			{
				if ((spawn != null) && (spawn.getInstanceId() == 0))
				{
					npcs += despawn(spawn);
					raidManager.deleteSpawn(spawn, false);
					raids++;
				}
			}

			for (Set<Spawn> set : new ArrayList<>(SpawnTable.getInstance().getSpawnTable().values()))
			{
				for (Spawn spawn : new ArrayList<>(set))
				{
					if ((spawn != null) && spawn.isRespawnEnabled() && isWorldMob(spawn))
					{
						npcs += despawn(spawn);
						SpawnTable.getInstance().removeSpawn(spawn);
						spawns++;
					}
				}
			}
		}
		catch (Exception e)
		{
			LOGGER.warning(WorldSpawnPurge.class.getSimpleName() + ": " + e);
		}
		if (log || (spawns > 0) || (raids > 0))
		{
			LOGGER.info(WorldSpawnPurge.class.getSimpleName() + ": removed " + spawns + " world mob spawns, " + raids + " world raid bosses, " + npcs + " live NPCs.");
		}
	}

	public static void main(String[] args)
	{
		new WorldSpawnPurge();
	}
}
