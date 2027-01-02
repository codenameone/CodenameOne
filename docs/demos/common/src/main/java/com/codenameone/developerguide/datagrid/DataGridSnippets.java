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
package com.codenameone.developerguide.datagrid;

import com.codename1.components.ToastBar;
import com.codename1.io.CSVParser;
import com.codename1.io.CSVWriter;
import com.codename1.io.Log;
import com.codename1.pdf.PdfDocument;
import com.codename1.pdf.PdfPageSize;
import com.codename1.spreadsheet.CellStyle;
import com.codename1.spreadsheet.ConditionalFormat;
import com.codename1.spreadsheet.DataValidation;
import com.codename1.spreadsheet.FormulaBar;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetChart;
import com.codename1.spreadsheet.SheetPdfExport;
import com.codename1.spreadsheet.Workbook;
import com.codename1.l10n.L10NManager;
import com.codename1.l10n.SimpleDateFormat;
import com.codename1.spreadsheet.WorkbookHistory;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.Slider;
import com.codename1.ui.Tabs;
import com.codename1.ui.TextField;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.table.AbstractTableModel;
import com.codename1.ui.table.DataGrid;
import com.codename1.ui.table.DefaultGridCellRenderer;
import com.codename1.ui.table.DefaultTableModel;
import com.codename1.ui.table.GridAggregate;
import com.codename1.ui.table.GridCell;
import com.codename1.ui.table.GridCellEditor;
import com.codename1.ui.table.GridCellRenderer;
import com.codename1.ui.table.GridCellStyler;
import com.codename1.ui.table.GridColumn;
import com.codename1.ui.table.GridFilter;
import com.codename1.ui.table.GridFormatter;
import com.codename1.ui.table.GridRow;
import com.codename1.ui.table.TreeTableModel;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;
import java.util.Vector;

/// The samples of the data grid chapter. Each builds what the figure of the
/// same name shows, so the pictures are drawn by the code the chapter prints.
public final class DataGridSnippets {
    private DataGridSnippets() {
    }

    /// Model columns of the orders sample.
    public static final int ORDER = 0;
    public static final int CUSTOMER = 1;
    public static final int REGION = 2;
    public static final int PLACED = 3;
    public static final int AMOUNT = 4;
    public static final int SHIPPED = 5;
    public static final int PAID = 6;

    private static final String[] CUSTOMERS = {
        "Acme Corp", "Birch & Co", "Cobalt Labs", "Delta Freight", "Evergreen",
        "Fjord Foods", "Granite Bank", "Harbor Tools", "Indigo Print", "Juniper Health",
        "Kestrel Air", "Lumen Studio"
    };
    private static final String[] REGIONS = {"North", "East", "South", "West"};

    /// Noon UTC on 2026-03-02, so the dates read the same in every zone.
    private static final long FIRST_DAY = 1772452800000L;

    /// A fixed set of orders: the same rows every run, so a figure is the
    /// same picture every run.
    public static DefaultTableModel orders() {
        Object[][] rows = new Object[36][];
        for (int i = 0; i < rows.length; i++) {
            int k = (i * 7 + 3) % 36;
            rows[i] = new Object[]{
                "SO-" + (1040 + i),
                CUSTOMERS[(i * 5) % CUSTOMERS.length],
                REGIONS[(i * 3 + i / 4) % REGIONS.length],
                new Date(FIRST_DAY + (long) ((i * 11) % 28) * 24L * 3600000L),
                Double.valueOf(120 + (k * 397) % 4800 + (k % 4) * 0.25),
                Integer.valueOf((k * 29) % 101),
                Boolean.valueOf(k % 3 != 0)
            };
        }
        return new DefaultTableModel(
                new String[]{"Order", "Customer", "Region", "Placed", "Amount", "Shipped", "Paid"},
                rows, true);
    }

    public static Form firstGrid() {
        // tag::grid-first[]
        DefaultTableModel model = new DefaultTableModel(
                new String[]{"Name", "Team", "Score", "Active"},
                new Object[][]{
                        {"Dana", "Red", Integer.valueOf(7), Boolean.TRUE},
                        {"Ann", "Blue", Integer.valueOf(3), Boolean.FALSE},
                        {"Carl", "Red", Integer.valueOf(3), Boolean.TRUE},
                        {"Bea", "Green", Integer.valueOf(9), Boolean.TRUE},
                        {"Eli", "Blue", Integer.valueOf(5), Boolean.FALSE},
                }, true);
        DataGrid grid = new DataGrid(model);
        Form form = new Form("Players", new BorderLayout());
        form.add(BorderLayout.CENTER, grid);
        form.show();
        // end::grid-first[]
        return form;
    }

