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

/// Walks a variant's tree and tells a [Sink] what to build: which nodes are components,
/// which are containers, and how every child is attached. All the layout decisions of the
/// generated form are made here, once.
final class FormWalker {
    private final ImportSession session;
    private final Sink sink;
    /// The width the form is built for, in design pixels; decides adaptive grid columns.
    private final double width;
    private final double designWidth;

    FormWalker(ImportSession session, Sink sink, double width, double designWidth) {
        this.session = session;
        this.sink = sink;
        this.width = width;
        this.designWidth = designWidth;
    }

    Object walk(DNode root) {
        return node(root, null);
    }

    /// True when a node becomes one component rather than a container of its children.
    static boolean isLeaf(DNode n, DNode parent) {
        if (n.rasterize || n.children.isEmpty()) {
            return true;
        }
        if (parent != null && parent.role == DNode.Role.TABS) {
            return true;
        }
        return n.role == DNode.Role.BUTTON || n.role == DNode.Role.TEXT_FIELD || n.role == DNode.Role.SWITCH
                || n.role == DNode.Role.CHECKBOX || n.role == DNode.Role.ICON || n.role == DNode.Role.IMAGE;
    }

    private Object node(DNode n, DNode parent) {
        if (n.excluded || n.role == DNode.Role.SPACER) {
            return null;
        }
        if (isLeaf(n, parent) && parent != null) {
            return sink.leaf(n, parent);
        }
        int columns = n.columns;
        if (n.layout == DNode.Layout.GRID && session.adaptiveGrid && !n.fixedColumns && designWidth > 0) {
            // Keep the design's cell width: a three-column grid on a phone is five on a tablet.
            double cell = (n.w - n.padding[1] - n.padding[3]) / Math.max(1, n.columns);
            double avail = n.w * (width / designWidth);
            if (n.align == DNode.Align.FILL || n.w >= designWidth * 0.8) {
                columns = (int) Math.max(1, Math.min(n.children.size(), Math.floor((avail + n.gap) / (cell + n.gap) + 0.15)));
            }
        }
        Object c = sink.container(n, Math.max(1, columns));
        if (n.overlay) {
            sink.overlay(c, n);
        }
        for (int i = 0; i < n.children.size(); i++) {
            DNode ch = n.children.get(i);
            Object cc = node(ch, n);
            if (cc == null) {
                continue;
            }
            attach(c, n, cc, ch, i);
        }
        return c;
    }

    private void attach(Object c, DNode n, Object cc, DNode ch, int index) {
        double[] m = new double[4];
        switch (n.layout) {
            case LAYERED: {
                double[] in = new double[4];
                in[0] = ch.y - n.y;
                in[3] = ch.x - n.x;
                // A layer as wide as its parent, or most of it with margins either side (a photo,
                // a sheet's button), is pinned to both sides so it narrows and widens with the
                // screen; one as tall, top and bottom. Small layers keep their size.
                in[1] = ch.w >= n.w - 1 || ch.w >= n.w * 0.6 && n.right() - ch.right() >= 0 ? n.right() - ch.right() : -1;
                in[2] = ch.h >= n.h - 1 ? n.bottom() - ch.bottom() : -1;
                sink.add(c, n, cc, ch, null, nonNegative(m), 0);
                sink.layered(c, cc, in);
                return;
            }
            case BORDER: {
                String slot = ch.slot == null ? "CENTER" : ch.slot;
                if ("EAST".equals(slot)) {
                    // The centre stretches, so a wide gap before the east item is the centre's
                    // own room; only a tight one is a real spacing to keep.
                    m[3] = ch.before > n.w * 0.15 ? 0 : ch.before;
                } else if ("CENTER".equals(slot) && index > 0 && n.layout == DNode.Layout.BORDER
                        && !"NORTH".equals(n.children.get(index - 1).slot)) {
                    m[3] = ch.before;
                } else if ("CENTER".equals(slot) && ch.grow && !inRow(n) && ch.w < n.w - n.padding[1] - n.padding[3] - 2) {
                    // What grows in a column keeps its margins there.
                    m[3] = ch.x - n.x - n.padding[3];
                    m[1] = n.right() - n.padding[1] - ch.right();
                }
                if (index > 0 && ("SOUTH".equals(slot) || "NORTH".equals(n.children.get(index - 1).slot))) {
                    m[0] = ch.before;
                }
                // A fixed-size item in the middle of a bar (a segmented control, a logo) keeps its
                // size, centred, rather than stretching across the gap.
                int wrap = 0;
                if ("CENTER".equals(slot) && !fillsNaturally(ch) && n.role == DNode.Role.TOOLBAR) {
                    wrap = 2;
                    m[3] = 0;
                }
                if (wrap == 0 && !"NORTH".equals(slot) && !"SOUTH".equals(slot) && inRow(n)) {
                    wrap = across(n, ch, m);
                }
                sink.add(c, n, cc, ch, slot, nonNegative(m), wrap);
                return;
            }
            case BOX_X:
            case FLOW:
                m[3] = index == 0 ? 0 : ch.before;
                sink.add(c, n, cc, ch, null, nonNegative(m), n.layout == DNode.Layout.BOX_X ? across(n, ch, m) : 0);
                return;
            case GRID: {
                if (n.fixedColumns && n.columns == n.children.size()) {
                    // Equal cells share the gaps between them out so that each part comes out
                    // the same width with the first at the left edge and the last at the right.
                    m[1] = n.gap * (n.columns - 1 - index) / n.columns;
                    m[3] = n.gap * index / n.columns;
                    sink.add(c, n, cc, ch, null, nonNegative(m), 0);
                    return;
                }
                double half = n.gap / 2;
                m[0] = half;
                m[1] = half;
                m[2] = half;
                m[3] = half;
                sink.add(c, n, cc, ch, null, nonNegative(m), 0);
                return;
            }
            default: {
                m[0] = index == 0 ? 0 : ch.before;
                int wrap = 0;
                double inner = n.w - n.padding[1] - n.padding[3];
                switch (ch.align) {
                    case FILL:
                        if (!session.fillWidth || ch.w < inner - 2) {
                            m[3] = ch.indent;
                            m[1] = Math.max(0, inner - ch.indent - ch.w);
                        }
                        break;
                    case CENTER:
                        wrap = 2;
                        break;
                    case RIGHT:
                        wrap = 3;
                        break;
                    default:
                        if (fillsNaturally(ch) && !keepsItsWidth(ch)) {
                            m[3] = ch.indent;
                        } else if (ch.layout == DNode.Layout.BORDER || ch.layout == DNode.Layout.GRID) {
                            // Its parts share its width, which its content alone does not give.
                            m[3] = ch.indent;
                            m[1] = Math.max(0, inner - ch.indent - ch.w);
                        } else {
                            wrap = 1;
                            m[3] = ch.indent;
                        }
                        break;
                }
                sink.add(c, n, cc, ch, null, nonNegative(m), wrap);
            }
        }
    }

