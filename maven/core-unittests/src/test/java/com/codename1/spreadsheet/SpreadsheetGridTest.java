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
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.TextInputClient;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.GridColumn;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A sheet edited through a grid, the way a user does it: a field opened over a cell and
/// closed again, with a header row over the data so that the two row numberings differ.
class SpreadsheetGridTest extends UITestBase {
    private Workbook book;
    private Sheet sheet;
    private DataGrid grid;
    private GridColumn[] columns;

    private void open() {
        book = new Workbook();
        sheet = book.addSheet("Orders");
        sheet.addRow("Item", "Price", "Units", "Total", "Share", "Code");
        sheet.addRow("Desk", Double.valueOf(1234.5), Double.valueOf(3), null, Double.valueOf(0.0525), "00123");
        sheet.addRow("Lamp", Double.valueOf(1.23456), Double.valueOf(2), null, Double.valueOf(0.5), "00124");
        sheet.addRow("Refund", Double.valueOf(-5), Double.valueOf(1), null, Double.valueOf(0.25), "00125");
        for (int r = 1; r <= 3; r++) {
            sheet.setCellFormula(r, 3, "=B" + (r + 1) + "*C" + (r + 1));
            sheet.setCellFormat(r, 3, "#,##0.00");
            sheet.setCellFormat(r, 4, "0.0%");
            sheet.setCellFormat(r, 5, "@");
        }
        sheet.setCellFormat(1, 1, "$#,##0.00");
        sheet.setCellFormat(2, 1, "0.00");
        sheet.setCellFormat(3, 1, "#,##0.00;(#,##0.00)");
        sheet.setHeaderRow(true);
        grid = new DataGrid(sheet);
        columns = sheet.createColumns();
        grid.setColumns(columns);
        Form form = Display.getInstance().getCurrent();
        form.setLayout(new BorderLayout());
        form.add(BorderLayout.CENTER, grid);
        form.revalidate();
        grid.refreshLayout();
    }

    private FormulaEditing.CellEditor editor() {
        Form f = Display.getInstance().getCurrent();
        return find(f.getFormLayeredPane(DataGrid.class, true));
    }

