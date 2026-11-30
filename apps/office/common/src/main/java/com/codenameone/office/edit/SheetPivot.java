/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import com.codename1.spreadsheet.CellStyle;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.ui.Component;
import com.codename1.ui.FontImage;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// A pivot table: the selected data (or the whole sheet) summarised on a new sheet, one row per
/// distinct value of one column, optionally one column per value of another, each cell the sum,
/// count, average, largest or smallest of a third column, with totals.
///
/// The summary is made of SUMIFS, COUNTIFS, AVERAGEIFS, MAXIFS and MINIFS formulas over the
/// source, so it follows later edits to the data and survives every file format as it is. A
/// value added to the data that is a new category needs a new pivot.
final class SheetPivot {
    private static final String[] FUNCTIONS = {"Sum", "Count", "Average", "Max", "Min"};
    private static final String[] IFS = {"SUMIFS", "COUNTIFS", "AVERAGEIFS", "MAXIFS", "MINIFS"};
    private static final String[] PLAIN = {"SUM", "COUNTA", "AVERAGE", "MAX", "MIN"};
    /// The most distinct rows and columns a pivot makes.
    static final int MAX_ROWS = 500;
    static final int MAX_COLUMNS = 50;
    private final PartEditors.SheetEditor editor;

    private SheetPivot(PartEditors.SheetEditor editor) {
        this.editor = editor;
    }

    /// Adds the command to a set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    /// - `editor`: the sheet editor
    static void register(CommandSet set, PartEditors.SheetEditor editor) {
        new SheetPivot(editor).add(set);
    }

    private void add(CommandSet set) {
        set.add(new OfficeCommand("data.pivot", "Insert", "Tables", "Pivot table", FontImage.MATERIAL_PIVOT_TABLE_CHART,
                a -> choose(a)).arg("rows FIELD [columns FIELD] values FIELD [sum|count|average|max|min]",
                this::pivotArg).keywords("summarize group totals crosstab")
                .enabledWhen(() -> source().length == 4, "Select data with a header row first"));
    }

    // the source range [top, left, bottom, right]: the selection when it is a block of rows and
    // columns, otherwise the sheet's used cells
    private int[] source() {
        Sheet s = shown();
        int[] r = SheetData.selection(editor.getGrid());
        if (r.length == 4 && r[2] > r[0] && r[3] > r[1]) {
            return r;
        }
        int rows = s.getUsedRowCount();
        int cols = s.getUsedColumnCount();
        return rows < 2 || cols < 1 ? new int[0] : new int[] {0, 0, rows - 1, cols - 1};
    }

    private Sheet shown() {
        return editor.getWorkbook().getSheet(editor.getSheetIndex());
    }

    private String[] headers(int[] r) {
        String[] h = new String[r[3] - r[1] + 1];
        for (int c = r[1]; c <= r[3]; c++) {
            Object v = shown().getCellValue(r[0], c);
            h[c - r[1]] = v == null || String.valueOf(v).length() == 0
                    ? "Column " + Words.letters(Sheet.formatAddress(0, c, false)) : String.valueOf(v);
        }
        return h;
    }

    private void choose(Component anchor) {
        final int[] r = source();
        if (r.length != 4) {
            return;
        }
        final String[] h = headers(r);
        final int[] pick = new int[3];
        Runnable[] rowsActs = new Runnable[h.length];
        for (int i = 0; i < h.length; i++) {
            final int rowField = i;
            rowsActs[i] = () -> {
                pick[0] = rowField;
                String[] cols = new String[h.length + 1];
                cols[0] = "None";
                System.arraycopy(h, 0, cols, 1, h.length);
                Runnable[] colActs = new Runnable[cols.length];
                for (int j = 0; j < cols.length; j++) {
                    final int colField = j - 1;
                    colActs[j] = () -> {
                        pick[1] = colField;
                        Runnable[] valActs = new Runnable[h.length];
                        for (int k = 0; k < h.length; k++) {
                            final int valueField = k;
                            valActs[k] = () -> {
                                pick[2] = valueField;
                                Runnable[] fnActs = new Runnable[FUNCTIONS.length];
                                for (int f = 0; f < FUNCTIONS.length; f++) {
                                    final int fn = f;
                                    fnActs[f] = () -> told(make(r, pick[0], pick[1], pick[2], fn));
                                }
                                Ask.choose(anchor, "Summarize by", FUNCTIONS, 0, fnActs);
                            };
                        }
                        Ask.choose(anchor, "Values", h, -1, valActs);
                    };
                }
                Ask.choose(anchor, "Columns", cols, 0, colActs);
            };
        }
        Ask.choose(anchor, "Rows", h, -1, rowsActs);
    }

    private static void told(String problem) {
        if (problem != null) {
            Ask.tell("Pivot table", problem);
        }
    }

    private String pivotArg(String v) {
        int[] r = source();
        if (r.length != 4) {
            return "Select data with a header row first";
        }
        String[] h = headers(r);
        String[] words = Words.of(v);
        int rowField = -1;
        int colField = -1;
        int valueField = -1;
        int fn = 0;
        for (int i = 0; i < words.length; i++) {
            String w = words[i];
            if (i + 1 < words.length && ("rows".equalsIgnoreCase(w) || "columns".equalsIgnoreCase(w)
                    || "values".equalsIgnoreCase(w))) {
                int f = field(h, r, words[i + 1]);
                if (f < 0) {
                    return "No column is called " + words[i + 1];
                }
                if ("rows".equalsIgnoreCase(w)) {
                    rowField = f;
                } else if ("columns".equalsIgnoreCase(w)) {
                    colField = f;
                } else {
                    valueField = f;
                }
                i++;
            } else {
                for (int f = 0; f < FUNCTIONS.length; f++) {
                    if (FUNCTIONS[f].equalsIgnoreCase(w)) {
                        fn = f;
                    }
                }
            }
        }
        if (rowField < 0 || valueField < 0) {
            return "Name the rows and the values, such as: rows Region values Sales sum";
        }
        return make(r, rowField, colField, valueField, fn);
    }

