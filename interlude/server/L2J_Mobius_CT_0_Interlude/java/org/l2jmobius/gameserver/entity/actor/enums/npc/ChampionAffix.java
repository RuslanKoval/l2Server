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
package org.l2jmobius.gameserver.entity.actor.enums.npc;

import org.l2jmobius.commons.util.Rnd;

/**
 * Champion monster affixes displayed in mob titles and providing unique combat or loot behaviors.
 */
public enum ChampionAffix
{
	NONE("", ""),
	VAMPIRIC("Vampiric", "[Vampiric]"),
	EXPLOSIVE("Explosive", "[Explosive]"),
	SUMMONER("Summoner", "[Summoner]"),
	GENEROUS("Generous", "[Generous x3]");
	
	private static final ChampionAffix[] ACTIVE_AFFIXES =
	{
		VAMPIRIC,
		EXPLOSIVE,
		SUMMONER,
		GENEROUS
	};
	
	private final String _label;
	private final String _titleTag;
	
	ChampionAffix(String label, String titleTag)
	{
		_label = label;
		_titleTag = titleTag;
	}
	
	public String getLabel()
	{
		return _label;
	}
	
	public String getTitleTag()
	{
		return _titleTag;
	}
	
	public static ChampionAffix randomAffix()
	{
		return ACTIVE_AFFIXES[Rnd.get(ACTIVE_AFFIXES.length)];
	}
}
