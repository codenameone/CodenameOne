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
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.GridCellStyler;
import com.codename1.ui.table.GridColumn;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Text rotation and conditional formats: the model, the files, undo and the look a cell is
/// painted in.
class ConditionalFormatTest extends UITestBase {
    private static final CellStyle RED = CellStyle.DEFAULT.withFillColor(0xffc7ce).withTextColor(0x9c0006);
    private static final CellStyle BOLD = CellStyle.DEFAULT.withBold(true);

    private static final Workbook.Format[] FORMATS = {Workbook.Format.XLSX, Workbook.Format.ODS};

    @FormTest
    void rotationIsKeptInBothFormats() throws IOException {
        int[] angles = {45, -45, 90, -90, 30, CellStyle.ROTATION_STACKED};
        assertEquals(0, CellStyle.DEFAULT.withRotation(120).getRotation());
        assertTrue(CellStyle.DEFAULT.withRotation(10).withRotation(0).isDefault());
        for (Workbook.Format format : FORMATS) {
            Workbook book = new Workbook();
            Sheet s = book.addSheet("Turned");
            for (int i = 0; i < angles.length; i++) {
                s.setCellValue(i, 0, "t" + i);
                s.setCellStyle(i, 0, CellStyle.DEFAULT.withRotation(angles[i]).withBold(i == 0));
            }
            Sheet back = copy(book, format).getSheet(0);
            for (int i = 0; i < angles.length; i++) {
                assertEquals(angles[i], back.getCellStyle(i, 0).getRotation(), format + " " + angles[i]);
            }
            assertTrue(back.getCellStyle(0, 0).isBold());
        }
    }

    private static Sheet numbers(Workbook book) {
        Sheet s = book.addSheet("Data");
        for (int i = 0; i < 10; i++) {
            s.setCellValue(i, 0, Double.valueOf(i + 1));
        }
        s.setCellValue(0, 1, "Apple pie");
        s.setCellValue(1, 1, "banana");
        return s;
    }

