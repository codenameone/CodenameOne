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

import com.codename1.spreadsheet.Sheet;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// The sheet's clipboard, find and select all.
///
/// A copy puts the cells on the system clipboard as tab-separated text, which every other
/// spreadsheet and text field reads, and remembers the range it came from. A paste of that
/// same text copies the cells themselves, so formulas move their relative references and the
/// formatting comes along; any other text is read as if it had been typed, a cell per tab and
/// a row per line. A cut empties its cells when it is pasted, as a spreadsheet's does.
public final class SheetClipboard {
    // where the last copy came from, kept until another copy; one for the app, so a paste into
    // another sheet of the workbook still copies the cells
    private static final class Copied {
        Sheet sheet;
        int[] range = new int[0];
        String text;
        String html;
        boolean cut;
        // what a copy wrote when the system clipboard is not to be touched, as in a test
        String own;
    }

    private static final Copied COPIED = new Copied();
    // the HTML the last copy wrote, for a test that keeps off the system clipboard
    static String lastHtml;
    static boolean useSystem = true;

    private final DataGrid grid;

    // the sheet the grid shows now: a sheet tab changes it under the commands
    private Sheet sheet() {
        return SheetData.sheetOf(grid);
    }

    private SheetClipboard(DataGrid grid) {
        this.grid = grid;
    }

    /// Adds the commands to a set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    /// - `grid`: the grid showing the sheet
    public static void register(CommandSet set, DataGrid grid) {
        new SheetClipboard(grid).add(set);
        // Cut, Copy and Paste are enabled by the selection: the menu bar hears of every change
        // of it, the keyboard's too, or Cmd-C met a greyed Copy after an arrow key
        grid.addSelectionListener((from, to) -> {
            com.codenameone.office.ui.AppMenus m = com.codenameone.office.ui.AppMenus.of(grid.getComponentForm());
            if (m != null) {
                m.sync();
            }
        });
    }

    /// Forgets the copy the marching ants show (Escape): a cut is no longer moved by a paste,
    /// which then pastes the clipboard's text as any other text.
    static void forgetCopy() {
        COPIED.cut = false;
        COPIED.sheet = null;
        COPIED.range = new int[0];
    }

    /// The range the last copy or cut came from on `s`, or null.
    static int[] copiedRange(Sheet s) {
        return COPIED.sheet == s && COPIED.range.length == 4 ? COPIED.range : null; //NOPMD CompareObjectsWithEquals - identity
    }