    private static FormulaEditing.CellEditor find(Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof FormulaEditing.CellEditor) {
                return (FormulaEditing.CellEditor) k;
            }
            if (k instanceof Container) {
                FormulaEditing.CellEditor t = find((Container) k);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    private String openAndClose(int row, int column) {
        assertTrue(grid.editCellAt(row, column), "row " + row + " column " + column + " is editable");
        FormulaEditing.CellEditor field = editor();
        assertNotNull(field, "an editor for row " + row + " column " + column);
        String shown = field.currentText();
        grid.commitEdit();
        return shown;
    }

    private void type(int row, int column, String text) {
        assertTrue(grid.editCellAt(row, column));
        // typed before the editor's backend is up: what is typed is what is entered
        editor().getEditing().setText(text);
        grid.commitEdit();
    }

    // A word typed into a selected cell at a keyboard's pace, on a device. The first key opens
    // the editor, and the editor binds its text input session on the next EDT cycle; every key
    // the platform had queued for the key pipeline before that then reached an editor that
    // takes text from its session alone, and was dropped: "Revenue" became "R".
    @FormTest
    void aWordTypedIntoASelectedCellArrivesWholeOnceTheEditorBindsASession() {
        implementation.setTextInputSessions(true);
        implementation.setHardwareGameKeysSupported(false);
        try {
            open();
            grid.setSelectedCell(0, 0);
            grid.requestFocus();
            grid.keyPressed('R');
            grid.keyReleased('R');
            assertTrue(grid.isEditing(), "a letter opens the cell");
            for (int i = 0; i < 4; i++) {
                flushSerialCalls();
            }
            FormulaEditing.CellEditor field = editor();
            assertNotNull(field);
            TextInputClient session = implementation.getTextInputClient();
            assertNotNull(session, "the editor bound a session");
            Form form = Display.getInstance().getCurrent();
            for (char c : "eve".toCharArray()) {
                form.keyPressed(c);
                form.keyReleased(c);
            }
            // Android hands the release of a key whose press it queued to the session instead,
            // once one is bound: the press alone is all the editor sees of it
            form.keyPressed('n');
            assertEquals("Reven", field.currentText(), "every key queued before the session");
            assertEquals("Reven", implementation.getTextInputState().getText(),
                    "and the platform is told, so the input method's copy agrees");
            // what the session delivers from then on is typed once, not twice
            session.commitText("u");
            form.keyReleased('n');
            session.commitText("e");
            assertEquals("Revenue", field.currentText());
            grid.commitEdit();
            assertEquals("Revenue", sheet.getValueAt(0, 0));
        } finally {
            implementation.setTextInputSessions(false);
            implementation.setHardwareGameKeysSupported(true);
        }
    }

    // A letter typed on a selected cell and then Tab, on the desktop: the letter was entered
    // and the selection stayed where it was, whether the Tab came before the editor had its
    // text input session or after.
    @FormTest
    void aLetterThenTabEntersItAndGoesAcross() {
        implementation.setTextInputSessions(true);
        implementation.setDesktop(true);
        try {
            open();
            Form form = Display.getInstance().getCurrent();
            // Tab goes across where cells are selected; over whole rows it leaves the grid
            grid.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE);
            // before the session: the Tab reaches the form, as a browser hands over a key its
            // field has not got the focus for yet
            grid.setSelectedCell(0, 0);
            grid.requestFocus();
            form.keyPressed('t');
            form.keyReleased('t');
            assertTrue(grid.isEditing(), "a letter opens the cell");
            form.keyPressed(9);
            form.keyReleased(9);
            for (int i = 0; i < 4; i++) {
                flushSerialCalls();
            }
            assertEquals("t", sheet.getValueAt(0, 0), "the letter was entered");
            assertAt(0, 1, "and Tab went to the next cell");
            // after the session: the field hands Tab to the editor as a key command
            form.keyPressed('u');
            form.keyReleased('u');
            for (int i = 0; i < 4; i++) {
                flushSerialCalls();
            }
            TextInputClient session = implementation.getTextInputClient();
            assertNotNull(session, "the editor bound a session");
            session.onKeyCommand(TextInputClient.KEY_TAB, 0);
            for (int i = 0; i < 4; i++) {
                flushSerialCalls();
            }
            assertEquals("u", sheet.getValueAt(0, 1));
            assertAt(0, 2, "Tab from the session went across too");
        } finally {
            implementation.setTextInputSessions(false);
            implementation.setDesktop(false);
        }
    }

    // Someone else inserted a row above while a cell was being typed into, as a shared sheet
    // applies it straight to the model: the typing was thrown away and the selection stayed on
    // the row number, now another row. The edit goes on in its row and lands there.
    @FormTest
    void aRowInsertedAboveKeepsTheCellBeingTypedIn() {
        openSparse();
        grid.setSelectedCell(11, 6);
        assertTrue(grid.editCellAt(11, 6));
        editor().getEditing().setText("typed");
        sheet.insertRows(0, 1);
        flushSerialCalls();
        assertTrue(grid.isEditing(), "still typing");
        assertEquals(12, grid.getEditingRow(), "in the row it was typed in");
        assertAt(12, 6, "the selection went down with its row");
        assertEquals("x", sheet.getValueAt(9, 0), "the rows under it moved");
        press(com.codename1.ui.CodeEditor.KEY_ENTER);
        assertEquals("typed", sheet.getValueAt(12, 6), "entered in the row it was typed in");
        assertEquals(null, sheet.getValueAt(11, 6));
        // and an insert under the edit leaves it where it is
        grid.setSelectedCell(2, 6);
        assertTrue(grid.editCellAt(2, 6));
        editor().getEditing().setText("stays");
        sheet.insertRows(30, 2);
        flushSerialCalls();
        assertTrue(grid.isEditing());
        assertEquals(2, grid.getEditingRow());
        assertEquals(61 + 2, sheet.getRowCount(), "the grid grew by the rows put in");
    }

