/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

package com.codename1.gaming.platformer.view;

import com.codename1.gaming.level.GameElement;
import com.codename1.gaming.level.GameLevel;
import com.codename1.gaming.level.Layer;
import com.codename1.gaming.platformer.LevelData;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GameLevelImportTest {

    @Test
    void aGameLevelBecomesLevelData() {
        GameLevel level = new GameLevel(GameLevel.Mode.TWO_D).setGrid(5, 3, 16);
        Layer ground = new Layer("ground", Layer.Kind.TILE);
        for (int c = 0; c < 5; c++) {
            ground.putTile(c, 2, "grass");
        }
        ground.putTile(2, 1, "flower");
        level.addLayer(ground);
        level.addElement(new GameElement("s", "start").setPosition(8, 24));
        GameElement coin = new GameElement("c", "coin").setPosition(56, 24);
        coin.properties().put("value", Double.valueOf(5));
        level.addElement(coin);
        level.addElement(new GameElement("t", "tree").setPosition(40, 24));

        Map<String, Character> tiles = new HashMap<String, Character>();
        tiles.put("grass", Character.valueOf('#'));
        Map<String, String> entities = new HashMap<String, String>();
        entities.put("start", "spawn");
        entities.put("coin", "coin");
        LevelData data = GameLevelImport.toLevelData(level, tiles, entities);

        assertEquals(16, data.getTileSize());
        assertArrayEquals(new String[] {".....", ".....", "#####"}, data.getTiles());
        List<?> spawn = (List<?>) data.getJson().get("spawn");
        assertEquals(2, spawn.size());
        List<?> list = (List<?>) data.getJson().get("entities");
        assertEquals(1, list.size(), "the unmapped tree is decoration");
        Map<?, ?> e = (Map<?, ?>) list.get(0);
        assertEquals("coin", e.get("type"));
        assertNotNull(e.get("value"));
        assertNotNull(data.createWorld(1));
    }
}
