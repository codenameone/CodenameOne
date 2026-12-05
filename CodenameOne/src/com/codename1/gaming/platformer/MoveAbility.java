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

/// Horizontal movement: walking, running while `Input#RUN` is held, crawling while
/// crouched, with separate acceleration on the ground and in the air.
@com.codename1.impl.SharedWithBackend
public class MoveAbility extends Ability {
    /// Walking speed, fixed point per tick.
    public int walkSpeed = Fx.ratio(3, 2);
    /// Running speed, fixed point per tick.
    public int runSpeed = Fx.ratio(5, 2);
    /// Speed while crouched.
    public int crawlSpeed = Fx.ratio(3, 4);
    /// Change of speed per tick on the ground.
    public int groundAcceleration = Fx.ratio(1, 4);
    /// Change of speed per tick on the ground with no input, the friction.
    public int groundDeceleration = Fx.ratio(3, 8);
    /// Change of speed per tick in the air.
    public int airAcceleration = Fx.ratio(3, 20);
    /// Whether `Input#RUN` is honoured.
    public boolean canRun = true;

    @Override
    public void process(Actor c, PlatformWorld world) {
        MovementState s = c.getState();
        if (s == MovementState.DASHING || s == MovementState.CLIMBING || s == MovementState.DEAD
                || c.isControlLocked()) {
            return;
        }
        Body b = c.getBody();
        int dir = Input.horizontal(c.getInput());
        if (dir != 0) {
            c.setFacing(dir);
        }
        boolean crouched = b.h < c.getStandHeight();
        boolean running = canRun && c.held(Input.RUN) && !crouched;
        int speed = crouched ? crawlSpeed : running ? runSpeed : walkSpeed;
        int target = dir * speed;
        int accel;
        if (b.isGrounded()) {
            accel = dir == 0 ? groundDeceleration : groundAcceleration;
        } else {
            accel = airAcceleration;
        }
        b.vx = Fx.approach(b.vx, target, accel);
        if (b.isGrounded() && !crouched && b.vx != 0 && running && dir != 0) {
            c.claimState(MovementState.RUNNING);
        }
    }
}
