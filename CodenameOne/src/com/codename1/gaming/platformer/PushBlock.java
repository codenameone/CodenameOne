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

/// A crate a player pushes one tile at a time by walking into it, the piece
/// puzzle platformers are built from. It is solid while it rests, so it can be
/// stood on and climbed; it falls when nothing holds it up, and it holds down
/// a pressure plate (`Switch`) as a player standing on it would.
///
/// A push takes `pushTicks` of walking against it, so brushing past never
/// moves it, and a crate only moves into empty cells. Movement is in whole
/// tiles, which keeps a puzzle exactly solvable and a replay exact.
@com.codename1.impl.SharedWithBackend
public class PushBlock extends BlockEntity {
    /// Ticks of pushing before the crate moves.
    public int pushTicks = 8;
    /// Ticks one tile of movement takes.
    public int moveTicks = 12;

    private int pushing;
    private int pushDir;
    private int moving;
    private int dirX;
    private int dirY;
    private int fromX;
    private int fromY;
    private boolean pushedThisTick;

    /// Creates a crate one tile in size.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    /// - `x`: left, fixed point, on a tile edge
    /// - `y`: top, fixed point, on a tile edge
    /// - `size`: the tile size, fixed point
    public PushBlock(String id, int x, int y, int size) {
        super(id, "crate", x, y, size, size);
    }

    @Override
    public void onAdded(PlatformWorld world) {
        setSolid(world, true);
    }

    /// Whether the crate is sliding or falling.
    ///
    /// #### Returns
    ///
    /// true mid-move
    public boolean isMoving() {
        return moving > 0;
    }

    @Override
    public int getPhase() {
        return moving > 0 ? 1 : 0;
    }

    @Override
    public void step(PlatformWorld world) {
        if (moving > 0) {
            moving--;
            int done = moveTicks - moving;
            x = fromX + dirX * (w * done / moveTicks);
            y = fromY + dirY * (h * done / moveTicks);
            if (moving == 0) {
                x = fromX + dirX * w;
                y = fromY + dirY * h;
                TileGrid g = world.getGrid();
                g.set(g.col(fromX), g.row(fromY), Tile.EMPTY);
                world.emit(WorldEvent.LAND, x + w / 2, y + h, getId(), "crate");
            }
            return;
        }
        if (canEnter(world, 0, 1)) {
            start(world, 0, 1);
            return;
        }
        if (!pushedThisTick) {
            pushing = 0;
        }
        pushedThisTick = false;
    }

    @Override
    public void onTouch(PlatformWorld world, Actor c) {
        if (moving > 0 || !world.isPlayer(c)) {
            return;
        }
        Body b = c.getBody();
        int dir = Input.horizontal(c.getInput());
        if (dir == 0 || !b.isGrounded() || b.y + b.h <= y || b.y >= y + h) {
            return;
        }
        boolean flushLeft = dir > 0 && b.x + b.w <= x + Fx.ONE && b.x + b.w >= x - getTouchMargin();
        boolean flushRight = dir < 0 && b.x >= x + w - Fx.ONE && b.x <= x + w + getTouchMargin();
        if (!flushLeft && !flushRight) {
            return;
        }
        if (pushDir != dir) {
            pushDir = dir;
            pushing = 0;
        }
        pushedThisTick = true;
        pushing++;
        // Touches resolve after the pusher has stepped, so its state for this tick
        // is settled: leaning on a crate is pushing, whatever moving claimed.
        MovementState s = c.getState();
        if (s == MovementState.IDLE || s == MovementState.WALKING || s == MovementState.RUNNING) {
            c.forceState(MovementState.PUSHING);
        }
        if (pushing >= pushTicks && canEnter(world, dir, 0)) {
            pushing = 0;
            start(world, dir, 0);
            world.emit(WorldEvent.SWITCH, x + w / 2, y + h / 2, getId(), "push");
        }
    }

    private boolean canEnter(PlatformWorld world, int dx, int dy) {
        TileGrid g = world.getGrid();
        int nc = g.col(x) + dx;
        int nr = g.row(y) + dy;
        if (nc < 0 || nr < 0 || nc >= g.getCols() || nr >= g.getRows()) {
            return false;
        }
        if (g.get(nc, nr) != Tile.EMPTY) {
            return false;
        }
        int nx = x + dx * w;
        int ny = y + dy * h;
        for (int i = 0; i < world.getActors().size(); i++) {
            Actor a = world.getActors().get(i);
            if (a.isAlive() && a.getBody().overlaps(nx, ny, w, h)) {
                return false;
            }
        }
        return true;
    }

    private void start(PlatformWorld world, int dx, int dy) {
        // The cell it leaves stays solid until it arrives, so the pusher is
        // held flush behind it instead of walking into it mid-slide.
        TileGrid g = world.getGrid();
        g.set(g.col(x) + dx, g.row(y) + dy, Tile.SOLID);
        fromX = x;
        fromY = y;
        dirX = dx;
        dirY = dy;
        moving = moveTicks;
    }

    @Override
    public long hashState(long h) {
        return mix8(super.hashState(h));
    }

    private long mix8(long h) {
        h = Ability.mix(h, pushing);
        h = Ability.mix(h, pushDir);
        h = Ability.mix(h, moving);
        h = Ability.mix(h, dirX);
        return Ability.mix(h, dirY);
    }
}
