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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Undo and redo for every change made to a `Workbook`'s cells, rows and columns,
/// however the change was made: through the `Sheet` methods, a
/// `com.codename1.ui.table.DataGrid` editing a cell, or a `FormulaBar`.
///
/// ```java
/// Workbook book = new Workbook();
/// com.codename1.spreadsheet.Sheet sheet = book.addSheet("Sheet1");
/// WorkbookHistory history = book.getHistory();
/// sheet.setCellValue("A1", "x");
/// history.undo(); // A1 is empty again
/// ```
///
/// Each public `Sheet` call is one step unless calls are grouped with
/// `beginGroup` and `endGroup`. Removing rows or columns is undone exactly,
/// including the formulas and defined names elsewhere that the removal turned into `#REF!`.
/// Recording starts with the first call of `Workbook.getHistory()`: an edit before it is not a step.
/// Column widths and merged regions are part of a step, as is the width of a removed column
/// and a merge a structural change dropped, and hidden rows and columns; outline levels are not.
public final class WorkbookHistory {
    private static final int CELL = 0;
    private static final int INSERT_ROWS = 1;
    private static final int REMOVE_ROWS = 2;
    private static final int INSERT_COLUMNS = 3;
    private static final int REMOVE_COLUMNS = 4;
    private static final int CHARTS = 5;
    private static final int ROW_COUNT = 14;
    private static final int ARRAY = 15;
    private static final int WIDTH = 6;
    private static final int MERGES = 7;
    private static final int SHEET_NAME = 8;
    private static final int SHEET_MOVE = 9;
    private static final int HIDDEN = 10;
    private static final int PROPERTY = 11;
    private static final int LINE_STYLE = 12;
    private static final int BOOK = 13;
    private static final int SHEET_ADDED = 16;
    private static final int SHEET_REMOVED = 17;

    /// One recorded change: a cell's state before it, or a structural change.
    private static final class Change {
        final int kind;
        final Sheet sheet;
        final int row;
        final int col;
        final int count;
        final Object value;
        final String formula;
        final String format;
        final CellStyle style;
        final List<Change> cells;
        // of a cell, what its value and formula do not say: see `hold`
        Object[] held;
        // whether there was no cell, only what its row or column gives an empty one
        boolean absent;
        // how its formula is evaluated, which the text does not say
        boolean array;
        boolean implicit;

        Change(int kind, Sheet sheet, int row, int col, int count, Object value, String formula, String format,
                CellStyle style, List<Change> cells) {
            this.kind = kind;
            this.sheet = sheet;
            this.row = row;
            this.col = col;
            this.count = count;
            this.value = value;
            this.formula = formula;
            this.format = format;
            this.style = style;
            this.cells = cells;
        }
    }

    private final List<List<Change>> undoStack = new ArrayList<List<Change>>();
    private final List<List<Change>> redoStack = new ArrayList<List<Change>>();
    // the edit state each undo and redo step restores, parallel to the two stacks
    private final List<Integer> undoStates = new ArrayList<Integer>();
    private final List<Integer> redoStates = new ArrayList<Integer>();
    private int editState;
    private int editStateCounter;
    // the state before the step being recorded: what undoing that step gives back
    private int stepState;
    // by sheet and not by its name, which may pass to another while a step is open
    private final Map<Sheet, Set<Long>> touched = new HashMap<Sheet, Set<Long>>();
    private List<Change> step;
    private int depth;
    private int auto;
    private boolean undoing;
    private boolean redoing;
    // whether the open step has the names and the rest of Workbook.bookState already, as
    // they were before its first change, and no structural change after them
    private boolean bookSaved;
    private int limit = 200;

    WorkbookHistory() {
    }

    /// Starts a group of changes that undo as one step. Groups nest.
    public void beginGroup() {
        if (depth == 0) {
            step = new ArrayList<Change>();
            touched.clear();
            bookSaved = false;
            if (!undoing && !redoing) {
                // listeners hear of a change while its step is open, so the new state is
                // taken before the first one
                stepState = editState;
                editState = ++editStateCounter;
            }
        }
        depth++;
    }

    /// Ends a group started by `beginGroup`.
    public void endGroup() {
        if (depth == 0) {
            throw new IllegalStateException("endGroup without beginGroup");
        }
        depth--;
        if (depth == 0) {
            List<Change> done = step;
            step = null;
            push(done);
        }
    }

