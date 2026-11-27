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
package com.codenameone.office.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/// The colour arithmetic inverted editing rests on: the port fallback recolours
/// pixels with it, and themed colours are pre-inverted with it.
class AppearanceTest {

    @Test
    void aWhitePageTurnsDarkAndBlackTextLight() {
        float[] m = Appearance.invertMatrix();
        assertTrue(luma(Appearance.recolour(0xffffffff, m)) < 20, "white page");
        assertTrue(luma(Appearance.recolour(0xff000000, m)) > 235, "black text");
    }

    @Test
    void redStaysRedAndAlphaIsKept() {
        int out = Appearance.recolour(0x80d02020, Appearance.invertMatrix());
        assertTrue((out >>> 24) == 0x80, "alpha");
        int r = (out >> 16) & 0xff;
        assertTrue(r > ((out >> 8) & 0xff) && r > (out & 0xff), "hue kept: " + Integer.toHexString(out));
    }

    /// Pre-inverting a themed colour and then inverting the screen gives the
    /// themed colour back, so dark chrome stays dark under inverted editing.
    @Test
    void invertingTwiceGivesTheThemeColourBack() {
        float[] m = Appearance.invertMatrix();
        int[] themed = {0xff15171b, 0xff23262d, 0xffd5d9e2, 0xff2c4fb8, 0xff141218};
        for (int c : themed) {
            int back = Appearance.recolour(Appearance.recolour(c, m), m);
            for (int shift = 0; shift <= 16; shift += 8) {
                int d = Math.abs(((back >> shift) & 0xff) - ((c >> shift) & 0xff));
                assertTrue(d <= 24, Integer.toHexString(c) + " came back as " + Integer.toHexString(back));
            }
        }
    }

    private static int luma(int argb) {
        return (((argb >> 16) & 0xff) * 3 + ((argb >> 8) & 0xff) * 6 + (argb & 0xff)) / 10;
    }
}
