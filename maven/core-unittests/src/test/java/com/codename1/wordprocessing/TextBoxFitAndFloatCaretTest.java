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

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A text box Word laid out on one line, wrapped by a wider fallback font, and the caret
/// of a paragraph that holds only a floating drawing.
class TextBoxFitAndFloatCaretTest extends UITestBase {
    // every glyph 0.6 of the size wide, a line 1.2 of it tall
    private static final DrawingShape.SizedMetrics METRICS = new DrawingShape.SizedMetrics() {
        @Override
        public DrawingShape.Widths at(final int size) {
            return new DrawingShape.Widths() {
                @Override
                public float width(String s) {
                    return s.length() * size * 0.6f;
                }
            };
        }

        @Override
        public int lineHeight(int size) {
            return Math.round(size * 1.2f);
        }
    };

    // a placeholder title: Hebrew letters in three words and a short fourth
    private static final String TITLE = "\u05d0\u05d1\u05d2 \u05d3\u05d4\u05d5\u05d6\u05d7"
            + " \u05d8\u05d9\u05da\u05db\u05dc\u05dd\u05de \u05df/4";

    @FormTest
    void wrappedTextBoxTextShrinksToFitItsBox() {
        DrawingShape box = DrawingShape.textBox(TITLE);
        // at 48px the title is two lines, 116px of text in a box 60px tall
        assertEquals(2, DrawingShape.lines(TITLE, 400, METRICS.at(48)).size());
        int size = box.fittedTextSize(48, 400, 60, METRICS);
        assertTrue(size < 48, "size " + size);
        int lines = DrawingShape.lines(TITLE, 400, METRICS.at(size)).size();
        assertTrue(lines == 1 || lines * METRICS.lineHeight(size) <= 60, "lines " + lines + " at " + size);
        // and not shrunk much further than it has to be
        assertTrue(size >= 25, "size " + size);
    }

    @FormTest
    void textThatFitsAndOtherShapesKeepTheirSize() {
        assertEquals(48, DrawingShape.textBox(TITLE).fittedTextSize(48, 1000, 60, METRICS));
        assertEquals(48, DrawingShape.of("rect").withText(TITLE).fittedTextSize(48, 400, 60, METRICS));
        // two paragraphs that each fit one line are not shrunk below one line each
        DrawingShape two = DrawingShape.textBox("\u05d0\u05d1\n\u05d2\u05d3");
        assertEquals(48, two.fittedTextSize(48, 400, 60, METRICS));
    }

    @FormTest
    void caretOfAParagraphHoldingOnlyAFloatingBoxStandsOnTheLine() {
        Picture p = Picture.shape("tb", DrawingShape.textBox(TITLE), 30, 20)
                .withWrap(Picture.IN_FRONT, Picture.LEFT, 0, 0);
        Paragraph rtl = new Paragraph("p", RichText.of(p, TextStyle.DEFAULT)).withRtl(true);
        DocumentLayout l = DocumentLayoutTest.layout(rtl, DocumentLayoutTest.para("q", "x"));
        float[] r = l.caretRect(new TextPosition("p", 0));
        assertNotNull(r);
        // the right-to-left line starts at the right margin (110), not at the box's left (10)
        assertTrue(r[1] > 60, "caret x " + r[1]);
    }

    @FormTest
    void caretAtTheStartOfARightToLeftLineIsAtItsRightEdge() {
        Paragraph rtl = DocumentLayoutTest.para("p", "\u05d0\u05d1 \u05d2\u05d3").withRtl(true);
        DocumentLayout l = DocumentLayoutTest.layout(rtl);
        float[] r = l.caretRect(new TextPosition("p", 0));
        assertNotNull(r);
        assertTrue(r[1] > 60, "caret x " + r[1]);
    }
}
