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

package com.codename1.designimport;

import java.util.ArrayList;
import java.util.List;

/// Stage 3: reads structure out of geometry.
///
/// Designs are often flat (a PSD is a list of layers; a Sketch file is grouped for the
/// designer's convenience, not for layout), so the stage rebuilds what the designer meant:
/// a layer drawn inside a rectangle belongs to it, layers side by side form a row, rows that
/// line up form a grid, layers that overlap are layered. It then measures padding, gaps and
/// alignment, and warns about the near misses -- an edge one pixel off its neighbours, a gap
/// that differs from the others by two -- that a hand-built form would quietly get wrong.
final class StructureStage {
    static final String STAGE = "structure";
    private final ImportSession session;
    private int synthetic;

    StructureStage(ImportSession session) {
        this.session = session;
    }

    void run(DNode root) {
        excludeChrome(root);
        visit(root, 0);
    }

    /// A status bar mock at the top of a phone screen, and the home indicator at its bottom,
    /// are the device's, not the form's. Kits nest them inside their navigation and tab bars,
    /// so the whole tree is searched, not only the screen's own layers.
    private void excludeChrome(DNode root) {
        excludeChrome(root, root, 0);
    }

    private void excludeChrome(DNode root, DNode parent, int depth) {
        for (int i = 0; i < parent.children.size(); i++) {
            DNode c = parent.children.get(i);
            if (isChrome(root, c, depth)) {
                c.excluded = true;
                session.issue(STAGE, Issue.Severity.INFO, c, "chrome",
                        "\"" + c.name + "\" looks like device chrome (status bar, notch or home indicator); it is left out.",
                        "Set excluded=false on the node to keep it.");
            }
        }
        for (int i = parent.children.size() - 1; i >= 0; i--) {
            DNode c = parent.children.get(i);
            ImportSession.Override o = session.overrides.get(c.id);
            if (o != null && o.excluded != null) {
                c.excluded = o.excluded.booleanValue();
            }
            if (c.excluded) {
                parent.children.remove(i);
            } else if (depth < 4) {
                excludeChrome(root, c, depth + 1);
            }
        }
    }

    static boolean isChrome(DNode root, DNode c, int depth) {
        String n = Text.lower(c.name);
        if (Text.hasWord(n, new String[]{"status bar", "statusbar", "status-bar", "notch",
            "home indicator", "homeindicator", "home bar", "dynamic island"})) {
            return true;
        }
        String t = c.allText();
        boolean top = c.y <= root.h * 0.04 && c.h <= root.h * 0.07 && c.w >= root.w * 0.85;
        boolean clock = t.indexOf("9:41") >= 0 || t.indexOf("12:00") >= 0 || t.indexOf("10:09") >= 0;
        if (depth == 0 && top && clock) {
            return true;
        }
        // The home indicator: a thin bar about a third of the screen wide, centred, at the very
        // bottom, with nothing in it. Only on a portrait screen, where iOS draws one.
        double cx = c.x + c.w / 2 - (root.x + root.w / 2);
        return root.h > root.w * 1.5 && t.length() == 0 && c.h <= root.h * 0.012 && c.h >= 1
                && c.w >= root.w * 0.25 && c.w <= root.w * 0.45 && Math.abs(cx) <= root.w * 0.03
                && root.y + root.h - (c.y + c.h) <= root.h * 0.03;
    }

    private void visit(DNode c, int depth) {
        if (depth > 40 || c.rasterize) {
            return;
        }
        nest(c);
        sortReadingOrder(c.children);
        for (int i = 0; i < c.children.size(); i++) {
            visit(c.children.get(i), depth + 1);
        }
        if (c.children.size() > 0) {
            arrange(c);
        }
    }

