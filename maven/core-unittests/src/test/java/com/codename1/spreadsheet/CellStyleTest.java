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
package com.codename1.spreadsheet;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Component;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.GridCellStyler;
import com.codename1.ui.table.GridColumn;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Cell styles: the value class, undo, the files and the grid.
class CellStyleTest extends UITestBase {
    private static final CellStyle[] EACH = {
        CellStyle.DEFAULT.withBold(true),
        CellStyle.DEFAULT.withItalic(true),
        CellStyle.DEFAULT.withUnderline(true),
        CellStyle.DEFAULT.withStrikethrough(true),
        CellStyle.DEFAULT.withTextColor(0xff0000),
        CellStyle.DEFAULT.withFillColor(0x00ff7f),
        CellStyle.DEFAULT.withAlignment(CellStyle.ALIGN_LEFT),
        CellStyle.DEFAULT.withAlignment(CellStyle.ALIGN_CENTER),
        CellStyle.DEFAULT.withAlignment(CellStyle.ALIGN_RIGHT),
        CellStyle.DEFAULT.withVerticalAlignment(CellStyle.VALIGN_TOP),
        CellStyle.DEFAULT.withVerticalAlignment(CellStyle.VALIGN_MIDDLE),
        CellStyle.DEFAULT.withWrap(true),
        CellStyle.DEFAULT.withBold(true).withItalic(true).withTextColor(0x123456).withFillColor(0xabcdef)
                .withAlignment(CellStyle.ALIGN_RIGHT).withVerticalAlignment(CellStyle.VALIGN_TOP).withWrap(true)
                .withUnderline(true).withStrikethrough(true)
    };