    /// Identifies the workbook's place in its undo history. Every recorded change gives a new
    /// value, and undo and redo give back the value the workbook had then, so a host that
    /// remembers the value when it saves knows the workbook is back to what it saved when the
    /// two are equal.
    ///
    /// #### Returns
    ///
    /// the current edit state
    public int getEditState() {
        return editState;
    }

    /// True when there is a step to undo.
    ///
    /// #### Returns
    ///
    /// whether `undo` would do something
    public boolean canUndo() {
        return !undoStack.isEmpty();
    }

    /// True when there is an undone step to redo.
    ///
    /// #### Returns
    ///
    /// whether `redo` would do something
    public boolean canRedo() {
        return !redoStack.isEmpty();
    }

    /// Undoes the most recent step.
    public void undo() {
        if (undoStack.isEmpty()) {
            return;
        }
        List<Change> s = undoStack.remove(undoStack.size() - 1);
        stepState = editState;
        editState = undoStates.remove(undoStates.size() - 1).intValue();
        undoing = true;
        try {
            replay(s);
        } finally {
            undoing = false;
        }
    }

    /// Redoes the step most recently undone.
    public void redo() {
        if (redoStack.isEmpty()) {
            return;
        }
        List<Change> s = redoStack.remove(redoStack.size() - 1);
        stepState = editState;
        editState = redoStates.remove(redoStates.size() - 1).intValue();
        redoing = true;
        try {
            replay(s);
        } finally {
            redoing = false;
        }
    }

    /// Forgets every step, for example after a file is loaded.
    public void clear() {
        undoStack.clear();
        redoStack.clear();
        undoStates.clear();
        redoStates.clear();
    }

    /// The largest number of steps kept; 200 by default.
    ///
    /// #### Parameters
    ///
    /// - `limit`: the new limit, 1 or more
    public void setLimit(int limit) {
        this.limit = Math.max(1, limit);
    }

    private void push(List<Change> s) {
        if (s.isEmpty()) {
            if (!undoing && !redoing) {
                // nothing changed: the content is still in the state it was
                editState = stepState;
            }
            return;
        }
        if (undoing) {
            redoStack.add(s);
            redoStates.add(Integer.valueOf(stepState));
            return;
        }
        undoStack.add(s);
        undoStates.add(Integer.valueOf(stepState));
        if (undoStack.size() > limit) {
            undoStack.remove(0);
            undoStates.remove(0);
        }
        if (!redoing) {
            redoStack.clear();
            redoStates.clear();
        }
    }

    // a change the listeners are told of: inside a step the state already moved when the step
    // opened; outside one (a column width, a chart) nothing records it, but the content is no
    // longer what it was, so the state moves all the same
    void changed() {
        if (step == null && !undoing && !redoing) {
            editState = ++editStateCounter;
        }
    }

    // ---- hooks, called by Sheet before it changes anything

    // whether a step is being undone or redone: what it changed beside the edit comes back by itself
    boolean isReplaying() {
        return undoing || redoing;
    }

    /// Opens a step for one public call; nested calls join it. Answers whether
    /// this call opened it and must close it with `leave`.
    boolean enter() {
        // only the outermost call counts: a nested call that bumped the count without
        // the matching leave left it above zero for good, and no later call was recorded
        if (auto > 0) {
            return false;
        }
        auto = 1;
        beginGroup();
        return true;
    }

    void leave(boolean opened) {
        if (opened) {
            auto = 0;
            endGroup();
        }
    }

    void cell(Sheet s, int row, int col) {
        if (step == null) {
            return;
        }
        Set<Long> known = touched.get(s);
        if (known == null) {
            known = new HashSet<Long>();
            touched.put(s, known);
        }
        if (!known.add(Long.valueOf(((long) row << 32) | col))) {
            return;
        }
        Cell c = s.cell(row, col);
        Cell anchor = c == null ? null : c.isArrayMember() ? c.arrayAnchor : c;
        if (anchor != null && anchor.formula != null && anchor.arrayFormula && anchor.arrayRows * anchor.arrayCols > 1) {
            // an edit of any cell of an array ends it
            array(anchor);
        }
        step.add(snapshot(s, row, col));
    }

    // an array formula of several cells before it is ended; recorded ahead of the edit, so that
    // undo makes it again once its cells are back
    void array(Cell anchor) {
        if (step != null) {
            step.add(new Change(ARRAY, anchor.sheet, anchor.row, anchor.col, 0,
                    new int[] {anchor.arrayRows, anchor.arrayCols}, null, null, null, null));
        }
    }

