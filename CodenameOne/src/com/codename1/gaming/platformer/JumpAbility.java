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

/// Jumping, with the forgiveness that makes a platformer feel right:
///
/// - **Coyote time**: a jump still works for `coyoteTicks` after walking off a ledge.
/// - **Jump buffering**: a press up to `bufferTicks` before landing jumps on landing.
/// - **Variable height**: releasing the button while rising cuts the jump.
/// - **Multi-jump**: `maxJumps` above 1 allows double (or more) jumps in the air.
/// - **Drop through**: down + jump on a one-way platform falls through it instead.
@com.codename1.impl.SharedWithBackend
public class JumpAbility extends Ability {
    /// Upward speed at take-off, fixed point per tick.
    public int jumpSpeed = Fx.ratio(23, 5);
    /// Upward speed of an air jump.
    public int airJumpSpeed = Fx.of(4);
    /// Jumps allowed before landing again; 2 is a double jump.
    public int maxJumps = 1;
    /// Ticks after leaving the ground that a jump is still a ground jump.
    public int coyoteTicks = 6;
    /// Ticks a press is remembered before landing.
    public int bufferTicks = 6;
    /// Fraction of upward speed kept when the button is released early.
    public int releaseCut = Fx.HALF;

    private int jumpsUsed;
    private int buffer;
    private boolean rising;

    @Override
    public void earlyProcess(Actor c, PlatformWorld world) {
        if (c.pressed(Input.JUMP)) {
            buffer = bufferTicks + 1;
        } else if (buffer > 0) {
            buffer--;
        }
    }

    @Override
    public void process(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        if (c.getState() == MovementState.DEAD) {
            return;
        }
        if (rising && b.vy < 0 && c.released(Input.JUMP)) {
            b.vy = Fx.mul(b.vy, releaseCut);
            rising = false;
        }
        if (buffer == 0 || c.isJumpConsumed()) {
            return;
        }
        boolean grounded = b.isGrounded() || c.getState() == MovementState.CLIMBING;
        boolean coyote = !grounded && c.getAirTicks() <= coyoteTicks && jumpsUsed == 0;
        if (b.isGrounded() && c.held(Input.DOWN) && b.isOnOneWay()) {
            b.dropThrough(10);
            buffer = 0;
            c.consumeJump();
            return;
        }
        if (grounded || coyote) {
            b.vy = -jumpSpeed;
            jumpsUsed = 1;
        } else if (jumpsUsed < maxJumps) {
            b.vy = -airJumpSpeed;
            jumpsUsed = Math.max(jumpsUsed, 1) + 1;
        } else {
            return;
        }
        buffer = 0;
        rising = true;
        c.consumeJump();
        c.claimState(MovementState.JUMPING);
    }

    @Override
    public void lateProcess(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        if (b.isGrounded() && b.vy >= 0) {
            jumpsUsed = 0;
            rising = false;
        }
        if (b.hitCeiling()) {
            rising = false;
        }
    }

    /// Lets the actor jump again in the air, as a wall jump or a bounce does.
    ///
    /// #### Parameters
    ///
    /// - `used`: jumps to count as used afterwards
    public void resetJumps(int used) {
        jumpsUsed = used;
        rising = true;
    }

    @Override
    public long hashState(long h) {
        return mix(mix(mix(h, jumpsUsed), buffer), rising ? 1 : 0);
    }

    @Override
    public void reset() {
        jumpsUsed = 0;
        buffer = 0;
        rising = false;
    }
}
