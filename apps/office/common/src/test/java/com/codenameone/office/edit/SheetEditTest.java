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
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The range editing commands: clear, fill, go to, decimals, widths and names.
@CodenameOneTest
public class SheetEditTest {
    /// Shows the editor on a form of its own and returns once that form is the current one,
    /// which it is only once its components, the formula bar among them, are initialized. One empty EDT turn was not enough: the form
    /// before (another test's) still transitioning out delays this form's initialization,
    /// and `FormulaBar.initComponent` then reloads the bar from the selection after the
    /// test had typed into it -- an empty bar instead of "=SUM(", depending on which test
    /// ran before.
    private static void show(PartEditors.SheetEditor ed) throws Exception {
        Form f = new Form("sheet", new BorderLayout());
        f.setTransitionInAnimator(com.codename1.ui.animations.CommonTransitions.createEmpty());
        f.setTransitionOutAnimator(com.codename1.ui.animations.CommonTransitions.createEmpty());
        f.add(BorderLayout.CENTER, ed.getComponent());
        Display.getInstance().callSeriallyAndWait(f::show);
        long end = System.currentTimeMillis() + 10000;
        final boolean[] ready = new boolean[1];
        while (!ready[0]) {
            // a form becomes current only after its components were initialized
            Display.getInstance().callSeriallyAndWait(() -> ready[0] = Display.getInstance().getCurrent() == f
                    && ed.getComponent().getComponentForm() == f);
            if (!ready[0]) {
                if (System.currentTimeMillis() >= end) {
                    final String[] cur = new String[1];
                    Display.getInstance().callSeriallyAndWait(() -> {
                        Form c = Display.getInstance().getCurrent();
                        StringBuilder text = new StringBuilder();
                        if (c != null) {
                            texts(c.getContentPane(), text);
                        }
                        cur[0] = c == null ? "none" : c.getClass().getName() + " '" + c.getTitle() + "': " + text;
                    });
                    assertTrue(false, "the sheet's form never became current; current is " + cur[0]);
                }
                Thread.sleep(20);
            }
        }
    }

    private static void texts(com.codename1.ui.Container c, StringBuilder out) {
        for (com.codename1.ui.Component k : c) {
            if (k instanceof com.codename1.ui.Label) {
                out.append(((com.codename1.ui.Label) k).getText()).append(" | ");
            } else if (k instanceof com.codename1.ui.TextArea) {
                out.append(((com.codename1.ui.TextArea) k).getText()).append(" | ");
            } else if (k instanceof com.codename1.components.SpanLabel) {
                out.append(((com.codename1.components.SpanLabel) k).getText()).append(" | ");
            }
            if (k instanceof com.codename1.ui.Container) {
                texts((com.codename1.ui.Container) k, out);
            }
        }
    }

    @Test
    public void rangeCommandsEditTheSelectedCells() throws Throwable {
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        Sheet sheet = ed.getWorkbook().getSheet(0);
        DataGrid grid = ed.getGrid();
        show(ed);
        DocCommandsTest.onEdt(() -> {

            sheet.setCellValue(1, 0, 2.0);
            sheet.setCellFormula(1, 1, "A2*10");
            assertNull(set.run("edit.goTo", "b2"));
            assertEquals(1, SheetData.selection(grid)[0]);
            assertEquals(1, SheetData.selection(grid)[1]);
            assertNotNull(set.run("edit.goTo", "nowhere"), "an address that is not one says so");

            grid.selectCells(SheetData.viewRow(grid, 1), 0, SheetData.viewRow(grid, 3), 1);
            assertNull(set.run("edit.fillDown", null));
            assertEquals("=A4*10", sheet.getCellFormula(3, 1), "relative references follow the fill");
            assertEquals(2.0, ((Number) sheet.getCellValue(3, 0)).doubleValue(), 0);
            assertNull(set.run("edit.undo", null));
            assertNull(sheet.getCellFormula(3, 1), "a fill undoes as one step");

            assertNull(set.run("cell.decimalMore", null));
            assertEquals("0.0", sheet.getCellFormat(1, 0));
            assertNull(set.run("cell.decimalMore", null));
            assertEquals("0.00", sheet.getCellFormat(3, 1));
            assertNull(set.run("cell.decimalLess", null));
            assertEquals("0.0", sheet.getCellFormat(2, 0));
            assertNull(set.run("edit.clearFormat", null));
            assertEquals("General", sheet.getCellFormat(1, 0));

            assertNull(set.run("column.width", "20"));
            assertEquals(20, sheet.getColumnWidth(0), 0);
            assertEquals(20, sheet.getColumnWidth(1), 0);
            assertNotNull(set.run("column.width", "0"));

            assertNull(set.run("data.namedRanges", "Inputs"));
            assertNotNull(set.run("data.namedRanges", "B7"), "a name that reads as a cell is refused");

            assertNull(set.run("edit.clear", null));
            assertNull(sheet.getCellValue(1, 0));
            assertNull(sheet.getCellFormula(1, 1));
        });
    }

