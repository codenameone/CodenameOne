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

import com.codename1.ui.Display;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.table.AbstractTableModel;
import com.codename1.ui.table.GridColumn;
import com.codename1.ui.table.GridFormatter;
import com.codename1.ui.util.EventDispatcher;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// One sheet of a [Workbook]: a grid of cells with no fixed size, each empty or holding a
/// number, text, a logical value, an error or a formula.
///
/// #### Two ways to address a cell
///
/// The methods named `...Cell...` address the sheet the way a formula does: row 0, column 0
/// is `A1`, whatever the sheet is used for. The [com.codename1.ui.table.TableModel] methods
/// address the *data*: when [#setHeaderRow(boolean)] is on, the first row of the sheet is
/// the column names and model row 0 is the row under it.
///
/// #### Values
///
/// A cell's value is a `Double`, a `String`, a `Boolean`, a [CellError], a `java.util.Date`
/// for a number whose format shows a date, or null for an empty cell. The value of a formula
/// is what it calculates to; [#getCellFormula(int, int)] answers the formula itself.
///
/// A `String` passed to [#setValueAt(int, int, Object)] is read as if it had been typed into
/// a spreadsheet: `=A1*2` is a formula, `12.5` a number, `45%` a number shown as a
/// percentage, `2024-03-01` a date, `TRUE` a logical value, and `'12` the text 12.
/// [#setCellValue(int, int, Object)] stores what it is given, so a `String` stays text.
public final class Sheet extends AbstractTableModel {
    /// The width in millimetres of one character of the width unit spreadsheets use for
    /// columns: a digit of the default font at 96 dots per inch.
    static final float MM_PER_CHARACTER = 1.85f;
    /// The width, in characters, of a column no file sized: the default of
    /// spreadsheet files, measured in the digit zero as they measure it.
    static final double DEFAULT_COLUMN_CHARACTERS = 8.43;


    private final Workbook workbook;
    private String name;
    private boolean gridLines = true;
    private boolean formulasShown;
    private final ArrayList<Cell[]> rows = new ArrayList<Cell[]>();
    private final EventDispatcher dispatcher = new EventDispatcher();
    private final ArrayList<int[]> merges = new ArrayList<int[]>();
    private final HashMap<Integer, Double> columnWidths = new HashMap<Integer, Double>();
    private LineSet hiddenRows = new LineSet();
    private LineSet hiddenColumns = new LineSet();
    /// "hidden" or "veryHidden" as the file had the whole sheet, null for one shown.
    String fileState;
    // what the history last copied of the sheet's own names: see Workbook.bookState
    Object[] savedNames;
    private final HashMap<Integer, Integer> outlineLevels = new HashMap<Integer, Integer>();
    private int usedColumns;
    private List<SheetChart> charts = new ArrayList<SheetChart>();
    private List<SheetSparkline> sparklines = new ArrayList<SheetSparkline>();
    private List<SheetPicture> pictures = new ArrayList<SheetPicture>();
    private List<TableDefinition> tables = new ArrayList<TableDefinition>();
    private boolean chartsTouched;
    private List<ConditionalFormat> conditionals = new ArrayList<ConditionalFormat>();
    private List<DataValidation> validations = new ArrayList<DataValidation>();
    private ValidationListener validationListener;

    /// Told when a typed entry is refused by a data validation rule.
    public interface ValidationListener {
        /// An entry was refused and not written.
        ///
        /// #### Parameters
        ///
        /// - `sheet`: the sheet
        /// - `row`: the cell's row
        /// - `column`: the cell's column
        /// - `message`: why, to show the person who typed it
        void refused(Sheet sheet, int row, int column, String message);
    }
    private boolean headerRow;
    private boolean editable = true;
    private int frozenRows;
    private int frozenColumns;
    private int tabColor = -1;
    private boolean protectedSheet;

    /// The attributes of the `sheetProtection` element the sheet was read with, as name/value
    /// pairs -- the password hash, salt, spin count and algorithm and the per-action locks --
    /// written back verbatim so a save keeps the protection the file had. Null when the sheet
    /// was not read with one, or once its protection was changed.
    String[] protectionAttributes;

    /// The attributes of a `tabColor` element that names its colour by theme or palette index
    /// rather than rgb, as name/value pairs, written back verbatim while the tab colour is
    /// not changed. Null when the sheet was not read with one.
    String[] tabColorAttributes;
    /// The attributes of the `outlinePr` and `pageSetUpPr` elements the sheet was read with,
    /// as name/value pairs (how its outline sums up and whether it prints fitted to pages),
    /// written back as they were. Null when the sheet was not read with one.
    String[] outlinePrAttributes;
    String[] pageSetUpPrAttributes;
    /// The `sheetPr` attributes the sheet was read with that stay true whatever it holds (its
    /// VBA code name, whether it is published), as name/value pairs. Null when there were none.
    String[] sheetPrAttributes;
    /// The attributes of a split (not frozen) `pane` the sheet was read with, as name/value
    /// pairs, written back while no panes are frozen. Null when there was none.
    String[] splitPaneAttributes;
    private final HashMap<Integer, Double> rowHeights = new HashMap<Integer, Double>();
    // a row's own style, as Excel keeps it on the row element: {number format id, style id}
    private final HashMap<Integer, int[]> rowStyles = new HashMap<Integer, int[]>();
    // column styles as Excel keeps them, in spans that may run to the last column:
    // {first column, last column, number format id, style id}, sorted and never overlapping
    private final ArrayList<int[]> columnStyles = new ArrayList<int[]>();

    Sheet(Workbook workbook, String name) {
        this.workbook = workbook;
        this.name = name;
    }

    // the names this sheet defines for its own formulas, which hide a workbook name of the
    // same spelling there: kept on the sheet so a move, an insert or a removal of sheets
    // takes them along, and Excel's localSheetId is worked out only when a file is written
    final ArrayList<String> localNames = new ArrayList<String>();
    final HashMap<String, Node> localNodes = new HashMap<String, Node>();
    final HashMap<String, String> localFormulas = new HashMap<String, String>();
    // of the local names, those an OpenDocument file declared as table:named-expression though
    // they name plain cells, and the base cell of those kept as unread OpenDocument text
    final java.util.HashSet<String> odsNamedExpressions = new java.util.HashSet<String>();
    final HashMap<String, String> odsNameBase = new HashMap<String, String>();
    final java.util.HashSet<String> odsNameText = new java.util.HashSet<String>();

    /// Defines a name only this sheet's formulas can use; within this sheet it takes the
    /// place of a workbook name of the same spelling ([Workbook#setDefinedName(String, String)]).
    ///
    /// #### Parameters
    ///
    /// - `name`: the name; replaces this sheet's definition of the same name, ignoring case
    ///
    /// - `formula`: what the name stands for; null removes it. A reference without a sheet
    ///   name is a reference to this sheet.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the name or the formula cannot be read
    public void setDefinedName(String name, String formula) {
        workbook.setLocalName(this, name, formula);
    }

    /// What a name this sheet defines stands for.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name, ignoring case
    ///
    /// #### Returns
    ///
    /// the formula without a leading `=`, or null when this sheet does not define it
    public String getDefinedName(String name) {
        return localFormulas.get(FormulaParser.asciiUpper(name));
    }

    /// The names this sheet defines, in the order they were defined.
    ///
    /// #### Returns
    ///
    /// a new array
    public String[] getDefinedNames() {
        return localNames.toArray(new String[localNames.size()]);
    }

    /// The name of the sheet, which formulas on other sheets refer to it by.
    ///
    /// #### Returns
    ///
    /// the name
    public String getName() {
        return name;
    }

    /// The workbook the sheet is part of.
    ///
    /// #### Returns
    ///
    /// the workbook
    public Workbook getWorkbook() {
        return workbook;
    }

    // ------------------------------------------------------------------ storage

    void rename(String name) {
        this.name = name;
    }

    Cell cell(int row, int col) {
        if (row < 0 || row >= rows.size() || col < 0) {
            return null;
        }
        Cell[] cells = rows.get(row);
        return cells == null || col >= cells.length ? null : cells[col];
    }

    Cell[] rowCells(int row) {
        return row < 0 || row >= rows.size() ? null : rows.get(row);
    }

    int usedRows() {
        return rows.size();
    }

    int usedColumns() {
        return usedColumns;
    }

    Cell ensure(int row, int col) {
        if (row < 0 || col < 0 || row > Node.MAX_ROW || col > Node.MAX_COL) {
            throw new IllegalArgumentException("No such cell: row " + row + ", column " + col);
        }
        if (rows.size() <= row) {
            // The rows above a cell far down take room too, though they hold nothing: a
            // reference each, an eighth of what a cell takes.
            workbook.allocated((row + 1 - rows.size() + 7) / 8);
        }
        while (rows.size() <= row) {
            rows.add(null);
        }
        Cell[] cells = rows.get(row);
        if (cells == null || cells.length <= col) {
            int size = cells == null ? Math.max(col + 1, Math.min(usedColumns, 64)) : Math.max(col + 1, cells.length * 2);
            workbook.allocated(size - (cells == null ? 0 : cells.length));
            Cell[] grown = new Cell[size];
            if (cells != null) {
                System.arraycopy(cells, 0, grown, 0, cells.length);
            }
            cells = grown;
            rows.set(row, cells);
        }
        Cell c = cells[col];
        if (c == null) {
            c = new Cell(this, row, col);
            // a cell typed into a styled row takes the row's style, else its column's, as in
            // Excel; a file reader overwrites both with what the cell itself was written with
            int[] inherited = inheritedStyle(row, col);
            if (inherited != null) {
                c.format = inherited[0];
                c.style = inherited[1];
            }
            cells[col] = c;
        }
        if (col >= usedColumns) {
            usedColumns = col + 1;
        }
        return c;
    }

    /// Puts a value into a cell without telling anyone: what the file readers and the
    /// copies from a grid use. A date becomes a day number with a date format.
    void store(int row, int col, Object value) {
        if (value == null) {
            Cell old = cell(row, col);
            if (old != null) {
                old.rich = null;
                dissolveArray(old);
                old.value = null;
                clearFormula(old);
            }
            return;
        }
        Cell c = ensure(row, col);
        c.rich = null;
        dissolveArray(c);
        clearFormula(c);
        if (value instanceof Date) {
            double serial = workbook.toSerial((Date) value);
            c.value = Double.valueOf(serial);
            if (!workbook.format(c.format).isDate()) {
                c.format = workbook.formatId(serial == Math.floor(serial) ? "yyyy-mm-dd" : "yyyy-mm-dd hh:mm:ss");
            }
        } else if (value instanceof Double) {
            double d = ((Double) value).doubleValue();
            // a spreadsheet has no NaN or infinity: every file writes them as #NUM!, so the
            // cell holds that error from the start rather than a number that acts as one
            c.value = Double.isNaN(d) || Double.isInfinite(d) ? CellError.NUM : value;
        } else if (value instanceof Float) {
            // 1.1f widened is 1.100000023841858: the number meant is the one it prints as
            double d = Double.parseDouble(value.toString());
            c.value = Double.isNaN(d) || Double.isInfinite(d) ? CellError.NUM : Double.valueOf(d);
        } else if (value instanceof Number) {
            double d = ((Number) value).doubleValue();
            c.value = Double.isNaN(d) || Double.isInfinite(d) ? CellError.NUM : Double.valueOf(d);
        } else if (value instanceof Boolean || value instanceof String || value instanceof CellError) {
            c.value = value;
        } else {
            c.value = value.toString();
        }
    }

    /// An edit of a cell an array formula of several cells fills, or of the cell holding it,
    /// ends the array, which Excel would refuse to edit in part. Replacing or clearing the
    /// formula clears the cells it filled, as in Excel; editing one of the filled cells leaves
    /// the formula in its own cell only and the other cells holding the values they showed.
    private void dissolveArray(Cell c) {
        if (c.isArrayMember() && c.arrayAnchor.dynamic) {
            // a cell a formula's result spilled into: the result no longer fits, and the
            // formula answers #SPILL! until the cell is emptied again
            Cell anchor = c.arrayAnchor;
            // it is being written to, and stays
            c.filler = false;
            workbook.unspill(anchor);
            anchor.state = Cell.DIRTY;
            workbook.cellChanged(this, anchor.row, anchor.col);
        } else if (c.formula != null && c.dynamic) {
            workbook.unspill(c);
        } else if (c.isArrayMember()) {
            dissolve(c.arrayAnchor, false);
        } else if (c.formula != null && c.arrayFormula && c.arrayRows * c.arrayCols > 1) {
            dissolve(c, true);
        }
    }

    private void dissolve(Cell anchor, boolean clear) {
        int rows = anchor.arrayRows;
        int cols = anchor.arrayCols;
        anchor.arrayRows = 1;
        anchor.arrayCols = 1;
        for (int r = 0; r < rows; r++) {
            for (int k = 0; k < cols; k++) {
                Cell m = r == 0 && k == 0 ? null : cell(anchor.row + r, anchor.col + k);
                if (m == null || m.arrayAnchor != anchor) { //NOPMD CompareObjectsWithEquals - a cell is an identity
                    continue;
                }
                m.arrayAnchor = null;
                if (clear) {
                    m.value = null;
                    workbook.cellChanged(this, m.row, m.col);
                }
            }
        }
    }

    // What undoing an insertion or removal of rows or columns has to put back besides the cells,
    // recorded ahead of the change so that it is put back after it. Called once the change is
    // known to go ahead: a step recorded for a refused one would undo what never happened.
    private void recordStructure(WorkbookHistory history, boolean byRow, int at, int count, boolean insert) {
        if (history == null) {
            return;
        }
        history.book(workbook);
        history.charts(this);
        if (!conditionals.isEmpty()) {
            history.property(this, PROP_CONDITIONAL, -1, -1, conditionals);
        }
        if (!validations.isEmpty()) {
            history.property(this, PROP_VALIDATION, -1, -1, validations);
        }
        // what a removal takes, and what an insertion pushes past the edge of the sheet
        int max = byRow ? Node.MAX_ROW : Node.MAX_COL;
        int first = insert ? Math.max(at, max - count + 1) : at;
        int last = insert ? max : at + count - 1;
        LineSet hidden = byRow ? hiddenRows : hiddenColumns;
        if (!hidden.isEmpty()) {
            history.property(this, PROP_HIDDEN, byRow ? 0 : 1, -1, hidden.copy());
        }
        if (byRow) {
            for (Map.Entry<Integer, Double> e : rowHeights.entrySet()) {
                int h = e.getKey().intValue();
                if (h >= first && h <= last) {
                    history.property(this, PROP_ROW_HEIGHT, h, -1, e.getValue());
                }
            }
            for (Map.Entry<Integer, Integer> e : outlineLevels.entrySet()) {
                int h = e.getKey().intValue();
                if (h >= first && h <= last) {
                    history.property(this, PROP_OUTLINE, h, -1, e.getValue());
                }
            }
            for (Map.Entry<Integer, int[]> e : rowStyles.entrySet()) {
                int h = e.getKey().intValue();
                if (h >= first && h <= last) {
                    history.lineStyle(this, h, -1, e.getValue());
                }
            }
        } else {
            for (Integer c : columnWidths.keySet()) {
                if (c.intValue() >= first && c.intValue() <= last) {
                    history.width(this, c.intValue());
                }
            }
            for (int[] s : columnStyles) {
                for (int c = Math.max(s[0], first); c <= Math.min(s[1], last); c++) {
                    history.lineStyle(this, -1, c, new int[] {s[2], s[3]});
                }
            }
        }
        for (Cell c : crossed(byRow, at, count, insert)) {
            if (!c.dynamic) {
                history.array(c);
            }
        }
        history.structure(this, byRow, at, count, insert);
    }

