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
import com.codename1.spreadsheet.Sheet;
import com.codename1.ui.Component;
import com.codename1.ui.FontImage;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// A spreadsheet's cell formatting: bold, italic, underline, strikethrough, colours,
/// alignment and wrapping, applied to the selected cells as one step to undo.
public final class SheetFormat {
    private static final String TAB = "Format";
    private static final String NO_CELL = "Select a cell first";
    /// The text colours a sheet offers; the first is the theme's own.
    static final String[] TEXT_NAMES = DocHome.COLOR_NAMES;
    /// The fill colours a sheet offers; the first is none.
    static final String[] FILL_NAMES = DocHome.HIGHLIGHT_NAMES;

    /// One change to a cell's style.
    interface Change {
        CellStyle apply(CellStyle s);
    }

    /// Reads one property of a style.
    interface Has {
        boolean in(CellStyle s);
    }

    private final DataGrid grid;
    private final Sheet sheet;

    private SheetFormat(DataGrid grid, Sheet sheet) {
        this.grid = grid;
        this.sheet = sheet;
    }

    /// Adds the cell formatting commands to `set`.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    ///
    /// - `grid`: the grid showing the sheet
    ///
    /// - `sheet`: the sheet
    public static void register(CommandSet set, DataGrid grid, Sheet sheet) {
        new SheetFormat(grid, sheet).add(set);
    }

    private void add(CommandSet set) {
        OfficeCommand.Check cell = () -> grid.getSelectedRow() >= 0 && grid.getSelectedColumn() >= 0;
        toggle(set, cell, "cell.bold", "Font", "Bold", FontImage.MATERIAL_FORMAT_BOLD,
                CellStyle::isBold, (s, on) -> s.withBold(on));
        toggle(set, cell, "cell.italic", "Font", "Italic", FontImage.MATERIAL_FORMAT_ITALIC,
                CellStyle::isItalic, (s, on) -> s.withItalic(on));
        toggle(set, cell, "cell.underline", "Font", "Underline", FontImage.MATERIAL_FORMAT_UNDERLINED,
                CellStyle::isUnderline, (s, on) -> s.withUnderline(on));
        toggle(set, cell, "cell.strike", "Font", "Strikethrough", FontImage.MATERIAL_STRIKETHROUGH_S,
                CellStyle::isStrikethrough, (s, on) -> s.withStrikethrough(on));
        toggle(set, cell, "cell.wrap", "Alignment", "Wrap text", FontImage.MATERIAL_WRAP_TEXT,
                CellStyle::isWrap, (s, on) -> s.withWrap(on));
        set.add(new OfficeCommand("cell.color", TAB, "Font", "Text color", FontImage.MATERIAL_FORMAT_COLOR_TEXT,
                a -> palette(a, "Text color", TEXT_NAMES, false))
                .arg("a colour name or #rrggbb", v -> colorArg(v, false))
                .keywords("font colour").enabledWhen(cell, NO_CELL));
        set.add(new OfficeCommand("cell.fill", TAB, "Font", "Fill color", FontImage.MATERIAL_FORMAT_COLOR_FILL,
                a -> palette(a, "Fill color", FILL_NAMES, true))
                .arg("a colour name or #rrggbb", v -> colorArg(v, true))
                .keywords("background shading").enabledWhen(cell, NO_CELL));
        align(set, cell, "cell.alignLeft", "Align left", FontImage.MATERIAL_FORMAT_ALIGN_LEFT,
                CellStyle.ALIGN_LEFT, false);
        align(set, cell, "cell.alignCenter", "Center", FontImage.MATERIAL_FORMAT_ALIGN_CENTER,
                CellStyle.ALIGN_CENTER, false);
        align(set, cell, "cell.alignRight", "Align right", FontImage.MATERIAL_FORMAT_ALIGN_RIGHT,
                CellStyle.ALIGN_RIGHT, false);
        align(set, cell, "cell.alignTop", "Align top", FontImage.MATERIAL_VERTICAL_ALIGN_TOP,
                CellStyle.VALIGN_TOP, true);
        align(set, cell, "cell.alignMiddle", "Align middle", FontImage.MATERIAL_VERTICAL_ALIGN_CENTER,
                CellStyle.VALIGN_MIDDLE, true);
        align(set, cell, "cell.alignBottom", "Align bottom", FontImage.MATERIAL_VERTICAL_ALIGN_BOTTOM,
                CellStyle.VALIGN_BOTTOM, true);
    }

