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
package com.codenameone.office.sync;

import com.codename1.collab.CollabAdapter;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.SharedList;
import com.codename1.collab.SharedMap;
import com.codename1.collab.SharedObject;
import com.codename1.spreadsheet.CellError;
import com.codename1.spreadsheet.CellStyle;
import com.codename1.spreadsheet.ConditionalFormat;
import com.codename1.spreadsheet.DataValidation;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetChart;
import com.codename1.spreadsheet.SheetChartListener;
import com.codename1.spreadsheet.SheetLayoutListener;
import com.codename1.spreadsheet.SheetPicture;
import com.codename1.spreadsheet.Workbook;
import com.codename1.spreadsheet.WorkbookListener;
import com.codename1.util.Base64;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// A workbook as shared objects. Each sheet has a list of row ids and a list of column
/// ids, and a map from `rowId:columnId` to the cell's content. Ids never change, so a row
/// one person inserts does not move the cells another is typing into: both edits land,
/// in the right cells, whichever arrives first.
///
/// Formulas are stored with their references relative to their own cell (`R[0]C[-1]`
/// for the cell to the left), so a formula someone typed before hearing of another's
/// row insert still points where its author meant once both edits are applied.
///
/// A cell's style is a second attribute of the cell, kept in a map of its own under the
/// same key, so a style one person sets and a value another types into the same cell both
/// land.
///
/// Sheets themselves are fixed when the file becomes collaborative; adding, removing or
/// renaming a sheet in a collaborative file is not mirrored.
public final class SheetSync implements PartSync {
    private final Workbook workbook;
    private final CollabDocument doc;
    private final String prefix;
    private final Mirror mirror = new Mirror();
    private final Listener listener = new Listener();
    private final SheetChartListener chartMirror = this::publishCharts;
    private final SheetLayoutListener widthMirror = new SheetLayoutListener() {
        @Override
        public void columnWidthChanged(Sheet sheet, int column) {
            publishWidth(sheet, column);
        }

        @Override
        public void mergesChanged(Sheet sheet) {
            publishMerges(sheet);
        }

        @Override
        public void sheetsChanged(Workbook workbook) {
            publishSheets();
        }

        @Override
        public void visibilityChanged(Sheet sheet) {
            publishHidden(sheet);
        }
    };
    private boolean applying;
    private boolean issuing;
    private int nextId;
    // Every sheet has an id that never changes, and its maps are named by it, so a rename or a
    // move reaches no cell. A sheet the workbook had when the sync began is known by the name
    // it had then, which every replica opening the same file agrees on; a sheet added later
    // gets an id of its replica, so two people adding "Sheet2" at once add two sheets.
    private final HashMap<String, Sheet> byId = new HashMap<String, Sheet>();
    private final HashMap<Sheet, String> idOf = new HashMap<Sheet, String>();
    // the names sheets had before a rename, so a formula written against an old name on a
    // replica that had not seen the rename still reads the sheet it meant
    private final HashMap<String, String> formerNames = new HashMap<String, String>();
    // each sheet's pictures as last published or applied, and the id of each, index for index:
    // a picture is immutable, so the id is what follows one through a move, a resize or a rename
    private final HashMap<Sheet, List<SheetPicture>> picturesSeen = new HashMap<Sheet, List<SheetPicture>>();
    private final HashMap<Sheet, List<String>> pictureIds = new HashMap<Sheet, List<String>>();
    // the review comments, beside the content
    private final CommentSync comments;

    /// A sync for a workbook.
    ///
    /// #### Parameters
    ///
    /// - `workbook`: the workbook being edited
    ///
    /// - `doc`: the collaborative document
    ///
    /// - `prefix`: the part's namespace, such as `root/`
    public SheetSync(Workbook workbook, CollabDocument doc, String prefix) {
        this.workbook = workbook;
        this.doc = doc;
        this.prefix = prefix;
        for (int i = 0; i < workbook.getSheetCount(); i++) {
            Sheet sh = workbook.getSheet(i);
            register(sh, sh.getName());
        }
        workbook.addWorkbookListener(mirror);
        workbook.addChartListener(chartMirror);
        workbook.addLayoutListener(widthMirror);
        doc.addListener(listener);
        comments = new CommentSync(doc, prefix, CommentSides.sheets(workbook));
    }

    /// The sheet's charts, one key `list`: a chart is an object, not cells, so the whole list
    /// is one last-writer-wins value. Its rows and columns are ids, as cell keys are, so a
    /// chart published here lands on the same data on a replica that inserted rows above it.
    private SharedMap charts(Sheet s) {
        return doc.getMap(prefix + id(s) + "/charts");
    }

    /// The sheet's pictures, one key a picture: its stable id, the replica that inserted it and
    /// a counter. The value is the anchor row and column ids, the size, the type, the name and
    /// the image bytes in Base64, as an embedded part carries its bytes. A move and a delete
    /// are one key each, so two people moving two pictures at once keep both moves.
    private SharedMap pictures(Sheet s) {
        return doc.getMap(prefix + id(s) + "/pictures");
    }

    /// The sheet's column widths, keyed by column id like the cells, in the characters the
    /// sheet keeps them in: a width follows its column through inserts on any replica, and two
    /// people sizing one column settle on one width.
    private SharedMap widths(Sheet s) {
        return doc.getMap(prefix + id(s) + "/widths");
    }

    private void publishWidth(Sheet s, int column) {
        if (applying) {
            return;
        }
        issuing = true;
        doc.beginGroup();
        try {
            pad(s, false, column + 1);
            putChanged(widths(s), view(cols(s)).get(column), encodeWidth(s.getColumnWidth(column)));
        } finally {
            doc.endGroup();
            issuing = false;
        }
    }

    private static String encodeWidth(double characters) {
        return characters > 0 ? Double.toString(characters) : null;
    }

    private static void applyWidth(Sheet s, List<String> cs, String id, String value) {
        int c = cs.indexOf(id);
        if (c < 0) {
            return;
        }
        double w = 0;
        if (value != null) {
            try {
                w = Double.parseDouble(value);
            } catch (NumberFormatException ex) {
                // a width another version wrote and this one cannot read: the default
                w = 0;
            }
        }
        if (Double.isNaN(w) || Double.isInfinite(w) || w < 0) {
            w = 0;
        }
        s.setColumnWidth(c, w);
    }

    private void publishMerges(Sheet s) {
        if (applying) {
            return;
        }
        issuing = true;
        doc.beginGroup();
        try {
            putChanged(charts(s), MERGES, encodeMerges(s));
        } finally {
            doc.endGroup();
            issuing = false;
        }
    }

    private void publishHidden(Sheet s) {
        if (applying) {
            return;
        }
        issuing = true;
        doc.beginGroup();
        try {
            putChanged(charts(s), HIDDEN, encodeHidden(s));
        } finally {
            doc.endGroup();
            issuing = false;
        }
    }

    // hidden rows and columns share the charts map too: a line "r <row id>" or "c <column id>"
    // each, so a hidden row stays hidden through inserts on any replica; one
    // last-writer-wins value, as the merges are
    private static final String HIDDEN = "hidden";

