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
import com.codename1.spreadsheet.SheetChart;
import com.codename1.spreadsheet.Workbook;
import com.codename1.ui.Component;
import com.codename1.ui.FontImage;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// The commands of a workbook's sheets: add one, rename, duplicate, move and delete the one
/// shown. Each shows the sheet it leaves the workbook on, as a spreadsheet's tabs do.
final class SheetTabs {
    private final PartEditors.SheetEditor editor;

    private SheetTabs(PartEditors.SheetEditor editor) {
        this.editor = editor;
    }

    /// Adds the commands to a set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    /// - `editor`: the sheet editor
    static void register(CommandSet set, PartEditors.SheetEditor editor) {
        new SheetTabs(editor).add(set);
    }

    private Workbook book() {
        return editor.getWorkbook();
    }

    private void add(CommandSet set) {
        OfficeCommand.Check several = () -> book().getSheetCount() > 1;
        set.add(new OfficeCommand("sheet.new", "Sheet", "Sheets", "New sheet",
                FontImage.MATERIAL_ADD, a -> newSheet()).keywords("add tab worksheet"));
        set.add(new OfficeCommand("sheet.rename", "Sheet", "Sheets", "Rename sheet",
                FontImage.MATERIAL_DRIVE_FILE_RENAME_OUTLINE,
                a -> told("Rename sheet", rename(Ask.value("Rename sheet", "The sheet's name", shown().getName()))))
                .arg("The sheet's name", this::rename));
        set.add(new OfficeCommand("sheet.duplicate", "Sheet", "Sheets", "Duplicate sheet",
                FontImage.MATERIAL_CONTENT_COPY, a -> duplicate()).keywords("copy"));
        set.add(new OfficeCommand("sheet.move", "Sheet", "Sheets", "Move sheet right",
                FontImage.MATERIAL_ARROW_FORWARD, a -> move(1))
                .enabledWhen(() -> editor.getSheetIndex() < book().getSheetCount() - 1, "This is the last sheet")
                .keywords("reorder order"));
        set.add(new OfficeCommand("sheet.moveLeft", "Sheet", "Sheets", "Move sheet left",
                FontImage.MATERIAL_ARROW_BACK, a -> move(-1))
                .enabledWhen(() -> editor.getSheetIndex() > 0, "This is the first sheet")
                .keywords("reorder order"));
        set.add(new OfficeCommand("cell.insertFunction", "Formulas", "Functions", "Insert function",
                FontImage.MATERIAL_FUNCTIONS, a -> chooseFunction(a))
                .arg("a function name such as SUM", this::insertFunction)
                .keywords("formula sum average fx"));
        set.add(new OfficeCommand("sheet.color", "Sheet", "Sheets", "Tab color",
                FontImage.MATERIAL_PALETTE, a -> tabColor(a))
                .arg("a color such as Red, #2E7D32 or None", this::tabColor).keywords("colour tab"));
        set.add(new OfficeCommand("sheet.protect", "Sheet", "Sheets", "Protect sheet",
                FontImage.MATERIAL_LOCK, a -> protect())
                .on(() -> shown().isProtected()).keywords("lock read only"));
        set.add(new OfficeCommand("sheet.delete", "Sheet", "Sheets", "Delete sheet",
                FontImage.MATERIAL_DELETE, a -> delete())
                .enabledWhen(several, "A workbook keeps at least one sheet"));
    }

    // the functions people reach for first, then every other one in order
    private static final String[] COMMON = {"SUM", "AVERAGE", "COUNT", "MAX", "MIN", "IF", "VLOOKUP", "XLOOKUP",
        "ROUND", "CONCAT", "TODAY"};