    // the value a cell holds of its own, a date as the number it is stored as, which no
    // conversion to a date and back changes: one a formula elsewhere spilled into it is that
    // formula's, and put back as a constant it would block the formula
    private static Object ownValue(Sheet s, int row, int col) {
        // first, as a formula not calculated yet may be the one that fills this cell
        s.getWorkbook().settleSpills(s, row, col);
        Cell c = s.cell(row, col);
        return c != null && c.isArrayMember() && c.arrayAnchor.dynamic ? null : s.getWorkbook().valueOf(c);
    }

    private static Change snapshot(Sheet s, int row, int col) {
        String f = s.getCellFormula(row, col);
        Object v = f == null ? ownValue(s, row, col) : null;
        Change ch = new Change(CELL, s, row, col, 0, v, f, s.getCellFormat(row, col), s.getCellStyle(row, col), null);
        ch.held = hold(s.cell(row, col));
        Cell there = s.cell(row, col);
        ch.absent = there == null || there.filler;
        ch.array = there != null && there.arrayFormula;
        ch.implicit = there != null && there.implicit;
        return ch;
    }

    // the runs of a rich text, or the text of a formula that could not be read with the value
    // its file stored for it; null for any other cell
    static Object[] hold(Cell c) {
        if (c == null) {
            return null;
        }
        if (c.formula == null && c.formulaText != null) {
            return new Object[] {c.formulaText, Boolean.valueOf(c.odsSyntax), c.value};
        }
        return c.rich != null && c.value != null && c.value.equals(c.richText) ? new Object[] {c.rich} : null;
    }

    private static boolean sameHeld(Object[] a, Object[] b) {
        return a == null || b == null ? a == b : Arrays.equals(a, b); //NOPMD CompareObjectsWithEquals - whether both are null
    }

    // how many rows a sheet had before one was added under the last
    void rowCount(Sheet s, int count) {
        if (step != null) {
            step.add(new Change(ROW_COUNT, s, 0, 0, count, null, null, null, null, null));
        }
    }

    void structure(Sheet s, boolean rows, int at, int count, boolean insert) {
        if (step == null || count <= 0 || at < 0) {
            return;
        }
        // the merges first: undo then takes the structure back before it puts them back
        if (s.getMergedRegionCount() > 0) {
            merges(s);
        }
        List<Change> saved = null;
        List<Change> notes = new ArrayList<Change>();
        if (!insert) {
            // the removed cells, then every formula elsewhere: a removal can turn a
            // reference anywhere in the workbook into #REF!. Positions are the ones
            // before the removal, which are the ones again once undo re-inserts.
            saved = new ArrayList<Change>();
            Workbook book = s.getWorkbook();
            for (int i = 0; i < book.getSheetCount(); i++) {
                Sheet other = book.getSheet(i);
                boolean same = other == s; //NOPMD CompareObjectsWithEquals - a sheet is an identity
                for (int r = 0; r < other.usedRows(); r++) {
                    // the cells there are, and not the whole used rectangle
                    Cell[] cells = other.rowCells(r);
                    for (int c = 0; cells != null && c < cells.length; c++) {
                        Cell held = cells[c];
                        if (held == null) {
                            continue;
                        }
                        boolean inside = same && (rows ? r >= at && r < at + count : c >= at && c < at + count);
                        if (inside || held.formulaText != null) {
                            saved.add(snapshot(other, r, c));
                        }
                        Cell gone = inside ? held : null;
                        if (gone != null && gone.comment != null) {
                            // put back after the structure: recorded ahead of it, undone after it
                            notes.add(new Change(PROPERTY, other, r, c, Sheet.PROP_COMMENT,
                                    new Object[] {gone.comment, gone.liveThread()}, null, null, null, null));
                        }
                        if (gone != null && gone.link != null) {
                            notes.add(new Change(PROPERTY, other, r, c, Sheet.PROP_LINK, gone.link, null, null, null, null));
                        }
                    }
                }
            }
        }
        step.addAll(notes);
        int kind = rows ? (insert ? INSERT_ROWS : REMOVE_ROWS) : (insert ? INSERT_COLUMNS : REMOVE_COLUMNS);
        step.add(new Change(kind, s, rows ? at : 0, rows ? 0 : at, count, null, null, null, null, saved));
        touched.clear();
        bookSaved = false;
    }

