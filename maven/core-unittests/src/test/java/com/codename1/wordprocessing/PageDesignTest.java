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

/// Page color, page borders and page number formats lay out, export and survive every
/// format that holds pages.
class PageDesignTest {
    private static Document sample() {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p1", RichText.of("Body")));
        PageSpec page = PageSpec.A4.withPageColor(0xfff2cc).withBorder(1.5f, 0x1f4e79)
                .withNumbering(PageSpec.NUMBER_LOWER_ROMAN, 3);
        Document d = new Document(b, page, "Design", 10);
        List<Block> foot = new ArrayList<Block>();
        RichText.Builder t = new RichText.Builder();
        t.append(new Field("PAGE", "1", false), TextStyle.DEFAULT);
        foot.add(new Paragraph("f1", t.build()));
        return d.withHeaders(new ArrayList<Block>(), foot, null, null);
    }

    private static Document roundTrip(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    @Test
    void numbersAreFormatted() {
        PageSpec p = PageSpec.A4;
        assertEquals("xiv", p.withNumbering(PageSpec.NUMBER_LOWER_ROMAN, 1).formatNumber(14));
        assertEquals("MCMXC", p.withNumbering(PageSpec.NUMBER_UPPER_ROMAN, 1).formatNumber(1990));
        assertEquals("c", p.withNumbering(PageSpec.NUMBER_LOWER_LETTER, 1).formatNumber(3));
        assertEquals("BB", p.withNumbering(PageSpec.NUMBER_UPPER_LETTER, 1).formatNumber(28));
        assertEquals("7", p.formatNumber(7));
    }

    @Test
    void layoutPaintsPaperBorderAndRomanNumber() {
        DocumentLayout l = new DocumentLayout(sample(), DocumentLayoutTest.FIXED);
        List<LayoutItem> items = l.getPage(0).getItems();
        LayoutItem paper = items.get(0);
        assertEquals(LayoutItem.FILL, paper.kind);
        assertEquals(0xfff2cc, paper.color);
        assertEquals(PageSpec.A4.width, paper.width, 0.01);
        boolean border = false;
        boolean number = false;
        for (LayoutItem it : items) {
            border |= it.kind == LayoutItem.FILL && it.color == 0x1f4e79;
            number |= "iii".equals(it.text);
        }
        assertTrue(border, "page border");
        assertTrue(number, "first page numbered iii");
    }

    @Test
    void pdfExportCarriesThePage() throws IOException {
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(sample(), pdf);
        assertTrue(pdf.size() > 100);
    }

    @Test
    void survivesEveryPageFormat() throws IOException {
        Document.Format[] formats = {Document.Format.NATIVE, Document.Format.DOCX, Document.Format.ODT};
        for (Document.Format f : formats) {
            PageSpec p = roundTrip(sample(), f).page;
            assertEquals(0xfff2cc, p.pageColor, f + " color");
            assertEquals(1.5f, p.borderWidth, 0.01f, f + " border");
            assertEquals(0x1f4e79, p.borderColor, f + " border color");
            assertEquals(PageSpec.NUMBER_LOWER_ROMAN, p.numberFormat, f + " format");
            assertEquals(3, p.numberStart, f + " start");
        }
        PageSpec plain = roundTrip(new Document(), Document.Format.DOCX).page;
        assertEquals(-1, plain.pageColor);
        assertEquals(0f, plain.borderWidth, 0.001f);
    }
}
