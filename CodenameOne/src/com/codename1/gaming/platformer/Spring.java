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

/// A spring pad that launches whoever lands on it upward at `power`, restoring
/// their air jumps.
@com.codename1.impl.SharedWithBackend
public class Spring extends LevelEntity {
    private final int power;
    private int compressed;

    /// Creates a spring.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    /// - `w`: width, fixed point
    /// - `h`: height, fixed point
    /// - `power`: launch speed, fixed point per tick
    public Spring(String id, int x, int y, int w, int h, int power) {
        super(id, "spring", x, y, w, h);
        this.power = power;
    }

    @Override
    public int getPhase() {
        return compressed > 0 ? 1 : 0;
    }

    @Override
    public void step(PlatformWorld world) {
        if (compressed > 0) {
            compressed--;
        }
    }

    @Override
    public void onTouch(PlatformWorld world, Actor c) {
        Body b = c.getBody();
        if (b.vy < 0 && compressed > 0) {
            return;
        }
        if (b.getPreviousY() + b.h <= y + h / 2 || b.isGrounded()) {
            b.vy = -power;
            b.y = Math.min(b.y, y - b.h);
            compressed = 10;
            JumpAbility j = c.getAbility(JumpAbility.class);
            if (j != null) {
                j.resetJumps(1);
            }
            world.emit(WorldEvent.BOUNCE, x + w / 2, y, c.getId(), null);
        }
    }

    @Override
    public long hashState(long h) {
        return Ability.mix(super.hashState(h), compressed);
    }
}
