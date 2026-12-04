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

/// A horizontal dash on `Input#DASH`: `dashTicks` at `dashSpeed` in the facing
/// direction with gravity off, then a `cooldownTicks` wait. In the air it can be
/// used `airDashes` times before landing.
@com.codename1.impl.SharedWithBackend
public class DashAbility extends Ability {
    /// Dash speed, fixed point per tick.
    public int dashSpeed = Fx.of(5);
    /// Dash length in ticks.
    public int dashTicks = 10;
    /// Ticks before the next dash.
    public int cooldownTicks = 24;
    /// Dashes allowed per jump.
    public int airDashes = 1;

    private int remaining;
    private int cooldown;
    private int airUsed;
    private int direction;

    @Override
    public void process(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        if (cooldown > 0) {
            cooldown--;
        }
        if (remaining == 0 && cooldown == 0 && c.pressed(Input.DASH)
                && c.getState() != MovementState.CLIMBING
                && (b.isGrounded() || airUsed < airDashes)) {
            remaining = dashTicks;
            cooldown = cooldownTicks;
            int dir = Input.horizontal(c.getInput());
            direction = dir != 0 ? dir : c.getFacing();
            c.setFacing(direction);
            if (!b.isGrounded()) {
                airUsed++;
            }
        }
        if (remaining > 0) {
            remaining--;
            b.vx = direction * dashSpeed;
            b.vy = 0;
            c.suspendGravity();
            c.claimState(MovementState.DASHING);
        }
    }

    @Override
    public void lateProcess(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        if (b.isGrounded()) {
            airUsed = 0;
        }
        if (remaining > 0 && (b.hitLeft() || b.hitRight())) {
            remaining = 0;
        }
        if (remaining == 0 && c.getState() == MovementState.DASHING) {
            b.vx = Fx.mul(b.vx, Fx.HALF);
        }
    }

    /// Whether a dash is under way.
    ///
    /// #### Returns
    ///
    /// true mid dash
    public boolean isDashing() {
        return remaining > 0;
    }

    @Override
    public long hashState(long h) {
        return mix(mix(mix(mix(h, remaining), cooldown), airUsed), direction);
    }

    @Override
    public void reset() {
        remaining = 0;
        cooldown = 0;
        airUsed = 0;
        direction = 0;
    }
}