    /// Moves every child that lies inside a sibling shape into the smallest such sibling.
    private void nest(DNode c) {
        List<DNode> ch = c.children;
        if (ch.size() < 2) {
            return;
        }
        boolean moved = false;
        for (int i = ch.size() - 1; i >= 0; i--) {
            DNode s = ch.get(i);
            DNode best = null;
            for (int j = 0; j < ch.size(); j++) {
                DNode p = ch.get(j);
                if (p == s || !canAdopt(p) || area(p) <= area(s) * 1.05) { // NOPMD CompareObjectsWithEquals - identity
                    continue;
                }
                if (p.contains(s, 1) && (best == null || area(p) < area(best))) {
                    best = p;
                }
            }
            if (best != null) {
                ch.remove(i);
                best.children.add(0, s);
                if (best.rasterize) {
                    best.rasterize = false;
                    best.imageBackground = true;
                }
                moved = true;
            }
        }
        if (moved) {
            for (int i = 0; i < ch.size(); i++) {
                DNode p = ch.get(i);
                if (!p.children.isEmpty()) {
                    sortReadingOrder(p.children);
                }
            }
        }
    }

    private static boolean canAdopt(DNode p) {
        if (p.text != null || p.role == DNode.Role.ICON) {
            return false;
        }
        // A plain shape (a card, a button's body), or a picture other layers sit on.
        return p.children.isEmpty() && (p.background != null || p.borderColor != null || p.rasterize)
                && p.w >= 16 && p.h >= 12;
    }

    static double area(DNode d) {
        return d.w * d.h;
    }

    static void sortReadingOrder(List<DNode> l) {
        for (int i = 1; i < l.size(); i++) {
            DNode k = l.get(i);
            int j = i - 1;
            while (j >= 0 && before(k, l.get(j))) {
                l.set(j + 1, l.get(j));
                j--;
            }
            l.set(j + 1, k);
        }
    }

    /// True when `a` reads before `b`: higher up, or on the same line and further left.
    private static boolean before(DNode a, DNode b) {
        double overlap = Math.min(a.bottom(), b.bottom()) - Math.max(a.y, b.y);
        boolean sameLine = overlap > Math.min(a.h, b.h) * 0.5;
        if (sameLine) {
            return a.x < b.x;
        }
        return a.y < b.y;
    }

