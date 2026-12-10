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

/// Ledge grab: falling past the top corner of a solid tile while holding toward
/// it, the actor catches the edge and hangs (`MovementState.GRIPPING`). Jump or
/// up climbs onto the ledge; down or away lets go. Hanging takes no stamina and
/// lasts until the player decides.
///
/// Only a corner with open space above it is gripped -- the top of a wall, the
/// lip of a platform -- never the middle of a wall, which `WallJumpAbility`
/// owns. Put `grip` after `walljump` and before `jump` in the ability list.
@com.codename1.impl.SharedWithBackend
public class GripAbility extends Ability {
    /// Ticks after letting go before the same actor can grab again, so a drop
    /// is not caught by the corner it just left.
    public int regrabTicks = 14;
    /// How far below the corner, fixed point, the actor's head may be and
    /// still catch it: the reach of the hands.
    public int reach = Fx.of(6);

    private int side;
    private int ledgeX;
    private int ledgeY;
    private int cooldown;

    /// Whether the actor is hanging from a ledge.
    ///
    /// #### Returns
    ///
    /// true while gripping
    public boolean isGripping() {
        return side != 0;
    }

    @Override
    public void process(Actor c, PlatformWorld world) {
        if (cooldown > 0) {
            cooldown--;
        }
        if (side == 0) {
            return;
        }
        Body b = c.getBody();
        int in = c.getInput();
        int dir = Input.horizontal(in);
        if (c.pressed(Input.JUMP) || (in & Input.UP) != 0) {
            int nx = side > 0 ? ledgeX : ledgeX - b.w;
            int ny = ledgeY - b.h;
            if (!world.getGrid().blocked(nx, ny, b.w, b.h)) {
                b.x = nx;
                b.y = ny;
                b.vx = 0;
                b.vy = 0;
                if (c.pressed(Input.JUMP)) {
                    c.consumeJump();
                }
                release(0);
                c.claimState(MovementState.IDLE);
                return;
            }
        }
        if ((in & Input.DOWN) != 0 || dir == -side) {
            release(regrabTicks);
            return;
        }
        c.suspendGravity();
        b.vx = 0;
        b.vy = 0;
        b.y = ledgeY;
        c.setFacing(side);
        c.claimState(MovementState.GRIPPING);
    }

    @Override
    public void lateProcess(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        if (side != 0 || cooldown > 0 || b.isGrounded() || b.vy < 0) {
            return;
        }
        int dir = Input.horizontal(c.getInput());
        int touching = b.hitLeft() ? -1 : b.hitRight() ? 1 : 0;
        if (touching == 0 || dir != touching) {
            return;
        }
        TileGrid g = world.getGrid();
        int ts = g.getTileSize();
        int wallCol = touching > 0 ? g.col(b.x + b.w) : g.col(b.x - 1);
        // The head moved down by vy this tick; a corner it passed in that step
        // counts, or a fast fall would skip every corner between two ticks.
        int from = b.y - b.vy;
        int r = g.row(from);
        // The corner is the top of the first solid cell the head passed or is
        // within reach of, whose cell above is open, as is the space the hanging
        // body needs.
        for (int k = 0; k < 3; k++) {
            int row = r + k;
            int top = row * ts;
            if (top < from || top - b.y > reach) {
                continue;
            }
            if (g.get(wallCol, row) == Tile.SOLID && g.get(wallCol, row - 1) == Tile.EMPTY
                    && !g.blocked(b.x, top, b.w, b.h)) {
                side = touching;
                ledgeX = touching > 0 ? wallCol * ts : (wallCol + 1) * ts;
                ledgeY = top;
                b.y = top;
                b.vy = 0;
                c.claimState(MovementState.GRIPPING);
                return;
            }
        }
    }

    private void release(int ticks) {
        side = 0;
        cooldown = ticks;
    }

    @Override
    public long hashState(long h) {
        return mix(mix(mix(mix(h, side), ledgeX), ledgeY), cooldown);
    }

    @Override
    public void reset() {
        side = 0;
        ledgeX = 0;
        ledgeY = 0;
        cooldown = 0;
    }
}
