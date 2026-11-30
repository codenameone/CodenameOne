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
import com.codename1.spreadsheet.ConditionalFormat;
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

    // the sheet the grid shows now: a sheet tab changes it under the commands
    private Sheet sheet() {
        return SheetData.sheetOf(grid);
    }

    private SheetFormat(DataGrid grid) {
        this.grid = grid;
    }

    /// Adds the cell formatting commands to `set`.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    ///
    /// - `grid`: the grid showing the sheet
    ///
    public static void register(CommandSet set, DataGrid grid) {
        new SheetFormat(grid).add(set);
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
        set.add(new OfficeCommand("cell.font", TAB, "Font", "Font", FontImage.MATERIAL_FONT_DOWNLOAD,
                a -> pick(a, "Font", FONTS, i -> setFont(i == 0 ? null : FONTS[i])))
                .arg("a font name such as Arial", this::fontArg)
                .keywords("typeface family").enabledWhen(cell, NO_CELL));
        set.add(new OfficeCommand("cell.size", TAB, "Font", "Font size", FontImage.MATERIAL_FORMAT_SIZE,
                a -> pick(a, "Font size", SIZE_NAMES, i -> change(st -> st.withFontSize(SIZES[i]))))
                .arg("a size in points such as 14", this::sizeArg)
                .keywords("text size points bigger smaller").enabledWhen(cell, NO_CELL));
        set.add(new OfficeCommand("cell.borders", TAB, "Font", "Borders", FontImage.MATERIAL_BORDER_ALL,
                a -> pick(a, "Borders", BORDER_NAMES, this::borders))
                .arg("all, outside, bottom or none", this::bordersArg)
                .keywords("lines box outline grid").enabledWhen(cell, NO_CELL));
        set.add(new OfficeCommand("cell.rotate", TAB, "Alignment", "Text direction", FontImage.MATERIAL_TEXT_ROTATION_ANGLEUP,
                a -> pick(a, "Text direction", ROTATION_NAMES, i -> rotate(ROTATIONS[i])))
                .arg("degrees from -90 to 90, or vertical", this::rotateArg)
                .keywords("rotate orientation angle turn vertical").enabledWhen(cell, NO_CELL));
        set.add(new OfficeCommand("cell.conditional", TAB, "Font", "Conditional formatting", FontImage.MATERIAL_RULE,
                a -> pick(a, "Conditional formatting", RULE_NAMES, this::conditionalPicked))
                .arg("greater N, less N, between A B, equal N, contains TEXT, top N, bottom N, scale or clear",
                        this::conditionalArg)
                .keywords("highlight rule color scale top bottom").enabledWhen(cell, NO_CELL));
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

    // the default first: a cell in the workbook's own font
    private static final String[] FONTS = {"Default", "Arial", "Calibri", "Cambria", "Courier New", "Georgia",
        "Helvetica", "Roboto", "Times New Roman", "Verdana"};
    private static final int[] SIZES = {0, 8, 9, 10, 11, 12, 14, 18, 24, 36};
    private static final String[] SIZE_NAMES = {"Default", "8", "9", "10", "11", "12", "14", "18", "24", "36"};
    private static final String[] BORDER_NAMES = {"All borders", "Outside borders", "No borders", "Bottom border"};

    private static final String[] ROTATION_NAMES = {"Level", "Angle up", "Angle down", "Rotate up", "Rotate down",
        "Vertical"};
    private static final int[] ROTATIONS = {0, 45, -45, 90, -90, CellStyle.ROTATION_STACKED};

    private void rotate(final int degrees) {
        change(st -> st.withRotation(degrees));
    }

    private String rotateArg(String v) {
        String t = v == null ? "" : v.trim();
        for (int i = 0; i < ROTATION_NAMES.length; i++) {
            if (ROTATION_NAMES[i].equalsIgnoreCase(t)) {
                rotate(ROTATIONS[i]);
                return null;
            }
        }
        int d;
        try {
            d = Integer.parseInt(t);
        } catch (NumberFormatException bad) {
            return "Not an angle: " + v;
        }
        if (d < -90 || d > 90) {
            return "An angle is between -90 and 90 degrees";
        }
        rotate(d);
        return null;
    }

    // the last entries ask for a value; the sweep and a person both reach a rule that adds
    private static final String[] RULE_NAMES = {"Clear rules", "Top 10", "Bottom 10", "Color scale",
        "Text contains...", "Less than...", "Greater than..."};
    // Excel's default highlight: light red fill with dark red text
    private static final CellStyle HIGHLIGHT = CellStyle.DEFAULT.withFillColor(0xffc7ce).withTextColor(0x9c0006);

    private void conditionalPicked(int index) {
        switch (index) {
            case 0:
                conditionalArg("clear");
                break;
            case 1:
                conditionalArg("top 10");
                break;
            case 2:
                conditionalArg("bottom 10");
                break;
            case 3:
                conditionalArg("scale");
                break;
            default:
                String kind = index == 4 ? "contains" : index == 5 ? "less" : "greater";
                String v = Ask.value(RULE_NAMES[index], index == 4 ? "text" : "a number", "");
                if (v != null && v.trim().length() > 0) {
                    String err = conditionalArg(kind + " " + v.trim());
                    if (err != null) {
                        Ask.tell("Conditional formatting", err);
                    }
                }
                break;
        }
    }

    // "greater 5", "between 1 5", "contains abc", "top 3", "scale", "clear": a rule over the selection
    private String conditionalArg(String v) {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return "Select the cells first";
        }
        String t = v == null ? "" : v.trim();
        int space = t.indexOf(' ');
        String kind = space < 0 ? t : t.substring(0, space);
        String rest = space < 0 ? "" : t.substring(space + 1).trim();
        Sheet sh = sheet();
        if ("clear".equalsIgnoreCase(kind)) {
            java.util.List<ConditionalFormat> keep = new java.util.ArrayList<ConditionalFormat>();
            for (ConditionalFormat f : sh.getConditionalFormats()) {
                if (f.getLastRow() < r[0] || f.getFirstRow() > r[2] || f.getLastColumn() < r[1] || f.getFirstColumn() > r[3]) {
                    keep.add(f);
                }
            }
            sh.setConditionalFormats(keep);
            grid.repaint();
            return null;
        }
        if ("contains".equalsIgnoreCase(kind)) {
            if (rest.length() == 0) {
                return "Contains what text?";
            }
            return add(ConditionalFormat.contains(r[0], r[1], r[2], r[3], rest, HIGHLIGHT));
        }
        if ("scale".equalsIgnoreCase(kind)) {
            return add(ConditionalFormat.colorScale(r[0], r[1], r[2], r[3], 0xf8696b, 0x63be7b));
        }
        String[] kinds = {"greater", "less", "between", "equal", "top", "bottom"};
        int[] types = {ConditionalFormat.GREATER, ConditionalFormat.LESS, ConditionalFormat.BETWEEN,
            ConditionalFormat.EQUAL, ConditionalFormat.TOP, ConditionalFormat.BOTTOM};
        for (int i = 0; i < kinds.length; i++) {
            if (!kinds[i].equalsIgnoreCase(kind)) {
                continue;
            }
            int gap = rest.indexOf(' ');
            try {
                double a = Double.parseDouble(gap < 0 ? rest : rest.substring(0, gap));
                double b = 0;
                if (types[i] == ConditionalFormat.BETWEEN) {
                    if (gap < 0) {
                        return "Between takes two numbers";
                    }
                    b = Double.parseDouble(rest.substring(gap + 1).trim());
                }
                if ((types[i] == ConditionalFormat.TOP || types[i] == ConditionalFormat.BOTTOM) && a < 1) {
                    return "A count is 1 or more";
                }
                return add(ConditionalFormat.compare(types[i], r[0], r[1], r[2], r[3], a, b, HIGHLIGHT));
            } catch (NumberFormatException bad) {
                return "Not a number: " + rest;
            }
        }
        return "A rule is greater, less, between, equal, contains, top, bottom, scale or clear";
    }

    private String add(ConditionalFormat f) {
        sheet().addConditionalFormat(f);
        grid.repaint();
        return null;
    }

    private interface Pick {
        void at(int index);
    }

    private void pick(Component anchor, String title, String[] names, final Pick pick) {
        Runnable[] acts = new Runnable[names.length];
        for (int i = 0; i < names.length; i++) {
            final int at = i;
            acts[i] = () -> pick.at(at);
        }
        Ask.choose(anchor, title, names, -1, acts);
    }

    private void setFont(final String name) {
        change(st -> st.withFontName(name));
    }

    private String fontArg(String v) {
        String name = v == null ? "" : v.trim();
        if (name.length() == 0 || "default".equalsIgnoreCase(name)) {
            setFont(null);
            return null;
        }
        if (name.indexOf(',') >= 0 || name.indexOf('"') >= 0) {
            return "Not a font name: " + name;
        }
        setFont(name);
        return null;
    }

    private String sizeArg(String v) {
        int points;
        try {
            points = (int) (Double.parseDouble(v.trim()) + 0.5);
        } catch (NumberFormatException bad) {
            return "Not a size: " + v;
        }
        if (points < 1 || points > CellStyle.MAX_FONT_SIZE) {
            return "A size is between 1 and " + CellStyle.MAX_FONT_SIZE + " points";
        }
        final int p = points;
        change(st -> st.withFontSize(p));
        return null;
    }

    private String bordersArg(String v) {
        String t = v == null ? "" : v.trim();
        String[] words = {"all", "outside", "none", "bottom"};
        for (int i = 0; i < words.length; i++) {
            if (words[i].equalsIgnoreCase(t) || BORDER_NAMES[i].equalsIgnoreCase(t)) {
                borders(i);
                return null;
            }
        }
        return "Borders are all, outside, none or bottom";
    }

    // 0 all, 1 outside, 2 none, 3 bottom, as listed; outside lines only the edges of the range
    private void borders(int kind) {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return;
        }
        Sheet sh = sheet();
        sh.getWorkbook().getHistory().beginGroup();
        try {
            for (int row = r[0]; row <= r[2]; row++) {
                for (int c = r[1]; c <= r[3]; c++) {
                    int sides;
                    if (kind == 0) {
                        sides = CellStyle.BORDER_ALL;
                    } else if (kind == 1) {
                        sides = (row == r[0] ? CellStyle.BORDER_TOP : 0) | (row == r[2] ? CellStyle.BORDER_BOTTOM : 0)
                                | (c == r[1] ? CellStyle.BORDER_LEFT : 0) | (c == r[3] ? CellStyle.BORDER_RIGHT : 0);
                    } else if (kind == 3) {
                        sides = row == r[2] ? sh.getCellStyle(row, c).getBorders() | CellStyle.BORDER_BOTTOM
                                : sh.getCellStyle(row, c).getBorders();
                    } else {
                        sides = 0;
                    }
                    sh.setCellStyle(row, c, sh.getCellStyle(row, c).withBorders(sides));
                }
            }
        } finally {
            sh.getWorkbook().getHistory().endGroup();
        }
        grid.repaint();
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
        return sheet().getCellStyle(SheetData.selectedRow(grid), grid.getSelectedColumn());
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

    /// The columns a change reaches: those of the selected range.
    private int[] columns() {
        int[] sel = SheetData.selection(grid);
        if (sel.length < 4) {
            return new int[] {grid.getSelectedColumn()};
        }
        int[] out = new int[sel[3] - sel[1] + 1];
        for (int i = 0; i < out.length; i++) {
            out[i] = sel[1] + i;
        }
        return out;
    }

    private boolean all(Has has) {
        int[] cols = columns();
        for (int r : rows()) {
            for (int c : cols) {
                if (r >= 0 && c >= 0 && !has.in(sheet().getCellStyle(r, c))) {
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
        sheet().getWorkbook().getHistory().beginGroup();
        try {
            for (int r : rows()) {
                for (int c : cols) {
                    if (r >= 0 && c >= 0) {
                        sheet().setCellStyle(r, c, change.apply(sheet().getCellStyle(r, c)));
                    }
                }
            }
        } finally {
            sheet().getWorkbook().getHistory().endGroup();
        }
        grid.repaint();
    }
}
