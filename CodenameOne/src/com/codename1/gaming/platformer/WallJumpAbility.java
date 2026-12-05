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

/// Wall clinging and wall jumping. Falling while pushing into a wall slows the fall
/// to `slideSpeed`; jumping from the wall (or within `graceTicks` of leaving it)
/// kicks the actor up and away, locking control for `lockTicks` so the kick
/// carries before input steers again.
///
/// Add it before `JumpAbility`, which it pre-empts on the wall.
@com.codename1.impl.SharedWithBackend
public class WallJumpAbility extends Ability {
    /// Fastest fall while clinging, fixed point per tick.
    public int slideSpeed = Fx.of(1);
    /// Horizontal kick of a wall jump.
    public int kickX = Fx.ratio(5, 2);
    /// Vertical speed of a wall jump.
    public int kickY = Fx.ratio(21, 5);
    /// Ticks horizontal control is locked after a wall jump.
    public int lockTicks = 8;
    /// Ticks after leaving a wall that a wall jump still works.
    public int graceTicks = 4;

    private int wallSide;
    private int grace;

    @Override
    public void process(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        if (c.getState() == MovementState.CLIMBING || c.getState() == MovementState.DASHING) {
            grace = 0;
            return;
        }
        if (grace > 0 && !b.isGrounded() && c.pressed(Input.JUMP) && !c.isJumpConsumed()) {
            b.vy = -kickY;
            b.vx = -wallSide * kickX;
            c.setFacing(-wallSide);
            c.lockControl(lockTicks);
            c.consumeJump();
            JumpAbility j = c.getAbility(JumpAbility.class);
            if (j != null) {
                j.resetJumps(1);
            }
            grace = 0;
            c.claimState(MovementState.JUMPING);
            return;
        }
        int dir = Input.horizontal(c.getInput());
        if (!b.isGrounded() && wallSide != 0 && dir == wallSide && b.vy > 0) {
            c.suspendGravity();
            b.vy = Math.min(b.vy + c.getGravity(), slideSpeed);
            c.claimState(MovementState.WALL_CLINGING);
        }
    }

    @Override
    public void lateProcess(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        int dir = Input.horizontal(c.getInput());
        int touching = b.hitLeft() ? -1 : b.hitRight() ? 1 : 0;
        if (!b.isGrounded() && touching != 0 && dir == touching) {
            wallSide = touching;
            grace = graceTicks;
        } else {
            if (grace > 0) {
                grace--;
            }
            if (grace == 0 || b.isGrounded()) {
                wallSide = 0;
                grace = 0;
            }
        }
    }

    @Override
    public long hashState(long h) {
        return mix(mix(h, wallSide), grace);
    }

    @Override
    public void reset() {
        wallSide = 0;
        grace = 0;
    }
}
