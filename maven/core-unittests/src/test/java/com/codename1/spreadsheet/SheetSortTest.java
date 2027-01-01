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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Sorting rows moves them whole, formulas following their row, as one undo step.
class SheetSortTest {
    private static Sheet sample() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.setCellValue(0, 0, "Item");
        s.setCellValue(0, 1, "Qty");
        s.setCellValue(0, 2, "Total");
        String[] items = {"pens", "Ink", "", "apples"};
        double[] qty = {4, 12, 1, 7};
        for (int i = 0; i < items.length; i++) {
            int r = i + 1;
            if (items[i].length() > 0) {
                s.setCellValue(r, 0, items[i]);
            }
            s.setCellValue(r, 1, Double.valueOf(qty[i]));
            s.setCellFormula(r, 2, "=B" + (r + 1) + "*2+$B$2");
        }
        s.setCellStyle(4, 0, CellStyle.DEFAULT.withBold(true));
        s.setCellFormat(4, 1, "0.00");
        return s;
    }

    @Test
    void sortsTextWithoutCaseEmptyLastAndFormulasFollowTheirRow() {
        Sheet s = sample();
        book(s).getHistory().clear();
        s.sortRows(1, 4, 0, true);
        assertEquals("Item", s.getCellValue(0, 0), "the rows above the range stay");
        assertEquals("apples", s.getCellValue(1, 0));
        assertEquals("Ink", s.getCellValue(2, 0));
        assertEquals("pens", s.getCellValue(3, 0));
        assertNull(s.getCellValue(4, 0), "the empty key goes last");
        assertEquals("=B3*2+$B$2", s.getCellFormula(2, 2), "the relative reference follows, the absolute stays");
        // the absolute reference still names B2, which now holds the apples' 7
        assertEquals(12 * 2 + 7, ((Number) s.getCellValue(2, 2)).doubleValue(), 1e-9);
        assertEquals("=B2*2+$B$2", s.getCellFormula(1, 2), "a row that moved from the fifth to the second");
        assertEquals(7 * 2 + 7, ((Number) s.getCellValue(1, 2)).doubleValue(), 1e-9);
        assertTrue(s.getCellStyle(1, 0).isBold(), "the style moves with its row");
        assertEquals("0.00", s.getCellFormat(1, 1), "and the format");
        assertFalse(s.getCellStyle(4, 0).isBold());
        assertEquals("General", s.getCellFormat(4, 1));
    }

    @Test
    void sortsNumbersDescendingWithEmptyStillLastAndUndoesInOneStep() {
        Sheet s = sample();
        s.setCellValue(3, 1, null);
        WorkbookHistory h = book(s).getHistory();
        s.sortRows(1, 4, 1, false);
        assertEquals(12.0, ((Number) s.getCellValue(1, 1)).doubleValue(), 1e-9);
        assertEquals(7.0, ((Number) s.getCellValue(2, 1)).doubleValue(), 1e-9);
        assertEquals(4.0, ((Number) s.getCellValue(3, 1)).doubleValue(), 1e-9);
        assertNull(s.getCellValue(4, 1), "empty last in a descending sort too");
        h.undo();
        assertEquals("pens", s.getCellValue(1, 0));
        assertEquals("Ink", s.getCellValue(2, 0));
        assertEquals("=B3*2+$B$2", s.getCellFormula(2, 2));
        assertTrue(s.getCellStyle(4, 0).isBold());
        h.redo();
        assertEquals("Ink", s.getCellValue(1, 0));
    }

    @Test
    void equalKeysKeepTheirOrderAndNumbersComeBeforeText() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        Object[] keys = {"b", Double.valueOf(3), "a", "B", Double.valueOf(1)};
        for (int i = 0; i < keys.length; i++) {
            s.setCellValue(i, 0, keys[i]);
            s.setCellValue(i, 1, Double.valueOf(i));
        }
        s.sortRows(0, 10, 0, true);
        Object[] want = {Double.valueOf(1), Double.valueOf(3), "a", "b", "B"};
        double[] from = {4, 1, 2, 0, 3};
        for (int i = 0; i < want.length; i++) {
            assertEquals(want[i], s.getCellValue(i, 0), "row " + i);
            assertEquals(Double.valueOf(from[i]), s.getCellValue(i, 1), "the row that came to " + i);
        }
    }

    private static Workbook book(Sheet s) {
        return s.getWorkbook();
    }
}