    // takes away a cell only a spill needed, unless it was given something of its own since
    void dropFiller(Cell c) {
        int[] inherited = inheritedStyle(c.row, c.col);
        if (c.value == null && c.formulaText == null && c.comment == null && c.link == null
                && c.format == (inherited == null ? 0 : inherited[0])
                && c.style == (inherited == null ? 0 : inherited[1])) {
            rowCells(c.row)[c.col] = null;
        }
        c.filler = false;
    }

    // takes away a cell that undo has left with nothing in it but the looks of its row or column
    void dropEmpty(int row, int column) {
        Cell c = cell(row, column);
        if (c != null && c.isArrayMember()) {
            // a spill still fills it, and takes it along
            c.filler = c.arrayAnchor.dynamic;
        } else if (c != null && c.value == null && c.formulaText == null && c.comment == null && c.link == null
                && !c.dynamic) {
            rowCells(row)[column] = null;
            fire(row, column);
        }
    }

    /// Ends every array formula of several cells that an insertion or removal of rows or
    /// columns would cut through, keeping the values its cells show; one moved whole stays. The
    /// cells a formula's result spilled into are emptied, for it to spill anew where it then is.
    private void dissolveCrossed(boolean byRow, int at, int count, boolean insert) {
        for (Cell c : crossed(byRow, at, count, insert)) {
            if (c.dynamic) {
                workbook.unspill(c);
            } else {
                dissolve(c, false);
            }
        }
    }

    private ArrayList<Cell> crossed(boolean byRow, int at, int count, boolean insert) {
        ArrayList<Cell> out = new ArrayList<Cell>();
        for (int r = 0; r < usedRows(); r++) {
            Cell[] cells = rowCells(r);
            if (cells == null) {
                continue;
            }
            for (Cell c : cells) {
                if (c == null || c.formula == null || !c.arrayFormula && !c.dynamic
                        || c.arrayRows * c.arrayCols <= 1) {
                    continue;
                }
                int first = byRow ? c.row : c.col;
                int last = first + (byRow ? c.arrayRows : c.arrayCols) - 1;
                if (insert ? at > first && at <= last : at <= last && at + count - 1 >= first) {
                    out.add(c);
                }
            }
        }
        return out;
    }

    // Sets whether a cell's formula is an array formula of one cell, and whether it takes the one
    // value of a range in its own row or column, as a file's do that no new one does.
    void evaluateAs(int row, int column, boolean array, boolean implicit) {
        Cell c = cell(row, column);
        if (c == null || c.formula == null || c.isArrayMember() || c.arrayFormula == array && c.implicit == implicit) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                // undo of the same formula set again changes nothing but this
                history.cell(this, row, column);
            }
            workbook.unspill(c);
            c.arrayFormula = array;
            c.implicit = implicit;
            c.spreadsKnown = false;
            c.state = Cell.DIRTY;
            workbook.cellChanged(this, row, column);
            if (!array && workbook.mayFill(c.formula, this, 0)) {
                workbook.awaitSpill(c);
            }
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    private static void clearFormula(Cell c) {
        c.formula = null;
        c.formulaText = null;
        c.refs = null;
        c.odsSyntax = false;
        c.alwaysDirty = false;
        c.arrayFormula = false;
        c.implicit = false;
        c.spreadsKnown = false;
        c.arrayAnchor = null;
        c.arrayRows = 1;
        c.arrayCols = 1;
        c.dynamic = false;
        c.keepsCached = false;
        c.circular = false;
        c.state = Cell.CLEAN;
        if (c.autoFormat) {
            // the date format =TODAY() brought would turn the 5 typed over it into a date
            c.autoFormat = false;
            c.format = 0;
        }
    }

    /// What a formula read from a file is counted as against the cell limit. A formula cell
    /// holds its text and a tree of it, measured at about eight times what a number takes,
    /// and more for a long formula.
    static long formulaCost(int length) {
        return 8 + length / 8;
    }

    /// Puts a formula read from a file into a cell, with the value the file stored for it.
    /// A formula that cannot be read keeps its text and that value, and is written back as
    /// it came.
    void loadFormula(int row, int col, String text, boolean ods, Object cached, boolean hasCached,
            boolean array) {
        Cell c = ensure(row, col);
        workbook.allocated(formulaCost(text.length()));
        storeRaw(row, col, cached);
        c.arrayFormula = array;
        c.spreadsKnown = false;
        c.arrayAnchor = null;
        c.arrayRows = 1;
        c.arrayCols = 1;
        c.dynamic = false;
        try {
            c.formula = FormulaParser.parse(text, ods);
            c.formulaText = FormulaParser.display(c.formula);
            c.state = hasCached ? Cell.CLEAN : Cell.DIRTY;
            c.keepsCached = hasCached && Workbook.callsUnknown(c.formula, 0);
            workbook.formulaSet(c);
        } catch (FormulaSyntaxException e) {
            c.formula = null;
            c.formulaText = text;
            c.odsSyntax = ods;
            c.state = Cell.CLEAN;
        }
    }

    /// Puts a formula a file reader has already parsed -- one cell of a shared formula --
    /// into a cell.
    void loadFormula(int row, int col, Node node, Object cached, boolean hasCached, boolean array) {
        Cell c = ensure(row, col);
        storeRaw(row, col, cached);
        c.arrayFormula = array;
        c.spreadsKnown = false;
        c.arrayAnchor = null;
        c.arrayRows = 1;
        c.arrayCols = 1;
        c.dynamic = false;
        c.formula = node;
        c.formulaText = FormulaParser.display(node);
        workbook.allocated(formulaCost(c.formulaText.length()));
        c.state = hasCached ? Cell.CLEAN : Cell.DIRTY;
        c.keepsCached = hasCached && Workbook.callsUnknown(node, 0);
        workbook.formulaSet(c);
    }

    /// Puts a value into a cell exactly as it is given, whatever its class: a file reader
    /// leaves a marker here that it replaces when it has read the rest of the file.
    void storeRaw(int row, int col, Object value) {
        Cell c = ensure(row, col);
        c.rich = null;
        dissolveArray(c);
        clearFormula(c);
        c.value = value;
    }

    // ------------------------------------------------------------------ cells

    /// The value of a cell.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet, 0 for the first
    ///
    /// - `column`: the column of the sheet, 0 for `A`
    ///
    /// #### Returns
    ///
    /// a `Double`, `String`, `Boolean`, [CellError] or `Date`, or null for an empty cell
    public Object getCellValue(int row, int column) {
        workbook.settleSpills(this, row, column);
        Cell c = cell(row, column);
        if (c == null) {
            return null;
        }
        Object v = workbook.valueOf(c);
        if (v instanceof Double && c.format != 0) {
            CellFormat f = workbook.format(c.format);
            if (f.isDate() && !f.isTimeOnly()) {
                double d = ((Double) v).doubleValue();
                if (d >= 0) {
                    return DateUtil.toDate(d, workbook.isDate1904());
                }
            }
        }
        return v;
    }

    /// The value of a cell named the way a formula names it.
    ///
    /// #### Parameters
    ///
    /// - `address`: an address such as `B7`
    ///
    /// #### Returns
    ///
    /// the value, see [#getCellValue(int, int)]
    public Object getCellValue(String address) {
        int[] rc = address(address);
        return getCellValue(rc[0], rc[1]);
    }

