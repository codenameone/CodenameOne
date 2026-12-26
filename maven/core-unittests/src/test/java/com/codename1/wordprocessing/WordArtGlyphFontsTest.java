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

import com.codename1.pdf.PdfFont;
import com.codename1.presentation.ChartPdfScriptsTest;
import java.io.IOException;
import java.util.Collections;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/// A WordArt line's glyphs are set and measured in the font their word is set in, so they
/// add up to the width the line was measured at.
class WordArtGlyphFontsTest {

    @AfterEach
    void reset() {
        PdfMeasurer.setFallbackFonts(null);
    }

    @Test
    void mixedWordGlyphsUseTheWordsFont() throws IOException {
        PdfFont fallback = PdfFont.loadTrueType(ChartPdfScriptsTest.font());
        PdfMeasurer.setFallbackFonts(Collections.singletonList(fallback));
        String line = "go a\u05e9\u05dc";
        float[] adv = new float[line.length()];
        PdfFont[] fonts = PdfExport.glyphFonts(PdfFont.HELVETICA, 20, line, adv);
        assertSame(PdfFont.HELVETICA, fonts[0], "a Latin word stays in the face");
        assertSame(fallback, fonts[3], "the Latin letter of a Hebrew word is set in the word's font");
        float sum = 0;
        for (float a : adv) {
            sum += a;
        }
        assertEquals(PdfMeasurer.stringWidth(PdfFont.HELVETICA, 20, line), sum, 0.01f,
                "the glyphs fill the measured line");
    }
}