    @FormTest
    void valueClassComparesByContent() {
        CellStyle a = CellStyle.DEFAULT.withBold(true).withFillColor(0xff00);
        CellStyle b = CellStyle.DEFAULT.withFillColor(0xff00).withBold(true);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, a.withItalic(true));
        assertSame(a, a.withBold(true));
        assertTrue(CellStyle.DEFAULT.isDefault());
        assertTrue(a.withBold(false).withFillColor(CellStyle.NO_COLOR).isDefault());
        assertEquals(CellStyle.ALIGN_GENERAL, CellStyle.DEFAULT.withAlignment(99).getAlignment());
    }

    @FormTest
    void setCellStyleUndoesAndRedoes() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        WorkbookHistory h = book.getHistory();
        s.setCellValue("A1", "x");
        CellStyle bold = CellStyle.DEFAULT.withBold(true);
        s.setCellStyle(0, 0, bold);
        assertEquals(bold, s.getCellStyle(0, 0));
        CellStyle red = bold.withTextColor(0xff0000);
        s.setCellStyle(0, 0, red);
        h.undo();
        assertEquals(bold, s.getCellStyle(0, 0));
        h.undo();
        assertEquals(CellStyle.DEFAULT, s.getCellStyle(0, 0));
        assertEquals("x", s.getCellValue(0, 0));
        h.redo();
        h.redo();
        assertEquals(red, s.getCellStyle(0, 0));
        assertFalse(h.canRedo());
        s.setCellStyle(0, 0, null);
        assertEquals(CellStyle.DEFAULT, s.getCellStyle(0, 0));
        h.undo();
        assertEquals(red, s.getCellStyle(0, 0));
    }

    @FormTest
    void setCellStyleTellsTheListeners() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        final int[] heard = new int[3];
        book.addWorkbookListener(new WorkbookListener() {
            @Override
            public void cellEdited(Sheet sheet, int row, int column) {
                heard[0]++;
                heard[1] = row;
                heard[2] = column;
            }

            @Override
            public void structureChanged(Sheet sheet, boolean rows, int at, int delta) {
            }
        });
        s.setCellStyle(2, 3, CellStyle.DEFAULT.withItalic(true));
        assertEquals(1, heard[0]);
        assertEquals(2, heard[1]);
        assertEquals(3, heard[2]);
        s.setCellStyle(2, 3, CellStyle.DEFAULT.withItalic(true));
        assertEquals(1, heard[0], "an unchanged style is no edit");
    }

    @FormTest
    void theStyleTableKeepsOneOfEach() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        int before = book.styleCount();
        for (int r = 0; r < 20; r++) {
            s.setCellStyle(r, 0, CellStyle.DEFAULT.withBold(true).withFillColor(0xeeeeee));
            s.setCellStyle(r, 1, CellStyle.DEFAULT.withFillColor(0xeeeeee).withBold(true));
        }
        assertEquals(before + 1, book.styleCount());
        assertEquals(0, book.styleId(CellStyle.DEFAULT));
        assertEquals(0, book.styleId(null));
    }

    @FormTest
    void xlsxKeepsEachProperty() throws IOException {
        roundTripEach(Workbook.Format.XLSX);
    }

    @FormTest
    void odsKeepsEachProperty() throws IOException {
        roundTripEach(Workbook.Format.ODS);
    }

    @FormTest
    void stylesAndNumberFormatsCombine() throws IOException {
        for (Workbook.Format format : new Workbook.Format[] {Workbook.Format.XLSX, Workbook.Format.ODS}) {
            Workbook book = new Workbook();
            Sheet s = book.addSheet("S");
            s.setCellValue(0, 0, Double.valueOf(0.25));
            s.setCellFormat(0, 0, "0.0%");
            s.setCellStyle(0, 0, CellStyle.DEFAULT.withBold(true));
            s.setCellValue(1, 0, Double.valueOf(0.5));
            s.setCellFormat(1, 0, "0.0%");
            s.setCellValue(2, 0, Double.valueOf(3));
            s.setCellStyle(2, 0, CellStyle.DEFAULT.withBold(true));
            // a styled cell with nothing in it, a fill on an empty cell
            s.setCellStyle(3, 0, CellStyle.DEFAULT.withFillColor(0xffff00));
            Sheet t = copy(book, format).getSheet(0);
            assertEquals("25.0%", t.getCellText(0, 0), format.name());
            assertTrue(t.getCellStyle(0, 0).isBold(), format.name());
            assertEquals("50.0%", t.getCellText(1, 0), format.name());
            assertTrue(t.getCellStyle(1, 0).isDefault(), format.name());
            assertEquals("General", t.getCellFormat(2, 0), format.name());
            assertTrue(t.getCellStyle(2, 0).isBold(), format.name());
            assertEquals(0xffff00, t.getCellStyle(3, 0).getFillColor(), format.name());
        }
    }

    @FormTest
    void theHeaderRowIsWrittenBold() throws IOException {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.addRow("Name", "Price");
        s.addRow("Desk", Double.valueOf(3));
        s.setHeaderRow(true);
        Sheet t = copy(book, Workbook.Format.XLSX).getSheet(0);
        assertTrue(t.getCellStyle(0, 0).isBold());
        assertFalse(t.getCellStyle(1, 0).isBold());
    }

    @FormTest
    void theGridAsksTheSheetForEachCellsStyle() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.addRow("a", "b");
        s.addRow("c", "d");
        CellStyle look = CellStyle.DEFAULT.withBold(true).withUnderline(true).withTextColor(0x112233)
                .withFillColor(0x445566).withAlignment(CellStyle.ALIGN_CENTER)
                .withVerticalAlignment(CellStyle.VALIGN_TOP).withWrap(true);
        s.setCellStyle(1, 1, look);
        DataGrid grid = new DataGrid(s);
        GridColumn[] columns = s.createColumns();
        grid.setColumns(columns);
        GridCellStyler styler = columns[1].getStyler();
        assertNotNull(styler);
        int view = 1;
        assertEquals(GridCellStyler.BOLD | GridCellStyler.UNDERLINE | GridCellStyler.WRAP,
                styler.getTextStyle(grid, view, columns[1]));
        assertEquals(0x112233, styler.getTextColor(grid, view, columns[1]));
        assertEquals(0x445566, styler.getFillColor(grid, view, columns[1]));
        assertEquals(Component.CENTER, styler.getAlignment(grid, view, columns[1]));
        assertEquals(Component.TOP, styler.getVerticalAlignment(grid, view, columns[1]));
        int other = 0;
        assertEquals(0, styler.getTextStyle(grid, other, columns[1]));
        assertEquals(-1, styler.getFillColor(grid, other, columns[1]));
        assertEquals(-1, styler.getAlignment(grid, other, columns[1]));
    }

    // A negative under "0;[Red]-0" was drawn in the text colour of the sheet: the colour a
    // section of the number format names was dropped. It is painted now, by section, over the
    // font's colour as in the programs that write the code, and a filled cell keeps it too.
    @FormTest
    void theNumberFormatsColourPaintsTheValue() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.addRow("h", "h", "h", "h");
        s.addRow(Double.valueOf(-42), Double.valueOf(42), Double.valueOf(-7), "word");
        s.setCellFormat(1, 0, "0;[Red]-0");
        s.setCellFormat(1, 1, "[Blue]0;[Red]-0");
        s.setCellFormat(1, 2, "[color10]0;[COLOR4]-0");
        s.setCellFormat(1, 3, "0;-0;0;[Magenta]@");
        s.setCellStyle(1, 2, CellStyle.DEFAULT.withTextColor(0x112233).withFillColor(0xffffcc));
        DataGrid grid = new DataGrid(s);
        GridColumn[] columns = s.createColumns();
        grid.setColumns(columns);
        int view = 1;
        assertEquals(0xff0000, columns[0].getStyler().getTextColor(grid, view, columns[0]), "a red negative");
        assertEquals(0x0000ff, columns[1].getStyler().getTextColor(grid, view, columns[1]), "a blue positive");
        assertEquals(0x00ff00, columns[2].getStyler().getTextColor(grid, view, columns[2]),
                "Color4 is the palette's green, over the font's colour and on a fill");
        assertEquals(0xff00ff, columns[3].getStyler().getTextColor(grid, view, columns[3]), "the text section");
        s.setCellValue(1, 0, Double.valueOf(5));
        assertNotEquals(0xff0000, columns[0].getStyler().getTextColor(grid, view, columns[0]),
                "a positive under the same code is not red");
    }

    private static void roundTripEach(Workbook.Format format) throws IOException {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        for (int i = 0; i < EACH.length; i++) {
            s.setCellValue(i, 0, "v" + i);
            s.setCellStyle(i, 0, EACH[i]);
        }
        Sheet t = copy(book, format).getSheet(0);
        for (int i = 0; i < EACH.length; i++) {
            assertEquals("v" + i, t.getCellValue(i, 0), format + " value " + i);
            assertEquals(EACH[i], t.getCellStyle(i, 0), format + " " + EACH[i]);
        }
    }

    @FormTest
    void fontsSizesAndBordersSurviveBothFormats() throws IOException {
        CellStyle look = CellStyle.DEFAULT.withFontName("Georgia").withFontSize(18)
                .withBorders(CellStyle.BORDER_TOP | CellStyle.BORDER_LEFT);
        CellStyle boxed = CellStyle.DEFAULT.withBorders(CellStyle.BORDER_ALL);
        assertNotEquals(CellStyle.DEFAULT, look);
        assertEquals(CellStyle.DEFAULT, look.withFontName(null).withFontSize(0).withBorders(0));
        for (Workbook.Format format : new Workbook.Format[] {Workbook.Format.XLSX, Workbook.Format.ODS}) {
            Workbook book = new Workbook();
            Sheet s = book.addSheet("Looks");
            s.setCellValue(0, 0, "styled");
            s.setCellStyle(0, 0, look);
            s.setCellValue(1, 1, "boxed");
            s.setCellStyle(1, 1, boxed);
            s.setCellValue(2, 2, "plain");
            Sheet back = copy(book, format).getSheet(0);
            assertEquals(look, back.getCellStyle(0, 0), format.toString());
            assertEquals(boxed, back.getCellStyle(1, 1), format.toString());
            // a cell in the workbook's default font is a plain cell, not one in "Calibri 11"
            assertEquals(CellStyle.DEFAULT, back.getCellStyle(2, 2), format.toString());
        }
    }

    @FormTest
    void hiddenRowsAndColumnsSurviveFormatsInsertsAndUndo() throws IOException {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("Hide");
        s.setCellValue(0, 0, "a");
        s.setCellValue(4, 4, "z");
        book.getHistory();
        s.setRowHidden(2, true);
        s.setRowHidden(6, true);
        s.setColumnHidden(1, true);
        assertTrue(s.isRowHidden(2));
        for (Workbook.Format format : new Workbook.Format[] {Workbook.Format.XLSX, Workbook.Format.ODS}) {
            Sheet back = copy(book, format).getSheet(0);
            assertTrue(back.isRowHidden(2), format.toString());
            assertTrue(back.isRowHidden(6), "an empty hidden row past the data is kept, " + format);
            assertFalse(back.isRowHidden(3), format.toString());
            assertTrue(back.isColumnHidden(1), format.toString());
            assertFalse(back.isColumnHidden(0), format.toString());
            assertEquals("z", back.getCellValue(4, 4), format.toString());
        }
        s.insertRows(0, 1);
        assertTrue(s.isRowHidden(3), "a hidden row moves with an insert above it");
        assertFalse(s.isRowHidden(2));
        book.getHistory().undo();
        assertTrue(s.isRowHidden(2));
        book.getHistory().undo();
        assertFalse(s.isColumnHidden(1), "undo shows the column again");
        book.getHistory().redo();
        assertTrue(s.isColumnHidden(1));
        s.removeRows(2, 1);
        assertFalse(s.isRowHidden(2));
        book.getHistory().undo();
        assertTrue(s.isRowHidden(2), "undoing the removal of a hidden row hides it again");
        s.removeColumns(1, 1);
        book.getHistory().undo();
        assertTrue(s.isColumnHidden(1), "and of a hidden column");
    }

    private static Workbook copy(Workbook book, Workbook.Format format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, format);
        return Workbook.read(new ByteArrayInputStream(out.toByteArray()), format);
    }
}
