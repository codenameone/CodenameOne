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
package com.codenameone.examples.tells.play;

/// Where the game is played. Each venue is a wall, a floor, a felt, a sign
/// and a light, all painted in code by [Paint].
public final class Venue {
    public final String name;
    /// The sign over the table.
    public final String sign;
    public final int wallTop;
    public final int wallBottom;
    /// A style number, kept for venues that want a pattern of their own.
    public final int wallPattern;
    public final int felt;
    public final int rail;
    public final int floor;
    public final int neon;
    /// How thick the smoke hangs, 0 to 1.
    public final float haze;

    Venue(String name, String sign, int wallTop, int wallBottom, int wallPattern, int felt, int rail,
            int floor, int neon, float haze) {
        this.name = name;
        this.sign = sign;
        this.wallTop = wallTop;
        this.wallBottom = wallBottom;
        this.wallPattern = wallPattern;
        this.felt = felt;
        this.rail = rail;
        this.floor = floor;
        this.neon = neon;
        this.haze = haze;
    }

    public static final Venue BACK_ROOM = new Venue("The Back Room", "no tells allowed",
            0xff1a1f26, 0xff07090c, 0, 0xff0f6b47, 0xff2a1a14, 0xff07090c, 0xffff4d7a, 1f);
    public static final Venue RIVERBOAT = new Venue("The Riverboat", "River Queen",
            0xff2a1418, 0xff0c0607, 1, 0xff6e1a26, 0xff24150f, 0xff0c0607, 0xffffc46b, 0.6f);
    public static final Venue MOON = new Venue("Moon Casino", "low gravity, high stakes",
            0xff0f1630, 0xff04060d, 2, 0xff17407a, 0xff1b1e26, 0xff04060d, 0xff56d8ff, 0.25f);
    public static final Venue KITCHEN = new Venue("Grandma's Kitchen", "no betting on the cookies",
            0xff1b2420, 0xff080b0a, 3, 0xff1f5f4a, 0xff2b1d16, 0xff080b0a, 0xffffa15c, 0.15f);

    public static final Venue[] ALL = {BACK_ROOM, RIVERBOAT, MOON, KITCHEN};

    /// The venue for a mode: the trainer is a quiet room, the daily table
    /// moves through the week.
    public static Venue forMode(int mode, long seed) {
        if (mode == Table.TRAINER) {
            return BACK_ROOM;
        }
        int pick = (int) ((seed >>> 8) % ALL.length);
        return ALL[pick < 0 ? -pick : pick];
    }
}
