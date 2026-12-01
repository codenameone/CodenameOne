/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The draft view's layout (no headers, every picture in line) and digit shaping.
class DraftAndNumeralsTest {
    private static List<Block> one(String id, String text) {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph(id, RichText.of(text)));
        return b;
    }

    private static Document sample() {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p1", RichText.of("Body text")));
        b.add(new Picture("i1", DocumentInlineTest.PNG, "image/png", 100, 50, "")
                .withWrap(Picture.SQUARE, Picture.LEFT, 0, 9));
        b.add(new Paragraph("p2", RichText.of("After")));
        return new Document(b, PageSpec.A4, null, 10).withHeaders(one("h1", "Head"),
                one("f1", "Foot"), null, null);
    }

    private static String furniture(DocumentLayout l) {
        StringBuilder s = new StringBuilder();
        for (int p = 0; p < l.getPageCount(); p++) {
            for (LayoutItem it : l.getPage(p).getItems()) {
                if (it.kind == LayoutItem.TEXT && it.paragraphId == null && it.text != null) {
                    s.append(it.text);
                }
            }
        }
        return s.toString();
    }

    private static LayoutItem item(DocumentLayout l, int kind, String paragraph) {
        for (LayoutItem it : l.getPage(0).getItems()) {
            if (it.kind == kind && (paragraph == null || paragraph.equals(it.paragraphId))) {
                return it;
            }
        }
        return null;
    }

    @Test
    void draftHidesHeadersAndPlacesFloatsInLine() {
        DocumentLayout normal = new DocumentLayout(sample(), DocumentLayoutTest.FIXED, null);
        DocumentLayout draft = new DocumentLayout(sample(), DocumentLayoutTest.FIXED, null, true);
        assertTrue(furniture(normal).contains("Head"), furniture(normal));
        assertEquals("", furniture(draft));
        assertTrue(draft.isDraft());
        assertFalse(normal.isDraft());
        LayoutItem pic = item(draft, LayoutItem.PICTURE, null);
        assertNotNull(pic, "the picture is still shown in draft");
        LayoutItem after = item(draft, LayoutItem.TEXT, "p2");
        assertNotNull(after);
        // in line: the next paragraph starts below the picture, not wrapped beside it
        assertTrue(after.y >= pic.y + pic.height - 0.01f, after.y + " vs " + (pic.y + pic.height));
    }

    @Test
    void digitsAreShapedOnlyForDisplay() {
        assertEquals("a\u0661\u0662", LayoutPainter.shapeDigits("a12", LayoutPainter.NUMERALS_HINDI, null));
        assertEquals("12", LayoutPainter.shapeDigits("12", LayoutPainter.NUMERALS_ARABIC, null));
        assertEquals("12", LayoutPainter.shapeDigits("12", LayoutPainter.NUMERALS_CONTEXT, "Page 12"));
        assertEquals("\u0661\u0662", LayoutPainter.shapeDigits("12", LayoutPainter.NUMERALS_CONTEXT,
                "\u0635\u0641\u062d\u0629 12"));
    }
}
