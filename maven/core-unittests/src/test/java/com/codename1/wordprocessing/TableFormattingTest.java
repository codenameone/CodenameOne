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

/// Cell shading, borders, alignment and margins, row heights, table styles, looks and
/// alternative text: through every editable format, the layout, PDF export and undo.
class TableFormattingTest extends UITestBase {
    private static Table formatted() {
        Table t = Table.ofText("t1", new String[][] {{"a", "b"}, {"c", "d"}, {"e", "f"}});
        return t.withCellFormat(0, 0, Table.CellFormat.DEFAULT.withShading(0xff0000))
                .withCellFormat(0, 1, Table.CellFormat.DEFAULT.withBorder(1.5f, 0x00ff00))
                .withCellFormat(1, 0, Table.CellFormat.DEFAULT.withBorder(0, 0)
                        .withVerticalAlign(Table.CellFormat.CENTER))
                .withCellFormat(1, 1, Table.CellFormat.DEFAULT.withMargin(9)
                        .withVerticalAlign(Table.CellFormat.BOTTOM))
                .withRowHeight(2, 40).withStyle("GridTable4-Accent1")
                .withLook(Table.LOOK_FIRST_ROW | Table.LOOK_LAST_ROW)
                .withAltText("Sales", "Sales by quarter");
    }

    private static Document doc(Block b) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(b);
        return new Document(blocks, PageSpec.LETTER, null, 1);
    }

    private static Table roundTrip(Table t, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(t).write(out, f);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()), f);
        for (Block b : back.blocks) {
            if (b instanceof Table) {
                return (Table) b;
            }
        }
        throw new AssertionError("no table in " + f);
    }

    private static void assertSameFormatting(Table want, Table got) {
        for (int r = 0; r < want.rows(); r++) {
            assertEquals(want.rowHeight(r), got.rowHeight(r), 0.01f, "row " + r);
            for (int c = 0; c < want.columns(); c++) {
                assertEquals(want.cellFormat(r, c), got.cellFormat(r, c), "cell " + r + "," + c);
            }
        }
        assertEquals(want.style(), got.style());
        assertEquals(want.look(), got.look());
        assertEquals(want.caption(), got.caption());
        assertEquals(want.description(), got.description());
    }

    @Test
    void formattingSurvivesDocx() throws IOException {
        assertSameFormatting(formatted(), roundTrip(formatted(), Document.Format.DOCX));
    }

    @Test
    void formattingSurvivesOdt() throws IOException {
        assertSameFormatting(formatted(), roundTrip(formatted(), Document.Format.ODT));
    }

    @Test
    void formattingSurvivesNative() throws IOException {
        Table t = formatted();
        assertEquals(t, roundTrip(t, Document.Format.NATIVE));
    }

    @Test
    void plainTablesWriteNothingExtra() throws IOException {
        Table t = Table.ofText("t1", new String[][] {{"a"}});
        Table back = roundTrip(t, Document.Format.DOCX);
        assertEquals(Table.LOOK_DEFAULT, back.look());
        assertEquals("", back.style());
        assertTrue(back.cellFormat(0, 0).isDefault());
    }

    @Test
    void formattingFollowsRowAndColumnEdits() {
        Table t = formatted();
        Table ins = t.insertRow(0);
        assertEquals(0xff0000, ins.cellFormat(1, 0).shading);
        assertEquals(40, ins.rowHeight(3), 0.01f);
        Table del = t.deleteColumn(0);
        assertEquals(1.5f, del.cellFormat(0, 0).borderWidth, 0.01f);
        Table shifted = t.deleteCellShiftLeft(1, 0);
        assertEquals("d", shifted.cellText(1, 0));
        assertEquals("", shifted.cellText(1, 1));
        assertEquals(9, shifted.cellFormat(1, 0).margin, 0.01f);
        Table[] parts = t.splitAt(2, "t2");
        assertEquals(2, parts[0].rows());
        assertEquals(1, parts[1].rows());
        assertEquals("t2", parts[1].id);
        assertEquals(40, parts[1].rowHeight(0), 0.01f);
        assertFalse(t.equals(t.withCellFormat(2, 1, Table.CellFormat.DEFAULT.withShading(1))));
    }

    @Test
    void layoutPaintsShadingBordersHeightAndAlignment() throws IOException {
        Document d = doc(formatted());
        DocumentLayout l = new DocumentLayout(d, DocumentLayoutTest.FIXED);
        boolean red = false;
        boolean green = false;
        boolean grid = false;
        float top = -1;
        float dTop = -1;
        float cTop = -1;
        for (LayoutItem i : l.getPage(0).getItems()) {
            red |= i.kind == LayoutItem.FILL && i.color == 0xff0000;
            green |= i.kind == LayoutItem.FILL && i.color == 0x00ff00 && i.width >= 1.4f;
            grid |= i.kind == LayoutItem.LINE && i.color == LayoutItem.GRIDLINE;
            if (i.kind == LayoutItem.TEXT && "a".equals(i.text)) {
                top = i.y;
            }
            if (i.kind == LayoutItem.TEXT && "d".equals(i.text)) {
                dTop = i.y;
            }
            if (i.kind == LayoutItem.TEXT && "c".equals(i.text)) {
                cTop = i.y;
            }
        }
        assertTrue(red, "shading");
        assertTrue(green, "border");
        assertTrue(grid, "borderless cell shows a gridline");
        assertTrue(dTop > top && cTop > top, "second row below the first");
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(d, pdf);
        assertTrue(pdf.size() > 100);
        Table tall = Table.ofText("t9", new String[][] {{"x"}}).withRowHeight(0, 200);
        DocumentLayout lt = new DocumentLayout(doc(tall), DocumentLayoutTest.FIXED);
        float bottom = 0;
        for (LayoutItem i : lt.getPage(0).getItems()) {
            if (i.kind == LayoutItem.LINE) {
                bottom = Math.max(bottom, i.y + i.height);
            }
        }
        assertTrue(bottom >= 200, "row height " + bottom);
    }

    @Test
    void styleFillsHeaderAndBands() {
        Table t = Table.ofText("t", new String[][] {{"h"}, {"a"}, {"b"}, {"c"}})
                .withStyle("GridTable4-Accent1").withLook(Table.LOOK_FIRST_ROW | Table.LOOK_NO_COLUMN_BANDS);
        assertEquals(0x8eaadb, t.styleFill(0, 0));
        assertEquals(0xd9e2f3, t.styleFill(1, 0));
        assertEquals(-1, t.styleFill(2, 0));
        assertEquals(-1, t.withLook(Table.LOOK_FIRST_ROW | Table.LOOK_NO_ROW_BANDS
                | Table.LOOK_NO_COLUMN_BANDS).styleFill(1, 0));
        assertEquals(-1, t.withStyle("").styleFill(0, 0));
    }

    @Test
    void formattingUndoes() {
        Table t = Table.ofText("t1", new String[][] {{"a"}});
        DocumentModel m = new DocumentModel(doc(t));
        m.setBlock(0, t.withCellFormat(0, 0, Table.CellFormat.DEFAULT.withShading(0x123456)));
        assertEquals(0x123456, ((Table) m.getBlock(0)).cellFormat(0, 0).shading);
        assertTrue(m.undo());
        assertTrue(((Table) m.getBlock(0)).cellFormat(0, 0).isDefault());
    }
}
