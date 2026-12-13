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

import com.codename1.presentation.ChartSpec;
import com.codename1.spreadsheet.CellStyle;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetChart;
import com.codename1.spreadsheet.SheetChartListener;
import com.codename1.spreadsheet.SheetLayoutListener;
import com.codename1.spreadsheet.Workbook;
import com.codename1.ui.FontImage;
import com.codename1.ui.TextField;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.ui.InspectorPane;

import java.util.ArrayList;
import java.util.List;

/// The sheet's inspector, docked at the right of the grid as Numbers docks its Format,
/// Organize and Sheet sidebars. Format shows the selected cells' number format, fill, borders
/// and text, or the selected chart; Organize sorts and filters; Sheet names the sheet and sets
/// how it shows. Every control runs one of the sheet's own commands, as the menus, the command
/// search and MCP run them, so each change is one step of the workbook's undo; every control
/// reads the workbook back after any change, undo included.
final class SheetInspector extends InspectorPane {
    static final String FORMAT = "Format";
    static final String ORGANIZE = "Organize";
    static final String SHEET = "Sheet";

    static final String CELL = "Cell";
    static final String CHART = "Chart";
    static final String SORT = "Sort & Filter";

    private static final String[] PANES = {FORMAT, ORGANIZE, SHEET};
    private static final char[] PANE_ICONS = {FontImage.MATERIAL_BRUSH, FontImage.MATERIAL_FILTER_LIST,
        FontImage.MATERIAL_TABLE_CHART};
    private static final String[] PANE_IDS = {"view.format", "view.organize", "view.sheet"};

    // SheetFormat's fonts and sizes, the first the workbook's own
    private static final String[] FONTS = {"Default", "Arial", "Calibri", "Cambria", "Courier New", "Georgia",
        "Helvetica", "Roboto", "Times New Roman", "Verdana"};
    private static final int[] ALIGNS = {CellStyle.ALIGN_LEFT, CellStyle.ALIGN_CENTER, CellStyle.ALIGN_RIGHT};
    private static final String[] ALIGN_IDS = {"cell.alignLeft", "cell.alignCenter", "cell.alignRight"};
    private static final int[] VALIGNS = {CellStyle.VALIGN_TOP, CellStyle.VALIGN_MIDDLE, CellStyle.VALIGN_BOTTOM};
    private static final String[] VALIGN_IDS = {"cell.alignTop", "cell.alignMiddle", "cell.alignBottom"};

    private final DataGrid grid;
    private final Workbook workbook;
    private final List<Sheet> watched = new ArrayList<Sheet>();

    private SheetInspector(DataGrid grid, Workbook workbook) {
        super("sheet", PANES, PANE_ICONS, PANE_IDS);
        this.grid = grid;
        this.workbook = workbook;
        setPalette(DeckCommands.colorNames(), DocHome.COLORS);
        grid.addSelectionListener((was, now) -> refresh());
        workbook.addChartListener(new SheetChartListener() {
            @Override
            public void chartsChanged(Sheet sheet) {
                refresh();
            }
        });
        workbook.addLayoutListener(new SheetLayoutListener() {
            @Override
            public void columnWidthChanged(Sheet sheet, int column) {
                // widths are not in the inspector
            }

            @Override
            public void mergesChanged(Sheet sheet) {
                refresh();
            }

            @Override
            public void sheetsChanged(Workbook w) {
                watch();
                refresh();
            }

            @Override
            public void visibilityChanged(Sheet sheet) {
                refresh();
            }
        });
        watch();
    }

    // every cell edit, style change and undo of a sheet fires its data listener
    private void watch() {
        for (int i = 0; i < workbook.getSheetCount(); i++) {
            Sheet s = workbook.getSheet(i);
            if (!watched.contains(s)) {
                watched.add(s);
                s.addDataChangeListener((type, index) -> refresh());
            }
        }
    }

    /// Makes the inspector of a sheet and adds its commands: the three panes, which the tool bar
    /// and the View menu toggle.
    ///
    /// #### Parameters
    ///
    /// - `set`: the sheet's commands
    /// - `grid`: the grid showing the sheet
    /// - `workbook`: the workbook
    ///
    /// #### Returns
    ///
    /// the inspector, not yet docked
    static SheetInspector register(CommandSet set, DataGrid grid, Workbook workbook) {
        SheetInspector in = new SheetInspector(grid, workbook);
        in.register(set);
        return in;
    }

    // ---------------------------------------------------------------- what is selected

    private Sheet sheet() {
        return SheetData.sheetOf(grid);
    }

    private int row() {
        return SheetData.selectedRow(grid);
    }

    private int column() {
        return grid.getSelectedColumn();
    }

    private boolean hasCell() {
        return row() >= 0 && column() >= 0;
    }

    private CellStyle style() {
        return hasCell() ? sheet().getCellStyle(row(), column()) : CellStyle.DEFAULT;
    }

    private SheetChart chart() {
        if (!(grid instanceof ChartGrid)) {
            return null;
        }
        int i = ((ChartGrid) grid).getSelectedChart();
        List<SheetChart> all = sheet().getCharts();
        return i < 0 || i >= all.size() ? null : all.get(i);
    }