    public static DataGrid columns() {
        // tag::grid-columns[]
        DataGrid grid = new DataGrid(orders());
        grid.getColumn(ORDER).setWidthMM(20);
        grid.getColumn(CUSTOMER).setFlex(1).setMinWidthMM(24);
        grid.getColumn(REGION).setChoices("North", "East", "South", "West");
        grid.getColumn(AMOUNT)
                .setKind(GridColumn.Kind.NUMBER)
                .setWidthMM(20);
        grid.getColumn(SHIPPED).setTitle("Shipped %");
        // The order number stays in place while the rest scroll sideways.
        grid.setFrozenColumns(1);
        // end::grid-columns[]
        formatted(grid);
        return grid;
    }

    // tag::grid-formatter[]
    /// Amounts with a currency sign and two decimals, read back without them.
    static final class Money implements GridFormatter {
        @Override
        public String format(Object value) {
            if (!(value instanceof Number)) {
                return "";
            }
            double d = ((Number) value).doubleValue();
            long cents = Math.round(Math.abs(d) * 100);
            String fraction = Long.toString(100 + cents % 100).substring(1);
            String whole = L10NManager.getInstance().format((int) (cents / 100));
            return (d < 0 ? "-$" : "$") + whole + "." + fraction;
        }

        @Override
        public Object parse(String text, Object previous) {
            StringBuilder digits = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c >= '0' && c <= '9' || c == '.' || c == '-') {
                    digits.append(c);
                }
            }
            try {
                return Double.valueOf(digits.toString());
            } catch (NumberFormatException notANumber) {
                return previous;
            }
        }
    }

    /// Dates as day, month and year, in a zone of the app's choosing.
    static final class Day implements GridFormatter {
        private final SimpleDateFormat format = new SimpleDateFormat("MMM d, yyyy");

        Day() {
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
        }

        @Override
        public String format(Object value) {
            return value instanceof Date ? format.format((Date) value) : "";
        }

        @Override
        public Object parse(String text, Object previous) {
            return previous;
        }
    }
    // end::grid-formatter[]

    static void formatted(DataGrid grid) {
        // tag::grid-formatter-use[]
        grid.getColumn(AMOUNT).setFormatter(new Money());
        grid.getColumn(PLACED).setFormatter(new Day()).setEditable(false);
        // end::grid-formatter-use[]
    }

    // tag::grid-renderer[]
    /// Paints a shipped percentage as a bar with the number beside it.
    static final class ProgressRenderer implements GridCellRenderer {
        @Override
        public void paint(Graphics g, GridCell cell, int x, int y, int width, int height) {
            Object v = cell.getValue();
            if (cell.isGroupRow() || !(v instanceof Number)) {
                return;
            }
            int percent = Math.max(0, Math.min(100, ((Number) v).intValue()));
            Style s = cell.getStyle();
            int left = x + s.getPaddingLeftNoRTL();
            int inner = width - s.getPaddingLeftNoRTL() - s.getPaddingRightNoRTL();
            String text = percent + "%";
            int textW = s.getFont().stringWidth("100%");
            int barW = Math.max(0, inner - textW - height / 4);
            int barH = Math.max(2, height / 5);
            int barY = y + (height - barH) / 2;
            int alpha = g.getAlpha();
            g.setColor(s.getFgColor());
            g.setAlpha(alpha / 5);
            g.fillRoundRect(left, barY, barW, barH, barH, barH);
            g.setAlpha(alpha);
            g.setColor(percent == 100 ? 0x2e7d32 : 0x1e88e5);
            g.fillRoundRect(left, barY, barW * percent / 100, barH, barH, barH);
            g.setColor(s.getFgColor());
            g.setFont(s.getFont());
            g.drawString(text, x + width - s.getPaddingRightNoRTL() - s.getFont().stringWidth(text),
                    y + (height - s.getFont().getHeight()) / 2);
        }

        @Override
        public int getPreferredWidth(GridCell cell) {
            return cell.getStyle().getFont().stringWidth("100%") * 3;
        }
    }
    // end::grid-renderer[]

    public static DataGrid renderers() {
        DataGrid grid = columns();
        // tag::grid-renderer-use[]
        grid.getColumn(SHIPPED).setRenderer(new ProgressRenderer());
        // A renderer that changes one thing: unpaid amounts in red.
        grid.getColumn(AMOUNT).setRenderer(new DefaultGridCellRenderer() {
            @Override
            protected int textColor(GridCell cell, int defaultColor) {
                if (cell.isGroupRow() || cell.isRowSelected()) {
                    return defaultColor;
                }
                int modelRow = cell.getGrid().getModelRow(cell.getRow());
                Object paid = cell.getGrid().getTableModel().getValueAt(modelRow, PAID);
                return Boolean.FALSE.equals(paid) ? 0xc62828 : defaultColor;
            }
        });
        // end::grid-renderer-use[]
        return grid;
    }

    // tag::grid-styler[]
    /// Fills the best month green and puts a loss in red.
    static final class Highlights implements GridCellStyler {
        private static double number(DataGrid grid, int row, GridColumn column) {
            Object v = grid.getValueAt(row, column);
            return v instanceof Number ? ((Number) v).doubleValue() : 0;
        }

        @Override
        public int getTextStyle(DataGrid grid, int row, GridColumn column) {
            return number(grid, row, column) >= 400 ? BOLD : 0;
        }

        @Override
        public int getTextColor(DataGrid grid, int row, GridColumn column) {
            return number(grid, row, column) < 0 ? 0xc62828 : -1;
        }

        @Override
        public int getFillColor(DataGrid grid, int row, GridColumn column) {
            return number(grid, row, column) >= 400 ? 0xc8e6c9 : -1;
        }

        @Override
        public int getAlignment(DataGrid grid, int row, GridColumn column) {
            return -1;
        }

        @Override
        public int getVerticalAlignment(DataGrid grid, int row, GridColumn column) {
            return -1;
        }
    }
    // end::grid-styler[]

    /// A small budget: a merged title, two frozen rows and a frozen column.
    public static DataGrid sheet() {
        String[] items = {"Seeds", "Tools", "Market stall", "Deliveries", "Workshops", "Repairs", "Honey", "Eggs"};
        Object[][] rows = new Object[items.length + 2][];
        rows[0] = new Object[]{"Orchard budget, spring to winter", "", "", "", ""};
        rows[1] = new Object[]{"Item", "Q1", "Q2", "Q3", "Q4"};
        for (int i = 0; i < items.length; i++) {
            rows[i + 2] = new Object[]{items[i], amount(i, 0), amount(i, 1), amount(i, 2), amount(i, 3)};
        }
        DefaultTableModel model = new DefaultTableModel(new String[]{"A", "B", "C", "D", "E"}, rows, true);
        // tag::grid-sheet[]
        DataGrid grid = new DataGrid(model);
        grid.setStriped(false);
        grid.setGridLines(true, true);
        grid.setRowNumbersVisible(true);
        grid.setSelectionMode(DataGrid.SelectionMode.CELL_RANGE);
        // The title and the headings stay on the screen, and so does the first column.
        grid.setFrozenRows(2);
        grid.setFrozenColumns(1);
        grid.setMergedCells(new int[][]{{0, 0, 0, 4}});
        grid.setRowHeightMM(0, 12);
        GridCellStyler highlights = new Highlights();
        for (int i = 1; i < grid.getColumnCount(); i++) {
            grid.getColumn(i).setStyler(highlights);
        }
        // end::grid-sheet[]
        return grid;
    }

    private static Integer amount(int row, int quarter) {
        return Integer.valueOf((row * 173 + quarter * 211) % 620 - 120);
    }

    static void zoom(DataGrid grid, Label status) {
        // tag::grid-zoom[]
        grid.setZoom(1.5f);
        grid.setZoomGestures(true);
        status.setText(Math.round(grid.getZoom() * 100) + "%");
        grid.addZoomListener(e -> status.setText(Math.round(grid.getZoom() * 100) + "%"));
        // end::grid-zoom[]
    }

    public static DataGrid sorted() {
        DataGrid grid = renderers();
        // tag::grid-sort[]
        // Newest first, then by customer for orders placed the same day.
        grid.sortBy(grid.getColumn(PLACED), false);
        grid.addSort(grid.getColumn(CUSTOMER), true);
        // end::grid-sort[]
        return grid;
    }

    public static DataGrid regionOrder() {
        DataGrid grid = renderers();
        // tag::grid-comparator[]
        // Regions in the order of the sales territories, not alphabetically.
        final List<String> territory = new ArrayList<String>();
        territory.add("North");
        territory.add("East");
        territory.add("South");
        territory.add("West");
        grid.getColumn(REGION).setComparator(new Comparator<Object>() {
            @Override
            public int compare(Object a, Object b) {
                return territory.indexOf(a) - territory.indexOf(b);
            }
        });
        grid.sortBy(grid.getColumn(REGION), true);
        // end::grid-comparator[]
        return grid;
    }

    public static Form search() {
        // tag::grid-search[]
        final DataGrid grid = renderers();
        final TextField search = new TextField("", "Search customers", 20, TextField.ANY);
        search.addDataChangedListener((type, index) -> {
            final String text = search.getText();
            if (text.length() == 0) {
                grid.setFilter(null);
                return;
            }
            grid.setFilter(new GridFilter() {
                @Override
                public boolean accept(GridRow row) {
                    Object customer = row.getValue(CUSTOMER);
                    return customer != null && customer.toString().toLowerCase()
                            .indexOf(text.toLowerCase()) >= 0;
                }
            });
        });
        Form form = new Form("Orders", new BorderLayout());
        form.add(BorderLayout.NORTH, search);
        form.add(BorderLayout.CENTER, grid);
        // end::grid-search[]
        return form;
    }

    // tag::grid-aggregate[]
    /// Counts the values that are false: in a Paid column, the unpaid orders.
    static final class CountFalse extends GridAggregate {
        @Override
        public Object fold(GridColumn column, Object soFar, Object value) {
            int n = soFar instanceof Integer ? ((Integer) soFar).intValue() : 0;
            return Integer.valueOf(Boolean.FALSE.equals(value) ? n + 1 : n);
        }

        @Override
        public Object finish(Object soFar) {
            int n = soFar instanceof Integer ? ((Integer) soFar).intValue() : 0;
            return n == 0 ? "all paid" : n + " unpaid";
        }
    }
    // end::grid-aggregate[]

    public static DataGrid grouped() {
        DataGrid grid = renderers();
        // tag::grid-group[]
        grid.getColumn(AMOUNT).setAggregate(GridAggregate.SUM);
        grid.getColumn(SHIPPED).setAggregate(GridAggregate.AVERAGE);
        grid.getColumn(ORDER).setAggregate(GridAggregate.COUNT);
        grid.getColumn(PAID).setAggregate(new CountFalse());
        grid.setGroupColumn(grid.getColumn(REGION));
        // The arrows and the indent go in the customer column, which has
        // room for them.
        grid.setTreeColumn(grid.getColumn(CUSTOMER));
        grid.sortBy(grid.getColumn(AMOUNT), false);
        // end::grid-group[]
        return grid;
    }

    public static DataGrid selection() {
        final DataGrid grid = renderers();
        // tag::grid-selection[]
        grid.setSelectionMode(DataGrid.SelectionMode.MULTIPLE_ROWS);
        grid.addSelectionListener((oldRow, newRow) -> {
            int[] rows = grid.getSelectedRows();
            System.out.println(rows.length + " selected");
        });
        // A double tap, or Enter, on a row that isn't edited.
        grid.addActionListener(e -> {
            int modelRow = grid.getModelRow(grid.getSelectedRow());
            System.out.println("open " + grid.getTableModel().getValueAt(modelRow, ORDER));
        });
        // end::grid-selection[]
        return grid;
    }

    // tag::grid-editor[]
    /// Edits a percentage with a slider rather than a text field.
    static final class PercentEditor implements GridCellEditor {
        @Override
        public Component createEditor(DataGrid grid, GridCell cell) {
            Slider s = new Slider();
            s.setEditable(true);
            s.setMinValue(0);
            s.setMaxValue(100);
            Object v = cell.getValue();
            s.setProgress(v instanceof Number ? ((Number) v).intValue() : 0);
            // The edit ends when the finger lifts.
            s.addActionListener(e -> grid.commitEdit());
            return s;
        }

        @Override
        public Object getEditorValue(Component editor, GridCell cell) {
            return Integer.valueOf(((Slider) editor).getProgress());
        }
    }
    // end::grid-editor[]

    public static DataGrid editing() {
        DataGrid grid = renderers();
        // tag::grid-editing[]
        grid.getColumn(ORDER).setEditable(false);
        grid.getColumn(SHIPPED).setEditor(new PercentEditor());
        // end::grid-editing[]
        return grid;
    }

    // tag::grid-million[]
    /// A million rows computed when they're painted: nothing is stored.
    static final class Ledger extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return 1000000;
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(int i) {
            return i == 0 ? "Entry" : i == 1 ? "Account" : "Balance";
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }

        @Override
        public Object getValueAt(int row, int column) {
            if (column == 0) {
                return Integer.valueOf(row + 1);
            }
            if (column == 1) {
                return "ACC-" + (1000 + row % 997);
            }
            return Double.valueOf((row * 7919L % 200000) / 100.0 - 1000);
        }

        @Override
        public void setValueAt(int row, int column, Object o) {
        }

        // The rows never change, so there is no one to tell.
        @Override
        public void addDataChangeListener(DataChangedListener d) {
        }

        @Override
        public void removeDataChangeListener(DataChangedListener d) {
        }
    }
    // end::grid-million[]

    public static DataGrid million() {
        // tag::grid-million-use[]
        DataGrid grid = new DataGrid(new Ledger());
        grid.getColumn(1).setFlex(1);
        grid.getColumn(2).setFormatter(new Money());
        // end::grid-million-use[]
        return grid;
    }

    public static DataGrid appearance() {
        DataGrid grid = renderers();
        // tag::grid-appearance[]
        grid.setStriped(false);
        grid.setGridLines(true, true);
        grid.setRowHeightMM(9);
        grid.setEmptyText("No orders match");
        // end::grid-appearance[]
        return grid;
    }

    public static DataGrid styled() {
        DataGrid grid = renderers();
        grid.setGridLines(true, false);
        return grid;
    }

    // tag::grid-tree[]
    /// A folder or a file: what the tree model below shows.
    public static final class Item {
        final String name;
        final long size;
        final String kind;
        final List<Item> children;

        Item(String name, long size, String kind) {
            this.name = name;
            this.size = size;
            this.kind = kind;
            this.children = null;
        }

        Item(String name, Item... children) {
            this.name = name;
            this.kind = "Folder";
            this.children = new ArrayList<Item>();
            long total = 0;
            for (Item c : children) {
                this.children.add(c);
                total += c.size;
            }
            this.size = total;
        }
    }

    /// The tree model: the grid asks it for a node's children only when the
    /// node first opens.
    public static final class Files implements TreeTableModel {
        private final List<Item> roots;

        public Files(List<Item> roots) {
            this.roots = roots;
        }

        @Override
        public Vector getChildren(Object parent) {
            List<Item> list = parent == null ? roots : ((Item) parent).children;
            Vector v = new Vector();
            if (list != null) {
                for (Item i : list) {
                    v.addElement(i);
                }
            }
            return v;
        }

        @Override
        public boolean isLeaf(Object node) {
            return ((Item) node).children == null;
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(int column) {
            return column == 0 ? "Name" : column == 1 ? "Kind" : "Size (KB)";
        }

        @Override
        public Object getValueAt(Object node, int column) {
            Item i = (Item) node;
            return column == 0 ? i.name : column == 1 ? i.kind : Long.valueOf(i.size);
        }

        @Override
        public boolean isCellEditable(Object node, int column) {
            return false;
        }

        @Override
        public void setValueAt(Object node, int column, Object value) {
        }
    }
    // end::grid-tree[]

    public static List<Item> project() {
        List<Item> roots = new ArrayList<Item>();
        roots.add(new Item("src",
                new Item("main",
                        new Item("App.java", 14, "Java"),
                        new Item("Orders.java", 22, "Java"),
                        new Item("Grid.java", 31, "Java")),
                new Item("test",
                        new Item("OrdersTest.java", 9, "Java"))));
        roots.add(new Item("css",
                new Item("theme.css", 6, "CSS")));
        roots.add(new Item("images",
                new Item("logo.png", 48, "Image"),
                new Item("splash.png", 212, "Image")));
        roots.add(new Item("README.md", 3, "Text"));
        roots.add(new Item("pom.xml", 5, "XML"));
        return roots;
    }

    public static DataGrid tree() {
        // tag::grid-tree-use[]
        DataGrid grid = new DataGrid(new Files(project()));
        grid.getColumn(0).setFlex(1);
        grid.getColumn(2).setWidthMM(18);
        // end::grid-tree-use[]
        return grid;
    }

    public static DataGrid openSheet(InputStream input) throws IOException {
        // tag::grid-sheet-open[]
        Workbook book = Workbook.read(input, Workbook.Format.XLSX);
        Sheet sheet = book.getSheet(0);
        sheet.setHeaderRow(true);

        DataGrid grid = new DataGrid(sheet);
        grid.setColumns(sheet.createColumns());
        // end::grid-sheet-open[]
        return grid;
    }

    public static Sheet formulas() {
        // tag::grid-sheet-formula[]
        Workbook book = new Workbook();
        Sheet sheet = book.addSheet("Orders");
        sheet.addRow("Item", "Units", "Price", "Total");
        sheet.addRow("Bolt", 40.0, 0.25);
        sheet.addRow("Bracket", 12.0, 3.5);
        sheet.setCellFormula("D2", "=B2*C2");
        sheet.setCellFormula("D3", "=B3*C3");
        sheet.setCellFormula("D4", "=SUM(D2:D3)");
        sheet.setCellFormat(3, 3, "#,##0.00");

        Object total = sheet.getCellValue("D4");      // 52.0
        sheet.setCellValue("B2", 100.0);
        total = sheet.getCellValue("D4");             // 67.0
        String shown = sheet.getCellText(3, 3);       // "67.00"
        // end::grid-sheet-formula[]
        Log.p(total + " " + shown);
        return sheet;
    }

    public static void saveGrid(DataGrid grid, OutputStream output) throws IOException {
        // tag::grid-sheet-save[]
        Workbook book = Workbook.fromGrid(grid);
        book.write(output, Workbook.Format.XLSX);
        // end::grid-sheet-save[]
    }

    public static void csv(InputStream input, OutputStream output) throws IOException {
        // tag::grid-csv[]
        CSVParser parser = new CSVParser();
        String[][] rows = parser.parse(input);

        CSVWriter writer = new CSVWriter(';');
        // Excel runs a cell that starts with = as a formula; this writes it as text.
        writer.setEscapeFormulas(true);
        writer.write(output, rows);
        // end::grid-csv[]
    }

    public static Tabs workbookTabs(Workbook book) {
        // tag::grid-sheet-workbook[]
        Tabs tabs = new Tabs();
        for (int i = 0; i < book.getSheetCount(); i++) {
            Sheet sheet = book.getSheet(i);
            sheet.setHeaderRow(true);
            DataGrid grid = new DataGrid(sheet);
            grid.setColumns(sheet.createColumns());
            tabs.addTab(sheet.getName(), grid);
        }
        // end::grid-sheet-workbook[]
        return tabs;
    }

    public static Container formulaBar(Sheet sheet) {
        // tag::grid-sheet-formula-bar[]
        sheet.setHeaderRow(true);
        DataGrid grid = new DataGrid(sheet);
        grid.setColumns(sheet.createColumns());
        Container sheetView = new Container(new BorderLayout());
        sheetView.add(BorderLayout.NORTH, new FormulaBar(sheet, grid));
        sheetView.add(BorderLayout.CENTER, grid);
        // end::grid-sheet-formula-bar[]
        return sheetView;
    }

    public static Workbook salesWorkbook() throws IOException {
        // tag::grid-sheet-resource[]
        InputStream input = Display.getInstance().getResourceAsStream(DataGridSnippets.class, "/regional-sales.xlsx");
        Workbook book = Workbook.read(input, Workbook.Format.XLSX);
        // end::grid-sheet-resource[]
        return book;
    }

    public static Workbook loanWorkbook() throws IOException {
        InputStream input = Display.getInstance().getResourceAsStream(DataGridSnippets.class, "/loan-schedule.ods");
        return Workbook.read(input, Workbook.Format.ODS);
    }

    public static void correctAnOrder(Workbook book) {
        // tag::grid-sheet-edit[]
        // Order 1045 was for 40 compressors, not 6. Units are column E of the Orders sheet.
        book.getSheet("Orders").setCellValue("E6", 40.0);
        // end::grid-sheet-edit[]
    }

    public static void raiseTheRate(Workbook book) {
        // tag::grid-sheet-name[]
        // The schedule reads the yearly rate through the defined name Rate, which is Terms!B2.
        book.getSheet("Terms").setCellValue("B2", 0.089);
        // end::grid-sheet-name[]
    }

    public static Workbook styledWorkbook() {
        // tag::grid-sheet-style[]
        Workbook book = new Workbook();
        Sheet sheet = book.addSheet("Budget");
        // A style of a column is what the cells put into it from here on start with.
        CellStyle amount = CellStyle.DEFAULT.withAlignment(CellStyle.ALIGN_RIGHT);
        sheet.setColumnStyle(1, amount);
        sheet.setColumnStyle(2, amount);

        sheet.addRow("Item", "Planned", "Spent");
        sheet.addRow("Venue", 4000.0, 4350.0);
        sheet.addRow("Catering", 2600.0, 2410.0);
        sheet.addRow("Printing", 500.0, 780.0);
        sheet.addRow("Travel", 1200.0, 990.0);

        sheet.setCellStyle(1, 0, CellStyle.DEFAULT.withBold(true).withFillColor(0xfff3c4));

        // Anything over 1,000 in column C is drawn in red, now and after every edit.
        sheet.addConditionalFormat(ConditionalFormat.compare(ConditionalFormat.GREATER,
                1, 2, 4, 2, 1000, 0, CellStyle.DEFAULT.withTextColor(0xc62828)));
        // end::grid-sheet-style[]
        return book;
    }

    public static void validation(Sheet sheet) {
        // tag::grid-sheet-validation[]
        // Rows 2 to 5 of column A hold one of three names, and column B a number up to 5,000.
        sheet.addDataValidation(DataValidation.list(1, 0, 4, 0, "Venue,Catering,Travel"));
        sheet.addDataValidation(DataValidation.between(DataValidation.DECIMAL, 1, 1, 4, 1, 0, 5000)
                .withMessage("Enter an amount up to 5,000"));
        sheet.setValidationListener((s, row, column, message) ->
                ToastBar.showErrorMessage(message));
        // end::grid-sheet-validation[]
    }

    public static void chart(Workbook book, OutputStream output) throws IOException {
        // tag::grid-sheet-chart[]
        Sheet sheet = book.getSheet("Budget");
        sheet.addChart(new SheetChart(SheetChart.COLUMN, 0, 0, 4, 2)
                .withTitle("Planned and spent")
                .withPlace(6, 0, 15, 6));
        book.write(output, Workbook.Format.XLSX);
        // end::grid-sheet-chart[]
    }

    public static void undo(Workbook book) {
        // tag::grid-sheet-undo[]
        WorkbookHistory history = book.getHistory();
        Sheet sheet = book.getSheet(0);
        history.beginGroup();
        sheet.setCellValue("B2", 4200.0);
        sheet.setCellValue("B3", 2500.0);
        history.endGroup();

        history.undo();    // both cells have their old values again
        history.redo();
        // end::grid-sheet-undo[]
    }

    public static void password(InputStream input, OutputStream output) throws IOException {
        // tag::grid-sheet-password[]
        Workbook book = Workbook.read(input, Workbook.Format.XLSX, "correct horse");
        book.getSheet(0).setCellValue("B2", 4200.0);
        book.write(output, Workbook.Format.XLSX, "correct horse");
        // end::grid-sheet-password[]
    }

    public static void pdf(Workbook book, OutputStream output) throws IOException {
        // tag::grid-sheet-pdf[]
        PdfDocument pdf = SheetPdfExport.toPdf(book, PdfPageSize.A4);
        pdf.save(output);
        // end::grid-sheet-pdf[]
    }
}
