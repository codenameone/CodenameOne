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

/// The collision kinds a `TileGrid` cell can hold, and the characters a level file
/// writes them with.
///
/// A level's tiles are rows of text, one character per cell, which a person or a
/// language model can read and write directly:
///
/// | Char | Kind | Collision |
/// |---|---|---|
/// | `.` or space | `EMPTY` | none |
/// | `#` | `SOLID` | blocks from every side |
/// | `=` | `ONE_WAY` | stands on its top, passes from below and the sides; drop through with down + jump |
/// | `/` | `SLOPE_UP` | 45 degree floor rising to the right |
/// | `\` | `SLOPE_DOWN` | 45 degree floor falling to the right |
/// | `a` `b` | `SLOPE_UP_LOW`, `SLOPE_UP_HIGH` | a 22.5 degree rise, two tiles wide |
/// | `c` `d` | `SLOPE_DOWN_HIGH`, `SLOPE_DOWN_LOW` | a 22.5 degree fall, two tiles wide |
/// | `H` | `LADDER` | climbable; the top rung of a ladder can be stood on |
/// | `^` | `HAZARD` | hurts on touch, no collision |
/// | `~` | `WATER` | a swim volume, no collision |
/// | `r` `f` | aliases for `/` and `\` | for writers that escape backslashes badly |
@com.codename1.impl.SharedWithBackend
public final class Tile {
    /// Nothing.
    public static final byte EMPTY = 0;
    /// A full block.
    public static final byte SOLID = 1;
    /// A platform that is solid from above only.
    public static final byte ONE_WAY = 2;
    /// A 45 degree slope rising left to right.
    public static final byte SLOPE_UP = 3;
    /// A 45 degree slope falling left to right.
    public static final byte SLOPE_DOWN = 4;
    /// The low half of a 22.5 degree rise.
    public static final byte SLOPE_UP_LOW = 5;
    /// The high half of a 22.5 degree rise.
    public static final byte SLOPE_UP_HIGH = 6;
    /// The high half of a 22.5 degree fall.
    public static final byte SLOPE_DOWN_HIGH = 7;
    /// The low half of a 22.5 degree fall.
    public static final byte SLOPE_DOWN_LOW = 8;
    /// A climbable ladder.
    public static final byte LADDER = 9;
    /// A damaging cell such as spikes.
    public static final byte HAZARD = 10;
    /// Water a character swims in.
    public static final byte WATER = 11;

    private Tile() {
    }

    /// Maps a level-file character to its kind.
    ///
    /// #### Parameters
    ///
    /// - `c`: the character
    ///
    /// #### Returns
    ///
    /// the kind, or `-1` for a character that is not a tile
    public static int fromChar(char c) {
        switch (c) {
            case '.':
            case ' ':
                return EMPTY;
            case '#':
                return SOLID;
            case '=':
                return ONE_WAY;
            case '/':
            case 'r':
                return SLOPE_UP;
            case '\\':
            case 'f':
                return SLOPE_DOWN;
            case 'a':
                return SLOPE_UP_LOW;
            case 'b':
                return SLOPE_UP_HIGH;
            case 'c':
                return SLOPE_DOWN_HIGH;
            case 'd':
                return SLOPE_DOWN_LOW;
            case 'H':
                return LADDER;
            case '^':
                return HAZARD;
            case '~':
                return WATER;
            default:
                return -1;
        }
    }

    /// The canonical level-file character for a kind.
    ///
    /// #### Parameters
    ///
    /// - `kind`: a tile kind
    ///
    /// #### Returns
    ///
    /// its character
    public static char toChar(int kind) {
        switch (kind) {
            case SOLID:
                return '#';
            case ONE_WAY:
                return '=';
            case SLOPE_UP:
                return '/';
            case SLOPE_DOWN:
                return '\\';
            case SLOPE_UP_LOW:
                return 'a';
            case SLOPE_UP_HIGH:
                return 'b';
            case SLOPE_DOWN_HIGH:
                return 'c';
            case SLOPE_DOWN_LOW:
                return 'd';
            case LADDER:
                return 'H';
            case HAZARD:
                return '^';
            case WATER:
                return '~';
            default:
                return '.';
        }
    }

    /// Whether a kind is one of the slopes.
    ///
    /// #### Parameters
    ///
    /// - `kind`: a tile kind
    ///
    /// #### Returns
    ///
    /// true for the six slope kinds
    public static boolean isSlope(int kind) {
        return kind >= SLOPE_UP && kind <= SLOPE_DOWN_LOW;
    }

    /// The floor height of a slope at a point across the tile, measured down from
    /// the tile's top edge.
    ///
    /// #### Parameters
    ///
    /// - `kind`: a slope kind
    /// - `lx`: the distance from the tile's left edge, fixed point, in `[0, ts]`
    /// - `ts`: the tile size, fixed point
    ///
    /// #### Returns
    ///
    /// the distance from the tile's top down to the floor, fixed point
    public static int slopeDepth(int kind, int lx, int ts) {
        int x = Fx.clamp(lx, 0, ts);
        switch (kind) {
            case SLOPE_UP:
                return ts - x;
            case SLOPE_DOWN:
                return x;
            case SLOPE_UP_LOW:
                return ts - x / 2;
            case SLOPE_UP_HIGH:
                return ts / 2 - x / 2;
            case SLOPE_DOWN_HIGH:
                return x / 2;
            case SLOPE_DOWN_LOW:
                return ts / 2 + x / 2;
            default:
                return 0;
        }
    }
}
