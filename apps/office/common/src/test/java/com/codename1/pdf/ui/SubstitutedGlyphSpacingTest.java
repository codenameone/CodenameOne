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
package com.codename1.pdf.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.pdf.PdfFont;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import com.codename1.ui.Image;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/// A standard PDF font has no outlines, so each glyph is drawn in a platform
/// face at the advance the PDF font gives it. A Times "Q" is much wider than
/// a sans one, and drawn at the left of its advance it left a gap that read
/// as "Q uarterly" in the Docs print preview.
@CodenameOneTest
public class SubstitutedGlyphSpacingTest {
    private static final String WORD = "Quarterly";
    private static final float EM = 48;

    @Test
    public void glyphGapsWithinAWordAreEven() throws Exception {
        final List<int[]> runs = new ArrayList<int[]>();
        Display.getInstance().callSeriallyAndWait(() -> {
            int w = 400;
            int h = 80;
            Image img = Image.createImage(w, h, 0xffffffff);
            GraphicsPdfDevice dev = new GraphicsPdfDevice(img.getGraphics(), img, w, h);
            // laid out exactly as the PDF renderer places a Times-Roman word
            double x = 10;
            for (int i = 0; i < WORD.length(); i++) {
                String c = WORD.substring(i, i + 1);
                dev.text(c, 1, false, false, new double[] {EM, 0, 0, -EM, x, 60}, 0xff000000);
                x += PdfFont.TIMES_ROMAN.getStringWidth(c, EM);
            }
            int[] rgb = img.getRGB();
            int start = -1;
            for (int cx = 0; cx <= w; cx++) {
                boolean ink = false;
                for (int cy = 0; cx < w && cy < h && !ink; cy++) {
                    ink = (rgb[cy * w + cx] & 0xff) < 128;
                }
                if (ink && start < 0) {
                    start = cx;
                } else if (!ink && start >= 0) {
                    runs.add(new int[] {start, cx});
                    start = -1;
                }
            }
        });
        StringBuilder gaps = new StringBuilder();
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int i = 1; i < runs.size(); i++) {
            int gap = runs.get(i)[0] - runs.get(i - 1)[1];
            gaps.append(gap).append(' ');
            min = Math.min(min, gap);
            max = Math.max(max, gap);
        }
        assertTrue(runs.size() >= 6, "the word's glyphs stand apart: " + runs.size() + " runs, gaps " + gaps);
        // Before: the gap after Q was about a fifth of the em, the others a pixel or two.
        assertTrue(max - min <= EM / 12, "even gaps within \"" + WORD + "\": " + gaps);
    }
}
