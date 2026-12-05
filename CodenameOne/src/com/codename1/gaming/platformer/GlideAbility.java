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

/// Gliding: holding `Input#ALT` (or jump, when `holdJump`) while falling caps the
/// fall at `glideFall`.
@com.codename1.impl.SharedWithBackend
public class GlideAbility extends Ability {
    /// Fastest fall while gliding, fixed point per tick.
    public int glideFall = Fx.ratio(3, 4);
    /// Whether holding jump glides too, as in many platformers.
    public boolean holdJump = true;

    @Override
    public void process(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        boolean held = c.held(Input.ALT) || (holdJump && c.held(Input.JUMP) && !c.pressed(Input.JUMP));
        if (!held || b.isGrounded() || b.vy < 0 || c.getState() == MovementState.CLIMBING
                || c.getState() == MovementState.DASHING || c.isStateClaimed()) {
            return;
        }
        c.suspendGravity();
        b.vy = Math.min(b.vy + c.getGravity() / 4, glideFall);
        c.claimState(MovementState.GLIDING);
    }
}
