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

/// Looking up and down: holding up, or down, while standing still for `delayTicks`
/// sets a look direction that a camera pans by (see `getLook()`).
@com.codename1.impl.SharedWithBackend
public class LookAbility extends Ability {
    /// Ticks of holding before the camera pans.
    public int delayTicks = 30;

    private int held;
    private int look;

    @Override
    public void process(Actor c, PlatformWorld world) {
        Body b = c.getBody();
        int v = Input.vertical(c.getInput());
        if (v != 0 && b.isGrounded() && Input.horizontal(c.getInput()) == 0
                && c.getState() != MovementState.CLIMBING) {
            held++;
        } else {
            held = 0;
        }
        look = held >= delayTicks ? v : 0;
    }

    /// The look direction: -1 up, 1 down, 0 neither.
    ///
    /// #### Returns
    ///
    /// the direction
    public int getLook() {
        return look;
    }

    @Override
    public long hashState(long h) {
        return mix(mix(h, held), look);
    }

    @Override
    public void reset() {
        held = 0;
        look = 0;
    }
}
