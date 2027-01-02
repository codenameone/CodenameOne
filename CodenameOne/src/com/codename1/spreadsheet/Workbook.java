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

import com.codename1.impl.office.PackageCrypto;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.GridColumn;
import com.codename1.ui.table.TableModel;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;

/// A spreadsheet: sheets of cells that hold numbers, text, dates, logical values and
/// formulas, read from and written to Excel (`.xlsx`), OpenDocument (`.ods`), CSV and TSV
/// files.
///
/// Every [Sheet] is a [TableModel], so a sheet, read from a file with [#read] or built in
/// code as here, is shown by handing it to a grid:
///
/// ```java
/// Workbook book = new Workbook();
/// // com.codename1.ui has a Sheet too, hence the full name
/// com.codename1.spreadsheet.Sheet sheet = book.addSheet("Prices");
/// sheet.setCellValue("A1", "Item");
/// sheet.setCellValue("B1", "Price");
/// sheet.setCellValue("A2", "Tea");
/// sheet.setCellValue("B2", Double.valueOf(3.5));
/// sheet.setCellFormula("B3", "=SUM(B2:B2)");
/// sheet.setHeaderRow(true);
/// DataGrid grid = new DataGrid(sheet);
/// grid.setColumns(sheet.createColumns());
/// Form form = new Form("Prices", new BorderLayout());
/// form.add(BorderLayout.CENTER, grid);
/// form.show();
/// ```
///
/// and [#fromGrid] turns what a grid shows back into a workbook, which [#write] saves as a
/// file:
///
/// ```java
/// DataGrid grid = new DataGrid(new DefaultTableModel(new String[] {"Item", "Price"},
///         new Object[][] {{"Tea", Double.valueOf(3.5)}, {"Cake", Double.valueOf(4)}}, false));
/// Workbook book = Workbook.fromGrid(grid);
/// Log.p(book.getSheet(0).getCellText(1, 1));
/// ```
///
/// #### Formulas
///
/// A cell whose content starts with `=` is a formula in Excel's syntax. Formulas are
/// calculated here, on the device: changing a cell recalculates every cell that depends on
/// it, and the sheet tells its listeners which cells that was. A formula read from a file
/// keeps the value the file stored for it until something it depends on changes.
///
/// A function this implementation does not have evaluates to `#NAME?`; the formula itself is
/// kept and written back as it was read. [#getSupportedFunctions()] lists the functions
/// there are.
///
/// #### Threads
///
/// A workbook is not thread safe. Use it from one thread at a time; one that a grid shows
/// belongs to the event dispatch thread.
public final class Workbook {
    /// A file format a workbook is read from or written to.
    public enum Format {
        /// Excel's format, a zip of XML parts.
        XLSX,
        /// The OpenDocument spreadsheet LibreOffice and others write. Charts, tables and
        /// sparklines are neither read from it nor written to it.
        ODS,
        /// Text with a comma, or another separator that is detected, between values. One
        /// sheet, values only.
        CSV,
        /// Text with a tab between values.
        TSV,
        /// Excel 97-2003's binary workbook (BIFF8 in a compound file). Read only: values,
        /// formulas, sheets, number formats, basic styles, merges, column widths and row
        /// heights come through, and writing it throws.
        XLS;

        /// Tells the format of a file from its name and its first bytes. The content wins:
        /// a zip archive is a spreadsheet whatever the file is called.
        ///
        /// #### Parameters
        ///
        /// - `fileName`: the name of the file, may be null
        ///
        /// - `head`: the first bytes of the file, as many as are at hand; may be null
        ///
        /// #### Returns
        ///
        /// the format, CSV when nothing says otherwise
        public static Format detect(String fileName, byte[] head) {
            String name = fileName == null ? "" : fileName;
            boolean ods = endsWith(name, ".ods");
            if (com.codename1.impl.office.CompoundFile.hasSignature(head)) {
                // an Excel 97-2003 workbook or an encrypted XLSX; reading looks inside the
                // file and tells them apart whichever of the two is named here
                return endsWith(name, ".xls") ? XLS : XLSX;
            }
            if (head != null && head.length >= 4 && head[0] == 'P' && head[1] == 'K') {
                // an OpenDocument archive starts with an uncompressed entry that names its type
                String start = latin1(head);
                if (start.indexOf("opendocument.spreadsheet") >= 0) {
                    return ODS;
                }
                // An archive that does not say: the parts of an Excel workbook give it away,
                // and failing that the name of the file is the better witness.
                if (start.indexOf("[Content_Types]") >= 0 || start.indexOf("xl/") >= 0 || !ods) {
                    return XLSX;
                }
                return ODS;
            }
            if (ods) {
                return ODS;
            }
            if (head == null && endsWith(name, ".xls")) {
                // with its first bytes at hand, one without the signature is text under that name
                return XLS;
            }
            if (endsWith(name, ".xlsx") || endsWith(name, ".xlsm")) {
                return XLSX;
            }
            if (endsWith(name, ".tsv") || endsWith(name, ".tab")) {
                return TSV;
            }
            return CSV;
        }

        private static boolean endsWith(String name, String suffix) {
            int n = name.length();
            int m = suffix.length();
            return n >= m && name.regionMatches(true, n - m, suffix, 0, m);
        }

        private static String latin1(byte[] head) {
            StringBuilder sb = new StringBuilder(head.length);
            int n = Math.min(head.length, 256);
            for (int i = 0; i < n; i++) {
                sb.append((char) (head[i] & 0xff));
            }
            return sb.toString();
        }
    }

    /// The most cells of one reference that are indexed one by one. A larger range is kept
    /// as a rectangle and tested when a cell changes.
    private static final int POINT_LIMIT = 64;

    /// The XLSX source's default font as written there, kept for a save.
    String xlsxDefaultFont;

    /// The source's theme part as written, null for none; an Excel save writes it back so
    /// theme colour references in the styles keep their colours.
    String xlsxTheme;

    /// The XLSX source's data connections part (the external data sources its queries and
    /// tables refresh from) as written; null for a book without one.
    String xlsxConnections;

    /// The XLSX source's fonts as written, null for one naming a namespace the writer would
    /// not declare, so a save keeps the ones no cell uses; null for a book not read from one.
    List<String> xlsxFonts;

    /// The XLSX source's named cell styles as `{font, fill, border, format code, xf open tag,
    /// xf body, low fill id}` per `cellStyleXfs` entry, and its `cellStyles` element as
    /// written; both null for a book that did not come from one.
    List<String[]> xlsxNamedStyles;
    String xlsxCellStyles;

    /// The XLSX source's custom table styles as `{tableStyles element, looks}`, the looks
    /// in the order of its dxfId attributes (a dxf String as written, or a CellStyle), so a
    /// save renumbers them into its own differential formats; null when it had none.
    Object[] xlsxTableStyles;

    /// The XLSX source's chart sheets, which the model does not hold, as `{name, state,
    /// the worksheet it stood before (null at the end), parts by source path, content types
    /// by source path, the sheet names its chart's formulas name}` in source order. A save
    /// writes each back while its worksheet and those sheets remain; null when it had none.
    List<Object[]> xlsxChartSheets;

    /// The XLSX source's differential formats as written, by the look each reads as, so a
    /// conditional format whose look is unchanged writes back the source's record (theme
    /// colours, patterns, borders) rather than what this model holds of it; null for a book
    /// not read from one.
    java.util.Map<CellStyle, String> xlsxDxfs;

    /// The XLSX source's differential formats in source order, each the dxf element as
    /// written or the look it reads as, so a save that numbers its own keeps every source
    /// record at its source index: carried parts (tables, pivot tables, slicer styles)
    /// name them by that number. Null for a book not read from one, or one without dxfs.
    Object[] xlsxSourceDxfs;

    /// The XLSX source's built-in names (print areas, print titles, filter ranges) as
    /// `{name, text, localSheetId, hidden}`, the last two null when absent, and the names of the sheets in the order its
    /// `localSheetId` counts them. Written back only while the sheets are those, in that
    /// order; null for a book not read from one.
    List<String[]> xlsxBuiltinNames;
    String[] xlsxBuiltinSheets;

    /// The XLSX source's custom number formats declared with a built-in code, as
    /// `{numFmtId, formatCode}`; empty when the source declared none of those but had a
    /// `numFmts` element, null when it had no element at all.
    List<String[]> xlsxBuiltinCodedFormats;

    /// The XLSX source's first border, which every unbordered cell uses, as written: Strict
    /// and newer files spell its sides `start` and `end`. Null when the source had none or
    /// its first border draws a line, which the writer's table cannot start with.
    String xlsxNoBorder;

    private final ArrayList<Sheet> sheets = new ArrayList<Sheet>();
    WorkbookHistory history;
    private final ArrayList<String> names = new ArrayList<String>();
    private final HashMap<String, Node> nameNodes = new HashMap<String, Node>();
    private final HashMap<String, String> nameFormulas = new HashMap<String, String>();
    private final ArrayList<CellFormat> formats = new ArrayList<CellFormat>();
    private final ArrayList<CellStyle> styles = new ArrayList<CellStyle>();
    private final HashMap<CellStyle, Integer> styleIndex = new HashMap<CellStyle, Integer>();
    // those with markup of their own, by what it says
    private final HashMap<String, Integer> sourcedIndex = new HashMap<String, Integer>();
    private final HashMap<String, Integer> formatIndex = new HashMap<String, Integer>();
    private final Evaluator evaluator = new Evaluator(this);
    private ArrayList<Object[]> arraySpans;

    /// A reader found an array formula filling several cells. Applied once every cell is
    /// read, since the cells it fills come after the one holding it.
    void arraySpan(Sheet sheet, int row, int col, int rows, int cols) {
        if (rows * (long) cols <= 1 || rows < 1 || cols < 1) {
            return;
        }
        if (arraySpans == null) {
            arraySpans = new ArrayList<Object[]>();
        }
        arraySpans.add(new Object[] {sheet, new int[] {row, col, rows, cols}});
    }

