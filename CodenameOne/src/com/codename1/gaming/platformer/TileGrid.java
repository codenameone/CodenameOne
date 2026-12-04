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

/// The collision map of a level: a grid of `Tile` kinds.
///
/// Cells outside the grid read as `Tile#SOLID` to the left and right, so nothing
/// walks off the side of a level, and as `Tile#EMPTY` above and below, so a
/// actor can jump above the top row and falls out of the bottom one (which a
/// `PlatformWorld` treats as a death).
@com.codename1.impl.SharedWithBackend
public final class TileGrid {
    private final int cols;
    private final int rows;
    private final int tileSize;
    private final byte[] cells;
    private long edits;

    /// Creates an empty grid.
    ///
    /// #### Parameters
    ///
    /// - `cols`: the width in tiles
    /// - `rows`: the height in tiles
    /// - `tileSizePx`: the side of a tile in pixels, a whole number
    public TileGrid(int cols, int rows, int tileSizePx) {
        if (cols <= 0 || rows <= 0 || tileSizePx <= 1) {
            throw new IllegalArgumentException("Bad grid " + cols + "x" + rows + "@" + tileSizePx);
        }
        this.cols = cols;
        this.rows = rows;
        this.tileSize = Fx.of(tileSizePx);
        this.cells = new byte[cols * rows];
    }

    /// Builds a grid from rows of level-file characters (see `Tile`). Short rows are
    /// padded with empty cells.
    ///
    /// #### Parameters
    ///
    /// - `lines`: the rows, top first
    /// - `tileSizePx`: the side of a tile in pixels
    ///
    /// #### Returns
    ///
    /// the grid
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: on an actor that is not a tile
    public static TileGrid parse(String[] lines, int tileSizePx) {
        int w = 1;
        for (int i = 0; i < lines.length; i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            if (lines[i].length() > w) {
                w = lines[i].length();
            }
        }
        TileGrid g = new TileGrid(w, Math.max(1, lines.length), tileSizePx);
        for (int r = 0; r < lines.length; r++) {
            String line = lines[r];
            for (int c = 0; c < line.length(); c++) {
                int k = Tile.fromChar(line.charAt(c));
                if (k < 0) {
                    throw new IllegalArgumentException("Unknown tile '" + line.charAt(c)
                            + "' at column " + c + ", row " + r);
                }
                g.cells[r * w + c] = (byte) k;
            }
        }
        return g;
    }

    /// The width in tiles.
    ///
    /// #### Returns
    ///
    /// the column count
    public int getCols() {
        return cols;
    }

    /// The height in tiles.
    ///
    /// #### Returns
    ///
    /// the row count
    public int getRows() {
        return rows;
    }

    /// The side of a tile, fixed point.
    ///
    /// #### Returns
    ///
    /// the tile size
    public int getTileSize() {
        return tileSize;
    }

    /// The width of the level, fixed point.
    ///
    /// #### Returns
    ///
    /// the pixel width scaled by `Fx#ONE`
    public int getWidth() {
        return cols * tileSize;
    }

    /// The height of the level, fixed point.
    ///
    /// #### Returns
    ///
    /// the pixel height scaled by `Fx#ONE`
    public int getHeight() {
        return rows * tileSize;
    }

    /// The kind of a cell, with the out-of-bounds rule in the class description.
    ///
    /// #### Parameters
    ///
    /// - `c`: the column
    /// - `r`: the row
    ///
    /// #### Returns
    ///
    /// a `Tile` kind
    public int get(int c, int r) {
        if (c < 0 || c >= cols) {
            return Tile.SOLID;
        }
        if (r < 0 || r >= rows) {
            return Tile.EMPTY;
        }
        return cells[r * cols + c];
    }

    /// Changes a cell, for breakable blocks and the level editor. Cells outside the
    /// grid are ignored.
    ///
    /// #### Parameters
    ///
    /// - `c`: the column
    /// - `r`: the row
    /// - `kind`: the new `Tile` kind
    public void set(int c, int r, int kind) {
        if (c >= 0 && c < cols && r >= 0 && r < rows) {
            cells[r * cols + c] = (byte) kind;
            edits = Ability.mix(Ability.mix(Ability.mix(edits, c), r), kind);
        }
    }

    /// A digest of every change made with `set`, in order, so a replay's hash
    /// covers broken blocks without walking the whole grid each time.
    ///
    /// #### Returns
    ///
    /// the digest; 0 while the grid is as it was loaded
    public long editsHash() {
        return edits;
    }

    /// The column containing a fixed-point x.
    ///
    /// #### Parameters
    ///
    /// - `x`: a fixed-point x
    ///
    /// #### Returns
    ///
    /// the column index
    public int col(int x) {
        return Fx.floorDiv(x, tileSize);
    }

    /// The row containing a fixed-point y.
    ///
    /// #### Parameters
    ///
    /// - `y`: a fixed-point y
    ///
    /// #### Returns
    ///
    /// the row index
    public int row(int y) {
        return Fx.floorDiv(y, tileSize);
    }

    /// Whether any cell a rectangle touches is of a kind.
    ///
    /// #### Parameters
    ///
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    /// - `w`: width, fixed point
    /// - `h`: height, fixed point
    /// - `kind`: the `Tile` kind
    ///
    /// #### Returns
    ///
    /// true if one of the touched cells is `kind`
    public boolean overlaps(int x, int y, int w, int h, int kind) {
        int c1 = col(x + w - 1);
        int r1 = row(y + h - 1);
        for (int r = row(y); r <= r1; r++) {
            for (int c = col(x); c <= c1; c++) {
                if (get(c, r) == kind) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Whether a rectangle overlaps any solid cell, as a crouching actor asks
    /// before it stands up.
    ///
    /// #### Parameters
    ///
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    /// - `w`: width, fixed point
    /// - `h`: height, fixed point
    ///
    /// #### Returns
    ///
    /// true if the rectangle is blocked
    public boolean blocked(int x, int y, int w, int h) {
        return overlaps(x, y, w, h, Tile.SOLID);
    }

    /// The grid as level-file rows, the inverse of `parse`.
    ///
    /// #### Returns
    ///
    /// one string per row, top first
    public String[] toLines() {
        String[] out = new String[rows];
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < rows; r++) {
            sb.setLength(0);
            for (int c = 0; c < cols; c++) {
                sb.append(Tile.toChar(cells[r * cols + c]));
            }
            out[r] = sb.toString();
        }
        return out;
    }
}
