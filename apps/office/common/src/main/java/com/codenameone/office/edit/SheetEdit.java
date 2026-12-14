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

import com.codename1.spreadsheet.CellStyle;
import com.codename1.spreadsheet.GoalSeek;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetTable;
import com.codename1.ui.FontImage;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.capture.CameraInput;
import com.codenameone.office.capture.PageLayout;
import com.codenameone.office.capture.Receipt;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The sheet's editing commands that work on the selected range: clearing, filling, going to
/// a cell, the decimals of a number, column widths and named ranges. Each is one step to undo.
public final class SheetEdit {
    private static final String GENERAL = "General";
    private final DataGrid grid;

    // the sheet the grid shows now: a sheet tab changes it under the commands
    private Sheet sheet() {
        return SheetData.sheetOf(grid);
    }

    private SheetEdit(DataGrid grid) {
        this.grid = grid;
    }

    /// Adds the commands to a set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    /// - `grid`: the grid showing the sheet
    public static void register(CommandSet set, DataGrid grid) {
        new SheetEdit(grid).add(set);
    }

    private void add(CommandSet set) {
        OfficeCommand.Check cell = () -> SheetData.selection(grid).length == 4;
        String noCell = "Select a cell first";
        OfficeCommand.Check tall = () -> {
            int[] r = SheetData.selection(grid);
            return r.length == 4 && r[2] > r[0];
        };
        OfficeCommand.Check wide = () -> {
            int[] r = SheetData.selection(grid);
            return r.length == 4 && r[3] > r[1];
        };
        set.add(new OfficeCommand("edit.clear", "Edit", "Clear", "Clear contents",
                FontImage.MATERIAL_BACKSPACE, a -> clear(false)).enabledWhen(cell, noCell)
                .keywords("delete erase empty"));
        set.add(new OfficeCommand("edit.clearFormat", "Edit", "Clear", "Clear formatting",
                FontImage.MATERIAL_FORMAT_CLEAR, a -> clear(true)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("edit.fillDown", "Edit", "Fill", "Fill down",
                FontImage.MATERIAL_VERTICAL_ALIGN_BOTTOM, a -> fill(true))
                .enabledWhen(tall, "Select the cell to copy and the cells below it"));
        set.add(new OfficeCommand("edit.fillRight", "Edit", "Fill", "Fill right",
                FontImage.MATERIAL_KEYBOARD_TAB, a -> fill(false))
                .enabledWhen(wide, "Select the cell to copy and the cells right of it"));
        set.add(new OfficeCommand("column.addNamed", "Rows", "Columns", "Add named column",
                FontImage.MATERIAL_VIEW_COLUMN, a -> told("Add named column", addNamed(Ask.value("Add named column",
                        "The column's name", null)))).hide().arg("the column's name", this::addNamed)
                .enabledWhen(cell, noCell));
        set.add(new OfficeCommand("insert.photoTable", "Insert", "Camera", "Table from photo",
                FontImage.MATERIAL_PHOTO_CAMERA, a -> CameraInput.capture("Table from photo",
                        words -> told("Table from photo", putTable(PageLayout.table(words)))))
                .enabledWhen(cell, noCell).keywords("camera scan picture ocr"));
        set.add(new OfficeCommand("insert.receipt", "Insert", "Camera", "Receipt to expense row",
                FontImage.MATERIAL_RECEIPT, a -> CameraInput.capture("Receipt",
                        words -> receipt(a, Receipt.parse(PageLayout.lineTexts(words)))))
                .keywords("camera scan expense ocr"));
        set.add(new OfficeCommand("edit.goTo", "Edit", "Find", "Go to cell",
                FontImage.MATERIAL_NEAR_ME, a -> told("Go to cell", goTo(Ask.value("Go to cell", "A cell such as B7", null))))
                .arg("A cell such as B7", this::goTo));
        set.add(new OfficeCommand("view.zoomIn", "View", "Zoom", "Zoom in",
                FontImage.MATERIAL_ZOOM_IN, a -> zoom(1.25f))
                .enabledWhen(() -> grid.getZoom() < 3.99f, "The sheet is as large as it goes").keywords("bigger magnify"));
        set.add(new OfficeCommand("view.zoomOut", "View", "Zoom", "Zoom out",
                FontImage.MATERIAL_ZOOM_OUT, a -> zoom(0.8f))
                .enabledWhen(() -> grid.getZoom() > 0.26f, "The sheet is as small as it goes").keywords("smaller"));
        new com.codenameone.office.ui.ZoomControl(grid).register(set);
        set.add(new OfficeCommand("view.gridlines", "View", "Show", "Gridlines",
                FontImage.MATERIAL_GRID_ON, a -> view(true)).on(() -> sheet().isGridLinesShown())
                .keywords("grid lines borders"));
        set.add(new OfficeCommand("view.formulas", "View", "Show", "Formulas",
                FontImage.MATERIAL_FUNCTIONS, a -> view(false)).on(() -> sheet().isFormulasShown())
                .keywords("show formulas results"));
        set.add(new OfficeCommand("cell.decimalMore", "Format", "Number", "More decimals",
                FontImage.MATERIAL_EXPOSURE_PLUS_1, a -> decimals(1)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("cell.decimalLess", "Format", "Number", "Fewer decimals",
                FontImage.MATERIAL_EXPOSURE_NEG_1, a -> decimals(-1)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("cell.date", "Format", "Number", "Date",
                FontImage.MATERIAL_EVENT, a -> ToolStrips.format(grid, "yyyy-mm-dd")).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("cell.time", "Format", "Number", "Time",
                FontImage.MATERIAL_SCHEDULE, a -> ToolStrips.format(grid, "hh:mm")).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("cell.text", "Format", "Number", "Plain text",
                FontImage.MATERIAL_TEXT_FIELDS, a -> ToolStrips.format(grid, "@")).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("column.width", "Columns", "Size", "Column width",
                FontImage.MATERIAL_SWAP_HORIZ, a -> told("Column width", width(Ask.value("Column width", "Width in characters",
                widthText()))))
                .arg("Width in characters", this::width).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("cell.comment", "Insert", "Notes", "Comment",
                FontImage.MATERIAL_COMMENT, a -> told("Comment", comment(Ask.value("Comment",
                "The comment; empty removes it", here(true)))))
                .arg("The comment; empty removes it", this::comment).enabledWhen(cell, noCell).keywords("note annotate"));
        set.add(new OfficeCommand("cell.link", "Insert", "Links", "Link",
                FontImage.MATERIAL_LINK, a -> told("Link", link(Ask.value("Link",
                "A web address, or #Sheet2!A1 for a place in the workbook; empty removes it", here(false)))))
                .arg("A web address or #Sheet!A1; empty removes it", this::link).enabledWhen(cell, noCell)
                .keywords("hyperlink url"));
        set.add(new OfficeCommand("row.height", "Rows", "Size", "Row height",
                FontImage.MATERIAL_SWAP_VERT, a -> told("Row height", height(Ask.value("Row height", "Height in points",
                heightText()))))
                .arg("Height in points", this::height).enabledWhen(cell, noCell).keywords("tall size"));
        set.add(new OfficeCommand("column.autoFit", "Columns", "Size", "Fit column to contents",
                FontImage.MATERIAL_FIT_SCREEN, a -> autoFit()).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("data.namedRanges", "Data", "Names", "Name the selected cells",
                FontImage.MATERIAL_LABEL, a -> told("Name the selected cells", name(Ask.value("Name the selected cells", "A name such as Totals",
                null))))
                .arg("A name such as Totals", this::name).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("data.goalSeek", "Data", "What-if", "Goal seek",
                FontImage.MATERIAL_TRACK_CHANGES, a -> told("Goal seek", goalSeekDialog()))
                .arg("Formula cell, target value, cell to change: B3, 40, A1", this::goalSeek)
                .enabledWhen(cell, noCell).keywords("what if solve target"));
    }

    // asks for the three parts of a goal seek, the formula cell defaulting to the selected one
    private String goalSeekDialog() {
        int[] r = SheetData.selection(grid);
        String here = r.length < 4 ? null : Sheet.formatAddress(r[0], r[1], false);
        String set = Ask.value("Goal seek: set cell", "The cell with the formula, such as B3", here);
        if (set == null) {
            return null;
        }
        String to = Ask.value("Goal seek: to value", "The value the formula should reach", null);
        if (to == null) {
            return null;
        }
        String change = Ask.value("Goal seek: by changing cell", "The cell to change, such as A1", null);
        if (change == null) {
            return null;
        }
        return goalSeek(set + "," + to + "," + change);
    }

    /// Goal seek from "formula cell, target, cell to change"; null when the target was
    /// reached, otherwise why not.
    String goalSeek(String spec) {
        if (spec == null) {
            return null;
        }
        int a = spec.indexOf(',');
        int b = a < 0 ? -1 : spec.indexOf(',', a + 1);
        if (b < 0) {
            return "Type the formula cell, the target and the cell to change, such as B3, 40, A1.";
        }
        int[] set = Sheet.parseAddress(spec.substring(0, a).trim());
        int[] change = Sheet.parseAddress(spec.substring(b + 1).trim());
        double target;
        try {
            target = Double.parseDouble(spec.substring(a + 1, b).trim());
        } catch (NumberFormatException e) {
            return spec.substring(a + 1, b).trim() + " is not a number.";
        }
        if (set.length != 2 || change.length != 2) {
            return "Name both cells by address, such as B3 and A1.";
        }
        Sheet s = sheet();
        if (s.getCellFormula(set[0], set[1]) == null) {
            return "The cell to set must hold a formula.";
        }
        if (s.getCellFormula(change[0], change[1]) != null
                || s.getCellValue(change[0], change[1]) != null && !(s.getCellValue(change[0], change[1]) instanceof Double)) {
            return "The cell to change must hold a number, not a formula.";
        }
        s.getWorkbook().getHistory().beginGroup();
        Double found;
        try {
            found = GoalSeek.seek(s, set[0], set[1], target, change[0], change[1]);
        } finally {
            s.getWorkbook().getHistory().endGroup();
        }
        return found == null ? "No value of the cell to change makes the formula reach " + spec.substring(a + 1, b).trim()
                + "." : null;
    }

    // a view setting of the sheet shown, saved with it as spreadsheet files do
    private void view(boolean gridLines) {
        Sheet s = sheet();
        if (gridLines) {
            s.setGridLinesShown(!s.isGridLinesShown());
        } else {
            s.setFormulasShown(!s.isFormulasShown());
        }
        if (grid instanceof ChartGrid) {
            ((ChartGrid) grid).showView();
        } else {
            grid.repaint();
        }
    }

    private void clear(boolean format) {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return;
        }
        sheet().getWorkbook().getHistory().beginGroup();
        try {
            for (int row = r[0]; row <= r[2]; row++) {
                for (int c = r[1]; c <= r[3]; c++) {
                    if (format) {
                        if (!CellStyle.DEFAULT.equals(sheet().getCellStyle(row, c))) {
                            sheet().setCellStyle(row, c, CellStyle.DEFAULT);
                        }
                        if (!GENERAL.equals(sheet().getCellFormat(row, c))) {
                            sheet().setCellFormat(row, c, GENERAL);
                        }
                    } else if (sheet().getCellValue(row, c) != null || sheet().getCellFormula(row, c) != null) {
                        sheet().setCellValue(row, c, null);
                    }
                }
            }
        } finally {
            sheet().getWorkbook().getHistory().endGroup();
        }
        grid.repaint();
    }

    // the first row (or column) of the range is copied over the rest of it
    private void fill(boolean down) {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return;
        }
        sheet().getWorkbook().getHistory().beginGroup();
        try {
            if (down) {
                for (int c = r[1]; c <= r[3]; c++) {
                    for (int row = r[0] + 1; row <= r[2]; row++) {
                        sheet().copyCell(r[0], c, row, c);
                    }
                }
            } else {
                for (int row = r[0]; row <= r[2]; row++) {
                    for (int c = r[1] + 1; c <= r[3]; c++) {
                        sheet().copyCell(row, r[1], row, c);
                    }
                }
            }
        } finally {
            sheet().getWorkbook().getHistory().endGroup();
        }
        grid.repaint();
    }

    private static void told(String title, String problem) {
        if (problem != null) {
            Ask.tell(title, problem);
        }
    }

    // null when it went, otherwise why not; the same for the other commands that take a value
    /// Names a new column at the end of the table the selection is in: the table's
    /// header row is the top of the selected column's filled run, and the name goes in
    /// that row's first empty cell to the right. What voice's "add a column called
    /// tax" runs.
    private String addNamed(String name) {
        int[] r = SheetData.selection(grid);
        if (name == null || name.trim().length() == 0 || r.length < 4) {
            return null;
        }
        int row = r[0];
        while (row > 0 && sheet().getCellValue(row - 1, r[1]) != null) {
            row--;
        }
        int col = r[1];
        while (sheet().getCellValue(row, col) != null) {
            col++;
        }
        sheet().setCellValue(row, col, name.trim());
        grid.repaint();
        return null;
    }

    /// Writes a table read from a photo with its top-left cell at the selection, in
    /// one undo step.
    private String putTable(List<List<String>> rows) {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return "Select a cell first";
        }
        if (rows.isEmpty()) {
            return "No table could be read from the photo.";
        }
        sheet().getWorkbook().getHistory().beginGroup();
        try {
            for (int i = 0; i < rows.size(); i++) {
                List<String> row = rows.get(i);
                for (int c = 0; c < row.size(); c++) {
                    if (row.get(c).length() > 0) {
                        sheet().setCellValue(r[0] + i, r[1] + c, row.get(c));
                    }
                }
            }
        } finally {
            sheet().getWorkbook().getHistory().endGroup();
        }
        grid.repaint();
        return null;
    }

