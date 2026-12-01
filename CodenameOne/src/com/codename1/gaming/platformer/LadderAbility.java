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

/// Climbing `Tile#LADDER` cells. Up or down while overlapping a ladder grabs it:
/// gravity stops, the actor centres on the ladder and moves at `climbSpeed`.
/// Jumping lets go (`JumpAbility` treats a ladder as ground), as does climbing off
/// either end. Standing on top of a ladder and holding down climbs down through it.
///
/// Add it before `JumpAbility` so a jump from the ladder sees the climbing state.
@com.codename1.impl.SharedWithBackend
public class LadderAbility extends Ability {
    /// Climbing speed, fixed point per tick.
    public int climbSpeed = Fx.ratio(6, 5);

    private boolean climbing;

    @Override
    public void process(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        TileGrid g = world.getGrid();
        int cx = b.x + b.w / 2;
        int col = g.col(cx);
        int v = Input.vertical(c.getInput());
        boolean onLadder = ladderAt(g, col, b.y, b.h);
        boolean ladderBelow = b.isGrounded() && g.get(col, g.row(b.y + b.h)) == Tile.LADDER;
        if (!climbing && c.getState() != MovementState.DASHING && v != 0
                && ((v < 0 && onLadder) || (v > 0 && (onLadder || ladderBelow)))) {
            if (!(v > 0 && b.isGrounded() && !ladderBelow)) {
                climbing = true;
            }
        }
        if (climbing && (c.pressed(Input.JUMP) || !(onLadder || ladderBelow))) {
            climbing = false;
            b.setIgnoreOneWay(false);
        }
        if (!climbing) {
            return;
        }
        int ts = g.getTileSize();
        b.x = col * ts + (ts - b.w) / 2;
        b.vx = 0;
        b.vy = v * climbSpeed;
        b.setIgnoreOneWay(v > 0 || !b.isGrounded());
        c.suspendGravity();
        c.claimState(MovementState.CLIMBING);
    }

    @Override
    public void lateProcess(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        TileGrid g = world.getGrid();
        if (climbing && b.isGrounded() && Input.vertical(c.getInput()) >= 0
                && g.get(g.col(b.x + b.w / 2), g.row(b.y + b.h)) != Tile.LADDER) {
            climbing = false;
            b.setIgnoreOneWay(false);
        }
    }

    private static boolean ladderAt(TileGrid g, int col, int y, int h) {
        int r1 = g.row(y + h - 1);
        for (int r = g.row(y); r <= r1; r++) {
            if (g.get(col, r) == Tile.LADDER) {
                return true;
            }
        }
        return false;
    }

    /// Whether the actor is on a ladder.
    ///
    /// #### Returns
    ///
    /// true while climbing
    public boolean isClimbing() {
        return climbing;
    }

    @Override
    public long hashState(long h) {
        return mix(h, climbing ? 1 : 0);
    }

    @Override
    public void reset() {
        climbing = false;
    }
}
