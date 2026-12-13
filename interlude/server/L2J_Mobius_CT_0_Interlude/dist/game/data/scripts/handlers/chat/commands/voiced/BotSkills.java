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
import java.util.List;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.groups.Party;
import org.l2jmobius.gameserver.handler.IVoicedCommandHandler;
import org.l2jmobius.gameserver.managers.AiBotManager;
import org.l2jmobius.gameserver.mechanics.skill.Skill;
import org.l2jmobius.gameserver.network.serverpackets.NpcHtmlMessage;

/**
 * Voiced command (.botskills) to choose which skills the AI bots in your party use.
 * <ul>
 * <li>.botskills - list the bots in your party</li>
 * <li>.botskills &lt;botId&gt; [page] - skill list of one bot</li>
 * <li>.botskills &lt;botId&gt; t &lt;skillId&gt; [page] - switch a skill on or off</li>
 * <li>.botskills &lt;botId&gt; all|none|reset - select everything, nothing, or go back to default</li>
 * <li>.botskills &lt;botId&gt; heal &lt;percent&gt; - heal party members below this HP percent</li>
 * </ul>
 */
public class BotSkills implements IVoicedCommandHandler
{
	private static final String[] VOICED_COMMANDS =
	{
		"botskills"
	};

	private static final int PAGE_SIZE = 12;
	private static final int[] HEAL_STEPS =
	{
		50,
		60,
		70,
		80,
		90
	};

	@Override
	public boolean onCommand(String command, Player player, String params)
	{
		if (player == null)
		{
			return false;
		}

		final AiBotManager manager = AiBotManager.getInstance();
		final String[] args = ((params == null) || params.isBlank()) ? new String[0] : params.trim().split("\\s+");
		if (args.length == 0)
		{
			showBotList(player, manager);
			return true;
		}

		final Player bot = findPartyBot(player, manager, args[0]);
		if (bot == null)
		{
			player.sendMessage("Цього бота немає у твоєму паті.");
			showBotList(player, manager);
			return true;
		}

		int page = 0;
		if (args.length >= 2)
		{
			switch (args[1].toLowerCase())
			{
				case "t":
				{
					if (args.length >= 3)
					{
						manager.togglePartySkill(bot, parseInt(args[2], -1));
					}
					page = (args.length >= 4) ? parseInt(args[3], 0) : 0;
					break;
				}
				case "all":
				{
					manager.setAllPartySkills(bot, true);
					break;
				}
				case "none":
				{
					manager.setAllPartySkills(bot, false);
					break;
				}
				case "reset":
				{
					manager.resetPartySkills(bot);
					player.sendMessage(bot.getName() + ": скіли скинуто до стандартних.");
					break;
				}
				case "heal":
				{
					if (args.length >= 3)
					{
						manager.setPartyHealPercent(bot, parseInt(args[2], AiBotManager.DEFAULT_PARTY_HEAL_PCT));
					}
					break;
				}
				default:
				{
					page = parseInt(args[1], 0);
					break;
				}
			}
		}

		showBotSkills(player, manager, bot, page);
		return true;
	}

	private static int parseInt(String value, int fallback)
	{
		try
		{
			return Integer.parseInt(value);
		}
		catch (NumberFormatException e)
		{
			return fallback;
		}
	}

	private static List<Player> getPartyBots(Player player, AiBotManager manager)
	{
		final List<Player> bots = new ArrayList<>();
		final Party party = player.getParty();
		if (party == null)
		{
			return bots;
		}
		for (Player member : party.getMembers())
		{
			if ((member != null) && (member != player) && manager.isBot(member))
			{
				bots.add(member);
			}
		}
		return bots;
	}

	private static Player findPartyBot(Player player, AiBotManager manager, String id)
	{
		final Player bot = World.getPlayer(parseInt(id, -1));
		if ((bot == null) || !manager.isBot(bot) || (player.getParty() == null) || (bot.getParty() != player.getParty()) || manager.isBot(player))
		{
			return null;
		}
		return bot;
	}

