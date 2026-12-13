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
package org.l2jmobius.gameserver.entity.actor.holders.player;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.network.enums.ChatType;

public final class PlayerChatHistory
{
	private static final int MAX_MESSAGES = 150;
	private static volatile Predicate<Player> _enabled = player -> false;
	private final Deque<Message> _messages = new ArrayDeque<>();
	private long _lastId;
	private long _lastSent;

	public record Message(long id, long time, ChatType channel, String name, String text, boolean outgoing)
	{
	}

	public static void setEnabledFor(Predicate<Player> enabled)
	{
		_enabled = enabled;
	}

	public static boolean isEnabled(Player player)
	{
		return _enabled.test(player);
	}

	public synchronized void append(ChatType channel, String name, String text, boolean outgoing)
	{
		if (_messages.size() == MAX_MESSAGES)
		{
			_messages.removeFirst();
		}
		_messages.addLast(new Message(++_lastId, System.currentTimeMillis(), channel, name, text, outgoing));
	}

	public synchronized List<Message> messages()
	{
		return List.copyOf(_messages);
	}

	public synchronized long lastId()
	{
		return _lastId;
	}

	public synchronized boolean reserveSend()
	{
		final long now = System.nanoTime();
		if ((_lastSent != 0) && ((now - _lastSent) < 750_000_000L))
		{
			return false;
		}
		_lastSent = now;
		return true;
	}
}
