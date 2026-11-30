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

/// A band of whole lines painted behind the text of a `CodeEditor`: the lines a change
/// touched, the body of a method being inspected, the lines a search found.
///
/// Lines are 1-based and the range is inclusive. The color is `0xRRGGBB`, painted at
/// the given opacity so the syntax colors stay readable on top of it. Where two bands
/// overlap, the one given later is painted over the earlier one.
public final class CodeLineHighlight {
    private final int startLine;
    private final int endLine;
    private final int color;
    private final int alpha;

    /// A band from `startLine` to `endLine`, inclusive, at the default opacity.
    ///
    /// #### Parameters
    ///
    /// - `startLine`: the first 1-based line
    ///
    /// - `endLine`: the last 1-based line; a value below `startLine` paints `startLine` alone
    ///
    /// - `color`: the band's color, `0xRRGGBB`
    public CodeLineHighlight(int startLine, int endLine, int color) {
        this(startLine, endLine, color, 64);
    }

    /// A band with an explicit opacity.
    ///
    /// #### Parameters
    ///
    /// - `startLine`: the first 1-based line
    ///
    /// - `endLine`: the last 1-based line
    ///
    /// - `color`: the band's color, `0xRRGGBB`
    ///
    /// - `alpha`: the opacity, 0 (invisible) to 255 (opaque)
    public CodeLineHighlight(int startLine, int endLine, int color, int alpha) {
        this.startLine = Math.max(1, startLine);
        this.endLine = Math.max(this.startLine, endLine);
        this.color = color & 0xffffff;
        this.alpha = Math.max(0, Math.min(255, alpha));
    }

    /// The first 1-based line.
    public int getStartLine() {
        return startLine;
    }

    /// The last 1-based line, inclusive.
    public int getEndLine() {
        return endLine;
    }

    /// The color, `0xRRGGBB`.
    public int getColor() {
        return color;
    }

    /// The opacity, 0 to 255.
    public int getAlpha() {
        return alpha;
    }
}