    // the defined names, tables, rules and sparklines of the workbook before a change to them
    void book(Workbook w) {
        if (step == null || bookSaved) {
            return;
        }
        bookSaved = true;
        step.add(new Change(BOOK, null, 0, 0, 0, new Object[] {w, w.bookState()}, null, null, null, null));
    }

    // The charts of a sheet before a change to them, or before rows or columns move under
    // them. Recorded ahead of the structural change in the same step, so undo restores the
    // list last, after re-inserting the rows has moved the charts once more.
    void charts(Sheet s) {
        charts(s, false);
    }

    // `always` for a change to the charts themselves; a structural change records them only
    // on a sheet that has had a chart, so a sheet with none pays nothing for the feature
    void charts(Sheet s, boolean always) {
        if (step == null || !always && !s.chartsEverSet()) {
            return;
        }
        step.add(new Change(CHARTS, s, 0, 0, 0, s.floatingObjects(), null, null, null, null));
    }

    // a column's width before a change to it, or before the column is removed: recorded
    // ahead of the removal, so undo puts the column back first and then its width
    // the merged regions before a change to them
    void merges(Sheet s) {
        if (step == null) {
            return;
        }
        step.add(new Change(MERGES, s, 0, 0, 0, s.mergesCopy(), null, null, null, null));
    }

    // a sheet's name before a rename
    void sheetName(Sheet s) {
        if (step == null) {
            return;
        }
        bookSaved = false;
        step.add(new Change(SHEET_NAME, s, 0, 0, 0, s.getName(), null, null, null, null));
    }

    // a sheet about to be added
    void sheetAdded(Sheet s) {
        if (step != null) {
            bookSaved = false;
            step.add(new Change(SHEET_ADDED, s, 0, 0, 0, null, null, null, null, null));
        }
    }

    // a sheet about to be taken out by undoing its addition
    void sheetRemoved(Sheet s, int at) {
        if (step != null) {
            bookSaved = false;
            step.add(new Change(SHEET_REMOVED, s, at, 0, 0, null, null, null, null, null));
        }
    }

    // a sheet moved from one place to another
    void sheetMove(Sheet s, int from, int to) {
        if (step == null) {
            return;
        }
        step.add(new Change(SHEET_MOVE, s, from, to, 0, null, null, null, null, null));
    }

    // a row or column (the other is -1) and whether it was hidden before
    void hidden(Sheet s, int row, int column, boolean was) {
        if (step == null) {
            return;
        }
        step.add(new Change(HIDDEN, s, row, column, 0, Boolean.valueOf(was), null, null, null, null));
    }

    // a sheet property before a change: `index` and `column` are the row and cell it is on, if any;
    // `count` holds the kind
    void property(Sheet s, int kind, int index, int column, Object was) {
        if (step == null) {
            return;
        }
        step.add(new Change(PROPERTY, s, index, column, kind, was, null, null, null, null));
    }

    // a row or column style (the other index is -1) as {number format id, style id} before a
    // change; null when it had none
    void lineStyle(Sheet s, int row, int column, int[] was) {
        if (step == null) {
            return;
        }
        step.add(new Change(LINE_STYLE, s, row, column, 0, was, null, null, null, null));
    }

    void width(Sheet s, int column) {
        if (step == null) {
            return;
        }
        step.add(new Change(WIDTH, s, 0, column, 0, Double.valueOf(s.getColumnWidth(column)), null, null, null, null));
    }

    private void replay(List<Change> s) {
        beginGroup();
        try {
            for (int i = s.size() - 1; i >= 0; i--) {
                apply(s.get(i));
            }
        } finally {
            endGroup();
        }
    }