    /// Stores a value in a cell, replacing a formula it held, and recalculates what depends
    /// on it.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `column`: the column of the sheet
    ///
    /// - `value`: a `Number`, `String`, `Boolean`, `Date` or [CellError]; null empties the
    ///   cell. A `String` is stored as text even when it looks like a number or a formula.
    public void setCellValue(int row, int column, Object value) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.cell(this, row, column);
            }
            store(row, column, value);
            workbook.cellChanged(this, row, column);
    
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// Stores a value in a cell named the way a formula names it.
    ///
    /// #### Parameters
    ///
    /// - `address`: an address such as `B7`
    ///
    /// - `value`: the value, see [#setCellValue(int, int, Object)]
    public void setCellValue(String address, Object value) {
        int[] rc = address(address);
        setCellValue(rc[0], rc[1], value);
    }

    /// The formula of a cell.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `column`: the column of the sheet
    ///
    /// #### Returns
    ///
    /// the formula with its leading `=`, or null when the cell holds no formula
    public String getCellFormula(int row, int column) {
        Cell c = cell(row, column);
        return c == null || c.formulaText == null ? null : "=" + c.formulaText;
    }

    /// Puts a formula into a cell and recalculates what depends on it.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `column`: the column of the sheet
    ///
    /// - `formula`: a formula in Excel's syntax, with or without the leading `=`
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the formula cannot be read
    public void setCellFormula(int row, int column, String formula) {
        if (formula == null) {
            setCellValue(row, column, null);
            return;
        }
        String text = formula.startsWith("=") ? formula.substring(1) : formula;
        Node node;
        try {
            node = FormulaParser.parse(text, false);
        } catch (FormulaSyntaxException e) {
            throw new IllegalArgumentException(e.getMessage()); //NOPMD PreserveStackTrace - the device library has no constructor that takes a cause
        }
        putFormula(row, column, text, node);
    }

    /// The format a formula typed into a cell with none gives it, as a spreadsheet does for
    /// the functions that make a date: `=TODAY()` shows a date and not the number of a day.
    private void formatOfTyped(Cell c, Node node) {
        if (node.kind != Node.FUNC || !(node.value instanceof String) || !workbook.format(c.format).isGeneral()) {
            return;
        }
        String name = (String) node.value;
        if ("DATE".equalsIgnoreCase(name) || "TODAY".equalsIgnoreCase(name)) {
            c.format = workbook.formatId("yyyy-mm-dd");
            c.autoFormat = true;
        } else if ("NOW".equalsIgnoreCase(name)) {
            c.format = workbook.formatId("yyyy-mm-dd hh:mm:ss");
            c.autoFormat = true;
        } else if ("TIME".equalsIgnoreCase(name)) {
            c.format = workbook.formatId("hh:mm:ss");
            c.autoFormat = true;
        }
    }

    /// Puts a formula into a cell named the way a formula names it.
    ///
    /// #### Parameters
    ///
    /// - `address`: an address such as `B7`
    ///
    /// - `formula`: the formula, see [#setCellFormula(int, int, String)]
    public void setCellFormula(String address, String formula) {
        int[] rc = address(address);
        setCellFormula(rc[0], rc[1], formula);
    }

    private void putFormula(int row, int column, String text, Node node) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.cell(this, row, column);
            }
            Cell c = ensure(row, column);
            boolean spilled = c.dynamic;
            dissolveArray(c);
            clearFormula(c);
            c.formula = node;
            c.formulaText = text;
            c.state = Cell.DIRTY;
            formatOfTyped(c, node);
            workbook.formulaSet(c);
            workbook.cellChanged(this, row, column);
            if (spilled) {
                // the cells the old result filled were emptied; the new one fills them now,
                // since asking one of them no longer reaches this formula
                workbook.valueOf(c);
            } else if (workbook.mayFill(node, this, 0)) {
                workbook.awaitSpill(c);
            }
    
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// The text a cell shows: its value in its number format.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `column`: the column of the sheet
    ///
    /// #### Returns
    ///
    /// the text, empty for an empty cell
    public String getCellText(int row, int column) {
        workbook.settleSpills(this, row, column);
        Cell c = cell(row, column);
        if (c == null) {
            return "";
        }
        return workbook.format(c.format).format(workbook.valueOf(c), workbook.isDate1904());
    }

    /// The colour the number format draws a cell's value in, `[Red]` for a negative, as
    /// 0xRRGGBB; -1 where it names none.
    int formatColor(int row, int column) {
        Cell c = cell(row, column);
        return c == null || c.format == 0 ? -1 : workbook.format(c.format).color(workbook.valueOf(c));
    }

    /// The number format of a cell.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `column`: the column of the sheet
    ///
    /// #### Returns
    ///
    /// a format code such as `#,##0.00`, `General` when the cell has none
    public String getCellFormat(int row, int column) {
        Cell c = cell(row, column);
        if (c == null) {
            int[] inherited = inheritedStyle(row, column);
            return workbook.format(inherited == null ? 0 : inherited[0]).code();
        }
        return workbook.format(c.format).code();
    }

    /// Sets the number format of a cell: how its value is shown, and for a number whether
    /// it is a date.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `column`: the column of the sheet
    ///
    /// - `format`: a format code in Excel's syntax, such as `0.0%` or `d mmm yyyy`; null for
    ///   none
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a format code no file can hold: more than four sections, or a quote, bracket or escape left open
    public void setCellFormat(int row, int column, String format) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.cell(this, row, column);
            }
            CellFormat.check(format);
            Cell c = ensure(row, column);
            c.format = workbook.formatId(format);
            c.autoFormat = false;
            fire(row, column);
            workbook.styleChanged(this, row, column);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// The style of a cell: its font decoration, colours, alignment and wrapping.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `column`: the column of the sheet
    ///
    /// #### Returns
    ///
    /// the cell's style, `CellStyle.DEFAULT` when it has none; never null
    public CellStyle getCellStyle(int row, int column) {
        Cell c = cell(row, column);
        if (c == null) {
            int[] inherited = inheritedStyle(row, column);
            return workbook.style(inherited == null ? 0 : inherited[1]);
        }
        return workbook.style(c.style);
    }

    /// Sets the style of a cell. The change is a step of the workbook's history, and the
    /// listeners hear of it as an edit of the cell.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `column`: the column of the sheet
    ///
    /// - `style`: the new style; null for `CellStyle.DEFAULT`
    public void setCellStyle(int row, int column, CellStyle style) {
        int id = workbook.styleId(style);
        Cell existing = cell(row, column);
        int[] inherited = existing == null ? inheritedStyle(row, column) : null;
        if ((existing != null ? existing.style : inherited == null ? 0 : inherited[1]) == id) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.cell(this, row, column);
            }
            ensure(row, column).style = id;
            fire(row, column);
            workbook.styleChanged(this, row, column);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    void storeStyle(int row, int col, CellStyle style) {
        ensure(row, col).style = workbook.styleId(style);
    }

    void storeFormat(int row, int col, int format) {
        ensure(row, col).format = format;
    }

    // ------------------------------------------------------------------ row and column styles

    /// What an empty cell shows and a new cell starts with: the row's style when the row has
    /// one, else the column's, as {number format id, style id}; null when neither has one.
    int[] inheritedStyle(int row, int col) {
        int[] r = rowStyles.isEmpty() ? null : rowStyles.get(Integer.valueOf(row));
        return r != null ? r : columnStyle(col);
    }

    // the name the sheet had in the XLSX file it was read from, null for any other
    String xlsxReadName;

    // whether a cell with nothing in it is there to look unlike its row or column
    boolean standsOut(Cell c, int row) {
        int[] inherited = c == null ? null : inheritedStyle(row, c.col);
        return inherited != null && (c.format != inherited[0] || c.style != inherited[1]);
    }

    /// The row's own style as {number format id, style id}, or null.
    int[] rowStyle(int row) {
        return rowStyles.get(Integer.valueOf(row));
    }

    /// One past the last row with a style of its own.
    int rowStyleExtent() {
        int last = 0;
        for (Integer r : rowStyles.keySet()) {
            last = Math.max(last, r.intValue() + 1);
        }
        return last;
    }

    /// The column's style as {number format id, style id}, or null.
    int[] columnStyle(int col) {
        // the spans are in column order and do not overlap
        int lo = 0;
        int hi = columnStyles.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) / 2;
            int[] span = columnStyles.get(mid);
            if (col > span[1]) {
                lo = mid + 1;
            } else if (col < span[0]) {
                hi = mid - 1;
            } else {
                return new int[] {span[2], span[3]};
            }
        }
        return null;
    }

    /// The column style spans, {first, last, number format id, style id}, in column order.
    List<int[]> columnStyleSpans() {
        return columnStyles;
    }

    /// Gives a row a style of its own. The plain style is a style too: in a styled column it
    /// says the row's empty cells are plain, as Excel's `customFormat` row with no `s` does.
    void storeRowStyle(int row, int format, int style) {
        rowStyles.put(Integer.valueOf(row), new int[] {format, style});
    }

    /// Gives columns first..last a style; a negative `format` takes their style away.
    void storeColumnStyle(int first, int last, int format, int style) {
        cutColumnStyles(first, last);
        if (format >= 0) {
            int at = 0;
            while (at < columnStyles.size() && columnStyles.get(at)[0] < first) {
                at++;
            }
            columnStyles.add(at, new int[] {first, last, format, style});
        }
    }

    // removes columns first..last from every span, splitting one that covers them in part
    private void cutColumnStyles(int first, int last) {
        for (int i = columnStyles.size() - 1; i >= 0; i--) {
            int[] s = columnStyles.get(i);
            if (s[1] < first || s[0] > last) {
                continue;
            }
            columnStyles.remove(i);
            if (s[1] > last) {
                columnStyles.add(i, new int[] {last + 1, s[1], s[2], s[3]});
            }
            if (s[0] < first) {
                columnStyles.add(i, new int[] {s[0], first - 1, s[2], s[3]});
            }
        }
    }

    // inserted columns widen a span they fall inside, as Excel does, and push later ones on
    private void shiftColumnStyles(int column, int delta) {
        if (columnStyles.isEmpty()) {
            return;
        }
        if (delta < 0) {
            int last = column - delta - 1;
            for (int i = columnStyles.size() - 1; i >= 0; i--) {
                int[] s = columnStyles.get(i);
                if (s[1] < column) {
                    continue;
                }
                int removedBefore = Math.max(0, Math.min(s[0], last + 1) - column);
                int removedInside = Math.max(0, Math.min(s[1], last) - Math.max(s[0], column) + 1);
                int first = s[0] - removedBefore;
                int end = s[1] - removedBefore - removedInside;
                if (end < first) {
                    columnStyles.remove(i);
                } else {
                    s[0] = first;
                    s[1] = end;
                }
            }
            return;
        }
        for (int i = columnStyles.size() - 1; i >= 0; i--) {
            int[] s = columnStyles.get(i);
            if (s[1] < column) {
                continue;
            }
            if (s[0] >= column) {
                s[0] += delta;
            }
            s[1] = Math.min(Node.MAX_COL, s[1] + delta);
            if (s[0] > Node.MAX_COL) {
                columnStyles.remove(i);
            }
        }
    }

    /// The style of a row: what its empty cells show and what a cell typed into it starts
    /// with, as Excel keeps a style on the row itself.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// #### Returns
    ///
    /// the row's style, or null when the row has none of its own
    public CellStyle getRowStyle(int row) {
        int[] r = rowStyle(row);
        return r == null ? null : workbook.style(r[1]);
    }

    /// Sets the style of a row, which its empty cells show and cells typed into it later
    /// start with. The cells it holds keep their own styles, as in Excel.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `style`: the style; null removes the row's own style
    public void setRowStyle(int row, CellStyle style) {
        int[] r = rowStyle(row);
        restoreLineStyle(row, -1, style == null ? null
                : new int[] {r == null ? 0 : r[0], workbook.styleId(style)});
    }

    /// The style of a column: what its empty cells show, unless their row has a style of
    /// its own, and what a cell typed into it starts with.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column of the sheet
    ///
    /// #### Returns
    ///
    /// the column's style, or null when the column has none
    public CellStyle getColumnStyle(int column) {
        int[] c = columnStyle(column);
        return c == null ? null : workbook.style(c[1]);
    }

    /// Sets the style of a column, which its empty cells show and cells typed into it later
    /// start with. The cells it holds keep their own styles, as in Excel.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column of the sheet
    ///
    /// - `style`: the style; null removes the column's style
    public void setColumnStyle(int column, CellStyle style) {
        int[] c = columnStyle(column);
        restoreLineStyle(-1, column, style == null ? null
                : new int[] {c == null ? 0 : c[0], workbook.styleId(style)});
    }

    /// Gives a row (when `column` is negative) or a column a style as {number format id,
    /// style id}, or takes it away when `next` is null, as a step of the workbook's history.
    void restoreLineStyle(int row, int column, int[] next) {
        int[] was = row >= 0 ? rowStyle(row) : columnStyle(column);
        if (was == null ? next == null : next != null && was[0] == next[0] && was[1] == next[1]) {
            return;
        }
        // the cells a formula fills are there first, and keep their looks as other cells do:
        // else it would depend on when the formula is calculated
        workbook.settleSpills();
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.lineStyle(this, row, column, was == null ? null : new int[] {was[0], was[1]});
            }
            if (row >= 0) {
                if (next == null) {
                    rowStyles.remove(Integer.valueOf(row));
                } else {
                    storeRowStyle(row, next[0], next[1]);
                }
            } else {
                storeColumnStyle(column, column, next == null ? -1 : next[0], next == null ? 0 : next[1]);
            }
            fireAll();
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// Reads a cell address such as `B7`, as a formula names a cell.
    ///
    /// #### Parameters
    ///
    /// - `address`: the address; `$` signs are allowed and ignored
    ///
    /// #### Returns
    ///
    /// the row and column, or an empty array when the text is not an address
    public static int[] parseAddress(String address) {
        if (address == null) {
            return new int[0];
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < address.length(); i++) {
            char c = address.charAt(i);
            if (c != '$' && c != ' ') {
                b.append(c);
            }
        }
        try {
            return address(b.toString());
        } catch (IllegalArgumentException e) {
            return new int[0];
        }
    }

    /// The name a formula gives a cell, such as `B7`.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    /// - `column`: the column
    /// - `absolute`: whether to write `$B$7`
    ///
    /// #### Returns
    ///
    /// the address
    public static String formatAddress(int row, int column, boolean absolute) {
        StringBuilder letters = new StringBuilder();
        int c = column + 1;
        while (c > 0) {
            int m = (c - 1) % 26;
            letters.insert(0, (char) ('A' + m));
            c = (c - 1) / 26;
        }
        return absolute ? "$" + letters + "$" + (row + 1) : letters.toString() + (row + 1);
    }

    private static int[] address(String a) {
        int n = a.length();
        int i = 0;
        while (i < n && FormulaParser.isLetter(a.charAt(i))) {
            i++;
        }
        int row = -1;
        if (i > 0 && i < n && i <= 3) {
            try {
                row = Integer.parseInt(a.substring(i)) - 1;
            } catch (NumberFormatException e) {
                row = -1;
            }
        }
        if (row < 0) {
            throw new IllegalArgumentException("Not a cell address: " + a);
        }
        return new int[] {row, FormulaParser.column(a, 0, i)};
    }

    /// Reads text as if it had been typed into the cell: `=` starts a formula, a number, a date
    /// or a percentage is stored as one, and anything else is text. This is what a paste of
    /// plain text does.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    /// - `column`: the column of the sheet
    /// - `text`: what was typed; empty clears the cell
    public void setCellInput(int row, int column, String text) {
        input(row, column, text);
    }

    /// Reads text as if it had been typed into the cell.
    private void input(int row, int column, String text) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.cell(this, row, column);
            }
            if (text.length() == 0) {
                setCellValue(row, column, null);
                return;
            }
            if (text.charAt(0) == '\'') {
                setCellValue(row, column, text.substring(1));
                return;
            }
            Cell typedInto = cell(row, column);
            int[] inherited = typedInto == null ? inheritedStyle(row, column) : null;
            if (typedInto != null ? !typedInto.autoFormat && workbook.format(typedInto.format).isText()
                    : inherited != null && workbook.format(inherited[0]).isText()) {
                // a cell formatted as text keeps what is typed: the zeros of 00123, and a formula
                // as its text
                setCellValue(row, column, text);
                return;
            }
            if (text.charAt(0) == '=' && text.length() > 1) {
                try {
                    String body = text.substring(1);
                    putFormula(row, column, body, FormulaParser.parse(body, false));
                } catch (FormulaSyntaxException e) {
                    // a spreadsheet refuses the entry; a model has nobody to refuse it to
                    setCellValue(row, column, text);
                }
                return;
            }
            String trimmed = text.trim();
            if ("TRUE".equalsIgnoreCase(trimmed)) {
                setCellValue(row, column, Boolean.TRUE);
                return;
            }
            if ("FALSE".equalsIgnoreCase(trimmed)) {
                setCellValue(row, column, Boolean.FALSE);
                return;
            }
            CellError error = CellError.valueOf(trimmed);
            if (error != null) {
                setCellValue(row, column, error);
                return;
            }
            Double number = Values.parseNumber(trimmed);
            // 1E400 reads as a number and is none a cell can hold
            if (number == null || Double.isInfinite(number.doubleValue()) || Double.isNaN(number.doubleValue())) {
                setCellValue(row, column, text);
                return;
            }
            double d = number.doubleValue();
            String format = null;
            // 1.2E-05 has a dash where a year would end, and is no date
            boolean date = Values.namedDate(trimmed, new int[1]) >= 0 || trimmed.indexOf('-', 1) == 4
                    && trimmed.indexOf('e') < 0 && trimmed.indexOf('E') < 0;
            boolean time = trimmed.indexOf(':') >= 0;
            if (trimmed.endsWith("%")) {
                format = trimmed.indexOf('.') < 0 ? "0%" : "0.00%";
            } else if (date || time) {
                // a time past a day, as 36:30, is shown as hours elapsed, as Excel shows it
                format = date ? time ? "yyyy-mm-dd hh:mm:ss" : "yyyy-mm-dd" : d >= 1 ? "[h]:mm:ss" : "hh:mm:ss";
                if (date && workbook.isDate1904()) {
                    d -= 1462;
                }
            }
            store(row, column, Double.valueOf(d));
            Cell c = cell(row, column);
            if (format != null && workbook.format(c.format).isGeneral()) {
                c.format = workbook.formatId(format);
            }
            workbook.cellChanged(this, row, column);
    
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    // ------------------------------------------------------------------ the table model

    /// Whether the first row of the sheet holds the names of the columns. When it does, the
    /// table model's rows start under it.
    ///
    /// #### Returns
    ///
    /// true when the first row is a header
    public boolean isHeaderRow() {
        return headerRow;
    }

    /// Sets whether the first row of the sheet holds the names of the columns.
    ///
    /// #### Parameters
    ///
    /// - `headerRow`: true to take the column names from the first row
    public void setHeaderRow(boolean headerRow) {
        if (this.headerRow != headerRow) {
            this.headerRow = headerRow;
            fireAll();
        }
    }

    /// Sets whether the table model reports its cells as editable.
    ///
    /// #### Parameters
    ///
    /// - `editable`: false for a grid that only shows the sheet
    public void setEditable(boolean editable) {
        this.editable = editable;
    }

    private int minimumRows;
    private int minimumColumns;

    private int offset() {
        return headerRow ? 1 : 0;
    }

    int headerRows() {
        return offset();
    }

    /// What an editor opens with for a cell: the formula, or the value written so that
    /// typing it back gives the same value.
    String editText(int row, int column) {
        Cell c = cell(row, column);
        if (c == null) {
            return "";
        }
        if (c.isFormula()) {
            return getCellFormula(row, column);
        }
        Object v = c.value;
        if (v == null) {
            return "";
        }
        if (v instanceof Boolean) {
            return ((Boolean) v).booleanValue() ? "TRUE" : "FALSE";
        }
        if (!(v instanceof Double)) {
            return v.toString();
        }
        double d = ((Double) v).doubleValue();
        CellFormat format = workbook.format(c.format);
        if (format.isDate()) {
            boolean day = d >= 1;
            boolean time = d - Math.floor(d) > 0;
            String code = day ? time ? "yyyy-mm-dd hh:mm:ss" : "yyyy-mm-dd" : "hh:mm:ss";
            return new CellFormat(code).format(v, workbook.isDate1904());
        }
        if (format.isPercent()) {
            return Values.general(d * 100) + "%";
        }
        return Values.general(d);
    }

    @Override
    public int getRowCount() {
        return Math.max(0, Math.max(rows.size(), minimumRows) - offset());
    }

    @Override
    public int getColumnCount() {
        return Math.max(usedColumns, minimumColumns);
    }

    /// The rows that hold or once held a cell, the header row included: the
    /// extent a file or a copy needs, which `getRowCount` can exceed once
    /// `setMinimumSize` asks for empty rows on screen.
    ///
    /// #### Returns
    ///
    /// the number of rows in use
    public int getUsedRowCount() {
        // a formula not calculated yet may fill cells past the ones there are
        workbook.settleSpills();
        return rows.size();
    }

    /// The columns that hold or once held a cell; see `getUsedRowCount`.
    ///
    /// #### Returns
    ///
    /// the number of columns in use
    public int getUsedColumnCount() {
        workbook.settleSpills();
        return usedColumns;
    }

    /// Shows at least this many rows and columns, empty ones included, as a
    /// spreadsheet application does: a new sheet holds no cells, and a grid
    /// over it would otherwise have nothing to tap. Only what the sheet reports
    /// as its size changes; the file keeps the cells it has.
    ///
    /// #### Parameters
    ///
    /// - `rows`: the fewest rows to report, the header row included
    ///
    /// - `columns`: the fewest columns to report
    public void setMinimumSize(int rows, int columns) {
        minimumRows = Math.max(0, Math.min(rows, Node.MAX_ROW + 1));
        minimumColumns = Math.max(0, Math.min(columns, Node.MAX_COL + 1));
        fireAll();
    }

    /// The name of a column: the text of the header row's cell when the sheet has a header
    /// row and the cell is not empty, the letters of the column otherwise.
    @Override
    public String getColumnName(int i) {
        if (headerRow) {
            String text = getCellText(0, i);
            if (text.length() > 0) {
                return text;
            }
        }
        StringBuilder sb = new StringBuilder();
        FormulaParser.appendColumn(sb, i);
        return sb.toString();
    }

    @Override
    public boolean isCellEditable(int row, int column) {
        return editable && (!protectedSheet || !getCellStyle(row + offset(), column).isLocked());
    }

    @Override
    public Object getValueAt(int row, int column) {
        return getCellValue(row + offset(), column);
    }

    /// Stores a value. A `String` is read as if it had been typed into a spreadsheet, see
    /// the class description; anything else is stored as it is.
    @Override
    public void setValueAt(int row, int column, Object o) {
        if (o instanceof String) {
            String why = refusal(row + offset(), column, (String) o);
            if (why != null) {
                if (validationListener != null) {
                    validationListener.refused(this, row + offset(), column, why);
                }
                return;
            }
            input(row + offset(), column, (String) o);
        } else {
            setCellValue(row + offset(), column, o);
        }
    }

    /// The formula of a cell of the table model.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the model
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// the formula with its leading `=`, or null
    public String getFormulaAt(int row, int column) {
        return getCellFormula(row + offset(), column);
    }

    /// Adds a listener that is told when a cell changes: the cell that was edited, and every
    /// formula that reads it, directly or through other formulas.
    ///
    /// A formula is calculated when its value is asked for, not when what it reads changes,
    /// so the event says that the cell is out of date. A cell that is out of date already,
    /// because nobody read it since the last event, is not announced a second time.
    ///
    /// #### Parameters
    ///
    /// - `d`: the listener
    @Override
    public void addDataChangeListener(DataChangedListener d) {
        dispatcher.addListener(d);
    }

    @Override
    public void removeDataChangeListener(DataChangedListener d) {
        dispatcher.removeListener(d);
    }

    /// Tells the listeners about a cell of the sheet.
    void fire(int row, int col) {
        workbook.valueVersion++;
        if (!dispatcher.hasListeners()) {
            return;
        }
        int modelRow = row - offset();
        if (modelRow < 0) {
            // a column name changed
            dispatcher.fireDataChangeEvent(Integer.MIN_VALUE, Integer.MIN_VALUE);
        } else {
            dispatcher.fireDataChangeEvent(col, modelRow);
        }
    }

    void fireAll() {
        workbook.valueVersion++;
        if (dispatcher.hasListeners()) {
            dispatcher.fireDataChangeEvent(Integer.MIN_VALUE, Integer.MIN_VALUE);
        }
    }

    /// Tells the listeners rows went in at `row`: a grid reads the row count again and
    /// moves what is at or under it down, its selection and an edit in progress included.
    void fireRowsInserted(int row) {
        if (dispatcher.hasListeners()) {
            dispatcher.fireDataChangeEvent(-1, Math.max(0, row - offset()));
        }
    }

    /// Adds a row under the last one.
    ///
    /// #### Parameters
    ///
    /// - `values`: the values of the row's cells from the first column on; each is stored
    ///   as [#setCellValue(int, int, Object)] stores it
    public void addRow(Object... values) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            int row = rows.size();
            if (history != null) {
                history.rowCount(this, row);
            }
            rows.add(null);
            for (int c = 0; c < values.length; c++) {
                if (history != null) {
                    history.cell(this, row, c);
                }
                store(row, c, values[c]);
            }
            for (int c = 0; c < values.length; c++) {
                workbook.cellChanged(this, row, c);
            }
            if (values.length == 0) {
                fireAll();
            }
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    // undo and redo of a row added under the last: the sheet is `count` rows long again, as far
    // as the rows past that hold nothing
    void restoreRowCount(int count) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.rowCount(this, rows.size());
            }
            while (rows.size() < count) {
                rows.add(null);
            }
            while (rows.size() > count && emptyRow(rows.size() - 1)) {
                orphan(rows.remove(rows.size() - 1));
            }
            fireAll();
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    private boolean emptyRow(int row) {
        Cell[] cells = rowCells(row);
        if (cells == null) {
            return true;
        }
        for (Cell c : cells) {
            if (c == null) {
                continue;
            }
            int[] inherited = inheritedStyle(row, c.col);
            if (c.value != null || c.formulaText != null || c.comment != null || c.link != null
                    || c.style != (inherited == null ? 0 : inherited[1])) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ rows and columns

    // a cell's value as it is kept: a date as its day number, which a Date and back would not
    // always give again
    private Object plainValue(int row, int column) {
        workbook.settleSpills();
        return workbook.valueOf(cell(row, column));
    }

    // a value with what `WorkbookHistory.hold` found beside it: the runs of a text, or the text of
    // a formula that could not be read
    void putHeld(int row, int column, Object value, Object[] held) {
        if (held != null && held.length > 1) {
            restoreUnread(row, column, (String) held[0], Boolean.TRUE.equals(held[1]), held[2]);
            return;
        }
        setCellValue(row, column, value);
        Cell c = held == null ? null : cell(row, column);
        if (c != null && value instanceof String) {
            c.rich = (String) held[0];
            c.richText = (String) value;
        }
    }

    /// Copies a cell onto another, as fill and paste do: a formula's relative references move
    /// with it and its absolute ones stay, and the format and style come along. One step to undo.
    ///
    /// #### Parameters
    ///
    /// - `fromRow`: the row of the cell copied
    /// - `fromColumn`: its column
    /// - `toRow`: the row of the cell written
    /// - `toColumn`: its column
    public void copyCell(int fromRow, int fromColumn, int toRow, int toColumn) {
        Cell cl = cell(fromRow, fromColumn);
        Node f = cl == null ? null : cl.formula;
        Object[] held = WorkbookHistory.hold(cl);
        Object value = plainValue(fromRow, fromColumn);
        String format = getCellFormat(fromRow, fromColumn);
        CellStyle style = getCellStyle(fromRow, fromColumn);
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (f != null) {
                Node moved = FormulaParser.shift(f, toRow - fromRow, toColumn - fromColumn);
                boolean array = cl.arrayFormula && cl.arrayRows * cl.arrayCols == 1;
                boolean implicit = cl.implicit;
                putFormula(toRow, toColumn, FormulaParser.display(moved), moved);
                evaluateAs(toRow, toColumn, array, implicit);
            } else {
                putHeld(toRow, toColumn, value, held);
            }
            if (!format.equals(getCellFormat(toRow, toColumn))) {
                setCellFormat(toRow, toColumn, format);
            }
            // no edit when it has the style: two that are equal may differ in the file
            setCellStyle(toRow, toColumn, style);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    // An empty grid shown at a minimum size grows with the rows put into it, so the rows pushed
    // down stay where they were reachable, and a grid showing the sheet sees the insert as one:
    // its selection and an edit in progress go down with their rows instead of being dropped.
    // Undo and redo put back the size there was and do not grow it again.
    private void growMinimum(WorkbookHistory history, int row, int count) {
        if (row >= minimumRows || history != null && history.isReplaying()) {
            return;
        }
        if (history != null) {
            history.property(this, PROP_MINIMUM, -1, -1, Integer.valueOf(minimumRows));
        }
        minimumRows = Math.min(minimumRows + count, Node.MAX_ROW + 1);
    }

    /// Inserts empty rows. Formulas that refer to cells under them are rewritten to follow
    /// the cells, as a spreadsheet does.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet the first new row becomes
    ///
    /// - `count`: how many rows to insert
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a row outside the sheet or a negative count
    public void insertRows(int row, int count) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (count < 0 || row < 0 || row > Node.MAX_ROW) {
                throw new IllegalArgumentException("Not a row of the sheet, or a negative count: " + row + ", " + count);
            }
            if (count == 0) {
                return;
            }
            // no more than reach the edge of the grid, so that no position overflows
            count = Math.min(count, Node.MAX_ROW + 1 - row);
            if (row < rows.size() && (long) rows.size() - 1 + count > Node.MAX_ROW) {
                // the last row of data would leave the grid, where no reference can reach it
                throw new IllegalArgumentException("Inserting " + count + " rows pushes row " + rows.size()
                        + " past the last row of a sheet, " + (Node.MAX_ROW + 1));
            }
            growMinimum(history, row, count);
            recordStructure(history, true, row, count, true);
            dissolveCrossed(true, row, count, true);
            if (row < rows.size()) {
                // one move of the rows under the insertion, however many rows go in
                ArrayList<Cell[]> empty = new ArrayList<Cell[]>(count);
                for (int i = 0; i < count; i++) {
                    empty.add(null);
                }
                rows.addAll(row, empty);
            }
            renumber();
            shiftKeys(outlineLevels, row, count, Node.MAX_ROW);
            hiddenRows.shift(row, count, Node.MAX_ROW);
            shiftKeys(rowHeights, row, count, Node.MAX_ROW);
            shiftKeys(rowStyles, row, count, Node.MAX_ROW);
            for (int i = merges.size() - 1; i >= 0; i--) {
                int[] m = merges.get(i);
                if (m[0] >= row) {
                    m[0] += count;
                }
                if (m[2] >= row) {
                    m[2] += count;
                }
                if (m[2] > Node.MAX_ROW) {
                    merges.remove(i);
                }
            }
            workbook.restructured(this, true, row, count);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// The charts on this sheet, in the order they are drawn, the last on top.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<SheetChart> getCharts() {
        return new ArrayList<SheetChart>(charts);
    }

    /// Replaces the charts on this sheet, as one step to undo.
    ///
    /// #### Parameters
    ///
    /// - `list`: the charts, none of them null
    public void setCharts(List<SheetChart> list) {
        ArrayList<SheetChart> next = new ArrayList<SheetChart>(list);
        for (SheetChart c : next) {
            if (c == null) {
                throw new IllegalArgumentException("A null chart");
            }
        }
        setObjects(next, pictures);
    }

    /// The pictures floating over this sheet, in the order they are drawn, the last on top.
    /// They are drawn over the charts.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<SheetPicture> getPictures() {
        return new ArrayList<SheetPicture>(pictures);
    }

    /// The Excel tables on this sheet.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<TableDefinition> getTables() {
        return new ArrayList<TableDefinition>(tables);
    }

    /// Replaces the Excel tables on this sheet.
    ///
    /// #### Parameters
    ///
    /// - `list`: the tables, none of them null
    public void setTables(List<TableDefinition> list) {
        ArrayList<TableDefinition> next = new ArrayList<TableDefinition>(list);
        for (TableDefinition t : next) {
            if (t == null) {
                throw new IllegalArgumentException("A null table");
            }
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.book(workbook);
            }
            tables = next;
            workbook.sheetsChanged();
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    // a reader's tables: no step to undo and nobody told, as for the cells it reads
    void loadTables(List<TableDefinition> list) {
        tables = new ArrayList<TableDefinition>(list);
    }

    // a column put into a table gets a name in its header, as in Excel: the file states each
    // name twice, and the two have to agree
    private void nameNewColumns(int column, int count) {
        for (TableDefinition t : getTables()) {
            if (!t.hasHeaderRow() || column <= t.getFirstColumn() || column > t.getLastColumn()) {
                continue;
            }
            for (int c = column; c < column + count && c <= t.getLastColumn(); c++) {
                int n = 1;
                while (hasHeader(t, "Column" + n)) {
                    n++;
                }
                setCellValue(t.getFirstRow(), c, "Column" + n);
            }
        }
    }

    private boolean hasHeader(TableDefinition t, String text) {
        for (int c = t.getFirstColumn(); c <= t.getLastColumn(); c++) {
            if (text.equalsIgnoreCase(getCellText(t.getFirstRow(), c))) {
                return true;
            }
        }
        return false;
    }

    // rows or columns moved under the tables; the history recorded them before
    void shiftTables(boolean byRows, int at, int delta) {
        ArrayList<TableDefinition> next = new ArrayList<TableDefinition>(tables.size());
        for (TableDefinition t : tables) {
            TableDefinition moved = t.shifted(getName(), byRows, at, delta);
            if (moved != null) {
                next.add(moved);
            }
        }
        tables = next;
    }

    // rows or columns moved on another sheet: the formulas of the tables' columns follow
    void shiftTableFormulas(Sheet edited, boolean byRows, int at, int delta) {
        ArrayList<TableDefinition> next = new ArrayList<TableDefinition>(tables.size());
        for (TableDefinition t : tables) {
            next.add(t.formulasMoved(false, edited.getName(), byRows, at, delta));
        }
        tables = next;
    }

    // what the history keeps of this sheet besides its cells: what refers to cells by place
    Object[] placed() {
        return new Object[] {new ArrayList<TableDefinition>(tables), new ArrayList<DataValidation>(validations),
            new ArrayList<SheetSparkline>(sparklines), new ArrayList<SheetChart>(charts)};
    }

    // whether `placed` would hold anything
    boolean hasPlaced() {
        return !tables.isEmpty() || !validations.isEmpty() || !sparklines.isEmpty() || !charts.isEmpty();
    }

    void restorePlaced(Object[] was) {
        ArrayList<TableDefinition> t = new ArrayList<TableDefinition>();
        for (Object o : (List<?>) was[0]) {
            t.add((TableDefinition) o);
        }
        ArrayList<DataValidation> v = new ArrayList<DataValidation>();
        for (Object o : (List<?>) was[1]) {
            v.add((DataValidation) o);
        }
        ArrayList<SheetSparkline> p = new ArrayList<SheetSparkline>();
        for (Object o : (List<?>) was[2]) {
            p.add((SheetSparkline) o);
        }
        ArrayList<SheetChart> c = new ArrayList<SheetChart>();
        for (Object o : (List<?>) was[3]) {
            c.add((SheetChart) o);
        }
        tables = t;
        validations = v;
        if (!p.equals(sparklines) || !c.equals(charts)) {
            sparklines = p;
            charts = c;
            chartsTouched |= !p.isEmpty();
            workbook.chartsChanged(this);
        }
    }

    // the sheet `old` is called `next` now: what names it by text follows
    void sheetRenamed(String old, String next) {
        ArrayList<SheetSparkline> p = new ArrayList<SheetSparkline>(sparklines.size());
        for (SheetSparkline s : sparklines) {
            p.add(s.renamed(old, next));
        }
        sparklines = p;
        ArrayList<SheetChart> c = new ArrayList<SheetChart>(charts.size());
        for (SheetChart chart : charts) {
            c.add(chart.renamed(workbook, old, next));
        }
        charts = c;
        ArrayList<TableDefinition> t = new ArrayList<TableDefinition>(tables.size());
        for (TableDefinition d : tables) {
            t.add(d.renamed(workbook, old, next));
        }
        tables = t;
        ArrayList<DataValidation> v = new ArrayList<DataValidation>(validations.size());
        for (DataValidation d : validations) {
            v.add(d.withSource(workbook.renamedSource(d, old, next)));
        }
        if (!v.equals(validations)) {
            xlsxDvSource = null;
            validations = v;
        }
    }

    /// The table of the given name on this sheet, ignoring case as Excel does.
    ///
    /// #### Parameters
    ///
    /// - `tableName`: the name
    ///
    /// #### Returns
    ///
    /// the table, or null
    public TableDefinition getTable(String tableName) {
        for (TableDefinition t : tables) {
            if (t.getName().equalsIgnoreCase(tableName)) {
                return t;
            }
        }
        return null;
    }

    /// Replaces the pictures on this sheet, as one step to undo.
    ///
    /// #### Parameters
    ///
    /// - `list`: the pictures, none of them null
    public void setPictures(List<SheetPicture> list) {
        ArrayList<SheetPicture> next = new ArrayList<SheetPicture>(list);
        for (SheetPicture p : next) {
            if (p == null) {
                throw new IllegalArgumentException("A null picture");
            }
        }
        setObjects(charts, next);
    }

    /// The sparklines on this sheet, each drawn in its own cell.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<SheetSparkline> getSparklines() {
        return new ArrayList<SheetSparkline>(sparklines);
    }

    /// Replaces the sparklines on this sheet, as one step to undo.
    ///
    /// #### Parameters
    ///
    /// - `list`: the sparklines, none of them null
    public void setSparklines(List<SheetSparkline> list) {
        ArrayList<SheetSparkline> next = new ArrayList<SheetSparkline>(list);
        for (SheetSparkline p : next) {
            if (p == null) {
                throw new IllegalArgumentException("A null sparkline");
            }
        }
        setObjects(charts, pictures, next);
    }

    /// Adds a picture on top of the others, as one step to undo.
    ///
    /// #### Parameters
    ///
    /// - `picture`: the picture
    public void addPicture(SheetPicture picture) {
        List<SheetPicture> next = getPictures();
        next.add(picture);
        setPictures(next);
    }

    private void setObjects(List<SheetChart> nextCharts, List<SheetPicture> nextPictures) {
        setObjects(nextCharts, nextPictures, sparklines);
    }

    // charts, pictures and sparklines are one record in the history, so one step can move all
    private void setObjects(List<SheetChart> nextCharts, List<SheetPicture> nextPictures,
            List<SheetSparkline> nextSparklines) {
        if (nextCharts.equals(charts) && nextPictures.equals(pictures) && nextSparklines.equals(sparklines)) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.charts(this, true);
            }
            charts = new ArrayList<SheetChart>(nextCharts);
            pictures = new ArrayList<SheetPicture>(nextPictures);
            sparklines = new ArrayList<SheetSparkline>(nextSparklines);
            chartsTouched = true;
            workbook.chartsChanged(this);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    // what the history records: the charts, then the pictures, then the sparklines
    List<Object> floatingObjects() {
        ArrayList<Object> out = new ArrayList<Object>(charts.size() + pictures.size() + sparklines.size());
        out.addAll(charts);
        out.addAll(pictures);
        out.addAll(sparklines);
        return out;
    }

    /// Adds a chart on top of the others, as one step to undo.
    ///
    /// #### Parameters
    ///
    /// - `chart`: the chart
    public void addChart(SheetChart chart) {
        List<SheetChart> next = getCharts();
        next.add(chart);
        setCharts(next);
    }

    /// The sheet's conditional formats, in the order they apply: where two rules give a cell
    /// the same property, the earlier one's wins.
    ///
    /// #### Returns
    ///
    /// a copy of the list; changing it changes nothing
    public List<ConditionalFormat> getConditionalFormats() {
        return new ArrayList<ConditionalFormat>(conditionals);
    }

    /// Adds a conditional format after the ones the sheet has. The change is a step of the
    /// workbook's history.
    ///
    /// #### Parameters
    ///
    /// - `format`: the rule
    public void addConditionalFormat(ConditionalFormat format) {
        List<ConditionalFormat> next = getConditionalFormats();
        next.add(format);
        setConditionalFormats(next);
    }

    /// Replaces the sheet's conditional formats. The change is a step of the workbook's
    /// history, and a grid showing the sheet paints again.
    ///
    /// #### Parameters
    ///
    /// - `formats`: the rules in the order they apply; empty or null for none
    public void setConditionalFormats(List<ConditionalFormat> formats) {
        ArrayList<ConditionalFormat> next = new ArrayList<ConditionalFormat>();
        if (formats != null) {
            for (ConditionalFormat f : formats) {
                if (f != null) {
                    next.add(f);
                }
            }
        }
        if (next.equals(conditionals)) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.property(this, PROP_CONDITIONAL, -1, -1, conditionals);
            }
            conditionals = next;
            workbook.sheetsChanged();
            fireAll();
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    // a reader's rules: no step to undo and nobody told
    void loadConditionalFormats(List<ConditionalFormat> list) {
        conditionals = new ArrayList<ConditionalFormat>(list);
    }

    // conditionalFormatting elements of an XLSX source none of whose rules this model holds
    // (expressions, data bars, icon sets...), each as {raw element, Object[] for each of its
    // dxfId attributes in order the dxf markup String, or the CellStyle when it has none};
    // written back as read, dropped once rows or columns move
    List<Object[]> xlsxRawConditionals;
    // every conditionalFormatting element of the source in the same form, and the rules the
    // model read from them: while the rules are still those, the source elements are written
    // instead, keeping priorities, stopIfTrue and rules the model cannot hold
    List<Object[]> xlsxCfSource;
    List<ConditionalFormat> xlsxCfModel;

    // rows or columns moved under the rules; the history recorded the list before
    /// The sheet's data validation rules. Where two cover a cell, the later one applies.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<DataValidation> getDataValidations() {
        return new ArrayList<DataValidation>(validations);
    }

    /// Adds a rule after the ones the sheet has. The change is a step of the workbook's
    /// history. Cells already holding values the rule refuses keep them.
    ///
    /// #### Parameters
    ///
    /// - `rule`: the rule
    public void addDataValidation(DataValidation rule) {
        List<DataValidation> next = getDataValidations();
        next.add(rule);
        setDataValidations(next);
    }

    /// Replaces the sheet's rules. The change is a step of the workbook's history.
    ///
    /// #### Parameters
    ///
    /// - `rules`: the rules, null or empty for none
    public void setDataValidations(List<DataValidation> rules) {
        ArrayList<DataValidation> next = new ArrayList<DataValidation>();
        if (rules != null) {
            for (DataValidation d : rules) {
                if (d != null) {
                    next.add(d);
                }
            }
        }
        if (next.equals(validations)) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.property(this, PROP_VALIDATION, -1, -1, validations);
            }
            validations = next;
            // no cell shows differently, so the table is not refreshed: a refresh drops the
            // selection the rule was just given to
            workbook.sheetsChanged();
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// The rule that applies to a cell, null for none.
    ///
    /// #### Parameters
    ///
    /// - `row`: the cell's row
    /// - `column`: the cell's column
    ///
    /// #### Returns
    ///
    /// the rule
    public DataValidation getDataValidation(int row, int column) {
        for (int i = validations.size() - 1; i >= 0; i--) {
            if (validations.get(i).covers(row, column)) {
                return validations.get(i);
            }
        }
        return null;
    }

    /// The choices a list rule offers for a cell, read from its range when it names one.
    ///
    /// #### Parameters
    ///
    /// - `row`: the cell's row
    /// - `column`: the cell's column
    ///
    /// #### Returns
    ///
    /// the choices, empty when the cell has no list rule
    public List<String> getValidationChoices(int row, int column) {
        DataValidation d = getDataValidation(row, column);
        if (d == null || d.getType() != DataValidation.LIST) {
            return new ArrayList<String>();
        }
        List<String> out = choices(d, row, column, 1000);
        return out == null ? new ArrayList<String>() : out;
    }

    // the choices of a list rule at a cell, no more than `limit`; null when its source cannot be
    // read: a reference to a cell that is gone, or a formula this package does not calculate
    private List<String> choices(DataValidation d, int row, int column, int limit) {
        if (!d.isRangeSource()) {
            return d.getInlineChoices();
        }
        Object[][] m = workbook.sourceValues(d, this, row, column);
        if (m == null) {
            return null; //NOPMD ReturnEmptyCollectionRatherThanNull - no source is not an empty one
        }
        ArrayList<String> out = new ArrayList<String>();
        for (Object[] line : m) {
            for (Object v : line) {
                if (out.size() < limit && v != null && String.valueOf(v).length() > 0) {
                    out.add(v instanceof Double ? DataValidation.fmt(((Double) v).doubleValue()) : String.valueOf(v));
                }
            }
        }
        return out;
    }

    /// Why a typed entry would be refused by the cell's rule, null when it would be written.
    /// An empty entry and a formula are always accepted.
    ///
    /// #### Parameters
    ///
    /// - `row`: the cell's row
    /// - `column`: the cell's column
    /// - `typed`: the entry as typed
    ///
    /// #### Returns
    ///
    /// the reason, or null
    public String refusal(int row, int column, String typed) {
        if (validations.isEmpty() || typed == null || typed.length() == 0 || typed.startsWith("=")) {
            return null;
        }
        DataValidation d = getDataValidation(row, column);
        if (d == null) {
            return null;
        }
        if (d.getType() != DataValidation.LIST) {
            return d.refuseBounded(typed);
        }
        String t = typed.trim();
        List<String> choices = choices(d, row, column, Integer.MAX_VALUE);
        if (choices == null) {
            // a list nobody can read refuses nothing, as in Excel
            return null;
        }
        for (String choice : choices) {
            // spaces around an entry are no part of it, and around a choice neither
            if (choice.trim().equalsIgnoreCase(t)) {
                return null;
            }
        }
        return d.refusal("Choose one of the cell's choices");
    }

    /// Sets the listener told when a typed entry is refused, replacing any earlier one.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener, or null
    public void setValidationListener(ValidationListener l) {
        validationListener = l;
    }

    void loadDataValidations(List<DataValidation> list) {
        validations = new ArrayList<DataValidation>(list);
    }

    // the dataValidations element of an XLSX source as written, and the rules the model read
    // from it: while the rules are still those, the element is written back as read
    String xlsxDvSource;
    List<DataValidation> xlsxDvModel;

    // rows or columns moved on `edited`: the rules of that sheet move with them, and a list
    // read from its cells follows them, whichever sheet the rule is on
    void shiftDataValidations(Sheet edited, boolean byRows, int at, int delta) {
        boolean own = edited == this; //NOPMD CompareObjectsWithEquals - a sheet is an identity
        if (own && delta != 0) {
            xlsxDvSource = null;
        }
        if (validations.isEmpty() || delta == 0) {
            return;
        }
        ArrayList<DataValidation> next = new ArrayList<DataValidation>(validations.size());
        for (DataValidation d : validations) {
            DataValidation moved = own ? d.shifted(byRows, at, delta) : d;
            if (moved != null) {
                next.add(moved.withSource(moved.shiftedSource(own, edited.getName(), byRows, at, delta)));
            }
        }
        if (!next.equals(validations)) {
            xlsxDvSource = null;
            validations = next;
        }
    }

    void shiftConditionalFormats(boolean byRows, int at, int delta) {
        if (delta != 0) {
            xlsxRawConditionals = null;
            xlsxCfSource = null;
        }
        if (conditionals.isEmpty() || delta == 0) {
            return;
        }
        ArrayList<ConditionalFormat> next = new ArrayList<ConditionalFormat>(conditionals.size());
        for (ConditionalFormat f : conditionals) {
            ConditionalFormat moved = f.shifted(byRows, at, delta);
            if (moved != null) {
                next.add(moved);
            }
        }
        conditionals = next;
    }

    /// The style a cell is painted in: its own style with the conditional formats that match
    /// its value applied. The cell's own style is not changed.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `column`: the column of the sheet
    ///
    /// #### Returns
    ///
    /// the style to paint; never null
    public CellStyle getEffectiveCellStyle(int row, int column) {
        CellStyle base = getCellStyle(row, column);
        if (conditionals.isEmpty()) {
            return base;
        }
        Object value = null;
        String shown = null;
        boolean read = false;
        // the last rule first, so that what an earlier one sets is laid over it
        for (int i = conditionals.size() - 1; i >= 0; i--) {
            ConditionalFormat f = conditionals.get(i);
            if (!f.covers(row, column)) {
                continue;
            }
            if (!read) {
                value = plainValue(row, column);
                shown = getCellText(row, column);
                read = true;
            }
            CellStyle s = f.apply(base, value, shown, f.needsRange() ? numbersOf(f) : null);
            if (s != null) {
                base = s;
            }
        }
        return base;
    }

    // the numbers of a rule's rectangle, sorted ascending; only the rows and columns in use
    private double[] numbersOf(ConditionalFormat f) {
        if (numbersVersion != workbook.valueVersion) {
            ruleNumbers.clear();
            numbersVersion = workbook.valueVersion;
        }
        for (Object[] known : ruleNumbers) {
            if (known[0] == f) { //NOPMD CompareObjectsWithEquals - the rule object, which never changes
                return (double[]) known[1];
            }
        }
        double[] a = readNumbers(f);
        if (numbersVersion == workbook.valueVersion) {
            // unless reading them calculated something, which may have changed one already read
            ruleNumbers.add(new Object[] {f, a});
        }
        return a;
    }

    // the sorted numbers each rule compares with, until a value of the workbook changes: a grid
    // asks for the look of every cell it paints
    private final ArrayList<Object[]> ruleNumbers = new ArrayList<Object[]>();
    private int numbersVersion = -1;

    private double[] readNumbers(ConditionalFormat f) {
        int lastRow = Math.min(f.getLastRow(), rows.size() - 1);
        int lastCol = Math.min(f.getLastColumn(), usedColumns - 1);
        DoubleList out = new DoubleList();
        for (int r = f.getFirstRow(); r <= lastRow; r++) {
            Cell[] cells = rowCells(r);
            for (int c = f.getFirstColumn(); cells != null && c <= Math.min(lastCol, cells.length - 1); c++) {
                Object v = plainValue(r, c);
                if (v instanceof Number) {
                    out.add(((Number) v).doubleValue());
                }
            }
        }
        double[] a = new double[out.size];
        System.arraycopy(out.data, 0, a, 0, out.size);
        Arrays.sort(a);
        return a;
    }

    // whether this sheet ever had a chart: one with none now may need its last one back
    boolean chartsEverSet() {
        return chartsTouched;
    }

    // undo putting a list back; the history's own record is a list of charts
    void restoreCharts(List<?> list) {
        ArrayList<SheetChart> next = new ArrayList<SheetChart>(list.size());
        ArrayList<SheetPicture> pics = new ArrayList<SheetPicture>();
        ArrayList<SheetSparkline> sparks = new ArrayList<SheetSparkline>();
        for (Object o : list) {
            if (o instanceof SheetChart) {
                next.add((SheetChart) o);
            } else if (o instanceof SheetPicture) {
                pics.add((SheetPicture) o);
            } else if (o instanceof SheetSparkline) {
                sparks.add((SheetSparkline) o);
            }
        }
        setObjects(next, pics, sparks);
    }

    // a reader's charts: no step to undo and nobody told, as for the cells it reads
    void loadCharts(List<SheetChart> list) {
        charts = new ArrayList<SheetChart>(list);
        chartsTouched = !charts.isEmpty() || !pictures.isEmpty() || !sparklines.isEmpty();
    }

    // charts that name this sheet for their data read their own sheet
    void ownChartData() {
        for (int i = 0; i < charts.size(); i++) {
            SheetChart c = charts.get(i);
            if (getName().equalsIgnoreCase(c.getDataSheet())) {
                charts.set(i, c.onOwnSheet());
            }
        }
    }

    // a reader's sparklines, as for its charts
    void loadSparklines(List<SheetSparkline> list) {
        sparklines = new ArrayList<SheetSparkline>(list);
        chartsTouched |= !sparklines.isEmpty();
    }

    // a reader's pictures, as for its charts
    void loadPictures(List<SheetPicture> list) {
        pictures = new ArrayList<SheetPicture>(list);
        chartsTouched = !charts.isEmpty() || !pictures.isEmpty() || !sparklines.isEmpty();
    }

    // rows or columns moved under the charts; the history recorded the list before
    void shiftCharts(boolean rows, int at, int delta) {
        if (delta == 0 || charts.isEmpty() && pictures.isEmpty() && sparklines.isEmpty()) {
            return;
        }
        ArrayList<SheetSparkline> sparks = new ArrayList<SheetSparkline>(sparklines.size());
        for (SheetSparkline p : sparklines) {
            SheetSparkline moved = p.shifted(getName(), rows, at, delta);
            if (moved != null) {
                sparks.add(moved);
            }
        }
        ArrayList<SheetChart> next = new ArrayList<SheetChart>(charts.size());
        for (SheetChart c : charts) {
            SheetChart moved = c.shifted(getName(), rows, at, delta);
            if (moved != null) {
                next.add(moved);
            }
        }
        ArrayList<SheetPicture> pics = new ArrayList<SheetPicture>(pictures.size());
        for (SheetPicture p : pictures) {
            pics.add(p.shifted(rows, at, delta));
        }
        if (!next.equals(charts) || !pics.equals(pictures) || !sparks.equals(sparklines)) {
            charts = next;
            pictures = pics;
            sparklines = sparks;
            workbook.chartsChanged(this);
        }
    }

    // rows or columns moved on another sheet: the sparklines and charts here that draw its cells follow
    void shiftSparklineData(Sheet edited, boolean rows, int at, int delta) {
        if (delta == 0 || sparklines.isEmpty() && charts.isEmpty()) {
            return;
        }
        ArrayList<SheetSparkline> next = new ArrayList<SheetSparkline>(sparklines.size());
        for (SheetSparkline p : sparklines) {
            SheetSparkline moved = p.dataShifted(edited.getName(), rows, at, delta);
            if (moved != null) {
                next.add(moved);
            }
        }
        ArrayList<SheetChart> drawn = new ArrayList<SheetChart>(charts.size());
        for (SheetChart c : charts) {
            SheetChart moved = c.dataShifted(edited.getName(), rows, at, delta);
            if (moved != null) {
                drawn.add(moved);
            }
        }
        if (!next.equals(sparklines) || !drawn.equals(charts)) {
            sparklines = next;
            charts = drawn;
            workbook.chartsChanged(this);
        }
    }

    /// Sorts rows by the values of one column, as a spreadsheet's sort does. Each row moves
    /// whole, its values, formats and styles with it, and a formula in a moved row is moved
    /// the way a pasted one is: its relative references follow the row, so `=B2*C2` sorted
    /// to the fifth row reads `=B5*C5`, and absolute ones stay. References from other cells
    /// into the sorted rows are left as they are, as in Excel and Sheets.
    ///
    /// Numbers come before text, text is compared without regard to case, and empty cells
    /// go last in either direction. Rows whose keys are equal keep their order. The sort is
    /// one step to undo.
    ///
    /// #### Parameters
    ///
    /// - `firstRow`: the first row of the sheet to sort
    ///
    /// - `lastRow`: the last one; rows past the last in use are ignored
    ///
    /// - `column`: the column whose values order the rows
    ///
    /// - `ascending`: true for smallest first
    public void sortRows(int firstRow, int lastRow, int column, boolean ascending) {
        if (firstRow < 0 || lastRow < firstRow || column < 0 || column > Node.MAX_COL) {
            throw new IllegalArgumentException("Not a range of rows and a column: " + firstRow + "-" + lastRow
                    + ", " + column);
        }
        int last = Math.min(lastRow, rows.size() - 1);
        int n = last - firstRow + 1;
        if (n < 2) {
            return;
        }
        Object[] keys = new Object[n];
        int[] order = new int[n];
        for (int i = 0; i < n; i++) {
            keys[i] = getCellValue(firstRow + i, column);
            order[i] = i;
        }
        sortOrder(order, keys, ascending);
        // as wide as each row is, and not as the sheet: one cell far right and one far down make
        // a large sheet of two cells. A row with a style of its own has it in every column
        int[] wide = new int[n];
        Object[][] values = new Object[n][];
        Object[][][] held = new Object[n][][];
        Node[][] formulas = new Node[n][];
        boolean[][][] flags = new boolean[n][][];
        String[][] formats = new String[n][];
        CellStyle[][] styles = new CellStyle[n][];
        // the notes and links of the rows, where there are any: a row moves whole
        Object[][] notes = new Object[n][];
        for (int i = 0; i < n; i++) {
            Cell[] cells = rowCells(firstRow + i);
            int cols = rowStyle(firstRow + i) != null ? usedColumns : cells == null ? 0
                    : Math.min(cells.length, usedColumns);
            wide[i] = cols;
            values[i] = new Object[cols];
            held[i] = new Object[cols][];
            formulas[i] = new Node[cols];
            flags[i] = new boolean[cols][];
            formats[i] = new String[cols];
            styles[i] = new CellStyle[cols];
            for (int c = 0; c < cols; c++) {
                Cell cl = cell(firstRow + i, c);
                formulas[i][c] = cl == null ? null : cl.formula;
                flags[i][c] = cl == null || cl.formula == null ? null
                        : new boolean[] {cl.arrayFormula && cl.arrayRows * cl.arrayCols == 1, cl.implicit};
                values[i][c] = plainValue(firstRow + i, c);
                held[i][c] = WorkbookHistory.hold(cl);
                formats[i][c] = getCellFormat(firstRow + i, c);
                styles[i][c] = getCellStyle(firstRow + i, c);
                if (cl != null && (cl.comment != null || cl.link != null)) {
                    if (notes[i] == null) {
                        notes[i] = new Object[cols * 3];
                    }
                    notes[i][c * 3] = cl.comment;
                    notes[i][c * 3 + 1] = cl.liveThread();
                    notes[i][c * 3 + 2] = cl.link;
                }
            }
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            for (int i = 0; i < n; i++) {
                int src = order[i];
                if (src == i) {
                    continue;
                }
                int row = firstRow + i;
                for (int c = 0; c < Math.max(wide[src], wide[i]); c++) {
                    boolean within = c < wide[src];
                    if (!within && cell(row, c) == null && rowStyle(row) == null) {
                        continue;
                    }
                    // past the cells of the row that comes here are its column's styles
                    int[] past = within ? null : columnStyle(c);
                    String format = within ? formats[src][c] : workbook.format(past == null ? 0 : past[0]).code();
                    CellStyle style = within ? styles[src][c] : workbook.style(past == null ? 0 : past[1]);
                    Node f = within ? formulas[src][c] : null;
                    if (f != null) {
                        Node moved = FormulaParser.shift(f, i - src, 0);
                        putFormula(row, c, FormulaParser.display(moved), moved);
                        evaluateAs(row, c, flags[src][c][0], flags[src][c][1]);
                    } else {
                        putHeld(row, c, within ? values[src][c] : null, within ? held[src][c] : null);
                    }
                    // only where it differs: setting one makes a cell, and fixes an
                    // automatic format in place
                    if (!format.equals(getCellFormat(row, c))) {
                        setCellFormat(row, c, format);
                    }
                    setCellStyle(row, c, style);
                    if (notes[i] != null || notes[src] != null) {
                        Object[] from = notes[src] == null || !within ? new Object[c * 3 + 3] : notes[src];
                        threadComment(row, c, from[c * 3] instanceof String ? (String) from[c * 3] : null,
                                from[c * 3 + 1] instanceof ThreadedComment[]
                                ? (ThreadedComment[]) from[c * 3 + 1] : null);
                        annotate(row, c, PROP_LINK, from[c * 3 + 2] instanceof String
                                ? (String) from[c * 3 + 2] : null);
                    }
                }
            }
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    // A merge sort of row indices by their keys: stable, which the device library's sorts
    // of objects do not promise, and with no boxing of the indices.
    private static void sortOrder(int[] order, Object[] keys, boolean ascending) {
        int[] tmp = new int[order.length];
        for (int width = 1; width < order.length; width *= 2) {
            for (int lo = 0; lo < order.length - width; lo += 2 * width) {
                int mid = lo + width;
                int hi = Math.min(lo + 2 * width, order.length);
                int a = lo;
                int b = mid;
                int k = lo;
                while (a < mid && b < hi) {
                    if (compareKeys(keys[order[b]], keys[order[a]], ascending) < 0) {
                        tmp[k++] = order[b++];
                    } else {
                        tmp[k++] = order[a++];
                    }
                }
                while (a < mid) {
                    tmp[k++] = order[a++];
                }
                while (b < hi) {
                    tmp[k++] = order[b++];
                }
                System.arraycopy(tmp, lo, order, lo, hi - lo);
            }
        }
    }

    private static int compareKeys(Object x, Object y, boolean ascending) {
        boolean xe = x == null || "".equals(x);
        boolean ye = y == null || "".equals(y);
        if (xe || ye) {
            // empty cells go last whichever way the rows are sorted
            return xe == ye ? 0 : (xe ? 1 : -1);
        }
        int r;
        if (x instanceof Number && y instanceof Number) {
            double a = ((Number) x).doubleValue();
            double b = ((Number) y).doubleValue();
            r = a < b ? -1 : (a > b ? 1 : 0);
        } else if (x instanceof Number) {
            r = -1;
        } else if (y instanceof Number) {
            r = 1;
        } else {
            String a = x.toString();
            String b = y.toString();
            r = a.compareToIgnoreCase(b);
        }
        return ascending ? r : -r;
    }

    /// Removes rows. A formula that referred to a removed cell evaluates to `#REF!`; a range
    /// that included removed rows shrinks.
    ///
    /// #### Parameters
    ///
    /// - `row`: the first row of the sheet to remove
    ///
    /// - `count`: how many rows to remove
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a row outside the sheet or a negative count
    public void removeRows(int row, int count) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (count < 0 || row < 0 || row > Node.MAX_ROW) {
                throw new IllegalArgumentException("Not a row of the sheet, or a negative count: " + row + ", " + count);
            }
            if (count == 0) {
                return;
            }
            // no more than reach the edge of the grid, so that no position overflows
            count = Math.min(count, Node.MAX_ROW + 1 - row);
            recordStructure(history, true, row, count, false);
            dissolveCrossed(true, row, count, false);
            for (int i = 0; i < count && row < rows.size(); i++) {
                orphan(rows.remove(row));
            }
            renumber();
            shiftKeys(outlineLevels, row, -count, Node.MAX_ROW);
            hiddenRows.shift(row, -count, Node.MAX_ROW);
            shiftKeys(rowHeights, row, -count, Node.MAX_ROW);
            shiftKeys(rowStyles, row, -count, Node.MAX_ROW);
            for (int i = merges.size() - 1; i >= 0; i--) {
                int[] m = merges.get(i);
                if (m[0] >= row && m[2] < row + count) {
                    merges.remove(i);
                    continue;
                }
                m[0] = m[0] >= row + count ? m[0] - count : Math.min(m[0], row);
                m[2] = m[2] >= row + count ? m[2] - count : Math.min(m[2], row - 1);
                if (m[0] == m[2] && m[1] == m[3]) {
                    // one cell is no merge, and Excel repairs a file that says it is
                    merges.remove(i);
                }
            }
            workbook.restructured(this, true, row, -count);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// Inserts empty columns. Formulas follow the cells that move.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column the first new column becomes
    ///
    /// - `count`: how many columns to insert
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a column outside the sheet or a negative count
    public void insertColumns(int column, int count) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (count < 0 || column < 0 || column > Node.MAX_COL) {
                throw new IllegalArgumentException("Not a column of the sheet, or a negative count: " + column + ", " + count);
            }
            if (count == 0) {
                return;
            }
            // no more than reach the edge of the grid, so that no position overflows
            count = Math.min(count, Node.MAX_COL + 1 - column);
            if (column < usedColumns && (long) usedColumns - 1 + count > Node.MAX_COL) {
                throw new IllegalArgumentException("Inserting " + count + " columns pushes column " + usedColumns
                        + " past the last column of a sheet, " + (Node.MAX_COL + 1));
            }
            recordStructure(history, false, column, count, true);
            dissolveCrossed(false, column, count, true);
            for (int r = 0; r < rows.size(); r++) {
                Cell[] cells = rows.get(r);
                if (cells == null || cells.length <= column) {
                    continue;
                }
                Cell[] grown = new Cell[cells.length + count];
                System.arraycopy(cells, 0, grown, 0, column);
                System.arraycopy(cells, column, grown, column + count, cells.length - column);
                rows.set(r, grown);
            }
            if (column < usedColumns) {
                usedColumns += count;
            }
            renumber();
            shiftKeys(columnWidths, column, count, Node.MAX_COL);
            shiftColumnStyles(column, count);
            hiddenColumns.shift(column, count, Node.MAX_COL);
            for (int i = merges.size() - 1; i >= 0; i--) {
                int[] m = merges.get(i);
                if (m[1] >= column) {
                    m[1] += count;
                }
                if (m[3] >= column) {
                    m[3] += count;
                }
                if (m[3] > Node.MAX_COL) {
                    merges.remove(i);
                }
            }
            workbook.restructured(this, false, column, count);
            if (history == null || !history.isReplaying()) {
                nameNewColumns(column, count);
            }
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// Removes columns. A formula that referred to a removed cell evaluates to `#REF!`.
    ///
    /// #### Parameters
    ///
    /// - `column`: the first column to remove
    ///
    /// - `count`: how many columns to remove
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a column outside the sheet or a negative count
    public void removeColumns(int column, int count) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (count < 0 || column < 0 || column > Node.MAX_COL) {
                throw new IllegalArgumentException("Not a column of the sheet, or a negative count: " + column + ", " + count);
            }
            if (count == 0) {
                return;
            }
            // no more than reach the edge of the grid, so that no position overflows
            count = Math.min(count, Node.MAX_COL + 1 - column);
            recordStructure(history, false, column, count, false);
            dissolveCrossed(false, column, count, false);
            // the cells go only as far as the data, but references move by the whole count
            int n = Math.max(0, Math.min(count, usedColumns - column));
            for (int r = 0; r < rows.size(); r++) {
                Cell[] cells = rows.get(r);
                if (cells == null || cells.length <= column) {
                    continue;
                }
                int end = Math.min(cells.length, column + n);
                Cell[] removed = new Cell[end - column];
                System.arraycopy(cells, column, removed, 0, removed.length);
                orphan(removed);
                Cell[] shrunk = new Cell[cells.length - removed.length];
                System.arraycopy(cells, 0, shrunk, 0, column);
                System.arraycopy(cells, end, shrunk, column, cells.length - end);
                rows.set(r, shrunk);
            }
            usedColumns -= n;
            renumber();
            shiftKeys(columnWidths, column, -count, Node.MAX_COL);
            shiftColumnStyles(column, -count);
            hiddenColumns.shift(column, -count, Node.MAX_COL);
            for (int i = merges.size() - 1; i >= 0; i--) {
                int[] m = merges.get(i);
                if (m[1] >= column && m[3] < column + count) {
                    merges.remove(i);
                    continue;
                }
                m[1] = m[1] >= column + count ? m[1] - count : Math.min(m[1], column);
                m[3] = m[3] >= column + count ? m[3] - count : Math.min(m[3], column - 1);
                if (m[0] == m[2] && m[1] == m[3]) {
                    // one cell is no merge, and Excel repairs a file that says it is
                    merges.remove(i);
                }
            }
            workbook.restructured(this, false, column, -count);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    private static void orphan(Cell[] cells) {
        if (cells != null) {
            for (int i = 0; i < cells.length; i++) {
                if (cells[i] != null) {
                    cells[i].sheet = null;
                }
            }
        }
    }

    private void renumber() {
        for (int r = 0; r < rows.size(); r++) {
            Cell[] cells = rows.get(r);
            if (cells == null) {
                continue;
            }
            for (int c = 0; c < cells.length; c++) {
                if (cells[c] != null) {
                    cells[c].row = r;
                    cells[c].col = c;
                }
            }
        }
    }

    /// Moves the entries of a map keyed by row or column to where the rows or columns went.
    private static <T> void shiftKeys(HashMap<Integer, T> map, int at, int delta, int max) {
        if (map.isEmpty()) {
            return;
        }
        HashMap<Integer, T> moved = new HashMap<Integer, T>();
        for (Map.Entry<Integer, T> e : map.entrySet()) {
            int k = e.getKey().intValue();
            if (k < at) {
                moved.put(e.getKey(), e.getValue());
            } else if ((delta > 0 || k >= at - delta) && (long) k + delta <= max) {
                // a key pushed past the edge of the grid leaves it, as a merge does
                moved.put(Integer.valueOf(k + delta), e.getValue());
            }
        }
        map.clear();
        map.putAll(moved);
    }

    // ------------------------------------------------------------------ presentation

    /// Describes the columns of the sheet for a [com.codename1.ui.table.DataGrid]: the kind
    /// of each -- number, date, logical, text -- from the values it holds, a formatter that
    /// shows values in the number format most of the column's cells have, and the width the
    /// file gave the column.
    ///
    /// The columns describe the sheet as it is now. Call this again after loading other data
    /// into it.
    ///
    /// #### Returns
    ///
    /// one column per column of the sheet
    public GridColumn[] createColumns() {
        // as many columns as the table model shows, so a sheet given a minimum
        // size has a column for every one it shows
        int count = getColumnCount();
        GridColumn[] out = new GridColumn[count];
        SheetCells.Styler styler = new SheetCells.Styler(this);
        int first = offset();
        int last = Math.min(rows.size(), first + 500);
        for (int col = 0; col < count; col++) {
            int numbers = 0;
            int dates = 0;
            int logicals = 0;
            int texts = 0;
            HashMap<Integer, int[]> formatCounts = new HashMap<Integer, int[]>();
            for (int r = first; r < last; r++) {
                Cell c = cell(r, col);
                if (c == null) {
                    continue;
                }
                Object v = workbook.valueOf(c);
                if (v instanceof Double) {
                    if (workbook.format(c.format).isDate()) {
                        dates++;
                    } else {
                        numbers++;
                    }
                    Integer key = Integer.valueOf(c.format);
                    int[] n = formatCounts.get(key);
                    if (n == null) {
                        n = new int[1];
                        formatCounts.put(key, n);
                    }
                    n[0]++;
                } else if (v instanceof Boolean) {
                    logicals++;
                } else if (v instanceof String) {
                    texts++;
                }
            }
            int format = 0;
            int best = 0;
            for (Map.Entry<Integer, int[]> e : formatCounts.entrySet()) {
                int n = e.getValue()[0];
                if (n > best || n == best && e.getKey().intValue() < format) {
                    best = n;
                    format = e.getKey().intValue();
                }
            }
            GridColumn column = new GridColumn(col, getColumnName(col));
            int total = numbers + dates + logicals + texts;
            CellFormat cellFormat = workbook.format(format);
            if (total == 0) {
                column.setKind(GridColumn.Kind.AUTO);
            } else if (dates == total && !cellFormat.isTimeOnly()) {
                column.setKind(GridColumn.Kind.DATE);
            } else if (numbers + dates == total) {
                column.setKind(GridColumn.Kind.NUMBER);
            } else if (logicals == total) {
                column.setKind(GridColumn.Kind.BOOLEAN);
            } else if (texts == total) {
                column.setKind(GridColumn.Kind.TEXT);
            } else {
                column.setKind(GridColumn.Kind.AUTO);
            }
            if (logicals != total || total == 0) {
                column.setFormatter(new Formatter(workbook, cellFormat));
            }
            // the formatter is the column's: what the grid sorts, filters and groups by. The
            // cells are painted and edited one by one, each in its own format
            column.setRenderer(new SheetCells.Renderer(this));
            column.setEditor(new SheetCells.Editor(this));
            column.setStyler(styler);
            float mm = getColumnWidthMM(col);
            if (mm > 0) {
                column.setWidthMM(mm);
            }
            out[col] = column;
        }
        return out;
    }

    /// Shows the values of a column in its number format. What is typed goes to the sheet as
    /// text, which reads it the way a spreadsheet reads what is typed into a cell.
    private static final class Formatter implements GridFormatter {
        private final Workbook workbook;
        private final CellFormat format;

        Formatter(Workbook workbook, CellFormat format) {
            this.workbook = workbook;
            this.format = format;
        }

        @Override
        public String format(Object value) {
            Object v = value;
            if (v instanceof Date) {
                v = Double.valueOf(workbook.toSerial((Date) v));
            }
            return format.format(v, workbook.isDate1904());
        }

        @Override
        public Object parse(String text, Object previous) {
            return text;
        }
    }

    /// The width in millimetres of a column no file sized: eight and a bit
    /// widths of the digit zero in the grid's cell font, plus its padding, so
    /// a short word or an eight digit number fits whatever size the theme's
    /// text is. 0 before the display exists, which leaves the grid to measure.
    private static float defaultColumnMM() {
        if (!Display.isInitialized()) {
            return 0;
        }
        Style st = UIManager.getInstance().getComponentStyle("DataGridRow");
        int px = (int) (st.getFont().charWidth('0') * DEFAULT_COLUMN_CHARACTERS)
                + st.getPaddingLeftNoRTL() + st.getPaddingRightNoRTL();
        int perMM = Display.getInstance().convertToPixels(10f);
        return perMM <= 0 ? 0 : px * 10f / perMM;
    }

    /// The width of a column.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// the width in characters of the default font, the unit spreadsheet files use; 0 when
    /// the column has the default width
    public double getColumnWidth(int column) {
        Double w = columnWidths.get(Integer.valueOf(column));
        return w == null ? 0 : w.doubleValue();
    }

    /// Sets the width of a column.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `width`: the width in characters of the default font; 0 for the default width, and
    ///   more than 1000 is 1000
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a width that is negative, not a number or infinite, which
    ///   no file can hold, or a column outside the sheet
    public void setColumnWidth(int column, double width) {
        if (Double.isNaN(width) || Double.isInfinite(width) || width < 0) {
            throw new IllegalArgumentException("Not a column width: " + width);
        }
        // a damaged file may ask for any number, and every point of it is printed
        double characters = Math.min(width, MAX_COLUMN_CHARACTERS);
        if (column < 0 || column > Node.MAX_COL) {
            throw new IllegalArgumentException("No such column: " + column);
        }
        if (characters == getColumnWidth(column)) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.width(this, column);
            }
            if (characters > 0) {
                columnWidths.put(Integer.valueOf(column), Double.valueOf(characters));
            } else {
                columnWidths.remove(Integer.valueOf(column));
            }
            workbook.columnWidthChanged(this, column);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// The width of a column in millimetres, as a grid shows it: the width the column was
    /// given, or the default width of a spreadsheet column in the grid's font.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// the width in millimetres; 0 when there is no width and no display to measure one with
    public float getColumnWidthMM(int column) {
        Double width = columnWidths.get(Integer.valueOf(column));
        if (width != null && width.doubleValue() > 0) {
            return (float) (width.doubleValue() * MM_PER_CHARACTER);
        }
        return defaultColumnMM();
    }

    /// Sets the width of a column in millimetres, as a grid measures it, kept in the
    /// characters spreadsheet files use.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `mm`: the width in millimetres; 0 for the default width
    public void setColumnWidthMM(int column, float mm) {
        setColumnWidth(column, Math.max(0, mm) / MM_PER_CHARACTER);
    }

    /// The outline level of a row: how deep it is nested in the groups a spreadsheet can
    /// collapse.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// #### Returns
    ///
    /// the level, 0 for a row in no group
    public int getRowOutlineLevel(int row) {
        Integer level = outlineLevels.get(Integer.valueOf(row));
        return level == null ? 0 : level.intValue();
    }

    /// Sets the outline level of a row.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `level`: the level, 0 to 7
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a row outside the sheet, or a level outside 0 to 7,
    ///   the levels the file formats hold
    public void setRowOutlineLevel(int row, int level) {
        if (row < 0 || row > Node.MAX_ROW) {
            throw new IllegalArgumentException("No such row: " + row);
        }
        if (level < 0 || level > 7) {
            throw new IllegalArgumentException("Not an outline level, 0 to 7: " + level);
        }
        if (level > 0) {
            outlineLevels.put(Integer.valueOf(row), Integer.valueOf(level));
        } else {
            outlineLevels.remove(Integer.valueOf(row));
        }
    }

    /// Whether a row is hidden: kept, calculated and saved, but not shown.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// #### Returns
    ///
    /// true when hidden
    public boolean isRowHidden(int row) {
        return hiddenRows.contains(row);
    }

    /// Hides or shows a row.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `hidden`: true to hide it
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a row outside the sheet
    public void setRowHidden(int row, boolean hidden) {
        if (row < 0 || row > Node.MAX_ROW) {
            throw new IllegalArgumentException("No such row: " + row);
        }
        setHidden(hiddenRows, row, -1, hidden);
    }

    /// Whether a column is hidden: kept, calculated and saved, but not shown.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// true when hidden
    public boolean isColumnHidden(int column) {
        return hiddenColumns.contains(column);
    }

    /// Hides or shows a column.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `hidden`: true to hide it
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a column outside the sheet
    public void setColumnHidden(int column, boolean hidden) {
        if (column < 0 || column > Node.MAX_COL) {
            throw new IllegalArgumentException("No such column: " + column);
        }
        setHidden(hiddenColumns, -1, column, hidden);
    }

    private void setHidden(LineSet lines, int row, int column, boolean hidden) {
        int line = row >= 0 ? row : column;
        if (lines.contains(line) == hidden) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.hidden(this, row, column, !hidden);
            }
            lines.set(line, line, hidden);
            workbook.visibilityChanged(this);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// Whether any row of the sheet is hidden.
    ///
    /// #### Returns
    ///
    /// true when a row is hidden
    public boolean hasHiddenRows() {
        return !hiddenRows.isEmpty();
    }

    /// One past the last hidden row, which may hold nothing: a writer writes rows that far.
    int hiddenRowExtent() {
        return hiddenRows.extent();
    }

    /// One past the last hidden column.
    int hiddenColumnExtent() {
        return hiddenColumns.extent();
    }

    // the hidden rows or columns as runs of first and last
    List<int[]> hiddenRuns(boolean byRow) {
        return (byRow ? hiddenRows : hiddenColumns).runs();
    }

    // for a reader: hides a run of rows or columns, which may be all there are
    void loadHidden(boolean byRow, int first, int last) {
        int end = Math.min(last, byRow ? Node.MAX_ROW : Node.MAX_COL);
        if (first >= 0 && first <= end) {
            (byRow ? hiddenRows : hiddenColumns).set(first, end, true);
        }
    }

    /// One past the last row with an outline level, which may hold nothing: a writer
    /// writes rows that far so that a group of empty rows is kept.
    int outlineExtent() {
        int last = 0;
        for (Integer row : outlineLevels.keySet()) {
            last = Math.max(last, row.intValue() + 1);
        }
        return last;
    }

    /// One past the last column with a width of its own: how far a copy of the sheet's
    /// layout has to look.
    ///
    /// #### Returns
    ///
    /// the column after the last one with a width, 0 when none has one
    public int getWidthExtent() {
        return widthExtent();
    }

    /// One past the last column with a width of its own.
    int widthExtent() {
        int last = 0;
        for (Integer col : columnWidths.keySet()) {
            last = Math.max(last, col.intValue() + 1);
        }
        return last;
    }

    /// The number of rows at the top that stay in place while the rest scrolls.
    ///
    /// #### Returns
    ///
    /// the count of frozen rows
    public int getFrozenRows() {
        return frozenRows;
    }

    /// The number of columns at the left that stay in place while the rest scrolls.
    ///
    /// #### Returns
    ///
    /// the count of frozen columns
    public int getFrozenColumns() {
        return frozenColumns;
    }

    /// Sets the rows and columns that stay in place while the rest of the sheet scrolls.
    ///
    /// #### Parameters
    ///
    /// - `rows`: the count of rows at the top
    ///
    /// - `columns`: the count of columns at the left
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a negative count, or one that leaves no row or column
    ///   of the sheet to scroll
    public void setFrozenPanes(int rows, int columns) {
        if (rows < 0 || rows > Node.MAX_ROW || columns < 0 || columns > Node.MAX_COL) {
            throw new IllegalArgumentException("Not a frozen pane of the sheet: " + rows + " rows, " + columns + " columns");
        }
        frozenRows = rows;
        frozenColumns = columns;
    }

    /// The color of the sheet's tab, as a spreadsheet's tab strip shows it.
    ///
    /// #### Returns
    ///
    /// the color as 0xRRGGBB, or -1 when the tab has none of its own
    public int getTabColor() {
        return tabColor;
    }

    /// Colors the sheet's tab. Spreadsheet files record it per sheet, and undo takes it back.
    ///
    /// #### Parameters
    ///
    /// - `rgb`: the color as 0xRRGGBB, or -1 for none
    public void setTabColor(int rgb) {
        int c = rgb < 0 ? -1 : rgb & 0xffffff;
        // any colour set here replaces a theme or palette colour the file had
        tabColorAttributes = null;
        if (c == tabColor) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.property(this, PROP_TAB_COLOR, -1, -1, Integer.valueOf(tabColor));
            }
            tabColor = c;
            workbook.sheetsChanged();
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// Whether the sheet is protected: its cells are kept from editing until it is
    /// unprotected, as a spreadsheet's sheet protection does. Formulas still calculate.
    ///
    /// #### Returns
    ///
    /// true when protected
    public boolean isProtected() {
        return protectedSheet;
    }

    /// Protects the sheet's cells from editing, or lets them be edited again. A grid that
    /// shows the sheet stops offering to edit its cells; the calls of this class still change
    /// them, as an application's own code is not a person typing.
    ///
    /// #### Parameters
    ///
    /// - `p`: true to protect
    public void setProtected(boolean p) {
        if (p != protectedSheet) {
            protect(p, null);
        }
    }

    // both at once, so that a listener that saves the sheet saves the protection whole
    private void protect(boolean p, String[] attributes) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.property(this, PROP_PROTECTED, -1, -1,
                        new Object[] {Boolean.valueOf(protectedSheet), protectionAttributes});
            }
            protectionAttributes = attributes;
            protectedSheet = p;
            workbook.sheetsChanged();
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// The height a row was given.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// #### Returns
    ///
    /// the height in points, the unit spreadsheet files use; 0 when the row has the default height
    public double getRowHeight(int row) {
        Double h = rowHeights.get(Integer.valueOf(row));
        return h == null ? 0 : h.doubleValue();
    }

    /// Sets the height of a row.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    ///
    /// - `points`: the height in points; 0 for the default height
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a height that is negative, not a number, infinite or
    ///   past the 409.5 points files allow, or a row outside the sheet
    public void setRowHeight(int row, double points) {
        if (Double.isNaN(points) || Double.isInfinite(points) || points < 0 || points > MAX_ROW_POINTS) {
            throw new IllegalArgumentException("Not a row height: " + points);
        }
        if (row < 0 || row > Node.MAX_ROW) {
            throw new IllegalArgumentException("No such row: " + row);
        }
        if (Double.compare(points, getRowHeight(row)) == 0) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.property(this, PROP_ROW_HEIGHT, row, -1, Double.valueOf(getRowHeight(row)));
            }
            if (points > 0) {
                rowHeights.put(Integer.valueOf(row), Double.valueOf(points));
            } else {
                rowHeights.remove(Integer.valueOf(row));
            }
            workbook.visibilityChanged(this);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    /// The comment on a cell, as a spreadsheet shows in a note beside it.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    /// - `column`: the column of the sheet
    ///
    /// #### Returns
    ///
    /// the comment's text, or null when the cell has none
    public String getCellComment(int row, int column) {
        Cell c = cell(row, column);
        return c == null ? null : c.comment;
    }

    /// Puts a comment on a cell, replaces it, or with null removes it. The comment moves with
    /// the cell when rows or columns are inserted or removed, is saved with the file, and undo
    /// takes it back.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    /// - `column`: the column of the sheet
    /// - `text`: the comment, or null or empty for none
    public void setCellComment(int row, int column, String text) {
        annotate(row, column, PROP_COMMENT, text == null || text.length() == 0 ? null : text);
    }

    /// The comment thread on a cell: the comment first, then its replies in order. A cell with
    /// only a plain comment answers one entry, the comment, with the id `legacy-row-column`
    /// and no author.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    /// - `column`: the column of the sheet
    ///
    /// #### Returns
    ///
    /// the entries, empty when the cell has no comment
    public List<ThreadedComment> getThreadedComments(int row, int column) {
        ArrayList<ThreadedComment> out = new ArrayList<ThreadedComment>();
        Cell c = cell(row, column);
        if (c == null || c.comment == null) {
            return out;
        }
        ThreadedComment[] t = c.liveThread();
        if (t == null) {
            out.add(new ThreadedComment("legacy-" + row + "-" + column, null, "", "", c.comment, false));
        } else {
            for (ThreadedComment e : t) {
                out.add(e);
            }
        }
        return out;
    }

    /// Replaces the comment thread of a cell, or with null or an empty list removes the
    /// comment. The plain comment, [#getCellComment(int, int)], is kept as the entries'
    /// text, one `author: text` line each, for readers that know no threads.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    /// - `column`: the column of the sheet
    /// - `thread`: the comment first and then its replies, or null or empty for none
    public void setThreadedComments(int row, int column, List<ThreadedComment> thread) {
        if (thread == null || thread.isEmpty()) {
            threadComment(row, column, null, null);
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (ThreadedComment e : thread) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            if (e.author.length() > 0) {
                sb.append(e.author).append(": ");
            }
            sb.append(e.text);
        }
        String legacy = sb.length() == 0 ? " " : sb.toString();
        threadComment(row, column, legacy, thread.toArray(new ThreadedComment[thread.size()]));
    }

    // a cell's comment and its thread as one undo step: a reply, a resolve or a delete is
    // taken back whole, and a resolve -- which leaves the plain text as it was -- is a step too
    private void threadComment(int row, int column, String legacy, ThreadedComment[] thread) {
        Cell old = cell(row, column);
        String wasText = old == null ? null : old.comment;
        ThreadedComment[] wasThread = old == null ? null : old.liveThread();
        if ((wasText == null ? legacy == null : wasText.equals(legacy)) && sameThread(wasThread, thread)) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.property(this, PROP_COMMENT, row, column, new Object[] {wasText, wasThread});
            }
            Cell c = legacy == null && old == null ? null : ensure(row, column);
            if (c != null) {
                c.comment = legacy;
                c.thread = thread;
                c.threadText = thread == null ? null : legacy;
            }
            fire(row, column);
            workbook.styleChanged(this, row, column);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    private static boolean sameThread(ThreadedComment[] a, ThreadedComment[] b) {
        if (a == null || b == null) {
            return a == b; // NOPMD CompareObjectsWithEquals - both null
        }
        if (a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) { // NOPMD CompareObjectsWithEquals - entries are immutable values replaced, never edited
                return false;
            }
        }
        return true;
    }

    /// The cells that carry a comment.
    ///
    /// #### Returns
    ///
    /// `{row, column}` pairs in row-major order; empty when none
    public int[][] getCommentedCells() {
        ArrayList<int[]> out = new ArrayList<int[]>();
        for (int r = 0; r < usedRows(); r++) {
            Cell[] cells = rowCells(r);
            if (cells == null) {
                continue;
            }
            for (Cell c : cells) {
                if (c != null && c.comment != null) {
                    out.add(new int[]{c.row, c.col});
                }
            }
        }
        return out.toArray(new int[out.size()][]);
    }

    /// The cells that carry a comment or a link, for a view to mark them.
    ///
    /// #### Returns
    ///
    /// row and column pairs, `{row0, column0, row1, column1, ...}`, in row order; empty when none
    public int[] getAnnotatedCells() {
        int n = 0;
        int[] out = new int[16];
        for (int r = 0; r < usedRows(); r++) {
            Cell[] cells = rowCells(r);
            if (cells == null) {
                continue;
            }
            for (Cell c : cells) {
                if (c != null && (c.comment != null || c.link != null)) {
                    if (n + 2 > out.length) {
                        int[] grown = new int[out.length * 2];
                        System.arraycopy(out, 0, grown, 0, n);
                        out = grown;
                    }
                    out[n++] = c.row;
                    out[n++] = c.col;
                }
            }
        }
        int[] exact = new int[n];
        System.arraycopy(out, 0, exact, 0, n);
        return exact;
    }

    /// Where a cell links to.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    /// - `column`: the column of the sheet
    ///
    /// #### Returns
    ///
    /// the link, a URL or a place in the workbook such as `#Sheet2!A1`; null when none
    public String getCellLink(int row, int column) {
        Cell c = cell(row, column);
        return c == null ? null : c.link;
    }

    /// Links a cell to a URL, or to a place in the workbook written `#Sheet2!A1`, or with null
    /// removes its link. The cell keeps its value, which is the text the link shows.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the sheet
    /// - `column`: the column of the sheet
    /// - `target`: the link, or null or empty for none
    public void setCellLink(int row, int column, String target) {
        annotate(row, column, PROP_LINK, target == null || target.length() == 0 ? null : target);
    }

    // a link's tooltip and display text just read, kept until the link changes
    void keepLinkAttributes(int row, int column, String[] attributes) {
        ensure(row, column).linkAttributes = attributes;
    }

    // the source markup of a comment just read, kept for a save while the text stays the same
    void keepCommentSource(int row, int column, String rich, String text, String author, String tail) {
        Cell c = ensure(row, column);
        c.commentTail = tail;
        c.commentRich = rich;
        c.commentRichText = text;
        c.commentAuthor = author;
    }

    private void annotate(int row, int column, int kind, String text) {
        String was = kind == PROP_COMMENT ? getCellComment(row, column) : getCellLink(row, column);
        if (was == null ? text == null : was.equals(text)) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.property(this, kind, row, column, was);
            }
            Cell c = ensure(row, column);
            if (kind == PROP_COMMENT) {
                c.comment = text;
            } else {
                c.link = text;
                c.linkAttributes = null;
            }
            fire(row, column);
            workbook.styleChanged(this, row, column);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    // one past the last row given a height of its own
    int rowHeightExtent() {
        int n = 0;
        for (Integer r : rowHeights.keySet()) {
            n = Math.max(n, r.intValue() + 1);
        }
        return n;
    }

    static final int PROP_TAB_COLOR = 0;
    static final int PROP_PROTECTED = 1;
    static final int PROP_ROW_HEIGHT = 2;
    static final int PROP_COMMENT = 3;
    static final int PROP_LINK = 4;
    static final int PROP_CONDITIONAL = 5;
    static final int PROP_VALIDATION = 6;
    // every hidden row (index 0) or column (1), as a LineSet
    static final int PROP_HIDDEN = 7;
    static final int PROP_OUTLINE = 8;
    static final int PROP_MINIMUM = 9;

    private void restoreHidden(boolean byRow, LineSet was) {
        LineSet now = byRow ? hiddenRows : hiddenColumns;
        if (now.same(was)) {
            return;
        }
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.property(this, PROP_HIDDEN, byRow ? 0 : 1, -1, now.copy());
            }
            if (byRow) {
                hiddenRows = was.copy();
            } else {
                hiddenColumns = was.copy();
            }
            fireAll();
            workbook.sheetsChanged();
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    // undo of an edit of a cell whose formula could not be read: its text and the value its file
    // stored come back as they were
    void restoreUnread(int row, int column, String text, boolean ods, Object value) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.cell(this, row, column);
            }
            Cell c = ensure(row, column);
            dissolveArray(c);
            clearFormula(c);
            c.value = value;
            c.formulaText = text;
            c.odsSyntax = ods;
            c.state = Cell.CLEAN;
            workbook.cellChanged(this, row, column);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }
    /// Excel's ceiling. Its dialog says 409, but the files store twips and Excel itself writes
    /// 8190 of them, 409.5 points, for a row dragged to the limit; a file saying so is valid.
    private static final double MAX_ROW_POINTS = 409.5;

    // wider than any spreadsheet makes a column: Excel stops at 255 characters
    private static final double MAX_COLUMN_CHARACTERS = 1000;

    // undo putting a property back as it was
    void restoreProperty(int kind, int index, int column, Object value) {
        if (kind == PROP_COMMENT && value instanceof Object[]) {
            Object[] v = (Object[]) value;
            threadComment(index, column, v[0] instanceof String ? (String) v[0] : null,
                    v[1] instanceof ThreadedComment[] ? (ThreadedComment[]) v[1] : null);
            return;
        }
        if (kind == PROP_COMMENT || kind == PROP_LINK) {
            annotate(index, column, kind, value instanceof String ? (String) value : null);
            return;
        }
        if (kind == PROP_TAB_COLOR && value instanceof Integer) {
            setTabColor(((Integer) value).intValue());
        } else if (kind == PROP_PROTECTED && value instanceof Object[]) {
            Object[] v = (Object[]) value;
            // with the password and the locks it was read with
            protect(Boolean.TRUE.equals(v[0]), v[1] instanceof String[] ? (String[]) v[1] : null);
        } else if (kind == PROP_MINIMUM && value instanceof Integer) {
            if (workbook.history != null) {
                workbook.history.property(this, PROP_MINIMUM, -1, -1, Integer.valueOf(minimumRows));
            }
            minimumRows = ((Integer) value).intValue();
            fireAll();
        } else if (kind == PROP_HIDDEN && value instanceof LineSet) {
            restoreHidden(index == 0, (LineSet) value);
        } else if (kind == PROP_ROW_HEIGHT && value instanceof Double) {
            setRowHeight(index, ((Double) value).doubleValue());
        } else if (kind == PROP_OUTLINE && value instanceof Integer) {
            setRowOutlineLevel(index, ((Integer) value).intValue());
        } else if (kind == PROP_CONDITIONAL && value instanceof List) {
            ArrayList<ConditionalFormat> next = new ArrayList<ConditionalFormat>();
            for (Object o : (List<?>) value) {
                if (o instanceof ConditionalFormat) {
                    next.add((ConditionalFormat) o);
                }
            }
            setConditionalFormats(next);
        } else if (kind == PROP_VALIDATION && value instanceof List) {
            ArrayList<DataValidation> next = new ArrayList<DataValidation>();
            for (Object o : (List<?>) value) {
                if (o instanceof DataValidation) {
                    next.add((DataValidation) o);
                }
            }
            setDataValidations(next);
        }
    }

    /// Whether the sheet is shown with grid lines between its cells, as it is unless a file or
    /// the application turned them off. Spreadsheet files record it per sheet.
    ///
    /// #### Returns
    ///
    /// true when grid lines show
    public boolean isGridLinesShown() {
        return gridLines;
    }

    /// Shows or hides the grid lines between the sheet's cells. A grid built by
    /// `createColumns` reads this when it is configured; one that shows the sheet already
    /// is told by its application.
    ///
    /// #### Parameters
    ///
    /// - `shown`: true to show them
    public void setGridLinesShown(boolean shown) {
        gridLines = shown;
    }

    /// Whether cells holding a formula show the formula instead of its result, as a
    /// spreadsheet's formula view does. Spreadsheet files record it per sheet.
    ///
    /// #### Returns
    ///
    /// true when formulas show
    public boolean isFormulasShown() {
        return formulasShown;
    }

    /// Shows formulas in place of their results, or results again. Nothing is recalculated
    /// and no value changes; only what a grid paints.
    ///
    /// #### Parameters
    ///
    /// - `shown`: true to show formulas
    public void setFormulasShown(boolean shown) {
        formulasShown = shown;
    }

    /// Merges a rectangle of cells into one, as the file formats record it. The value shown
    /// is the one of the top left cell. A single cell is no merge, and nothing is recorded for it.
    ///
    /// #### Parameters
    ///
    /// - `firstRow`: the top row
    ///
    /// - `firstColumn`: the left column
    ///
    /// - `lastRow`: the bottom row
    ///
    /// - `lastColumn`: the right column
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for a rectangle outside the sheet or over a merge the sheet has
    public void addMergedRegion(int firstRow, int firstColumn, int lastRow, int lastColumn) {
        ArrayList<int[]> before = mergesCopy();
        if (!mergeRegion(firstRow, firstColumn, lastRow, lastColumn, Integer.MAX_VALUE)) {
            throw new IllegalArgumentException("Not a rectangle of the sheet, or over a merge it has: rows " + firstRow + " to " + lastRow
                    + ", columns " + firstColumn + " to " + lastColumn);
        }
        if (merges.size() != before.size()) {
            mergesEdited(before);
        }
    }

    /// Splits a merged region back into its cells. The cells keep what they hold: a merge shows
    /// its top left cell, and the others were only hidden.
    ///
    /// #### Parameters
    ///
    /// - `index`: which region, from 0
    public void removeMergedRegion(int index) {
        ArrayList<int[]> before = mergesCopy();
        merges.remove(index);
        mergesEdited(before);
    }

    /// The merged region a cell is in.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row
    ///
    /// - `column`: the column
    ///
    /// #### Returns
    ///
    /// the region's index for `getMergedRegion`, or -1 when the cell is not merged
    public int findMergedRegion(int row, int column) {
        for (int i = 0; i < merges.size(); i++) {
            int[] m = merges.get(i);
            if (row >= m[0] && row <= m[2] && column >= m[1] && column <= m[3]) {
                return i;
            }
        }
        return -1;
    }

    // a merge or split is one step of the history, and the layout listeners hear of it
    private void mergesEdited(ArrayList<int[]> before) {
        WorkbookHistory history = workbook.history;
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                ArrayList<int[]> after = mergesCopy();
                setMergesTo(before);
                history.merges(this);
                setMergesTo(after);
            }
            workbook.mergesChanged(this);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    ArrayList<int[]> mergesCopy() {
        ArrayList<int[]> out = new ArrayList<int[]>(merges.size());
        for (int[] m : merges) {
            out.add(new int[] {m[0], m[1], m[2], m[3]});
        }
        return out;
    }

    private void setMergesTo(List<int[]> list) {
        merges.clear();
        for (int[] m : list) {
            merges.add(new int[] {m[0], m[1], m[2], m[3]});
        }
    }

    /// Replaces the merged regions, as one step: what another replica or an undo says they
    /// are. A rectangle that leaves the sheet or overlaps an earlier one is left out.
    ///
    /// #### Parameters
    ///
    /// - `regions`: each the top row, left column, bottom row and right column
    public void setMergedRegions(List<int[]> regions) {
        ArrayList<int[]> before = mergesCopy();
        merges.clear();
        for (int[] m : regions) {
            if (m != null && m.length == 4) {
                mergeRegion(m[0], m[1], m[2], m[3], Integer.MAX_VALUE);
            }
        }
        if (sameMerges(before, merges)) {
            return;
        }
        mergesEdited(before);
    }

    private static boolean sameMerges(List<int[]> a, List<int[]> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!Arrays.equals(a.get(i), b.get(i))) {
                return false;
            }
        }
        return true;
    }

    void restoreMerges(List<?> list) {
        ArrayList<int[]> next = new ArrayList<int[]>(list.size());
        for (Object o : list) {
            if (o instanceof int[]) {
                next.add((int[]) o);
            }
        }
        setMergedRegions(next);
    }

    /// Records a merge a file names. Corners given the wrong way around are put right; a
    /// rectangle that leaves the sheet is not recorded, and false is the answer.
    boolean loadMergedRegion(int firstRow, int firstColumn, int lastRow, int lastColumn) {
        // a file with merges by the hundred thousand is not compared pair by pair
        return mergeRegion(firstRow, firstColumn, lastRow, lastColumn, 4096);
    }

    private boolean mergeRegion(int firstRow, int firstColumn, int lastRow, int lastColumn, int compareLimit) {
        int r1 = Math.min(firstRow, lastRow);
        int r2 = Math.max(firstRow, lastRow);
        int c1 = Math.min(firstColumn, lastColumn);
        int c2 = Math.max(firstColumn, lastColumn);
        if (r1 < 0 || c1 < 0 || r2 > Node.MAX_ROW || c2 > Node.MAX_COL) {
            return false;
        }
        if (r1 == r2 && c1 == c2) {
            // one cell is no merge, and Excel repairs a file that says it is
            return true;
        }
        // a cell is in one merge; a file with two over one cell is repaired on opening
        int compared = Math.min(merges.size(), compareLimit);
        for (int i = 0; i < compared; i++) {
            int[] m = merges.get(i);
            if (r1 <= m[2] && r2 >= m[0] && c1 <= m[3] && c2 >= m[1]) {
                return false;
            }
        }
        merges.add(new int[] {r1, c1, r2, c2});
        return true;
    }

    /// The number of merged regions.
    ///
    /// #### Returns
    ///
    /// the count
    public int getMergedRegionCount() {
        return merges.size();
    }

    /// A merged region.
    ///
    /// #### Parameters
    ///
    /// - `index`: which one, from 0
    ///
    /// #### Returns
    ///
    /// a new array of the top row, left column, bottom row and right column
    public int[] getMergedRegion(int index) {
        int[] m = merges.get(index);
        return new int[] {m[0], m[1], m[2], m[3]};
    }
}
