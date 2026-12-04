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

import com.codename1.io.JSONParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Turns a map drawn in the [Tiled](https://www.mapeditor.org) editor into a
/// level, so levels can be made in the tool most 2D games already use.
///
/// Export the map as JSON (`.tmj`, or `.json`) with **embedded** tilesets and
/// CSV layer data (Tiled's defaults for JSON). Then:
///
/// ```java
/// import com.codename1.gaming.platformer.*;
/// import com.codename1.io.Util;
///
/// String tmjText = Util.readToString(Display.getInstance().getResourceAsStream(null, "/map.tmj"));
/// LevelData level = LevelData.parse(TiledImport.toLevelJson(tmjText));
/// ```
///
/// What is read:
///
/// - **The collision layer**: the tile layer named `collision`, or else the
///   first tile layer. A tile's kind comes from a `collision` property on the
///   tile in its tileset: `solid`, `oneway`, `slope_up`, `slope_down`,
///   `ladder`, `hazard`, `water` or `empty`. Tiles without one are solid.
/// - **Other tile layers** are art only and are listed under `"layers"`,
///   rows of global tile ids, for a game's own renderer to draw.
/// - **Objects**, from every object layer. An object's class (Tiled 1.9+) or
///   type names what it is: `spawn`, `goal` (its rectangle in whole tiles), or
///   any entity type `LevelData` or the game's `EntityFactory` knows -- `coin`,
///   `enemy`, `crate`, `door` and the rest. Its custom properties become the
///   entity's fields, so an enemy's `brain` or a door's `key` are set in Tiled.
/// - **Map properties** become the level's header: `name`, `world`,
///   `lives`, `players`, `health`, `par`, and `abilities` as a comma-separated
///   list.
///
/// Not supported, and reported as an error rather than read wrongly: infinite
/// maps, base64 or compressed layer data and external tilesets.
public final class TiledImport {
    private static final int GID_MASK = 0x1FFFFFFF;

    private TiledImport() {
    }

    /// Converts a Tiled JSON map to level JSON.
    ///
    /// #### Parameters
    ///
    /// - `tmj`: the map, as Tiled writes it
    ///
    /// #### Returns
    ///
    /// the level JSON, for `LevelData#parse(String)`
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the map uses something not supported
    @SuppressWarnings("unchecked")
    public static String toLevelJson(String tmj) {
        Map<String, Object> map;
        try {
            JSONParser p = new JSONParser();
            map = p.parseJSON(new InputStreamReader(new ByteArrayInputStream(tmj.getBytes("UTF-8")), "UTF-8"));
        } catch (IOException e) {
            throw new IllegalArgumentException("Not a Tiled JSON map: " + e.getMessage()); // NOPMD PreserveStackTrace - CLDC has no cause constructor; the message carries it
        }
        if (map == null || map.get("layers") == null) {
            throw new IllegalArgumentException("Not a Tiled JSON map: no layers");
        }
        if (Boolean.TRUE.equals(map.get("infinite")) || "true".equals(String.valueOf(map.get("infinite")))) {
            throw new IllegalArgumentException("Infinite Tiled maps are not supported; set a fixed map size");
        }
        int cols = num(map.get("width"));
        int rows = num(map.get("height"));
        int tw = num(map.get("tilewidth"));
        int th = num(map.get("tileheight"));
        if (cols <= 0 || rows <= 0 || tw <= 0 || tw != th) {
            throw new IllegalArgumentException("A Tiled map needs a size and square tiles");
        }
        Map<Integer, Character> kinds = tileKinds(listOrNull(map.get("tilesets"), "tilesets"));
        List<Object> layers = listOrNull(map.get("layers"), "layers");
        List<Map<String, Object>> tileLayers = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> objectLayers = new ArrayList<Map<String, Object>>();
        flatten(layers, tileLayers, objectLayers);
        Map<String, Object> collision = null;
        for (int i = 0; i < tileLayers.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed as across the engine: no iterator per walk
            if ("collision".equalsIgnoreCase(String.valueOf(tileLayers.get(i).get("name")))) {
                collision = tileLayers.get(i);
            }
        }
        if (collision == null && !tileLayers.isEmpty()) {
            collision = tileLayers.get(0);
        }
        if (collision == null) {
            throw new IllegalArgumentException("A Tiled map needs a tile layer for collision");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\"tileSize\":").append(tw);
        Map<String, Object> props = props(map);
        for (Map.Entry<String, Object> en : props.entrySet()) {
            String k = en.getKey();
            if ("abilities".equals(k)) {
                sb.append(",\"abilities\":[");
                String[] parts = split(String.valueOf(en.getValue()));
                for (int i = 0; i < parts.length; i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    LevelJson.quote(sb, parts[i]);
                }
                sb.append(']');
            } else {
                sb.append(',');
                LevelJson.quote(sb, k);
                sb.append(':');
                value(sb, en.getValue());
            }
        }
        int[] cells = data(collision, cols, rows);
        sb.append(",\"tiles\":[");
        for (int r = 0; r < rows; r++) {
            StringBuilder row = new StringBuilder(cols);
            for (int c = 0; c < cols; c++) {
                int gid = cells[r * cols + c] & GID_MASK;
                if (gid == 0) {
                    row.append('.');
                } else {
                    Character k = kinds.get(Integer.valueOf(gid));
                    row.append(k == null ? '#' : k.charValue());
                }
            }
            if (r > 0) {
                sb.append(',');
            }
            LevelJson.quote(sb, row.toString());
        }
        sb.append(']');
        StringBuilder art = new StringBuilder();
        for (int i = 0; i < tileLayers.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed as across the engine: no iterator per walk
            Map<String, Object> l = tileLayers.get(i);
            if (l == collision) { // NOPMD CompareObjectsWithEquals - identity is intended
                continue;
            }
            int[] d = data(l, cols, rows);
            art.append(art.length() == 0 ? "" : ",").append("{\"name\":");
            LevelJson.quote(art, String.valueOf(l.get("name")));
            art.append(",\"gids\":[");
            for (int k = 0; k < d.length; k++) {
                if (k > 0) {
                    art.append(',');
                }
                art.append(d[k] & GID_MASK);
            }
            art.append("]}");
        }
        if (art.length() > 0) {
            sb.append(",\"layers\":[").append(art).append(']');
        }
        StringBuilder ents = new StringBuilder();
        boolean spawn = false;
        for (int i = 0; i < objectLayers.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed as across the engine: no iterator per walk
            List<Object> objs = listOrNull(objectLayers.get(i).get("objects"), "objects");
            if (objs == null) {
                continue;
            }
            for (int k = 0; k < objs.size(); k++) { // NOPMD ForLoopCanBeForeach - indexed as across the engine: no iterator per walk
                Map<String, Object> o = mapOf(objs.get(k), "object");
                String type = str(o.get("class"));
                if (type.length() == 0) {
                    type = str(o.get("type"));
                }
                if (type.length() == 0) {
                    type = str(o.get("name"));
                }
                double ox = dbl(o.get("x"));
                double oy = dbl(o.get("y"));
                // A tile object is anchored at its bottom-left, a shape at its top-left.
                if (o.get("gid") != null) {
                    oy -= dbl(o.get("height"));
                }
                int col = (int) Math.floor(ox / tw + 0.001);
                int row = (int) Math.floor(oy / th + 0.001);
                int wTiles = Math.max(1, (int) Math.round(dbl(o.get("width")) / tw));
                int hTiles = Math.max(1, (int) Math.round(dbl(o.get("height")) / th));
                if ("spawn".equalsIgnoreCase(type)) {
                    sb.append(",\"spawn\":[").append(col).append(',').append(row + hTiles - 1).append(']');
                    spawn = true;
                    continue;
                }
                if ("goal".equalsIgnoreCase(type)) {
                    sb.append(",\"goal\":[").append(col).append(',').append(row).append(',').append(wTiles)
                            .append(',').append(hTiles).append(']');
                    continue;
                }
                if (type.length() == 0) {
                    continue;
                }
                ents.append(ents.length() == 0 ? "" : ",").append("{\"type\":");
                LevelJson.quote(ents, type);
                ents.append(",\"at\":[").append(col).append(',').append(row).append(']');
                Map<String, Object> op = props(o);
                if (!op.containsKey("w") && wTiles > 1) {
                    op.put("w", Integer.valueOf(wTiles));
                }
                if (!op.containsKey("h") && hTiles > 1) {
                    op.put("h", Integer.valueOf(hTiles));
                }
                for (Map.Entry<String, Object> en : op.entrySet()) {
                    ents.append(',');
                    LevelJson.quote(ents, en.getKey());
                    ents.append(':');
                    value(ents, en.getValue());
                }
                ents.append('}');
            }
        }
        if (!spawn) {
            throw new IllegalArgumentException("A Tiled map needs an object of class \"spawn\"");
        }
        sb.append(",\"entities\":[").append(ents).append("]}");
        return sb.toString();
    }

    // Every JSON value is type-checked before it is cast: on iOS a failed cast
    // does not throw (ParparVM's CHECKCAST is unchecked), so a malformed file
    // must be refused here, with the IllegalArgumentException the API promises.
    @SuppressWarnings("unchecked")
    private static List<Object> listOrNull(Object o, String what) {
        if (o == null) {
            return null;
        }
        if (!(o instanceof List)) {
            throw new IllegalArgumentException("\"" + what + "\" is not a list");
        }
        return (List<Object>) o;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapOf(Object o, String what) {
        if (!(o instanceof Map)) {
            throw new IllegalArgumentException("A " + what + " is not an object");
        }
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    private static void flatten(List<Object> layers, List<Map<String, Object>> tiles,
            List<Map<String, Object>> objects) {
        for (int i = 0; i < layers.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed as across the engine: no iterator per walk
            Map<String, Object> l = mapOf(layers.get(i), "layer");
            String type = str(l.get("type"));
            if ("tilelayer".equals(type)) {
                tiles.add(l);
            } else if ("objectgroup".equals(type)) {
                objects.add(l);
            } else if ("group".equals(type) && l.get("layers") instanceof List) {
                flatten(listOrNull(l.get("layers"), "layers"), tiles, objects);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static int[] data(Map<String, Object> layer, int cols, int rows) {
        if (layer.get("chunks") != null) {
            throw new IllegalArgumentException("Infinite Tiled maps are not supported; set a fixed map size");
        }
        Object d = layer.get("data");
        if (!(d instanceof List)) {
            throw new IllegalArgumentException("Layer \"" + layer.get("name")
                    + "\" is not CSV; set the layer format to CSV in the map properties");
        }
        List<Object> list = (List<Object>) d;
        if (list.size() != cols * rows) {
            throw new IllegalArgumentException("Layer \"" + layer.get("name") + "\" does not match the map size");
        }
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = (int) (long) dbl(list.get(i));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, Character> tileKinds(List<Object> tilesets) {
        Map<Integer, Character> out = new HashMap<Integer, Character>();
        if (tilesets == null) {
            return out;
        }
        for (int i = 0; i < tilesets.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed as across the engine: no iterator per walk
            Map<String, Object> ts = mapOf(tilesets.get(i), "tileset");
            if (ts.get("source") != null) {
                throw new IllegalArgumentException("External tileset " + ts.get("source")
                        + " is not supported; embed it (Map > Embed Tilesets)");
            }
            int first = num(ts.get("firstgid"));
            List<Object> tiles = listOrNull(ts.get("tiles"), "tiles");
            if (tiles == null) {
                continue;
            }
            for (int k = 0; k < tiles.size(); k++) { // NOPMD ForLoopCanBeForeach - indexed as across the engine: no iterator per walk
                Map<String, Object> t = mapOf(tiles.get(k), "tile");
                Object kind = props(t).get("collision");
                if (kind != null) {
                    out.put(Integer.valueOf(first + num(t.get("id"))), Character.valueOf(kindChar(String.valueOf(kind))));
                }
            }
        }
        return out;
    }

    private static char kindChar(String kind) {
        String k = kind.trim();
        if ("empty".equalsIgnoreCase(k) || "none".equalsIgnoreCase(k)) {
            return '.';
        }
        if ("oneway".equalsIgnoreCase(k) || "one_way".equalsIgnoreCase(k) || "platform".equalsIgnoreCase(k)) {
            return '=';
        }
        if ("slope_up".equalsIgnoreCase(k)) {
            return '/';
        }
        if ("slope_down".equalsIgnoreCase(k)) {
            return '\\';
        }
        if ("ladder".equalsIgnoreCase(k)) {
            return 'H';
        }
        if ("hazard".equalsIgnoreCase(k) || "spikes".equalsIgnoreCase(k)) {
            return '^';
        }
        if ("water".equalsIgnoreCase(k)) {
            return '~';
        }
        return '#';
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> props(Map<String, Object> o) {
        Map<String, Object> out = new java.util.LinkedHashMap<String, Object>();
        Object p = o.get("properties");
        if (p instanceof List) {
            List<Object> list = (List<Object>) p;
            for (int i = 0; i < list.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed as across the engine: no iterator per walk
                Map<String, Object> e = mapOf(list.get(i), "property");
                out.put(String.valueOf(e.get("name")), e.get("value"));
            }
        }
        return out;
    }

    private static void value(StringBuilder sb, Object v) {
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (d == Math.floor(d) && Math.abs(d) < 1e9) {
                sb.append((long) d);
            } else {
                sb.append(d);
            }
        } else if (v instanceof Boolean) {
            sb.append(((Boolean) v).booleanValue() ? "true" : "false");
        } else if ("true".equals(v) || "false".equals(v)) {
            sb.append(v);
        } else {
            LevelJson.quote(sb, v == null ? "" : String.valueOf(v));
        }
    }

    private static String[] split(String s) {
        List<String> parts = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == ',') {
                String p = s.substring(start, i).trim();
                if (p.length() > 0) {
                    parts.add(p);
                }
                start = i + 1;
            }
        }
        return parts.toArray(new String[parts.size()]);
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static int num(Object o) {
        return (int) dbl(o);
    }

    private static double dbl(Object o) {
        if (o instanceof Number) {
            return ((Number) o).doubleValue();
        }
        if (o instanceof String) {
            try {
                return Double.parseDouble((String) o);
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return 0;
    }
}