    private void chooseFunction(Component anchor) {
        java.util.ArrayList<String> names = new java.util.ArrayList<String>();
        String[] all = Workbook.getSupportedFunctions();
        for (String c : COMMON) {
            if (java.util.Arrays.asList(all).contains(c)) {
                names.add(c);
            }
        }
        for (String n : all) {
            if (!names.contains(n)) {
                names.add(n);
            }
        }
        String[] labels = names.toArray(new String[names.size()]);
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final String name = labels[i];
            acts[i] = () -> insertFunction(name);
        }
        Ask.choose(anchor, "Insert function", labels, -1, acts);
    }

    // starts "=NAME(" in the formula bar, to be finished and entered as typing it would be
    private String insertFunction(String name) {
        String n = name == null ? "" : name.trim();
        String found = null;
        for (String f : Workbook.getSupportedFunctions()) {
            if (f.equalsIgnoreCase(n)) {
                found = f;
            }
        }
        if (found == null) {
            return "No function is called " + n;
        }
        com.codename1.spreadsheet.FormulaBar bar = editor.getFormulaBar();
        if (bar == null) {
            return "No cell is being edited";
        }
        String text = bar.getText();
        bar.setText(text != null && text.startsWith("=") ? text + found + "(" : "=" + found + "(");
        return null;
    }

    private void tabColor(Component anchor) {
        String[] names = DeckCommands.colorNames();
        Runnable[] acts = new Runnable[names.length];
        for (int i = 0; i < names.length; i++) {
            final String n = names[i];
            acts[i] = () -> tabColor(n);
        }
        Ask.choose(anchor, "Tab color", names, -1, acts);
    }

    // null when colored, otherwise why not
    private String tabColor(String name) {
        final Sheet s = shown();
        return DeckCommands.colorArg(name, c -> s.setTabColor(c));
    }

    private void protect() {
        Sheet s = shown();
        s.setProtected(!s.isProtected());
        editor.showSheet(editor.getSheetIndex());
    }

    private Sheet shown() {
        return book().getSheet(editor.getSheetIndex());
    }

    private static void told(String title, String problem) {
        if (problem != null) {
            Ask.tell(title, problem);
        }
    }

    // the first "Sheet<n>" the workbook does not have, as a spreadsheet names a new sheet
    private String freeName(String stem) {
        for (int n = book().getSheetCount() + 1;; n++) {
            String name = stem + n;
            if (book().getSheet(name) == null) {
                return name;
            }
        }
    }

    private void newSheet() {
        book().addSheet(freeName("Sheet"));
        editor.showSheet(book().getSheetCount() - 1);
    }

    // null when renamed, otherwise why not
    private String rename(String name) {
        if (name == null) {
            return null;
        }
        String n = name.trim();
        try {
            book().renameSheet(editor.getSheetIndex(), n);
        } catch (IllegalArgumentException bad) {
            return bad.getMessage();
        }
        return null;
    }

    // a copy beside the sheet: cells as typed, so a formula reads the copy's own cells, with
    // their looks, the column widths, the merges, the charts, the frozen panes, the view
    // settings and the hidden rows and columns
    private void duplicate() {
        Sheet from = shown();
        String stem = from.getName() + " (";
        String name = null;
        for (int n = 2; name == null; n++) {
            if (book().getSheet(stem + n + ")") == null) {
                name = stem + n + ")";
            }
        }
        Workbook w = book();
        w.getHistory().beginGroup();
        try {
            Sheet to = w.addSheet(name);
            for (int r = 0; r < from.getUsedRowCount(); r++) {
                for (int c = 0; c < from.getUsedColumnCount(); c++) {
                    String f = from.getCellFormula(r, c);
                    if (f != null) {
                        to.setCellFormula(r, c, f);
                    } else if (from.getCellValue(r, c) != null) {
                        to.setCellValue(r, c, from.getCellValue(r, c));
                    }
                    CellStyle st = from.getCellStyle(r, c);
                    if (!CellStyle.DEFAULT.equals(st)) {
                        to.setCellStyle(r, c, st);
                    }
                }
            }
            for (int c = 0; c < from.getWidthExtent(); c++) {
                double width = from.getColumnWidth(c);
                if (width > 0) {
                    to.setColumnWidth(c, width);
                }
            }
            for (int i = 0; i < from.getMergedRegionCount(); i++) {
                int[] m = from.getMergedRegion(i);
                to.addMergedRegion(m[0], m[1], m[2], m[3]);
            }
            for (SheetChart chart : from.getCharts()) {
                to.addChart(chart);
            }
            to.setFrozenPanes(from.getFrozenRows(), from.getFrozenColumns());
            to.setTabColor(from.getTabColor());
            to.setProtected(from.isProtected());
            for (int r = Math.max(from.getRowCount(), from.getUsedRowCount()) - 1; r >= 0; r--) {
                if (from.getRowHeight(r) > 0) {
                    to.setRowHeight(r, from.getRowHeight(r));
                }
            }
            to.setDataValidations(from.getDataValidations());
            to.setConditionalFormats(from.getConditionalFormats());
            to.setGridLinesShown(from.isGridLinesShown());
            to.setFormulasShown(from.isFormulasShown());
            for (int r = Math.max(from.getRowCount(), from.getUsedRowCount()) - 1; r >= 0; r--) {
                if (from.isRowHidden(r)) {
                    to.setRowHidden(r, true);
                }
            }
            for (int c = Math.max(from.getColumnCount(), from.getUsedColumnCount()) - 1; c >= 0; c--) {
                if (from.isColumnHidden(c)) {
                    to.setColumnHidden(c, true);
                }
            }
            int at = w.getSheetCount() - 1;
            int beside = editor.getSheetIndex() + 1;
            if (at != beside) {
                w.moveSheet(at, beside);
            }
            editor.showSheet(beside);
        } finally {
            w.getHistory().endGroup();
        }
    }

    private void move(int delta) {
        int from = editor.getSheetIndex();
        int to = from + delta;
        if (to < 0 || to >= book().getSheetCount()) {
            return;
        }
        book().moveSheet(from, to);
        editor.showSheet(to);
    }

    // Deleting a sheet is confirmed and cannot be undone: the history holds edits to its cells
    // that would have nowhere to go, so it starts again from here, as it does after opening
    private void delete() {
        if (book().getSheetCount() < 2) {
            return;
        }
        Sheet s = shown();
        if (!Ask.confirm("Delete sheet", "Delete " + s.getName() + "? This cannot be undone.", "Delete")) {
            return;
        }
        int at = editor.getSheetIndex();
        book().removeSheet(at);
        book().getHistory().clear();
        editor.showSheet(Math.min(at, book().getSheetCount() - 1));
    }
}
