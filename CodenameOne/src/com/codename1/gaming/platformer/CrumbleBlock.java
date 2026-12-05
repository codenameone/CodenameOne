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

/// A floor that gives way: `delayTicks` after the player first stands on it, its
/// cells vanish, and they come back `respawnTicks` later (never, if 0).
@com.codename1.impl.SharedWithBackend
public class CrumbleBlock extends BlockEntity {
    private final int delayTicks;
    private final int respawnTicks;
    private int timer = -1;
    private int gone = -1;

    /// Creates a crumbling block.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    /// - `x`: left, fixed point, on a tile edge
    /// - `y`: top, fixed point, on a tile edge
    /// - `w`: width, whole tiles, fixed point
    /// - `h`: height, whole tiles, fixed point
    /// - `delayTicks`: ticks between first being stood on and giving way
    /// - `respawnTicks`: ticks until it returns, 0 for never
    public CrumbleBlock(String id, int x, int y, int w, int h, int delayTicks, int respawnTicks) {
        super(id, "crumble", x, y, w, h);
        this.delayTicks = delayTicks;
        this.respawnTicks = respawnTicks;
    }

    @Override
    public int getPhase() {
        if (!isSolid()) {
            return 3;
        }
        if (timer < 0) {
            return 0;
        }
        return timer * 2 < delayTicks ? 2 : 1;
    }

    @Override
    public void onAdded(PlatformWorld world) {
        setSolid(world, true);
    }

    @Override
    public void step(PlatformWorld world) {
        if (timer > 0) {
            timer--;
            if (timer == 0) {
                setSolid(world, false);
                timer = -1;
                gone = respawnTicks;
                world.emit(WorldEvent.CRUMBLE, x + w / 2, y, getId(), null);
            }
        } else if (gone > 0) {
            gone--;
            if (gone == 0 && !setSolid(world, true)) {
                gone = 1;
            }
        }
    }

    @Override
    public void onTouch(PlatformWorld world, Actor c) {
        Body b = c.getBody();
        if (isSolid() && timer < 0 && b.isGrounded() && b.y + b.h == y) {
            timer = delayTicks;
        }
    }

    @Override
    public long hashState(long h) {
        return Ability.mix(Ability.mix(super.hashState(h), timer), gone);
    }
}
