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
package com.codename1.ui;

import com.codename1.ui.geom.Shape;

/// Receives drawing as shapes and text instead of pixels, so it can be written out as
/// vectors (a PDF page, an SVG document). [#createGraphics(int, int)] returns an ordinary
/// [Graphics]: code that paints into one -- a chart, a painter -- paints into the target
/// unchanged.
///
/// Coordinates arrive with the Graphics translation applied, in the pixels of a surface
/// `width` by `height`. Fills, strokes, lines, rectangles, arcs, polygons, gradients (as
/// bands) and strings are recorded; images and affine transforms are not drawn, and a
/// custom `Paint` fills with the current color.
public abstract class VectorGraphicsTarget {
    /// Graphics that draw into this target.
    ///
    /// #### Parameters
    ///
    /// - `width`: the width of the drawing surface, the initial clip
    ///
    /// - `height`: the height of the drawing surface
    ///
    /// #### Returns
    ///
    /// new graphics
    public Graphics createGraphics(int width, int height) {
        return new Graphics(this, width, height);
    }

    /// Fills `shape`.
    ///
    /// #### Parameters
    ///
    /// - `shape`: the shape, in surface pixels
    ///
    /// - `argb`: the color, alpha in the top byte
    public abstract void fillShape(Shape shape, int argb);

    /// Strokes the outline of `shape`.
    ///
    /// #### Parameters
    ///
    /// - `shape`: the shape, in surface pixels
    ///
    /// - `stroke`: the line width, caps and joins
    ///
    /// - `argb`: the color, alpha in the top byte
    public abstract void strokeShape(Shape shape, Stroke stroke, int argb);

    /// Draws `text` with its top left at `(x, y)`, as [Graphics#drawString(String, int, int)]
    /// places it.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// - `font`: the font the painter measured the text with; may be null
    ///
    /// - `x`: left edge
    ///
    /// - `y`: top edge
    ///
    /// - `argb`: the color, alpha in the top byte
    public abstract void drawString(String text, Font font, int x, int y, int argb);

    /// The clip changed; drawing that follows is limited to this rectangle.
    ///
    /// #### Parameters
    ///
    /// - `x`: left
    ///
    /// - `y`: top
    ///
    /// - `width`: width
    ///
    /// - `height`: height
    public abstract void setClip(int x, int y, int width, int height);
}