    @FormTest
    void rulesColourCellsWithoutChangingTheirStyles() {
        Workbook book = new Workbook();
        Sheet s = numbers(book);
        s.setCellStyle(0, 0, CellStyle.DEFAULT.withItalic(true));
        s.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.GREATER, 0, 0, 9, 0, 8, 0, RED));
        s.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.TOP, 0, 0, 9, 0, 3, 0, BOLD));
        s.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.LESS, 0, 0, 9, 0, 2, 0, BOLD));
        s.addConditionalFormat(ConditionalFormat.contains(0, 1, 9, 1, "APPLE", RED));
        assertEquals(RED.withBold(true), s.getEffectiveCellStyle(9, 0));
        assertEquals(BOLD, s.getEffectiveCellStyle(7, 0));
        assertEquals(CellStyle.DEFAULT, s.getEffectiveCellStyle(4, 0));
        assertEquals(CellStyle.DEFAULT.withItalic(true).withBold(true), s.getEffectiveCellStyle(0, 0));
        assertEquals(CellStyle.DEFAULT.withItalic(true), s.getCellStyle(0, 0));
        assertEquals(CellStyle.DEFAULT, s.getCellStyle(9, 0));
        assertEquals(RED, s.getEffectiveCellStyle(0, 1));
        assertEquals(CellStyle.DEFAULT, s.getEffectiveCellStyle(1, 1));

        Workbook other = new Workbook();
        Sheet t = numbers(other);
        t.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.BETWEEN, 0, 0, 9, 0, 3, 4, RED));
        t.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.EQUAL, 0, 0, 9, 0, 6, 0, BOLD));
        t.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.BOTTOM, 0, 0, 9, 0, 1, 0, BOLD));
        t.addConditionalFormat(ConditionalFormat.colorScale(0, 0, 9, 0, 0x000000, 0xff00ff));
        assertEquals(0xffc7ce, t.getEffectiveCellStyle(2, 0).getFillColor());
        assertEquals(0xffc7ce, t.getEffectiveCellStyle(3, 0).getFillColor());
        assertTrue(t.getEffectiveCellStyle(5, 0).isBold());
        assertTrue(t.getEffectiveCellStyle(0, 0).isBold());
        assertEquals(0x000000, t.getEffectiveCellStyle(0, 0).getFillColor());
        assertEquals(0xff00ff, t.getEffectiveCellStyle(9, 0).getFillColor());
        assertEquals(0x710071, t.getEffectiveCellStyle(4, 0).getFillColor());
    }

    @FormTest
    void rulesAreUndoneAndFollowInsertedRows() {
        Workbook book = new Workbook();
        Sheet s = numbers(book);
        WorkbookHistory h = book.getHistory();
        ConditionalFormat rule = ConditionalFormat.compare(ConditionalFormat.GREATER, 2, 0, 5, 0, 1, 0, RED);
        s.addConditionalFormat(rule);
        assertEquals(1, s.getConditionalFormats().size());
        h.undo();
        assertTrue(s.getConditionalFormats().isEmpty());
        assertEquals(CellStyle.DEFAULT, s.getEffectiveCellStyle(3, 0));
        h.redo();
        assertEquals(rule, s.getConditionalFormats().get(0));

        s.insertRows(0, 2);
        assertEquals(rule.withRange(4, 0, 7, 0), s.getConditionalFormats().get(0));
        s.insertRows(5, 1);
        assertEquals(rule.withRange(4, 0, 8, 0), s.getConditionalFormats().get(0));
        h.undo();
        assertEquals(rule.withRange(4, 0, 7, 0), s.getConditionalFormats().get(0));
        h.undo();
        assertEquals(rule, s.getConditionalFormats().get(0));
        s.insertColumns(0, 1);
        assertEquals(rule.withRange(2, 1, 5, 1), s.getConditionalFormats().get(0));
        h.undo();
        s.removeRows(2, 4);
        assertTrue(s.getConditionalFormats().isEmpty());
        h.undo();
        assertEquals(rule, s.getConditionalFormats().get(0));
        s.removeRows(0, 3);
        assertEquals(rule.withRange(0, 0, 2, 0), s.getConditionalFormats().get(0));
    }

    @FormTest
    void rulesSurviveBothFormats() throws IOException {
        for (Workbook.Format format : FORMATS) {
            Workbook book = new Workbook();
            Sheet s = numbers(book);
            ConditionalFormat[] rules = {
                ConditionalFormat.compare(ConditionalFormat.GREATER, 0, 0, 9, 0, 7.5, 0, RED),
                ConditionalFormat.compare(ConditionalFormat.LESS, 0, 0, 9, 0, 2, 0, BOLD),
                ConditionalFormat.compare(ConditionalFormat.BETWEEN, 1, 0, 4, 0, 2, 3, RED.withItalic(true)),
                ConditionalFormat.compare(ConditionalFormat.EQUAL, 0, 0, 9, 0, 5, 0, BOLD),
                ConditionalFormat.contains(0, 1, 9, 2, "pie \"x\"", RED),
                ConditionalFormat.compare(ConditionalFormat.TOP, 0, 0, 9, 0, 3, 0, BOLD),
                ConditionalFormat.compare(ConditionalFormat.BOTTOM, 0, 0, 9, 0, 2, 0, RED),
                ConditionalFormat.colorScale(0, 0, 9, 0, 0xf8696b, 0x63be7b)
            };
            for (ConditionalFormat r : rules) {
                s.addConditionalFormat(r);
            }
            List<ConditionalFormat> back = copy(book, format).getSheet(0).getConditionalFormats();
            assertEquals(rules.length, back.size(), format.toString());
            for (int i = 0; i < rules.length; i++) {
                assertEquals(rules[i], back.get(i), format + " rule " + i);
            }
        }
    }

    @FormTest
    void theGridPaintsTheEffectiveStyle() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.addRow("a", Double.valueOf(1));
        s.addRow("b", Double.valueOf(9));
        s.addRow("c", "turned");
        s.addRow("d", "stacked");
        s.setCellStyle(2, 1, CellStyle.DEFAULT.withRotation(45));
        s.setCellStyle(3, 1, CellStyle.DEFAULT.withRotation(CellStyle.ROTATION_STACKED).withBold(true));
        s.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.GREATER, 0, 1, 1, 1, 5, 0, RED.withBold(true)));
        DataGrid grid = new DataGrid(s);
        GridColumn[] columns = s.createColumns();
        grid.setColumns(columns);
        GridCellStyler styler = columns[1].getStyler();
        assertEquals(0xffc7ce, styler.getFillColor(grid, 1, columns[1]));
        assertEquals(0x9c0006, styler.getTextColor(grid, 1, columns[1]));
        assertEquals(GridCellStyler.BOLD, styler.getTextStyle(grid, 1, columns[1]));
        assertEquals(-1, styler.getFillColor(grid, 0, columns[1]));
        assertEquals(CellStyle.DEFAULT, s.getCellStyle(1, 1));
        // the turned and stacked cells paint without failing, on a surface that turns and one
        // the grid lays out in a form
        Form f = new Form("S", new BorderLayout());
        f.add(BorderLayout.CENTER, grid);
        f.setSize(new com.codename1.ui.geom.Dimension(400, 300));
        f.layoutContainer();
        f.revalidate();
        Image img = Image.createImage(400, 300);
        grid.paintComponent(img.getGraphics(), true);
        assertTrue(grid.getWidth() > 0);
    }

    private static Workbook copy(Workbook book, Workbook.Format format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.write(out, format);
        return Workbook.read(new ByteArrayInputStream(out.toByteArray()), format);
    }
}
