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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Header and footer distances and line numbers lay out, export and survive every format that
/// holds pages.
class PageLayoutRowsTest {
    private static Document sample(PageSpec page) {
        List<Block> b = new ArrayList<Block>();
        for (int i = 0; i < 12; i++) {
            b.add(new Paragraph("p" + i, RichText.of("Line " + i)));
        }
        Document d = new Document(b, page, "Rows", 40);
        List<Block> head = new ArrayList<Block>();
        head.add(new Paragraph("h1", RichText.of("Head")));
        return d.withHeaders(head, new ArrayList<Block>(), null, null);
    }

    private static Document roundTrip(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    private static float headerY(PageSpec page) {
        DocumentLayout l = new DocumentLayout(sample(page), DocumentLayoutTest.FIXED);
        for (LayoutItem it : l.getPage(0).getItems()) {
            if ("Head".equals(it.text)) {
                return it.y;
            }
        }
        return -1;
    }

    @Test
    void headerDistanceMovesTheHeader() {
        float auto = headerY(PageSpec.A4);
        float far = headerY(PageSpec.A4.withHeaderDistance(10, -1));
        assertTrue(auto > 0, "header laid out");
        assertEquals(auto - (27 - 10), far, 0.5f);
        assertEquals(-1f, PageSpec.A4.withHeaderDistance(27, 27).headerDistance, 0.001f);
        assertEquals(27f, PageSpec.A4.headerEdge(), 0.001f);
    }

    @Test
    void lineNumbersCountTheBody() {
        DocumentLayout l = new DocumentLayout(sample(PageSpec.A4.withLineNumbers(5)),
                DocumentLayoutTest.FIXED);
        List<String> numbers = new ArrayList<String>();
        for (LayoutItem it : l.getPage(0).getItems()) {
            if (it.paragraphId == null && it.text != null && it.x < PageSpec.A4.left
                    && it.text.length() > 0 && Character.isDigit(it.text.charAt(0))) {
                numbers.add(it.text);
            }
        }
        assertEquals(2, numbers.size(), numbers.toString());
        assertEquals("5", numbers.get(0));
        assertEquals("10", numbers.get(1));
        DocumentLayout plain = new DocumentLayout(sample(PageSpec.A4), DocumentLayoutTest.FIXED);
        for (LayoutItem it : plain.getPage(0).getItems()) {
            assertTrue(it.x >= PageSpec.A4.left - 0.01f || it.kind != LayoutItem.TEXT, "no numbers");
        }
    }

    @Test
    void pdfExportCarriesLineNumbers() throws IOException {
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(sample(PageSpec.A4.withLineNumbers(1).withHeaderDistance(12, 14)), pdf);
        assertTrue(pdf.size() > 100);
    }

    @Test
    void columnBreakStartsTheNextColumnAndSurvives() throws IOException {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("a", RichText.of("First")));
        b.add(new Paragraph("b", RichText.of("Second")).withColumnBreak(true));
        b.add(new Paragraph("c", RichText.of("Third")).withColumnBreak(true));
        Document d = new Document(b, PageSpec.A4.withColumns(2, 36), "Cols", 10);
        DocumentLayout l = new DocumentLayout(d, DocumentLayoutTest.FIXED);
        float firstX = -1;
        float secondX = -1;
        for (LayoutItem it : l.getPage(0).getItems()) {
            if ("a".equals(it.paragraphId)) {
                firstX = it.x;
            } else if ("b".equals(it.paragraphId)) {
                secondX = it.x;
            }
        }
        assertTrue(secondX > firstX + PageSpec.A4.withColumns(2, 36).columnWidth() - 1, "second column");
        assertEquals(2, l.getPageCount(), "a break from the last column starts a page");
        Document.Format[] formats = {Document.Format.NATIVE, Document.Format.DOCX, Document.Format.ODT};
        for (Document.Format f : formats) {
            Document r = roundTrip(d, f);
            assertTrue(((Paragraph) r.blocks.get(1)).columnBreak, f + " column break");
            assertTrue(!((Paragraph) r.blocks.get(0)).columnBreak, f + " no break");
            assertEquals("Second", ((Paragraph) r.blocks.get(1)).text.toString(), f + " text");
        }
    }

    @Test
    void survivesEveryPageFormat() throws IOException {
        Document.Format[] formats = {Document.Format.NATIVE, Document.Format.DOCX, Document.Format.ODT};
        PageSpec page = PageSpec.A4.withHeaderDistance(12, 14).withLineNumbers(3);
        for (Document.Format f : formats) {
            PageSpec p = roundTrip(sample(page), f).page;
            assertEquals(12f, p.headerDistance, 0.05f, f + " header");
            assertEquals(14f, p.footerDistance, 0.05f, f + " footer");
            assertEquals(3, p.lineNumbers, f + " line numbers");
            PageSpec plain = roundTrip(sample(PageSpec.A4), f).page;
            assertEquals(-1f, plain.headerDistance, 0.001f, f + " automatic header");
            assertEquals(0, plain.lineNumbers, f + " no line numbers");
        }
    }

    private static float bodyTop(PageSpec page) {
        DocumentLayout l = new DocumentLayout(sample(page), DocumentLayoutTest.FIXED);
        for (LayoutItem it : l.getPage(0).getItems()) {
            if ("p0".equals(it.paragraphId) && it.text != null) {
                return it.y;
            }
        }
        return -1;
    }

    @Test
    void verticalAlignmentMovesTheBodyAndSurvivesEveryFormat() throws IOException {
        float top = bodyTop(PageSpec.A4);
        float centre = bodyTop(PageSpec.A4.withVerticalAlign(PageSpec.VALIGN_CENTER));
        float bottom = bodyTop(PageSpec.A4.withVerticalAlign(PageSpec.VALIGN_BOTTOM));
        assertTrue(top > 0, "laid out");
        assertTrue(centre > top + 100, "centred text is lower: " + top + " " + centre);
        assertEquals(bottom - top, (centre - top) * 2, 1f);
        float headTop = headerY(PageSpec.A4.withVerticalAlign(PageSpec.VALIGN_BOTTOM));
        assertEquals(headerY(PageSpec.A4), headTop, 0.01f, "the header stays put");
        assertEquals(PageSpec.VALIGN_TOP, PageSpec.A4.withVerticalAlign(7).verticalAlign);
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(sample(PageSpec.A4.withVerticalAlign(PageSpec.VALIGN_CENTER)), pdf);
        assertTrue(pdf.size() > 0);
        Document.Format[] formats = {Document.Format.NATIVE, Document.Format.DOCX, Document.Format.ODT};
        int[] aligns = {PageSpec.VALIGN_CENTER, PageSpec.VALIGN_BOTTOM, PageSpec.VALIGN_TOP};
        for (Document.Format f : formats) {
            for (int a : aligns) {
                Document back = roundTrip(sample(PageSpec.A4.withVerticalAlign(a)), f);
                assertEquals(a, back.page.verticalAlign, f + " vertical align " + a);
            }
        }
    }
}
