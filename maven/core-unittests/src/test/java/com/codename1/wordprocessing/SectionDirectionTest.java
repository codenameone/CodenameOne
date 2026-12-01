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

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Right-to-left sections and vertical text in table cells and text boxes: the model, the
/// layout, PDF export and every editable format.
class SectionDirectionTest extends UITestBase {
    private static final Document.Format[] FORMATS = {
        Document.Format.DOCX, Document.Format.ODT, Document.Format.NATIVE};

    private static Document doc(PageSpec page, Block... blocks) {
        List<Block> list = new ArrayList<Block>();
        for (Block b : blocks) {
            list.add(b);
        }
        return new Document(list, page, null, 1);
    }

    private static Document roundTrip(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    private static LayoutItem find(Document d, String s) {
        for (LayoutItem i : new DocumentLayout(d, DocumentLayoutTest.FIXED).getPage(0).getItems()) {
            if (i.kind == LayoutItem.TEXT && s.equals(i.text)) {
                return i;
            }
        }
        throw new AssertionError("no " + s);
    }

    private static PageSpec rtl(PageSpec p) {
        return p.withTextFlags(p.textFlags | PageSpec.RTL);
    }

    @Test
    void sectionRtlSurvivesEveryFormat() throws IOException {
        Document d = doc(rtl(PageSpec.LETTER), new Paragraph("p1", RichText.of("hello")));
        for (Document.Format f : FORMATS) {
            assertTrue(roundTrip(d, f).page.has(PageSpec.RTL), f.toString());
            assertFalse(roundTrip(doc(PageSpec.LETTER, new Paragraph("p1", RichText.of("hello"))), f)
                    .page.has(PageSpec.RTL), f.toString());
        }
    }

    @Test
    void sectionRtlMirrorsParagraphsAndColumns() throws IOException {
        Paragraph p = new Paragraph("p1", RichText.of("hello"));
        LayoutItem ltr = find(doc(PageSpec.LETTER, p), "hello");
        LayoutItem right = find(doc(rtl(PageSpec.LETTER), p), "hello");
        assertTrue(ltr.x < 100, "ltr paragraph starts at the left margin: " + ltr.x);
        assertTrue(right.x + right.width > PageSpec.LETTER.width - 100,
                "rtl section paragraph ends at the right margin: " + right.x);
        PageSpec two = PageSpec.LETTER.withColumns(2, 36);
        LayoutItem first = find(doc(rtl(two), p), "hello");
        assertTrue(first.x > two.width / 2, "rtl section fills its right column first: " + first.x);
        LayoutItem ltrFirst = find(doc(two, p), "hello");
        assertTrue(ltrFirst.x < two.width / 2, "ltr section fills its left column first");
        Table t = Table.ofText("t1", new String[][] {{"a", "b"}});
        assertTrue(find(doc(rtl(PageSpec.LETTER), t), "a").x > find(doc(rtl(PageSpec.LETTER), t), "b").x,
                "a table in an rtl section reads from the right");
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(doc(rtl(two), p), pdf);
        assertTrue(pdf.size() > 100);
    }

    private static Table vertical(int dir) {
        Table t = Table.ofText("t1", new String[][] {{"abcdefgh", "x"}});
        return t.withCellFormat(0, 0, t.cellFormat(0, 0).withTextDirection(dir));
    }

    private static Table firstTable(Document d) {
        for (Block b : d.blocks) {
            if (b instanceof Table) {
                return (Table) b;
            }
        }
        throw new AssertionError("no table");
    }

    @Test
    void cellTextDirectionSurvivesEveryFormat() throws IOException {
        for (Document.Format f : FORMATS) {
            assertEquals(Table.CellFormat.TOP_TO_BOTTOM, firstTable(roundTrip(doc(PageSpec.LETTER,
                    vertical(Table.CellFormat.TOP_TO_BOTTOM)), f)).cellFormat(0, 0).textDirection, f.toString());
            assertEquals(Table.CellFormat.BOTTOM_TO_TOP, firstTable(roundTrip(doc(PageSpec.LETTER,
                    vertical(Table.CellFormat.BOTTOM_TO_TOP)), f)).cellFormat(0, 0).textDirection, f.toString());
            assertEquals(Table.CellFormat.HORIZONTAL, firstTable(roundTrip(doc(PageSpec.LETTER,
                    vertical(Table.CellFormat.HORIZONTAL)), f)).cellFormat(0, 0).textDirection, f.toString());
        }
        assertEquals(Table.CellFormat.TOP_TO_BOTTOM, DocxReader.cellDirection("tbRl"));
        assertEquals(Table.CellFormat.BOTTOM_TO_TOP, DocxReader.cellDirection("btLr"));
        assertEquals(Table.CellFormat.HORIZONTAL, DocxReader.cellDirection("lrTb"));
    }

    @Test
    void verticalCellTextIsTurned() throws IOException {
        LayoutItem flat = find(doc(PageSpec.LETTER, vertical(Table.CellFormat.HORIZONTAL)), "abcdefgh");
        assertEquals(0, flat.turn);
        LayoutItem down = find(doc(PageSpec.LETTER, vertical(Table.CellFormat.TOP_TO_BOTTOM)), "abcdefgh");
        assertEquals(90, down.turn);
        assertTrue(down.height > down.width, "the turned box stands upright: " + down.width + "x" + down.height);
        assertEquals(flat.width, down.height, 0.01f);
        LayoutItem up = find(doc(PageSpec.LETTER, vertical(Table.CellFormat.BOTTOM_TO_TOP)), "abcdefgh");
        assertEquals(270, up.turn);
        // the row grows to hold the turned line
        LayoutItem x = find(doc(PageSpec.LETTER, vertical(Table.CellFormat.TOP_TO_BOTTOM)), "x");
        assertTrue(x.y < down.y + down.height);
        LayoutItem u = down.unturned();
        assertEquals(down.width, u.height, 0.01f);
        assertEquals(down.x + down.width / 2, u.x + u.width / 2, 0.01f);
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(doc(PageSpec.LETTER, vertical(Table.CellFormat.BOTTOM_TO_TOP)), pdf);
        assertTrue(pdf.size() > 100);
    }

    private static DrawingShape shapeOf(Document d) {
        for (int i = 0; i < d.size(); i++) {
            if (d.get(i) instanceof Picture) {
                return ((Picture) d.get(i)).shape;
            }
            if (d.get(i) instanceof Paragraph) {
                RichText t = ((Paragraph) d.get(i)).text;
                for (int c = 0; c < t.length(); c++) {
                    if (t.objectAt(c) instanceof Picture) {
                        return ((Picture) t.objectAt(c)).shape;
                    }
                }
            }
        }
        throw new AssertionError("no shape");
    }

    @Test
    void textBoxDirectionSurvivesEveryFormat() throws IOException {
        DrawingShape up = DrawingShape.textBox("rising").withUpwardText();
        assertTrue(up.verticalText && up.upwardText);
        assertFalse(up.withVerticalText(true).upwardText);
        DrawingShape down = DrawingShape.textBox("falling").withVerticalText(true);
        for (Document.Format f : FORMATS) {
            DrawingShape got = shapeOf(roundTrip(doc(PageSpec.LETTER, new Paragraph("p1",
                    RichText.of(Picture.shape("i1", up, 100, 200), TextStyle.DEFAULT))), f));
            assertTrue(got.verticalText && got.upwardText, f.toString());
            got = shapeOf(roundTrip(doc(PageSpec.LETTER, new Paragraph("p1",
                    RichText.of(Picture.shape("i1", down, 100, 200), TextStyle.DEFAULT))), f));
            assertTrue(got.verticalText && !got.upwardText, f.toString());
        }
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(doc(PageSpec.LETTER, new Paragraph("p1",
                RichText.of(Picture.shape("i1", up, 100, 200), TextStyle.DEFAULT))), pdf);
        assertTrue(pdf.size() > 100);
    }
}
