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
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.Table;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// The Table tab's drawing tools and custom styles: drawing a line through a cell, erasing
/// the line between two cells, painting cell borders, flipping the column direction, and
/// creating, changing and deleting a named table style with its own fills.
final class DocTableTools {
    private static final String TABLE = "Table";
    private static final String NO_TABLE = "Put the cursor in a table first";
    private static final int[] DEFAULT_FILLS = {0xbdd6ee, 0xdeeaf6, -1};

    private final DocumentView view;

    DocTableTools(DocumentView view) {
        this.view = view;
    }

    private DocumentModel model() {
        return view.getModel();
    }

    private Document doc() {
        return model().getDocument();
    }

    private DocWalk.Place place() {
        DocWalk.Place p = DocWalk.place(doc(), view.getCaret());
        return p != null && p.inTable() && doc().blocks.get(p.block) instanceof Table ? p : null;
    }

    private static void report(String error) {
        if (error != null) {
            Ask.tell("Table", error);
        }
    }

    private interface Edit {
        String apply(String value);
    }

    private OfficeCommand asking(String id, String group, String label, char icon, final String hint,
            final Edit e) {
        return new OfficeCommand(id, TABLE, group, label, icon, a -> {
            String v = Ask.value(label, hint, "");
            if (v != null) {
                report(e.apply(v));
            }
        }).arg(hint, v -> e.apply(v));
    }

    void register(CommandSet set) {
        set.add(asking("table.draw", "Draw", "Draw table", FontImage.MATERIAL_DRAW,
                "the line to draw through the cell: vertical or horizontal", this::draw));
        set.add(asking("table.eraser", "Draw", "Eraser", FontImage.MATERIAL_AUTO_FIX_NORMAL,
                "the line to erase: right or down of the cell", this::erase));
        set.add(asking("table.borderPainter", "Borders", "Border painter", FontImage.MATERIAL_BORDER_COLOR,
                "pen width in points and color, such as 1.5 ff0000", this::paintBorder));
        set.add(new OfficeCommand("table.rtl", TABLE, "Table", "Right to left", FontImage.MATERIAL_FORMAT_TEXTDIRECTION_R_TO_L,
                a -> report(rtl(null))).on(() -> {
                    DocWalk.Place p = place();
                    return p != null && ((Table) doc().blocks.get(p.block)).rtl();
                }).arg("on or off", v -> rtl(v.trim())));
        set.add(new OfficeCommand("table.textDirection", TABLE, "Alignment", "Text direction",
                FontImage.MATERIAL_TEXT_ROTATE_VERTICAL, a -> report(cellDirection(null)))
                .arg("horizontal, down or up", v -> cellDirection(v.trim())));
        set.add(asking("table.newStyle", "Table styles", "New table style", FontImage.MATERIAL_ADD_BOX,
                "a style name, optionally followed by header, band and first column colors", this::newStyle));
        set.add(asking("table.modifyStyle", "Table styles", "Modify table style", FontImage.MATERIAL_EDIT,
                "header, band and first column colors, such as 1f4e79 deeaf6 -", this::modifyStyle));
        set.add(new OfficeCommand("table.deleteStyle", TABLE, "Table styles", "Delete table style",
                FontImage.MATERIAL_DELETE, a -> report(deleteStyle(null)))
                .arg("the style name, or blank for this table's", v -> deleteStyle(v.trim())));
    }

    /// Splits a text into words on spaces, without a regular expression.
    private static List<String> words(String s) {
        List<String> out = new ArrayList<String>();
        int start = -1;
        for (int i = 0; i <= s.length(); i++) {
            boolean space = i == s.length() || s.charAt(i) == ' ' || s.charAt(i) == ',' || s.charAt(i) == '\t';
            if (space && start >= 0) {
                out.add(s.substring(start, i));
                start = -1;
            } else if (!space && start < 0) {
                start = i;
            }
        }
        return out;
    }

