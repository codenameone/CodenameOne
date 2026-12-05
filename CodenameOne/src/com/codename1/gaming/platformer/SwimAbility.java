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

/// Swimming in `Tile#WATER`: weak gravity, a slow sink, and a stroke upward on each
/// jump press. Leaving the water at the surface with a stroke gives a small hop out.
@com.codename1.impl.SharedWithBackend
public class SwimAbility extends Ability {
    /// Gravity in water, fixed point per tick squared.
    public int waterGravity = Fx.ratio(1, 20);
    /// Fastest sink.
    public int maxSink = Fx.of(1);
    /// Upward speed of a stroke.
    public int stroke = Fx.ratio(5, 2);
    /// Horizontal speed limit in water.
    public int maxSwimSpeed = Fx.of(1);

    private boolean inWater;

    @Override
    public void process(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        inWater = world.getGrid().overlaps(b.x, b.y + b.h / 2, b.w, b.h / 2, Tile.WATER);
        if (!inWater || c.getState() == MovementState.CLIMBING) {
            return;
        }
        c.suspendGravity();
        b.vy = Math.min(b.vy + waterGravity, maxSink);
        b.vx = Fx.clamp(b.vx, -maxSwimSpeed, maxSwimSpeed);
        if (c.pressed(Input.JUMP) && !c.isJumpConsumed()) {
            b.vy = -stroke;
            c.consumeJump();
        }
        if (c.held(Input.DOWN)) {
            b.vy = Math.max(b.vy, maxSink);
        }
        c.claimState(MovementState.SWIMMING);
    }

    /// Whether the actor is in water.
    ///
    /// #### Returns
    ///
    /// true while swimming
    public boolean isInWater() {
        return inWater;
    }

    @Override
    public long hashState(long h) {
        return mix(h, inWater ? 1 : 0);
    }

    @Override
    public void reset() {
        inWater = false;
    }
}
