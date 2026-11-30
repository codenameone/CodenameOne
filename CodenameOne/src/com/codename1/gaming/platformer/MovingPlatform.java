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

/// A platform that travels back and forth along a path of waypoints and carries
/// whatever stands on it.
///
/// It is solid from above only, like `Tile#ONE_WAY`, so a character can jump up
/// through it. A `PlatformWorld` moves every platform before it moves the
/// characters, and a `Body` standing on one is shifted by the platform's step
/// before its own move, so a rider never slides or sinks.
@com.codename1.impl.SharedWithBackend
public final class MovingPlatform {
    private final int[] path;
    private final int speed;
    private final int width;
    private final int height;
    private final int pauseTicks;
    private int x;
    private int y;
    private int target;
    private int direction = 1;
    private int dx;
    private int dy;
    private int wait;

    /// Creates a platform at the first waypoint.
    ///
    /// #### Parameters
    ///
    /// - `path`: waypoint coordinates of the platform's top-left corner, fixed point,
    ///   as `x0, y0, x1, y1, ...`; at least one point
    /// - `width`: the width, fixed point
    /// - `height`: the height, fixed point
    /// - `speed`: distance per tick, fixed point
    /// - `pauseTicks`: ticks to wait at each end of the path
    public MovingPlatform(int[] path, int width, int height, int speed, int pauseTicks) {
        if (path.length < 2 || (path.length & 1) != 0) {
            throw new IllegalArgumentException("A path needs x,y pairs");
        }
        this.path = new int[path.length];
        System.arraycopy(path, 0, this.path, 0, path.length);
        this.width = width;
        this.height = height;
        this.speed = speed;
        this.pauseTicks = pauseTicks;
        this.x = path[0];
        this.y = path[1];
        this.target = path.length > 2 ? 1 : 0;
    }

    /// Advances one tick.
    public void step() {
        int ox = x;
        int oy = y;
        if (wait > 0) {
            wait--;
        } else if (path.length > 2) {
            int remaining = speed;
            int guard = path.length;
            while (remaining > 0 && guard-- > 0) {
                int tx = path[target * 2];
                int ty = path[target * 2 + 1];
                int ddx = tx - x;
                int ddy = ty - y;
                int dist = Math.abs(ddx) + Math.abs(ddy);
                if (dist <= remaining) {
                    x = tx;
                    y = ty;
                    remaining -= dist;
                    advanceTarget();
                    if (wait > 0) {
                        break;
                    }
                } else {
                    // Manhattan-normalised step keeps this exact in integers; paths
                    // are horizontal or vertical in practice, where it is exact.
                    x += (int) ((long) ddx * remaining / dist);
                    y += (int) ((long) ddy * remaining / dist);
                    remaining = 0;
                }
            }
        }
        dx = x - ox;
        dy = y - oy;
    }

    private void advanceTarget() {
        int points = path.length / 2;
        int next = target + direction;
        if (next < 0 || next >= points) {
            direction = -direction;
            next = target + direction;
            wait = pauseTicks;
        }
        target = next;
    }

    /// Left edge, fixed point.
    ///
    /// #### Returns
    ///
    /// the x of the top-left corner
    public int getX() {
        return x;
    }

    /// Top edge, fixed point.
    ///
    /// #### Returns
    ///
    /// the y of the top-left corner
    public int getY() {
        return y;
    }

    /// Width, fixed point.
    ///
    /// #### Returns
    ///
    /// the width
    public int getWidth() {
        return width;
    }

    /// Height, fixed point.
    ///
    /// #### Returns
    ///
    /// the height
    public int getHeight() {
        return height;
    }

    /// How far the platform moved horizontally in the last tick.
    ///
    /// #### Returns
    ///
    /// the x delta, fixed point
    public int getDx() {
        return dx;
    }

    /// How far the platform moved vertically in the last tick.
    ///
    /// #### Returns
    ///
    /// the y delta, fixed point
    public int getDy() {
        return dy;
    }
}
