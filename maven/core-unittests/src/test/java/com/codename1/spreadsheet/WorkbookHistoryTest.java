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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Every kind of sheet change undoes and redoes exactly.
class WorkbookHistoryTest {
    @Test
    void cellValueFormulaAndFormatUndoAndRedo() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        WorkbookHistory h = book.getHistory();
        s.setCellValue("A1", Double.valueOf(2));
        s.setCellFormula("B1", "=A1*3");
        s.setCellFormat(0, 1, "0.00");
        assertEquals("6.00", s.getCellText(0, 1));
        h.undo();
        assertEquals("General", s.getCellFormat(0, 1));
        h.undo();
        assertNull(s.getCellFormula(0, 1));
        assertNull(s.getCellValue(0, 1));
        h.undo();
        assertNull(s.getCellValue(0, 0));
        assertFalse(h.canUndo());
        h.redo();
        h.redo();
        h.redo();
        assertEquals("6.00", s.getCellText(0, 1));
        assertFalse(h.canRedo());
    }

    @Test
    void typedInputThroughTheTableModelIsOneStep() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.setValueAt(0, 0, "42");
        s.setValueAt(1, 0, "=A1+1");
        WorkbookHistory h = book.getHistory();
        s.setValueAt(0, 0, "7");
        assertEquals(Double.valueOf(8), s.getCellValue(1, 0));
        h.undo();
        assertEquals(Double.valueOf(42), s.getCellValue(0, 0));
        assertEquals(Double.valueOf(43), s.getCellValue(1, 0));
    }

    @Test
    void removingRowsUndoesIncludingRefErrorsElsewhere() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        Sheet t = book.addSheet("T");
        s.setCellValue("A1", Double.valueOf(1));
        s.setCellValue("A2", Double.valueOf(2));
        s.setCellValue("A3", Double.valueOf(3));
        s.setCellFormula("B3", "=A2*10");
        t.setCellFormula("A1", "=S!A2+S!A3");
        WorkbookHistory h = book.getHistory();
        s.removeRows(1, 1);
        assertEquals(Double.valueOf(3), s.getCellValue(1, 0));
        assertTrue(t.getCellFormula(0, 0).contains("#REF!"), t.getCellFormula(0, 0));
        h.undo();
        assertEquals(Double.valueOf(2), s.getCellValue(1, 0));
        assertEquals("=A2*10", s.getCellFormula(2, 1));
        assertEquals("=S!A2+S!A3", t.getCellFormula(0, 0));
        assertEquals(Double.valueOf(5), t.getCellValue(0, 0));
        h.redo();
        assertEquals(Double.valueOf(3), s.getCellValue(1, 0));
        h.undo();
        assertEquals(Double.valueOf(20), s.getCellValue(2, 1));
    }

    @Test
    void insertedColumnsAndGroupsUndoAsOneStep() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.setCellValue("A1", "a");
        s.setCellValue("B1", "b");
        WorkbookHistory h = book.getHistory();
        h.beginGroup();
        s.insertColumns(1, 2);
        s.setCellValue("B1", "new");
        h.endGroup();
        assertEquals("b", s.getCellValue("D1"));
        h.undo();
        assertEquals("b", s.getCellValue("B1"));
        assertNull(s.getCellValue("D1"));
        assertFalse(h.canUndo());
    }

    /// setValueAt calls setCellValue inside it. That nesting once left the history's call
    /// count above zero, so nothing after the first such call was ever recorded.
    @Test
    void editsAfterANestedCallAreStillRecorded() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        WorkbookHistory h = book.getHistory();
        s.setValueAt(1, 0, "keep");
        s.insertRows(1, 1);
        s.insertColumns(0, 1);
        assertEquals("keep", s.getValueAt(2, 1));
        h.undo();
        assertEquals("keep", s.getValueAt(2, 0), "the column insert is undone");
        h.undo();
        assertEquals("keep", s.getValueAt(1, 0), "the row insert is undone");
        h.undo();
        assertNull(s.getValueAt(1, 0), "the value is undone");
        assertFalse(h.canUndo());
    }

    @Test
    void columnWidthsUndoRedoAndAreTold() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        WorkbookHistory h = book.getHistory();
        final int[] told = new int[2];
        book.addLayoutListener(new SheetLayoutListener() {
            @Override
            public void columnWidthChanged(Sheet sheet, int column) {
                told[0]++;
                told[1] = column;
            }

            @Override
            public void mergesChanged(Sheet sheet) {
            }

            @Override

            public void visibilityChanged(Sheet sheet) {

            }


            @Override
            public void sheetsChanged(Workbook workbook) {
            }
        });
        s.setColumnWidth(2, 20);
        assertEquals(1, told[0]);
        assertEquals(2, told[1]);
        s.setColumnWidth(2, 20);
        assertEquals(1, told[0], "the same width again is no change");
        h.undo();
        assertEquals(0, s.getColumnWidth(2), 0);
        assertEquals(2, told[0], "undo is told too");
        h.redo();
        assertEquals(20, s.getColumnWidth(2), 0);
        assertFalse(h.canRedo());
    }

    @Test
    void aRemovedColumnGetsItsWidthBackOnUndo() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.setCellValue("B1", "x");
        s.setColumnWidth(1, 30);
        s.setColumnWidth(3, 12);
        WorkbookHistory h = book.getHistory();
        s.removeColumns(1, 1);
        assertEquals(12, s.getColumnWidth(2), 0, "the columns after it move left");
        assertEquals(0, s.getColumnWidth(1), 0);
        h.undo();
        assertEquals(30, s.getColumnWidth(1), 0);
        assertEquals(12, s.getColumnWidth(3), 0);
        assertEquals("x", s.getCellValue(0, 1));
        h.redo();
        assertEquals(12, s.getColumnWidth(2), 0);
    }

    @Test
    void mergesUndoRedoAndAreTold() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        WorkbookHistory h = book.getHistory();
        final int[] told = new int[1];
        book.addLayoutListener(new SheetLayoutListener() {
            @Override
            public void columnWidthChanged(Sheet sheet, int column) {
            }

            @Override
            public void mergesChanged(Sheet sheet) {
                told[0]++;
            }

            @Override

            public void visibilityChanged(Sheet sheet) {

            }


            @Override
            public void sheetsChanged(Workbook workbook) {
            }
        });
        s.addMergedRegion(0, 0, 1, 2);
        assertEquals(1, s.getMergedRegionCount());
        assertEquals(0, s.findMergedRegion(1, 2));
        assertEquals(-1, s.findMergedRegion(2, 0));
        assertEquals(1, told[0]);
        h.undo();
        assertEquals(0, s.getMergedRegionCount());
        assertEquals(2, told[0], "undo is told too");
        h.redo();
        assertEquals(1, s.getMergedRegionCount());
        s.removeMergedRegion(0);
        assertEquals(0, s.getMergedRegionCount());
        h.undo();
        assertArrayEquals(new int[] {0, 0, 1, 2}, s.getMergedRegion(0));
    }

    @Test
    void aMergeARemovalDroppedComesBackOnUndo() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.addMergedRegion(2, 0, 2, 3);
        WorkbookHistory h = book.getHistory();
        s.removeRows(2, 1);
        assertEquals(0, s.getMergedRegionCount());
        h.undo();
        assertEquals(1, s.getMergedRegionCount());
        assertArrayEquals(new int[] {2, 0, 2, 3}, s.getMergedRegion(0));
    }

    @Test
    void renamingASheetRewritesTheFormulasThatNameIt() {
        Workbook w = new Workbook();
        Sheet a = w.addSheet("Data");
        Sheet b = w.addSheet("Report");
        a.setCellValue("A1", Double.valueOf(4));
        b.setCellFormula("A1", "=Data!A1*2");
        w.setDefinedName("Base", "=Data!$A$1");
        b.setCellFormula("A2", "=Base+1");
        final int[] told = new int[1];
        w.addLayoutListener(new SheetLayoutListener() {
            @Override
            public void columnWidthChanged(Sheet sheet, int column) {
            }

            @Override
            public void mergesChanged(Sheet sheet) {
            }

            @Override

            public void visibilityChanged(Sheet sheet) {

            }


            @Override
            public void sheetsChanged(Workbook workbook) {
                told[0]++;
            }
        });
        w.renameSheet(0, "Input");
        assertEquals("Input", a.getName());
        assertEquals("=Input!A1*2", b.getCellFormula(0, 0));
        assertEquals(8.0, ((Number) b.getValueAt(0, 0)).doubleValue(), 0);
        a.setCellValue("A1", Double.valueOf(5));
        assertEquals(10.0, ((Number) b.getValueAt(0, 0)).doubleValue(), 0);
        assertEquals(6.0, ((Number) b.getValueAt(1, 0)).doubleValue(), 0);
        assertEquals(1, told[0]);
        assertThrows(IllegalArgumentException.class, () -> w.renameSheet(1, "input"));
        assertThrows(IllegalArgumentException.class, () -> w.renameSheet(1, "a/b"));
        w.moveSheet(1, 0);
        assertSame(b, w.getSheet(0));
        assertEquals(2, told[0]);

        // both are undone and redone like any edit
        WorkbookHistory h = w.getHistory();
        w.renameSheet(1, "Source");
        assertEquals("=Source!A1*2", b.getCellFormula(0, 0));
        h.undo();
        assertEquals("Input", a.getName());
        assertEquals("=Input!A1*2", b.getCellFormula(0, 0));
        w.moveSheet(0, 1);
        h.undo();
        assertSame(b, w.getSheet(0));
        h.redo();
        assertSame(a, w.getSheet(0));
    }
}
