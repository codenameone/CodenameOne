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
package com.codename1.presentation;

import com.codename1.impl.office.Protobuf;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.LayoutItem;
import com.codename1.wordprocessing.Measurer;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Keynote text set the width Keynote gives it: the insets its style states and a box sized
/// to its text that never breaks a word. "DevOps" and "APMs" used to break into "DevOp" "s"
/// and "APM" "s".
class KeynoteTextFitTest {

    // every character 10 points wide, lines 12 high
    private static final Measurer TEN = new Measurer() {
        @Override
        public float width(String text, TextStyle style) {
            return text.length() * 10;
        }

        @Override
        public float ascent(TextStyle style) {
            return 9;
        }

        @Override
        public float descent(TextStyle style) {
            return 3;
        }
    };

    private static byte[] padding(float l, float t, float r, float b) {
        byte[] out = new byte[20];
        float[] v = {l, t, r, b};
        for (int i = 0; i < 4; i++) {
            out[i * 5] = (byte) ((i + 1) << 3 | 5);
            int bits = Float.floatToIntBits(v[i]);
            for (int k = 0; k < 4; k++) {
                out[i * 5 + 1 + k] = (byte) (bits >> (8 * k));
            }
        }
        return out;
    }

    @Test
    void paddingIsReadInPoints() throws Exception {
        byte[] d = padding(4, 2.7f, 4, 7.2f);
        float[] p = KeynoteReader.padding(new Protobuf(d, 0, d.length));
        assertEquals(4, p[0], 0.001f);
        assertEquals(2.7f, p[1], 0.001f);
        assertEquals(4, p[2], 0.001f);
        assertEquals(7.2f, p[3], 0.001f);
    }

    @Test
    void emptyPaddingIsNoInset() throws Exception {
        float[] p = KeynoteReader.padding(new Protobuf(new byte[0], 0, 0));
        assertEquals(0, p[0] + p[1] + p[2] + p[3], 0.001f);
    }

    @Test
    void onlyABoxWithoutAFixedWidthSizesToItsText() {
        assertTrue(KeynoteReader.sizesToText(0));
        assertTrue(KeynoteReader.sizesToText(2));
        assertFalse(KeynoteReader.sizesToText(1));
        assertFalse(KeynoteReader.sizesToText(3));
        assertFalse(KeynoteReader.sizesToText(-1));
    }

    private static TextFrame frame(String text, String fit) {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p0", RichText.of(text, TextStyle.DEFAULT)));
        return new TextFrame(b, 0, 0, 0, 0, TextFrame.TOP, fit, true);
    }

    private static int lines(TextBoxLayout l) {
        int n = 0;
        for (LayoutItem it : l.layout.getPage(0).getItems()) {
            if (it.kind == LayoutItem.TEXT) {
                n++;
            }
        }
        return n;
    }

    @Test
    void aBoxSizedToItsTextGrowsAboutItsCentreRatherThanBreakAWord() {
        // "APMs" is 40 points in a box stored 30 wide
        TextBoxLayout grown = TextBoxLayout.of(frame("APMs", TextFrame.FIT_GROW), 30, 20, TEN);
        assertEquals(1, lines(grown));
        assertEquals(-5, grown.offsetX, 0.001f);
        TextBoxLayout fixed = TextBoxLayout.of(frame("APMs", TextFrame.FIT_NONE), 30, 20, TEN);
        assertEquals(2, lines(fixed));
        assertEquals(0, fixed.offsetX, 0.001f);
    }

    @Test
    void growingStillWrapsBetweenWords() {
        TextBoxLayout l = TextBoxLayout.of(frame("ab cd ef", TextFrame.FIT_GROW), 30, 20, TEN);
        assertEquals(0, l.offsetX, 0.001f);
        assertTrue(lines(l) >= 2);
    }
}