    /// Appends a receipt as a row of a table the user picks among the workbook's.
    private void receipt(com.codename1.ui.Component anchor, final Receipt receipt) {
        final List<SheetTable> tables = SheetTable.load(sheet().getWorkbook());
        if (tables.isEmpty()) {
            Ask.tell("Receipt", "Add a table with Date, Merchant and Total columns first.");
            return;
        }
        String[] names = new String[tables.size()];
        Runnable[] acts = new Runnable[tables.size()];
        for (int i = 0; i < names.length; i++) {
            final SheetTable t = tables.get(i);
            names[i] = t.getName();
            acts[i] = () -> {
                List<String> cols = new ArrayList<String>();
                for (SheetTable.Column c : t.getColumns()) {
                    cols.add(c.getName());
                }
                Map<String, Object> row = receipt.toRow(cols);
                if (row.isEmpty()) {
                    Ask.tell("Receipt", "Nothing on the receipt matched the columns of " + t.getName() + ".");
                    return;
                }
                t.append(row);
                grid.repaint();
            };
        }
        if (names.length == 1) {
            acts[0].run();
        } else {
            Ask.choose(anchor, "Add the receipt to", names, -1, acts);
        }
    }

    private String goTo(String address) {
        if (address == null) {
            return null;
        }
        int[] rc = Sheet.parseAddress(address);
        int row = rc.length == 2 ? SheetData.viewRow(grid, rc[0]) : -1;
        int col = rc.length == 2 ? SheetData.visibleColumn(grid, rc[1]) : -1;
        if (row < 0 || col < 0) {
            return address + " is not a cell this sheet shows. Type a cell such as B7.";
        }
        grid.setSelectedCell(row, col);
        return null;
    }

