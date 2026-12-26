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
package com.codename1.wordprocessing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// A font with no line gap in its metrics is set at 1.2 times its size, as AppKit and
/// Keynote set Helvetica; a font whose metrics carry a gap keeps its own height.
class ScreenMeasurerLineHeightTest {

    @Test
    void aFontAsTallAsItsSizeGetsAppKitsLineGap() {
        assertEquals(120, ScreenMeasurer.lineHeight(100, 100), 0.001f);
        assertEquals(120, ScreenMeasurer.lineHeight(104, 100), 0.001f);
    }

    @Test
    void aFontWithItsOwnGapKeepsIt() {
        // Montserrat: 122 at 100, as NSLayoutManager answers too
        assertEquals(122, ScreenMeasurer.lineHeight(122, 100), 0.001f);
        assertEquals(115, ScreenMeasurer.lineHeight(115, 100), 0.001f);
    }

    @Test
    void theGapGoesAboveTheTextAsInAppKit() {
        // NSLayoutManager: Helvetica Light at 100 reports ascent 77, descent 23, and sets
        // its baseline 97 down a 120 line
        assertEquals(97, ScreenMeasurer.lineAscent(77, 100, 100), 0.001f);
        assertEquals(96, ScreenMeasurer.lineAscent(96, 122, 100), 0.001f);
    }
}