    private String encodeHidden(Sheet s) {
        int rowsNeeded = 0;
        int colsNeeded = 0;
        int rowLimit = Math.max(s.getRowCount(), s.getUsedRowCount());
        int colLimit = Math.max(s.getColumnCount(), s.getUsedColumnCount());
        for (int r = 0; r < rowLimit; r++) {
            if (s.isRowHidden(r)) {
                rowsNeeded = r + 1;
            }
        }
        for (int c = 0; c < colLimit; c++) {
            if (s.isColumnHidden(c)) {
                colsNeeded = c + 1;
            }
        }
        if (rowsNeeded == 0 && colsNeeded == 0) {
            return null;
        }
        pad(s, true, rowsNeeded);
        pad(s, false, colsNeeded);
        List<String> rs = view(rows(s));
        List<String> cs = view(cols(s));
        StringBuilder b = new StringBuilder();
        for (int r = 0; r < rowsNeeded; r++) {
            if (s.isRowHidden(r)) {
                b.append("r ").append(rs.get(r)).append('\n');
            }
        }
        for (int c = 0; c < colsNeeded; c++) {
            if (s.isColumnHidden(c)) {
                b.append("c ").append(cs.get(c)).append('\n');
            }
        }
        return b.toString();
    }

    // the hidden rows and columns a value names; one another replica deleted is left out
    private void applyHidden(Sheet s, String value) {
        HashSet<Integer> hideRows = new HashSet<Integer>();
        HashSet<Integer> hideCols = new HashSet<Integer>();
        if (value != null) {
            List<String> rs = view(rows(s));
            List<String> cs = view(cols(s));
            int start = 0;
            while (start < value.length()) {
                int end = value.indexOf('\n', start);
                if (end < 0) {
                    end = value.length();
                }
                String[] f = words(value.substring(start, end), 2);
                start = end + 1;
                if (f.length == 0) {
                    continue;
                }
                if ("r".equals(f[0]) && rs.indexOf(f[1]) >= 0) {
                    hideRows.add(Integer.valueOf(rs.indexOf(f[1])));
                } else if ("c".equals(f[0]) && cs.indexOf(f[1]) >= 0) {
                    hideCols.add(Integer.valueOf(cs.indexOf(f[1])));
                }
            }
        }
        int rowLimit = Math.max(s.getRowCount(), s.getUsedRowCount());
        int colLimit = Math.max(s.getColumnCount(), s.getUsedColumnCount());
        for (int r = 0; r < rowLimit; r++) {
            s.setRowHidden(r, hideRows.contains(Integer.valueOf(r)));
        }
        for (int c = 0; c < colLimit; c++) {
            s.setColumnHidden(c, hideCols.contains(Integer.valueOf(c)));
        }
    }

    // merged cells share the charts map under their own key: one line a merge, the ids of its
    // top row, bottom row, left column and right column, so it follows its cells through
    // inserts on any replica; the list is one last-writer-wins value, as the charts are
    private static final String MERGES = "merges";
    private static final String RULES = "rules";

    // One line per rule, tab separated: "v" for a validation rule, "c" for a conditional format,
    // then the rows and columns it covers by id, then its own fields. A rule over cells another
    // replica deleted is left out when it arrives, as a merge is.
    private String encodeRules(Sheet s) {
        List<DataValidation> vs = s.getDataValidations();
        List<ConditionalFormat> cfs = s.getConditionalFormats();
        if (vs.isEmpty() && cfs.isEmpty()) {
            return null;
        }
        int rowsNeeded = 0;
        int colsNeeded = 0;
        for (DataValidation v : vs) {
            rowsNeeded = Math.max(rowsNeeded, v.getLastRow() + 1);
            colsNeeded = Math.max(colsNeeded, v.getLastColumn() + 1);
        }
        for (ConditionalFormat f : cfs) {
            rowsNeeded = Math.max(rowsNeeded, f.getLastRow() + 1);
            colsNeeded = Math.max(colsNeeded, f.getLastColumn() + 1);
        }
        pad(s, true, rowsNeeded);
        pad(s, false, colsNeeded);
        List<String> rs = view(rows(s));
        List<String> cs = view(cols(s));
        StringBuilder b = new StringBuilder();
        for (DataValidation v : vs) {
            b.append('v');
            range(b, rs, cs, v.getFirstRow(), v.getLastRow(), v.getFirstColumn(), v.getLastColumn());
            field(b, String.valueOf(v.getType()));
            field(b, String.valueOf(v.getMinimum()));
            field(b, String.valueOf(v.getMaximum()));
            field(b, v.getSource());
            field(b, v.getMessage());
            b.append('\n');
        }
        for (ConditionalFormat f : cfs) {
            b.append('c');
            range(b, rs, cs, f.getFirstRow(), f.getLastRow(), f.getFirstColumn(), f.getLastColumn());
            field(b, String.valueOf(f.getType()));
            field(b, String.valueOf(f.getValue()));
            field(b, String.valueOf(f.getUpperValue()));
            field(b, f.getText());
            field(b, f.getFormat() == null ? null : encodeStyle(f.getFormat()));
            field(b, String.valueOf(f.getLowColor()));
            field(b, String.valueOf(f.getHighColor()));
            b.append('\n');
        }
        return b.toString();
    }

    private static void range(StringBuilder b, List<String> rs, List<String> cs, int r1, int r2, int c1, int c2) {
        field(b, rs.get(r1));
        field(b, rs.get(r2));
        field(b, cs.get(c1));
        field(b, cs.get(c2));
    }

    // a tab, then the value with backslash, tab and newline escaped; null is a lone backslash
    private static void field(StringBuilder b, String v) {
        b.append('\t');
        if (v == null) {
            b.append('\\');
            return;
        }
        for (int i = 0; i < v.length(); i++) {
            char ch = v.charAt(i);
            if (ch == '\\') {
                b.append("\\\\");
            } else if (ch == '\t') {
                b.append("\\t");
            } else if (ch == '\n') {
                b.append("\\n");
            } else {
                b.append(ch);
            }
        }
    }

    // the fields of one line, unescaped; a field that was null comes back null
    private static List<String> fields(String line) {
        List<String> out = new ArrayList<String>();
        StringBuilder f = new StringBuilder();
        for (int i = 0; i <= line.length(); i++) {
            char ch = i < line.length() ? line.charAt(i) : '\t';
            if (ch == '\t') {
                String v = f.toString();
                out.add("\\".equals(v) ? null : unescape(v));
                f.setLength(0);
            } else {
                f.append(ch);
            }
        }
        return out;
    }

