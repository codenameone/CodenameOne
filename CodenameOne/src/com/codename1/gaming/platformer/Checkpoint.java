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

/// A checkpoint: touching it moves the player's respawn point here.
@com.codename1.impl.SharedWithBackend
public class Checkpoint extends Entity {
    private boolean reached;

    /// Creates a checkpoint.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    /// - `w`: width, fixed point
    /// - `h`: height, fixed point
    public Checkpoint(String id, int x, int y, int w, int h) {
        super(id, "checkpoint", x, y, w, h);
    }

    @Override
    public int getPhase() {
        return reached ? 1 : 0;
    }

    @Override
    public void onTouch(PlatformWorld world, Actor c) {
        if (reached || c != world.getPlayer()) { // NOPMD CompareObjectsWithEquals - identity is intended
            return;
        }
        reached = true;
        Body b = c.getBody();
        world.setSpawn(x + (w - b.w) / 2, y + h - c.getStandHeight());
        world.emit(WorldEvent.CHECKPOINT, x + w / 2, y, getId(), null);
    }

    @Override
    public long hashState(long h) {
        return Ability.mix(super.hashState(h), reached ? 1 : 0);
    }
}