    /// A color word: six hex digits with an optional `#`, or `-` for none; -2 when it is neither.
    private static int color(String w) {
        String s = w.startsWith("#") ? w.substring(1) : w;
        if ("-".equals(s) || "none".equalsIgnoreCase(s)) {
            return -1;
        }
        if (s.length() != 6) {
            return -2;
        }
        int v = 0;
        for (int i = 0; i < 6; i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) {
                return -2;
            }
            v = v * 16 + d;
        }
        return v;
    }

    /// Reads three fills from `words` starting at `from`, keeping `base` for missing ones;
    /// an empty array when a word is not a color.
    private static int[] fills(List<String> words, int from, int[] base) {
        int[] out = {base[0], base[1], base[2]};
        for (int i = 0; i < 3 && from + i < words.size(); i++) {
            int c = color(words.get(from + i));
            if (c == -2) {
                return new int[0];
            }
            out[i] = c;
        }
        return out;
    }

    private String newStyle(String value) {
        DocWalk.Place p = place();
        if (p == null) {
            return NO_TABLE;
        }
        List<String> w = words(value.trim());
        if (w.isEmpty()) {
            return "Name the style";
        }
        String name = w.get(0);
        for (String b : Table.builtInStyles()) {
            if (b.equalsIgnoreCase(name)) {
                return name + " is a built-in style";
            }
        }
        int[] f = fills(w, 1, DEFAULT_FILLS);
        if (f.length == 0) {
            return "Colors are six hex digits, or - for none";
        }
        Table t = (Table) doc().blocks.get(p.block);
        model().setBlock(p.block, t.withCustomStyle(name, f[0], f[1], f[2]));
        return null;
    }

    private String modifyStyle(String value) {
        DocWalk.Place p = place();
        if (p == null) {
            return NO_TABLE;
        }
        Table t = (Table) doc().blocks.get(p.block);
        int[] old = t.customStyleColors();
        if (old == null) {
            return "This table has no custom style; create one with New table style";
        }
        int[] f = fills(words(value.trim()), 0, old);
        if (f.length == 0) {
            return "Colors are six hex digits, or - for none";
        }
        restyle(t.style(), f);
        return null;
    }

    private String deleteStyle(String value) {
        String name = value;
        if (name == null || name.length() == 0) {
            DocWalk.Place p = place();
            if (p == null) {
                return NO_TABLE;
            }
            Table t = (Table) doc().blocks.get(p.block);
            if (t.customStyleColors() == null) {
                return "This table has no custom style";
            }
            name = t.style();
        }
        return restyle(name, null) ? null : "No table uses the custom style " + name;
    }

    /// Gives every table using the custom style `name` new fills, or removes the style when
    /// `fills` is null; false when no table used it.
    private boolean restyle(String name, int[] fills) {
        boolean any = false;
        List<Block> blocks = doc().blocks;
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            if (b instanceof Table && ((Table) b).customStyleColors() != null && name.equals(((Table) b).style())) {
                Table t = (Table) b;
                model().setBlock(i, fills == null ? t.withCustomStyle(null, -1, -1, -1)
                        : t.withCustomStyle(name, fills[0], fills[1], fills[2]));
                any = true;
            }
        }
        return any;
    }

    private String rtl(String value) {
        DocWalk.Place p = place();
        if (p == null) {
            return NO_TABLE;
        }
        Table t = (Table) doc().blocks.get(p.block);
        boolean on = value == null ? !t.rtl() : !("off".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)
                || "ltr".equalsIgnoreCase(value));
        model().setBlock(p.block, t.withRtl(on));
        return null;
    }

    /// Sets the way the current cell's text runs: horizontal, down (top to bottom) or up
    /// (bottom to top). Null steps to the next of the three.
    String cellDirection(String value) {
        DocWalk.Place p = place();
        if (p == null) {
            return NO_TABLE;
        }
        Table t = (Table) doc().blocks.get(p.block);
        Table.CellFormat f = t.cellFormat(p.row, p.column);
        int d;
        if (value == null) {
            d = (f.textDirection + 1) % 3;
        } else if ("down".equals(value) || "tbRl".equals(value)) {
            d = Table.CellFormat.TOP_TO_BOTTOM;
        } else if ("up".equals(value) || "btLr".equals(value)) {
            d = Table.CellFormat.BOTTOM_TO_TOP;
        } else if ("horizontal".equals(value) || "across".equals(value)) {
            d = Table.CellFormat.HORIZONTAL;
        } else {
            return "Say horizontal, down or up";
        }
        model().setBlock(p.block, t.withCellFormat(p.row, p.column, f.withTextDirection(d)));
        return null;
    }

    private String paintBorder(String value) {
        DocWalk.Place p = place();
        if (p == null) {
            return NO_TABLE;
        }
        List<String> w = words(value.trim());
        float width;
        try {
            width = w.isEmpty() ? 0.5f : Float.parseFloat(w.get(0));
        } catch (NumberFormatException e) {
            return "The pen width is a number of points";
        }
        if (width < 0 || width > 12) {
            return "The pen width is between 0 and 12 points";
        }
        int c = w.size() > 1 ? color(w.get(1)) : 0;
        if (c < 0) {
            return "The pen color is six hex digits";
        }
        Table t = (Table) doc().blocks.get(p.block);
        model().setBlock(p.block, t.withCellFormat(p.row, p.column, t.cellFormat(p.row, p.column).withBorder(width, c)));
        return null;
    }

    private static Table.Merge containing(List<Table.Merge> merges, int r, int c) {
        for (Table.Merge m : merges) {
            if (m.contains(r, c)) {
                return m;
            }
        }
        return null;
    }

    private static List<Block> empty(DocumentModel model) {
        List<Block> out = new ArrayList<Block>();
        out.add(new Paragraph(model.newId('p'), RichText.of("")));
        return out;
    }

    /// The anchor and size `{row, column, rows, columns}` of the cell at `r, c`.
    private static int[] box(Table t, int r, int c) {
        Table.Merge m = containing(t.merges, r, c);
        return m == null ? new int[] {r, c, 1, 1} : new int[] {m.row, m.column, m.rows, m.columns};
    }

    private String erase(String value) {
        DocWalk.Place p = place();
        if (p == null) {
            return NO_TABLE;
        }
        boolean down = value.trim().startsWith("d") || value.trim().startsWith("D");
        Table t = (Table) doc().blocks.get(p.block);
        int[] a = box(t, p.row, p.column);
        int nr = down ? a[0] + a[2] : a[0];
        int nc = down ? a[1] : a[1] + a[3];
        if (nr >= t.rows() || nc >= t.columns()) {
            return "There is no line there to erase";
        }
        int[] b = box(t, nr, nc);
        if (down ? b[1] != a[1] || b[3] != a[3] : b[0] != a[0] || b[2] != a[2]) {
            return "The cells on either side of the line are not the same size";
        }
        List<Table.Merge> merges = new ArrayList<Table.Merge>();
        for (Table.Merge m : t.merges) {
            if (!m.contains(a[0], a[1]) && !m.contains(b[0], b[1])) {
                merges.add(m);
            }
        }
        merges.add(down ? new Table.Merge(a[0], a[1], a[2] + b[2], a[3])
                : new Table.Merge(a[0], a[1], a[2], a[3] + b[3]));
        List<Block> joined = new ArrayList<Block>(t.cell(a[0], a[1]));
        for (Block x : t.cell(b[0], b[1])) {
            if (!(x instanceof Paragraph) || ((Paragraph) x).text.length() > 0) {
                joined.add(x);
            }
        }
        Table out = t.withCell(a[0], a[1], joined).withCell(b[0], b[1], empty(model())).withMerges(merges);
        model().setBlock(p.block, out);
        return null;
    }

    private String draw(String value) {
        DocWalk.Place p = place();
        if (p == null) {
            return NO_TABLE;
        }
        boolean horizontal = value.trim().startsWith("h") || value.trim().startsWith("H");
        Table t = (Table) doc().blocks.get(p.block);
        int[] a = box(t, p.row, p.column);
        if (horizontal ? a[2] > 1 : a[3] > 1) {
            return splitMerge(t, p.block, a, horizontal);
        }
        int r = a[0];
        int c = a[1];
        Table grown = horizontal ? t.insertRow(r + 1) : t.insertColumn(c + 1);
        List<Table.Merge> merges = new ArrayList<Table.Merge>();
        int lines = horizontal ? grown.columns() : grown.rows();
        List<Table.Merge> kept = new ArrayList<Table.Merge>(grown.merges);
        for (int i = 0; i < lines; i++) {
            int rr = horizontal ? r : i;
            int cc = horizontal ? i : c;
            if (rr == r && cc == c) {
                continue;
            }
            Table.Merge m = containing(kept, rr, cc);
            if (m == null) {
                merges.add(horizontal ? new Table.Merge(rr, cc, 2, 1) : new Table.Merge(rr, cc, 1, 2));
            } else if (horizontal ? m.row + m.rows - 1 == r && m.column == cc : m.column + m.columns - 1 == c
                    && m.row == rr) {
                kept.remove(m);
                merges.add(horizontal ? new Table.Merge(m.row, m.column, m.rows + 1, m.columns)
                        : new Table.Merge(m.row, m.column, m.rows, m.columns + 1));
            }
        }
        merges.addAll(kept);
        Table out = grown;
        for (int i = 0; i < lines; i++) {
            int rr = horizontal ? r + 1 : i;
            int cc = horizontal ? i : c + 1;
            out = out.withCell(rr, cc, empty(model()));
        }
        model().setBlock(p.block, out.withMerges(merges));
        return null;
    }

    /// Draws a line through a merged cell, leaving two merged (or single) cells.
    private String splitMerge(Table t, int block, int[] a, boolean horizontal) {
        List<Table.Merge> merges = new ArrayList<Table.Merge>();
        for (Table.Merge m : t.merges) {
            if (!m.contains(a[0], a[1])) {
                merges.add(m);
            }
        }
        int first = (horizontal ? a[2] : a[3]) / 2;
        int second = (horizontal ? a[2] : a[3]) - first;
        int[] one = horizontal ? new int[] {a[0], a[1], first, a[3]} : new int[] {a[0], a[1], a[2], first};
        int[] two = horizontal ? new int[] {a[0] + first, a[1], second, a[3]}
                : new int[] {a[0], a[1] + first, a[2], second};
        if (one[2] * one[3] > 1) {
            merges.add(new Table.Merge(one[0], one[1], one[2], one[3]));
        }
        if (two[2] * two[3] > 1) {
            merges.add(new Table.Merge(two[0], two[1], two[2], two[3]));
        }
        Table out = t.withCell(two[0], two[1], empty(model())).withMerges(merges);
        model().setBlock(block, out);
        return null;
    }
}
