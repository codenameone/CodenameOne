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

/// Crouching and crawling: holding down on the ground shrinks the body to
/// `crouchHeight`, keeping its feet in place. The character stands again only when
/// there is room above, so it can crawl through a one-tile gap and stays crouched
/// under it.
@com.codename1.impl.SharedWithBackend
public class CrouchAbility extends Ability {
    /// Height while crouched, fixed point.
    public int crouchHeight = Fx.of(8);

    @Override
    public void process(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        MovementState s = c.getState();
        if (s == MovementState.CLIMBING || s == MovementState.DASHING || s == MovementState.DEAD) {
            return;
        }
        boolean want = b.isGrounded() && c.held(Input.DOWN) && !c.pressed(Input.JUMP);
        int stand = c.getStandHeight();
        if (want && b.h > crouchHeight) {
            b.y += b.h - crouchHeight;
            b.h = crouchHeight;
        } else if (!want && b.h < stand) {
            int grow = stand - b.h;
            if (!world.getGrid().blocked(b.x, b.y - grow, b.w, grow)) {
                b.y -= grow;
                b.h = stand;
            }
        }
        if (b.h < stand && b.isGrounded()) {
            c.claimState(b.vx == 0 ? MovementState.CROUCHING : MovementState.CRAWLING);
        }
    }
}