    // Enter in a cell enters what was typed and goes to the cell below, and Tab to the next one,
    // as every spreadsheet does; Shift+Tab goes back. The grid only entered it, and the next
    // number typed then replaced the one just entered in the same cell.
    @FormTest
    void enterGoesDownAndTabGoesAcross() {
        open();
        enterWith(0, 1, "42");
        press(com.codename1.ui.CodeEditor.KEY_ENTER);
        assertEquals(Double.valueOf(42), sheet.getValueAt(0, 1));
        assertEquals(1, grid.getSelectedRow(), "Enter goes to the cell below");
        assertEquals(1, grid.getSelectedColumn());
        enterWith(1, 1, "7");
        press(com.codename1.ui.CodeEditor.KEY_TAB);
        assertEquals(Double.valueOf(7), sheet.getValueAt(1, 1));
        assertEquals(1, grid.getSelectedRow());
        assertEquals(2, grid.getSelectedColumn(), "Tab goes to the next cell");
        enterWith(1, 2, "3");
        press(com.codename1.ui.CodeEditor.KEY_BACK_TAB);
        assertEquals(1, grid.getSelectedColumn(), "Shift+Tab goes back");
        // the last row has no cell below to go to, and stays where it is
        int last = grid.getRowCount() - 1;
        enterWith(last, 1, "9");
        press(com.codename1.ui.CodeEditor.KEY_ENTER);
        assertEquals(last, grid.getSelectedRow());
        assertNull(editor(), "and the edit is over");
    }

    // Up and Down end a cell's edit and go on, as Enter does, in a spreadsheet: the cell
    // editor holds one line, so the arrows have nothing to move within it.
    @FormTest
    void upAndDownEnterTheValueAndMove() {
        open();
        enterWith(1, 1, "5");
        press(com.codename1.ui.CodeEditor.KEY_DOWN);
        assertEquals(Double.valueOf(5), sheet.getValueAt(1, 1));
        assertEquals(2, grid.getSelectedRow(), "Down goes to the cell below");
        assertEquals(1, grid.getSelectedColumn());
        enterWith(2, 1, "6");
        press(com.codename1.ui.CodeEditor.KEY_UP);
        assertEquals(Double.valueOf(6), sheet.getValueAt(2, 1));
        assertEquals(1, grid.getSelectedRow(), "Up goes to the cell above");
        assertNull(editor(), "and the edit is over");
    }

    // The codes the desktop and browser ports deliver for Home, End and the page keys: the
    // key's virtual key code, negated
    private static final int HOME = -36;
    private static final int END = -35;
    private static final int PAGE_UP = -33;
    private static final int PAGE_DOWN = -34;

    // A1:A5 and A9 hold values, row 1 has C1 and F1, and D21 is the last cell used.
    private void openSparse() {
        book = new Workbook();
        sheet = book.addSheet("Sparse");
        sheet.setMinimumSize(60, 8);
        for (int r = 0; r < 5; r++) {
            sheet.setValueAt(r, 0, Double.valueOf(r + 1));
        }
        sheet.setValueAt(8, 0, "x");
        sheet.setValueAt(0, 2, "c");
        sheet.setValueAt(0, 5, "f");
        sheet.setValueAt(20, 3, "last");
        grid = new DataGrid(sheet);
        columns = sheet.createColumns();
        grid.setColumns(columns);
        Form form = Display.getInstance().getCurrent();
        form.setLayout(new BorderLayout());
        form.add(BorderLayout.CENTER, grid);
        form.revalidate();
        grid.refreshLayout();
        grid.requestFocus();
    }

    private void key(int code) {
        grid.keyPressed(code);
        grid.keyReleased(code);
    }

    private void assertAt(int row, int column, String what) {
        assertEquals(row + ":" + column, grid.getSelectedRow() + ":" + grid.getSelectedColumn(), what);
    }