    // A new spreadsheet opened with no cell selected, and what was typed went nowhere until a
    // click. It opens on A1, as every spreadsheet does.
    @Test
    public void aNewSheetOpensWithA1Selected() throws Exception {
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        assertEquals(0, SheetData.selectedRow(ed.getGrid()), "row 1 is selected");
        assertEquals(0, ed.getGrid().getSelectedColumn(), "in column A");
    }

    @Test
    public void decimalsKeepWhatFollowsTheDigits() {
        assertEquals("0.0", SheetEdit.decimals("General", 1));
        assertEquals("0.000%", SheetEdit.decimals("0.00%", 1));
        assertEquals("0%", SheetEdit.decimals("0.0%", -1));
        assertEquals("$#,##0.0", SheetEdit.decimals("$#,##0.00", -1));
        assertEquals("#,##0.0", SheetEdit.decimals("#,##0", 1));
        assertTrue(SheetEdit.validName("Totals_2"));
        assertFalse(SheetEdit.validName("2x"));
    }

    @Test
    public void copyPasteMovesFormulasAndCutEmptiesItsCells() throws Throwable {
        SheetClipboard.useSystem = false;
        try {
            PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
            ToolStrips s = new ToolStrips(ed);
            s.build(ed::undo, ed::redo, k -> { });
            CommandSet set = s.getCommands();
            Sheet sheet = ed.getWorkbook().getSheet(0);
            DataGrid grid = ed.getGrid();
            show(ed);
            DocCommandsTest.onEdt(() -> {
                sheet.setCellValue(1, 0, 3.0);
                sheet.setCellFormula(1, 1, "A2*2");
                grid.selectCells(SheetData.viewRow(grid, 1), 0, SheetData.viewRow(grid, 1), 1);
                assertNull(set.run("edit.copy", null));
                grid.setSelectedCell(SheetData.viewRow(grid, 4), 0);
                assertNull(set.run("edit.paste", null));
                assertEquals("=A5*2", sheet.getCellFormula(4, 1));
                assertNull(set.run("edit.undo", null));
                assertNull(sheet.getCellFormula(4, 1), "a paste undoes as one step");

                grid.selectCells(SheetData.viewRow(grid, 1), 0, SheetData.viewRow(grid, 1), 0);
                assertNull(set.run("edit.cut", null));
                grid.setSelectedCell(SheetData.viewRow(grid, 6), 2);
                assertNull(set.run("edit.paste", null));
                assertEquals(3.0, ((Number) sheet.getCellValue(6, 2)).doubleValue(), 0);
                assertNull(sheet.getCellValue(1, 0), "a cut empties its cells on paste");
                sheet.setCellFormula(2, 3, "C7*2");
                grid.selectCells(SheetData.viewRow(grid, 2), 3, SheetData.viewRow(grid, 2), 3);
                assertNull(set.run("edit.cut", null));
                grid.setSelectedCell(SheetData.viewRow(grid, 4), 3);
                assertNull(set.run("edit.paste", null));
                assertEquals("=C7*2", sheet.getCellFormula(4, 3), "a cut cell keeps its references");

                sheet.setCellValue(8, 1, "Quarterly total");
                assertNull(set.run("edit.find", "QUARTERLY"));
                assertEquals(8, SheetData.selection(grid)[0]);
                assertEquals(1, SheetData.selection(grid)[1]);
                assertNotNull(set.run("edit.find", "absent"));
                assertNull(set.run("edit.replace", "total=>sum"));
                assertEquals("Quarterly sum", sheet.getCellValue(8, 1));
                assertNull(set.run("edit.selectAll", null));
                assertEquals(0, SheetData.selection(grid)[0]);
            });
        } finally {
            SheetClipboard.useSystem = true;
        }
    }

    @Test
    public void findAndReplaceIgnoreCase() {
        assertEquals("Net revenue", SheetClipboard.replaced("Net SALES", "sales", "revenue"));
    }

    @Test
    public void commandsActOnTheSheetATabShows() throws Throwable {
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        Sheet first = ed.getWorkbook().getSheet(0);
        Sheet second = ed.getWorkbook().addSheet("Second");
        show(ed);
        DocCommandsTest.onEdt(() -> {
            ed.showSheet(1);
            assertEquals(1, ed.getSheetIndex());
            assertNull(set.run("edit.goTo", "B3"));
            assertNull(set.run("cell.bold", null));
            assertTrue(second.getCellStyle(2, 1).isBold(), "the shown sheet is formatted");
            assertFalse(first.getCellStyle(2, 1).isBold(), "the other sheet is left alone");
            ed.showSheet(0);
            assertEquals(0, ed.getSheetIndex());
        });
    }

