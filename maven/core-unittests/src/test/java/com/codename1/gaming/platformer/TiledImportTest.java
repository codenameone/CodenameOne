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
package com.codename1.gaming.platformer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// A map as Tiled 1.10 exports it becomes a playable level.
class TiledImportTest {
    // 6 x 4, 16px tiles. Tileset ids: 0 solid (no property), 1 oneway, 2 spikes.
    // A decoration layer, a flipped tile (high bits) and a group layer.
    private static final String MAP = "{\"compressionlevel\":-1,\"height\":4,\"infinite\":false,"
            + "\"layers\":[{\"data\":[0,0,0,0,0,0, 0,0,2,2,0,0, 0,0,0,0,0,3, 1,1,1,1,1,2147483649],"
            + "\"height\":4,\"id\":1,\"name\":\"collision\",\"type\":\"tilelayer\",\"width\":6,\"x\":0,\"y\":0},"
            + "{\"data\":[0,0,0,0,0,0, 0,0,0,0,0,0, 0,0,0,0,0,0, 7,7,7,7,7,7],\"height\":4,\"name\":\"deco\","
            + "\"type\":\"tilelayer\",\"width\":6},"
            + "{\"type\":\"group\",\"name\":\"things\",\"layers\":[{\"type\":\"objectgroup\",\"name\":\"obj\",\"objects\":["
            + "{\"class\":\"spawn\",\"x\":16,\"y\":32,\"width\":16,\"height\":16},"
            + "{\"type\":\"goal\",\"x\":64,\"y\":16,\"width\":16,\"height\":32},"
            + "{\"class\":\"coin\",\"gid\":5,\"x\":48,\"y\":48,\"width\":16,\"height\":16},"
            + "{\"class\":\"enemy\",\"x\":32,\"y\":32,\"width\":16,\"height\":16,\"properties\":["
            + "{\"name\":\"brain\",\"type\":\"string\",\"value\":\"walker\"},"
            + "{\"name\":\"hp\",\"type\":\"int\",\"value\":3},"
            + "{\"name\":\"stompable\",\"type\":\"bool\",\"value\":false}]}]}]}],"
            + "\"properties\":[{\"name\":\"name\",\"type\":\"string\",\"value\":\"Imported\"},"
            + "{\"name\":\"abilities\",\"type\":\"string\",\"value\":\"move, jump\"},"
            + "{\"name\":\"lives\",\"type\":\"int\",\"value\":3}],"
            + "\"tileheight\":16,\"tilewidth\":16,\"type\":\"map\",\"version\":\"1.10\",\"width\":6,"
            + "\"tilesets\":[{\"firstgid\":1,\"name\":\"t\",\"tilecount\":8,\"tiles\":["
            + "{\"id\":1,\"properties\":[{\"name\":\"collision\",\"type\":\"string\",\"value\":\"oneway\"}]},"
            + "{\"id\":2,\"properties\":[{\"name\":\"collision\",\"type\":\"string\",\"value\":\"spikes\"}]}]}]}";

    @Test
    void readsTilesObjectsAndHeader() {
        LevelData level = LevelData.parse(TiledImport.toLevelJson(MAP));
        assertEquals("Imported", level.getName());
        PlatformWorld w = level.createWorld(1);
        TileGrid g = w.getGrid();
        assertEquals(6, g.getCols());
        assertEquals(Tile.ONE_WAY, g.get(2, 1));
        assertEquals(Tile.HAZARD, g.get(5, 2));
        assertEquals(Tile.SOLID, g.get(0, 3));
        assertEquals(Tile.SOLID, g.get(5, 3), "a flipped tile keeps its kind");
        assertEquals(Tile.EMPTY, g.get(0, 0));
        assertEquals(3, w.getLives());
        assertEquals(2, w.getActors().size(), "the hero and the enemy");
        assertEquals(1, w.getEntities().size(), "the coin");
        int[] goal = w.getGoal();
        assertEquals(Fx.of(64), goal[0]);
        assertEquals(Fx.of(32), goal[3]);
        assertFalse(w.getActors().get(1).isStompable());
    }

    @Test
    void refusesWhatItCannotRead() {
        assertThrows(IllegalArgumentException.class,
                () -> TiledImport.toLevelJson(MAP.replace("\"infinite\":false", "\"infinite\":true")));
        assertThrows(IllegalArgumentException.class,
                () -> TiledImport.toLevelJson(MAP.replace("{\"firstgid\":1,\"name\":\"t\"", "{\"firstgid\":1,\"source\":\"t.tsj\"")));
        assertThrows(IllegalArgumentException.class,
                () -> TiledImport.toLevelJson(MAP.replace("\"class\":\"spawn\"", "\"class\":\"nothing\"")));
        // Wrong JSON shapes are refused, never cast blindly (a cast does not
        // throw on iOS).
        assertThrows(IllegalArgumentException.class,
                () -> TiledImport.toLevelJson(MAP.replace("\"tilesets\":[", "\"tilesets\":5,\"x\":[")));
        assertThrows(IllegalArgumentException.class,
                () -> TiledImport.toLevelJson(MAP.replaceFirst("\"layers\":\\[", "\"layers\":[7,")));
    }
}