    private static String unescape(String v) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char ch = v.charAt(i);
            if (ch == '\\' && i + 1 < v.length()) {
                char n = v.charAt(++i);
                b.append(n == 't' ? '\t' : n == 'n' ? '\n' : n);
            } else {
                b.append(ch);
            }
        }
        return b.toString();
    }

    private void applyRules(Sheet s, String value) {
        List<DataValidation> vs = new ArrayList<DataValidation>();
        List<ConditionalFormat> cfs = new ArrayList<ConditionalFormat>();
        if (value != null) {
            List<String> rs = view(rows(s));
            List<String> cs = view(cols(s));
            int start = 0;
            while (start < value.length()) {
                int end = value.indexOf('\n', start);
                if (end < 0) {
                    end = value.length();
                }
                List<String> f = fields(value.substring(start, end));
                start = end + 1;
                try {
                    rule(f, rs, cs, vs, cfs);
                } catch (IllegalArgumentException bad) {
                    // a line this version cannot read is left out
                }
            }
        }
        s.setDataValidations(vs);
        s.setConditionalFormats(cfs);
    }

    private static void rule(List<String> f, List<String> rs, List<String> cs, List<DataValidation> vs,
            List<ConditionalFormat> cfs) {
        if (f.size() < 6) {
            return;
        }
        int r1 = rs.indexOf(f.get(1));
        int r2 = rs.indexOf(f.get(2));
        int c1 = cs.indexOf(f.get(3));
        int c2 = cs.indexOf(f.get(4));
        if (r1 < 0 || r2 < r1 || c1 < 0 || c2 < c1) {
            return;
        }
        int type = (int) number(f.get(5));
        if ("v".equals(f.get(0)) && f.size() >= 10) {
            DataValidation v = type == DataValidation.LIST ? DataValidation.list(r1, c1, r2, c2, f.get(8))
                    : DataValidation.between(type, r1, c1, r2, c2, number(f.get(6)), number(f.get(7)));
            vs.add(f.get(9) == null ? v : v.withMessage(f.get(9)));
        } else if ("c".equals(f.get(0)) && f.size() >= 11) {
            CellStyle look = f.get(9) == null ? null : decodeStyle(f.get(9));
            if (type == ConditionalFormat.COLOR_SCALE) {
                cfs.add(ConditionalFormat.colorScale(r1, c1, r2, c2, (int) number(f.get(10)),
                        (int) number(f.size() > 11 ? f.get(11) : "0")));
            } else if (type == ConditionalFormat.CONTAINS) {
                cfs.add(ConditionalFormat.contains(r1, c1, r2, c2, f.get(8), look));
            } else {
                cfs.add(ConditionalFormat.compare(type, r1, c1, r2, c2, number(f.get(6)), number(f.get(7)), look));
            }
        }
    }

    private static double number(String v) {
        if (v == null) {
            throw new IllegalArgumentException("no number");
        }
        try {
            return Double.parseDouble(v);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(v, e);
        }
    }

    private String encodeMerges(Sheet s) {
        int n = s.getMergedRegionCount();
        if (n == 0) {
            return null;
        }
        int rowsNeeded = 0;
        int colsNeeded = 0;
        for (int i = 0; i < n; i++) {
            int[] m = s.getMergedRegion(i);
            rowsNeeded = Math.max(rowsNeeded, m[2] + 1);
            colsNeeded = Math.max(colsNeeded, m[3] + 1);
        }
        pad(s, true, rowsNeeded);
        pad(s, false, colsNeeded);
        List<String> rs = view(rows(s));
        List<String> cs = view(cols(s));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            int[] m = s.getMergedRegion(i);
            b.append(rs.get(m[0])).append(' ').append(rs.get(m[2])).append(' ')
                    .append(cs.get(m[1])).append(' ').append(cs.get(m[3])).append('\n');
        }
        return b.toString();
    }

    // the merges a value names; one whose rows or columns another replica deleted, or turned
    // around, or a line this version cannot read, is left out
    private void applyMerges(Sheet s, String value) {
        List<int[]> out = new ArrayList<int[]>();
        if (value != null) {
            List<String> rs = view(rows(s));
            List<String> cs = view(cols(s));
            int start = 0;
            while (start < value.length()) {
                int end = value.indexOf('\n', start);
                if (end < 0) {
                    end = value.length();
                }
                String[] f = words(value.substring(start, end), 4);
                start = end + 1;
                if (f.length == 0) {
                    continue;
                }
                int r1 = rs.indexOf(f[0]);
                int r2 = rs.indexOf(f[1]);
                int c1 = cs.indexOf(f[2]);
                int c2 = cs.indexOf(f[3]);
                if (r1 >= 0 && r2 >= r1 && c1 >= 0 && c2 >= c1) {
                    out.add(new int[] {r1, c1, r2, c2});
                }
            }
        }
        s.setMergedRegions(out);
    }

    // exactly `n` words separated by single spaces, or none
    private static String[] words(String line, int n) {
        String[] out = new String[n];
        int at = 0;
        for (int i = 0; i < n; i++) {
            int sp = line.indexOf(' ', at);
            if (i == n - 1) {
                if (sp >= 0) {
                    return new String[0];
                }
                sp = line.length();
            } else if (sp < 0) {
                return new String[0];
            }
            out[i] = line.substring(at, sp);
            at = sp + 1;
        }
        return out;
    }

    private void publishCharts(Sheet s) {
        if (applying) {
            return;
        }
        issuing = true;
        doc.beginGroup();
        try {
            putChanged(charts(s), "list", encodeCharts(s));
            publishPictures(s);
        } finally {
            doc.endGroup();
            issuing = false;
        }
    }

    // gives each picture of the sheet an id, the one it had when it is unchanged or carries
    // the same image (a move, a resize or a rename), and writes the keys that changed
    private void publishPictures(Sheet s) {
        List<SheetPicture> now = s.getPictures();
        List<SheetPicture> before = picturesSeen.get(s);
        List<String> beforeIds = pictureIds.get(s);
        if (before == null) {
            before = new ArrayList<SheetPicture>();
            beforeIds = new ArrayList<String>();
        }
        boolean[] used = new boolean[before.size()];
        String[] ids = new String[now.size()];
        for (int i = 0; i < ids.length; i++) {
            int at = indexOf(before, used, now.get(i), false);
            if (at >= 0) {
                used[at] = true;
                ids[i] = beforeIds.get(at);
            }
        }
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == null) {
                int at = indexOf(before, used, now.get(i), true);
                if (at >= 0) {
                    used[at] = true;
                    ids[i] = beforeIds.get(at);
                } else {
                    ids[i] = newId();
                }
            }
        }
        SharedMap map = pictures(s);
        for (int i = 0; i < used.length; i++) {
            if (!used[i]) {
                putChanged(map, beforeIds.get(i), null);
            }
        }
        List<String> idList = new ArrayList<String>();
        for (int i = 0; i < ids.length; i++) {
            putChanged(map, ids[i], encodePicture(s, now.get(i)));
            idList.add(ids[i]);
        }
        picturesSeen.put(s, now);
        pictureIds.put(s, idList);
    }

    // the first unused picture equal to p, or with the same image when sameImage
    private static int indexOf(List<SheetPicture> list, boolean[] used, SheetPicture p, boolean sameImage) {
        for (int i = 0; i < used.length; i++) {
            if (used[i]) {
                continue;
            }
            SheetPicture q = list.get(i);
            if (sameImage ? Arrays.equals(q.getData(), p.getData()) && same(q.getMime(), p.getMime())
                    : q.equals(p)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    // anchor row id, anchor column id, rows, columns, type, then the name on a line of its
    // own and the bytes on the last
    private String encodePicture(Sheet s, SheetPicture p) {
        pad(s, true, p.getRow() + 1);
        pad(s, false, p.getColumn() + 1);
        String name = p.getName() == null ? "" : p.getName().replace('\n', ' ').replace('\r', ' ');
        String mime = p.getMime() == null ? "-" : p.getMime().replace(' ', '_').replace('\n', '_');
        return view(rows(s)).get(p.getRow()) + " " + view(cols(s)).get(p.getColumn()) + " " + p.getRows() + " "
                + p.getColumns() + " " + mime + "\n" + name + "\n" + Base64.encodeNoNewline(p.getData());
    }

    private static SheetPicture decodePicture(String v, List<String> rs, List<String> cs) {
        int nl = v.indexOf('\n');
        int nl2 = nl < 0 ? -1 : v.indexOf('\n', nl + 1);
        if (nl2 < 0) {
            return null;
        }
        String head = v.substring(0, nl);
        String[] f = new String[5];
        int at = 0;
        for (int i = 0; i < 5; i++) {
            int sp = head.indexOf(' ', at);
            int end = i == 4 ? head.length() : sp;
            if (end < 0) {
                return null;
            }
            f[i] = head.substring(at, end);
            at = end + 1;
        }
        int row = rs.indexOf(f[0]);
        int col = cs.indexOf(f[1]);
        if (row < 0 || col < 0) {
            return null;
        }
        try {
            int rows = Integer.parseInt(f[2]);
            int cols = Integer.parseInt(f[3]);
            byte[] data = Base64.decode(v.substring(nl2 + 1).getBytes(StandardCharsets.UTF_8));
            if (rows < 1 || cols < 1 || data == null) {
                return null;
            }
            SheetPicture p = new SheetPicture(data, "-".equals(f[4]) ? null : f[4], row, col, rows, cols);
            String name = v.substring(nl + 1, nl2);
            return name.length() == 0 ? p : p.withName(name);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // the pictures the map holds, ordered by id so every replica stacks them alike; one whose
    // anchor row or column was deleted on another replica is left out
    private void applyPictures(Sheet s) {
        SharedMap map = pictures(s);
        List<String> keys = new ArrayList<String>(map.keys());
        Collections.sort(keys);
        List<String> rs = view(rows(s));
        List<String> cs = view(cols(s));
        List<SheetPicture> out = new ArrayList<SheetPicture>();
        List<String> ids = new ArrayList<String>();
        for (String k : keys) {
            String v = map.get(k);
            SheetPicture p = v == null ? null : decodePicture(v, rs, cs);
            if (p != null) {
                out.add(p);
                ids.add(k);
            }
        }
        s.setPictures(out);
        picturesSeen.put(s, s.getPictures());
        pictureIds.put(s, ids);
    }

    // one line a chart: type, then the ids of first row, last row, anchor row, first column,
    // last column, anchor column, then the size, then the title (the rest of the line)
    private String encodeCharts(Sheet s) {
        List<SheetChart> list = s.getCharts();
        if (list.isEmpty()) {
            return null;
        }
        int rowsNeeded = 0;
        int colsNeeded = 0;
        for (SheetChart c : list) {
            rowsNeeded = Math.max(rowsNeeded, Math.max(c.getLastRow(), c.getRow()) + 1);
            colsNeeded = Math.max(colsNeeded, Math.max(c.getLastColumn(), c.getColumn()) + 1);
        }
        pad(s, true, rowsNeeded);
        pad(s, false, colsNeeded);
        List<String> rs = view(rows(s));
        List<String> cs = view(cols(s));
        StringBuilder b = new StringBuilder();
        for (SheetChart c : list) {
            b.append(packType(c)).append(' ').append(rs.get(c.getFirstRow())).append(' ')
                    .append(rs.get(c.getLastRow())).append(' ').append(rs.get(c.getRow())).append(' ')
                    .append(cs.get(c.getFirstColumn())).append(' ').append(cs.get(c.getLastColumn())).append(' ')
                    .append(cs.get(c.getColumn())).append(' ').append(c.getRows()).append(' ')
                    .append(c.getColumns()).append(' ');
            String t = c.getTitle();
            if (t != null) {
                b.append(t.replace('\n', ' ').replace('\r', ' '));
            }
            b.append('\n');
        }
        return b.toString();
    }

    // the charts a value names; a chart whose row or column was deleted on another replica,
    // or a line this version cannot read, is left out
    private void applyCharts(Sheet s, String value) {
        List<SheetChart> out = new ArrayList<SheetChart>();
        if (value != null) {
            List<String> rs = view(rows(s));
            List<String> cs = view(cols(s));
            int start = 0;
            while (start < value.length()) {
                int end = value.indexOf('\n', start);
                if (end < 0) {
                    end = value.length();
                }
                SheetChart c = decodeChart(value.substring(start, end), rs, cs);
                if (c != null) {
                    out.add(c);
                }
                start = end + 1;
            }
        }
        s.setCharts(out);
    }

    // a chart's kind and options as one number: the kind in the low four bits, then the
    // grouping, the trendline, its period, the data labels and a hidden legend (a set bit,
    // so a replica that predates the option reads every chart with its legend). A chart of the first five
    // kinds with no options is its kind alone, as replicas before the options wrote it.
    private static int packType(SheetChart c) {
        int period = c.getTrendline() == SheetChart.TREND_NONE ? 0 : c.getTrendPeriod();
        return c.getType() | c.getGrouping() << 4 | c.getTrendline() << 6 | period << 8
                | (c.isDataLabels() ? 0x10000 : 0) | (c.isLegend() ? 0 : 0x20000)
                | (c.isSecondaryAxis() ? 0x40000 : 0);
    }

    private static SheetChart decodeChart(String line, List<String> rs, List<String> cs) {
        String[] f = new String[9];
        int at = 0;
        for (int i = 0; i < 9; i++) {
            int sp = line.indexOf(' ', at);
            if (sp < 0) {
                return null;
            }
            f[i] = line.substring(at, sp);
            at = sp + 1;
        }
        int fr = rs.indexOf(f[1]);
        int lr = rs.indexOf(f[2]);
        int ar = rs.indexOf(f[3]);
        int fc = cs.indexOf(f[4]);
        int lc = cs.indexOf(f[5]);
        int ac = cs.indexOf(f[6]);
        if (fr < 0 || lr < fr || ar < 0 || fc < 0 || lc < fc || ac < 0) {
            return null;
        }
        try {
            int packed = Integer.parseInt(f[0]);
            int type = packed & 15;
            int grouping = (packed >> 4) & 3;
            int trend = (packed >> 6) & 3;
            int period = (packed >> 8) & 255;
            int rows = Integer.parseInt(f[7]);
            int cols = Integer.parseInt(f[8]);
            if (packed < 0 || type > SheetChart.COMBO || grouping > SheetChart.PERCENT_STACKED || rows < 1
                    || cols < 1) {
                return null;
            }
            String title = line.substring(at);
            return new SheetChart(type, fr, fc, lr, lc).withPlace(ar, ac, rows, cols)
                    .withTitle(title.length() == 0 ? null : title).withGrouping(grouping)
                    .withTrendline(trend, Math.max(2, period)).withDataLabels((packed & 0x10000) != 0)
                    .withLegend((packed & 0x20000) == 0).withSecondaryAxis((packed & 0x40000) != 0);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private SharedList rows(Sheet s) {
        return doc.getList(prefix + id(s) + "/rows");
    }

    private SharedList cols(Sheet s) {
        return doc.getList(prefix + id(s) + "/cols");
    }

    private SharedMap cells(Sheet s) {
        return doc.getMap(prefix + id(s) + "/cells");
    }

    private SharedMap styles(Sheet s) {
        return doc.getMap(prefix + id(s) + "/styles");
    }

    private String newId() {
        nextId++;
        return doc.getReplica() + "." + nextId;
    }

    /// The highest padded number each replica has handed out, one key per replica and axis
    /// (`rows.<replica>`), so no two replicas ever write one key.
    private SharedMap padded(Sheet s) {
        return doc.getMap(prefix + id(s) + "/padded");
    }

    /// Extends the rows (or columns) to `size` as the sheet sees them. A padded row is named
    /// by its place among the padded rows, `#0`, `#1`, ..., and not by this replica: two
    /// people who both type below the last row while apart then add the same rows, which
    /// `view` counts once. With an id of each replica's own, each added rows the other did
    /// not have, and a value typed on one landed on a row missing from the other.
    ///
    /// A number is never handed out twice, even after its row is deleted: an edit made on the
    /// deleted row by a replica that had not heard of the delete can still arrive, keyed to
    /// that id, and would come back on the new row on one replica only. So numbering continues
    /// past the highest number any replica has recorded in `padded`, not merely past the ones
    /// still in the list.
    private void pad(Sheet s, boolean rowsAxis, int size) {
        SharedList ids = rowsAxis ? rows(s) : cols(s);
        List<String> v = view(ids);
        if (v.size() >= size) {
            return;
        }
        String axis = rowsAxis ? "rows." : "cols.";
        SharedMap marks = padded(s);
        int next = 0;
        for (String id : v) {
            next = Math.max(next, padNumber(id) + 1);
        }
        for (String key : marks.keys()) {
            if (key.startsWith(axis)) {
                next = Math.max(next, padNumber("#" + marks.get(key)) + 1);
            }
        }
        for (int have = v.size(); have < size; have++) {
            ids.add("#" + next);
            next++;
        }
        marks.put(axis + doc.getReplica(), String.valueOf(next - 1));
    }

    /// The number of a padded id, or -1 for any other id.
    private static int padNumber(String id) {
        if (id.length() < 2 || id.charAt(0) != '#') {
            return -1;
        }
        int n = 0;
        for (int i = 1; i < id.length(); i++) {
            char ch = id.charAt(i);
            if (ch < '0' || ch > '9' || n > 100000000) {
                return -1;
            }
            n = n * 10 + (ch - '0');
        }
        return n;
    }

    /// The ids as the sheet sees them: each one once, where it first occurs. Rows two
    /// replicas padded while apart are in the merged list twice, and the second copy is the
    /// same row, not another.
    private static List<String> view(SharedList ids) {
        List<String> raw = ids.toList();
        List<String> out = new ArrayList<String>(raw.size());
        Set<String> seen = new HashSet<String>();
        for (String id : raw) {
            if (seen.add(id)) {
                out.add(id);
            }
        }
        return out;
    }

    /// How many rows of the sheet come before raw position `end` of the list, not counting
    /// `skip`.
    private static int rowsBefore(List<String> raw, int end, String skip) {
        Set<String> seen = new HashSet<String>();
        int n = 0;
        for (int i = 0; i < end; i++) {
            String id = raw.get(i);
            if (!id.equals(skip) && seen.add(id)) {
                n++;
            }
        }
        return n;
    }

    /// The raw position of the sheet's row `row`, or the end of the list past the last row.
    private static int rawIndex(SharedList ids, int row) {
        List<String> raw = ids.toList();
        Set<String> seen = new HashSet<String>();
        int n = 0;
        for (int i = 0; i < raw.size(); i++) {
            if (seen.add(raw.get(i))) {
                if (n == row) {
                    return i;
                }
                n++;
            }
        }
        return raw.size();
    }

    /// Removes every copy of `id` from the list.
    private static void removeAll(SharedList ids, String id) {
        for (int i = ids.size() - 1; i >= 0; i--) {
            if (id.equals(ids.get(i))) {
                ids.remove(i, 1);
            }
        }
    }

    /// Drops the cells and styles of a deleted row or column.
    private void forget(Sheet s, String id, boolean row) {
        if (!row) {
            widths(s).remove(id);
        }
        SharedMap[] maps = {cells(s), styles(s)};
        for (SharedMap map : maps) {
            for (String key : new ArrayList<String>(map.keys())) {
                int colon = key.indexOf(':');
                if (colon >= 0 && id.equals(row ? key.substring(0, colon) : key.substring(colon + 1))) {
                    map.remove(key);
                }
            }
        }
    }

    @Override
    public void seed() {
        issuing = true;
        doc.beginGroup();
        try {
            List<String> ids = new ArrayList<String>();
            for (int i = 0; i < workbook.getSheetCount(); i++) {
                Sheet s = workbook.getSheet(i);
                ids.add(id(s));
                putChanged(sheetNames(), id(s), s.getName());
                loaded.add(id(s));
            }
            order(ids);
            for (int i = 0; i < workbook.getSheetCount(); i++) {
                Sheet s = workbook.getSheet(i);
                // the cells there are, not the empty page the grid shows
                int rowCount = s.getUsedRowCount();
                int colCount = s.getUsedColumnCount();
                pad(s, true, rowCount);
                pad(s, false, colCount);
                List<String> rs = view(rows(s));
                List<String> cs = view(cols(s));
                for (int r = 0; r < rowCount; r++) {
                    for (int c = 0; c < colCount; c++) {
                        String key = rs.get(r) + ":" + cs.get(c);
                        String v = encode(s, r, c);
                        if (v != null) {
                            cells(s).put(key, v);
                        }
                        String look = encodeStyle(s.getCellStyle(r, c));
                        if (look != null) {
                            styles(s).put(key, look);
                        }
                    }
                }
            }
            for (int i = 0; i < workbook.getSheetCount(); i++) {
                Sheet s = workbook.getSheet(i);
                putChanged(charts(s), "list", encodeCharts(s));
                publishPictures(s);
                putChanged(charts(s), MERGES, encodeMerges(s));
                putChanged(charts(s), HIDDEN, encodeHidden(s));
                putChanged(charts(s), RULES, encodeRules(s));
                int extent = s.getWidthExtent();
                if (extent > 0) {
                    pad(s, false, extent);
                    List<String> cs = view(cols(s));
                    for (int c = 0; c < extent; c++) {
                        putChanged(widths(s), cs.get(c), encodeWidth(s.getColumnWidth(c)));
                    }
                }
            }
        } finally {
            doc.endGroup();
            issuing = false;
        }
        comments.seed();
        doc.clearHistory();
    }

    @Override
    public void load() {
        reconcileSheets();
        for (int i = 0; i < workbook.getSheetCount(); i++) {
            loadSheet(workbook.getSheet(i));
        }
        comments.load();
    }

    // takes everything the document has for a sheet, in place of what the sheet had
    private void loadSheet(Sheet s) {
        loaded.add(id(s));
        applying = true;
        try {
            for (int r = s.getUsedRowCount() - 1; r >= 0; r--) {
                for (int c = s.getUsedColumnCount() - 1; c >= 0; c--) {
                    if (s.getCellFormula(r, c) != null || s.getCellValue(r, c) != null) {
                        s.setCellValue(r, c, null);
                    }
                    s.setCellStyle(r, c, null);
                }
            }
            List<String> rs = view(rows(s));
            List<String> cs = view(cols(s));
            SharedMap map = cells(s);
            for (String key : map.keys()) {
                applyCell(s, rs, cs, key, map.get(key));
            }
            SharedMap looks = styles(s);
            for (String key : looks.keys()) {
                applyStyle(s, rs, cs, key, looks.get(key));
            }
            applyCharts(s, charts(s).get("list"));
            applyPictures(s);
            applyMerges(s, charts(s).get(MERGES));
            applyHidden(s, charts(s).get(HIDDEN));
            applyRules(s, charts(s).get(RULES));
            for (int c = s.getWidthExtent() - 1; c >= 0; c--) {
                s.setColumnWidth(c, 0);
            }
            SharedMap sizes = widths(s);
            for (String id : sizes.keys()) {
                applyWidth(s, cs, id, sizes.get(id));
            }
        } finally {
            applying = false;
        }
    }

    @Override
    public void detach() {
        comments.detach();
        workbook.removeWorkbookListener(mirror);
        workbook.removeChartListener(chartMirror);
        workbook.removeLayoutListener(widthMirror);
        doc.removeListener(listener);
    }

    /// A cell's content as the map stores it: `=formula`, `n<number>`, `b<boolean>`,
    /// `d<epoch millis>`, `e<error>` or `s<text>`; null for an empty cell.
    static String encode(Sheet s, int r, int c) {
        String f = s.getCellFormula(r, c);
        if (f != null) {
            return "=" + FormulaRefs.toRelative(f.startsWith("=") ? f.substring(1) : f, r, c);
        }
        Object v = s.getCellValue(r, c);
        if (v == null) {
            return null;
        }
        if (v instanceof Number) {
            return "n" + ((Number) v).doubleValue();
        }
        if (v instanceof Boolean) {
            return "b" + v;
        }
        if (v instanceof Date) {
            return "d" + ((Date) v).getTime();
        }
        if (v instanceof CellError) {
            return "e" + v;
        }
        return "s" + v;
    }

    /// A style as the map stores it: `flags,text colour,fill colour,alignment,vertical
    /// alignment`, the flags being bold 1, italic 2, underline 4, strikethrough 8 and wrap 16,
    /// then `,font size,borders,font name` when any of those is set; null for the plain style.
    ///
    /// #### Parameters
    ///
    /// - `st`: the style
    ///
    /// #### Returns
    ///
    /// the stored form, or null
    public static String encodeStyle(CellStyle st) {
        if (st == null || st.isDefault()) {
            return null;
        }
        int flags = (st.isBold() ? 1 : 0) | (st.isItalic() ? 2 : 0) | (st.isUnderline() ? 4 : 0)
                | (st.isStrikethrough() ? 8 : 0) | (st.isWrap() ? 16 : 0);
        String out = flags + "," + st.getTextColor() + "," + st.getFillColor() + "," + st.getAlignment() + ","
                + st.getVerticalAlignment();
        if (st.getFontSize() == 0 && st.getBorders() == 0 && st.getFontName() == null && st.getRotation() == 0) {
            // the five fields a style had before fonts and borders, which every replica reads
            return out;
        }
        // the font's name last: it is the one field that may hold a comma
        // a turned text's angle rides on the borders field as "sides:degrees", so a style
        // without one is stored exactly as before
        String sides = st.getRotation() == 0 ? String.valueOf(st.getBorders()) : st.getBorders() + ":" + st.getRotation();
        return out + "," + st.getFontSize() + "," + sides + "," + (st.getFontName() == null ? "" : st.getFontName());
    }

    /// The style `encodeStyle` wrote; the plain style for null or anything unreadable.
    ///
    /// #### Parameters
    ///
    /// - `v`: the stored form
    ///
    /// #### Returns
    ///
    /// the style
    public static CellStyle decodeStyle(String v) {
        if (v == null) {
            return CellStyle.DEFAULT;
        }
        String[] p = new String[8];
        int at = 0;
        for (int i = 0; i < 7; i++) {
            int comma = v.indexOf(',', at);
            if (comma < 0) {
                p[i] = v.substring(at);
                at = -1;
                break;
            }
            p[i] = v.substring(at, comma);
            at = comma + 1;
        }
        if (at >= 0) {
            p[7] = v.substring(at);
        }
        if (p[4] == null || p[5] != null && p[7] == null) {
            return CellStyle.DEFAULT;
        }
        try {
            int flags = Integer.parseInt(p[0]);
            CellStyle st = CellStyle.DEFAULT.withBold((flags & 1) != 0).withItalic((flags & 2) != 0)
                    .withUnderline((flags & 4) != 0).withStrikethrough((flags & 8) != 0).withWrap((flags & 16) != 0)
                    .withTextColor(Integer.parseInt(p[1])).withFillColor(Integer.parseInt(p[2]))
                    .withAlignment(Integer.parseInt(p[3])).withVerticalAlignment(Integer.parseInt(p[4]));
            if (p[7] != null) {
                int colon = p[6].indexOf(':');
                String sides = colon < 0 ? p[6] : p[6].substring(0, colon);
                st = st.withFontSize(Integer.parseInt(p[5])).withBorders(Integer.parseInt(sides))
                        .withFontName(p[7].length() == 0 ? null : p[7]);
                if (colon >= 0) {
                    st = st.withRotation(Integer.parseInt(p[6].substring(colon + 1)));
                }
            }
            return st;
        } catch (NumberFormatException e) {
            return CellStyle.DEFAULT;
        }
    }

    static void decode(Sheet s, int r, int c, String v) {
        if (v == null || v.length() == 0) {
            s.setCellValue(r, c, null);
            return;
        }
        String rest = v.substring(1);
        switch (v.charAt(0)) {
            case '=':
                s.setCellFormula(r, c, "=" + FormulaRefs.toA1(rest, r, c));
                break;
            case 'n':
                s.setCellValue(r, c, Double.valueOf(rest));
                break;
            case 'b':
                s.setCellValue(r, c, Boolean.valueOf("true".equals(rest)));
                break;
            case 'd':
                s.setCellValue(r, c, new Date(Long.parseLong(rest)));
                break;
            case 'e':
                s.setCellValue(r, c, CellError.valueOf(rest));
                break;
            default:
                s.setCellValue(r, c, rest);
                break;
        }
    }

    private void applyCell(Sheet s, String key, String value) {
        applyCell(s, view(rows(s)), view(cols(s)), key, value);
    }

    private void applyCell(Sheet s, List<String> rs, List<String> cs, String key, String value) {
        int colon = key.indexOf(':');
        if (colon < 0) {
            return;
        }
        int r = rs.indexOf(key.substring(0, colon));
        int c = cs.indexOf(key.substring(colon + 1));
        if (r >= 0 && c >= 0) {
            decode(s, r, c, value != null && value.startsWith("=") ? currentNames(value) : value);
        }
    }

    private void applyStyle(Sheet s, String key, String value) {
        applyStyle(s, view(rows(s)), view(cols(s)), key, value);
    }

    private void applyStyle(Sheet s, List<String> rs, List<String> cs, String key, String value) {
        int colon = key.indexOf(':');
        if (colon < 0) {
            return;
        }
        int r = rs.indexOf(key.substring(0, colon));
        int c = cs.indexOf(key.substring(colon + 1));
        if (r >= 0 && c >= 0) {
            s.setCellStyle(r, c, decodeStyle(value));
        }
    }

    private Sheet sheetFor(SharedObject o) {
        String name = o.getName();
        if (!name.startsWith(prefix)) {
            return null;
        }
        int slash = name.lastIndexOf('/');
        if (slash <= prefix.length()) {
            return null;
        }
        return byId.get(name.substring(prefix.length(), slash));
    }

    private void register(Sheet s, String id) {
        byId.put(id, s);
        idOf.put(s, id);
    }

    private String id(Sheet s) {
        String id = idOf.get(s);
        return id == null ? s.getName() : id;
    }

    /// The workbook's sheets, by id, each to its current name; last writer wins.
    private SharedMap sheetNames() {
        return doc.getMap(prefix + "sheets");
    }

    /// The order of the sheets, by id. A move is a removal and an insert, so two people
    /// moving one sheet at once may leave it twice; the first copy is where it is.
    private SharedList sheetOrder() {
        return doc.getList(prefix + "sheetOrder");
    }

    private static List<String> firstCopies(List<String> raw) {
        List<String> out = new ArrayList<String>();
        for (String id : raw) {
            if (!out.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    // a sheet was added, removed, renamed or moved here: the shared list says so
    private void publishSheets() {
        if (applying) {
            return;
        }
        issuing = true;
        doc.beginGroup();
        try {
            SharedMap names = sheetNames();
            List<String> want = new ArrayList<String>();
            for (int i = 0; i < workbook.getSheetCount(); i++) {
                Sheet sh = workbook.getSheet(i);
                String id = idOf.get(sh);
                if (id == null) {
                    id = newId();
                    register(sh, id);
                }
                want.add(id);
                String was = names.get(id);
                if (was != null && !was.equals(sh.getName())) {
                    formerNames.put(was, id);
                }
                putChanged(names, id, sh.getName());
            }
            for (String id : new ArrayList<String>(byId.keySet())) {
                if (!want.contains(id)) {
                    idOf.remove(byId.remove(id));
                    names.remove(id);
                }
            }
            order(want);
            // validation rules and conditional formats announce themselves as a sheets change
            for (int i = 0; i < workbook.getSheetCount(); i++) {
                Sheet sh = workbook.getSheet(i);
                putChanged(charts(sh), RULES, encodeRules(sh));
            }
        } finally {
            doc.endGroup();
            issuing = false;
        }
    }

    // makes the shared order read `want`, touching only what differs
    private void order(List<String> want) {
        SharedList order = sheetOrder();
        List<String> raw = order.toList();
        for (int i = raw.size() - 1; i >= 0; i--) {
            if (!want.contains(raw.get(i)) || raw.indexOf(raw.get(i)) < i) {
                order.remove(i, 1);
            }
        }
        for (int k = 0; k < want.size(); k++) {
            raw = order.toList();
            if (k < raw.size() && raw.get(k).equals(want.get(k))) {
                continue;
            }
            int at = raw.indexOf(want.get(k));
            if (at < 0) {
                order.insert(k, want.get(k));
            } else {
                order.move(at, k);
            }
        }
    }

    // The shared list of sheets changed: this workbook takes the sheets, names and order it
    // says. Names are settled from the shared list alone, in its order, so every replica
    // arrives at the same ones even when two people gave two sheets one name at once.
    private void reconcileSheets() {
        SharedMap names = sheetNames();
        List<String> want = new ArrayList<String>();
        for (String id : firstCopies(sheetOrder().toList())) {
            if (names.get(id) != null) {
                want.add(id);
            }
        }
        if (want.isEmpty()) {
            // a document from before sheets were shared, or one being seeded
            return;
        }
        applying = true;
        try {
            for (int i = workbook.getSheetCount() - 1; i >= 0 && workbook.getSheetCount() > 1; i--) {
                Sheet sh = workbook.getSheet(i);
                String id = id(sh);
                if (!want.contains(id)) {
                    idOf.remove(sh);
                    byId.remove(id);
                    workbook.removeSheet(i);
                }
            }
            List<String> targets = new ArrayList<String>();
            Set<String> taken = new HashSet<String>();
            for (String id : want) {
                String n = names.get(id);
                String t = n;
                for (int k = 2; taken.contains(fold(t)); k++) {
                    t = n + " (" + k + ")";
                }
                taken.add(fold(t));
                targets.add(t);
            }
            for (int k = 0; k < want.size(); k++) {
                String id = want.get(k);
                if (!byId.containsKey(id)) {
                    String t = targets.get(k);
                    Sheet sh = workbook.addSheet(workbook.getSheet(t) == null ? t : "~" + id);
                    register(sh, id);
                }
            }
            // two sheets may trade names: everything that is renamed passes through a name no
            // sheet has first
            List<Sheet> moving = new ArrayList<Sheet>();
            for (int k = 0; k < want.size(); k++) {
                Sheet sh = byId.get(want.get(k));
                if (!sh.getName().equals(targets.get(k))) {
                    formerNames.put(sh.getName(), want.get(k));
                    workbook.renameSheet(indexOf(sh), "~" + want.get(k));
                    moving.add(sh);
                }
            }
            for (int k = 0; k < want.size(); k++) {
                Sheet sh = byId.get(want.get(k));
                if (moving.contains(sh)) {
                    workbook.renameSheet(indexOf(sh), targets.get(k));
                }
            }
            for (int k = 0; k < want.size(); k++) {
                int at = indexOf(byId.get(want.get(k)));
                if (at != k && at >= 0 && k < workbook.getSheetCount()) {
                    workbook.moveSheet(at, k);
                }
            }
        } finally {
            applying = false;
        }
        for (String id : want) {
            if (!loaded.contains(id)) {
                loadSheet(byId.get(id));
            }
        }
    }

    private final Set<String> loaded = new HashSet<String>();

    private int indexOf(Sheet sh) {
        for (int i = 0; i < workbook.getSheetCount(); i++) {
            if (workbook.getSheet(i) == sh) { //NOPMD CompareObjectsWithEquals - identity
                return i;
            }
        }
        return -1;
    }

    private static String fold(String name) {
        StringBuilder b = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            b.append(c >= 'a' && c <= 'z' ? (char) (c - 32) : c);
        }
        return b.toString();
    }

    // A formula from a replica that had not yet seen a rename names the sheet as it was: it is
    // pointed at the sheet that name belonged to.
    String currentNames(String formula) {
        if (formerNames.isEmpty() || formula.indexOf('!') < 0) {
            return formula;
        }
        String out = formula;
        for (java.util.Map.Entry<String, String> e : formerNames.entrySet()) {
            Sheet sh = byId.get(e.getValue());
            if (sh == null || sh.getName().equalsIgnoreCase(e.getKey()) || workbook.getSheet(e.getKey()) != null) {
                continue;
            }
            out = replaceSheetName(out, e.getKey(), sh.getName());
        }
        return out;
    }

    static String replaceSheetName(String formula, String old, String name) {
        String quotedOld = "'" + old.replace("'", "''") + "'!";
        String plainOld = old + "!";
        String replacement = plainName(name) ? name + "!" : "'" + name.replace("'", "''") + "'!";
        StringBuilder b = new StringBuilder();
        boolean inString = false;
        int i = 0;
        while (i < formula.length()) {
            char c = formula.charAt(i);
            if (c == '"') {
                inString = !inString;
            } else if (!inString && (i == 0 || !partOfName(formula.charAt(i - 1)))) {
                if (formula.regionMatches(true, i, quotedOld, 0, quotedOld.length())) {
                    b.append(replacement);
                    i += quotedOld.length();
                    continue;
                }
                if (formula.regionMatches(true, i, plainOld, 0, plainOld.length())) {
                    b.append(replacement);
                    i += plainOld.length();
                    continue;
                }
            }
            b.append(c);
            i++;
        }
        return b.toString();
    }

    private static boolean partOfName(char c) {
        return c == '_' || c == '.' || c == '\'' || Character.isLetterOrDigit(c);
    }

    private static boolean plainName(String name) {
        if (name.length() == 0 || Character.isDigit(name.charAt(0))) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(c == '_' || c == '.' || c < 128 && Character.isLetterOrDigit(c))) {
                return false;
            }
        }
        return true;
    }

    /// Re-applies every cell of a row or column that just arrived; a cell's entry can
    /// arrive before the row it names.
    private void applyLine(Sheet s, String id, boolean row) {
        List<String> rs = view(rows(s));
        List<String> cs = view(cols(s));
        SharedMap map = cells(s);
        for (String key : map.keys()) {
            int colon = key.indexOf(':');
            String part = row ? key.substring(0, colon) : key.substring(colon + 1);
            if (part.equals(id)) {
                applyCell(s, rs, cs, key, map.get(key));
            }
        }
        SharedMap looks = styles(s);
        for (String key : looks.keys()) {
            int colon = key.indexOf(':');
            String part = row ? key.substring(0, colon) : key.substring(colon + 1);
            if (part.equals(id)) {
                applyStyle(s, rs, cs, key, looks.get(key));
            }
        }        if (!row) {
            String w = widths(s).get(id);
            if (w != null) {
                applyWidth(s, cs, id, w);
            }
        }
        // a chart can name the row before the row arrives, and was left out then
        String list = charts(s).get("list");
        if (list != null && !list.equals(encodeCharts(s))) {
            applyCharts(s, list);
        }
        // as can a picture
        if (pictures(s).keys().size() != s.getPictures().size()) {
            applyPictures(s);
        }
        String merged = charts(s).get(MERGES);
        if (merged != null && !merged.equals(encodeMerges(s))) {
            applyMerges(s, merged);
        }
        String hidden = charts(s).get(HIDDEN);
        if (hidden != null && !hidden.equals(encodeHidden(s))) {
            applyHidden(s, hidden);
        }
        String rules = charts(s).get(RULES);
        if (rules != null && !rules.equals(encodeRules(s))) {
            applyRules(s, rules);
        }
    }

    /// Puts `value` under `key`, or removes the entry for null, when the map holds something
    /// else. A style edit and a value edit both arrive here as an edit of the cell; writing the
    /// attribute that did not change would overwrite a concurrent edit of it elsewhere.
    private static void putChanged(SharedMap map, String key, String value) {
        String now = map.get(key);
        if (value == null ? now == null : value.equals(now)) {
            return;
        }
        if (value == null) {
            map.remove(key);
        } else {
            map.put(key, value);
        }
    }

    /// Model edits into operations.
    private final class Mirror implements WorkbookListener {
        @Override
        public void cellEdited(Sheet sheet, int row, int column) {
            if (applying) {
                return;
            }
            issuing = true;
            try {
                SharedList rs = rows(sheet);
                SharedList cs = cols(sheet);
                doc.beginGroup();
                try {
                    pad(sheet, true, row + 1);
                    pad(sheet, false, column + 1);
                    String key = view(rs).get(row) + ":" + view(cs).get(column);
                    putChanged(cells(sheet), key, encode(sheet, row, column));
                    putChanged(styles(sheet), key, encodeStyle(sheet.getCellStyle(row, column)));
                } finally {
                    doc.endGroup();
                }
            } finally {
                issuing = false;
            }
        }

        @Override
        public void structureChanged(Sheet sheet, boolean rowsChanged, int at, int delta) {
            if (applying) {
                return;
            }
            issuing = true;
            try {
                SharedList ids = rowsChanged ? rows(sheet) : cols(sheet);
                if (delta > 0) {
                    pad(sheet, rowsChanged, at);
                    int raw = rawIndex(ids, at);
                    for (int i = 0; i < delta; i++) {
                        ids.insert(raw + i, newId());
                    }
                } else {
                    List<String> v = view(ids);
                    for (int i = Math.min(at - delta, v.size()) - 1; i >= at; i--) {
                        removeAll(ids, v.get(i));
                        forget(sheet, v.get(i), rowsChanged);
                    }
                }
                // the sheet moved its pictures before the ids above changed, so what the
                // chart listener published then named the old rows; name the right ones now
                List<SheetPicture> seen = picturesSeen.get(sheet);
                if (seen != null && !seen.isEmpty() || !sheet.getPictures().isEmpty()) {
                    publishPictures(sheet);
                }
            } finally {
                issuing = false;
            }
        }
    }

    /// Operations this replica did not issue from the model, into the model.
    private final class Listener extends CollabAdapter {
        @Override
        public void inserted(SharedObject object, int index, String value, boolean remote) {
            if (sheetList(object)) {
                return;
            }
            Sheet s = issuing ? null : sheetFor(object);
            if (s == null) {
                return;
            }
            if (!(object instanceof SharedList)) {
                return;
            }
            boolean row = object.getName().endsWith("/rows");
            List<String> raw = ((SharedList) object).toList();
            int first = raw.indexOf(value);
            if (first < index) {
                // a second copy of a row this replica already has (both padded it)
                return;
            }
            int at = rowsBefore(raw, index, null);
            int other = -1;
            for (int i = index + 1; i < raw.size() && other < 0; i++) {
                if (value.equals(raw.get(i))) {
                    other = i;
                }
            }
            applying = true;
            try {
                if (other >= 0) {
                    // the row was already here, further down: it moves up to its first copy
                    int was = rowsBefore(raw, other, value);
                    if (was != at) {
                        removeLine(s, row, was);
                        insertLine(s, row, at);
                        applyLine(s, value, row);
                    }
                } else {
                    insertLine(s, row, at);
                    applyLine(s, value, row);
                }
            } finally {
                applying = false;
            }
        }

        @Override
        public void deleted(SharedObject object, int index, String value, boolean remote) {
            if (sheetList(object)) {
                return;
            }
            Sheet s = issuing ? null : sheetFor(object);
            if (s == null) {
                return;
            }
            if (!(object instanceof SharedList)) {
                return;
            }
            boolean row = object.getName().endsWith("/rows");
            List<String> raw = ((SharedList) object).toList();
            int first = raw.indexOf(value);
            if (first >= 0 && first < index) {
                // a second copy went; the row is still where its first copy is
                return;
            }
            int was = rowsBefore(raw, index, null);
            applying = true;
            try {
                removeLine(s, row, was);
                if (first >= 0) {
                    // a later copy remains: the row now stands there
                    insertLine(s, row, rowsBefore(raw, first, null));
                    applyLine(s, value, row);
                }
            } finally {
                applying = false;
            }
        }

        // the shared list of sheets or their names: settled as a whole
        private boolean sheetList(SharedObject object) {
            String n = object.getName();
            if (!n.equals(prefix + "sheets") && !n.equals(prefix + "sheetOrder")) {
                return false;
            }
            if (!issuing && !applying) {
                reconcileSheets();
            }
            return true;
        }

        private void insertLine(Sheet s, boolean row, int at) {
            if (row) {
                s.insertRows(at, 1);
            } else {
                s.insertColumns(at, 1);
            }
        }

        private void removeLine(Sheet s, boolean row, int at) {
            if (row) {
                s.removeRows(at, 1);
            } else {
                s.removeColumns(at, 1);
            }
        }

        @Override
        public void entryChanged(SharedMap map, String key, String oldValue, String newValue, boolean remote) {
            if (sheetList(map)) {
                return;
            }
            Sheet s = issuing ? null : sheetFor(map);
            if (s == null) {
                return;
            }
            applying = true;
            try {
                if (map.getName().endsWith("/padded")) {
                    return;
                } else if (map.getName().endsWith("/charts")) {
                    if (MERGES.equals(key)) {
                        applyMerges(s, newValue);
                    } else if (HIDDEN.equals(key)) {
                        applyHidden(s, newValue);
                    } else if (RULES.equals(key)) {
                        applyRules(s, newValue);
                    } else {
                        applyCharts(s, newValue);
                    }
                } else if (map.getName().endsWith("/pictures")) {
                    applyPictures(s);
                } else if (map.getName().endsWith("/widths")) {
                    applyWidth(s, view(cols(s)), key, newValue);
                } else if (map.getName().endsWith("/styles")) {
                    applyStyle(s, key, newValue);
                } else {
                    applyCell(s, key, newValue);
                }
            } finally {
                applying = false;
            }
        }
    }
}
