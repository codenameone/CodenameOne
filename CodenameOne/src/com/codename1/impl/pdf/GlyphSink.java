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
package com.codename1.impl.pdf;

/// Receives a glyph outline in glyph space: the font's units divided by
/// its units per em, so that 1.0 is the font size.
@com.codename1.impl.SharedWithBackend
public interface GlyphSink {
    /// Starts a contour at `(x, y)`.
    void moveTo(double x, double y);

    /// A straight segment.
    void lineTo(double x, double y);

    /// A quadratic segment.
    void quadTo(double cx, double cy, double x, double y);

    /// A cubic segment.
    void curveTo(double c1x, double c1y, double c2x, double c2y, double x, double y);

    /// Closes the current contour.
    void closePath();
}
