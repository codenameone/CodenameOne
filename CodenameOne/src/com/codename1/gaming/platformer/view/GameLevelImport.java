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
import com.codename1.gaming.platformer.LevelJson;

import java.util.Iterator;
import java.util.Map;

/// Turns a `GameLevel` -- what the game builder and `com.codename1.gaming.level`
/// author -- into a platformer `LevelData`.
///
/// The two describe different things on purpose. A `GameLevel` is authoring
/// data for any game: layers of painted tiles and placed elements, positions in
/// doubles, resolved to sprites or models by a `LevelRealizer`, optionally
/// streamed by region through a `GameWorld`. A `LevelData` is the input of a
/// deterministic simulation that a server replays: whole tiles with collision
/// meaning, 16.16 fixed point, no images and no doubles, so it can be marked
/// `@SharedWithBackend`. A common base class would have to hold neither the
/// sprites nor the doubles, which leaves nothing worth sharing; the connection is
/// this one-way import instead, done once when a level is loaded.
///
/// Tiles come from every `Layer.Kind#TILE` layer: each painted asset is looked
/// up in `tiles` and becomes that `Tile` character (`#`, `=`, `H`, ...); an
/// asset missing from the map is decoration and stays empty. Elements become
/// entries of `entities`, typed by `entities.get(assetId)`, at the cell their
/// center is in, with their properties copied over. The types `spawn` and `goal`
/// set the level's spawn and goal instead. Anything unmapped is skipped.
///
/// ```java {class="cn1-no-try"}
/// Map<String, Character> tiles = new HashMap<String, Character>();
/// tiles.put("grass", Character.valueOf('#'));
/// Map<String, String> entities = new HashMap<String, String>();
/// entities.put("coin", "coin");
/// entities.put("start", "spawn");
/// PlatformWorld world = GameLevelImport.toLevelData(level, tiles, entities).createWorld(seed);
/// ```
public final class GameLevelImport {
    private GameLevelImport() {
    }

    /// Converts a level.
    ///
    /// #### Parameters
    ///
    /// - `level`: the authored level; its grid size and tile size are kept
    /// - `tiles`: asset id to `Tile` character
    /// - `entities`: asset id to `LevelData` entity type, or `spawn`/`goal`
    ///
    /// #### Returns
    ///
    /// the level data
    public static LevelData toLevelData(GameLevel level, Map<String, Character> tiles, Map<String, String> entities) {
        int cols = Math.max(1, level.getCols());
        int rows = Math.max(1, level.getRows());
        int ts = Math.max(1, level.getTileSize());
        StringBuilder[] grid = new StringBuilder[rows];
        for (int r = 0; r < rows; r++) {
            grid[r] = new StringBuilder(cols);
            for (int c = 0; c < cols; c++) {
                grid[r].append('.');
            }
        }
        for (Layer layer : level.layers()) {
            if (layer.getKind() != Layer.Kind.TILE) {
                continue;
            }
            for (Map.Entry<String, String> e : layer.tiles().entrySet()) {
                Character ch = tiles.get(e.getValue());
                int[] cr = cell(e.getKey());
                if (ch != null && cr != null && cr[0] >= 0 && cr[0] < cols && cr[1] >= 0 && cr[1] < rows) {
                    grid[cr[1]].setCharAt(cr[0], ch.charValue());
                }
            }
        }
        StringBuilder sb = new StringBuilder("{\"tileSize\":").append(ts).append(",\"tiles\":[");
        for (int r = 0; r < rows; r++) {
            if (r > 0) {
                sb.append(',');
            }
            LevelJson.quote(sb, grid[r].toString());
        }
        sb.append("],\"entities\":[");
        boolean first = true;
        for (GameElement el : level.elements()) {
            String type = entities.get(el.getAssetId());
            if (type == null) {
                continue;
            }
            int col = (int) Math.floor(el.getX() / ts);
            int row = (int) Math.floor(el.getY() / ts);
            if ("spawn".equals(type)) {
                sb.insert(1, "\"spawn\":[" + col + "," + row + "],");
                continue;
            }
            if ("goal".equals(type)) {
                sb.insert(1, "\"goal\":[" + col + "," + row + ",1,1],");
                continue;
            }
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append("{\"type\":");
            LevelJson.quote(sb, type);
            sb.append(",\"at\":[").append(col).append(',').append(row).append(']');
            for (Iterator<Map.Entry<String, Object>> it = el.properties().entrySet().iterator(); it.hasNext();) {
                Map.Entry<String, Object> p = it.next();
                if ("type".equals(p.getKey()) || "at".equals(p.getKey())) {
                    continue;
                }
                sb.append(',');
                LevelJson.quote(sb, p.getKey());
                sb.append(':');
                value(sb, p.getValue());
            }
            sb.append('}');
        }
        sb.append("]}");
        return LevelData.parse(sb.toString());
    }

    private static void value(StringBuilder sb, Object v) {
        if (v instanceof Boolean) {
            sb.append(v);
        } else if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (d == Math.floor(d) && Math.abs(d) < 1e9) {
                sb.append((long) d);
            } else {
                sb.append(d);
            }
        } else {
            LevelJson.quote(sb, String.valueOf(v));
        }
    }

    private static int[] cell(String key) {
        int comma = key.indexOf(',');
        if (comma < 0) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(key.substring(0, comma).trim()), Integer.parseInt(key.substring(comma + 1).trim())};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
