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

import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Field;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.Table;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// The Table tab's selection, design and layout commands: selecting cells, rows and columns,
/// shading, borders, styles and style options, cell size and alignment, splitting, deleting
/// cells, alternative text and formula fields. Every change replaces the table block through the
/// model, so it is one undo step and reaches co-editors like any other edit.
final class DocTables {
    private static final String TABLE = "Table";
    private static final String[] SHADE_LABELS = {"No color", "Light gray", "Yellow", "Light blue", "Light green"};
    private static final int[] SHADES = {-1, 0xd9d9d9, 0xffff99, 0xdeeaf6, 0xe2efd9};
    private static final String[] STYLE_LABELS = {"Table grid", "Plain table", "Grid table light",
        "Grid table blue", "Grid table orange", "Grid table dark blue", "List table green", "Light shading"};
    private static final String[] LOOK_LABELS = {"Header row", "Total row", "Banded rows", "First column",
        "Last column", "Banded columns"};
    private static final int[] LOOK_FLAGS = {Table.LOOK_FIRST_ROW, Table.LOOK_LAST_ROW, Table.LOOK_NO_ROW_BANDS,
        Table.LOOK_FIRST_COLUMN, Table.LOOK_LAST_COLUMN, Table.LOOK_NO_COLUMN_BANDS};

    private final DocumentView view;

    DocTables(DocumentView view) {
        this.view = view;
    }

    private DocumentModel model() {
        return view.getModel();
    }

    private Document doc() {
        return view.getModel().getDocument();
    }

    private DocWalk.Place place() {
        DocWalk.Place p = DocWalk.place(doc(), view.getCaret());
        return p != null && p.inTable() && doc().blocks.get(p.block) instanceof Table ? p : null;
    }

    private Table table(DocWalk.Place p) {
        return (Table) doc().blocks.get(p.block);
    }

    /// The selected rectangle of cells `{r0, c0, r1, c1}`, or the caret's cell.
    private int[] cells(DocWalk.Place p) {
        TextPosition[] sel = view.getSelection();
        if (sel != null) {
            DocWalk.Place a = DocWalk.place(doc(), sel[0]);
            DocWalk.Place b = DocWalk.place(doc(), sel[1]);
            if (a != null && b != null && a.inTable() && b.inTable() && a.block == p.block && b.block == p.block) {
                return new int[] {Math.min(a.row, b.row), Math.min(a.column, b.column), Math.max(a.row, b.row),
                    Math.max(a.column, b.column)};
            }
        }
        return new int[] {p.row, p.column, p.row, p.column};
    }

    private interface CellChange {
        Table.CellFormat apply(Table.CellFormat f);
    }

    private void formatCells(CellChange change) {
        DocWalk.Place p = place();
        if (p == null) {
            return;
        }
        Table t = table(p);
        int[] r = cells(p);
        Table out = t;
        for (int row = r[0]; row <= r[2]; row++) {
            for (int col = r[1]; col <= r[3]; col++) {
                out = out.withCellFormat(row, col, change.apply(out.cellFormat(row, col)));
            }
        }
        model().setBlock(p.block, out);
    }

    private void replace(Table t) {
        DocWalk.Place p = place();
        if (p != null) {
            model().setBlock(p.block, t);
        }
    }

    private TextPosition first(Table t, int row, int column) {
        List<Paragraph> in = new ArrayList<Paragraph>();
        DocWalk.collect(t.cell(row, column), in);
        return in.isEmpty() ? null : new TextPosition(in.get(0).id, 0);
    }

    private TextPosition last(Table t, int row, int column) {
        List<Paragraph> in = new ArrayList<Paragraph>();
        DocWalk.collect(t.cell(row, column), in);
        if (in.isEmpty()) {
            return null;
        }
        Paragraph p = in.get(in.size() - 1);
        return new TextPosition(p.id, p.text.length());
    }

