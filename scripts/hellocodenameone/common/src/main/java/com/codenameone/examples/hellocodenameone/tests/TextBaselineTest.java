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

package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;

/// Holds every port to the contract `Font.getAscent()` states: a string drawn with
/// `drawString(s, x, y)` has its baseline at `y + getAscent()`, so `drawStringBaseline(s, x, b)`
/// puts the glyphs on `b`. Screenshot goldens cannot see this -- each port's golden is its own
/// rendering, so a port whose glyphs sit a fifth of the font size below where its ascent says
/// passes them every time. That is how the JavaScript port shipped exactly that (#6258, #6469).
///
/// "H" has no descender and a flat foot, so the lowest inked row of a run of them is the row just
/// above the baseline. Measured in a mutable image, whose pixels every port can read back.
public class TextBaselineTest extends BaseTest {
    private static final String SAMPLE = "HHHH";

    // Glyph rasterisation is allowed to bleed an antialiased row onto the baseline or stop a row
    // short of it; a misplaced baseline is many pixels off at these sizes.
    private static final int TOLERANCE = 2;

    @Override
    public boolean runTest() {
        try {
            String problem = check(Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_LARGE), "system large");
            if (problem == null) {
                problem = check(Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_MEDIUM), "system medium bold");
            }
            if (problem == null) {
                // The reproducer of #6469: a proportional system font derived to 50 pixels.
                problem = check(Font.createSystemFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, Font.SIZE_MEDIUM)
                        .derive(50, Font.STYLE_PLAIN), "proportional 50px");
            }
            if (problem == null && Font.isTrueTypeFileSupported()) {
                Font main = null;
                try {
                    main = Font.createTrueTypeFont("native:MainRegular", 6f);
                } catch (Throwable unavailable) {
                    // A port without the native:Main mapping; the system fonts above still ran.
                }
                if (main != null) {
                    problem = check(main, "native:MainRegular");
                }
            }
            if (problem != null) {
                fail(problem);
                return false;
            }
        } catch (Throwable t) {
            fail("text baseline check failed: " + t);
            return false;
        }
        done();
        return true;
    }

    @Override
    public boolean shouldTakeScreenshot() {
        return false;
    }

    /// Describes the misplacement, or answers null when both draws are on the baseline.
    private String check(Font font, String name) {
        int ascent = font.getAscent();
        int height = font.getHeight();
        int width = font.stringWidth(SAMPLE) + 8;
        int top = height;
        Image img = Image.createImage(width, height * 3, 0xffffffff);
        Graphics g = img.getGraphics();
        g.setFont(font);
        g.setColor(0);
        g.drawString(SAMPLE, 4, top);
        String problem = foot(img, top + ascent, name + " drawString at y=" + top + ", ascent " + ascent);
        if (problem != null) {
            return problem;
        }

        img = Image.createImage(width, height * 3, 0xffffffff);
        g = img.getGraphics();
        g.setFont(font);
        g.setColor(0);
        int baseline = height * 2;
        g.drawStringBaseline(SAMPLE, 4, baseline);
        return foot(img, baseline, name + " drawStringBaseline at " + baseline);
    }

    private static String foot(Image img, int baseline, String what) {
        int[] rgb = img.getRGB();
        int w = img.getWidth();
        int lowest = -1;
        for (int row = img.getHeight() - 1; row >= 0 && lowest < 0; row--) {
            for (int col = 0; col < w; col++) {
                int p = rgb[row * w + col];
                // Dark enough to be glyph ink and not an antialiased fringe.
                if (((p >> 16) & 0xff) < 128 && ((p >> 8) & 0xff) < 128 && (p & 0xff) < 128) {
                    lowest = row;
                    break;
                }
            }
        }
        if (lowest < 0) {
            return what + ": nothing was drawn";
        }
        // The foot of the glyph is the row just above the baseline.
        int expected = baseline - 1;
        if (Math.abs(lowest - expected) > TOLERANCE) {
            return what + ": glyph foot at row " + lowest + ", baseline says " + expected;
        }
        return null;
    }
}
