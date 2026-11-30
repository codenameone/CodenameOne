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

/// A locked door: solid until the player touches it holding the key it names,
/// which is used up.
@com.codename1.impl.SharedWithBackend
public class Door extends BlockEntity {
    private final String key;

    /// Creates a door.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    /// - `x`: left, fixed point, on a tile edge
    /// - `y`: top, fixed point, on a tile edge
    /// - `w`: width, whole tiles, fixed point
    /// - `h`: height, whole tiles, fixed point
    /// - `key`: the key name that opens it
    public Door(String id, int x, int y, int w, int h, String key) {
        super(id, "door", x, y, w, h);
        this.key = key;
    }

    /// The key that opens the door.
    ///
    /// #### Returns
    ///
    /// the key name
    public String getKey() {
        return key;
    }

    @Override
    public int getPhase() {
        return isSolid() ? 0 : 1;
    }

    @Override
    public void onAdded(PlatformWorld world) {
        setSolid(world, true);
    }

    @Override
    public void onTouch(PlatformWorld world, Actor c) {
        if (isSolid() && c == world.getPlayer() && world.useKey(key)) { // NOPMD CompareObjectsWithEquals - identity is intended
            setSolid(world, false);
            world.emit(WorldEvent.OPEN, x + w / 2, y + h / 2, getId(), key);
        }
    }
}