    private void select(int r0, int c0, int r1, int c1) {
        DocWalk.Place p = place();
        if (p == null) {
            return;
        }
        Table t = table(p);
        TextPosition a = first(t, r0, c0);
        TextPosition b = last(t, r1, c1);
        if (a != null && b != null) {
            view.setSelection(a, b);
        }
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("table.selectCell", TABLE, "Select", "Select cell", FontImage.MATERIAL_CROP_SQUARE,
                a -> {
                    DocWalk.Place p = place();
                    select(p.row, p.column, p.row, p.column);
                }));
        set.add(new OfficeCommand("table.selectRow", TABLE, "Select", "Select row", FontImage.MATERIAL_TABLE_ROWS,
                a -> {
                    DocWalk.Place p = place();
                    select(p.row, 0, p.row, table(p).columns() - 1);
                }));
        set.add(new OfficeCommand("table.selectColumn", TABLE, "Select", "Select column",
                FontImage.MATERIAL_VIEW_COLUMN, a -> {
                    DocWalk.Place p = place();
                    select(0, p.column, table(p).rows() - 1, p.column);
                }));
        set.add(new OfficeCommand("table.selectTable", TABLE, "Select", "Select table", FontImage.MATERIAL_TABLE_CHART,
                a -> {
                    Table t = table(place());
                    select(0, 0, t.rows() - 1, t.columns() - 1);
                }));
        set.add(new OfficeCommand("table.viewGridlines", TABLE, "Select", "View gridlines", FontImage.MATERIAL_GRID_ON,
                a -> view.setShowGridlines(!view.isShowGridlines())).on(view::isShowGridlines));
        set.add(new OfficeCommand("table.properties", TABLE, "Table", "Properties", FontImage.MATERIAL_SETTINGS,
                a -> {
                    String[] labels = {"Cell margins", "Row height", "Column width", "Vertical alignment",
                        "Alternative text"};
                    Runnable[] acts = {() -> cellMargins(), () -> rowHeight(), () -> columnWidth(),
                            () -> cellAlign(a), () -> altText()};
                    Ask.choose(a, "Table properties", labels, -1, acts);
                }));
        set.add(new OfficeCommand("table.altText", TABLE, "Table", "Alt text", FontImage.MATERIAL_SHORT_TEXT,
                a -> altText()));
        designCommands(set);
        layoutCommands(set);
    }

    private void designCommands(CommandSet set) {
        set.add(new OfficeCommand("table.style", TABLE, "Table styles", "Table style", FontImage.MATERIAL_STYLE,
                a -> {
                    final String[] ids = Table.builtInStyles();
                    Runnable[] acts = new Runnable[ids.length];
                    String current = table(place()).style();
                    int checked = -1;
                    for (int i = 0; i < ids.length; i++) {
                        final String id = ids[i];
                        acts[i] = () -> replace(table(place()).withStyle(id));
                        if (id.equals(current)) {
                            checked = i;
                        }
                    }
                    Ask.choose(a, "Table style", STYLE_LABELS, checked, acts);
                }));
        set.add(new OfficeCommand("table.look", TABLE, "Table styles", "Style options", FontImage.MATERIAL_TUNE,
                a -> {
                    Runnable[] acts = new Runnable[LOOK_FLAGS.length];
                    for (int i = 0; i < LOOK_FLAGS.length; i++) {
                        final int flag = LOOK_FLAGS[i];
                        acts[i] = () -> {
                            Table t = table(place());
                            replace(t.withLook(t.look() ^ flag));
                        };
                    }
                    Ask.choose(a, "Table style options", LOOK_LABELS, -1, acts);
                }));
        set.add(new OfficeCommand("table.shading", TABLE, "Table styles", "Shading", FontImage.MATERIAL_FORMAT_COLOR_FILL,
                a -> {
                    Runnable[] acts = new Runnable[SHADES.length];
                    for (int i = 0; i < SHADES.length; i++) {
                        final int color = SHADES[i];
                        acts[i] = () -> formatCells(f -> f.withShading(color));
                    }
                    Ask.choose(a, "Shading", SHADE_LABELS, -1, acts);
                }));
        set.add(new OfficeCommand("table.borders", TABLE, "Borders", "Borders", FontImage.MATERIAL_BORDER_ALL,
                a -> {
                    String[] labels = {"Table borders", "No border", "Thin black", "Thick black"};
                    Runnable[] acts = {() -> formatCells(f -> f.withBorder(-1, 0)),
                            () -> formatCells(f -> f.withBorder(0, 0)),
                            () -> formatCells(f -> f.withBorder(0.5f, 0)),
                            () -> formatCells(f -> f.withBorder(1.5f, 0))};
                    Ask.choose(a, "Borders", labels, -1, acts);
                }));
    }

    private void layoutCommands(CommandSet set) {
        set.add(new OfficeCommand("table.deleteCells", TABLE, "Rows and columns", "Delete cells",
                FontImage.MATERIAL_BACKSPACE, a -> {
                    String[] labels = {"Shift cells left", "Delete entire row", "Delete entire column"};
                    Runnable[] acts = {this::shiftLeft, () -> deleteLine(true), () -> deleteLine(false)};
                    Ask.choose(a, "Delete cells", labels, -1, acts);
                }));
        set.add(new OfficeCommand("table.splitTable", TABLE, "Merge", "Split table", FontImage.MATERIAL_HORIZONTAL_SPLIT,
                a -> splitTable()));
        set.add(new OfficeCommand("table.autofit", TABLE, "Cell size", "AutoFit", FontImage.MATERIAL_FIT_SCREEN,
                a -> {
                    String[] labels = {"AutoFit window", "Fixed column width", "AutoFit contents"};
                    Runnable[] acts = {() -> replace(table(place()).withColumnWidths()), this::fixedWidths,
                        this::fitContents};
                    Ask.choose(a, "AutoFit", labels, -1, acts);
                }));
        set.add(new OfficeCommand("table.rowHeight", TABLE, "Cell size", "Row height", FontImage.MATERIAL_HEIGHT,
                a -> rowHeight()));
        set.add(new OfficeCommand("table.columnWidth", TABLE, "Cell size", "Column width",
                FontImage.MATERIAL_SWAP_HORIZ, a -> columnWidth()));
        set.add(new OfficeCommand("table.distributeRows", TABLE, "Cell size", "Distribute rows",
                FontImage.MATERIAL_TABLE_ROWS, a -> distributeRows()));
        set.add(new OfficeCommand("table.cellAlign", TABLE, "Alignment", "Cell alignment",
                FontImage.MATERIAL_VERTICAL_ALIGN_CENTER, a -> cellAlign(a)));
        set.add(new OfficeCommand("table.cellMargins", TABLE, "Alignment", "Cell margins", FontImage.MATERIAL_PADDING,
                a -> cellMargins()));
        set.add(new OfficeCommand("table.formula", TABLE, "Data", "Formula", FontImage.MATERIAL_FUNCTIONS,
                a -> formula()));
    }

    private void cellAlign(com.codename1.ui.Component a) {
        String[] labels = {"Top", "Center", "Bottom"};
        Runnable[] acts = {() -> formatCells(f -> f.withVerticalAlign(Table.CellFormat.TOP)),
                () -> formatCells(f -> f.withVerticalAlign(Table.CellFormat.CENTER)),
                () -> formatCells(f -> f.withVerticalAlign(Table.CellFormat.BOTTOM))};
        Ask.choose(a, "Cell alignment", labels, -1, acts);
    }

    private void cellMargins() {
        String v = Ask.value("Cell margins", "Points on every side; empty for the default", "4");
        if (v == null) {
            return;
        }
        final float pt = v.trim().length() == 0 ? -1 : Ask.number(v, -2);
        if (pt < -1) {
            Ask.tell("Cell margins", "Not a number: " + v);
            return;
        }
        formatCells(f -> f.withMargin(pt));
    }

    private void rowHeight() {
        DocWalk.Place p = place();
        Table t = table(p);
        String v = Ask.value("Row height", "Points; 0 to fit the content", String.valueOf((int) t.rowHeight(p.row)));
        if (v == null) {
            return;
        }
        float pt = Ask.number(v, -1);
        if (pt < 0) {
            Ask.tell("Row height", "Not a height: " + v);
            return;
        }
        int[] r = cells(p);
        Table out = t;
        for (int row = r[0]; row <= r[2]; row++) {
            out = out.withRowHeight(row, pt);
        }
        model().setBlock(p.block, out);
    }

    private float[] widths(Table t) {
        float[] w = new float[t.columns()];
        List<Float> have = t.columnWidths();
        for (int i = 0; i < w.length; i++) {
            w[i] = have.size() == w.length ? have.get(i).floatValue() : doc().page.contentWidth() / w.length;
        }
        return w;
    }

    private void columnWidth() {
        DocWalk.Place p = place();
        Table t = table(p);
        float[] w = widths(t);
        String v = Ask.value("Column width", "Points", String.valueOf((int) w[p.column]));
        if (v == null) {
            return;
        }
        float pt = Ask.number(v, -1);
        if (pt <= 0) {
            Ask.tell("Column width", "Not a width: " + v);
            return;
        }
        w[p.column] = pt;
        model().setBlock(p.block, t.withColumnWidths(w));
    }

    private void fixedWidths() {
        Table t = table(place());
        replace(t.withColumnWidths(widths(t)));
    }

    /// Widths in proportion to each column's longest line, as Word fits a table to its contents.
    private void fitContents() {
        Table t = table(place());
        float[] w = new float[t.columns()];
        float total = 0;
        for (int c = 0; c < w.length; c++) {
            int longest = 4;
            for (int r = 0; r < t.rows(); r++) {
                longest = Math.max(longest, t.cellText(r, c).length());
            }
            w[c] = longest;
            total += longest;
        }
        float width = doc().page.contentWidth();
        for (int c = 0; c < w.length; c++) {
            w[c] = Math.max(18, Math.min(width * w[c] / total, w[c] * 7 + 12));
        }
        replace(t.withColumnWidths(w));
    }

    /// Gives every row the height of the tallest, estimated from its lines, as Word evens rows out.
    private void distributeRows() {
        Table t = table(place());
        float tallest = 0;
        float line = 14.4f;
        for (int r = 0; r < t.rows(); r++) {
            float h = t.rowHeight(r);
            for (int c = 0; c < t.columns(); c++) {
                List<Paragraph> in = new ArrayList<Paragraph>();
                DocWalk.collect(t.cell(r, c), in);
                h = Math.max(h, 8 + line * Math.max(1, in.size()));
            }
            tallest = Math.max(tallest, h);
        }
        Table out = t;
        for (int r = 0; r < t.rows(); r++) {
            out = out.withRowHeight(r, tallest);
        }
        replace(out);
    }

    private void altText() {
        Table t = table(place());
        String title = Ask.value("Alt text", "A short title for the table", t.caption());
        if (title == null) {
            return;
        }
        String text = Ask.value("Alt text", "Describe the table for people who cannot see it", t.description());
        if (text == null) {
            return;
        }
        replace(table(place()).withAltText(title, text));
    }

    private void shiftLeft() {
        DocWalk.Place p = place();
        Table t = table(p);
        for (Table.Merge m : t.merges) {
            if (m.row <= p.row && p.row < m.row + m.rows) {
                Ask.tell("Delete cells", "Split the merged cells in this row first");
                return;
            }
        }
        Table out = t.deleteCellShiftLeft(p.row, p.column);
        List<Block> cell = new ArrayList<Block>();
        cell.add(new Paragraph(model().newId('p'), RichText.of("")));
        out = out.withCell(p.row, t.columns() - 1, cell);
        model().setBlock(p.block, out);
        TextPosition at = first(out, p.row, p.column);
        if (at != null) {
            view.setCaret(at);
        }
    }

    private void deleteLine(boolean row) {
        DocWalk.Place p = place();
        Table t = table(p);
        if (row ? t.rows() <= 1 : t.columns() <= 1) {
            Ask.tell("Delete cells", "A table keeps at least one row and one column; use Delete table");
            return;
        }
        Table out = row ? t.deleteRow(p.row) : t.deleteColumn(p.column);
        model().setBlock(p.block, out);
        TextPosition at = first(out, Math.min(p.row, out.rows() - 1), Math.min(p.column, out.columns() - 1));
        if (at != null) {
            view.setCaret(at);
        }
    }

    private void splitTable() {
        DocWalk.Place p = place();
        Table t = table(p);
        if (p.row == 0) {
            Ask.tell("Split table", "Put the caret in the row that should start the new table");
            return;
        }
        DocumentModel m = model();
        Table[] parts = t.splitAt(p.row, m.newId('t'));
        m.beginGroup();
        try {
            m.setBlock(p.block, parts[0]);
            Paragraph gap = new Paragraph(m.newId('p'), RichText.of(""));
            m.insertBlock(p.block + 1, gap);
            m.insertBlock(p.block + 2, parts[1]);
            view.setCaret(new TextPosition(gap.id, 0));
        } finally {
            m.endGroup();
        }
    }

    private void formula() {
        DocWalk.Place p = place();
        String v = Ask.value("Formula", "Such as =SUM(ABOVE), =AVERAGE(LEFT) or =MAX(ABOVE)", "=SUM(ABOVE)");
        if (v == null || v.trim().length() == 0) {
            return;
        }
        String code = v.trim().startsWith("=") ? v.trim() : "=" + v.trim();
        String result = evaluate(code, table(p), p.row, p.column);
        if (result == null) {
            Ask.tell("Formula", "Formulas take SUM, AVERAGE, COUNT, MIN, MAX or PRODUCT of ABOVE, BELOW, LEFT or "
                    + "RIGHT, or a number");
            return;
        }
        TextPosition c = view.getCaret();
        view.setCaret(model().insertObject(c, new Field(code, result, false)));
    }

    /// The current value of a formula field, or null when the paragraph is not in a table or the
    /// formula is not one this editor computes.
    String formulaValue(Field f, Paragraph in) {
        DocWalk.Place p = DocWalk.place(doc(), new TextPosition(in.id, 0));
        if (p == null || !p.inTable() || !(doc().blocks.get(p.block) instanceof Table)) {
            return null;
        }
        return evaluate(f.instruction, table(p), p.row, p.column);
    }

    /// Computes `=FUNC(DIRECTION)` over the numbers in the cells beside this one, or a plain
    /// number, as Word's table formula fields do.
    static String evaluate(String code, Table t, int row, int column) {
        String s = code.trim().substring(1).trim().replace(" ", "");
        double plain = DocTabs.parseNumber(s);
        if (!Double.isNaN(plain)) {
            return format(plain);
        }
        int open = s.indexOf('(');
        if (open <= 0 || !s.endsWith(")")) {
            return null;
        }
        String fn = s.substring(0, open);
        String dir = s.substring(open + 1, s.length() - 1);
        int dr = 0;
        int dc = 0;
        if ("ABOVE".equalsIgnoreCase(dir)) {
            dr = -1;
        } else if ("BELOW".equalsIgnoreCase(dir)) {
            dr = 1;
        } else if ("LEFT".equalsIgnoreCase(dir)) {
            dc = -1;
        } else if ("RIGHT".equalsIgnoreCase(dir)) {
            dc = 1;
        } else {
            return null;
        }
        List<Double> values = new ArrayList<Double>();
        for (int r = row + dr, c = column + dc; r >= 0 && c >= 0 && r < t.rows() && c < t.columns();
                r += dr, c += dc) {
            double d = DocTabs.parseNumber(t.cellText(r, c).trim().replace(",", ""));
            if (!Double.isNaN(d)) {
                values.add(Double.valueOf(d));
            }
        }
        return aggregate(fn, values);
    }

    private static String aggregate(String fn, List<Double> values) {
        double sum = 0;
        double product = 1;
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (Double d : values) {
            double v = d.doubleValue();
            sum += v;
            product *= v;
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        int n = values.size();
        if ("SUM".equalsIgnoreCase(fn)) {
            return format(sum);
        }
        if ("COUNT".equalsIgnoreCase(fn)) {
            return format(n);
        }
        if ("PRODUCT".equalsIgnoreCase(fn)) {
            return format(n == 0 ? 0 : product);
        }
        if ("AVERAGE".equalsIgnoreCase(fn)) {
            return format(n == 0 ? 0 : sum / n);
        }
        if ("MIN".equalsIgnoreCase(fn)) {
            return format(n == 0 ? 0 : min);
        }
        if ("MAX".equalsIgnoreCase(fn)) {
            return format(n == 0 ? 0 : max);
        }
        return null;
    }

    private static String format(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return String.valueOf((long) v);
        }
        return String.valueOf(Math.round(v * 100) / 100.0);
    }

    /// Inserts one of the ready-made Quick Tables after the caret's paragraph.
    void quickTable(com.codename1.ui.Component a) {
        String[] labels = {"Tabular list", "Matrix", "Calendar"};
        Runnable[] acts = new Runnable[3];
        acts[0] = () -> insertQuick(rows("Item|Needed", "Books|1", "Pens|3", "Paper|2"), "GridTable4-Accent1");
        acts[1] = () -> insertQuick(rows("|Point A|Point B|Point C", "Point A|-||", "Point B||-|", "Point C|||-"),
                "GridTable1Light");
        acts[2] = () -> insertQuick(rows("M|T|W|T|F|S|S", "||1|2|3|4|5", "6|7|8|9|10|11|12",
                "13|14|15|16|17|18|19", "20|21|22|23|24|25|26", "27|28|29|30|31||"), "PlainTable1");
        Ask.choose(a, "Quick tables", labels, -1, acts);
    }

    private static String[][] rows(String... lines) {
        String[][] out = new String[lines.length][];
        for (int i = 0; i < lines.length; i++) {
            List<String> cells = new ArrayList<String>();
            int from = 0;
            for (int bar = lines[i].indexOf('|'); bar >= 0; bar = lines[i].indexOf('|', from)) {
                cells.add(lines[i].substring(from, bar));
                from = bar + 1;
            }
            cells.add(lines[i].substring(from));
            out[i] = cells.toArray(new String[cells.size()]);
        }
        return out;
    }

    private void insertQuick(String[][] values, String style) {
        DocumentModel m = model();
        TextPosition caret = view.getCaret();
        DocWalk.Place p = caret == null ? null : DocWalk.place(doc(), caret);
        int index = p == null ? m.size() : p.block + 1;
        String id = m.newId('t');
        List<List<List<Block>>> rows = new ArrayList<List<List<Block>>>();
        for (String[] r : values) {
            List<List<Block>> row = new ArrayList<List<Block>>();
            for (String v : r) {
                List<Block> cell = new ArrayList<Block>();
                cell.add(new Paragraph(m.newId('p'), RichText.of(v)));
                row.add(cell);
            }
            rows.add(row);
        }
        Table t = new Table(id, rows, null, 1).withStyle(style);
        m.beginGroup();
        try {
            m.insertBlock(index, t);
            Paragraph after = new Paragraph(m.newId('p'), RichText.of(""));
            m.insertBlock(index + 1, after);
            // the caret goes into the first cell, ready to type in it, not below the table
            view.setCaret(new TextPosition(((Paragraph) t.cell(0, 0).get(0)).id, 0));
        } finally {
            m.endGroup();
        }
    }
}
