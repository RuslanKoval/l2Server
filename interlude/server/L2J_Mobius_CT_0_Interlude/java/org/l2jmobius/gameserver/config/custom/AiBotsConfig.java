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
package org.l2jmobius.gameserver.config.custom;

import org.l2jmobius.commons.util.ConfigReader;

/**
 * Loads configuration for autonomous real-player AI bots.
 */
public class AiBotsConfig
{
	private static final String AI_BOTS_CONFIG_FILE = "./config/Custom/AiBots.ini";
	
	public static boolean ENABLE_AI_BOTS;
	public static String AI_BOT_ACCOUNT_NAME;
	public static int AI_BOT_COUNT;
	public static int AI_BOT_TRADER_COUNT;
	public static boolean AI_BOT_AUTO_ACCEPT_PARTY;
	public static boolean AI_BOT_CHAT_ENABLED;
	public static int AI_BOT_CHAT_INTERVAL_SECONDS;
	public static int AI_BOT_TICK_SECONDS;
	
	public static void load()
	{
		final ConfigReader config = new ConfigReader(AI_BOTS_CONFIG_FILE);
		ENABLE_AI_BOTS = config.getBoolean("EnableAiBots", true);
		AI_BOT_ACCOUNT_NAME = config.getString("AiBotAccountName", "aibots");
		AI_BOT_COUNT = config.getInt("AiBotCount", 25);
		AI_BOT_TRADER_COUNT = config.getInt("AiBotTraderCount", 5);
		AI_BOT_AUTO_ACCEPT_PARTY = config.getBoolean("AiBotAutoAcceptParty", true);
		AI_BOT_CHAT_ENABLED = config.getBoolean("AiBotChatEnabled", true);
		AI_BOT_CHAT_INTERVAL_SECONDS = Math.max(10, config.getInt("AiBotChatIntervalSeconds", 45));
		AI_BOT_TICK_SECONDS = Math.max(3, config.getInt("AiBotTickSeconds", 10));
	}
}