    private boolean on(String id) {
        CommandSet set = getCommands();
        OfficeCommand c = set == null ? null : set.get(id);
        return c != null && c.isOn();
    }

    private static String hex(int rgb) {
        StringBuilder b = new StringBuilder("#");
        String h = Integer.toHexString(rgb & 0xffffff);
        for (int i = h.length(); i < 6; i++) {
            b.append('0');
        }
        return b.append(h).toString();
    }

    @Override
    protected List<String> tabsFor(String p) {
        List<String> out = new ArrayList<String>();
        if (FORMAT.equals(p)) {
            if (chart() != null) {
                out.add(CHART);
            }
            out.add(CELL);
        } else if (ORGANIZE.equals(p)) {
            out.add(SORT);
        } else {
            out.add(SHEET);
        }
        return out;
    }

    @Override
    protected String contentKey() {
        return sheet().getName() + '|' + (chart() != null);
    }

    @Override
    protected void buildTab(String t) {
        if (CHART.equals(t)) {
            buildChart();
        } else if (CELL.equals(t)) {
            buildCell();
        } else if (SORT.equals(t)) {
            buildOrganize();
        } else {
            buildSheet();
        }
    }

    // ---------------------------------------------------------------- Format

    /// The decimal places a number format code shows: the digits after its first point.
    static int decimals(String code) {
        if (code == null) {
            return 0;
        }
        int dot = code.indexOf('.');
        if (dot < 0) {
            return 0;
        }
        int n = 0;
        for (int i = dot + 1; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c != '0' && c != '#') {
                break;
            }
            n++;
        }
        return n;
    }

    private void buildCell() {
        final String[][] formats = ToolStrips.numberFormats();
        String[] labels = new String[formats.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = formats[i][0];
        }
        section("Data Format");
        choice("cell.numberFormat", "Format", labels, () -> {
            if (!hasCell()) {
                return -1;
            }
            String code = sheet().getCellFormat(row(), column());
            for (int i = 0; i < formats.length; i++) {
                String f = formats[i][1];
                if (f == null ? code == null || code.length() == 0 || "General".equalsIgnoreCase(code) : f.equals(code)) {
                    return i;
                }
            }
            return -1;
        }, i -> run("cell.format." + i, null));
        tools("Decimals",
                action("cell.decimalLess", "Fewer decimals", FontImage.MATERIAL_REMOVE,
                        () -> run("cell.decimalLess", null)),
                stepValue("cell.decimals", () -> hasCell() ? Float.valueOf(decimals(sheet().getCellFormat(row(), column())))
                        : null),
                action("cell.decimalMore", "More decimals", FontImage.MATERIAL_ADD,
                        () -> run("cell.decimalMore", null)));

        section("Fill");
        color("cell.fillColor", "Fill", () -> {
            int c = style().getFillColor();
            return (float) (c < 0 ? -1 : c);
        }, v -> run("cell.fill", v < 0 ? SheetFormat.FILL_NAMES[0] : hex((int) v)));
        tools("Borders",
                action("cell.borders:all", "All borders", FontImage.MATERIAL_BORDER_ALL,
                        () -> run("cell.borders", "all")),
                action("cell.borders:outside", "Outside borders", FontImage.MATERIAL_BORDER_OUTER,
                        () -> run("cell.borders", "outside")),
                action("cell.borders:bottom", "Bottom border", FontImage.MATERIAL_BORDER_BOTTOM,
                        () -> run("cell.borders", "bottom")),
                action("cell.borders:none", "No borders", FontImage.MATERIAL_BORDER_CLEAR,
                        () -> run("cell.borders", "none")));

        section("Text");
        font("cell.fontFamily", FONTS, () -> {
            String f = style().getFontName();
            return f == null || f.length() == 0 ? FONTS[0] : f;
        }, f -> run("cell.font", f));
        number("cell.fontSize", "Size (pt)", () -> {
            int s = style().getFontSize();
            return Float.valueOf(s > 0 ? s : 11);
        }, v -> run("cell.size", Integer.toString(Math.max(1, Math.round(v)))));
        tools("Style",
                toggle("cell.bold:i", "Bold", FontImage.MATERIAL_FORMAT_BOLD, () -> on("cell.bold"),
                        () -> run("cell.bold", null)),
                toggle("cell.italic:i", "Italic", FontImage.MATERIAL_FORMAT_ITALIC, () -> on("cell.italic"),
                        () -> run("cell.italic", null)),
                toggle("cell.underline:i", "Underline", FontImage.MATERIAL_FORMAT_UNDERLINED,
                        () -> on("cell.underline"), () -> run("cell.underline", null)),
                toggle("cell.strike:i", "Strikethrough", FontImage.MATERIAL_STRIKETHROUGH_S,
                        () -> on("cell.strike"), () -> run("cell.strike", null)));
        color("cell.textColor", "Color", () -> {
            int c = style().getTextColor();
            return (float) (c < 0 ? -1 : c);
        }, v -> run("cell.color", v < 0 ? SheetFormat.TEXT_NAMES[0] : hex((int) v)));
        alignment("cell.align", "Align",
                new char[] {FontImage.MATERIAL_FORMAT_ALIGN_LEFT, FontImage.MATERIAL_FORMAT_ALIGN_CENTER,
                    FontImage.MATERIAL_FORMAT_ALIGN_RIGHT},
                new String[] {"Align left", "Center", "Align right"},
                () -> indexOf(ALIGNS, style().getAlignment()), i -> run(ALIGN_IDS[i], null));
        alignment("cell.valign", "Vertical",
                new char[] {FontImage.MATERIAL_VERTICAL_ALIGN_TOP, FontImage.MATERIAL_VERTICAL_ALIGN_CENTER,
                    FontImage.MATERIAL_VERTICAL_ALIGN_BOTTOM},
                new String[] {"Align top", "Align middle", "Align bottom"},
                () -> indexOf(VALIGNS, style().getVerticalAlignment()), i -> run(VALIGN_IDS[i], null));
        check("cell.wrapText", "Wrap text in cell", () -> on("cell.wrap"), () -> run("cell.wrap", null));

        section("Conditional Highlighting");
        rows().add(wide("cell.addRule", "Add a Rule...", () -> run("cell.conditional", null)));
        rows().add(wide("cell.clearRules", "Clear Rules", () -> run("cell.conditional", "clear")));
    }

    private static int indexOf(int[] values, int v) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] == v) {
                return i;
            }
        }
        return -1;
    }

    private void buildChart() {
        chartSection(SheetCharts.TYPES, () -> {
            SheetChart c = chart();
            return c == null ? null : new ChartSpec(SheetCharts.TYPES[Math.max(0, Math.min(SheetCharts.TYPES.length - 1,
                    c.getType()))]).setGrouping(c.getGrouping()).setTrendline(c.getTrendline(), c.getTrendPeriod())
                    .setDataLabels(c.isDataLabels()).setLegend(c.isLegend()).setTitle(c.getTitle())
                    .setSecondaryAxis(c.isSecondaryAxis());
        });
        rows().add(wide("chart.editData", "Edit Chart...", () -> run("chart.edit", null)));
    }

    // ---------------------------------------------------------------- Organize

    private void buildOrganize() {
        section("Sort");
        rows().add(wide("organize.sortAsc", "Sort Sheet A to Z", () -> run("data.sortAsc", null)));
        rows().add(wide("organize.sortDesc", "Sort Sheet Z to A", () -> run("data.sortDesc", null)));
        rows().add(wide("organize.sortRange", "Sort Selected Rows", () -> run("data.sortRange", null)));
        section("Filter");
        rows().add(wide("organize.filter", "Show Only Rows Like This Cell", () -> run("data.filter", null)));
        rows().add(wide("organize.clearFilter", "Show All Rows", () -> run("data.clearFilter", null)));
        section("Clean Up");
        rows().add(wide("organize.duplicates", "Remove Duplicate Rows",
                () -> run("data.removeDuplicates", null)));
        rows().add(wide("organize.split", "Split Text to Columns", () -> run("data.splitText", null)));
    }

    // ---------------------------------------------------------------- Sheet

    private void buildSheet() {
        section("Sheet");
        final TextField name = new TextField("", "Name", 12, TextField.ANY);
        name.setName("sheet.name");
        name.setUIID("InspectorField");
        final Runnable commit = () -> {
            String n = name.getText() == null ? "" : name.getText().trim();
            if (isSyncing() || n.length() == 0 || n.equals(sheet().getName())) {
                return;
            }
            run("sheet.rename", n);
        };
        name.setDoneListener(e -> commit.run());
        name.addFocusListener(new CommitOnLeave(commit));
        addSync(() -> {
            if (!name.isEditing()) {
                name.setText(sheet().getName());
            }
        });
        row("Name", name);
        color("sheet.tabColor", "Tab Color", () -> {
            int c = sheet().getTabColor();
            return (float) (c < 0 ? -1 : c);
        }, v -> run("sheet.color", v < 0 ? DeckCommands.colorNames()[0] : hex((int) v)));
        check("sheet.protected", "Protect sheet", () -> sheet().isProtected(), () -> run("sheet.protect", null));

        section("Show");
        check("sheet.gridlines", "Gridlines", () -> sheet().isGridLinesShown(), () -> run("view.gridlines", null));
        check("sheet.formulas", "Formulas", () -> sheet().isFormulasShown(), () -> run("view.formulas", null));

        section("Freeze");
        check("sheet.freezeRows", "Freeze rows above the cell", () -> sheet().getFrozenRows() > 0,
                () -> run("view.freezeRows", null));
        check("sheet.freezeColumns", "Freeze columns left of the cell", () -> sheet().getFrozenColumns() > 0,
                () -> run("view.freezeColumns", null));
        rows().add(wide("sheet.unfreeze", "Unfreeze Panes", () -> run("view.unfreeze", null)));
    }
}
