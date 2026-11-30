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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A sheet's tab color, protection and row heights: kept in both file formats, moved with
/// the rows, and taken back by undo.
class SheetPropertiesTest {
    private static Workbook trip(Workbook book, Workbook.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, f);
        return Workbook.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    private static Workbook sample() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("A");
        s.setCellValue(0, 0, "x");
        s.setTabColor(0x2e7d32);
        s.setProtected(true);
        s.setRowHeight(3, 30);
        book.addSheet("B").setCellValue(0, 0, "y");
        return book;
    }

    @Test
    void xlsxKeepsThem() throws IOException {
        check(trip(sample(), Workbook.Format.XLSX));
    }

    @Test
    void odsKeepsThem() throws IOException {
        check(trip(sample(), Workbook.Format.ODS));
    }

    private static void check(Workbook back) {
        Sheet a = back.getSheet(0);
        assertEquals(0x2e7d32, a.getTabColor());
        assertTrue(a.isProtected());
        assertEquals(30, a.getRowHeight(3), 0.05);
        assertEquals(0, a.getRowHeight(2), 0);
        Sheet b = back.getSheet(1);
        assertEquals(-1, b.getTabColor());
        assertFalse(b.isProtected());
    }

    @Test
    void protectionKeepsCellsFromAGrid() {
        Sheet s = sample().getSheet(0);
        assertFalse(s.isCellEditable(0, 0));
        s.setProtected(false);
        assertTrue(s.isCellEditable(0, 0));
    }

    @Test
    void heightsMoveWithRowsAndUndo() {
        Workbook book = sample();
        Sheet s = book.getSheet(0);
        WorkbookHistory h = book.getHistory();
        h.clear();
        s.insertRows(0, 2);
        assertEquals(30, s.getRowHeight(5), 0);
        s.removeRows(4, 3);
        assertEquals(0, s.getRowHeight(5), 0);
        h.undo();
        assertEquals(30, s.getRowHeight(5), 0);
        h.undo();
        assertEquals(30, s.getRowHeight(3), 0);
        s.setTabColor(-1);
        s.setProtected(false);
        s.setRowHeight(3, 0);
        h.undo();
        assertEquals(30, s.getRowHeight(3), 0);
        h.undo();
        assertTrue(s.isProtected());
        h.undo();
        assertEquals(0x2e7d32, s.getTabColor());
        assertThrows(IllegalArgumentException.class, () -> s.setRowHeight(0, 500));
    }
}