	private static void appendHeader(StringBuilder sb, String title, String subtitle)
	{
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"171A21\">");
		sb.append("<tr><td fixwidth=266 align=center><font color=\"E2C285\">").append(title).append("</font></td></tr>");
		sb.append("<tr><td fixwidth=266 align=center><font color=\"8E95A5\">").append(subtitle).append("</font></td></tr>");
		sb.append("<tr><td fixwidth=266 align=center><img src=\"L2UI.SquareGray\" width=266 height=1></td></tr>");
		sb.append("</table>");
	}

	private static void appendButton(StringBuilder sb, String label, String bypass, int width)
	{
		sb.append("<button value=\"").append(label).append("\" action=\"bypass voice .botskills ").append(bypass).append("\" width=").append(width).append(" height=20 back=\"L2UI_CH3.smallbutton2_over\" fore=\"L2UI_CH3.smallbutton2\">");
	}

	private void showBotList(Player player, AiBotManager manager)
	{
		final StringBuilder sb = new StringBuilder(2048);
		sb.append("<html><title>Bot Skills</title><body><center>");
		appendHeader(sb, "СКІЛИ БОТІВ У ПАТІ", "Обери бота, щоб налаштувати його скіли");

		final List<Player> bots = getPartyBots(player, manager);
		if (bots.isEmpty())
		{
			sb.append("<br><font color=\"8E95A5\">У твоєму паті немає ботів.<br1>Запроси бота: /invite ім'я</font>");
		}
		int row = 0;
		for (Player bot : bots)
		{
			final String bg = ((row++ % 2) == 0) ? "171A21" : "1D212B";
			final boolean custom = manager.getCustomPartySkills(bot) != null;
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"").append(bg).append("\"><tr>");
			sb.append("<td fixwidth=196><font color=\"E6E8EC\">").append(bot.getName()).append("</font> <font color=\"8E95A5\">").append(bot.getLevel()).append(" lv</font><br1>");
			sb.append("<font color=\"8E95A5\">").append(bot.getPlayerClass().name()).append("</font> ");
			sb.append(custom ? "<font color=\"5CE19A\">свої</font>" : "<font color=\"8E95A5\">стандарт</font>");
			sb.append("</td><td fixwidth=70 align=right>");
			appendButton(sb, "Скіли", String.valueOf(bot.getObjectId()), 62);
			sb.append("</td></tr></table>");
		}
		sb.append("</center></body></html>");
		send(player, sb);
	}

	private void showBotSkills(Player player, AiBotManager manager, Player bot, int requestedPage)
	{
		final List<Skill> skills = manager.getConfigurableSkills(bot);
		final int pages = Math.max(1, (skills.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		final int page = Math.max(0, Math.min(pages - 1, requestedPage));
		final int botId = bot.getObjectId();
		final boolean custom = manager.getCustomPartySkills(bot) != null;

		final StringBuilder sb = new StringBuilder(6144);
		sb.append("<html><title>Bot Skills</title><body><center>");
		appendHeader(sb, bot.getName() + " (" + bot.getLevel() + " lv)", custom ? "Свій набір скілів (діє, поки бот у твоєму паті)" : "Стандартний набір: атакуючі скіли + хіл");

		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1D212B\"><tr>");
		sb.append("<td fixwidth=66 align=center>");
		appendButton(sb, "Усі", botId + " all", 62);
		sb.append("</td><td fixwidth=66 align=center>");
		appendButton(sb, "Жодного", botId + " none", 62);
		sb.append("</td><td fixwidth=66 align=center>");
		appendButton(sb, "Стандарт", botId + " reset", 62);
		sb.append("</td><td fixwidth=66 align=center>");
		appendButton(sb, "Назад", "", 62);
		sb.append("</td></tr></table>");

		final int healPct = manager.getPartyHealPercent(bot);
		sb.append("<table width=270 border=0 cellspacing=0 cellpadding=1 bgcolor=\"1F242E\"><tr>");
		sb.append("<td fixwidth=60><font color=\"E2C285\">Хіл при</font></td>");
		for (int pct : HEAL_STEPS)
		{
			sb.append("<td fixwidth=42 align=center>");
			if (pct == healPct)
			{
				sb.append("<font color=\"5CE19A\">").append(pct).append("%</font>");
			}
			else
			{
				appendButton(sb, pct + "%", botId + " heal " + pct, 40);
			}
			sb.append("</td>");
		}
		sb.append("</tr></table>");

		if (skills.isEmpty())
		{
			sb.append("<br><font color=\"8E95A5\">У бота немає активних скілів.</font>");
		}

		final int from = page * PAGE_SIZE;
		final int to = Math.min(skills.size(), from + PAGE_SIZE);
		for (int i = from; i < to; i++)
		{
			final Skill skill = skills.get(i);
			final boolean enabled = manager.isPartySkillEnabled(bot, skill);
			final String role = AiBotManager.getSkillRole(skill);
			final String roleColor = "ATK".equals(role) ? "E06C75" : "HEAL".equals(role) ? "5CE19A" : "61AFEF";
			final String bg = ((i % 2) == 0) ? "171A21" : "1D212B";
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=1 bgcolor=\"").append(bg).append("\"><tr>");
			sb.append("<td fixwidth=34><img src=\"").append(skill.getIcon()).append("\" width=32 height=32></td>");
			sb.append("<td fixwidth=168>").append(enabled ? "<font color=\"E6E8EC\">" : "<font color=\"6B7180\">").append(skill.getName()).append("</font>");
			sb.append("<br1><font color=\"").append(roleColor).append("\">").append(role).append("</font> <font color=\"8E95A5\">Lv ").append(skill.getLevel()).append("</font></td>");
			sb.append("<td fixwidth=64 align=right>");
			appendButton(sb, enabled ? "ON" : "OFF", botId + " t " + skill.getId() + " " + page, 56);
			sb.append("</td></tr></table>");
		}

		if (pages > 1)
		{
			sb.append("<table width=270 border=0 cellspacing=0 cellpadding=2 bgcolor=\"1D212B\"><tr>");
			sb.append("<td fixwidth=80 align=left>");
			if (page > 0)
			{
				appendButton(sb, "Назад", botId + " " + (page - 1), 50);
			}
			sb.append("</td><td fixwidth=106 align=center><font color=\"8E95A5\">").append(page + 1).append(" / ").append(pages).append("</font></td><td fixwidth=80 align=right>");
			if (page < (pages - 1))
			{
				appendButton(sb, "Далі", botId + " " + (page + 1), 50);
			}
			sb.append("</td></tr></table>");
		}

		sb.append("<br><font color=\"8E95A5\">ATK - б'є ціль, BUFF - тримає на собі, HEAL - лікує паті.</font>");
		sb.append("</center></body></html>");
		send(player, sb);
	}

	private static void send(Player player, StringBuilder sb)
	{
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
