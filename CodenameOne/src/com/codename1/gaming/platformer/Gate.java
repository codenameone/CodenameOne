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

/// A gate wired to a channel: open while the channel is on (or off, when
/// `inverted`). `Switch`es turn channels on and off.
@com.codename1.impl.SharedWithBackend
public class Gate extends BlockEntity {
    private final int channel;
    private final boolean inverted;

    /// Creates a gate.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    /// - `x`: left, fixed point, on a tile edge
    /// - `y`: top, fixed point, on a tile edge
    /// - `w`: width, whole tiles, fixed point
    /// - `h`: height, whole tiles, fixed point
    /// - `channel`: the channel, 0 to 31
    /// - `inverted`: true to be open while the channel is off
    public Gate(String id, int x, int y, int w, int h, int channel, boolean inverted) {
        super(id, "gate", x, y, w, h);
        this.channel = channel;
        this.inverted = inverted;
    }

    @Override
    public int getPhase() {
        return isSolid() ? 0 : 1;
    }

    @Override
    public void onAdded(PlatformWorld world) {
        setSolid(world, world.isChannelOn(channel) == inverted);
    }

    @Override
    public void step(PlatformWorld world) {
        boolean wantSolid = world.isChannelOn(channel) == inverted;
        boolean was = isSolid();
        if (setSolid(world, wantSolid) && was != wantSolid) {
            world.emit(WorldEvent.OPEN, x + w / 2, y + h / 2, getId(), null);
        }
    }
}