    // Tab moved the focus out of the grid instead of to the next cell: on the desktop the form
    // takes Tab for its own traversal before the focused component sees it.
    @FormTest
    void tabMovesToTheNextCellOnTheDesktop() {
        openSparse();
        grid.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE);
        implementation.setDesktop(true);
        try {
            Form form = Display.getInstance().getCurrent();
            grid.requestFocus();
            grid.setSelectedCell(1, 4);
            form.keyPressed(9);
            form.keyReleased(9);
            assertAt(1, 5, "Tab goes to the next column");
            assertSame(grid, form.getFocused(), "and the grid keeps the focus");
            implementation.setShiftKeyDown(true);
            try {
                form.keyPressed(9);
                form.keyReleased(9);
            } finally {
                implementation.setShiftKeyDown(false);
            }
            assertAt(1, 4, "Shift+Tab goes back one");
        } finally {
            implementation.setDesktop(false);
        }
    }

    @FormTest
    void homeEndAndThePageKeysMove() {
        openSparse();
        grid.setSelectedCell(3, 4);
        key(HOME);
        assertAt(3, 0, "Home goes to the first column");
        key(END);
        assertAt(3, 0, "End on a row whose only value is in A stays there");
        grid.setSelectedCell(0, 1);
        key(END);
        assertAt(0, 5, "End goes to the row's last value");
        implementation.setControlKeyDown(true);
        try {
            key(HOME);
            assertAt(0, 0, "Ctrl+Home goes to the first cell");
            key(END);
            assertAt(20, 5, "Ctrl+End goes to the last row and column used");
        } finally {
            implementation.setControlKeyDown(false);
        }
        // and the same on a Mac, where Command takes Control's place
        implementation.setMetaKeyDown(true);
        try {
            key(HOME);
            assertAt(0, 0, "Cmd+Home goes to the first cell");
        } finally {
            implementation.setMetaKeyDown(false);
        }
        // more rows than any screen shows, so that a page is less than the sheet
        sheet.setMinimumSize(2000, 8);
        grid.refreshLayout();
        key(PAGE_DOWN);
        int page = grid.getSelectedRow();
        assertTrue(page > 0 && page < 1000, "PageDown goes down a page, went to " + page);
        assertEquals(0, grid.getSelectedColumn());
        key(PAGE_DOWN);
        assertEquals(2 * page, grid.getSelectedRow(), "a page at a time");
        key(PAGE_UP);
        assertAt(page, 0, "PageUp goes back a page");
        key(PAGE_UP);
        assertAt(0, 0, "and stops at the first row");
        // none of them typed anything into the cell they left
        assertEquals(Double.valueOf(1), sheet.getValueAt(0, 0));
        assertNull(editor());
    }

    @FormTest
    void ctrlArrowsGoToTheEdgeOfTheData() {
        openSparse();
        grid.setSelectedCell(0, 0);
        implementation.setControlKeyDown(true);
        try {
            key(Display.GAME_DOWN);
            assertAt(4, 0, "from a value, to the last of the values below it");
            key(Display.GAME_DOWN);
            assertAt(8, 0, "from the last, to the next value");
            key(Display.GAME_DOWN);
            assertAt(59, 0, "past the last value, to the last row");
            key(Display.GAME_UP);
            assertAt(8, 0, "and back up to the value");
            grid.setSelectedCell(0, 0);
            key(Display.GAME_RIGHT);
            assertAt(0, 2, "across a gap, to the next value");
            key(Display.GAME_RIGHT);
            assertAt(0, 5, "and the next");
            key(Display.GAME_RIGHT);
            assertAt(0, 7, "then the last column");
            key(Display.GAME_LEFT);
            assertAt(0, 5, "and back");
        } finally {
            implementation.setControlKeyDown(false);
        }
        implementation.setMetaKeyDown(true);
        try {
            grid.setSelectedCell(0, 0);
            key(Display.GAME_DOWN);
            assertAt(4, 0, "Cmd+Down on a Mac");
        } finally {
            implementation.setMetaKeyDown(false);
        }
        key(Display.GAME_DOWN);
        assertAt(5, 0, "a plain arrow still moves one cell");
    }

    private void enterWith(int row, int column, String text) {
        grid.setSelectedCell(row, column);
        assertTrue(grid.editCellAt(row, column));
        editor().getEditing().setText(text);
    }

    private void press(int key) {
        editor().getEditing().press(key);
    }

    // A formula typed into a cell in a browser, where the page's hidden text field mirrors the
    // editor: it takes the caret the editor reports after every key. The editor reported the
    // caret at the start once the first key after the opening one went in, so each later key
    // went in front of the text -- "m" then "=SU" read "SUm=", and a formula typed at a
    // keyboard's pace was entered backwards.
    @FormTest
    void theCaretThePlatformIsToldFollowsWhatIsTyped() {
        implementation.setTextInputSessions(true);
        implementation.setHardwareGameKeysSupported(false);
        try {
            open();
            grid.setSelectedCell(0, 0);
            grid.requestFocus();
            grid.keyPressed('m');
            grid.keyReleased('m');
            for (int i = 0; i < 4; i++) {
                flushSerialCalls();
            }
            FormulaEditing.CellEditor field = editor();
            assertNotNull(field);
            TextInputClient session = implementation.getTextInputClient();
            assertNotNull(session, "the editor bound a session");
            assertEquals(1, implementation.getTextInputState().getSelectionStart(), "after the opening key");
            String typed = "m";
            for (char c : "=SUM(1,2)".toCharArray()) {
                // what the page's field does: the key goes in where its caret is
                int at = implementation.getTextInputState().getSelectionStart();
                session.setSelectionRange(at, at);
                session.commitText(String.valueOf(c));
                for (int i = 0; i < 4; i++) {
                    flushSerialCalls();
                }
                typed += c;
                // a bracket typed is closed for it, and its closing bracket typed over
                assertTrue(field.currentText().startsWith(typed), field.currentText());
                assertEquals(typed.length(), implementation.getTextInputState().getSelectionStart(),
                        "the caret after " + typed);
            }
            assertEquals("m=SUM(1,2)", field.currentText());
            grid.commitEdit();
        } finally {
            implementation.setTextInputSessions(false);
            implementation.setHardwareGameKeysSupported(true);
        }
    }

    @FormTest
    void aFieldOpenedAndClosedChangesNothing() {
        open();
        final List<String> events = new ArrayList<String>();
        sheet.addDataChangeListener(new DataChangedListener() {
            public void dataChanged(int type, int index) {
                events.add(type + "," + index);
            }
        });
        // a formula opens as the formula, and is one afterwards
        assertEquals("=B2*C2", openAndClose(0, 3));
        assertEquals("=B2*C2", sheet.getFormulaAt(0, 3));
        assertEquals(Double.valueOf(3703.5), sheet.getValueAt(0, 3));
        // a number opens whole, whatever its format shows of it
        assertEquals("1234.5", openAndClose(0, 1));
        assertEquals(Double.valueOf(1234.5), sheet.getValueAt(0, 1));
        assertEquals("1.23456", openAndClose(1, 1));
        assertEquals(Double.valueOf(1.23456), sheet.getValueAt(1, 1));
        assertEquals("-5", openAndClose(2, 1));
        assertEquals(Double.valueOf(-5), sheet.getValueAt(2, 1));
        assertEquals("5.25%", openAndClose(0, 4));
        assertEquals(Double.valueOf(0.0525), sheet.getValueAt(0, 4));
        assertEquals("00123", openAndClose(0, 5));
        assertEquals("00123", sheet.getValueAt(0, 5));
        assertEquals("Desk", openAndClose(0, 0));
        assertEquals("[]", events.toString(), "nothing was written, so nothing is announced");
    }

    @FormTest
    void whatIsTypedIsReadAsASpreadsheetReadsIt() {
        open();
        final List<String> events = new ArrayList<String>();
        sheet.addDataChangeListener(new DataChangedListener() {
            public void dataChanged(int type, int index) {
                events.add(type + "," + index);
            }
        });
        // read the total first: a formula nobody read since it went stale is not announced
        assertEquals(Double.valueOf(3703.5), sheet.getValueAt(0, 3));
        type(0, 1, "2000");
        assertEquals(Double.valueOf(2000), sheet.getValueAt(0, 1));
        assertEquals("$2,000.00", sheet.getCellText(1, 1), "the format of the cell stays");
        assertEquals(Double.valueOf(6000), sheet.getValueAt(0, 3));
        // the rows of the events are the rows of the model, under the header: the price and
        // the total of the first row, each once
        Collections.sort(events);
        assertEquals("[0,1, 0,3]", events.toString());

        type(1, 3, "=B3*C3*2");
        assertEquals("=B3*C3*2", sheet.getFormulaAt(1, 3));
        assertEquals("=B3*C3*2", openAndClose(1, 3));
        type(2, 3, "7");
        assertNull(sheet.getFormulaAt(2, 3), "a number typed over a formula replaces it");
        assertEquals(Double.valueOf(7), sheet.getValueAt(2, 3));
        type(0, 4, "50%");
        assertEquals(Double.valueOf(0.5), sheet.getValueAt(0, 4));
        // a cell formatted as text keeps the zeros of what is typed into it
        type(0, 5, "00999");
        assertEquals("00999", sheet.getValueAt(0, 5));
    }

    @FormTest
    void eachCellIsPaintedInItsOwnFormat() {
        open();
        // one column, three formats: the column's formatter knows one of them
        assertEquals("$1,234.50", SheetCells.text(sheet, grid, 0, columns[1]));
        assertEquals("1.23", SheetCells.text(sheet, grid, 1, columns[1]));
        assertEquals("(5.00)", SheetCells.text(sheet, grid, 2, columns[1]));
        assertEquals("3,703.50", SheetCells.text(sheet, grid, 0, columns[3]));
        // sorted, a row of the view is another row of the sheet
        grid.sortBy(columns[1], true);
        assertEquals("(5.00)", SheetCells.text(sheet, grid, 0, columns[1]));
        assertEquals("$1,234.50", SheetCells.text(sheet, grid, 2, columns[1]));
        // a date formula typed into a column of numbers shows as a date
        grid.sortBy(columns[1], true);
        sheet.setValueAt(0, 2, "=DATE(2024,3,15)");
        assertEquals("2024-03-15", SheetCells.text(sheet, grid, 2, columns[2]));
        assertNull(SheetCells.text(sheet, new DataGrid(new Workbook().addSheet("Other")), 0, columns[1]),
                "the columns of one sheet on a grid of another fall back to their formatter");
    }

    // Naming a range, recalculating or styling a whole row tells the grid that every value
    // may have changed, though no row came or went. The grid dropped its selection on that,
    // so naming the selected cells left nothing selected and the next command said "Select
    // a cell first".
    @FormTest
    void aWorkbookWideChangeKeepsTheSelection() {
        open();
        grid.selectCells(1, 1, 2, 3);
        int lead = grid.getSelectedRow();
        book.setDefinedName("Prices", "Orders!$B$2:$B$4");
        assertEquals(2, grid.getSelectedRowCount(), "the rows stay selected after a name");
        assertEquals(lead, grid.getSelectedRow());
        book.recalculate();
        assertEquals(2, grid.getSelectedRowCount(), "and after a recalculation");
    }

    // Turned and stacked text lost the lines under and through it.
    @FormTest
    void turnedTextKeepsItsLines() {
        for (int turned : new int[] {45, 255}) {
            open();
            sheet.setCellValue(1, 0, "W");
            int plain = linesPainted();
            sheet.setCellStyle(1, 0, CellStyle.DEFAULT.withRotation(turned));
            assertEquals(plain, linesPainted(), "no line of its own");
            sheet.setCellStyle(1, 0, CellStyle.DEFAULT.withRotation(turned).withUnderline(true).withStrikethrough(true));
            assertEquals(plain + 2, linesPainted(), "turned by " + turned);
        }
    }

    private int linesPainted() {
        implementation.setRecordDrawCalls(true);
        paintGrid();
        int lines = 0;
        for (Object[] c : implementation.getDrawCalls()) {
            if ("drawLine".equals(c[0])) {
                lines++;
            }
        }
        implementation.setRecordDrawCalls(false);
        return lines;
    }

    private void paintGrid() {
        grid.paintComponent(com.codename1.ui.Image.createImage(1000, 1000).getGraphics());
    }

    // A formula that gives TRUE was painted as its check box in the formula view too.
    @FormTest
    void theFormulaViewShowsAFormulaThatIsTrue() {
        open();
        for (int r = 1; r <= 3; r++) {
            sheet.setCellFormula(r, 0, "=1<2");
        }
        columns = sheet.createColumns();
        grid.setColumns(columns);
        grid.refreshLayout();
        assertEquals(GridColumn.Kind.BOOLEAN, columns[0].resolveKind(Boolean.TRUE));
        sheet.setFormulasShown(true);
        implementation.setRecordDrawnStrings(true);
        paintGrid();
        boolean shown = false;
        for (Object[] s : implementation.getDrawnStrings()) {
            shown |= "=1<2".equals(s[0]);
        }
        implementation.setRecordDrawnStrings(false);
        assertTrue(shown);
    }

    // Enter and Tab in a merged cell went to a cell under it, which is the merged cell again.
    @FormTest
    void enterAndTabLeaveAMergedCell() {
        open();
        sheet.addMergedRegion(1, 1, 2, 2);
        grid.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE);
        grid.setMergedCells(new int[][] {{0, 1, 1, 2}});
        enterWith(0, 1, "42");
        press(com.codename1.ui.CodeEditor.KEY_ENTER);
        assertEquals(2, grid.getSelectedRow());
        enterWith(0, 1, "42");
        press(com.codename1.ui.CodeEditor.KEY_TAB);
        assertEquals(3, grid.getSelectedColumn());
    }

    // Text stands at the bottom of a cell, which shows once a row is taller than a line.
    @FormTest
    void textStandsAtTheBottomOfATallRow() {
        open();
        com.codename1.ui.table.GridCellStyler styler = columns[0].getStyler();
        assertEquals(-1, styler.getVerticalAlignment(grid, 0, columns[0]));
        grid.setRowHeightMM(0, 20);
        sheet.addMergedRegion(2, 0, 3, 0);
        grid.refreshLayout();
        assertEquals(Component.BOTTOM, styler.getVerticalAlignment(grid, 0, columns[0]));
        assertEquals(Component.BOTTOM, styler.getVerticalAlignment(grid, 1, columns[0]));
    }

    // stacked text has the colour level text has: on the selection that of the selection, where
    // the cell has no fill of its own
    @FormTest
    void stackedTextReadsOnTheSelection() {
        open();
        CellStyle blue = CellStyle.DEFAULT.withTextColor(0x3366ff).withUnderline(true).withRotation(CellStyle.ROTATION_STACKED);
        sheet.setCellStyle(1, 0, blue);
        assertTrue(linesIn(0x3366ff), "blue text");
        grid.setSelectedCell(0, 0);
        assertFalse(linesIn(0x3366ff), "blue text on the selection's blue");
        // and the line under it is there, in the colour that the line under level text has
        Set<Integer> stacked = lineColors();
        sheet.setCellStyle(1, 0, blue.withRotation(0).withUnderline(false));
        Set<Integer> others = lineColors();
        sheet.setCellStyle(1, 0, blue.withRotation(0));
        Set<Integer> level = lineColors();
        level.removeAll(others);
        assertEquals(1, level.size(), "one colour more with the underline");
        assertTrue(stacked.containsAll(level), stacked + " without " + level);
        sheet.setCellStyle(1, 0, blue.withFillColor(0xffffff));
        assertTrue(linesIn(0x3366ff), "on a fill of its own the text keeps its colour");
    }

    private boolean linesIn(int color) {
        return lineColors().contains(Integer.valueOf(color));
    }

    // the colours the grid draws lines in, as the one under the text above
    private Set<Integer> lineColors() {
        implementation.setRecordDrawCalls(true);
        grid.paintComponent(com.codename1.ui.Image.createImage(1000, 1000).getGraphics());
        Set<Integer> found = new HashSet<Integer>();
        for (Object[] call : implementation.getDrawCalls()) {
            if ("drawLine".equals(call[0])) {
                found.add((Integer) call[6]);
            }
        }
        implementation.setRecordDrawCalls(false);
        return found;
    }
}
