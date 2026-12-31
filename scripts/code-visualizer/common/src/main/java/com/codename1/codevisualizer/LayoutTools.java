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
package com.codename1.codevisualizer;

import com.codename1.ui.Font;
import com.codename1.ui.Graphics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// What a developer checks positions with, drawn over both pictures of a screen at the same
/// places: a grid or the columns of a layout, rulers with guides, and measuring -- the box of a
/// component with its padding and margin, the distance from one to another, and which edges are
/// in line. Everything is in pixels of the pictures, and in millimeters where the run says how
/// many pixels one has.
///
/// What is switched on stays on from one screen to the next.
final class LayoutTools {
    static final String COLUMNS = "Columns";
    /// Up to this far apart two edges look as if they were meant to be in line.
    static final int NEAR = 3;

    private static final int GRID = 0x2f8fff;
    private static final int GUIDE = 0x00a3bf;
    static final int MEASURE = 0xe6246b;
    private static final int PADDING = 0x5fb36a;
    private static final int MARGIN = 0xf29b3f;

    /// A line across both pictures, or down them, that somebody put there.
    static final class Guide {
        final boolean across;
        int at;

        Guide(boolean across, int at) {
            this.across = across;
            this.at = at;
        }
    }

    /// The distance between two edges: what is measured, from where to where, and how much.
    static final class Span {
        final String name;
        final int x1;
        final int y1;
        final int x2;
        final int y2;

        Span(String name, int x1, int y1, int x2, int y2) {
            this.name = name;
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
        }

        int size() {
            return Math.abs(x2 - x1) + Math.abs(y2 - y1);
        }
    }

    /// An edge others share, or miss by `off` pixels.
    static final class Edge {
        final String name;
        final boolean across;
        final int at;
        final int off;
        int from;
        int to;
        int others;
        /// One of the others.
        final ScreenCompare.Part with;

        Edge(String name, boolean across, int at, int off, ScreenCompare.Part with) {
            this.name = name;
            this.across = across;
            this.at = at;
            this.off = off;
            this.with = with;
        }
    }

    private String grid;
    private boolean rulers;
    private boolean measuring;
    /// Pixels to a millimeter, or 0 when that is not known.
    private float density;
    /// Those of every size and mode by themselves: a place on a phone is none on a desktop.
    private final Map<String, List<Guide>> guides = new LinkedHashMap<String, List<Guide>>();
    private String variant = "";

    /// `8 px`, `1.5 mm`, `COLUMNS`, or null for none.
    String getGrid() {
        return grid;
    }

    void setGrid(String to) {
        grid = to;
    }

    boolean isRulers() {
        return rulers;
    }

    void setRulers(boolean on) {
        rulers = on;
    }

    boolean isMeasuring() {
        return measuring;
    }

    void setMeasuring(boolean on) {
        measuring = on;
    }

    float getDensity() {
        return density;
    }

    void setDensity(float to) {
        density = to;
    }

    void setVariant(String to) {
        variant = to;
    }

    List<Guide> getGuides() {
        List<Guide> here = guides.get(variant);
        if (here == null) {
            here = new ArrayList<Guide>();
            guides.put(variant, here);
        }
        return here;
    }

