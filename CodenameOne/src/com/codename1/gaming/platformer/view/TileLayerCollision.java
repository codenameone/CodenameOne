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

package com.codename1.gaming.platformer.view;

import com.codename1.gaming.SpriteSheet;
import com.codename1.gaming.level.TileLayer;
import com.codename1.gaming.platformer.Tile;
import com.codename1.gaming.platformer.TileGrid;

/// Converts between a drawn `com.codename1.gaming.level.TileLayer` and the
/// collision `TileGrid` the simulation reads.
///
/// A game painting its levels with an atlas keeps one table, "frame N of the
/// sheet is solid, frame M is a one-way ledge", and derives the collision from
/// the art with `#toGrid`; a game that writes `Tile` characters derives the art
/// from the collision with `#toLayer`.
public final class TileLayerCollision {
    private TileLayerCollision() {
    }

    /// Builds the collision grid for a tile layer.
    ///
    /// #### Parameters
    ///
    /// - `layer`: the drawn layer
    /// - `frameKinds`: the `Tile` kind of each sheet frame; frames past the end and
    ///   empty cells are `Tile#EMPTY`
    ///
    /// #### Returns
    ///
    /// a grid of the same size and tile size
    public static TileGrid toGrid(TileLayer layer, int[] frameKinds) {
        TileGrid g = new TileGrid(layer.getCols(), layer.getRows(), layer.getTileSize());
        for (int r = 0; r < layer.getRows(); r++) {
            for (int c = 0; c < layer.getCols(); c++) {
                int f = layer.getTile(c, r);
                g.set(c, r, f >= 0 && f < frameKinds.length ? frameKinds[f] : Tile.EMPTY);
            }
        }
        return g;
    }

    /// Builds a tile layer that draws a collision grid.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid
    /// - `sheet`: the tileset
    /// - `kindFrames`: the sheet frame for each `Tile` kind, indexed by kind; -1 or
    ///   past the end draws nothing
    ///
    /// #### Returns
    ///
    /// the layer
    public static TileLayer toLayer(TileGrid grid, SpriteSheet sheet, int[] kindFrames) {
        TileLayer layer = new TileLayer(sheet, grid.getCols(), grid.getRows(), grid.getTileSize() >> 16);
        for (int r = 0; r < grid.getRows(); r++) {
            for (int c = 0; c < grid.getCols(); c++) {
                int k = grid.get(c, r);
                layer.setTile(c, r, k >= 0 && k < kindFrames.length ? kindFrames[k] : -1);
            }
        }
        return layer;
    }
}