    private void applyArraySpans() {
        if (arraySpans == null) {
            return;
        }
        for (Object[] span : arraySpans) {
            Sheet sheet = (Sheet) span[0];
            int[] at = (int[]) span[1];
            Cell anchor = sheet.cell(at[0], at[1]);
            if (anchor == null || anchor.formula == null || !anchor.arrayFormula) {
                continue;
            }
            int rows = Math.min(at[2], Node.MAX_ROW + 1 - at[0]);
            int cols = Math.min(at[3], Node.MAX_COL + 1 - at[1]);
            allocated((long) rows * cols);
            if (!spanFree(sheet, at[0], at[1], rows, cols)) {
                // a span over another formula or another array: no file Excel writes, and
                // written back it would be one Excel refuses; the formula keeps its own cell
                continue;
            }
            anchor.arrayRows = rows;
            anchor.arrayCols = cols;
            boolean missing = false;
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    if (r == 0 && c == 0) {
                        continue;
                    }
                    Cell member = sheet.ensure(at[0] + r, at[1] + c);
                    if (member.formula == null) {
                        member.arrayAnchor = anchor;
                        missing |= member.value == null;
                        if (anchor.state != Cell.CLEAN) {
                            member.state = Cell.DIRTY;
                        }
                    }
                }
            }
            if (missing) {
                // a file that stored the anchor's value but not the cells it fills: calculated
                // when asked for, so those cells show the result rather than nothing
                anchor.state = Cell.DIRTY;
                for (int r = 0; r < rows; r++) {
                    for (int c = 0; c < cols; c++) {
                        Cell member = r == 0 && c == 0 ? null : sheet.cell(at[0] + r, at[1] + c);
                        if (member != null && member.arrayAnchor == anchor) { //NOPMD CompareObjectsWithEquals - a cell is an identity
                            member.state = Cell.DIRTY;
                        }
                    }
                }
            }
        }
        arraySpans = null;
    }

    // an array formula made again by undo, its cells back as they were
    void restoreArray(Sheet sheet, int row, int col, int[] size) {
        Cell anchor = sheet.cell(row, col);
        if (anchor == null || anchor.formula == null) {
            return;
        }
        unspill(anchor);
        anchor.arrayFormula = true;
        anchor.implicit = false;
        arraySpan(sheet, row, col, size[0], size[1]);
        applyArraySpans();
        for (int r = 0; r < anchor.arrayRows; r++) {
            for (int c = 0; c < anchor.arrayCols; c++) {
                Cell member = sheet.cell(row + r, col + c);
                if (member != null) {
                    member.state = Cell.DIRTY;
                    cellChanged(sheet, row + r, col + c);
                    member.state = Cell.DIRTY;
                }
            }
        }
    }

    private static boolean spanFree(Sheet sheet, int row, int col, int rows, int cols) {
        for (int r = 0; r < rows && row + r < sheet.usedRows(); r++) {
            for (int c = 0; c < cols; c++) {
                if (r == 0 && c == 0) {
                    continue;
                }
                Cell m = sheet.cell(row + r, col + c);
                if (m != null && (m.formula != null || m.formulaText != null || m.arrayAnchor != null)) {
                    return false;
                }
            }
        }
        return true;
    }

    /// Spills the array result `m` of a formula that is not an array formula into the cells
    /// below and to the right of it, as Excel's dynamic arrays do; the cells of an earlier,
    /// different spill are emptied. Answers the anchor's own value, `#SPILL!` when a cell
    /// the result needs holds something.
    private Object spill(Cell anchor, Object[][] m, Object v) {
        int rows = m == null ? 1 : m.length;
        int cols = m == null || rows == 0 ? 1 : m[0].length;
        if (rows * (long) cols <= 1) {
            unspill(anchor);
            return v;
        }
        Sheet sheet = anchor.sheet;
        if (anchor.dynamic && anchor.arrayRows == rows && anchor.arrayCols == cols) {
            fillSpill(anchor, m, false);
            return v;
        }
        unspill(anchor);
        if (anchor.row + rows - 1 > Node.MAX_ROW || anchor.col + cols - 1 > Node.MAX_COL
                || (long) rows * cols > ArrayFunctions.MAX_CELLS) {
            return CellError.SPILL;
        }
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                Cell other = r == 0 && c == 0 ? null : sheet.cell(anchor.row + r, anchor.col + c);
                if (other != null && (other.formula != null || other.arrayAnchor != null && other.isArrayMember()
                        || other.value != null && !(other.value instanceof String
                        && ((String) other.value).length() == 0))) {
                    // tried again when a cell of the place it needs changes
                    if (spillBlocked == null) {
                        spillBlocked = new ArrayList<Object[]>();
                    }
                    for (int i = spillBlocked.size() - 1; i >= 0; i--) {
                        if (spillBlocked.get(i)[0] == anchor) { //NOPMD CompareObjectsWithEquals - a cell is an identity
                            spillBlocked.remove(i);
                        }
                    }
                    spillBlocked.add(new Object[] {anchor, new int[] {rows, cols}});
                    return CellError.SPILL;
                }
            }
        }
        anchor.dynamic = true;
        anchor.arrayRows = rows;
        anchor.arrayCols = cols;
        fillSpill(anchor, m, true);
        return v;
    }

    private void fillSpill(Cell anchor, Object[][] m, boolean claim) {
        for (int r = 0; r < anchor.arrayRows; r++) {
            for (int c = 0; c < anchor.arrayCols; c++) {
                if (r == 0 && c == 0) {
                    continue;
                }
                Cell member = anchor.sheet.cell(anchor.row + r, anchor.col + c);
                if (member == null && claim) {
                    member = anchor.sheet.ensure(anchor.row + r, anchor.col + c);
                    member.filler = true;
                }
                if (member == null) {
                    continue;
                }
                if (claim) {
                    member.arrayAnchor = anchor;
                }
                Object was = member.value;
                Object now = r < m.length && c < m[r].length ? m[r][c] : CellError.NA;
                member.value = now == null ? Double.valueOf(0) : now;
                member.state = Cell.CLEAN;
                if (claim || was == null || !was.equals(member.value)) {
                    spillChanged(anchor.sheet, member.row, member.col);
                }
            }
        }
    }

    // formulas whose result could not spill, with the size it needed
    private ArrayList<Object[]> spillBlocked;

    // a blocked spill that the change at row, col may have freed is calculated again
    private void retrySpills(Sheet sheet, int row, int col, ArrayList<Cell> queue) {
        if (spillBlocked == null) {
            return;
        }
        for (int i = spillBlocked.size() - 1; i >= 0; i--) {
            Object[] b = spillBlocked.get(i);
            Cell a = (Cell) b[0];
            int[] size = (int[]) b[1];
            if (a.sheet != sheet) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                continue;
            }
            if (row >= a.row && col >= a.col && row < a.row + size[0] && col < a.col + size[1]) {
                spillBlocked.remove(i);
                if (a.formula != null && a.state == Cell.CLEAN) {
                    a.state = Cell.DIRTY;
                    queue.add(a);
                    awaitSpill(a);
                }
            }
        }
    }

    // formulas that may fill other cells once they are calculated, and were not yet: a cell one
    // of them fills cannot tell that it is waiting for it
    private ArrayList<Cell> unspilled;
    // no row and no column of them is before these
    private int unspilledRow = Integer.MAX_VALUE;
    private int unspilledColumn = Integer.MAX_VALUE;

    void awaitSpill(Cell anchor) {
        if (silent || anchor.formula == null) {
            return;
        }
        if (unspilled == null) {
            unspilled = new ArrayList<Cell>();
        }
        unspilled.add(anchor);
        unspilledRow = Math.min(unspilledRow, anchor.row);
        unspilledColumn = Math.min(unspilledColumn, anchor.col);
    }

    // before one cell is read: a value of its own can only be hidden by a formula above it and to
    // its left, so typing beside a large SORT does not sort again for every cell
    void settleSpills(Sheet sheet, int row, int col) {
        if (unspilled == null) {
            return;
        }
        Cell c = sheet.cell(row, col);
        if (c != null && c.formula != null || row >= unspilledRow && col >= unspilledColumn) {
            settleSpills();
        }
    }

    // calculates them before a cell is read from outside a calculation; what one fills may be what
    // another, calculated before it, reads for its own size, and that one waits again
    void settleSpills() {
        if (calcNesting > 0) {
            return;
        }
        for (int round = 0; unspilled != null && round < MAX_SPILL_ROUNDS; round++) {
            ArrayList<Cell> waiting = unspilled;
            unspilled = null;
            unspilledRow = Integer.MAX_VALUE;
            unspilledColumn = Integer.MAX_VALUE;
            for (Cell c : waiting) {
                if (c.sheet != null && c.formula != null && c.state == Cell.DIRTY) {
                    valueOf(c);
                }
            }
        }
    }

    // whether a formula's result may be more than one value; a range alone gives the one value
    // in the formula's own row or column
    boolean mayFill(Node node, Sheet home, int depth) {
        Node n = node;
        if (depth > FormulaParser.MAX_DEPTH) {
            return true;
        }
        // down the left of a chain of operators in a loop: see Node.spine
        while (n.kind == Node.BINARY) {
            if (mayFill(n.args[1], home, depth + 1)) {
                return true;
            }
            n = n.args[0];
        }
        switch (n.kind) {
            case Node.NAME:
                Node means = definedNameNode(home, n.name());
                // a name is most often one cell or a number; without a definition it may be LET's
                return means == null || means.kind == Node.REF && !means.isOneCell() || mayFill(means, home, depth + 1);
            case Node.ARRAY:
            case Node.CALL:
                return true;
            case Node.FUNC:
                int info = Functions.info(n.name());
                // (the one function of text that gives more than one)
                if (info < 0 || "TEXTSPLIT".equals(n.name()) || (info & Functions.CATEGORY) == Functions.ARRAY) {
                    return true;
                }
                // one that takes single values gives one for each it is given, and IF, LET and
                // their like give what an argument is
                if ((info & Functions.SCALAR) == 0 && (info & Functions.CATEGORY) != Functions.SPECIAL
                        && (info & Functions.CATEGORY) != Functions.LOOKUP) {
                    return false;
                }
                break;
            default:
                break;
        }
        if (n.args != null) {
            for (Node a : n.args) {
                if (mayFill(a, home, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Empties the cells a formula's earlier result spilled into.
    void unspill(Cell anchor) {
        if (!anchor.dynamic) {
            return;
        }
        int rows = anchor.arrayRows;
        int cols = anchor.arrayCols;
        awaitSpill(anchor);
        anchor.dynamic = false;
        anchor.arrayRows = 1;
        anchor.arrayCols = 1;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                Cell member = r == 0 && c == 0 ? null : anchor.sheet.cell(anchor.row + r, anchor.col + c);
                if (member != null && member.arrayAnchor == anchor) { //NOPMD CompareObjectsWithEquals - a cell is an identity
                    member.arrayAnchor = null;
                    member.value = null;
                    member.state = Cell.CLEAN;
                    if (member.filler) {
                        anchor.sheet.dropFiller(member);
                    }
                    spillChanged(anchor.sheet, member.row, member.col);
                }
            }
        }
    }

    // a spilled cell's value changed by calculation: the formulas that read it are stale and
    // the sheet repaints it, but nobody edited anything
    private void spillChanged(Sheet sheet, int row, int col) {
        valueVersion++;
        if (silent) {
            return;
        }
        if (pointReaders == null) {
            rebuildReaders();
        }
        ArrayList<Cell> queue = new ArrayList<Cell>();
        markReaders(sheet, row, col, queue);
        for (int i = 0; i < queue.size(); i++) { //NOPMD ForLoopCanBeForeach - the list grows while it is walked
            Cell c = queue.get(i);
            markReaders(c.sheet, c.row, c.col, queue);
        }
        sheet.fire(row, col);
        for (int i = 0; i < queue.size(); i++) { //NOPMD ForLoopCanBeForeach - a listener may edit a cell, which walks these lists again
            Cell c = queue.get(i);
            if (c.sheet != null) {
                c.sheet.fire(c.row, c.col);
            }
        }
    }

    /// Hands the elements of an array formula's result to the other cells it fills.
    private void distribute(Cell anchor, Object[][] m, Object scalar) {
        for (int r = 0; r < anchor.arrayRows; r++) {
            for (int c = 0; c < anchor.arrayCols; c++) {
                if (r == 0 && c == 0) {
                    continue;
                }
                Cell member = anchor.sheet.cell(anchor.row + r, anchor.col + c);
                if (member == null || member.arrayAnchor != anchor || !member.isArrayMember()) { //NOPMD CompareObjectsWithEquals - a cell is an identity
                    continue;
                }
                Object v;
                if (m == null) {
                    v = scalar;
                } else {
                    // a one row or one column result repeats along the other dimension, as Excel
                    // fills a range larger than the result; past it is #N/A
                    int rr = m.length == 1 ? 0 : r;
                    int cc = m.length > 0 && m[0].length == 1 ? 0 : c;
                    v = rr < m.length && cc < m[rr].length ? m[rr][cc] : CellError.NA;
                }
                member.value = v;
                member.state = Cell.CLEAN;
            }
        }
    }

    /// Whether a formula takes a range or an array whole where one value is wanted, so a
    /// writer saves it as an array formula. A formula read from a file and never calculated
    /// is evaluated once to find out; its cached value is left as it was.
    boolean spreads(Cell c) {
        if (c.formula == null) {
            return false;
        }
        if (!c.spreadsKnown) {
            if (calcNesting == 0) {
                evaluator.resetBudget();
            }
            evaluator.evaluate(c.formula, c.sheet, c.row, c.col, c.arrayFormula, c.implicit);
            if (evaluator.spent) {
                // too costly to find out; the file's own array mark stands, and is not
                // asked again (a writer asks for every cell)
                c.spreadsKnown = true;
                return c.spreads;
            }
            c.spreads = evaluator.lastSpread;
            c.spreadsKnown = true;
        }
        return c.spreads;
    }
    private boolean date1904;
    /// Set while a file is read: cells change and nobody is told.
    boolean silent;

    // two formulas whose sizes depend on each other may never settle
    private static final int MAX_SPILL_ROUNDS = 32;
    private List<WorkbookListener> listeners;
    private List<SheetChartListener> chartListeners;
    private List<SheetLayoutListener> layoutListeners;

    // Which formulas read which cells. Entries are only ever added: one left behind by a
    // formula that changed marks a cell stale that need not be, which costs a calculation
    // and never a wrong value.
    private HashMap<Long, ArrayList<Cell>> pointReaders;
    private ArrayList<Cell> rangeReaders;
    private ArrayList<Ref> rangeRefs;
    private final ArrayList<Cell> volatileCells = new ArrayList<Cell>();
    // the cells being calculated, outermost first
    private final ArrayList<Cell> visiting = new ArrayList<Cell>();
    /// The names of the sheets, folded, while a file is read; see attach.
    private HashMap<String, Integer> attachedNames;
    /// The longest sheet name read from a file. OpenDocument has no limit and Excel stops at
    /// 31; this is far past any real name and keeps a hostile one from reaching every
    /// formula that is printed.
    private static final int MAX_SHEET_NAME = 255;

    private static long cellLimit = 1000000L;
    private long allocatedCells;
    private boolean loading;
    private boolean excelLimitsEnforced = true;

    private CustomFunctions customFunctions;

    /// Creates a workbook with no sheets.
    public Workbook() {
        formats.add(new CellFormat(CellFormat.GENERAL));
        formatIndex.put(CellFormat.GENERAL, Integer.valueOf(0));
        styles.add(CellStyle.DEFAULT);
        styleIndex.put(CellStyle.DEFAULT, Integer.valueOf(0));
    }

    // ------------------------------------------------------------------ reading and writing

    /// Reads a workbook that may be password protected: an encrypted XLSX (Agile or Standard
    /// Encryption) or ODS. A file that is not encrypted is read as
    /// [#read(InputStream, Format)] reads it.
    ///
    /// #### Parameters
    ///
    /// - `in`: the file; read to its end and not closed
    /// - `format`: the format of the file
    /// - `password`: the password, or null when none is known
    ///
    /// #### Returns
    ///
    /// the workbook
    ///
    /// #### Throws
    ///
    /// - `com.codename1.io.EncryptedFileException`: when the file is encrypted and the
    ///   password is missing or wrong
    /// - `IOException`: when the stream fails or the file is not of that format
    public static Workbook read(InputStream in, Format format, String password) throws IOException {
        if (format != Format.XLSX && format != Format.ODS && format != Format.XLS) {
            return read(in, format);
        }
        byte[] data = PackageCrypto.readAll(in);
        if (XlsReader.isXls(data)) {
            return readXls(data, password);
        }
        Format f = PackageCrypto.isEncryptedOoxml(data) ? Format.XLSX : format;
        return readPlain(new java.io.ByteArrayInputStream(PackageCrypto.unlock(data, password)), f);
    }

    /// Writes the workbook protected by a password: XLSX with ECMA-376 Agile Encryption
    /// (AES-256, SHA-512), ODS with ODF wholesome encryption (AES-256-GCM, Argon2id), as LibreOffice writes it.
    ///
    /// #### Parameters
    ///
    /// - `out`: the stream
    /// - `format`: `XLSX` or `ODS`; any format when `password` is null
    /// - `password`: the password, or null to write the file unprotected
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails or the format cannot carry a password
    public void write(OutputStream out, Format format, String password) throws IOException {
        if (password == null) {
            write(out, format);
            return;
        }
        if (format != Format.XLSX && format != Format.ODS) {
            throw PackageCrypto.unsupported(format.name());
        }
        java.io.ByteArrayOutputStream plain = new java.io.ByteArrayOutputStream();
        write(plain, format);
        PackageCrypto.lockTo(out, plain.toByteArray(), format == Format.ODS, password);
    }

    /// Reads a workbook.
    ///
    /// #### Parameters
    ///
    /// - `in`: the file; read to its end and not closed
    ///
    /// - `format`: the format of the file, see [Format#detect(String, byte\[\])]
    ///
    /// #### Returns
    ///
    /// the workbook
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails or the file is not of that format
    public static Workbook read(InputStream in, Format format) throws IOException {
        if (format == Format.XLSX || format == Format.ODS || format == Format.XLS) {
            byte[] data = PackageCrypto.readAll(in);
            if (format != Format.ODS && XlsReader.isXls(data)) {
                return readXls(data);
            }
            if (format == Format.XLS && !PackageCrypto.isEncryptedOoxml(data)) {
                throw new IOException("Not an Excel 97-2003 workbook");
            }
            return readPlain(new java.io.ByteArrayInputStream(PackageCrypto.unlock(data, null)),
                    format == Format.XLS ? Format.XLSX : format);
        }
        return readPlain(in, format);
    }

    private static Workbook readXls(byte[] data) throws IOException {
        return readXls(data, null);
    }

    private static Workbook readXls(byte[] data, String password) throws IOException {
        Workbook book = new Workbook();
        book.loading = true;
        try {
            new XlsReader(book).read(data, password);
            book.applyArraySpans();
        } catch (IllegalArgumentException e) {
            throw new IOException("Cannot read the spreadsheet: " + e.getMessage()); //NOPMD PreserveStackTrace - the device library has no constructor that takes a cause
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("Cannot read the spreadsheet: the file is damaged"); //NOPMD PreserveStackTrace - the device library has no constructor that takes a cause
        } finally {
            book.loading = false;
            book.attachedNames = null;
        }
        book.rebuildReaders();
        return book;
    }

    private static Workbook readPlain(InputStream in, Format format) throws IOException {
        Workbook book = new Workbook();
        book.loading = true;
        try {
            switch (format) {
                case XLSX:
                    new XlsxReader(book).read(in);
                    break;
                case ODS:
                    new OdsReader(book).read(in);
                    break;
                case TSV:
                    CsvFiles.read(book, in, '\t', false);
                    break;
                default:
                    CsvFiles.read(book, in, ',', true);
                    break;
            }
            book.applyArraySpans();
        } catch (IllegalArgumentException e) {
            // a cell outside what a sheet holds, or more cells than are read: the file is at
            // fault, and a file at fault is what IOException says
            throw new IOException("Cannot read the spreadsheet: " + e.getMessage()); //NOPMD PreserveStackTrace - the device library has no constructor that takes a cause
        } finally {
            book.loading = false;
            book.attachedNames = null;
        }
        book.rebuildReaders();
        return book;
    }

    /// Counts the places for cells a sheet has just made room for. A file is not trusted
    /// with memory: a few hundred bytes can name a cell in the last column of every row, or
    /// say that one cell repeats a million times.
    void allocated(long cells) {
        allocatedCells += cells;
        if (loading && allocatedCells > cellLimit) {
            throw new IllegalArgumentException("it has more cells than a workbook is read with, " + cellLimit
                    + "; see Workbook.setCellLimit");
        }
    }

    /// The most cells `read` fills before it gives up on a file with an `IOException`,
    /// one million unless it is changed. A million numbers take about 75 MB.
    ///
    /// A file is not trusted with memory: a few hundred bytes of a compressed file can name
    /// a cell in the last column of every row, or say that one row repeats a million times.
    /// What is counted is the room the rows take, so a single cell far to the right counts
    /// as every cell to its left, and the rows above the last one count too. A formula
    /// counts as eight cells and more for a long one, and the shared strings, the column
    /// widths and the spaces a file asks for are counted with the cells.
    ///
    /// #### Returns
    ///
    /// the limit
    public static long getCellLimit() {
        return cellLimit;
    }

    /// Changes the most cells `read` fills, for an application that reads larger files and
    /// runs where there is memory for them.
    ///
    /// #### Parameters
    ///
    /// - `limit`: the most cells
    public static void setCellLimit(long limit) {
        cellLimit = Math.max(1, limit);
    }

    /// Writes the workbook. Formulas are written with the values they have now, so that a
    /// program that does not calculate still shows them.
    ///
    /// CSV and TSV hold one sheet, the first, as the text each cell shows; formulas are
    /// written as their values. ODS leaves out the charts, tables and sparklines of every
    /// sheet, which [Sheet#getCharts()], [Sheet#getTables()] and [Sheet#getSparklines()] tell
    /// of before it is written; XLSX keeps them.
    ///
    /// #### Parameters
    ///
    /// - `out`: where to write; flushed and not closed
    ///
    /// - `format`: the format to write
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails, or when writing XLSX with the limits of
    ///   [#setExcelLimitsEnforced(boolean)] on and the workbook is past one of them
    public void write(OutputStream out, Format format) throws IOException {
        writePlain(out, format);
    }

    private void writePlain(OutputStream out, Format format) throws IOException {
        recalculateStale();
        switch (format) {
            case XLSX:
                new XlsxWriter(this).write(out);
                break;
            case ODS:
                new OdsWriter(this).write(out);
                break;
            case XLS:
                throw new IOException("Excel 97-2003 workbooks are read only; save as XLSX");
            case TSV:
                CsvFiles.write(this, out, '\t');
                break;
            default:
                CsvFiles.write(this, out, ',');
                break;
        }
        out.flush();
    }

    /// Creates a workbook with one sheet that holds what a grid shows: its rows in the order
    /// they are sorted and filtered to, its visible columns in the order they are arranged
    /// in, and the column titles as a header row.
    ///
    /// Values keep their types -- a number is a number in the file, a date a date -- and are
    /// never the text the grid formats them to. The depth of a row of a tree grid becomes its
    /// outline level, up to 7, the deepest level the file formats hold, and the grid's frozen columns stay frozen.
    ///
    /// A grouped grid is copied as it is shown: each group row becomes a row holding the
    /// group's key (in the grouped column, when that column is shown) and its aggregates as
    /// plain values, and the rows of a collapsed group are
    /// not in the file. A total over a column of the result counts those aggregates as well;
    /// copy the model with [#fromModel] for the data alone.
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid to copy
    ///
    /// #### Returns
    ///
    /// a new workbook that shares nothing with the grid
    public static Workbook fromGrid(DataGrid grid) {
        Workbook book = new Workbook();
        Sheet sheet = book.addSheet("Sheet1");
        GridColumn[] columns = grid.getVisibleColumns();
        for (int c = 0; c < columns.length; c++) {
            sheet.store(0, c, columns[c].getTitle());
            float mm = columns[c].getWidthMM();
            if (mm > 0) {
                sheet.setColumnWidth(c, mm / Sheet.MM_PER_CHARACTER);
            }
        }
        int rows = grid.getRowCount();
        boolean tree = grid.isTree();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < columns.length; c++) {
                sheet.store(r + 1, c, grid.getValueAt(r, columns[c]));
            }
            if (tree) {
                // the file formats hold seven levels; a deeper tree keeps the deepest of them
                sheet.setRowOutlineLevel(r + 1, Math.min(7, grid.getDepth(r)));
            }
        }
        sheet.setHeaderRow(true);
        // the grid freezes no more columns than it shows, and neither does the file
        sheet.setFrozenPanes(1, Math.min(Math.min(grid.getFrozenColumns(), columns.length), Node.MAX_COL));
        return book;
    }

    /// Creates a workbook with one sheet that holds the rows and columns of a model, with
    /// the column names as a header row.
    ///
    /// #### Parameters
    ///
    /// - `model`: the model to copy
    ///
    /// #### Returns
    ///
    /// a new workbook that shares nothing with the model
    public static Workbook fromModel(TableModel model) {
        Workbook book = new Workbook();
        Sheet sheet = book.addSheet("Sheet1");
        int columns = model.getColumnCount();
        for (int c = 0; c < columns; c++) {
            sheet.store(0, c, model.getColumnName(c));
        }
        int rows = model.getRowCount();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < columns; c++) {
                sheet.store(r + 1, c, model.getValueAt(r, c));
            }
        }
        sheet.setHeaderRow(true);
        sheet.setFrozenPanes(1, 0);
        return book;
    }

    /// The names of the functions formulas can use, in alphabetical order.
    ///
    /// #### Returns
    ///
    /// a new array
    public static String[] getSupportedFunctions() {
        return Functions.names();
    }

    // ------------------------------------------------------------------ sheets

    /// Adds functions to this workbook's formulas, for names no built-in function has,
    /// and recalculates. A formula naming a function nobody defines still answers
    /// `#NAME?`.
    ///
    /// #### Parameters
    ///
    /// - `functions`: the functions, or null to remove them
    public void setCustomFunctions(CustomFunctions functions) {
        customFunctions = functions;
        recalculate();
    }

    /// The functions set with `setCustomFunctions`.
    ///
    /// #### Returns
    ///
    /// the functions, or null
    public CustomFunctions getCustomFunctions() {
        return customFunctions;
    }

    /// Starts telling `l` when the charts of a sheet change.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addChartListener(SheetChartListener l) {
        if (chartListeners == null) {
            chartListeners = new ArrayList<SheetChartListener>();
        }
        chartListeners.add(l);
    }

    /// Stops telling `l` about chart changes.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeChartListener(SheetChartListener l) {
        if (chartListeners != null) {
            chartListeners.remove(l);
        }
    }

    /// Starts telling `l` when a column of a sheet is given a width.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addLayoutListener(SheetLayoutListener l) {
        if (layoutListeners == null) {
            layoutListeners = new ArrayList<SheetLayoutListener>();
        }
        layoutListeners.add(l);
    }

    /// Stops telling `l` about layout changes.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeLayoutListener(SheetLayoutListener l) {
        if (layoutListeners != null) {
            layoutListeners.remove(l);
        }
    }

    void columnWidthChanged(Sheet sheet, int column) {
        if (!silent) {
            noteChange();
        }
        if (layoutListeners != null && !silent) {
            for (SheetLayoutListener l : new ArrayList<SheetLayoutListener>(layoutListeners)) {
                l.columnWidthChanged(sheet, column);
            }
        }
    }

    void visibilityChanged(Sheet sheet) {
        if (!silent) {
            noteChange();
        }
        if (layoutListeners != null && !silent) {
            for (SheetLayoutListener l : new ArrayList<SheetLayoutListener>(layoutListeners)) {
                l.visibilityChanged(sheet);
            }
        }
    }

    void mergesChanged(Sheet sheet) {
        if (!silent) {
            noteChange();
        }
        if (layoutListeners != null && !silent) {
            for (SheetLayoutListener l : new ArrayList<SheetLayoutListener>(layoutListeners)) {
                l.mergesChanged(sheet);
            }
        }
    }

    // a change listeners hear of moves the history's edit state, also one no undo step records
    private void noteChange() {
        if (history != null) {
            history.changed();
        }
    }

    void chartsChanged(Sheet sheet) {
        if (!silent) {
            noteChange();
        }
        if (chartListeners != null && !silent) {
            for (SheetChartListener l : new ArrayList<SheetChartListener>(chartListeners)) {
                l.chartsChanged(sheet);
            }
        }
    }

    /// Tells a listener about every edit from now on. See `WorkbookListener`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addWorkbookListener(WorkbookListener l) {
        if (listeners == null) {
            listeners = new ArrayList<WorkbookListener>();
        }
        listeners.add(l);
    }

    /// Stops telling a listener about edits.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeWorkbookListener(WorkbookListener l) {
        if (listeners != null) {
            listeners.remove(l);
        }
    }

    /// The workbook's undo history, switched on by the first call. Until then no
    /// change is recorded and editing costs nothing extra.
    ///
    /// #### Returns
    ///
    /// the history
    public WorkbookHistory getHistory() {
        if (history == null) {
            history = new WorkbookHistory();
        }
        return history;
    }

    /// Adds an empty sheet after the others. With the undo history on, undoing it takes the sheet
    /// out again, unless it was the first one.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name of the sheet, which formulas on other sheets use to refer to it.
    ///   Excel takes names of up to 31 characters, and writing a workbook with a longer one as
    ///   XLSX throws `IOException` unless [#setExcelLimitsEnforced(boolean)] turns that off
    ///
    /// #### Returns
    ///
    /// the new sheet
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the workbook has a sheet of that name
    public Sheet addSheet(String name) {
        // What no spreadsheet accepts in the name of a sheet, because a formula could not
        // refer to it. The 31 characters Excel stops at are not enforced: OpenDocument has no
        // such limit, and a name is not shortened behind the caller's back.
        checkSheetName(name, null);
        Sheet s = new Sheet(this, name);
        boolean opened = history != null && history.enter();
        try {
            if (history != null && !sheets.isEmpty()) {
                // undone first, so that an older rename finds the names as they were; the first
                // sheet of a workbook is part of making it
                history.sheetAdded(s);
            }
            putSheet(s, sheets.size());
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
        return s;
    }

    private void putSheet(Sheet s, int at) {
        sheets.add(at, s);
        structureChanged();
        if (sheets.size() > 1) {
            // a formula that names the sheet finds it now; before anyone is told, as a listener
            // reads what the formulas give with the sheet there
            markAllStale();
        }
        sheetsChanged();
    }

    // undo of a sheet added, and redo with the same sheet
    void restoreSheet(WorkbookHistory h, Sheet s, int at, boolean there) {
        int now = indexOf(s);
        if (there == now >= 0) {
            return;
        }
        if (there) {
            h.sheetAdded(s);
            putSheet(s, Math.min(at, sheets.size()));
        } else {
            h.sheetRemoved(s, now);
            // and not removeSheet, which shortens the spans of sheets that end at this one: they
            // named it before it was added
            takeOut(now);
        }
    }

    /// Removes a sheet. Formulas that refer to it evaluate to `#REF!` from then on, except a
    /// reference across a span of sheets that it ends, as `Jan:Mar!B2`: the span shrinks to
    /// the sheets that remain, as in Excel.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position of the sheet
    public void removeSheet(int index) {
        String gone = sheets.get(index).getName();
        String before = index > 0 ? sheets.get(index - 1).getName() : null;
        String after = index + 1 < sheets.size() ? sheets.get(index + 1).getName() : null;
        for (Sheet each : sheets) {
            for (int r = 0; r < each.usedRows(); r++) {
                Cell[] cells = each.rowCells(r);
                if (cells == null) {
                    continue;
                }
                for (Cell c : cells) {
                    if (c != null && c.formula != null && shrinkSpans(c.formula, gone, before, after, 0)) {
                        c.formulaText = FormulaParser.display(c.formula);
                    }
                }
            }
        }
        for (Node n : nameNodes.values()) {
            shrinkSpans(n, gone, before, after, 0);
        }
        for (Sheet each : sheets) {
            for (java.util.Map.Entry<String, Node> e : each.localNodes.entrySet()) {
                if (shrinkSpans(e.getValue(), gone, before, after, 0)) {
                    each.localFormulas.put(e.getKey(), FormulaParser.print(e.getValue(), false));
                }
            }
        }
        takeOut(index);
    }

    private void takeOut(int index) {
        sheets.remove(index);
        structureChanged();
        // what was read from the sheet is an error now, and nothing else would say so
        recalculate();
        sheetsChanged();
    }

    private boolean shrinkSpans(Node n, String gone, String before, String after, int depth) {
        if (n == null || depth > FormulaParser.MAX_DEPTH * 2) {
            return false;
        }
        boolean changed = false;
        if (n.sheet != null && n.sheet2 != null && !n.sheet.equalsIgnoreCase(n.sheet2)) {
            int first = indexOfName(n.sheet);
            int last = indexOfName(n.sheet2);
            if (first >= 0 && last >= 0) {
                boolean forward = first <= last;
                if (n.sheet.equalsIgnoreCase(gone)) {
                    n.sheet = forward ? after : before;
                    changed = true;
                } else if (n.sheet2.equalsIgnoreCase(gone)) {
                    n.sheet2 = forward ? before : after;
                    changed = true;
                }
                if (changed && n.sheet != null && n.sheet.equalsIgnoreCase(n.sheet2)) {
                    n.sheet2 = null;
                }
            }
        }
        if (n.args != null) {
            for (Node a : n.args) {
                changed |= shrinkSpans(a, gone, before, after, depth + 1);
            }
        }
        return changed;
    }

    /// Renames a sheet. Every formula and defined name that names the sheet is rewritten to the
    /// new name, as a spreadsheet does, so nothing reads a different sheet afterwards.
    ///
    /// #### Parameters
    ///
    /// - `index`: the sheet's place in the workbook
    /// - `name`: the new name, under the rules of `addSheet`
    public void renameSheet(int index, String name) {
        Sheet sheet = sheets.get(index);
        String old = sheet.getName();
        if (old.equals(name)) {
            return;
        }
        checkSheetName(name, old);
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.sheetName(sheet);
            }
            rewriteSheetName(sheet, old, name);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
    }

    // the source of a list rule with the sheet `old` called `name`
    String renamedSource(DataValidation d, String old, String name) {
        Node n = d.sourceNode();
        return n != null && renameRefs(n, old, name, 0) ? "=" + FormulaParser.print(n, false) : d.getSource();
    }

    // the values a list rule's source gives at a cell, null when it cannot be read. Its relative
    // references are written for the first cell of the rule and move with the cell asked about.
    Object[][] sourceValues(DataValidation d, Sheet sheet, int row, int col) {
        Node n = d.sourceNode();
        if (n == null) {
            return null; //NOPMD ReturnEmptyCollectionRatherThanNull - no source is not an empty one
        }
        settleSpills();
        n = FormulaParser.shift(n, row - d.getFirstRow(), col - d.getFirstColumn());
        if (calcNesting == 0) {
            evaluator.resetBudget();
        }
        calcNesting++;
        try {
            Object v = evaluator.evaluate(n, sheet, row, col, true);
            if (evaluator.lastMatrix != null) {
                return evaluator.lastMatrix;
            }
            return v instanceof CellError ? null //NOPMD ReturnEmptyCollectionRatherThanNull - as above
                    : new Object[][] {{v}};
        } finally {
            calcNesting--;
        }
    }

    // counts the changes to what cells hold or show, for what is worked out from many of them
    int valueVersion;

    private void rewriteSheetName(Sheet sheet, String old, String name) {
        for (Sheet each : sheets) {
            for (int r = 0; r < each.usedRows(); r++) {
                Cell[] cells = each.rowCells(r);
                if (cells == null) {
                    continue;
                }
                for (Cell c : cells) {
                    if (c != null && c.formula != null && renameRefs(c.formula, old, name, 0)) {
                        c.formulaText = FormulaParser.display(c.formula);
                    }
                }
            }
        }
        for (java.util.Map.Entry<String, Node> e : nameNodes.entrySet()) {
            if (renameRefs(e.getValue(), old, name, 0) && nameFormulas.containsKey(e.getKey())) {
                nameFormulas.put(e.getKey(), FormulaParser.print(e.getValue(), false));
            }
        }
        for (Sheet each : sheets) {
            for (java.util.Map.Entry<String, Node> e : each.localNodes.entrySet()) {
                if (renameRefs(e.getValue(), old, name, 0)) {
                    each.localFormulas.put(e.getKey(), FormulaParser.print(e.getValue(), false));
                }
            }
        }
        sheet.rename(name);
        for (Sheet each : sheets) {
            each.sheetRenamed(old, name);
        }
        structureChanged();
        // INDIRECT("Data!A1") keeps its text, and no longer finds the sheet
        markAllStale();
        sheetsChanged();
    }

    /// Moves a sheet to another place in the workbook, as dragging its tab does.
    ///
    /// #### Parameters
    ///
    /// - `from`: the sheet's place now
    /// - `to`: its place after the move
    public void moveSheet(int from, int to) {
        if (from == to) {
            return;
        }
        if (from < 0 || to < 0 || from >= sheets.size() || to >= sheets.size()) {
            throw new IndexOutOfBoundsException("No such place among " + sheets.size() + " sheets: " + from + ", " + to);
        }
        boolean opened = history != null && history.enter();
        try {
            if (history != null) {
                history.sheetMove(sheets.get(from), from, to);
            }
            Sheet s = sheets.remove(from);
            sheets.add(to, s);
        } finally {
            if (history != null) {
                history.leave(opened);
            }
        }
        // a span such as Jan:Mar now covers the sheets between them in the new order
        structureChanged();
        recalculate();
        sheetsChanged();
    }

    // the sheet list changed: a sheet added, removed, renamed or moved
    void sheetsChanged() {
        if (!silent) {
            noteChange();
        }
        if (layoutListeners != null && !silent) {
            for (SheetLayoutListener l : new ArrayList<SheetLayoutListener>(layoutListeners)) {
                l.sheetsChanged(this);
            }
        }
    }

    boolean renameRefs(Node n, String old, String name, int depth) {
        if (n == null || depth > FormulaParser.MAX_DEPTH * 2) {
            return false;
        }
        boolean changed = false;
        if (n.sheet != null && n.sheet.equalsIgnoreCase(old)) {
            n.sheet = name;
            changed = true;
        }
        if (n.sheet2 != null && n.sheet2.equalsIgnoreCase(old)) {
            n.sheet2 = name;
            changed = true;
        }
        if (n.args != null) {
            for (Node a : n.args) {
                changed |= renameRefs(a, old, name, depth + 1);
            }
        }
        return changed;
    }

    // the rules every spreadsheet holds a sheet name to; `self` is a name the sheet may keep
    private void checkSheetName(String name, String self) {
        if (name == null || name.trim().length() == 0) {
            throw new IllegalArgumentException("A sheet needs a name");
        }
        for (int i = 0; i < name.length(); i++) {
            if ("[]*?:/\\".indexOf(name.charAt(i)) >= 0) {
                throw new IllegalArgumentException("A sheet name cannot contain " + name.charAt(i));
            }
        }
        if (name.charAt(0) == '\'' || name.charAt(name.length() - 1) == '\'') {
            throw new IllegalArgumentException("A sheet name cannot start or end with an apostrophe");
        }
        Sheet other = getSheet(name);
        if (other != null && (self == null || !other.getName().equalsIgnoreCase(self))) {
            throw new IllegalArgumentException("The workbook has a sheet named " + name);
        }
    }

    private int indexOfName(String name) {
        for (int i = 0; i < sheets.size(); i++) {
            if (sheets.get(i).getName().equalsIgnoreCase(name)) {
                return i;
            }
        }
        return -1;
    }

    /// The number of sheets.
    ///
    /// #### Returns
    ///
    /// the count
    public int getSheetCount() {
        return sheets.size();
    }

    /// The sheet at a position.
    ///
    /// #### Parameters
    ///
    /// - `index`: the position, from 0
    ///
    /// #### Returns
    ///
    /// the sheet
    public Sheet getSheet(int index) {
        return sheets.get(index);
    }

    /// The sheet with a name, ignoring case.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name
    ///
    /// #### Returns
    ///
    /// the sheet, or null when there is none of that name
    public Sheet getSheet(String name) {
        for (Sheet each : sheets) {
            if (each.getName().equalsIgnoreCase(name)) {
                return each;
            }
        }
        return null;
    }

    /// Adds a sheet a file reader filled before it knew the sheet's name.
    void attach(Sheet s, String name) {
        // A file names its sheets as it likes; what addSheet refuses is refused here too, by
        // replacing the character, so that every sheet can be named by a formula and is
        // written back as a name another spreadsheet accepts.
        StringBuilder sb = new StringBuilder(name == null ? "" : name.trim());
        for (int i = 0; i < sb.length(); i++) {
            if ("[]*?:/\\".indexOf(sb.charAt(i)) >= 0) {
                sb.setCharAt(i, '_');
            }
        }
        while (sb.length() > 0 && sb.charAt(0) == '\'') {
            sb.deleteCharAt(0);
        }
        while (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\'') {
            sb.deleteCharAt(sb.length() - 1);
        }
        if (sb.length() > MAX_SHEET_NAME) {
            sb.setLength(MAX_SHEET_NAME);
        }
        String base = sb.length() == 0 ? "Sheet" + (sheets.size() + 1) : sb.toString();
        // Names already taken are kept in a set while a file is read: a file of thousands
        // of sheets that share one name is otherwise a search through every sheet for every
        // suffix of every sheet.
        if (attachedNames == null) {
            attachedNames = new HashMap<String, Integer>();
            for (Sheet each : sheets) {
                attachedNames.put(FormulaParser.asciiUpper(each.getName()), Integer.valueOf(1));
            }
        }
        String unique = base;
        String key = FormulaParser.asciiUpper(base);
        Integer taken = attachedNames.get(key);
        if (taken != null) {
            int n = taken.intValue() + 1;
            attachedNames.put(key, Integer.valueOf(n));
            unique = base + " (" + n + ")";
            while (attachedNames.containsKey(FormulaParser.asciiUpper(unique))) {
                n++;
                unique = base + " (" + n + ")";
            }
            attachedNames.put(key, Integer.valueOf(n));
        }
        attachedNames.put(FormulaParser.asciiUpper(unique), Integer.valueOf(1));
        s.rename(unique);
        sheets.add(s);
    }

    Sheet detachedSheet() {
        return new Sheet(this, "");
    }

    int indexOf(Sheet s) {
        return sheets.indexOf(s);
    }

    /// Whether writing XLSX refuses what Excel cannot open as it is.
    ///
    /// #### Returns
    ///
    /// true, the default, when a write past Excel's limits throws
    public boolean isExcelLimitsEnforced() {
        return excelLimitsEnforced;
    }

    /// Sets whether writing XLSX refuses what Excel cannot open as it is: a sheet name over 31
    /// characters, a formula or what a defined name refers to over 8,192 (counted as the file holds
    /// it, with the prefixes newer functions take) or a text over 32,767. By default such a write throws
    /// `IOException` naming the sheet or the cell, because Excel opens such a file only by
    /// repairing it, and drops or cuts what is over the limit. With false the file is written
    /// as it is, which suits a file meant for a spreadsheet that has no such limits.
    ///
    /// #### Parameters
    ///
    /// - `enforced`: false to write past the limits
    public void setExcelLimitsEnforced(boolean enforced) {
        excelLimitsEnforced = enforced;
    }

    /// Whether day numbers count from 1904, as files from old Macintosh versions of Excel
    /// do, and not from 1900.
    ///
    /// #### Returns
    ///
    /// true for the 1904 date system
    public boolean isDate1904() {
        return date1904;
    }

    /// Sets the date system. Changing it moves every date in the workbook by four years.
    ///
    /// #### Parameters
    ///
    /// - `date1904`: true to count days from 1904
    public void setDate1904(boolean date1904) {
        if (this.date1904 == date1904) {
            return;
        }
        this.date1904 = date1904;
        if (!loading) {
            // every function of a date answers differently now
            recalculate();
        }
    }

    // ------------------------------------------------------------------ names

    /// Defines a name formulas can use in place of a reference or a constant, as in
    /// `=SUM(Sales)` or `=Price*TaxRate`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name; replaces a definition of the same name, ignoring case
    ///
    /// - `formula`: what the name stands for, such as `Sheet1!$A$1:$A$10` or `0.17`; null
    ///   removes the name. Every reference names its sheet. A reference without `$` is
    ///   relative, as in Excel: written as if the name were used in A1, and moved to the
    ///   cell that uses it, so `Sheet1!$A2` in a formula in row 5 means `Sheet1!$A6`, and
    ///   the last row stands for the row above.
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the formula cannot be read, or has a reference
    ///   that does not name its sheet
    public void setDefinedName(String name, String formula) {
        if (name == null) {
            throw new IllegalArgumentException("A defined name needs a name");
        }
        String key = FormulaParser.asciiUpper(name);
        // what a file said of the name is stale once the application defines it
        odsNamedExpressions.remove(key);
        odsNameBase.remove(key);
        if (formula == null) {
            if (nameFormulas.containsKey(key)) {
                recordNames();
            }
            if (nameNodes.remove(key) != null || nameFormulas.remove(key) != null) {
                for (int i = 0; i < names.size(); i++) {
                    if (names.get(i).equalsIgnoreCase(name)) {
                        names.remove(i);
                        break;
                    }
                }
            }
            nameFormulas.remove(key);
            odsNameText.remove(key);
        } else {
            if (!FormulaParser.isName(name)) {
                throw new IllegalArgumentException("Not a name a formula can use: " + name);
            }
            String text = formula.startsWith("=") ? formula.substring(1) : formula;
            Node node;
            try {
                node = FormulaParser.parse(text, false);
            } catch (FormulaSyntaxException e) {
                throw new IllegalArgumentException("Cannot read the formula of " + name + ": " + e.getMessage()); //NOPMD PreserveStackTrace - the device library has no constructor that takes a cause
            }
            if (FormulaParser.hasSheetlessRef(node)) {
                // a name belongs to no sheet: a reference without one would follow no edit
                throw new IllegalArgumentException("A reference in " + name + " has no sheet name: " + formula);
            }
            recordNames();
            defineName(name, text, node);
        }
        structureChanged();
        markAllStale();
        if (!loading) {
            for (int s = 0; s < sheets.size(); s++) { //NOPMD ForLoopCanBeForeach - a listener may add a sheet while they are told
                sheets.get(s).fireAll();
            }
        }
    }

    /// Names whose text is an OpenDocument formula nothing could read, by key. Excel's
    /// syntax is not that, so an XLSX file leaves them out, as OpenDocument leaves out an
    /// Excel formula it cannot read.
    final java.util.HashSet<String> odsNameText = new java.util.HashSet<String>();

    /// The names, upper case, an OpenDocument file declared as `table:named-expression` though
    /// they name plain cells, so a save writes them back as the element they were.
    final java.util.HashSet<String> odsNamedExpressions = new java.util.HashSet<String>();

    /// The base cell address an OpenDocument name kept as unread text ([#odsNameText]) was
    /// declared with, by key, so a save writes that text back where it was.
    final HashMap<String, String> odsNameBase = new HashMap<String, String>();

    // a change to a name, recorded before it: a step of its own, or part of the one that is open
    private void recordNames() {
        if (history != null && !loading) {
            boolean opened = history.enter();
            try {
                history.book(this);
            } finally {
                history.leave(opened);
            }
        }
    }

    /// What a structural edit changes besides cells, as one value the history puts back: the
    /// defined names, and for every sheet its own names and what refers to cells by place.
    /// Null when the workbook has none of it.
    Object bookState() {
        boolean any = !names.isEmpty() || xlsxBuiltinNames != null;
        for (Sheet s : sheets) {
            any |= !s.localNames.isEmpty() || s.hasPlaced();
        }
        if (!any) {
            return null;
        }
        List<Object[]> each = new ArrayList<Object[]>();
        for (Sheet s : sheets) {
            s.savedNames = savedNames(s.savedNames, s.localNames, s.localNodes, s.localFormulas);
            each.add(new Object[] {s, s.savedNames[0], s.savedNames[1], s.savedNames[2], s.placed()});
        }
        savedNames = savedNames(savedNames, names, nameNodes, nameFormulas);
        return new Object[] {savedNames[0], savedNames[1], savedNames[2], each, xlsxBuiltinNames};
    }

    // copies of the three, or the last ones while nothing in them has changed: a step for each
    // row put into a book of ten thousand names is not ten thousand entries
    private Object[] savedNames;

    private static Object[] savedNames(Object[] last, List<String> list, java.util.Map<String, Node> nodes,
            java.util.Map<String, String> formulas) {
        if (last != null && list.equals(last[0]) && nodes.equals(last[1]) && formulas.equals(last[2])) {
            return last;
        }
        return new Object[] {new ArrayList<String>(list), new HashMap<String, Node>(nodes),
            new HashMap<String, String>(formulas)};
    }

    @SuppressWarnings("unchecked")
    void restoreBook(Object state) {
        if (state == null) {
            names.clear();
            nameNodes.clear();
            nameFormulas.clear();
            for (Sheet s : sheets) {
                s.localNames.clear();
                s.localNodes.clear();
                s.localFormulas.clear();
                s.restorePlaced(new Object[] {new ArrayList<Object>(), new ArrayList<Object>(),
                    new ArrayList<Object>(), new ArrayList<Object>()});
            }
        } else {
            Object[] was = (Object[]) state;
            putNames(names, nameNodes, nameFormulas, was, 0);
            for (Object[] e : (List<Object[]>) was[3]) {
                Sheet s = (Sheet) e[0];
                putNames(s.localNames, s.localNodes, s.localFormulas, e, 1);
                s.restorePlaced((Object[]) e[4]);
            }
            xlsxBuiltinNames = (List<String[]>) was[4];
        }
        structureChanged();
        markAllStale();
        for (int s = 0; s < sheets.size(); s++) { //NOPMD ForLoopCanBeForeach - a listener may add a sheet while they are told
            sheets.get(s).fireAll();
        }
    }

    @SuppressWarnings("unchecked")
    private static void putNames(List<String> into, java.util.Map<String, Node> nodes,
            java.util.Map<String, String> formulas, Object[] was, int at) {
        into.clear();
        into.addAll((List<String>) was[at]);
        nodes.clear();
        nodes.putAll((java.util.Map<String, Node>) was[at + 1]);
        formulas.clear();
        formulas.putAll((java.util.Map<String, String>) was[at + 2]);
    }

    void defineName(String name, String text, Node node) {
        String key = FormulaParser.asciiUpper(name);
        odsNameText.remove(key);
        if (!nameFormulas.containsKey(key)) {
            names.add(name);
        }
        nameFormulas.put(key, text);
        if (node == null) {
            nameNodes.remove(key);
        } else {
            nameNodes.put(key, node);
        }
    }

    /// What a defined name stands for.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name, ignoring case
    ///
    /// #### Returns
    ///
    /// the formula without a leading `=`, or null when the name is not defined
    public String getDefinedName(String name) {
        return nameFormulas.get(FormulaParser.asciiUpper(name));
    }

    /// The defined names, in the order they were defined.
    ///
    /// #### Returns
    ///
    /// a new array
    public String[] getDefinedNames() {
        String[] out = new String[names.size()];
        names.toArray(out);
        return out;
    }

    Node definedNameNode(String name) {
        return nameNodes.get(FormulaParser.asciiUpper(name));
    }

    /// The definition a formula on `home` means by `name`: the sheet's own before the
    /// workbook's.
    Node definedNameNode(Sheet home, String name) {
        String key = FormulaParser.asciiUpper(name);
        if (home != null && home.localFormulas.containsKey(key)) {
            return home.localNodes.get(key);
        }
        return nameNodes.get(key);
    }

    void defineLocalName(Sheet sheet, String name, String text, Node node) {
        String key = FormulaParser.asciiUpper(name);
        sheet.odsNameText.remove(key);
        if (!sheet.localFormulas.containsKey(key)) {
            sheet.localNames.add(name);
        }
        sheet.localFormulas.put(key, text);
        if (node == null) {
            sheet.localNodes.remove(key);
        } else {
            sheet.localNodes.put(key, node);
        }
    }

    void setLocalName(Sheet sheet, String name, String formula) {
        if (name == null) {
            throw new IllegalArgumentException("A defined name needs a name");
        }
        String key = FormulaParser.asciiUpper(name);
        // what a file said of the name is stale once the application defines it
        sheet.odsNamedExpressions.remove(key);
        sheet.odsNameBase.remove(key);
        sheet.odsNameText.remove(key);
        if (formula == null) {
            if (sheet.localFormulas.containsKey(key)) {
                recordNames();
            }
            if (sheet.localFormulas.remove(key) != null) {
                sheet.localNodes.remove(key);
                for (int i = 0; i < sheet.localNames.size(); i++) {
                    if (sheet.localNames.get(i).equalsIgnoreCase(name)) {
                        sheet.localNames.remove(i);
                        break;
                    }
                }
            }
        } else {
            if (!FormulaParser.isName(name)) {
                throw new IllegalArgumentException("Not a name a formula can use: " + name);
            }
            String text = formula.startsWith("=") ? formula.substring(1) : formula;
            Node node;
            try {
                node = FormulaParser.parse(text, false);
            } catch (FormulaSyntaxException e) {
                throw new IllegalArgumentException("Cannot read the formula of " + name + ": " + e.getMessage()); //NOPMD PreserveStackTrace - the device library has no constructor that takes a cause
            }
            if (FormulaParser.hasSheetlessRef(node)) {
                // the sheet's own cells, and then they follow that sheet's edits
                FormulaParser.qualify(node, sheet.getName());
                text = FormulaParser.print(node, false);
            }
            recordNames();
            defineLocalName(sheet, name, text, node);
        }
        structureChanged();
        markAllStale();
        if (!loading) {
            for (int s = 0; s < sheets.size(); s++) { //NOPMD ForLoopCanBeForeach - a listener may add a sheet while they are told
                sheets.get(s).fireAll();
            }
        }
    }

    // whether any definition of the name, the workbook's or a sheet's, is volatile
    private boolean anyNameVolatile(String name, int depth) {
        if (isVolatile(definedNameNode(name), depth)) {
            return true;
        }
        String key = FormulaParser.asciiUpper(name);
        for (int s = 0; s < sheets.size(); s++) { //NOPMD ForLoopCanBeForeach - indexed like the other sheet walks
            if (isVolatile(sheets.get(s).localNodes.get(key), depth)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ formats

    /// The index of a format code in this workbook's table, added when it is new.
    int formatId(String code) {
        if (code == null || code.length() == 0) {
            return 0;
        }
        Integer id = formatIndex.get(code);
        if (id == null) {
            id = Integer.valueOf(formats.size());
            formats.add(new CellFormat(code));
            formatIndex.put(code, id);
        }
        return id.intValue();
    }

    CellFormat format(int id) {
        return formats.get(id < 0 || id >= formats.size() ? 0 : id);
    }

    int formatCount() {
        return formats.size();
    }

    /// The index of a style in this workbook's table, added when it is new; 0 for null.
    int styleId(CellStyle style) {
        if (style == null) {
            return 0;
        }
        Integer id = styleIndex.get(style);
        // the plain look is one whatever a file says of it
        boolean apart = id != null && id.intValue() != 0 && style.xlsxSource != null;
        if (apart) {
            id = sourcedIndex.get(style.sourceKey());
        }
        if (id == null) {
            id = Integer.valueOf(styles.size());
            styles.add(style);
            if (!apart) {
                styleIndex.put(style, id);
            }
            if (style.xlsxSource != null) {
                sourcedIndex.put(style.sourceKey(), id);
            }
        }
        return id.intValue();
    }

    CellStyle style(int id) {
        return styles.get(id < 0 || id >= styles.size() ? 0 : id);
    }

    int styleCount() {
        return styles.size();
    }

    /// Only the look of a cell changed: tells the listeners, and leaves every formula as it is.
    void styleChanged(Sheet sheet, int row, int col) {
        if (silent || listeners == null) {
            return;
        }
        noteChange();
        for (WorkbookListener l : new ArrayList<WorkbookListener>(listeners)) {
            l.cellEdited(sheet, row, col);
        }
    }

    // ------------------------------------------------------------------ calculation

    /// Calculates every formula again, whether or not anything it reads has changed. A
    /// formula that could not be read keeps the value its file stored.
    public void recalculate() {
        markAllStale();
        recalculateStale();
        for (int i = 0; i < sheets.size(); i++) { //NOPMD ForLoopCanBeForeach - a listener may add a sheet while they are told
            sheets.get(i).fireAll();
        }
    }

    /// Rows or columns of a sheet were inserted or removed: every formula and name that
    /// refers to the cells that moved is rewritten to follow them.
    void restructured(Sheet edited, boolean rows, int at, int delta) {
        restructureFormulas(edited, rows, at, delta);
        edited.shiftCharts(rows, at, delta);
        edited.shiftConditionalFormats(rows, at, delta);
        edited.shiftTables(rows, at, delta);
        for (Sheet each : sheets) {
            each.shiftDataValidations(edited, rows, at, delta);
            if (each != edited) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                each.shiftSparklineData(edited, rows, at, delta);
                each.shiftTableFormulas(edited, rows, at, delta);
            }
        }
        if (!silent) {
            noteChange();
        }
        if (listeners != null && !silent) {
            for (WorkbookListener l : new ArrayList<WorkbookListener>(listeners)) {
                l.structureChanged(edited, rows, at, delta);
            }
        }
    }

    private void restructureFormulas(Sheet edited, boolean rows, int at, int delta) {
        for (Sheet sheet : sheets) {
            int count = sheet.usedRows();
            for (int r = 0; r < count; r++) {
                Cell[] cells = sheet.rowCells(r);
                if (cells == null) {
                    continue;
                }
                for (Cell cell : cells) {
                    if (cell == null || cell.formula == null) {
                        continue;
                    }
                    Node moved = FormulaParser.restructure(cell.formula, sheet == edited, edited.getName(), rows, at, //NOPMD CompareObjectsWithEquals - a sheet is an identity
                            delta);
                    if (moved != cell.formula) { //NOPMD CompareObjectsWithEquals - the same object is meant, not an equal one
                        cell.formula = moved;
                        cell.formulaText = FormulaParser.display(moved);
                    }
                }
            }
        }
        for (String nameItem : names) {
            String key = FormulaParser.asciiUpper(nameItem);
            Node node = nameNodes.get(key);
            if (node != null) {
                Node moved = FormulaParser.restructureName(node, edited.getName(), rows, at, delta);
                if (moved != node) { //NOPMD CompareObjectsWithEquals - the same object is meant, not an equal one
                    nameNodes.put(key, moved);
                    nameFormulas.put(key, FormulaParser.display(moved));
                }
            }
        }
        for (Sheet each : sheets) {
            for (String nameItem : each.localNames) {
                String key = FormulaParser.asciiUpper(nameItem);
                Node node = each.localNodes.get(key);
                if (node != null) {
                    Node moved = FormulaParser.restructureName(node, edited.getName(), rows, at, delta);
                    if (moved != node) { //NOPMD CompareObjectsWithEquals - the same object is meant, not an equal one
                        each.localNodes.put(key, moved);
                        each.localFormulas.put(key, FormulaParser.display(moved));
                    }
                }
            }
        }
        moveBuiltinNames(edited, rows, at, delta);
        structureChanged();
        markAllStale();
        for (int s = 0; s < sheets.size(); s++) { //NOPMD ForLoopCanBeForeach - a listener may add a sheet while they are told
            Sheet each = sheets.get(s);
            if (each == edited && rows && delta > 0) { //NOPMD CompareObjectsWithEquals - the sheet itself
                // an insert a grid can follow: everything else on it is read again too
                each.fireRowsInserted(at);
            } else {
                each.fireAll();
            }
        }
    }

    // print areas and titles follow the cells they name, each one of several areas by itself
    private void moveBuiltinNames(Sheet edited, boolean rows, int at, int delta) {
        if (xlsxBuiltinNames == null) {
            return;
        }
        List<String[]> next = new ArrayList<String[]>();
        for (String[] d : xlsxBuiltinNames) {
            String text = d[1] == null ? null : movedAreas(d[1], edited, rows, at, delta);
            if (text == null || text.length() > 0) {
                next.add(new String[] {d[0], text, d[2], d[3]});
            }
        }
        xlsxBuiltinNames = next;
    }

    private static String movedAreas(String text, Sheet edited, boolean rows, int at, int delta) {
        StringBuilder out = new StringBuilder();
        int start = 0;
        boolean quoted = false;
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : ',';
            if (c == '\'') {
                quoted = !quoted;
            }
            if (c != ',' || quoted && i < text.length()) {
                continue;
            }
            String area = text.substring(start, i);
            start = i + 1;
            try {
                Node n = FormulaParser.parse(area, false);
                Node moved = FormulaParser.restructureName(n, edited.getName(), rows, at, delta);
                if (moved != n) { //NOPMD CompareObjectsWithEquals - the same object is meant, not an equal one
                    area = moved.kind == Node.REF ? FormulaParser.display(moved) : "";
                }
            } catch (IllegalArgumentException e) {
                // kept as the file has it
                area = text.substring(start - 1 - area.length(), i);
            }
            if (area.length() > 0) {
                out.append(out.length() == 0 ? "" : ",").append(area);
            }
        }
        return out.toString();
    }

    /// Whether a formula calls a function this package does not have.
    static boolean callsUnknown(Node node, int depth) {
        Node n = node;
        if (n == null || depth > FormulaParser.MAX_DEPTH * 4) {
            return false;
        }
        // down the left of a chain of operators in a loop: see Node.spine
        while (n.kind == Node.BINARY) {
            if (callsUnknown(n.args[1], depth + 1)) {
                return true;
            }
            n = n.args[0];
        }
        if (n.kind == Node.FUNC && n.value instanceof String
                && Functions.info(FormulaParser.asciiUpper((String) n.value)) < 0) {
            return true;
        }
        if (n.args != null) {
            for (Node arg : n.args) {
                if (callsUnknown(arg, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void markAllStale() {
        valueVersion++;
        for (Sheet sheet : sheets) {
            int rows = sheet.usedRows();
            for (int r = 0; r < rows; r++) {
                Cell[] cells = sheet.rowCells(r);
                if (cells == null) {
                    continue;
                }
                for (int c = 0; c < cells.length; c++) {
                    // nothing a cell reads has changed here, so one that calls a function
                    // this package does not have keeps the value its file stored
                    if (cells[c] != null && cells[c].formula != null && !cells[c].keepsCached) {
                        boolean clean = cells[c].state == Cell.CLEAN;
                        cells[c].state = Cell.DIRTY;
                        if (clean) {
                            markFilled(cells[c], null);
                        }
                    }
                }
            }
        }
    }

    private void recalculateStale() {
        if (calcNesting == 0) {
            evaluator.resetBudget();
        }
        calcNesting++;
        try {
            recalculateSheets();
        } finally {
            calcNesting--;
        }
    }

    /// How many calculations are under way, one inside another; the outermost one starts
    /// the evaluation budget afresh.
    private int calcNesting;

    private void recalculateSheets() {
        for (Sheet sheet : sheets) {
            int rows = sheet.usedRows();
            for (int r = 0; r < rows; r++) {
                Cell[] cells = sheet.rowCells(r);
                if (cells == null) {
                    continue;
                }
                for (Cell cellItem : cells) {
                    if (cellItem != null && cellItem.state != Cell.CLEAN) {
                        calculate(cellItem);
                    }
                }
            }
        }
    }

    /// The value of a cell, calculated first when something it reads has changed since it
    /// was. A cell that is being calculated right now is reading itself: that is a circular
    /// reference.
    Object valueOf(Cell c) {
        if (c == null) {
            return null;
        }
        if (c.state != Cell.CLEAN) {
            if (c.state == Cell.VISITING) {
                circle(c);
                return CellError.CIRCULAR;
            }
            calculate(c);
        }
        return c.value;
    }

    /// A cell that is being calculated was read again: it and every cell entered since are
    /// a circle, and each of them is the error whatever its formula makes of what it read.
    /// Without this `=COUNT(B1)+1` beside `=A1+1` is a number or an error depending on
    /// which of the two is looked at first, since COUNT does not mind an error.
    private void circle(Cell read) {
        for (int i = visiting.size() - 1; i >= 0; i--) {
            Cell v = visiting.get(i);
            if (v == read) { //NOPMD CompareObjectsWithEquals - a cell is an identity
                v.circular = true;
                return;
            }
            if (v.circular && read.circular) {
                // marked by an earlier turn round the same circle, and so is all below it
                return;
            }
            v.circular = true;
        }
    }

    /// Calculates a cell and, first, every stale cell it reads. The cells wait on a list and
    /// not on the call stack: a column in which every row adds to the one above is ten
    /// thousand cells deep, and a device's stack is not.
    private void calculate(Cell root) {
        int entered = visiting.size();
        boolean finished = false;
        if (calcNesting == 0) {
            evaluator.resetBudget();
        }
        calcNesting++;
        try {
            calculateFrom(root);
            finished = true;
        } finally {
            calcNesting--;
            if (!finished) {
                // Something escaped a formula (out of memory, a stack). The cells half way
                // through are left to be calculated again rather than reading as a circle
                // forever after.
                for (int i = visiting.size() - 1; i >= entered; i--) {
                    Cell v = visiting.remove(i);
                    v.circular = false;
                    v.state = Cell.DIRTY;
                }
            }
        }
    }

    private void calculateFrom(Cell root) {
        ArrayList<Cell> stack = new ArrayList<Cell>();
        stack.add(root);
        while (!stack.isEmpty()) {
            int top = stack.size() - 1;
            Cell c = stack.get(top);
            if (c.state == Cell.CLEAN) {
                stack.remove(top);
                continue;
            }
            if (c.state == Cell.DIRTY) {
                c.state = Cell.VISITING;
                visiting.add(c);
                if (c.formula != null) {
                    pushStalePrecedents(c, stack);
                }
                if (stack.size() - 1 != top) {
                    continue;
                }
            }
            // everything this cell reads directly is up to date
            stack.remove(top);
            Object v;
            if (c.formula == null && c.isArrayMember()) {
                // filled by its array formula, which hands it its element
                valueOf(c.arrayAnchor);
                v = c.value;
            } else if (c.formula == null) {
                v = c.value;
            } else {
                v = evaluator.evaluate(c.formula, c.sheet, c.row, c.col, c.arrayFormula, c.implicit);
                if (evaluator.spent) {
                    // out of budget: the value cached in the file stands until the next full
                    // recalculation tries again
                    v = c.value == null ? CellError.NUM : c.value;
                    c.spreadsKnown = true;
                } else {
                    c.spreads = evaluator.lastSpread;
                    c.spreadsKnown = true;
                }
                if (!evaluator.spent && c.arrayRows * c.arrayCols > 1 && c.arrayFormula) {
                    distribute(c, evaluator.lastMatrix, v);
                } else if (!evaluator.spent && !c.arrayFormula) {
                    v = spill(c, evaluator.lastSpread ? evaluator.lastMatrix : null, v);
                }
            }
            int last = visiting.size() - 1;
            if (last >= 0 && visiting.get(last) == c) { //NOPMD CompareObjectsWithEquals - a cell is an identity
                visiting.remove(last);
            } else {
                visiting.remove(c);
            }
            if (c.circular) {
                c.circular = false;
                v = CellError.CIRCULAR;
            }
            c.value = v;
            c.state = Cell.CLEAN;
        }
    }

    private void pushStalePrecedents(Cell c, ArrayList<Cell> stack) {
        Ref[] refs = references(c);
        for (Ref r : refs) {
            int first = indexOf(r.sheet);
            int last = r.lastSheet == null ? first : indexOf(r.lastSheet);
            if (first < 0 || last < 0) {
                continue;
            }
            for (int s = first; s <= last; s++) {
                Sheet sheet = sheets.get(s);
                int maxRow = Math.min(r.r2, sheet.usedRows() - 1);
                for (int row = r.r1; row <= maxRow; row++) {
                    Cell[] cells = sheet.rowCells(row);
                    if (cells == null) {
                        continue;
                    }
                    int maxCol = Math.min(r.c2, cells.length - 1);
                    for (int col = r.c1; col <= maxCol; col++) {
                        Cell p = cells[col];
                        if (p != null && p.state == Cell.DIRTY) {
                            stack.add(p);
                        }
                    }
                }
            }
        }
    }

    /// The references a formula names, directly or through defined names. What a formula
    /// reaches by calculating an address -- INDIRECT, OFFSET -- is not among them; such a
    /// formula is calculated again whenever anything changes.
    private Ref[] references(Cell c) {
        if (c.refs == null) {
            ArrayList<Ref> out = new ArrayList<Ref>();
            collect(c.formula, c.sheet, c.row, c.col, out, 0);
            Ref[] refs = new Ref[out.size()];
            out.toArray(refs);
            c.refs = refs;
        }
        return c.refs;
    }

    private void collect(Node n, Sheet home, int row, int col, ArrayList<Ref> out, int depth) {
        // depth counts every level, names' formulas included, as evaluation does: past
        // Evaluator.MAX_EVAL_DEPTH the formula is #NUM! and reads nothing more
        if (n == null || depth > Evaluator.MAX_EVAL_DEPTH) {
            return;
        }
        if (n.kind == Node.REF) {
            Sheet s = n.sheet == null ? home : getSheet(n.sheet);
            Sheet last = n.sheet2 == null ? null : getSheet(n.sheet2);
            if (s == null || n.sheet2 != null && last == null) {
                return;
            }
            if (last != null && indexOf(last) < indexOf(s)) {
                Sheet swap = s;
                s = last;
                last = swap;
            }
            out.add(new Ref(s, last, n.r1, n.c1, n.r2, n.c2));
            return;
        }
        if (n.kind == Node.NAME) {
            Node definition = definedNameNode(home, n.name());
            collect(definition == null ? null : FormulaParser.fromCell(definition, row, col), home, row, col, out, depth + 1);
            return;
        }
        if (n.kind == Node.BINARY) {
            // a chain of operators is walked and not recursed into: see Node.spine
            Node[] spine = Node.spine(n);
            collect(spine[0].args[0], home, row, col, out, depth + 1);
            for (Node link : spine) {
                collect(link.args[1], home, row, col, out, depth + 1);
            }
            return;
        }
        if (n.args != null) {
            for (int i = 0; i < n.args.length; i++) {
                collect(n.args[i], home, row, col, out, depth + 1);
            }
        }
    }

    /// Whether a formula has to be calculated again after any change at all: it uses a
    /// function whose result moves by itself, or one that reads cells it does not name.
    boolean isVolatile(Node node, int depth) {
        Node n = node;
        // every level counts, names' formulas included, as in collect
        if (n == null || depth > Evaluator.MAX_EVAL_DEPTH) {
            return false;
        }
        // down the left of a chain of operators in a loop: see Node.spine
        while (n.kind == Node.BINARY) {
            if (isVolatile(n.args[1], depth + 1)) {
                return true;
            }
            n = n.args[0];
        }
        if (n.kind == Node.FUNC) {
            int info = Functions.info(n.name());
            if (info >= 0 && (info & Functions.VOLATILE) != 0) {
                return true;
            }
        }
        if (n.kind == Node.NAME && anyNameVolatile(n.name(), depth + 1)) {
            return true;
        }
        if (n.args != null) {
            for (int i = 0; i < n.args.length; i++) {
                if (isVolatile(n.args[i], depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Long key(int sheet, int row, int col) {
        return Long.valueOf(((long) sheet << 34) | ((long) row << 14) | col);
    }

    /// Sheets were added, removed or reshaped: what is known about who reads what is void.
    void structureChanged() {
        pointReaders = null;
        rangeReaders = null;
        rangeRefs = null;
        for (Sheet sheet : sheets) {
            int rows = sheet.usedRows();
            for (int r = 0; r < rows; r++) {
                Cell[] cells = sheet.rowCells(r);
                if (cells == null) {
                    continue;
                }
                for (int c = 0; c < cells.length; c++) {
                    if (cells[c] != null) {
                        cells[c].refs = null;
                    }
                }
            }
        }
    }

    private void rebuildReaders() {
        pointReaders = new HashMap<Long, ArrayList<Cell>>();
        rangeReaders = new ArrayList<Cell>();
        rangeRefs = new ArrayList<Ref>();
        volatileCells.clear();
        for (Sheet sheet : sheets) {
            int rows = sheet.usedRows();
            for (int r = 0; r < rows; r++) {
                Cell[] cells = sheet.rowCells(r);
                if (cells == null) {
                    continue;
                }
                for (Cell cell : cells) {
                    if (cell != null && cell.formula != null) {
                        register(cell);
                    }
                }
            }
        }
    }

    private void register(Cell cell) {
        if (cell.alwaysDirty) {
            volatileCells.add(cell);
        }
        Ref[] refs = references(cell);
        for (Ref r : refs) {
            long count = (long) r.rows() * r.cols();
            if (r.lastSheet != null || count > POINT_LIMIT) {
                rangeReaders.add(cell);
                rangeRefs.add(r);
                continue;
            }
            int sheet = indexOf(r.sheet);
            for (int row = r.r1; row <= r.r2; row++) {
                for (int col = r.c1; col <= r.c2; col++) {
                    Long k = key(sheet, row, col);
                    ArrayList<Cell> list = pointReaders.get(k);
                    if (list == null) {
                        list = new ArrayList<Cell>(2);
                        pointReaders.put(k, list);
                    }
                    list.add(cell);
                }
            }
        }
    }

    /// A formula was put into a cell.
    void formulaSet(Cell cell) {
        cell.refs = null;
        cell.alwaysDirty = isVolatile(cell.formula, 0);
        if (pointReaders != null) {
            register(cell);
        }
    }

    /// The content of a cell changed. Marks every formula that reads it, and every formula
    /// that reads one of those, as stale, and tells the sheets' listeners. Nothing is
    /// calculated here: a stale cell is calculated when its value is asked for, which for a
    /// cell on screen is the repaint the event leads to.
    void cellChanged(Sheet sheet, int row, int col) {
        valueVersion++;
        if (silent) {
            return;
        }
        noteChange();
        if (pointReaders == null) {
            rebuildReaders();
        }
        ArrayList<Cell> queue = new ArrayList<Cell>();
        markReaders(sheet, row, col, queue);
        retrySpills(sheet, row, col, queue);
        for (Cell v : volatileCells) {
            if (v.alwaysDirty) {
                mark(v, queue);
            }
        }
        for (int i = 0; i < queue.size(); i++) { //NOPMD ForLoopCanBeForeach - the list grows while it is walked
            Cell c = queue.get(i);
            markReaders(c.sheet, c.row, c.col, queue);
        }
        // told once what reads the cell is stale: a listener that saves the workbook then saves
        // the new results
        if (listeners != null) {
            for (WorkbookListener l : new ArrayList<WorkbookListener>(listeners)) {
                l.cellEdited(sheet, row, col);
            }
        }
        sheet.fire(row, col);
        for (int i = 0; i < queue.size(); i++) { //NOPMD ForLoopCanBeForeach - a listener may edit a cell, which walks these lists again
            Cell c = queue.get(i);
            if (c.sheet != sheet || c.row != row || c.col != col) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                c.sheet.fire(c.row, c.col);
            }
        }
    }

    private void markReaders(Sheet sheet, int row, int col, ArrayList<Cell> queue) {
        int index = indexOf(sheet);
        ArrayList<Cell> list = pointReaders.get(key(index, row, col));
        if (list != null) {
            for (Cell reader : list) {
                mark(reader, queue);
            }
        }
        // Tested one by one: a sheet with thousands of large ranges pays for each of them on
        // every edit. The ranges of one sheet are few in the files this is meant for.
        for (int i = 0; i < rangeRefs.size(); i++) {
            Cell reader = rangeReaders.get(i);
            if (reader.state != Cell.CLEAN) {
                continue;
            }
            Ref r = rangeRefs.get(i);
            if (row < r.r1 || row > r.r2 || col < r.c1 || col > r.c2) {
                continue;
            }
            if (r.lastSheet == null ? r.sheet != sheet : index < indexOf(r.sheet) || index > indexOf(r.lastSheet)) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                continue;
            }
            mark(reader, queue);
        }
    }

    private void mark(Cell reader, ArrayList<Cell> queue) {
        // a cell that was a formula when it was registered may hold a plain value by now
        if (reader.state == Cell.CLEAN && reader.formula != null && reader.sheet != null) {
            reader.state = Cell.DIRTY;
            queue.add(reader);
            markFilled(reader, queue);
        }
    }

    // the cells a formula that became stale fills are stale with it; `queue`, where there is
    // one, gets them for what reads them
    private void markFilled(Cell anchor, ArrayList<Cell> queue) {
        if (anchor.dynamic || !anchor.arrayFormula && mayFill(anchor.formula, anchor.sheet, 0)) {
            // it may fill more cells than it did, or fewer, and none of them can tell
            awaitSpill(anchor);
        }
        if (!anchor.arrayFormula && !anchor.dynamic || anchor.arrayRows * anchor.arrayCols <= 1) {
            return;
        }
        for (int r = 0; r < anchor.arrayRows; r++) {
            for (int c = 0; c < anchor.arrayCols; c++) {
                Cell member = r == 0 && c == 0 ? null : anchor.sheet.cell(anchor.row + r, anchor.col + c);
                if (member != null && member.arrayAnchor == anchor && member.isArrayMember() //NOPMD CompareObjectsWithEquals - a cell is an identity
                        && member.state == Cell.CLEAN) {
                    member.state = Cell.DIRTY;
                    if (queue != null) {
                        queue.add(member);
                    }
                }
            }
        }
    }

    /// The day number a workbook of this date system stores for a moment.
    double toSerial(Date date) {
        return DateUtil.toSerial(date, date1904);
    }
}
