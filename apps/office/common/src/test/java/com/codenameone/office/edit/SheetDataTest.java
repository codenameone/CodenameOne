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
package com.codenameone.office.edit;

import com.codename1.spreadsheet.Sheet;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Sort, filter and duplicate removal, and the commands that read the selection while a
/// filter hides rows.
@CodenameOneTest
public class SheetDataTest {
    private final List<String> told = new ArrayList<String>();

    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    private static void tap(DataGrid grid, int viewRow, int column) {
        int[] b = new int[4];
        grid.getCellBounds(viewRow, column, b);
        int x = grid.getAbsoluteX() + b[0] + b[2] / 2;
        int y = grid.getAbsoluteY() + b[1] + b[3] / 2;
        grid.pointerPressed(x, y);
        grid.pointerReleased(x, y);
    }

    @Test
    public void sortKeepsAnUnfrozenHeaderRowOnTop() throws Exception {
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        Sheet sheet = ed.getWorkbook().getSheet(0);
        String[] data = {"Fruit", "pear", "fig", "apple"};
        for (int r = 0; r < data.length; r++) {
            sheet.setCellValue(r, 0, data[r]);
        }
        // a sheet made from a table model names its columns in row 0 without freezing it
        sheet.setHeaderRow(true);
        Form f = new Form("sheet", new BorderLayout());
        f.add(BorderLayout.CENTER, ed.getComponent());
        f.show();
        Display.getInstance().callSeriallyAndWait(() -> { });
        tap(ed.getGrid(), 1, 0);
        assertNull(set.run("data.sortAsc", null));
        assertEquals("Fruit", sheet.getCellValue(0, 0), "the header row is not sorted into the data");
        assertEquals("apple", sheet.getCellValue(1, 0));
        assertEquals("pear", sheet.getCellValue(3, 0));
    }

    @Test
    public void sortFilterAndDuplicates() throws Exception {
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return null;
            }

            @Override
            public int choice(String title, String[] labels) {
                return -1;
            }

