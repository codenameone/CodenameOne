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

import java.util.List;

/// A kinematic box that moves through a `TileGrid`: the platformer's collision
/// controller.
///
/// It is not a physics body. Each tick it is given a velocity and moves the X axis
/// and then the Y axis, scanning exactly the cells its edges cross, so it never
/// tunnels and never jitters. It understands what a platformer needs and a rigid
/// body simulation does not:
///
/// - **Slopes** of 45 and 22.5 degrees, walked up and down at full speed without
///   bouncing: while grounded the box is snapped down to the floor by up to
///   `getStepHeight()`, and steps of that height are climbed.
/// - **One-way platforms** (`Tile#ONE_WAY`, the top rung of a ladder, a
///   `MovingPlatform`) that only stop a box falling onto them from above, and
///   that `dropThrough` lets it fall through.
/// - **Riding**: a box standing on a moving platform is carried by it.
/// - **Contacts** on each side, read back by the abilities: grounded, a ceiling, a
///   wall on the left or right.
///
/// Coordinates are fixed point (`Fx`), y grows downward, and `x`, `y` are the
/// top-left corner.
@com.codename1.impl.SharedWithBackend
public final class Body {
    /// Left edge, fixed point.
    public int x;
    /// Top edge, fixed point.
    public int y;
    /// Width, fixed point.
    public int w;
    /// Height, fixed point.
    public int h;
    /// Horizontal velocity, fixed point per tick.
    public int vx;
    /// Vertical velocity, fixed point per tick; positive is down.
    public int vy;

    private int stepHeight;
    private int previousY;
    private boolean below;
    private boolean above;
    private boolean left;
    private boolean right;
    private boolean onOneWay;
    private int slope;
    private int dropTicks;
    private boolean ignoreOneWay;
    private MovingPlatform riding;

    /// Creates a box.
    ///
    /// #### Parameters
    ///
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    /// - `w`: width, fixed point
    /// - `h`: height, fixed point
    public Body(int x, int y, int w, int h) {
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        this.stepHeight = Fx.of(6);
    }

    /// The tallest step the box climbs, and the furthest it is pulled down to keep
    /// its footing on a falling slope, while grounded.
    ///
    /// #### Returns
    ///
    /// the step height, fixed point
    public int getStepHeight() {
        return stepHeight;
    }

    /// Sets the step height. Keep it below half a tile; it must exceed the largest
    /// horizontal speed for a 45 degree slope to be climbed.
    ///
    /// #### Parameters
    ///
    /// - `stepHeight`: the step height, fixed point
    public void setStepHeight(int stepHeight) {
        this.stepHeight = stepHeight;
    }

    /// Lets the box fall through one-way platforms for a few ticks.
    ///
    /// #### Parameters
    ///
    /// - `ticks`: how long one-way floors are ignored
    public void dropThrough(int ticks) {
        dropTicks = ticks;
        riding = null;
    }

    /// Makes one-way floors, including the top of a ladder, ignored until cleared,
    /// as climbing down a ladder needs.
    ///
    /// #### Parameters
    ///
    /// - `ignore`: true to ignore one-way floors
    public void setIgnoreOneWay(boolean ignore) {
        ignoreOneWay = ignore;
    }

    /// Whether the box stood on something after its last move.
    ///
    /// #### Returns
    ///
    /// true when grounded
    public boolean isGrounded() {
        return below;
    }

    /// Whether the box hit a ceiling in its last move.
    ///
    /// #### Returns
    ///
    /// true on a ceiling hit
    public boolean hitCeiling() {
        return above;
    }

    /// Whether the box was stopped by a wall on its left in its last move.
    ///
    /// #### Returns
    ///
    /// true on a left wall
    public boolean hitLeft() {
        return left;
    }

    /// Whether the box was stopped by a wall on its right in its last move.
    ///
    /// #### Returns
    ///
    /// true on a right wall
    public boolean hitRight() {
        return right;
    }

    /// Whether the floor under the box is one-way (a drop-through platform).
    ///
    /// #### Returns
    ///
    /// true on a one-way floor
    public boolean isOnOneWay() {
        return below && onOneWay;
    }

    /// The slope the box stands on.
    ///
    /// #### Returns
    ///
    /// a slope `Tile` kind, or `Tile#EMPTY` on flat ground or in the air
    public int getSlope() {
        return slope;
    }

    /// The top edge before the last move, which tells a stomp from a side hit.
    ///
    /// #### Returns
    ///
    /// the previous y, fixed point
    public int getPreviousY() {
        return previousY;
    }

    /// Whether the box overlaps a rectangle.
    ///
    /// #### Parameters
    ///
    /// - `ox`: left, fixed point
    /// - `oy`: top, fixed point
    /// - `ow`: width, fixed point
    /// - `oh`: height, fixed point
    ///
    /// #### Returns
    ///
    /// true on overlap
    public boolean overlaps(int ox, int oy, int ow, int oh) {
        return x < ox + ow && x + w > ox && y < oy + oh && y + h > oy;
    }

    /// The moving platform the box stands on.
    ///
    /// #### Returns
    ///
    /// the platform, or null
    public MovingPlatform getRiding() {
        return riding;
    }

