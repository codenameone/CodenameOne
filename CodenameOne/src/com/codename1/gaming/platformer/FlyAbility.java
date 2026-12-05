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

/// Free flight with no gravity, steered on both axes, for bats, ghosts and drones
/// (and a debug camera hero).
@com.codename1.impl.SharedWithBackend
public class FlyAbility extends Ability {
    /// Flying speed, fixed point per tick.
    public int speed = Fx.of(1);
    /// Change of speed per tick.
    public int acceleration = Fx.ratio(1, 8);

    @Override
    public void process(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        c.suspendGravity();
        int h = Input.horizontal(c.getInput());
        int v = Input.vertical(c.getInput());
        if (h != 0) {
            c.setFacing(h);
        }
        b.vx = Fx.approach(b.vx, h * speed, acceleration);
        b.vy = Fx.approach(b.vy, v * speed, acceleration);
        c.claimState(MovementState.JUMPING);
    }
}