    private void apply(Change ch) {
        switch (ch.kind) {
            case INSERT_ROWS:
                ch.sheet.removeRows(ch.row, ch.count);
                break;
            case INSERT_COLUMNS:
                ch.sheet.removeColumns(ch.col, ch.count);
                break;
            case REMOVE_ROWS:
                ch.sheet.insertRows(ch.row, ch.count);
                restoreAll(ch.cells);
                break;
            case REMOVE_COLUMNS:
                ch.sheet.insertColumns(ch.col, ch.count);
                restoreAll(ch.cells);
                break;
            case HIDDEN:
                if (ch.value instanceof Boolean) {
                    boolean h = ((Boolean) ch.value).booleanValue();
                    if (ch.row >= 0) {
                        ch.sheet.setRowHidden(ch.row, h);
                    } else {
                        ch.sheet.setColumnHidden(ch.col, h);
                    }
                }
                break;
            case PROPERTY:
                ch.sheet.restoreProperty(ch.count, ch.row, ch.col, ch.value);
                break;
            case LINE_STYLE:
                ch.sheet.restoreLineStyle(ch.row, ch.col, ch.value instanceof int[] ? (int[]) ch.value : null);
                break;
            case WIDTH:
                if (ch.value instanceof Double) {
                    ch.sheet.setColumnWidth(ch.col, ((Double) ch.value).doubleValue());
                }
                break;
            case SHEET_NAME:
                if (ch.value instanceof String) {
                    Workbook w = ch.sheet.getWorkbook();
                    int at = w.indexOf(ch.sheet);
                    Sheet named = w.getSheet((String) ch.value);
                    if (at >= 0 && (named == null || named == ch.sheet)) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                        w.renameSheet(at, (String) ch.value);
                    }
                }
                break;
            case SHEET_ADDED:
                ch.sheet.getWorkbook().restoreSheet(this, ch.sheet, 0, false);
                break;
            case SHEET_REMOVED:
                ch.sheet.getWorkbook().restoreSheet(this, ch.sheet, ch.row, true);
                break;
            case SHEET_MOVE:
                Workbook book = ch.sheet.getWorkbook();
                if (book.indexOf(ch.sheet) == ch.col) {
                    book.moveSheet(ch.col, ch.row);
                }
                break;
            case MERGES:
                if (ch.value instanceof List) {
                    ch.sheet.restoreMerges((List<?>) ch.value);
                }
                break;
            case BOOK:
                Object[] was = (Object[]) ch.value;
                Workbook of = (Workbook) was[0];
                book(of);
                of.restoreBook(was[1]);
                break;
            case ROW_COUNT:
                ch.sheet.restoreRowCount(ch.count);
                break;
            case ARRAY:
                if (ch.value instanceof int[]) {
                    ch.sheet.getWorkbook().restoreArray(ch.sheet, ch.row, ch.col, (int[]) ch.value);
                }
                break;
            case CHARTS:
                if (ch.value instanceof List) {
                    ch.sheet.restoreCharts((List<?>) ch.value);
                }
                break;
            default:
                restore(ch);
                break;
        }
    }

    private void restoreAll(List<Change> cells) {
        for (Change c : cells) {
            String now = c.sheet.getCellFormula(c.row, c.col);
            if (c.formula == null || !c.formula.equals(now)) {
                restore(c);
            }
        }
    }

    private static void restore(Change c) {
        Object[] now = hold(c.sheet.cell(c.row, c.col));
        if (c.held != null && c.formula != null) {
            if (!sameHeld(c.held, now)) {
                c.sheet.restoreUnread(c.row, c.col, (String) c.held[0], Boolean.TRUE.equals(c.held[1]), c.held[2]);
            }
            restoreLook(c);
            return;
        }
        boolean runs = !sameHeld(c.held, now);
        String formula = c.sheet.getCellFormula(c.row, c.col);
        Object own = formula == null ? ownValue(c.sheet, c.row, c.col) : null;
        if (c.formula != null) {
            if (!c.formula.equals(formula)) {
                c.sheet.setCellFormula(c.row, c.col, c.formula);
            }
            c.sheet.evaluateAs(c.row, c.col, c.array, c.implicit);
        } else if (runs || formula != null || (c.value == null ? own != null : !c.value.equals(own))) {
            c.sheet.setCellValue(c.row, c.col, c.value);
            Cell cell = c.sheet.cell(c.row, c.col);
            if (c.held != null && cell != null && c.value instanceof String) {
                cell.rich = (String) c.held[0];
                cell.richText = (String) c.value;
            }
        }
        restoreLook(c);
    }

    private static void restoreLook(Change c) {
        if (!c.format.equals(c.sheet.getCellFormat(c.row, c.col))) {
            c.sheet.setCellFormat(c.row, c.col, c.format);
        }
        // no edit when it has the style: two that are equal may differ in the file
        c.sheet.setCellStyle(c.row, c.col, c.style);
        if (c.absent) {
            c.sheet.dropEmpty(c.row, c.col);
        }
    }
}