    private void decimals(int delta) {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return;
        }
        ToolStrips.format(grid, decimals(sheet().getCellFormat(r[0], r[1]), delta));
    }

    /// A number format with one decimal more or fewer: `0.00` becomes `0.000` or `0.0`, and a
    /// format with no number in it starts from `0`. Text after the digits (a percent sign, a
    /// currency name) is kept.
    static String decimals(String format, int delta) {
        String f = format == null || GENERAL.equals(format) || format.length() == 0 ? "0" : format;
        int semi = f.indexOf(';');
        String head = semi < 0 ? f : f.substring(0, semi);
        int dot = head.indexOf('.');
        int end;
        if (dot >= 0) {
            end = dot + 1;
            while (end < head.length() && head.charAt(end) == '0') {
                end++;
            }
        } else {
            end = -1;
            for (int i = head.length() - 1; i >= 0; i--) {
                char c = head.charAt(i);
                if (c == '0' || c == '#') {
                    end = i + 1;
                    break;
                }
            }
            if (end < 0) {
                return delta > 0 ? "0.0" : "0";
            }
        }
        String out;
        if (delta > 0) {
            out = dot >= 0 ? head.substring(0, end) + "0" + head.substring(end)
                    : head.substring(0, end) + ".0" + head.substring(end);
        } else if (dot < 0) {
            return format == null ? "0" : format;
        } else if (end - dot <= 2) {
            out = head.substring(0, dot) + head.substring(end);
        } else {
            out = head.substring(0, end - 1) + head.substring(end);
        }
        return out;
    }

    private String widthText() {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return null;
        }
        double w = sheet().getColumnWidth(r[1]);
        return w <= 0 ? null : String.valueOf((int) Math.round(w));
    }

    // the selected cell's comment or link, to edit
    private String here(boolean comment) {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return null;
        }
        return comment ? sheet().getCellComment(r[0], r[1]) : sheet().getCellLink(r[0], r[1]);
    }

    private String comment(String text) {
        int[] r = SheetData.selection(grid);
        if (text == null || r.length < 4) {
            return null;
        }
        sheet().setCellComment(r[0], r[1], text.trim());
        return null;
    }

    // a web address gets its scheme; a place must name a sheet the workbook has
    private String link(String text) {
        int[] r = SheetData.selection(grid);
        if (text == null || r.length < 4) {
            return null;
        }
        String t = text.trim();
        if (t.startsWith("#")) {
            int bang = t.indexOf('!');
            String name = bang < 0 ? t.substring(1) : t.substring(1, bang);
            if (name.startsWith("'") && name.endsWith("'") && name.length() > 1) {
                name = name.substring(1, name.length() - 1);
            }
            if (sheet().getWorkbook().getSheet(name) == null) {
                return "No sheet is called " + name;
            }
        } else if (t.length() > 0 && t.indexOf(':') < 0) {
            t = "https://" + t;
        }
        sheet().setCellLink(r[0], r[1], t);
        return null;
    }

    // steps a spreadsheet's zoom offers, kept on whole percents
    private void zoom(float by) {
        grid.setZoom(Math.round(grid.getZoom() * by * 20) / 20f);
    }

    private String heightText() {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return null;
        }
        double h = sheet().getRowHeight(r[0]);
        return h <= 0 ? null : String.valueOf(Math.round(h * 10) / 10.0);
    }

    // the selected rows' height in points; 0 puts back the default
    private String height(String text) {
        int[] r = SheetData.selection(grid);
        if (text == null || r.length < 4) {
            return null;
        }
        float h = Ask.number(text, -1);
        if (h < 0 || h > 409) {
            return "Type a height from 0 to 409 points; 0 is the default.";
        }
        sheet().getWorkbook().getHistory().beginGroup();
        try {
            for (int row = r[0]; row <= r[2]; row++) {
                sheet().setRowHeight(row, h);
            }
        } finally {
            sheet().getWorkbook().getHistory().endGroup();
        }
        return null;
    }

    private String width(String text) {
        int[] r = SheetData.selection(grid);
        if (text == null || r.length < 4) {
            return null;
        }
        float w = Ask.number(text, -1);
        if (w <= 0 || w > 255) {
            return "Type a width from 1 to 255 characters.";
        }
        setWidths(r, w);
        return null;
    }

    private void setWidths(int[] r, double w) {
        sheet().getWorkbook().getHistory().beginGroup();
        try {
            for (int c = r[1]; c <= r[3]; c++) {
                sheet().setColumnWidth(c, w);
            }
        } finally {
            sheet().getWorkbook().getHistory().endGroup();
        }
    }

    // as wide as the longest text in each selected column, as shown, and a margin
    private void autoFit() {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return;
        }
        int rows = sheet().getUsedRowCount();
        sheet().getWorkbook().getHistory().beginGroup();
        try {
            for (int c = r[1]; c <= r[3]; c++) {
                int longest = 0;
                for (int row = 0; row < rows; row++) {
                    String t = sheet().getCellText(row, c);
                    if (t != null) {
                        longest = Math.max(longest, t.length());
                    }
                }
                double w = Math.max(4, Math.min(100, longest + 2));
                if (sheet().getColumnWidth(c) != w) { //NOPMD - widths are whole characters
                    sheet().setColumnWidth(c, w);
                }
            }
        } finally {
            sheet().getWorkbook().getHistory().endGroup();
        }
    }

    private String name(String name) {
        int[] r = SheetData.selection(grid);
        if (name == null || r.length < 4) {
            return null;
        }
        if (!validName(name)) {
            return "A name starts with a letter and has only letters, digits and underscores, and cannot"
                    + " look like a cell such as B7.";
        }
        String ref = Sheet.formatAddress(r[0], r[1], true);
        if (r[2] != r[0] || r[3] != r[1]) {
            ref += ":" + Sheet.formatAddress(r[2], r[3], true);
        }
        sheet().getWorkbook().setDefinedName(name, quoted(sheet().getName()) + "!" + ref);
        return null;
    }

    static boolean validName(String n) {
        if (n.length() == 0 || Sheet.parseAddress(n).length == 2) {
            return false;
        }
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            boolean letter = c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c == '_';
            if (!letter && (i == 0 || c < '0' || c > '9') && c != '.') {
                return false;
            }
        }
        return true;
    }

    private static String quoted(String sheetName) {
        for (int i = 0; i < sheetName.length(); i++) {
            char c = sheetName.charAt(i);
            if (!(c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_')) {
                StringBuilder b = new StringBuilder("'");
                for (int k = 0; k < sheetName.length(); k++) {
                    char q = sheetName.charAt(k);
                    b.append(q);
                    if (q == '\'') {
                        b.append('\'');
                    }
                }
                return b.append('\'').toString();
            }
        }
        return sheetName;
    }
}