    // a header name, or a column letter, to its index in the source
    private static int field(String[] h, int[] r, String name) {
        for (int i = 0; i < h.length; i++) {
            if (h[i].equalsIgnoreCase(name)) {
                return i;
            }
        }
        int[] a = Sheet.parseAddress(name + "1");
        if (a.length == 2 && a[1] >= r[1] && a[1] <= r[3]) {
            return a[1] - r[1];
        }
        return -1;
    }

    private List<Object> distinct(int[] r, int field, int max) {
        List<Object> out = new ArrayList<Object>();
        for (int row = r[0] + 1; row <= r[2] && out.size() < max; row++) {
            Object v = shown().getCellValue(row, r[1] + field);
            if (v != null && String.valueOf(v).length() > 0 && !out.contains(v)) {
                out.add(v);
            }
        }
        return out;
    }

    // null when made, otherwise why not
    private String make(int[] r, int rowField, int colField, int valueField, int fn) {
        Workbook w = editor.getWorkbook();
        Sheet src = shown();
        List<Object> rowKeys = distinct(r, rowField, MAX_ROWS);
        List<Object> colKeys = colField < 0 ? new ArrayList<Object>() : distinct(r, colField, MAX_COLUMNS);
        if (rowKeys.isEmpty()) {
            return "The rows column has no values";
        }
        String[] h = headers(r);
        String quoted = "'" + src.getName().replace("'", "''") + "'!";
        String rowRange = quoted + range(r, rowField);
        String colRange = colField < 0 ? null : quoted + range(r, colField);
        String valRange = quoted + range(r, valueField);
        String name = null;
        for (int n = 1; name == null; n++) {
            if (w.getSheet("Pivot" + n) == null) {
                name = "Pivot" + n;
            }
        }
        CellStyle bold = CellStyle.DEFAULT.withBold(true);
        w.getHistory().beginGroup();
        try {
            Sheet p = w.addSheet(name);
            p.setCellValue(0, 0, FUNCTIONS[fn] + " of " + h[valueField]);
            p.setCellStyle(0, 0, bold);
            int cols = Math.max(1, colKeys.size());
            for (int c = 0; c < colKeys.size(); c++) {
                p.setCellValue(0, c + 1, colKeys.get(c));
                p.setCellStyle(0, c + 1, bold);
            }
            if (colKeys.isEmpty()) {
                p.setCellValue(0, 1, h[valueField]);
                p.setCellStyle(0, 1, bold);
            }
            int total = rowKeys.size() + 1;
            int totalCol = cols + 1;
            p.setCellValue(total, 0, "Grand total");
            p.setCellStyle(total, 0, bold);
            if (!colKeys.isEmpty()) {
                p.setCellValue(0, totalCol, "Grand total");
                p.setCellStyle(0, totalCol, bold);
            }
            for (int i = 0; i < rowKeys.size(); i++) {
                int row = i + 1;
                p.setCellValue(row, 0, rowKeys.get(i));
                String rowCrit = rowRange + "," + "$A" + (row + 1);
                for (int c = 0; c < cols; c++) {
                    String crit = colKeys.isEmpty() ? rowCrit
                            : rowCrit + "," + colRange + "," + letters(c + 1) + "$1";
                    p.setCellFormula(row, c + 1, ifs(fn, valRange, crit));
                }
                if (!colKeys.isEmpty()) {
                    p.setCellFormula(row, totalCol, ifs(fn, valRange, rowCrit));
                }
            }
            for (int c = 0; c < cols; c++) {
                String f = colKeys.isEmpty() ? plain(fn, valRange)
                        : ifs(fn, valRange, colRange + "," + letters(c + 1) + "$1");
                p.setCellFormula(total, c + 1, f);
                p.setCellStyle(total, c + 1, bold);
            }
            if (!colKeys.isEmpty()) {
                p.setCellFormula(total, totalCol, plain(fn, valRange));
                p.setCellStyle(total, totalCol, bold);
            }
            p.setFrozenPanes(1, 1);
        } finally {
            w.getHistory().endGroup();
        }
        editor.showSheet(w.getSheetCount() - 1);
        return null;
    }

    private static String ifs(int fn, String values, String criteria) {
        // COUNTIFS counts the rows matching; it takes no range of values
        return fn == 1 ? "=COUNTIFS(" + criteria + ")" : "=" + IFS[fn] + "(" + values + "," + criteria + ")";
    }

    private static String plain(int fn, String values) {
        return "=" + PLAIN[fn] + "(" + values + ")";
    }

    // the data rows of one source column, absolute
    private static String range(int[] r, int field) {
        int c = r[1] + field;
        return Sheet.formatAddress(r[0] + 1, c, true) + ":" + Sheet.formatAddress(r[2], c, true);
    }

    private static String letters(int column) {
        return Words.letters(Sheet.formatAddress(0, column, false));
    }
}