    /// `text` as the name of a grid, or null when it is none: a number, and px or mm behind it.
    static String gridOf(String text) {
        String t = text.trim();
        boolean mm = t.endsWith("mm");
        String number = (mm || t.endsWith("px") ? t.substring(0, t.length() - 2) : t).trim();
        try {
            float size = Float.parseFloat(number);
            return size > 0 && size < 10000 ? number + (mm ? " mm" : " px") : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /// How far apart the lines of the grid are, in pixels of the picture; 0 for no such grid.
    float step() {
        if (grid == null || COLUMNS.equals(grid)) {
            return 0;
        }
        float n = Float.parseFloat(grid.substring(0, grid.indexOf(' ')));
        return grid.endsWith("mm") ? n * density : n;
    }

    /// The columns for a width, each `{x, width}`: 4 on a phone, 8 on a tablet, 12 beyond that,
    /// with the margins and gutters layouts are commonly drawn with.
    static int[][] columns(int width) {
        int n = width < 600 ? 4 : width < 1024 ? 8 : 12;
        int margin = width < 600 ? 16 : 24;
        int gutter = margin;
        float each = (width - 2 * margin - (n - 1) * gutter) / (float) n;
        int[][] out = new int[n][];
        for (int i = 0; i < n; i++) {
            int x = Math.round(margin + i * (each + gutter));
            out[i] = new int[]{x, Math.round(margin + i * (each + gutter) + each) - x};
        }
        return out;
    }

    /// `24 px (4 mm)`.
    String length(float px) {
        return number(px) + " px" + (density > 0 ? " (" + number(px / density) + " mm)" : "");
    }

    private String size(int w, int h) {
        return w + " x " + h + " px" + (density > 0 ? " (" + number(w / density) + " x " + number(h / density) + " mm)"
                : "");
    }

    /// With one digit after the point, unless that is a zero.
    static String number(float f) {
        int tenths = Math.round(Math.abs(f) * 10);
        return (f < 0 && tenths > 0 ? "-" : "") + tenths / 10 + (tenths % 10 == 0 ? "" : "." + tenths % 10);
    }

    // ------------------------------------------------------------------ measuring

    /// The distances between two components. With one inside of the other these are the four
    /// from edge to edge; side by side, the gap; and when they overlap, how far their left and
    /// top edges are apart.
    static List<Span> between(int[] a, int[] b) {
        List<Span> out = new ArrayList<Span>();
        if (contains(a, b) || contains(b, a)) {
            int[] o = contains(a, b) ? a : b;
            int[] i = contains(a, b) ? b : a;
            int cx = i[0] + i[2] / 2;
            int cy = i[1] + i[3] / 2;
            out.add(new Span("To the left", o[0], cy, i[0], cy));
            out.add(new Span("To the right", i[0] + i[2], cy, o[0] + o[2], cy));
            out.add(new Span("To the top", cx, o[1], cx, i[1]));
            out.add(new Span("To the bottom", cx, i[1] + i[3], cx, o[1] + o[3]));
            return out;
        }
        boolean besides = a[0] + a[2] <= b[0] || b[0] + b[2] <= a[0];
        boolean stacked = a[1] + a[3] <= b[1] || b[1] + b[3] <= a[1];
        if (besides) {
            int[] l = a[0] < b[0] ? a : b;
            int[] r = a[0] < b[0] ? b : a;
            int y = middle(a[1], a[3], b[1], b[3]);
            out.add(new Span("Horizontal gap", l[0] + l[2], y, r[0], y));
        }
        if (stacked) {
            int[] t = a[1] < b[1] ? a : b;
            int[] u = a[1] < b[1] ? b : a;
            int x = middle(a[0], a[2], b[0], b[2]);
            out.add(new Span("Vertical gap", x, t[1] + t[3], x, u[1]));
        }
        if (!besides && !stacked) {
            out.add(new Span("Between the left edges", a[0], b[1] + b[3] / 2, b[0], b[1] + b[3] / 2));
            out.add(new Span("Between the top edges", b[0] + b[2] / 2, a[1], b[0] + b[2] / 2, b[1]));
        }
        return out;
    }

    /// The middle of what two ranges share, or of the first when they share nothing.
    private static int middle(int a, int sizeA, int b, int sizeB) {
        int from = Math.max(a, b);
        int to = Math.min(a + sizeA, b + sizeB);
        return from < to ? (from + to) / 2 : a + sizeA / 2;
    }

    private static boolean contains(int[] o, int[] i) {
        return i[0] >= o[0] && i[1] >= o[1] && i[0] + i[2] <= o[0] + o[2] && i[1] + i[3] <= o[1] + o[3];
    }

    /// Which edges of `of` others have in line with it, and which they miss by a pixel or a few.
    ///
    /// The left and right edges are compared with what is above and below it, the top and bottom
    /// edges with what is beside it. Its middle is looked at where neither edge is in line.
    static List<Edge> inLine(ScreenCompare.Part of, List<ScreenCompare.Part> all, int width, int height) {
        List<Edge> out = new ArrayList<Edge>();
        for (int axis = 0; axis < 2; axis++) {
            String[] names = axis == 0 ? new String[]{"Left edge", "Right edge", "Center"}
                    : new String[]{"Top edge", "Bottom edge", "Middle"};
            boolean found = false;
            for (int which = 0; which < 3 && !(which == 2 && found); which++) {
                found |= edges(of, all, axis, which, names[which], axis == 0 ? width : height, out);
            }
        }
        return out;
    }

    /// @return whether another is exactly in line
    private static boolean edges(ScreenCompare.Part of, List<ScreenCompare.Part> all, int axis, int which, String name,
                                 int limit, List<Edge> out) {
        int at = edge(of.box, axis, which);
        Edge same = null;
        List<Edge> near = new ArrayList<Edge>();
        for (ScreenCompare.Part p : all) {
            if (p.isPartOf(of) || of.isPartOf(p) || overlap(of.box, p.box, 1 - axis)) {
                continue;
            }
            int is = edge(p.box, axis, which);
            int off = is - at;
            // What fills its container has the edge of that, which is counted once.
            if (is < 0 || is > limit || Math.abs(off) > (which == 2 ? 0 : NEAR)
                    || p.in != null && !of.isPartOf(p.in) && edge(p.in.box, axis, which) == is) {
                continue;
            }
            Edge e = off == 0 ? same : null;
            for (Edge n : near) {
                e = n.off == off ? n : e;
            }
            if (e == null) {
                e = new Edge(name, axis == 1, is, off, p);
                e.from = off == 0 ? of.box[1 - axis] : p.box[1 - axis];
                e.to = off == 0 ? e.from + of.box[3 - axis] : e.from;
                if (off == 0) {
                    same = e;
                } else {
                    near.add(e);
                }
            }
            e.others++;
            e.from = Math.min(e.from, p.box[1 - axis]);
            e.to = Math.max(e.to, p.box[1 - axis] + p.box[3 - axis]);
        }
        // One that is in line with something was put there; what else is close by is chance.
        if (same == null) {
            out.addAll(near);
        } else {
            out.add(same);
        }
        return same != null;
    }

    private static int edge(int[] box, int axis, int which) {
        return box[axis] + (which == 0 ? 0 : which == 1 ? box[axis + 2] : box[axis + 2] / 2);
    }

    private static boolean overlap(int[] a, int[] b, int axis) {
        return a[axis] < b[axis] + b[axis + 2] && b[axis] < a[axis] + a[axis + 2];
    }

    /// The edge of a component at most `reach` pixels from `at`, or `at` when there is none.
    static int snap(int at, int axis, List<ScreenCompare.Part> parts, float reach) {
        int best = at;
        float least = reach;
        for (ScreenCompare.Part p : parts) {
            for (int which = 0; which < 2; which++) {
                int e = edge(p.box, axis, which);
                if (Math.abs(e - at) <= least) {
                    best = e;
                    least = Math.abs(e - at) - 0.5f;
                }
            }
        }
        return best;
    }

    /// What there is to say about a component that is pointed at while measuring.
    List<String> says(ScreenCompare.Part p, ScreenCompare.Part other, boolean ofAfter) {
        List<String> says = new ArrayList<String>();
        says.add(p.what);
        says.add("Size: " + size(p.box[2], p.box[3]));
        says.add("Position: " + p.box[0] + ", " + p.box[1]);
        says.add("Padding: " + sides(p.padding) + "   Margin: " + sides(p.margin));
        if (other != null) {
            String when = ofAfter ? "Before: " : "After: ";
            StringBuilder b = new StringBuilder();
            if (p.box[2] != other.box[2] || p.box[3] != other.box[3]) {
                b.append("size ").append(size(other.box[2], other.box[3]));
            }
            if (p.box[0] != other.box[0] || p.box[1] != other.box[1]) {
                b.append(b.length() == 0 ? "" : ", ").append("position ").append(other.box[0]).append(", ")
                        .append(other.box[1]);
            }
            if (!sides(p.padding).equals(sides(other.padding)) || !sides(p.margin).equals(sides(other.margin))) {
                b.append(b.length() == 0 ? "" : ", ").append("padding ").append(sides(other.padding))
                        .append(", margin ").append(sides(other.margin));
            }
            says.add(b.length() == 0 ? when + "the same" : when + b);
        }
        return says;
    }

    /// Top, right, bottom and left as a stylesheet writes them: one number when all are the same.
    static String sides(int[] s) {
        if (s[0] == s[2] && s[1] == s[3]) {
            return s[0] == s[1] ? String.valueOf(s[0]) : s[0] + " " + s[1];
        }
        return s[0] + " " + s[1] + " " + s[2] + " " + s[3];
    }

    /// In words, for beside the component whose edges these are.
    static List<String> says(List<Edge> edges) {
        List<String> says = new ArrayList<String>();
        for (Edge e : edges) {
            says.add(e.name + (e.off == 0 ? ": in line with " + e.others + (e.others == 1 ? " other" : " others")
                    : ": " + Math.abs(e.off) + " px off from " + e.with.what
                    + (e.others == 1 ? "" : " and " + (e.others - 1) + " more")));
        }
        return says;
    }

    // ------------------------------------------------------------------ painting

    /// Draws the grid and the guides over one picture.
    ///
    /// @param f where the picture is drawn, `s` the part of it that can be seen
    /// @param width how wide the picture is, in pixels of its own
    void paintLines(Graphics g, int[] f, int[] s, int width) {
        float scale = f[2] / (float) Math.max(1, width);
        int alpha = g.getAlpha();
        if (COLUMNS.equals(grid)) {
            g.setColor(MEASURE);
            for (int[] c : columns(width)) {
                int x = f[0] + Math.round(c[0] * scale);
                int right = f[0] + Math.round((c[0] + c[1]) * scale);
                g.setAlpha(34);
                g.fillRect(x, s[1], right - x, s[3]);
                g.setAlpha(120);
                g.fillRect(x, s[1], 1, s[3]);
                g.fillRect(right - 1, s[1], 1, s[3]);
            }
        }
        float step = drawn(step(), scale);
        if (step > 0) {
            g.setColor(GRID);
            for (int axis = 0; axis < 2; axis++) {
                int from = (int) ((s[axis] - f[axis]) / (step * scale));
                int to = (int) ((s[axis] + s[axis + 2] - f[axis]) / (step * scale));
                for (int i = Math.max(1, from); i <= to; i++) {
                    int at = f[axis] + Math.round(i * step * scale);
                    g.setAlpha(i % 5 == 0 && grid.endsWith("mm") || i % 4 == 0 && !grid.endsWith("mm") ? 130 : 60);
                    if (axis == 0) {
                        g.fillRect(at, s[1], 1, s[3]);
                    } else {
                        g.fillRect(s[0], at, s[2], 1);
                    }
                }
            }
        }
        g.setAlpha(alpha);
        if (!rulers) {
            return;
        }
        g.setColor(GUIDE);
        for (Guide one : getGuides()) {
            int at = f[one.across ? 1 : 0] + Math.round(one.at * scale);
            if (one.across) {
                g.fillRect(s[0], at, s[2], 1);
            } else {
                g.fillRect(at, s[1], 1, s[3]);
            }
        }
    }

    /// How far apart lines are drawn: every second one, or every fourth, where all of them would
    /// be nothing but blue.
    static float drawn(float step, float scale) {
        float to = step;
        while (to > 0 && to * scale < 4) {
            to *= 2;
        }
        return to;
    }

    /// A ruler above the picture and one to the left of it, with the pointer and the extent of
    /// `box` marked on both.
    ///
    /// @param f where the picture is drawn, `s` the part of it that can be seen
    /// @param pointer where that is in the picture, or null when it is not on one
    void paintRulers(Graphics g, Font font, int[] f, int[] s, float scale, int[] pointer, int[] box) {
        g.setFont(font);
        int major = major(scale, font.stringWidth("0000") + Theme.px(1.5f));
        for (int axis = 0; axis < 2; axis++) {
            int from = s[axis];
            int length = s[axis + 2];
            int size = axis == 0 ? above(font) : beside(font);
            int[] strip = axis == 0 ? new int[]{from, s[1] - size, length, size}
                    : new int[]{s[0] - size, from, size, length};
            int[] clip = g.getClip();
            g.clipRect(strip[0], strip[1], strip[2], strip[3]);
            g.setColor(Theme.panel());
            g.fillRect(strip[0], strip[1], strip[2], strip[3]);
            if (box != null) {
                int a = f[axis] + Math.round(box[axis] * scale);
                int b = f[axis] + Math.round((box[axis] + box[axis + 2]) * scale);
                int alpha = g.getAlpha();
                g.setColor(MEASURE);
                g.setAlpha(60);
                g.fillRect(axis == 0 ? a : strip[0], axis == 0 ? strip[1] : a, axis == 0 ? b - a : size,
                        axis == 0 ? size : b - a);
                g.setAlpha(alpha);
            }
            int minor = Math.max(1, major / (major % 5 == 0 ? 5 : 4));
            int first = (int) ((from - f[axis]) / scale) / minor * minor;
            for (int i = first; f[axis] + i * scale <= from + length; i += minor) {
                int at = f[axis] + Math.round(i * scale);
                boolean big = i % major == 0;
                int tick = big ? size / 2 : size / 4;
                g.setColor(big ? Theme.muted() : Theme.line());
                if (axis == 0) {
                    g.fillRect(at, strip[1] + size - tick, 1, tick);
                } else {
                    g.fillRect(strip[0] + size - tick, at, tick, 1);
                }
                if (big) {
                    g.setColor(Theme.muted());
                    g.drawString(String.valueOf(i), axis == 0 ? at + Theme.px(0.4f) : strip[0] + Theme.px(0.3f),
                            axis == 0 ? strip[1] : at);
                }
            }
            for (Guide one : getGuides()) {
                if (one.across == (axis == 1)) {
                    int at = f[axis] + Math.round(one.at * scale);
                    g.setColor(GUIDE);
                    g.fillRect(axis == 0 ? at - 1 : strip[0], axis == 0 ? strip[1] : at - 1, axis == 0 ? 3 : size,
                            axis == 0 ? size : 3);
                }
            }
            if (pointer != null) {
                int at = f[axis] + Math.round(pointer[axis] * scale);
                g.setColor(Theme.accent());
                g.fillRect(axis == 0 ? at : strip[0], axis == 0 ? strip[1] : at, axis == 0 ? 1 : size,
                        axis == 0 ? size : 1);
            }
            g.setClip(clip);
        }
    }

    /// How thick the ruler above a picture is.
    static int above(Font font) {
        return font.getHeight() + Theme.px(1.2f);
    }

    /// And the one to the left of it, which has to be as wide as a number is.
    static int beside(Font font) {
        return font.stringWidth("0000") + Theme.px(1);
    }

    /// How many pixels from one number on a ruler to the next.
    static int major(float scale, int room) {
        int[] nice = {5, 10, 20, 50, 100, 200, 500};
        for (int n : nice) {
            if (n * scale >= room) {
                return n;
            }
        }
        return 1000;
    }

    /// The box of a component as the tools of a browser show it: the margin around it, and the
    /// padding inside it.
    void paintBox(Graphics g, int[] f, float scale, ScreenCompare.Part p) {
        int[] b = p.box;
        int[] m = p.margin;
        int[] in = p.padding;
        int[] outer = {b[0] - m[3], b[1] - m[0], b[2] + m[1] + m[3], b[3] + m[0] + m[2]};
        int[] inner = {b[0] + in[3], b[1] + in[0], b[2] - in[1] - in[3], b[3] - in[0] - in[2]};
        ring(g, f, scale, outer, b, MARGIN);
        ring(g, f, scale, b, inner, PADDING);
        g.setColor(MEASURE);
        int x = f[0] + Math.round(b[0] * scale);
        int y = f[1] + Math.round(b[1] * scale);
        g.drawRect(x, y, f[0] + Math.round((b[0] + b[2]) * scale) - x - 1,
                f[1] + Math.round((b[1] + b[3]) * scale) - y - 1, Math.max(1, Theme.px(0.25f)));
    }

    /// What is inside of one box and outside of the other.
    private static void ring(Graphics g, int[] f, float scale, int[] o, int[] i, int color) {
        int x1 = f[0] + Math.round(o[0] * scale);
        int y1 = f[1] + Math.round(o[1] * scale);
        int x4 = f[0] + Math.round((o[0] + o[2]) * scale);
        int y4 = f[1] + Math.round((o[1] + o[3]) * scale);
        int x2 = Math.min(x4, f[0] + Math.round(i[0] * scale));
        int y2 = Math.min(y4, f[1] + Math.round(i[1] * scale));
        int x3 = Math.max(x2, f[0] + Math.round((i[0] + i[2]) * scale));
        int y3 = Math.max(y2, f[1] + Math.round((i[1] + i[3]) * scale));
        int alpha = g.getAlpha();
        g.setColor(color);
        g.setAlpha(110);
        g.fillRect(x1, y1, x4 - x1, y2 - y1);
        g.fillRect(x1, y3, x4 - x1, y4 - y3);
        g.fillRect(x1, y2, x2 - x1, y3 - y2);
        g.fillRect(x3, y2, x4 - x3, y3 - y2);
        g.setAlpha(alpha);
    }

    /// Distances with their numbers.
    ///
    /// @param was the same distances on the other picture, or null when these are the ones before
    void paintSpans(Graphics g, Font font, int[] f, float scale, List<Span> spans, List<Span> was) {
        for (Span s : spans) {
            int x1 = f[0] + Math.round(s.x1 * scale);
            int y1 = f[1] + Math.round(s.y1 * scale);
            int x2 = f[0] + Math.round(s.x2 * scale);
            int y2 = f[1] + Math.round(s.y2 * scale);
            String text = number(s.size());
            if (was != null) {
                for (Span w : was) {
                    if (w.name.equals(s.name) && w.size() != s.size()) {
                        text += ", was " + number(w.size()); // NOPMD StringGrowthInLoop - one short summary
                    }
                }
            }
            if (s.size() == 0) {
                continue;
            }
            line(g, x1, y1, x2, y2, MEASURE);
            pill(g, font, text, (x1 + x2) / 2, (y1 + y2) / 2, y1 == y2, MEASURE);
        }
    }

    /// A line with a stop at either end.
    private static void line(Graphics g, int x1, int y1, int x2, int y2, int color) {
        g.setColor(color);
        int thick = Math.max(1, Theme.px(0.25f));
        int stop = Theme.px(0.9f);
        if (y1 == y2) {
            g.fillRect(Math.min(x1, x2), y1, Math.abs(x2 - x1), thick);
            g.fillRect(x1, y1 - stop, thick, 2 * stop);
            g.fillRect(x2 - (x2 > x1 ? thick : 0), y1 - stop, thick, 2 * stop);
        } else if (x1 == x2) {
            g.fillRect(x1, Math.min(y1, y2), thick, Math.abs(y2 - y1));
            g.fillRect(x1 - stop, y1, 2 * stop, thick);
            g.fillRect(x1 - stop, y2 - (y2 > y1 ? thick : 0), 2 * stop, thick);
        } else {
            g.drawLine(x1, y1, x2, y2);
        }
    }

    /// Dots, for what only leads to something.
    private static void dots(Graphics g, int x1, int y1, int x2, int y2, int color) {
        g.setColor(color);
        int dash = Math.max(2, Theme.px(0.6f));
        int length = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        for (int i = 0; i < length; i += 2 * dash) {
            int to = Math.min(dash, length - i);
            if (y1 == y2) {
                g.fillRect(Math.min(x1, x2) + i, y1, to, 1);
            } else {
                g.fillRect(x1, Math.min(y1, y2) + i, 1, to);
            }
        }
    }

    /// Where a guide is, beside the pointer that moves it.
    void paintPlace(Graphics g, Font font, Guide guide, int x, int y) {
        pill(g, font, length(guide.at), x + Theme.px(2), y, !guide.across, GUIDE);
    }

    /// A number beside the middle of its line.
    private static void pill(Graphics g, Font font, String text, int x, int y, boolean above, int color) {
        int w = font.stringWidth(text) + Theme.px(1.6f);
        int h = font.getHeight() + Theme.px(0.3f);
        // All of it can be read, also at the edge of the picture.
        int left = within(above ? x - w / 2 : x + Theme.px(1), w, g.getClipX(), g.getClipWidth());
        int top = within(above ? y - h - Theme.px(1) : y - h / 2, h, g.getClipY(), g.getClipHeight());
        int arc = Theme.px(1);
        g.setAntiAliased(true);
        g.setColor(color);
        g.fillRoundRect(left, top, w, h, arc, arc);
        g.setColor(0xffffff);
        g.setFont(font);
        g.drawString(text, left + (w - font.stringWidth(text)) / 2, top + (h - font.getHeight()) / 2);
    }

    private static int within(int at, int size, int from, int room) {
        return Math.max(from, Math.min(at, from + room - size));
    }

    /// The lines through edges that are in line, and beside those that nearly are how much is missing.
    void paintEdges(Graphics g, Font font, int[] f, float scale, List<Edge> edges) {
        for (Edge e : edges) {
            int color = e.off == 0 ? GUIDE : Theme.modified();
            int at = f[e.across ? 1 : 0] + Math.round(e.at * scale);
            int from = f[e.across ? 0 : 1] + Math.round(e.from * scale);
            int to = f[e.across ? 0 : 1] + Math.round(e.to * scale);
            if (e.across) {
                dots(g, from, at, to, at, color);
            } else {
                dots(g, at, from, at, to, color);
            }
            if (e.off != 0) {
                pill(g, font, Math.abs(e.off) + " px off", e.across ? (from + to) / 2 : at, e.across ? at : from,
                        true, color);
            }
        }
    }

    /// What was measured from one point to another: the line, how far that is across and down,
    /// and its length.
    void paintRule(Graphics g, Font font, int[] f, float scale, int[] rule) {
        int x1 = f[0] + Math.round(rule[0] * scale);
        int y1 = f[1] + Math.round(rule[1] * scale);
        int x2 = f[0] + Math.round(rule[2] * scale);
        int y2 = f[1] + Math.round(rule[3] * scale);
        int dx = Math.abs(rule[2] - rule[0]);
        int dy = Math.abs(rule[3] - rule[1]);
        if (dx != 0 && dy != 0) {
            dots(g, x1, y1, x2, y1, MEASURE);
            dots(g, x2, y1, x2, y2, MEASURE);
        }
        line(g, x1, y1, x2, y2, MEASURE);
        String text = dx != 0 && dy != 0 ? dx + " x " + dy + " px, " + length((float) Math.sqrt(dx * dx + dy * dy))
                : length(dx + dy);
        pill(g, font, text, (x1 + x2) / 2, (y1 + y2) / 2, dy <= dx, MEASURE);
    }
}
