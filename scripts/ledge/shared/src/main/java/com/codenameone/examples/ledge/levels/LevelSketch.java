/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.ledge.levels;

import com.codename1.gaming.platformer.LevelJson;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Turns a level sketch into level JSON: the same conversion as
/// `tools/sketch.py`, in Java, so the on-device editor and the server's level
/// generator speak the format the shipped levels are written in.
///
/// A sketch is a JSON header (name, theme, abilities, tuning, platforms...),
/// a line holding only `---`, then the level's tile rows with its things
/// drawn in. Tile characters are the engine's own (`Tile`); these letters
/// place things and leave an empty cell behind:
///
/// ```
/// S spawn     X goal       C checkpoint  o coin     * gem      h heart
/// 1 life      k key        D door (2 tall, needs a key)        s spring
/// % crumble   L lever      P plate        | gate (channel 1, 3 tall)
/// e slime     w beetle     B brute        T turret   F frog     V bat
/// Z boss      J jetpack    G glide
/// ```
public final class LevelSketch {
    /// Every letter that places a thing, for an editor's palette.
    public static final String THINGS = "SXCo*h1kDs%LP|ewBTFVZJG";

    private LevelSketch() {
    }

    /// Converts a sketch.
    ///
    /// #### Parameters
    ///
    /// - `sketch`: the sketch text
    ///
    /// #### Returns
    ///
    /// the level JSON
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the sketch has no `---` line, its
    ///   header is not a JSON object, or it has no rows
    @SuppressWarnings("unchecked")
    public static String compile(String sketch) {
        String text = sketch.replace("\r\n", "\n");
        int cut = text.indexOf("\n---\n");
        if (cut < 0) {
            throw new IllegalArgumentException("a sketch needs a line holding only ---");
        }
        Object parsed = LevelJson.parse(text.substring(0, cut));
        if (!(parsed instanceof Map)) {
            throw new IllegalArgumentException("the sketch header must be a JSON object");
        }
        Map<String, Object> level = new LinkedHashMap<String, Object>((Map<String, Object>) parsed);
        List<String> rows = new ArrayList<String>();
        String body = text.substring(cut + 5);
        int start = 0;
        while (start <= body.length()) {
            int nl = body.indexOf('\n', start);
            String line = nl < 0 ? body.substring(start) : body.substring(start, nl);
            rows.add(line);
            if (nl < 0) {
                break;
            }
            start = nl + 1;
        }
        while (!rows.isEmpty() && rows.get(rows.size() - 1).trim().length() == 0) {
            rows.remove(rows.size() - 1);
        }
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("the sketch has no rows");
        }
        int width = 0;
        for (int i = 0; i < rows.size(); i++) {
            width = Math.max(width, rows.get(i).length());
        }
        List<Object> entities = new ArrayList<Object>();
        Object given = level.remove("entities");
        if (given instanceof List) {
            entities.addAll((List<Object>) given);
        }
        List<Object> tiles = new ArrayList<Object>();
        for (int r = 0; r < rows.size(); r++) {
            String line = rows.get(r);
            StringBuilder out = new StringBuilder(width);
            for (int c = 0; c < width; c++) {
                char ch = c < line.length() ? line.charAt(c) : '.';
                if (place(ch, c, r, level, entities)) {
                    out.append('.');
                } else {
                    out.append(ch);
                }
            }
            tiles.add(out.toString());
        }
        level.put("tiles", tiles);
        level.put("entities", entities);
        StringBuilder sb = new StringBuilder();
        write(sb, level);
        return sb.toString();
    }

    private static boolean place(char ch, int c, int r, Map<String, Object> level, List<Object> ents) {
        switch (ch) {
            case 'S':
                level.put("spawn", ints(c, r));
                return true;
            case 'X':
                level.put("goal", ints(c, r - 1, 1, 2));
                return true;
            case 'o':
                return add(ents, thing("coin", c, r));
            case '*':
                return add(ents, thing("gem", c, r));
            case 'h':
                return add(ents, thing("heart", c, r));
            case '1':
                return add(ents, thing("life", c, r));
            case 's':
                return add(ents, thing("spring", c, r));
            case 'C':
                return add(ents, thing("checkpoint", c, r));
            case 'k':
                return add(ents, with(thing("key", c, r), "name", "gold"));
            case 'D':
                return add(ents, with(with(thing("door", c, r - 1), "key", "gold"), "h", 2));
            case '%':
                return add(ents, with(with(thing("crumble", c, r), "delay", 24), "respawn", 240));
            case 'L':
                return add(ents, with(thing("lever", c, r), "channel", 1));
            case 'P':
                return add(ents, with(thing("plate", c, r), "channel", 1));
            case '|':
                return add(ents, with(with(thing("gate", c, r - 2), "channel", 1), "h", 3));
            case 'J':
                return add(ents, with(thing("powerup", c, r), "name", "jetpack"));
            case 'G':
                return add(ents, with(thing("powerup", c, r), "name", "glide"));
            case 'e':
                return add(ents, enemy(c, r, "slime", "patrol", "speed", 0.6));
            case 'w':
                return add(ents, enemy(c, r, "beetle", "walker", "speed", 0.8));
            case 'B':
                return add(ents, with(with(enemy(c, r, "brute", "chase", "speed", 1.1), "range", 7), "hp", 2));
            case 'T':
                return add(ents, with(with(enemy(c, r, "turret", "turret", null, 0), "interval", 90), "range", 12));
            case 'F':
                return add(ents, with(enemy(c, r, "frog", "hopper", null, 0), "interval", 80));
            case 'V':
                return add(ents, with(enemy(c, r, "bat", "flyer", "speed", 0.9), "range", 6));
            case 'Z': {
                Map<String, Object> z = enemy(c, r, "golem", "boss", null, 0);
                with(with(with(with(with(with(z, "hp", 8), "opens", 1), "w", 2), "h", 2), "speed", 1.0), "range", 14);
                return add(ents, z);
            }
            default:
                return false;
        }
    }

    private static boolean add(List<Object> ents, Map<String, Object> e) {
        ents.add(e);
        return true;
    }

    private static Map<String, Object> thing(String type, int c, int r) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("type", type);
        m.put("at", ints(c, r));
        return m;
    }

    private static Map<String, Object> enemy(int c, int r, String kind, String brain, String numKey, double num) {
        Map<String, Object> m = thing("enemy", c, r);
        m.put("kind", kind);
        m.put("brain", brain);
        if (numKey != null) {
            m.put(numKey, new Double(num));
        }
        return m;
    }

    private static Map<String, Object> with(Map<String, Object> m, String k, Object v) {
        m.put(k, v instanceof Integer ? new Long(((Integer) v).intValue()) : v);
        return m;
    }

    private static List<Object> ints(int... v) {
        List<Object> l = new ArrayList<Object>(v.length);
        for (int i = 0; i < v.length; i++) {
            l.add(new Long(v[i]));
        }
        return l;
    }

    private static void fixed(StringBuilder sb, int fx) {
        if (fx < 0) {
            sb.append('-');
        }
        long a = Math.abs((long) fx);
        sb.append(a >> 16);
        if ((a & 0xffff) == 0) {
            return;
        }
        // A quarter step above the value: a reader that truncates and one
        // that rounds to nearest both land back on exactly `fx`.
        long frac = ((a & 0xffff) << 2) + 1;
        sb.append('.');
        while (frac != 0) {
            frac *= 10;
            sb.append((char) ('0' + (frac >> 18)));
            frac &= 0x3ffff;
        }
    }

    @SuppressWarnings("unchecked")
    private static void write(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof String) {
            LevelJson.quote(sb, (String) v);
        } else if (v instanceof Boolean) {
            sb.append(((Boolean) v).booleanValue() ? "true" : "false");
        } else if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            if (d == Math.floor(d) && Math.abs(d) < 1e15) {
                sb.append((long) d);
            } else {
                sb.append(d);
            }
        } else if (v instanceof Integer) {
            // LevelJson reads every number into 16.16 fixed point; write it back
            // as its exact decimal so it parses to the very same value.
            fixed(sb, ((Integer) v).intValue());
        } else if (v instanceof Number) {
            sb.append(((Number) v).longValue());
        } else if (v instanceof Map) {
            sb.append('{');
            Iterator<Map.Entry<String, Object>> it = ((Map<String, Object>) v).entrySet().iterator();
            boolean first = true;
            while (it.hasNext()) {
                Map.Entry<String, Object> e = it.next();
                if (!first) {
                    sb.append(',');
                }
                first = false;
                LevelJson.quote(sb, e.getKey());
                sb.append(':');
                write(sb, e.getValue());
            }
            sb.append('}');
        } else if (v instanceof List) {
            sb.append('[');
            List<Object> l = (List<Object>) v;
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                write(sb, l.get(i));
            }
            sb.append(']');
        } else {
            LevelJson.quote(sb, String.valueOf(v));
        }
    }
}