    @Test
    public void sheetCommandsAddRenameDuplicateMoveAndDelete() throws Throwable {
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        show(ed);
        DocCommandsTest.onEdt(() -> {
            com.codename1.spreadsheet.Workbook w = ed.getWorkbook();
            w.getSheet(0).setCellValue(0, 0, Double.valueOf(3));
            w.getSheet(0).setCellFormula(0, 1, "=A1*2");
            // the function is started in an empty cell, so clearing the bar leaves A1's 3 alone
            ed.getGrid().setSelectedCell(4, 4);
            // one EDT task, as a command runs: nothing the EDT does can reload the bar in between
            assertNotNull(set.run("cell.insertFunction", "NOSUCHFN"));
            assertNull(set.run("cell.insertFunction", "sum"));
            assertEquals("=SUM(", ed.getFormulaBar().getText(), "the function is started in the bar");
            ed.getFormulaBar().setText("");
            assertNull(set.run("sheet.new", null));
            assertEquals(2, w.getSheetCount());
            assertEquals(1, ed.getSheetIndex(), "the new sheet is shown");
            assertEquals("Sheet2", w.getSheet(1).getName());
            assertNotNull(set.run("sheet.rename", "a/b"), "a name a formula cannot use is refused");
            assertNull(set.run("sheet.rename", "Notes"));
            assertEquals("Notes", w.getSheet(1).getName());
            ed.showSheet(0);
            assertNull(set.run("sheet.duplicate", null));
            assertEquals(3, w.getSheetCount());
            Sheet copy = w.getSheet(1);
            assertEquals("Sheet1 (2)", copy.getName());
            assertEquals("=A1*2", copy.getCellFormula(0, 1));
            assertEquals(6.0, ((Number) copy.getValueAt(0, 1)).doubleValue(), 0);
            assertNull(set.run("sheet.move", null));
            assertEquals("Sheet1 (2)", w.getSheet(2).getName());
            assertEquals(2, ed.getSheetIndex(), "the moved sheet stays shown");
            assertNull(set.run("sheet.moveLeft", null));
            assertEquals(1, ed.getSheetIndex());
            ed.getWorkbook().getHistory().undo();
            assertEquals("Sheet1 (2)", w.getSheet(2).getName(), "a move is undone");
            Ask.setAnswers(new Ask.Answers() {
                @Override
                public String value(String title) {
                    return null;
                }

                @Override
                public int choice(String title, String[] labels) {
                    return 0;
                }

                @Override
                public void told(String title, String text) {
                }
            });
            try {
                ed.showSheet(2);
                assertNull(set.run("sheet.delete", null));
            } finally {
                Ask.setAnswers(null);
            }
            assertEquals(2, w.getSheetCount());
            assertEquals(1, ed.getSheetIndex(), "the neighbour is shown");
        });
    }

    @Test
    public void goalSeekFindsTheInputAndUndoesAsOneStep() throws Throwable {
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        Sheet sheet = ed.getWorkbook().getSheet(0);
        Form f = new Form("sheet", new BorderLayout());
        f.add(BorderLayout.CENTER, ed.getComponent());
        f.show();
        // The edits and the seek run on the EDT, as a command does. The form is showing, so
        // the EDT paints the grid and reads its cells: a seek on the test thread raced that
        // read, which found B3 mid-calculation, took it for a circular reference and made
        // the seek miss -- only in the full run, where the EDT was busy at that moment.
        DocCommandsTest.onEdt(() -> {
            sheet.setCellValue(0, 0, 5.0);
            sheet.setCellFormula(2, 1, "A1*3+4");
            ed.getGrid().setSelectedCell(SheetData.viewRow(ed.getGrid(), 2), 1);
            assertNull(set.run("data.goalSeek", "B3, 40, A1"));
            assertEquals(12.0, ((Number) sheet.getCellValue(0, 0)).doubleValue(), 1e-6);
            assertEquals(40.0, ((Number) sheet.getCellValue(2, 1)).doubleValue(), 1e-6);
            assertNotNull(set.run("data.goalSeek", "A1, 40, B3"), "the cell to set must hold the formula");
            assertNull(set.run("edit.undo", null));
            assertEquals(5.0, ((Number) sheet.getCellValue(0, 0)).doubleValue(), 0, "a goal seek undoes as one step");
        });
    }
}
