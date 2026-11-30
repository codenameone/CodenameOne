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

/// Base for entities that are made of solid tiles which come and go: doors, gates
/// and crumbling blocks. The rectangle must be aligned to whole tiles.
@com.codename1.impl.SharedWithBackend
public abstract class BlockEntity extends Entity {
    private boolean solid;

    /// Creates a block.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    /// - `type`: the kind
    /// - `x`: left, fixed point, on a tile edge
    /// - `y`: top, fixed point, on a tile edge
    /// - `w`: width, fixed point, whole tiles
    /// - `h`: height, fixed point, whole tiles
    protected BlockEntity(String id, String type, int x, int y, int w, int h) {
        super(id, type, x, y, w, h);
    }

    @Override
    public int getTouchMargin() {
        return Fx.of(2);
    }

    /// Whether the block's cells are currently solid.
    ///
    /// #### Returns
    ///
    /// true while solid
    public boolean isSolid() {
        return solid;
    }

    /// Makes the cells solid or empty. Becoming solid waits while a character is
    /// inside, so nobody is ever trapped in a wall.
    ///
    /// #### Parameters
    ///
    /// - `world`: the world
    /// - `s`: true for solid
    ///
    /// #### Returns
    ///
    /// true if the cells now match `s`
    protected boolean setSolid(PlatformWorld world, boolean s) {
        if (s == solid) {
            return true;
        }
        if (s) {
            for (int i = 0; i < world.getCharacters().size(); i++) {
                Actor c = world.getCharacters().get(i);
                if (c.isAlive() && c.getBody().overlaps(x, y, w, h)) {
                    return false;
                }
            }
        }
        TileGrid g = world.getGrid();
        int c1 = g.col(x + w - 1);
        int r1 = g.row(y + h - 1);
        for (int r = g.row(y); r <= r1; r++) {
            for (int c = g.col(x); c <= c1; c++) {
                g.set(c, r, s ? Tile.SOLID : Tile.EMPTY);
            }
        }
        solid = s;
        return true;
    }

    @Override
    public long hashState(long h) {
        return Ability.mix(super.hashState(h), solid ? 1 : 0);
    }
}
