/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.ui.table;

/// Gives single cells of a `GridColumn` a look of their own: bold or italic text,
/// decorations, colours, alignment and wrapping. The grid asks while it paints, so the
/// answers must be quick and must not allocate.
///
/// A column without a styler paints every cell in the row's style.
public interface GridCellStyler {
    /// Bold text, a bit of `getTextStyle`.
    int BOLD = 1;
    /// Italic text, a bit of `getTextStyle`.
    int ITALIC = 2;
    /// Underlined text, a bit of `getTextStyle`.
    int UNDERLINE = 4;
    /// Struck-through text, a bit of `getTextStyle`.
    int STRIKETHROUGH = 8;
    /// Text that wraps onto more lines, a bit of `getTextStyle`.
    int WRAP = 16;

    /// The decorations of a cell's text.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid painting the cell
    ///
    /// - `row`: the view row of the cell
    ///
    /// - `column`: the column of the cell
    ///
    /// #### Returns
    ///
    /// the bits `BOLD`, `ITALIC`, `UNDERLINE`, `STRIKETHROUGH` and `WRAP` that apply, 0 for none
    int getTextStyle(DataGrid grid, int row, GridColumn column);

    /// The colour of a cell's text.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid painting the cell
    ///
    /// - `row`: the view row of the cell
    ///
    /// - `column`: the column of the cell
    ///
    /// #### Returns
    ///
    /// an RGB colour, or -1 for the row style's
    int getTextColor(DataGrid grid, int row, GridColumn column);

    /// The colour painted behind a cell.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid painting the cell
    ///
    /// - `row`: the view row of the cell
    ///
    /// - `column`: the column of the cell
    ///
    /// #### Returns
    ///
    /// an RGB colour, or -1 for the row's background
    int getFillColor(DataGrid grid, int row, GridColumn column);

    /// The horizontal alignment of a cell's content.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid painting the cell
    ///
    /// - `row`: the view row of the cell
    ///
    /// - `column`: the column of the cell
    ///
    /// #### Returns
    ///
    /// `Component.LEFT`, `Component.CENTER` or `Component.RIGHT`, or -1 for the column's
    int getAlignment(DataGrid grid, int row, GridColumn column);

    /// The vertical alignment of a cell's content.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid painting the cell
    ///
    /// - `row`: the view row of the cell
    ///
    /// - `column`: the column of the cell
    ///
    /// #### Returns
    ///
    /// `Component.TOP`, `Component.CENTER` or `Component.BOTTOM`, or -1 for centred
    int getVerticalAlignment(DataGrid grid, int row, GridColumn column);
}
