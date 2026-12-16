/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.ai.edit;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The arguments of one operation, whether they came from a tool call's JSON or from a
/// line of an edit script. Numbers may arrive as numbers or as text, and every accessor
/// accepts both.
public final class EditArguments {
    private final Map<String, Object> values;

    /// Wraps parsed arguments.
    ///
    /// #### Parameters
    ///
    /// - `values`: names to values; null for none
    public EditArguments(Map<String, Object> values) {
        this.values = values == null ? new LinkedHashMap<String, Object>()
                : new LinkedHashMap<String, Object>(values);
    }

    /// The arguments as a read-only map.
    public Map<String, Object> asMap() {
        return Collections.unmodifiableMap(values);
    }

    /// True when `name` was given.
    ///
    /// #### Parameters
    ///
    /// - `name`: the argument
    public boolean has(String name) {
        return values.get(name) != null;
    }

    /// A text argument.
    ///
    /// #### Parameters
    ///
    /// - `name`: the argument
    /// - `def`: answered when it is absent
    public String getString(String name, String def) {
        Object v = values.get(name);
        if (v == null) {
            return def;
        }
        if (v instanceof Double) {
            double d = ((Double) v).doubleValue();
            if (d == Math.floor(d) && Math.abs(d) < 1e15) {
                return String.valueOf((long) d);
            }
        }
        return String.valueOf(v);
    }

    /// A text argument that must be present.
    ///
    /// #### Parameters
    ///
    /// - `name`: the argument
    public String requireString(String name) {
        String s = getString(name, null);
        if (s == null || s.length() == 0) {
            throw new IllegalArgumentException("Missing argument: " + name);
        }
        return s;
    }

    /// A numeric argument.
    ///
    /// #### Parameters
    ///
    /// - `name`: the argument
    /// - `def`: answered when it is absent
    public double getNumber(String name, double def) {
        Object v = values.get(name);
        if (v == null) {
            return def;
        }
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        String s = String.valueOf(v).trim();
        if (s.endsWith("%")) {
            if (!isFraction(name)) {
                // "width=50%" means half the canvas to a person but would silently become 0.5
                // pixels here, so a percentage is refused for anything that is not a fraction.
                throw new IllegalArgumentException(name + " takes a plain number, not a percentage");
            }
            return parse(name, s.substring(0, s.length() - 1)) / 100.0;
        }
        return parse(name, s);
    }

    private static boolean isFraction(String name) {
        if ("opacity".equals(name) || "volume".equals(name) || "threshold".equals(name)
                || "scale".equals(name)) {
            return true;
        }
        for (String k : EditOperations.ADJUSTMENTS) {
            if (k.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /// A numeric argument that must be present.
    ///
    /// #### Parameters
    ///
    /// - `name`: the argument
    public double requireNumber(String name) {
        if (!has(name)) {
            throw new IllegalArgumentException("Missing argument: " + name);
        }
        return getNumber(name, 0);
    }

    /// A true or false argument.
    ///
    /// #### Parameters
    ///
    /// - `name`: the argument
    /// - `def`: answered when it is absent
    public boolean getBoolean(String name, boolean def) {
        Object v = values.get(name);
        if (v == null) {
            return def;
        }
        if (v instanceof Boolean) {
            return ((Boolean) v).booleanValue();
        }
        String s = String.valueOf(v).trim();
        return "true".equalsIgnoreCase(s) || "yes".equalsIgnoreCase(s) || "1".equals(s);
    }

    /// A color argument, `#RRGGBB`, `#AARRGGBB` or a number.
    ///
    /// #### Parameters
    ///
    /// - `name`: the argument
    /// - `def`: answered when it is absent, `0xAARRGGBB`
    public int getColor(String name, int def) {
        Object v = values.get(name);
        if (v == null) {
            return def;
        }
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        return parseColor(String.valueOf(v));
    }

    /// A list argument, or null.
    ///
    /// #### Parameters
    ///
    /// - `name`: the argument
    public List<?> getList(String name) {
        Object v = values.get(name);
        return v instanceof List ? (List<?>) v : null;
    }

    /// An object argument, or null.
    ///
    /// #### Parameters
    ///
    /// - `name`: the argument
    @SuppressWarnings("unchecked")
    public Map<String, Object> getMap(String name) {
        Object v = values.get(name);
        return v instanceof Map ? (Map<String, Object>) v : null;
    }

    /// Parses `#RGB`, `#RRGGBB` or `#AARRGGBB` into `0xAARRGGBB`.
    ///
    /// #### Parameters
    ///
    /// - `s`: the color
    public static int parseColor(String s) {
        String c = s.trim();
        if (c.startsWith("#")) {
            c = c.substring(1);
        } else if (c.startsWith("0x") || c.startsWith("0X")) {
            c = c.substring(2);
        }
        if (c.length() == 3) {
            c = new StringBuilder(6).append(c.charAt(0)).append(c.charAt(0)).append(c.charAt(1))
                    .append(c.charAt(1)).append(c.charAt(2)).append(c.charAt(2)).toString();
        }
        try {
            long v = Long.parseLong(c, 16);
            if (c.length() <= 6) {
                v |= 0xff000000L;
            }
            return (int) v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Not a color: " + s, e);
        }
    }

    private static double parse(String name, String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Argument " + name + " is not a number: " + s, e);
        }
    }
}