    private void add(CommandSet set) {
        OfficeCommand.Check cell = () -> SheetData.selection(grid).length == 4;
        String noCell = "Select the cells first";
        set.add(new OfficeCommand("edit.cut", "Edit", "Clipboard", "Cut", FontImage.MATERIAL_CONTENT_CUT,
                a -> copy(true)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("edit.copy", "Edit", "Clipboard", "Copy", FontImage.MATERIAL_CONTENT_COPY,
                a -> copy(false)).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("edit.paste", "Edit", "Clipboard", "Paste", FontImage.MATERIAL_CONTENT_PASTE,
                a -> told("Paste", paste(true, true))).enabledWhen(cell, noCell));
        set.add(new OfficeCommand("edit.pasteValues", "Edit", "Clipboard", "Paste values only",
                FontImage.MATERIAL_CONTENT_PASTE_GO, a -> told("Paste values only", paste(true, false)))
                .enabledWhen(cell, noCell).keywords("plain text"));
        set.add(new OfficeCommand("edit.pasteFormat", "Edit", "Clipboard", "Paste formatting only",
                FontImage.MATERIAL_FORMAT_PAINT, a -> told("Paste formatting only", paste(false, true)))
                .enabledWhen(() -> cell.test() && COPIED.sheet != null, "Copy cells first"));
        set.add(new OfficeCommand("edit.selectAll", "Edit", "Select", "Select all", FontImage.MATERIAL_SELECT_ALL,
                a -> grid.selectAll()));
        com.codenameone.office.ui.FindBar.commands(set, "Edit", "Find", new SheetFind());
    }

    private static void told(String title, String problem) {
        if (problem != null) {
            Ask.tell(title, problem);
        }
    }

    private void copy(boolean isCut) {
        int[] r = SheetData.selection(grid);
        if (r.length < 4) {
            return;
        }
        StringBuilder b = new StringBuilder();
        for (int row = r[0]; row <= r[2]; row++) {
            for (int c = r[1]; c <= r[3]; c++) {
                if (c > r[1]) {
                    b.append('\t');
                }
                String t = sheet().getCellText(row, c);
                b.append(t == null ? "" : clean(t));
            }
            b.append('\n');
        }
        String text = b.toString();
        COPIED.sheet = sheet();
        COPIED.range = r;
        COPIED.text = text;
        COPIED.cut = isCut;
        COPIED.html = html(r);
        write(text);
        if (grid instanceof ChartGrid) {
            ((ChartGrid) grid).setCopyRange(r);
            escapeForgetsTheCopy((ChartGrid) grid);
        }
    }

    // On the desktop the form takes Escape before the focused component sees it (it is the
    // back key there), so the grid's own Escape never ran: the sheet's form gets a back
    // command that only takes the copy outline away. A form that already has a back command
    // keeps it.
    private static void escapeForgetsTheCopy(final ChartGrid g) {
        com.codename1.ui.Form f = g.getComponentForm();
        if (f == null || !com.codename1.ui.CN.isDesktop() || f.getBackCommand() != null) {
            return;
        }
        f.setBackCommand(new com.codename1.ui.Command("Clear Copy") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent e) {
                if (g.getCopyRange() != null && !g.isEditing()) {
                    g.setCopyRange(null);
                    forgetCopy();
                }
                e.consume();
            }
        });
    }

    // the same cells as an HTML table, which Numbers, Excel, Google Sheets and a word
    // processor paste as a table
    private String html(int[] r) {
        StringBuilder b = new StringBuilder("<table>");
        for (int row = r[0]; row <= r[2]; row++) {
            b.append("<tr>");
            for (int c = r[1]; c <= r[3]; c++) {
                String t = sheet().getCellText(row, c);
                b.append("<td>");
                escape(b, t == null ? "" : t);
                b.append("</td>");
            }
            b.append("</tr>");
        }
        return b.append("</table>").toString();
    }

    private static void escape(StringBuilder b, String t) {
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '<') {
                b.append("&lt;");
            } else if (c == '>') {
                b.append("&gt;");
            } else if (c == '&') {
                b.append("&amp;");
            } else if (c == '"') {
                b.append("&quot;");
            } else {
                b.append(c);
            }
        }
    }

    // a tab or a line break inside a cell would split it on the way back in
    private static String clean(String t) {
        StringBuilder b = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            b.append(c == '\t' || c == '\n' || c == '\r' ? ' ' : c);
        }
        return b.toString();
    }

    private static void write(String text) {
        COPIED.own = text;
        lastHtml = COPIED.html;
        if (useSystem) {
            // tab-separated text for every reader, and a table for those that take one
            com.codename1.ui.ClipboardContent content = new com.codename1.ui.ClipboardContent()
                    .setData(com.codename1.ui.ClipboardContent.MIME_TEXT, text);
            if (COPIED.html != null) {
                content.setData(com.codename1.ui.ClipboardContent.MIME_HTML, COPIED.html);
            }
            Display.getInstance().copyToClipboard(content);
        }
    }

    private static String read() {
        if (!useSystem) {
            return COPIED.own;
        }
        Object o = Display.getInstance().getPasteDataFromClipboard();
        if (o instanceof com.codename1.ui.ClipboardContent) {
            // what a copy in this app wrote, still in process: its text, not the holder's name
            return ((com.codename1.ui.ClipboardContent) o).getText(com.codename1.ui.ClipboardContent.MIME_TEXT);
        }
        return o == null ? null : o.toString();
    }

    // null when it pasted, otherwise why not
    private String paste(boolean values, boolean formats) {
        int[] to = SheetData.selection(grid);
        if (to.length < 4) {
            return null;
        }
        String text = read();
        boolean ours = COPIED.sheet != null && COPIED.sheet.getWorkbook() == sheet().getWorkbook() //NOPMD CompareObjectsWithEquals - identity
                && (text == null || text.equals(COPIED.text));
        if (!ours && !values) {
            return "Copy cells of this workbook first; text from elsewhere has no formatting to paste.";
        }
        if (!ours && (text == null || text.length() == 0)) {
            return "The clipboard is empty.";
        }
        sheet().getWorkbook().getHistory().beginGroup();
        try {
            if (ours) {
                pasteCells(to, values, formats);
            } else {
                pasteText(to, text);
            }
        } finally {
            sheet().getWorkbook().getHistory().endGroup();
        }
        grid.repaint();
        return null;
    }

    private void pasteCells(int[] to, boolean values, boolean formats) {
        int rows = COPIED.range[2] - COPIED.range[0] + 1;
        int cols = COPIED.range[3] - COPIED.range[1] + 1;
        // a selection that is a whole multiple of the copy is filled with it, as a spreadsheet
        // does; otherwise the copy lands once from the selection's corner
        int timesDown = Math.max(1, (to[2] - to[0] + 1) % rows == 0 ? (to[2] - to[0] + 1) / rows : 1);
        int timesAcross = Math.max(1, (to[3] - to[1] + 1) % cols == 0 ? (to[3] - to[1] + 1) / cols : 1);
        Sheet src = COPIED.sheet;
        int[][] order = order(rows, cols, to[0] - COPIED.range[0], to[1] - COPIED.range[1]);
        for (int td = 0; td < timesDown; td++) {
            for (int ta = 0; ta < timesAcross; ta++) {
                int dr = to[0] + td * rows - COPIED.range[0];
                int dc = to[1] + ta * cols - COPIED.range[1];
                for (int[] rc : order) {
                    int sr = COPIED.range[0] + rc[0];
                    int sc = COPIED.range[1] + rc[1];
                    copyOne(src, sr, sc, sr + dr, sc + dc, values, formats);
                }
            }
        }
        if (COPIED.cut && values) {
            for (int r = COPIED.range[0]; r <= COPIED.range[2]; r++) {
                for (int c = COPIED.range[1]; c <= COPIED.range[3]; c++) {
                    boolean inside = src == sheet() && r >= to[0] && r < to[0] + rows * timesDown //NOPMD CompareObjectsWithEquals - identity
                            && c >= to[1] && c < to[1] + cols * timesAcross;
                    if (!inside && (src.getCellValue(r, c) != null || src.getCellFormula(r, c) != null)) {
                        src.setCellValue(r, c, null);
                    }
                }
            }
            COPIED.cut = false;
            COPIED.sheet = null;
            if (grid instanceof ChartGrid) {
                // a moved cut leaves nothing to mark
                ((ChartGrid) grid).setCopyRange(null);
            }
        }
    }

    // the cells of the copy in an order that never overwrites one before it is read, when the
    // paste overlaps its own source: the far end first in the direction it moves
    private static int[][] order(int rows, int cols, int dr, int dc) {
        int[][] out = new int[rows * cols][];
        int k = 0;
        for (int i = 0; i < rows; i++) {
            int r = dr > 0 ? rows - 1 - i : i;
            for (int j = 0; j < cols; j++) {
                int c = dc > 0 ? cols - 1 - j : j;
                out[k++] = new int[] {r, c};
            }
        }
        return out;
    }

    private void copyOne(Sheet src, int sr, int sc, int tr, int tc, boolean values, boolean formats) {
        // a cut moves its cells: their references stay as written, as a spreadsheet's do; a
        // copy's relative references follow it
        if (values && formats && src == sheet() && !COPIED.cut) { //NOPMD CompareObjectsWithEquals - identity
            sheet().copyCell(sr, sc, tr, tc);
            return;
        }
        if (values) {
            String f = src.getCellFormula(sr, sc);
            Object v = src.getCellValue(sr, sc);
            if (f != null && (formats || COPIED.cut)) {
                // from another sheet the formula is kept as written: its references name cells
                // of that sheet's layout, and moving them would point at different data
                sheet().setCellInput(tr, tc, f);
            } else {
                sheet().setCellValue(tr, tc, v);
            }
        }
        if (formats) {
            String fmt = src.getCellFormat(sr, sc);
            if (!fmt.equals(sheet().getCellFormat(tr, tc))) {
                sheet().setCellFormat(tr, tc, fmt);
            }
            if (!src.getCellStyle(sr, sc).equals(sheet().getCellStyle(tr, tc))) {
                sheet().setCellStyle(tr, tc, src.getCellStyle(sr, sc));
            }
        }
    }

    private void pasteText(int[] to, String text) {
        int row = to[0];
        int start = 0;
        while (start < text.length()) {
            int end = text.indexOf('\n', start);
            if (end < 0) {
                end = text.length();
            }
            String line = text.substring(start, end);
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            start = end + 1;
            int col = to[1];
            int at = 0;
            while (true) {
                int tab = line.indexOf('\t', at);
                String cellText = tab < 0 ? line.substring(at) : line.substring(at, tab);
                sheet().setCellInput(row, col, cellText);
                col++;
                if (tab < 0) {
                    break;
                }
                at = tab + 1;
            }
            row++;
        }
    }

    private void highlight(int[] all) {
        if (grid instanceof ChartGrid) {
            ((ChartGrid) grid).setFindMatches(all);
        }
    }

    // every occurrence in the text cells; numbers and formulas are left alone, as replacing
    // inside them would silently change what they compute
    static String replaced(String text, String what, String with) {
        StringBuilder b = new StringBuilder();
        int n = what.length();
        int i = 0;
        while (i < text.length()) {
            if (i + n <= text.length() && text.regionMatches(true, i, what, 0, n)) {
                b.append(with);
                i += n;
            } else {
                b.append(text.charAt(i));
                i++;
            }
        }
        return b.toString();
    }

    // the sheet's side of the shared find bar: a match is a showing cell, by its value or,
    // with Formulas on, by its formula
    private final class SheetFind implements com.codenameone.office.ui.FindTarget {
        @Override
        public String optionLabel() {
            return "Formulas";
        }

        private String text(int r, int c, boolean formulas) {
            String f = formulas ? sheet().getCellFormula(r, c) : null;
            return f != null ? f : sheet().getCellText(r, c);
        }

        @Override
        public java.util.List<Object> matches(com.codenameone.office.ui.FindQuery q, boolean formulas) {
            java.util.List<Object> out = new java.util.ArrayList<Object>();
            int rows = sheet().getUsedRowCount();
            int cols = sheet().getUsedColumnCount();
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    if (q.next(text(r, c, formulas), 0) != null && SheetData.viewRow(grid, r) >= 0
                            && SheetData.visibleColumn(grid, c) >= 0) {
                        out.add(new int[] {r, c});
                    }
                }
            }
            return out;
        }

        @Override
        public void highlight(java.util.List<Object> all) {
            int[] flat = new int[all.size() * 2];
            for (int i = 0; i < all.size(); i++) {
                int[] m = (int[]) all.get(i);
                flat[i * 2] = m[0];
                flat[i * 2 + 1] = m[1];
            }
            SheetClipboard.this.highlight(flat);
            grid.repaint();
        }

        @Override
        public int start(java.util.List<Object> all) {
            int[] sel = SheetData.selection(grid);
            int row = sel.length == 4 ? sel[0] : 0;
            int col = sel.length == 4 ? sel[1] : 0;
            for (int i = 0; i < all.size(); i++) {
                int[] m = (int[]) all.get(i);
                // the first match after the active cell, as a spreadsheet's find starts
                if (m[0] > row || m[0] == row && m[1] > col) {
                    return i;
                }
            }
            return 0;
        }

        @Override
        public void select(Object o) {
            int[] m = (int[]) o;
            grid.setSelectedCell(SheetData.viewRow(grid, m[0]), SheetData.visibleColumn(grid, m[1]));
        }

        @Override
        public void replace(Object o, com.codenameone.office.ui.FindQuery q, String with, boolean formulas) {
            sheet().getWorkbook().getHistory().beginGroup();
            try {
                replaceCell((int[]) o, q, with, formulas);
            } finally {
                sheet().getWorkbook().getHistory().endGroup();
            }
            grid.repaint();
        }

        // a formula is replaced as its text, with its equals sign; a computed value is never
        // overwritten when Formulas is off
        private boolean replaceCell(int[] m, com.codenameone.office.ui.FindQuery q, String with, boolean formulas) {
            String f = sheet().getCellFormula(m[0], m[1]);
            if (f != null) {
                if (!formulas) {
                    return false;
                }
                String n = q.replaceAll(f, with);
                sheet().setCellInput(m[0], m[1], n.startsWith("=") ? n : "=" + n);
                return true;
            }
            Object v = sheet().getCellValue(m[0], m[1]);
            if (!(v instanceof String)) {
                return false;
            }
            sheet().setCellValue(m[0], m[1], q.replaceAll((String) v, with));
            return true;
        }

        @Override
        public int replaceAll(com.codenameone.office.ui.FindQuery q, String with, boolean formulas) {
            int n = 0;
            java.util.List<Object> all = matches(q, formulas);
            sheet().getWorkbook().getHistory().beginGroup();
            try {
                for (Object o : all) {
                    if (replaceCell((int[]) o, q, with, formulas)) {
                        n++;
                    }
                }
            } finally {
                sheet().getWorkbook().getHistory().endGroup();
            }
            grid.repaint();
            return n;
        }
    }
}