    /// Chooses how a container's children are laid out and measures the spacing.
    private void arrange(DNode c) {
        List<DNode> ch = c.children;
        if (overlapping(ch)) {
            c.layout = DNode.Layout.LAYERED;
            return;
        }
        List<List<DNode>> rows = rows(ch);
        if (rows.size() == 1 && ch.size() > 1) {
            row(c);
            return;
        }
        boolean allSingle = true;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).size() > 1) {
                allSingle = false;
            }
        }
        if (!allSingle && grid(c, rows)) {
            return;
        }
        if (!allSingle) {
            // Wrap every multi-item row in a row container of its own, and a run of rows that
            // line up as a grid in a grid of its own: a 2x2 block of cards above a full width
            // button is a grid followed by the button, never two unrelated rows.
            List<DNode> rebuilt = new ArrayList<DNode>();
            for (int i = 0; i < rows.size(); i++) {
                List<DNode> r = rows.get(i);
                int end = i;
                while (end + 1 < rows.size() && rows.get(end + 1).size() > 1) {
                    end++;
                }
                DNode g = null;
                // Only a run that stands alone: rows of several items right before or after it
                // belong with it (a row of titles over a row of panels), and a grid that took
                // the panels would leave the titles over nothing.
                boolean alone = (i == 0 || rows.get(i - 1).size() == 1)
                        && (end == rows.size() - 1 || rows.get(end + 1).size() == 1);
                for (int e = end; alone && e > i && r.size() > 1 && g == null; e--) {
                    g = gridOf(c, rows.subList(i, e + 1));
                    if (g != null) {
                        rebuilt.add(g);
                        i = e;
                    }
                }
                if (g != null) {
                    continue;
                }
                if (r.size() == 1) {
                    rebuilt.add(r.get(0));
                } else {
                    DNode rowNode = union(r, c.id + "-row" + (synthetic++));
                    rowNode.children.addAll(r);
                    row(rowNode);
                    centredTitle(rowNode, c);
                    rebuilt.add(rowNode);
                }
            }
            ch.clear();
            ch.addAll(rebuilt);
        }
        column(c);
    }

    /// These rows as a grid container of their own, or null when they are not a grid.
    private DNode gridOf(DNode c, List<List<DNode>> rows) {
        List<DNode> all = new ArrayList<DNode>();
        for (int i = 0; i < rows.size(); i++) {
            all.addAll(rows.get(i));
        }
        DNode g = union(all, c.id + "-grid" + synthetic);
        g.name = "Grid";
        g.children.addAll(all);
        if (!grid(g, rows)) {
            return null;
        }
        synthetic++;
        return g;
    }

    /// A back button beside a title centred on the screen: the row is the title bar, so it
    /// spans its parent evenly and the title takes the middle, centred at any width. Drawn as a
    /// row from the button to the title's end, the title would sit at the row's right edge and
    /// be cut off as soon as the screen narrowed.
    static void centredTitle(DNode row, DNode parent) {
        List<DNode> ch = row.children;
        if (ch.size() < 2 || ch.size() > 3) {
            return;
        }
        double mid = parent.x + parent.w / 2;
        int title = -1;
        for (int i = 0; i < ch.size(); i++) {
            DNode d = ch.get(i);
            if (d.text != null && d.children.isEmpty() && Math.abs(d.x + d.w / 2 - mid) <= 3) {
                title = i;
            }
        }
        if (title <= 0 || title < ch.size() - 2) {
            return;
        }
        double inset = row.x - parent.x;
        if (inset < 0 || inset > parent.w * 0.25) {
            return;
        }
        double right = parent.right() - inset;
        if (right < row.right()) {
            return;
        }
        row.w = right - row.x;
        row.layout = DNode.Layout.BORDER;
        row.centerAbsolute = true;
        row.align = DNode.Align.FILL;
        for (int i = 0; i < ch.size(); i++) {
            ch.get(i).slot = i < title ? "WEST" : i == title ? "CENTER" : "EAST";
        }
        ch.get(title).textAlign = 0;
    }

    static DNode union(List<DNode> r, String id) {
        double x = Double.MAX_VALUE;
        double y = Double.MAX_VALUE;
        double rr = -Double.MAX_VALUE;
        double b = -Double.MAX_VALUE;
        for (int i = 0; i < r.size(); i++) {
            DNode d = r.get(i);
            x = Math.min(x, d.x);
            y = Math.min(y, d.y);
            rr = Math.max(rr, d.right());
            b = Math.max(b, d.bottom());
        }
        DNode n = new DNode(id, "Row", x, y, rr - x, b - y);
        n.confidence = 0.9;
        return n;
    }

    private static boolean overlapping(List<DNode> ch) {
        for (int i = 0; i < ch.size(); i++) {
            for (int j = i + 1; j < ch.size(); j++) {
                DNode a = ch.get(i);
                DNode b = ch.get(j);
                double ow = Math.min(a.right(), b.right()) - Math.max(a.x, b.x);
                double oh = Math.min(a.bottom(), b.bottom()) - Math.max(a.y, b.y);
                if (ow > 2 && oh > 2 && ow * oh > Math.min(area(a), area(b)) * 0.2) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Groups children into rows by vertical overlap, top to bottom.
    static List<List<DNode>> rows(List<DNode> ch) {
        List<List<DNode>> rows = new ArrayList<List<DNode>>();
        List<DNode> cur = null;
        double top = 0;
        double bottom = 0;
        for (int i = 0; i < ch.size(); i++) {
            DNode d = ch.get(i);
            double overlap = cur == null ? 0 : Math.min(bottom, d.bottom()) - Math.max(top, d.y);
            double centre = d.y + d.h / 2;
            if (cur != null && (overlap > Math.min(d.h, bottom - top) * 0.5 || (centre > top && centre < bottom))) {
                cur.add(d);
                top = Math.min(top, d.y);
                bottom = Math.max(bottom, d.bottom());
            } else {
                cur = new ArrayList<DNode>();
                cur.add(d);
                rows.add(cur);
                top = d.y;
                bottom = d.bottom();
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            List<DNode> r = rows.get(i);
            for (int a = 1; a < r.size(); a++) {
                DNode k = r.get(a);
                int b = a - 1;
                while (b >= 0 && r.get(b).x > k.x) {
                    r.set(b + 1, r.get(b));
                    b--;
                }
                r.set(b + 1, k);
            }
        }
        return rows;
    }

    /// Rows with the same number of items whose columns line up and whose cells are the same
    /// size are a grid.
    private boolean grid(DNode c, List<List<DNode>> rows) {
        int n = rows.get(0).size();
        if (n < 2 || rows.size() < 2) {
            return false;
        }
        List<DNode> first = rows.get(0);
        for (int i = 0; i < rows.size(); i++) {
            List<DNode> r = rows.get(i);
            boolean last = i == rows.size() - 1;
            if (r.size() != n && !(last && r.size() < n)) {
                return false;
            }
            for (int k = 0; k < r.size(); k++) {
                DNode a = r.get(k);
                DNode b = first.get(k);
                if (Math.abs(a.x - b.x) > Math.max(4, b.w * 0.08) || Math.abs(a.w - b.w) > Math.max(4, b.w * 0.1)
                        || Math.abs(a.h - b.h) > Math.max(4, b.h * 0.25)) {
                    return false;
                }
            }
        }
        c.layout = DNode.Layout.GRID;
        c.columns = n;
        padding(c);
        List<Double> gaps = new ArrayList<Double>();
        for (int k = 1; k < n; k++) {
            gaps.add(Double.valueOf(first.get(k).x - first.get(k - 1).right()));
        }
        c.gap = median(gaps);
        return true;
    }

    private void row(DNode c) {
        List<DNode> ch = c.children;
        c.layout = DNode.Layout.BOX_X;
        padding(c);
        List<Double> gaps = new ArrayList<Double>();
        int centred = 0;
        for (int i = 0; i < ch.size(); i++) {
            DNode d = ch.get(i);
            d.before = i == 0 ? 0 : d.x - ch.get(i - 1).right();
            if (i > 0) {
                gaps.add(Double.valueOf(d.before));
            }
            double mid = d.y + d.h / 2;
            double cmid = c.y + c.h / 2;
            if (Math.abs(mid - cmid) <= Math.max(2, c.h * 0.08)) {
                centred++;
            }
        }
        c.centerCross = centred * 2 >= ch.size();
        c.gap = median(gaps);
        // "Label ........ value" and "title ... chevron": the last item hugs the right edge
        // across a wide gap. A BorderLayout keeps it there at any width.
        if (ch.size() >= 2 && ch.size() <= 3) {
            DNode last = ch.get(ch.size() - 1);
            double rightInset = c.right() - last.right();
            double widest = 0;
            for (int i = 1; i < ch.size(); i++) {
                widest = Math.max(widest, ch.get(i).before);
            }
            if (last.before >= c.w * 0.2 && last.before == widest && rightInset <= c.padding[1] + 2) {
                c.layout = DNode.Layout.BORDER;
                last.slot = "EAST";
                if (ch.size() == 2) {
                    ch.get(0).slot = "CENTER";
                } else {
                    ch.get(0).slot = "WEST";
                    ch.get(1).slot = "CENTER";
                }
                return;
            }
        }
        unevenGaps(c, ch, gaps, "horizontal");
    }

    /// Measures a column's padding and each child's alignment and gap; also used on the
    /// content column the layout stage makes, whose children came from another parent.
    void column(DNode c) {
        List<DNode> ch = c.children;
        c.layout = DNode.Layout.BOX_Y;
        padding(c);
        double innerLeft = c.x + c.padding[3];
        double innerRight = c.right() - c.padding[1];
        double innerW = innerRight - innerLeft;
        List<Double> gaps = new ArrayList<Double>();
        List<Double> lefts = new ArrayList<Double>();
        for (int i = 0; i < ch.size(); i++) {
            DNode d = ch.get(i);
            d.before = i == 0 ? 0 : d.y - ch.get(i - 1).bottom();
            if (i > 0) {
                gaps.add(Double.valueOf(d.before));
            }
            double centreDiff = Math.abs((d.x + d.w / 2) - (innerLeft + innerW / 2));
            double leftInset = d.x - innerLeft;
            double rightInset = innerRight - d.right();
            if (d.w >= innerW - 2) {
                d.align = DNode.Align.FILL;
            } else if (centreDiff <= Math.max(2, session.snapTolerance) && leftInset > 4) {
                d.align = session.fillWidth && d.w >= innerW * 0.8 ? DNode.Align.FILL
                        : DNode.Align.CENTER;
                d.indent = leftInset;
            } else if (Math.abs(rightInset) <= 2 && leftInset > 4) {
                d.align = DNode.Align.RIGHT;
            } else {
                d.align = DNode.Align.LEFT;
                d.indent = Math.max(0, leftInset);
                lefts.add(Double.valueOf(d.indent));
            }
        }
        c.gap = median(gaps);
        misalignedEdges(c, ch, lefts);
        unevenGaps(c, ch, gaps, "vertical");
    }

    /// Left edges that miss the common edge by a pixel or two are a slip of the mouse:
    /// snap them and say so.
    private void misalignedEdges(DNode c, List<DNode> ch, List<Double> lefts) {
        if (lefts.size() < 3) {
            return;
        }
        double common = mode(lefts);
        for (int i = 0; i < ch.size(); i++) {
            DNode d = ch.get(i);
            if (d.align != DNode.Align.LEFT) {
                continue;
            }
            double off = d.indent - common;
            if (Math.abs(off) > 0.5 && Math.abs(off) <= session.snapTolerance) {
                session.issue(STAGE, Issue.Severity.WARNING, d, "misaligned",
                        "\"" + d.name + "\" is " + Text.num(Math.abs(off)) + "px " + (off > 0 ? "right" : "left")
                        + " of the edge its siblings share; snapped to it.",
                        "Accept, or set snapTolerance to 0 to keep the design's offset.");
                d.indent = common;
            }
        }
    }

    /// Gaps that are almost equal were meant to be equal.
    private void unevenGaps(DNode c, List<DNode> ch, List<Double> gaps, String axis) {
        if (gaps.size() < 2) {
            return;
        }
        double med = c.gap;
        int near = 0;
        for (int i = 0; i < gaps.size(); i++) {
            double g = gaps.get(i).doubleValue();
            double off = Math.abs(g - med);
            if (off > 0.5 && off <= session.snapTolerance) {
                near++;
            }
        }
        if (near == 0) {
            return;
        }
        for (int i = 1; i < ch.size(); i++) {
            double off = Math.abs(ch.get(i).before - med);
            if (off > 0.5 && off <= session.snapTolerance) {
                ch.get(i).before = med;
            }
        }
        session.issue(STAGE, Issue.Severity.WARNING, c, "uneven-spacing",
                near + " " + axis + " gap" + (near == 1 ? "" : "s") + " in \"" + c.name + "\" differ from the "
                + Text.num(med) + "px the others use by a pixel or two; evened out.",
                "Accept, or set snapTolerance to 0 to keep them.");
    }

    static void padding(DNode c) {
        List<DNode> ch = c.children;
        if (ch.isEmpty()) {
            return;
        }
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxR = -Double.MAX_VALUE;
        double maxB = -Double.MAX_VALUE;
        for (int i = 0; i < ch.size(); i++) {
            DNode d = ch.get(i);
            minX = Math.min(minX, d.x);
            minY = Math.min(minY, d.y);
            maxR = Math.max(maxR, d.right());
            maxB = Math.max(maxB, d.bottom());
        }
        c.padding[0] = Math.max(0, minY - c.y);
        c.padding[1] = Math.max(0, c.right() - maxR);
        c.padding[2] = Math.max(0, c.bottom() - maxB);
        c.padding[3] = Math.max(0, minX - c.x);
    }

    static double median(List<Double> l) {
        if (l.isEmpty()) {
            return 0;
        }
        double[] a = new double[l.size()];
        for (int i = 0; i < a.length; i++) {
            a[i] = l.get(i).doubleValue();
        }
        for (int i = 1; i < a.length; i++) {
            double k = a[i];
            int j = i - 1;
            while (j >= 0 && a[j] > k) {
                a[j + 1] = a[j];
                j--;
            }
            a[j + 1] = k;
        }
        return a[a.length / 2];
    }

    /// The most common value, to the pixel.
    static double mode(List<Double> l) {
        double best = l.get(0).doubleValue();
        int bestCount = 0;
        for (int i = 0; i < l.size(); i++) {
            double v = l.get(i).doubleValue();
            int count = 0;
            for (int j = 0; j < l.size(); j++) {
                if (Math.abs(l.get(j).doubleValue() - v) <= 0.5) {
                    count++;
                }
            }
            if (count > bestCount) {
                bestCount = count;
                best = v;
            }
        }
        return best;
    }
}
