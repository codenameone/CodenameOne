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

/// A jetpack: holding `Input#ALT` in the air thrusts upward while fuel lasts; fuel
/// refills on the ground.
@com.codename1.impl.SharedWithBackend
public class JetpackAbility extends Ability {
    /// Upward acceleration while thrusting, fixed point per tick squared.
    public int thrust = Fx.ratio(9, 20);
    /// Fastest rise, fixed point per tick.
    public int maxRise = Fx.of(3);
    /// Ticks of thrust on a full tank.
    public int fuelTicks = 90;
    /// Fuel regained per tick on the ground.
    public int refill = 3;

    private int fuel = -1;

    @Override
    public void process(Actor c, PlatformWorld world) {
        if (fuel < 0) {
            fuel = fuelTicks;
        }
        Body b = c.getBody();
        if (b.isGrounded()) {
            fuel = Math.min(fuelTicks, fuel + refill);
        }
        MovementState s = c.getState();
        if (!c.held(Input.ALT) || fuel == 0 || b.isGrounded() || s == MovementState.CLIMBING
                || s == MovementState.DASHING) {
            return;
        }
        fuel--;
        b.vy = Math.max(-maxRise, b.vy - thrust);
        c.suspendGravity();
        c.claimState(MovementState.JETPACKING);
    }

    /// Fuel left, for the HUD.
    ///
    /// #### Returns
    ///
    /// ticks of thrust remaining
    public int getFuel() {
        return fuel < 0 ? fuelTicks : fuel;
    }

    @Override
    public long hashState(long h) {
        return mix(h, fuel);
    }

    @Override
    public void reset() {
        fuel = -1;
    }
}