    /// Moves the box by its velocity through the grid and the platforms, updating
    /// the contact flags. Velocity into a contact is zeroed.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the level
    /// - `platforms`: the moving platforms, already stepped this tick; may be null
    public void move(TileGrid grid, List<MovingPlatform> platforms) {
        boolean wasGrounded = below;
        previousY = y;
        if (riding != null) {
            x += riding.getDx();
            y += riding.getDy();
        }
        riding = null;
        below = false;
        above = false;
        left = false;
        right = false;
        onOneWay = false;
        slope = Tile.EMPTY;
        if (dropTicks > 0) {
            dropTicks--;
        }
        moveX(grid, wasGrounded);
        moveY(grid, platforms, wasGrounded);
    }

    private void moveX(TileGrid grid, boolean wasGrounded) {
        if (vx == 0) {
            return;
        }
        int ts = grid.getTileSize();
        int r0 = grid.row(y);
        int r1 = grid.row(y + h - 1 - (wasGrounded ? stepHeight : 0));
        if (r1 < r0) {
            r1 = r0;
        }
        int nx = x + vx;
        if (vx > 0) {
            int cStart = grid.col(x + w);
            int cEnd = grid.col(nx + w - 1);
            for (int c = cStart; c <= cEnd; c++) {
                if (columnBlocks(grid, c, r0, r1)) {
                    nx = c * ts - w;
                    right = true;
                    vx = 0;
                    break;
                }
            }
        } else {
            int cStart = grid.col(x - 1);
            int cEnd = grid.col(nx);
            for (int c = cStart; c >= cEnd; c--) {
                if (columnBlocks(grid, c, r0, r1)) {
                    nx = (c + 1) * ts;
                    left = true;
                    vx = 0;
                    break;
                }
            }
        }
        x = nx;
    }

    private static boolean columnBlocks(TileGrid grid, int c, int r0, int r1) {
        for (int r = r0; r <= r1; r++) {
            if (grid.get(c, r) == Tile.SOLID) {
                return true;
            }
        }
        return false;
    }

    private void moveY(TileGrid grid, List<MovingPlatform> platforms, boolean wasGrounded) {
        int ts = grid.getTileSize();
        int ny = y + vy;
        if (vy < 0) {
            int c0 = grid.col(x);
            int c1 = grid.col(x + w - 1);
            int rStart = grid.row(y - 1);
            int rEnd = grid.row(ny);
            for (int r = rStart; r >= rEnd; r--) {
                for (int c = c0; c <= c1; c++) {
                    if (grid.get(c, r) == Tile.SOLID) {
                        y = (r + 1) * ts;
                        above = true;
                        vy = 0;
                        return;
                    }
                }
            }
            y = ny;
            return;
        }
        int oldB = y + h;
        int newB = ny + h;
        boolean snapping = wasGrounded;
        int probeB = snapping ? newB + stepHeight : newB;
        int tol = wasGrounded ? stepHeight : 0;
        boolean oneWayOk = dropTicks == 0 && !ignoreOneWay;

        int best = Integer.MAX_VALUE;
        boolean bestOneWay = false;
        int bestSlope = Tile.EMPTY;
        MovingPlatform bestPlatform = null;

        int c0 = grid.col(x);
        int c1 = grid.col(x + w - 1);
        int rStart = grid.row(oldB - tol);
        int rEnd = grid.row(probeB - 1);
        for (int r = rStart; r <= rEnd; r++) {
            int top = r * ts;
            if (top < oldB - tol || top > probeB || top >= best) {
                continue;
            }
            for (int c = c0; c <= c1; c++) {
                int k = grid.get(c, r);
                boolean oneWay = k == Tile.ONE_WAY
                        || (k == Tile.LADDER && grid.get(c, r - 1) != Tile.LADDER);
                if (k == Tile.SOLID || (oneWay && oneWayOk && top >= oldB)) {
                    if (top < best || (top == best && !oneWay)) {
                        best = top;
                        bestOneWay = oneWay;
                        bestSlope = Tile.EMPTY;
                        bestPlatform = null;
                    }
                }
            }
        }

        // Slopes are sampled under the middle of the feet.
        int footX = x + w / 2;
        int fc = grid.col(footX);
        int lx = footX - fc * ts;
        int sStart = grid.row(oldB - tol - 1);
        for (int r = sStart; r <= rEnd + 1; r++) {
            int k = grid.get(fc, r);
            if (!Tile.isSlope(k)) {
                continue;
            }
            int surface = r * ts + Tile.slopeDepth(k, lx, ts);
            if (surface >= oldB - tol && surface <= probeB && surface < best) {
                best = surface;
                bestOneWay = false;
                bestSlope = k;
                bestPlatform = null;
            }
        }

        if (platforms != null && oneWayOk) {
            for (int i = 0; i < platforms.size(); i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
                MovingPlatform p = platforms.get(i);
                int top = p.getY();
                if (x + w <= p.getX() || x >= p.getX() + p.getWidth()) {
                    continue;
                }
                // The platform already moved this tick. A rider follows it either
                // way; a body in the air is compared with where the top was, so a
                // lift rising past falling feet still catches them.
                int ptol = wasGrounded ? Math.abs(p.getDy()) : Math.max(0, -p.getDy());
                if (top >= oldB - ptol
                        && top <= probeB && top < best) {
                    best = top;
                    bestOneWay = true;
                    bestSlope = Tile.EMPTY;
                    bestPlatform = p;
                }
            }
        }

        if (best != Integer.MAX_VALUE) {
            y = best - h;
            vy = 0;
            below = true;
            onOneWay = bestOneWay;
            slope = bestSlope;
            riding = bestPlatform;
        } else {
            y = ny;
        }
    }
}