            @Override
            public void told(String title, String text) {
                told.add(text);
            }
        });
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        Sheet sheet = ed.getWorkbook().getSheet(0);
        DataGrid grid = ed.getGrid();
        String[][] data = {{"Fruit", "Kind"}, {"pear", "b"}, {"fig", "a"}, {"apple", "b"}, {"fig", "a"}};
        for (int r = 0; r < data.length; r++) {
            for (int c = 0; c < 2; c++) {
                sheet.setCellValue(r, c, data[r][c]);
            }
        }
        sheet.setFrozenPanes(1, 0);
        Form f = new Form("sheet", new BorderLayout());
        f.add(BorderLayout.CENTER, ed.getComponent());
        f.show();
        Display.getInstance().callSeriallyAndWait(() -> { });

        tap(grid, 2, 0);
        assertNull(set.run("data.sortAsc", null));
        assertEquals("Fruit", sheet.getCellValue(0, 0), "the frozen row of names stays on top");
        assertEquals("apple", sheet.getCellValue(1, 0));
        assertEquals("fig", sheet.getCellValue(2, 0));
        assertEquals("pear", sheet.getCellValue(4, 0));
        assertNull(set.run("edit.undo", null));
        assertEquals("pear", sheet.getCellValue(1, 0), "one undo takes the whole sort back");
        assertNull(set.run("data.sortDesc", null));
        assertEquals("pear", sheet.getCellValue(1, 0));
        assertEquals("apple", sheet.getCellValue(4, 0));

        // pear b, fig a, fig a, apple b: filter on Kind "b" from the pear row
        tap(grid, 1, 1);
        assertFalse(set.get("data.clearFilter").isEnabled());
        int all = grid.getRowCount();
        assertNull(set.run("data.filter", null));
        assertEquals(all - 2, grid.getRowCount(), "both fig rows hidden, nothing else");
        tap(grid, 2, 0);
        assertEquals(4, SheetData.selectedRow(grid), "the third row of the grid is the fifth of the sheet");
        assertNull(set.run("cell.bold", null));
        assertTrue(sheet.getCellStyle(4, 0).isBold(), "formatting reaches the row the grid shows");
        assertFalse(sheet.getCellStyle(2, 0).isBold(), "and not the hidden row with the grid's number");
        assertNull(set.run("data.clearFilter", null));
        assertEquals(all, grid.getRowCount());

        assertNull(set.run("data.removeDuplicates", null));
        assertEquals(4, sheet.getUsedRowCount(), "the second fig row went");
        assertTrue(told.get(told.size() - 1).contains("1 duplicate"), told.toString());
        assertNull(set.run("data.removeDuplicates", null));
        assertEquals("No row repeats another.", told.get(told.size() - 1));

        // split text: a cell's pieces go to the columns to its right, numbers read as numbers
        sheet.setCellValue(6, 3, "Ada, 36, London");
        sheet.setCellValue(7, 3, "no separator");
        grid.selectCells(6, 3, 7, 3);
        assertNull(set.run("data.splitText", "comma"));
        assertEquals("Ada", sheet.getCellValue(6, 3));
        assertEquals(Double.valueOf(36), sheet.getCellValue(6, 4));
        assertEquals("London", sheet.getCellValue(6, 5));
        assertEquals("no separator", sheet.getCellValue(7, 3), "a cell without the separator is left");
        assertNotNull(set.run("data.splitText", "comma"), "nothing left to split says so");
        assertNull(set.run("edit.undo", null));
        assertEquals("Ada, 36, London", sheet.getCellValue(6, 3), "one undo restores the text");
        assertNull(sheet.getCellValue(6, 5));
    }

    @Test
    public void findAndSplitDialogs() throws Exception {
        final List<String> picks = new ArrayList<String>();
        final int[] script = {0};
        final List<Integer> answers = new ArrayList<Integer>();
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return "fig";
            }

            @Override
            public int choice(String title, String[] labels) {
                picks.add(title + "|" + String.join(",", labels));
                return script[0] < answers.size() ? answers.get(script[0]++) : -1;
            }

            @Override
            public void told(String title, String text) {
                told.add(text);
            }
        });
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        Sheet sheet = ed.getWorkbook().getSheet(0);
        ChartGrid grid = (ChartGrid) ed.getGrid();
        sheet.setCellValue(0, 0, "Fig");
        sheet.setCellValue(1, 1, "fig tree");
        sheet.setCellValue(2, 0, "fig");
        sheet.setCellValue(3, 0, "a;b;c");
        sheet.setCellValue(3, 1, "taken");
        Form f = new Form("sheet", new BorderLayout());
        f.add(BorderLayout.CENTER, ed.getComponent());
        f.show();
        Display.getInstance().callSeriallyAndWait(() -> { });

        // command line: case-insensitive part matches by default, then the options
        grid.setSelectedCell(0, 0);
        assertNull(set.run("edit.find", "fig"));
        assertEquals(1, grid.getSelectedRow(), "next after A1 is B2");
        assertEquals(1, grid.getSelectedColumn());
        assertEquals(6, grid.getFindMatches().length, "three matches highlighted");
        assertNull(set.run("edit.find", "prev:fig"));
        assertEquals(0, grid.getSelectedRow(), "previous wraps back to A1");
        assertNull(set.run("edit.find", "case:whole:fig"));
        assertEquals(2, grid.getSelectedRow(), "only A3 is exactly fig");
        assertEquals(2, grid.getFindMatches().length);
        assertEquals("Not found: FIG", set.run("edit.find", "case:FIG"));

        // the dialog: Next, Previous, then Match whole cell, then Done; the highlight goes
        grid.setSelectedCell(0, 0);
        answers.add(0);
        answers.add(1);
        answers.add(3);
        answers.add(4);
        set.run("edit.find", null);
        assertEquals(4, picks.size(), picks.toString());
        assertTrue(picks.get(0).contains("Ignore case"), "the last find matched case: " + picks.get(0));
        assertTrue(picks.get(3).contains("Match part of a cell"), "whole cell is on: " + picks.get(3));
        assertEquals(0, grid.getFindMatches().length, "Done clears the highlight");

        // split: the preview names what each separator would do, before anything changes
        grid.selectCells(3, 0, 3, 0);
        picks.clear();
        answers.clear();
        script[0] = 0;
        answers.add(1);
        set.run("data.splitText", null);
        assertTrue(picks.get(0).endsWith("Comma,Semicolon,Space,Tab,Other character"), picks.get(0));
        assertEquals("a", sheet.getCellValue(3, 0));
        assertEquals("b", sheet.getCellValue(3, 1));
        assertEquals("c", sheet.getCellValue(3, 2));
    }
}