    /// A property set with a boolean.
    interface Toggle {
        CellStyle with(CellStyle s, boolean on);
    }

    private void toggle(CommandSet set, OfficeCommand.Check cell, String id, String group, String label,
            char icon, final Has has, final Toggle with) {
        set.add(new OfficeCommand(id, TAB, group, label, icon, a -> {
            // like a word processor: on for all of them unless all of them already have it
            final boolean on = !all(has);
            change(s -> with.with(s, on));
        }).on(() -> cell.test() && has.in(lead())).enabledWhen(cell, NO_CELL));
    }

    private void align(CommandSet set, OfficeCommand.Check cell, String id, String label, char icon,
            final int value, final boolean vertical) {
        set.add(new OfficeCommand(id, TAB, "Alignment", label, icon,
                a -> change(s -> vertical ? s.withVerticalAlignment(value) : s.withAlignment(value)))
                .on(() -> cell.test() && (vertical ? lead().getVerticalAlignment() : lead().getAlignment()) == value)
                .enabledWhen(cell, NO_CELL));
    }

    private void palette(Component anchor, String title, String[] names, final boolean fill) {
        Runnable[] acts = new Runnable[names.length];
        for (int i = 0; i < names.length; i++) {
            final int c = colorAt(i, fill);
            acts[i] = () -> setColor(c, fill);
        }
        Ask.choose(anchor, title, names, -1, acts);
    }

    /// The colour of entry `i`: the first entry of each list clears the colour.
    private static int colorAt(int i, boolean fill) {
        if (i == 0) {
            return CellStyle.NO_COLOR;
        }
        return fill ? DocHome.HIGHLIGHTS[i] : DocHome.COLORS[i];
    }

    private String colorArg(String v, boolean fill) {
        String[] names = fill ? FILL_NAMES : TEXT_NAMES;
        for (int i = 0; i < names.length; i++) {
            if (names[i].equalsIgnoreCase(v.trim())) {
                setColor(colorAt(i, fill), fill);
                return null;
            }
        }
        int c = DocHome.parseColor(v);
        if (c < 0) {
            return "Not a colour: " + v;
        }
        setColor(c, fill);
        return null;
    }

    private void setColor(final int c, boolean fill) {
        if (fill) {
            change(s -> s.withFillColor(c));
        } else {
            change(s -> s.withTextColor(c));
        }
    }

    private CellStyle lead() {
        return sheet.getCellStyle(SheetData.selectedRow(grid), grid.getSelectedColumn());
    }

    /// The rows a change reaches: every selected row, or the lead's alone.
    private int[] rows() {
        int[] rows = grid.getSelectedRows();
        if (rows == null || rows.length == 0) {
            return new int[] {SheetData.selectedRow(grid)};
        }
        int[] out = new int[rows.length];
        for (int i = 0; i < rows.length; i++) {
            out[i] = SheetData.sheetRow(grid, rows[i]);
        }
        return out;
    }

    /// The columns a change reaches. The grid selects whole rows: with one row selected the
    /// change is the lead cell's, with several (a drag, or select all) the person picked rows,
    /// and every column in use is formatted, as a spreadsheet's select-all-then-bold does.
    private int[] columns() {
        int c = grid.getSelectedColumn();
        int n = sheet.getUsedColumnCount();
        if (rows().length < 2 || n < 2) {
            return new int[] {c};
        }
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = i;
        }
        return out;
    }

    private boolean all(Has has) {
        int[] cols = columns();
        for (int r : rows()) {
            for (int c : cols) {
                if (r >= 0 && c >= 0 && !has.in(sheet.getCellStyle(r, c))) {
                    return false;
                }
            }
        }
        return true;
    }

    /// Applies `change` to the selected cells (see `columns`), as one step to undo.
    void change(Change change) {
        if (grid.getSelectedColumn() < 0 || grid.getSelectedRow() < 0) {
            return;
        }
        int[] cols = columns();
        sheet.getWorkbook().getHistory().beginGroup();
        try {
            for (int r : rows()) {
                for (int c : cols) {
                    if (r >= 0 && c >= 0) {
                        sheet.setCellStyle(r, c, change.apply(sheet.getCellStyle(r, c)));
                    }
                }
            }
        } finally {
            sheet.getWorkbook().getHistory().endGroup();
        }
        grid.repaint();
    }
}