    private static boolean inRow(DNode n) {
        for (int i = 0; i < n.children.size(); i++) {
            String s = n.children.get(i).slot;
            if ("NORTH".equals(s) || "SOUTH".equals(s)) {
                return false;
            }
        }
        return n.children.size() > 1 || n.children.size() == 1 && "EAST".equals(n.children.get(0).slot);
    }

    /// How a child shorter than its row is kept to its height, which the row's layout would
    /// stretch: 4 in the middle, 5 at the distance from the top the design has. A line of text
    /// and a picture centre themselves in the height they are given.
    private static int across(DNode n, DNode ch, double[] m) {
        if (n.role == DNode.Role.TOOLBAR || n.role == DNode.Role.TABS || ch.role == DNode.Role.DIVIDER
                || ch.h >= n.h - n.padding[0] - n.padding[2] - 2) {
            return 0;
        }
        if (ch.background == null && ch.borderColor == null && !LayoutStage.measured(n) && !LayoutStage.auto(n)) {
            // A drawing has the words' own height, which says nothing of their component's.
            return 0;
        }
        if (n.centerCross) {
            // What it paints behind itself would be as high as the row.
            boolean centresItself = ch.background == null && ch.borderColor == null
                    && (ch.role == DNode.Role.LABEL && !ch.multiline || ch.role == DNode.Role.ICON || ch.role == DNode.Role.IMAGE);
            return centresItself ? 0 : 4;
        }
        m[0] = Math.max(0, ch.y - n.y - n.padding[0]);
        return 5;
    }

    /// Whether a component is as big as what is in it, rather than as its place in `parent`.
    static boolean hugs(DNode n, DNode parent) {
        if (parent == null || parent.role == DNode.Role.TABS) {
            return false;
        }
        switch (parent.layout) {
            case BOX_X:
            case FLOW:
                return true;
            case BORDER:
                return "WEST".equals(n.slot) || "EAST".equals(n.slot);
            case LAYERED:
                return n.w < parent.w * 0.6;
            case BOX_Y:
                return n.align == DNode.Align.CENTER || n.align == DNode.Align.RIGHT
                        || n.align == DNode.Align.LEFT && !fillsNaturally(n);
            default:
                return false;
        }
    }

    /// Whether something in one of the design's own rows or columns would move, or be stretched,
    /// if it were wider than it is drawn.
    static boolean keepsItsWidth(DNode n) {
        if (!LayoutStage.auto(n)) {
            return false;
        }
        if (n.layout != DNode.Layout.BOX_Y) {
            return n.layout == DNode.Layout.BORDER || n.layout == DNode.Layout.GRID;
        }
        for (DNode c : n.children) {
            if (c.align == DNode.Align.CENTER || c.align == DNode.Align.RIGHT || c.align == DNode.Align.FILL
                    && (!fillsNaturally(c) || c.role == DNode.Role.DIVIDER || keepsItsWidth(c))) {
                return true;
            }
        }
        return false;
    }

    /// Labels and containers read fine stretched across a column; buttons, fields and images
    /// keep their design width.
    static boolean fillsNaturally(DNode ch) {
        return ch.role == DNode.Role.LABEL || ch.role == DNode.Role.DIVIDER
                || (!ch.children.isEmpty() && ch.role != DNode.Role.BUTTON && ch.role != DNode.Role.TEXT_FIELD
                && !ch.rasterize && ch.background == null && ch.borderColor == null);
    }

    /// Overlapping siblings would ask for negative margins, which a style refuses; overlap is
    /// LayeredLayout's job, and the structure stage reports it.
    static double[] nonNegative(double[] m) {
        for (int i = 0; i < m.length; i++) {
            if (m[i] < 0) {
                m[i] = 0;
            }
        }
        return m;
    }
}
