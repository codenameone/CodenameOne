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

import com.codename1.art.ArtNode;
import com.codename1.art.GroupNode;
import java.util.ArrayList;
import java.util.List;

/// Stage 4: settles each container's Codename One layout.
///
/// What the design says outright wins over what the structure stage inferred: a Figma frame
/// with auto layout is a box with its own spacing and padding, a Sketch group with an
/// inferred layout is a row or a column. Overrides win over both. The stage then shapes the
/// screen itself -- toolbar to the north, tab bar to the south, the rest in a scrolling
/// column -- and names the fields the generated form keeps.
final class LayoutStage {
    /// Finds the screens that are a popup over another form: a layer on top of the others that
    /// covers the screen with a see-through dark (or light) fill and holds the popup. Kits draw a
    /// sheet or dialog this way, over a copy of the form it opens from. The layer stays in the
    /// form, so the screen looks as designed, and a tap on it outside the popup dismisses it.
    static void markOverlays(ImportSession s, DNode root) {
        paintOrder(root);
        markOverlays(s, root, root);
    }

    private static void markOverlays(ImportSession s, DNode root, DNode n) {
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            if (n.layout == DNode.Layout.LAYERED && i > 0 && isScrim(root, c)) {
                c.overlay = true;
                DNode popup = c.children.get(0);
                if (c.children.size() == 1 && popup.bottom() >= c.bottom() - 2 && popup.w >= c.w * 0.9) {
                    // A sheet: it stays on the bottom edge whatever the screen's height.
                    c.layout = DNode.Layout.BORDER;
                    c.layoutLocked = true;
                    popup.slot = "SOUTH";
                }
                s.issue(STAGE, Issue.Severity.INFO, c, "overlay",
                        "\"" + nm(popup) + "\" is a popup over the screen: \"" + nm(c)
                                + "\" dims the form under it. A tap outside the popup closes it.",
                        "Accept, or show the popup from the form it opens over with a Sheet or Dialog.");
                continue;
            }
            markOverlays(s, root, c);
        }
    }

    /// Children of a LayeredLayout overlap, so they go in the order the design paints them;
    /// the reading order the structure stage sorted them into would put a backdrop on top.
    static void paintOrder(DNode n) {
        if (n.layout == DNode.Layout.LAYERED) {
            java.util.List<DNode> l = n.children;
            for (int i = 1; i < l.size(); i++) {
                DNode k = l.get(i);
                int j = i - 1;
                while (j >= 0 && zOf(l.get(j)) > zOf(k)) {
                    l.set(j + 1, l.get(j));
                    j--;
                }
                l.set(j + 1, k);
            }
        }
        for (int i = 0; i < n.children.size(); i++) {
            paintOrder(n.children.get(i));
        }
    }

    /// A group the structure stage made up has no paint order of its own: it paints where its
    /// first child does.
    private static int zOf(DNode n) {
        if (n.z > 0 || n.children.isEmpty()) {
            return n.z;
        }
        int z = Integer.MAX_VALUE;
        for (int i = 0; i < n.children.size(); i++) {
            z = Math.min(z, zOf(n.children.get(i)));
        }
        return z;
    }

    private static String nm(DNode n) {
        return n.name == null ? n.id : n.name;
    }

    static boolean isScrim(DNode root, DNode c) {
        if (c.children.isEmpty() || c.background == null) {
            return false;
        }
        boolean covers = c.w >= root.w * 0.95 && c.h >= root.h * 0.9;
        boolean seeThrough = c.backgroundAlpha > 0.05 && c.backgroundAlpha < 0.9;
        double area = 0;
        for (int i = 0; i < c.children.size(); i++) {
            area += c.children.get(i).w * c.children.get(i).h;
        }
        // The popup leaves most of the screen to the dimmed form. A designer's name for it says
        // so too, when the backdrop is opaque or a blur that did not come through.
        return covers && (seeThrough || namedPopup(c)) && area < c.w * c.h * 0.75;
    }

    private static final String[] POPUP_WORDS = {"dialog", "popup", "pop-up", "pop up", "modal", "sheet", "alert",
        "overlay", "scrim", "backdrop"};

    /// Whether the layer or the one it holds is named like a popup.
    static boolean namedPopup(DNode c) {
        if (named(c.name)) {
            return true;
        }
        for (int i = 0; i < c.children.size(); i++) {
            if (named(c.children.get(i).name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean named(String name) {
        if (name == null) {
            return false;
        }
        String l = Text.lower(name);
        for (String w : POPUP_WORDS) {
            if (l.contains(w)) {
                return true;
            }
        }
        return false;
    }

    static final String STAGE = "layout";
    private final ImportSession session;
    private final List<String> usedFields = new ArrayList<String>();

    LayoutStage(ImportSession session) {
        this.session = session;
    }

    void run(DNode root) {
        hoistWrapper(root);
        wrapLongText(root, root);
        visit(root);
        // A design taller than a phone is a page that scrolls, with no height to spare on any.
        if (root.h <= root.w * (root.w < 600 ? 2.5 : 1.5)) {
            free(root);
        }
        stretchRows(root);
        fitToScreen(root, root);
        screen(root);
        place(root, root, true);
        freeHeight(root, root);
        room(root);
        scroll(root);
        name(root);
    }

    /// Decides what scrolls when the window is lower than the screen: the container that fills
    /// it, or each of the panes that share its width, a side menu and what it opens. A header or
    /// a footer stays, unless there is nothing else, and nothing scrolls inside what scrolls.
    private static void scroll(DNode n) {
        if (n.scrolls || !n.isContainer() || n.role == DNode.Role.BUTTON || n.layout == DNode.Layout.LAYERED) {
            return;
        }
        if (!panes(n)) {
            n.scrolls = true;
            return;
        }
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            if (n.children.size() == 1 || !"NORTH".equals(c.slot) && !"SOUTH".equals(c.slot)) {
                scroll(c);
            }
        }
    }

    /// Whether what scrolls is in one or more of a container's children, and not all of it.
    private static boolean panes(DNode n) {
        return n.layout == DNode.Layout.BORDER || n.layout == DNode.Layout.BOX_X
                || n.layout == DNode.Layout.GRID && n.fixedColumns && n.columns >= n.children.size();
    }

    /// How much height is needed to reach all that is in `n`, given that `scroll` finds what
    /// scrolls there: what does not scroll needs its own.
    private static double needs(DNode n) {
        if (n.children.isEmpty() && n.text == null) {
            // A picture, a map or a space gives way.
            return 0;
        }
        if (!n.isContainer() || n.role == DNode.Role.BUTTON || n.layout == DNode.Layout.LAYERED) {
            return n.h;
        }
        if (!panes(n)) {
            return 0;
        }
        double edges = 0;
        double most = 0;
        for (DNode c : n.children) {
            if (n.children.size() > 1 && ("NORTH".equals(c.slot) || "SOUTH".equals(c.slot))) {
                edges += c.before + c.h;
            } else {
                most = Math.max(most, needs(c));
            }
        }
        return edges + most;
    }

    /// Whether a phone much shorter than the design still shows, or scrolls to, all of a screen
    /// that has this much on it that stays where it is.
    private static boolean fits(DNode root, double height) {
        return height <= Math.min(root.h, root.w * 2) / 2;
    }

    /// Splits a column where the page leaves its free height, so that it stays there on a
    /// taller or a shorter screen: what is before the space scrolls, what is after it keeps to
    /// the bottom, and what has space on both sides is in the middle.
    private void freeHeight(DNode root, DNode n) {
        keepHeight(root, n);
        for (int i = 0; i < n.children.size(); i++) {
            freeHeight(root, n.children.get(i));
        }
        if (n.layout != DNode.Layout.BOX_Y || n.layoutLocked || n.role == DNode.Role.BUTTON) {
            return;
        }
        List<List<DNode>> parts = new ArrayList<List<DNode>>();
        parts.add(new ArrayList<DNode>());
        for (DNode c : n.children) {
            if (c.freeBefore) {
                parts.add(new ArrayList<DNode>());
            }
            parts.get(parts.size() - 1).add(c);
        }
        if (n.freeAfter) {
            parts.add(new ArrayList<DNode>());
        }
        int last = parts.size() - 1;
        boolean screen = n == root || n.scrolls; // NOPMD CompareObjectsWithEquals - the root itself
        if (last == 0) {
            growing(root, n, screen);
            return;
        }
        if (last == 1 && parts.get(1).isEmpty()) {
            return;
        }
        double fixed = parts.get(last).isEmpty() ? 0 : heightOf(parts.get(last));
        if (last > 1 && !parts.get(0).isEmpty()) {
            fixed += heightOf(parts.get(0));
        }
        if (n.children.size() > parts.get(last).size() && !fits(root, fixed)) {
            // It would cover the rest on a shorter screen: the column scrolls as a whole.
            return;
        }
        n.scrolls = false;
        if (n.ownPadding != null) {
            n.padding[0] = n.ownPadding[0];
            n.padding[2] = n.ownPadding[1];
        }
        // What the space above and below the middle part differ by, which its centre is off.
        double top = parts.get(0).isEmpty() ? n.y + n.padding[0] : bottomOf(parts.get(0));
        double bottom = parts.get(last).isEmpty() ? n.bottom() - n.padding[2] : parts.get(last).get(0).y;
        n.children.clear();
        List<DNode> middle = new ArrayList<DNode>();
        for (int i = last == 1 ? 0 : 1; i < Math.max(1, last); i++) {
            middle.addAll(parts.get(i));
        }
        if (last > 1 && !parts.get(0).isEmpty()) {
            n.children.add(part(n, screen, parts.get(0), "Top", "NORTH"));
        }
        if (!middle.isEmpty()) {
            double above = middle.get(0).y - top;
            double below = bottom - bottomOf(middle);
            DNode m = part(n, screen, middle, "Content", "CENTER");
            m.scrolls = screen;
            if (last > 1) {
                m.centerMain = true;
                m.padding[above < below ? 2 : 0] += Math.abs(above - below);
                // Its distance from its neighbours on a short screen, the same on both sides.
                double near = n.gapLocked ? spacing(n) : Math.max(0, Math.min(spacing(n), Math.min(above, below)));
                m.padding[0] += near;
                m.padding[2] += near;
            }
            n.children.add(m);
        }
        if (!parts.get(last).isEmpty()) {
            DNode s = part(n, screen, parts.get(last), "Bottom", "SOUTH");
            if (last == 1) {
                // Content that fills the screen keeps its distance.
                double end = parts.get(0).isEmpty() ? top : bottomOf(parts.get(0));
                s.padding[0] = n.gapLocked ? spacing(n) : Math.max(0, Math.min(spacing(n), bottom - end));
            }
            if (n.children.isEmpty()) {
                // An edge may be as high as all of a border layout, whose padding it then covers.
                s.padding[0] += n.padding[0];
                s.padding[2] += n.padding[2];
                n.padding[0] = 0;
                n.padding[2] = 0;
            }
            n.children.add(s);
        }
        n.layout = DNode.Layout.BORDER;
        if (screen) {
            n.padding[1] = 0;
            n.padding[3] = 0;
        }
        session.log("layout: " + n.name + " keeps its free height where the design has it");
    }

    /// A column with a child that takes the height the others leave: what is before it stays at
    /// the top, what is after it at the bottom, and it is, or is in, what scrolls between them.
    private void growing(DNode root, DNode n, boolean screen) {
        int grow = -1;
        for (int i = 0; i < n.children.size(); i++) {
            if (n.children.get(i).grow) {
                grow = grow == -1 ? i : -2;
            }
        }
        if (grow < 0 || !"VERTICAL".equals(mode(n))) {
            return;
        }
        if (n.children.size() < 2 && n.children.get(0).layout != DNode.Layout.BORDER) {
            // It has all of the height as it is, and only needs it for what it has in its middle
            // or at its bottom.
            return;
        }
        List<DNode> ch = new ArrayList<DNode>(n.children);
        DNode g = ch.get(grow);
        double edges = 0;
        for (DNode c : ch) {
            edges += c == g ? 0 : c.before + c.h; // NOPMD CompareObjectsWithEquals - identity
        }
        if (!fits(root, edges)) {
            return;
        }
        n.children.clear();
        n.layout = DNode.Layout.BORDER;
        n.scrolls = false;
        edge(n, ch.subList(0, grow), "Top", "NORTH");
        DNode m = g;
        // What has its children apart needs the height itself; the walker gives it its margins.
        boolean apart = g.layout == DNode.Layout.BORDER && !g.alignLocked;
        if (g.align != DNode.Align.FILL && !apart || !fits(root, edges + needs(g))) {
            // The middle of a border layout is as wide as it is, and may not scroll by itself.
            double before = g.before;
            m = part(n, false, java.util.Collections.singletonList(g), "Content", "CENTER");
            m.before = before;
        }
        m.slot = "CENTER";
        m.scrolls = screen && m.layout == DNode.Layout.BOX_Y;
        n.children.add(m);
        edge(n, ch.subList(grow + 1, ch.size()), "Bottom", "SOUTH");
    }

    /// Nothing in a column grows when the column scrolls as a whole: it keeps what the design has
    /// around its children.
    private void keepHeight(DNode root, DNode n) {
        int growing = 0;
        double edges = 0;
        for (DNode c : n.children) {
            if (c.grow) {
                growing++;
            } else {
                edges += c.before + c.h;
            }
        }
        if (n.layout == DNode.Layout.BOX_Y && n.ownPadding != null && growing > 0 && (growing > 1 || !fits(root, edges))) {
            still(n);
        }
    }

    private static void still(DNode n) {
        if (n.layout != DNode.Layout.BOX_Y) {
            return;
        }
        for (DNode c : n.children) {
            if (c.grow) {
                c.grow = false;
                c.freeAfter = false;
                for (DNode k : c.children) {
                    k.freeBefore = false;
                }
                still(c);
            }
        }
    }

    /// Adds what a column has before or after the child that grows. An edge holds one component
    /// and stretches it, so several, or one that is not as wide as the column, are in a column
    /// of their own there.
    private void edge(DNode n, List<DNode> items, String name, String slot) {
        if (items.isEmpty()) {
            return;
        }
        DNode c = items.get(0);
        if (items.size() == 1 && !c.alignLocked && Math.abs(c.x - n.x - n.padding[3]) <= 1
                && Math.abs(n.right() - n.padding[1] - c.right()) <= 1) {
            c.slot = slot;
            n.children.add(c);
            return;
        }
        double before = c.before;
        DNode p = part(n, false, items, name, slot);
        p.before = before;
        n.children.add(p);
    }

    /// The page's own distance between a column's children; what was measured between them
    /// includes the free height.
    private static double spacing(DNode n) {
        return n.flow == null || n.gapLocked ? n.gap : ImportSession.dbl(n.flow.getAttribute("itemSpacing"), n.gap);
    }

    private static String mode(DNode n) {
        return n.flow == null ? null : n.flow.getAttribute("layoutMode");
    }

    private static double heightOf(List<DNode> l) {
        return bottomOf(l) - l.get(0).y;
    }

    private static double bottomOf(List<DNode> l) {
        double b = -Double.MAX_VALUE;
        for (DNode d : l) {
            b = Math.max(b, d.bottom());
        }
        return b;
    }

    /// Part of a column as a column of its own. The parts of a screen are as wide as it is.
    private DNode part(DNode n, boolean screen, List<DNode> children, String name, String slot) {
        DNode p = StructureStage.union(children, n.id + "-" + Text.lower(name));
        p.name = name;
        p.x = screen ? n.x : n.x + n.padding[3];
        p.w = screen ? n.w : n.w - n.padding[1] - n.padding[3];
        p.children.addAll(children);
        p.role = DNode.Role.CONTAINER;
        p.confidence = 1;
        p.reason = "the " + Text.lower(name) + " of a column with free height";
        // Only the distances are the part's own. Which side of the column each child is at is
        // known: a child alone would be as wide as the part.
        List<DNode.Align> sides = new ArrayList<DNode.Align>();
        List<Double> indents = new ArrayList<Double>();
        for (DNode c : children) {
            sides.add(c.align);
            indents.add(Double.valueOf(c.indent));
        }
        measure(n, p);
        p.padding[1] = screen ? n.padding[1] : 0;
        p.padding[3] = screen ? n.padding[3] : 0;
        for (int i = 0; i < sides.size(); i++) {
            children.get(i).align = sides.get(i);
            children.get(i).indent = indents.get(i).doubleValue();
        }
        set(p);
        p.slot = slot;
        return p;
    }

    /// Gives text the room the design has. Around words that only happen to be short the
    /// design's own space is measured as padding, and a device font a little wider would be cut
    /// short or wrapped by it; it is the text's to grow into.
    private static void room(DNode n) {
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            room(c);
            // A row as wide as what is in it has the same room on both sides. In a column that is
            // wider, it is where the column has it.
            if (c.layout == DNode.Layout.BOX_X && c.centerMain && atStart(n, c)) {
                c.centerMain = false;
            }
        }
        if (n.children.isEmpty() || n.role == DNode.Role.BUTTON || n.role == DNode.Role.TEXT_FIELD) {
            return;
        }
        if (n.layout == DNode.Layout.BOX_X) {
            double left = n.children.get(0).x - n.x;
            double right = n.right() - n.children.get(n.children.size() - 1).right();
            n.centerMain = !n.scrollX && (centred(n) || Math.abs(left - right) <= Math.max(2, n.w * 0.02));
            if (!n.centerMain && !auto(n)) {
                n.padding[1] = Math.min(n.padding[1], n.padding[3]);
            }
        } else if (n.layout == DNode.Layout.BOX_Y && measured(n)) {
            double inner = n.w - n.padding[1] - n.padding[3];
            for (DNode c : n.children) {
                if (c.align == DNode.Align.CENTER && !c.alignLocked && c.layout == DNode.Layout.BOX_Y && c.w >= inner / 2
                        && !c.children.isEmpty() && !c.children.get(0).children.isEmpty()) {
                    // As wide as its style says, which what is in it does not make it.
                    c.align = DNode.Align.FILL;
                    c.indent = Math.max(0, c.x - n.x - n.padding[3]);
                }
            }
            double solid = -Double.MAX_VALUE;
            for (DNode c : n.children) {
                if (!loose(c)) {
                    solid = Math.max(solid, c.right());
                }
            }
            double pad = Math.min(n.padding[1], solid > n.x ? Math.max(0, n.right() - solid) : n.padding[3]);
            if (pad < n.padding[1] - 0.5) {
                n.padding[1] = pad;
                for (DNode c : n.children) {
                    if (loose(c) && c.align == DNode.Align.FILL && !c.alignLocked) {
                        c.align = DNode.Align.LEFT;
                        c.indent = Math.max(0, c.x - n.x - n.padding[3]);
                    }
                }
            }
        }
    }

    /// Whether the design says a row has its free space on both sides. The words in it may be
    /// drawn narrower than their box there, and are off its middle then.
    private static boolean centred(DNode n) {
        return auto(n) && n.source != null && "CENTER".equals(primary(n)) && !hugs(n)
                && !"HUG".equals(n.source.getAttribute("layoutSizingHorizontal"));
    }

    /// Whether a row that has the same room on both sides of what is in it is at the start of a
    /// wider place in `n` all the same.
    private static boolean atStart(DNode n, DNode row) {
        boolean said = auto(row) && row.source != null && !"CENTER".equals(primary(row));
        if (n.layout == DNode.Layout.BORDER) {
            return said && "CENTER".equals(row.slot) && hugs(row);
        }
        if (n.layout != DNode.Layout.BOX_Y || row.align != DNode.Align.LEFT && row.align != DNode.Align.FILL) {
            return false;
        }
        if (row.align == DNode.Align.LEFT && row.w < n.w - n.padding[1] - n.padding[3] - 2) {
            // The middle of the row is not the middle of the column.
            row.padding[1] = Math.max(0, row.right() - row.children.get(row.children.size() - 1).right());
            row.padding[3] = Math.max(0, row.children.get(0).x - row.x);
            return true;
        }
        if (!hugs(row)) {
            return false;
        }
        // The widest of several centred rows is as wide as their column was measured to be.
        return row.align == DNode.Align.LEFT || n.padding[1] > n.padding[3] + 2
                || said && (auto(n) || !"HUG".equals(row.source.getAttribute("layoutSizingHorizontal")));
    }

    /// Whether a row is only as wide as what is in it, and the padding the design gives it.
    private static boolean hugs(DNode row) {
        double pad = own(row, "paddingLeft") + own(row, "paddingRight");
        return row.children.get(0).x - row.x + row.right() - row.children.get(row.children.size() - 1).right() < pad + 1;
    }

    /// Puts what is in the design's own rows and columns where they have it, once every node's
    /// layout is known. `widens` is whether the node is wider on a wider screen: a row's free
    /// space is then between its children, and otherwise a part of the row, as it was drawn.
    private void place(DNode root, DNode n, boolean widens) {
        if (n.role == DNode.Role.BUTTON || n.role == DNode.Role.TEXT_FIELD) {
            return;
        }
        if (auto(n) && !n.layoutLocked && !n.scrollX) {
            if (n.layout == DNode.Layout.BOX_Y) {
                sides(n, widens);
            } else if (n.layout == DNode.Layout.BOX_X && n.role != DNode.Role.TABS && n.right() <= root.right() + 1) {
                if (widens) {
                    ownSides(n);
                    spread(n);
                } else {
                    asDrawn(n);
                }
            }
        }
        for (DNode c : n.children) {
            place(root, c, widens && (n.layout == DNode.Layout.BOX_Y ? c.align == DNode.Align.FILL
                    : n.layout == DNode.Layout.BORDER ? !"WEST".equals(c.slot) && !"EAST".equals(c.slot)
                            && (n.role != DNode.Role.TOOLBAR || FormWalker.fillsNaturally(c))
                    : n.layout == DNode.Layout.GRID || n.layout == DNode.Layout.LAYERED && c.w >= n.w * 0.6));
        }
    }

    /// Which side of a column each child is at. The structure stage measured that against the
    /// room the widest of them leaves, and Figma leaves out a padding of zero.
    private void sides(DNode n, boolean widens) {
        if (widens) {
            ownSides(n);
        } else {
            double left = n.w;
            double right = n.w;
            for (DNode c : n.children) {
                left = Math.min(left, Math.max(0, c.x - n.x));
                right = Math.min(right, Math.max(0, n.right() - c.right()));
            }
            n.padding[1] = right;
            n.padding[3] = left;
        }
        double inner = n.w - n.padding[1] - n.padding[3];
        for (DNode c : n.children) {
            String side = n.flow.getAttribute("counterAxisAlignItems");
            if (c.alignLocked) {
                continue;
            }
            if (c.w >= inner - 2 || c.source != null && ("STRETCH".equals(c.source.getAttribute("layoutAlign"))
                    || "FILL".equals(c.source.getAttribute("layoutSizingHorizontal")))) {
                c.align = DNode.Align.FILL;
            } else {
                // What stands for a frame the import has left out is where it was in that frame,
                // which is what the column has at its middle or its end.
                if (c.source != null && !holds(n.flow, c.source)) {
                    side = null;
                }
                if ("CENTER".equals(side)) {
                    c.align = session.fillWidth && c.w >= inner * 0.8 ? DNode.Align.FILL : DNode.Align.CENTER;
                } else {
                    c.align = "MAX".equals(side) ? DNode.Align.RIGHT : DNode.Align.LEFT;
                }
            }
            c.indent = Math.max(0, c.x - n.x - n.padding[3]);
        }
    }

    /// Whether a layer is directly in another.
    private static boolean holds(ArtNode parent, ArtNode layer) {
        if (parent instanceof GroupNode) {
            for (ArtNode a : ((GroupNode) parent).getChildren()) {
                if (a == layer) { // NOPMD CompareObjectsWithEquals - identity
                    return true;
                }
            }
        }
        return false;
    }

    /// The padding the design gives a node at its sides.
    private static void ownSides(DNode n) {
        n.padding[1] = own(n, "paddingRight") + n.insetRight;
        n.padding[3] = own(n, "paddingLeft") + n.insetLeft;
    }

    /// Keeps the free space of a row that is as wide as it was drawn on every screen, and the
    /// distances between its children unless the user set them.
    private static void asDrawn(DNode n) {
        for (int i = 1; i < n.children.size() && !n.gapLocked; i++) {
            n.children.get(i).before = Math.max(0, n.children.get(i).x - n.children.get(i - 1).right());
        }
        n.padding[1] = Math.max(0, n.right() - n.children.get(n.children.size() - 1).right());
        n.padding[3] = Math.max(0, n.children.get(0).x - n.x);
    }

    /// A distance of the node's own auto layout. Figma leaves out what is zero, and the node's
    /// measured padding is then its free space.
    private static double own(DNode n, String attribute) {
        return auto(n) ? ImportSession.dbl(n.flow.getAttribute(attribute), 0) : 0;
    }

    /// Whether the design itself lays the node out, and says how: not a page, nor only measured.
    static boolean auto(DNode n) {
        return n.flow != null && n.flow.getAttribute("layoutMode") != null && n.flow.getAttribute("html.tag") == null;
    }

    private static String primary(DNode n) {
        return n.flow == null ? null : n.flow.getAttribute("primaryAxisAlignItems");
    }

    /// Whether a browser laid the node out: its box, and its children's, are then the boxes of
    /// their elements, and not only as big as what is drawn.
    static boolean measured(DNode n) {
        if (n.flow != null || n.source != null) {
            return (n.flow != null ? n.flow : n.source).getAttribute("html.tag") != null;
        }
        for (DNode c : n.children) {
            if (c.ink > 0 || measured(c)) {
                return true;
            }
        }
        return false;
    }

    /// A text as wide as its words, which nothing drawn holds to that width.
    private static boolean loose(DNode c) {
        return c.role == DNode.Role.LABEL && c.text != null && c.textAlign < 0 && c.background == null
                && c.borderColor == null && (c.ink == 0 || c.w <= c.ink + 1);
    }

    private void visit(DNode n) {
        for (int i = 0; i < n.children.size(); i++) {
            visit(n.children.get(i));
        }
        fromSource(n);
        set(n);
        if (n.isContainer() && n.layout == DNode.Layout.NONE) {
            n.layout = DNode.Layout.BOX_Y;
        }
        if (n.role == DNode.Role.BUTTON || n.role == DNode.Role.TEXT_FIELD) {
            // A button's text and icon become one component, not a container of them.
            n.layout = DNode.Layout.NONE;
        }
    }

    /// Gives a node the layout, the distances and the side the user set for it. The groups the
    /// import makes have an id as well.
    private void set(DNode n) {
        ImportSession.Override o = session.overrides.get(n.id);
        if (o != null) {
            if (o.layout != null) {
                n.layout = o.layout;
                n.layoutLocked = true;
                n.fixedColumns = false;
                if (n.layout != DNode.Layout.BORDER) {
                    ungroup(n);
                }
                if (n.layout == DNode.Layout.GRID && n.columns < 1) {
                    n.columns = Math.max(1, Math.min(4, n.children.size()));
                }
            }
            if (o.columns != null) {
                n.columns = o.columns.intValue();
                n.fixedColumns = false;
            }
            if (o.gap != null) {
                setGap(n, o.gap.doubleValue());
                for (DNode c : n.children) {
                    if (beside(n, c)) {
                        setGap(c, n.gap);
                    }
                }
            }
            if (o.align != null) {
                n.align = o.align;
                n.alignLocked = true;
            }
        }
    }

    private static void setGap(DNode n, double gap) {
        n.gap = gap;
        n.gapLocked = true;
        for (int i = 1; i < n.children.size(); i++) {
            n.children.get(i).before = gap;
        }
    }

    /// Whether a child is several of the design's own, put together for one side of the row.
    private static boolean beside(DNode n, DNode c) {
        return c.source == null && c.flow != null && c.flow == n.flow; // NOPMD CompareObjectsWithEquals - identity
    }

    /// Gives a row back the children `group` put together, for a layout that has no sides.
    private static void ungroup(DNode n) {
        List<DNode> ch = new ArrayList<DNode>(n.children);
        n.children.clear();
        for (DNode c : ch) {
            if (beside(n, c)) {
                c.children.get(0).before = c.before;
                n.children.addAll(c.children);
            } else {
                c.slot = null;
                n.children.add(c);
            }
        }
    }

    /// Measures part of the column `n` as a column of its own, and leaves what the user set for
    /// `n` and for what is in it as it was set.
    private void measure(DNode n, DNode part) {
        List<DNode.Align> sides = new ArrayList<DNode.Align>();
        for (DNode c : part.children) {
            sides.add(c.align);
        }
        new StructureStage(session).column(part);
        if (n.gapLocked) {
            setGap(part, n.gap);
        }
        for (int i = 0; i < sides.size(); i++) {
            if (part.children.get(i).alignLocked) {
                part.children.get(i).align = sides.get(i);
            }
        }
    }

    /// Figma auto layout and Sketch's inferred group layout are the designer's own answer.
    private void fromSource(DNode n) {
        ArtNode s = n.source;
        if (s == null || n.flow != null || n.layoutLocked || n.children.isEmpty()) {
            return;
        }
        n.flow = s;
        String mode = s.getAttribute("layoutMode");
        if (s.getAttribute("html.tag") != null) {
            fromPage(n, s, mode);
            return;
        }
        if ("HORIZONTAL".equals(mode) || "VERTICAL".equals(mode)) {
            boolean wrap = "WRAP".equals(s.getAttribute("layoutWrap"));
            n.layout = wrap ? DNode.Layout.FLOW : "HORIZONTAL".equals(mode) ? DNode.Layout.BOX_X : DNode.Layout.BOX_Y;
            n.gap = ImportSession.dbl(s.getAttribute("itemSpacing"), n.gap);
            n.padding[0] = ImportSession.dbl(s.getAttribute("paddingTop"), n.padding[0]);
            n.padding[1] = ImportSession.dbl(s.getAttribute("paddingRight"), n.padding[1]);
            n.padding[2] = ImportSession.dbl(s.getAttribute("paddingBottom"), n.padding[2]);
            n.padding[3] = ImportSession.dbl(s.getAttribute("paddingLeft"), n.padding[3]);
            n.centerCross = "CENTER".equals(s.getAttribute("counterAxisAlignItems"));
            boolean anyAbsolute = false;
            for (int i = 0; i < n.children.size(); i++) {
                DNode c = n.children.get(i);
                c.before = i == 0 ? 0 : n.gap;
                ArtNode cs = c.source;
                if (cs == null) {
                    continue;
                }
                if ("ABSOLUTE".equals(cs.getAttribute("layoutPositioning"))) {
                    anyAbsolute = true;
                }
                boolean fill = "STRETCH".equals(cs.getAttribute("layoutAlign"))
                        || "FILL".equals(cs.getAttribute(n.layout == DNode.Layout.BOX_X ? "layoutSizingVertical" : "layoutSizingHorizontal"));
                if (fill && n.layout == DNode.Layout.BOX_Y && !c.alignLocked) {
                    c.align = DNode.Align.FILL;
                }
                if ("1".equals(cs.getAttribute("layoutGrow"))
                        || "FILL".equals(cs.getAttribute(n.layout == DNode.Layout.BOX_X ? "layoutSizingHorizontal" : "layoutSizingVertical"))) {
                    c.grow = true;
                }
            }
            if (anyAbsolute) {
                n.layout = DNode.Layout.LAYERED;
            }
            if (n.layout == DNode.Layout.BOX_X) {
                growingRow(n);
            } else if (n.layout == DNode.Layout.BOX_Y) {
                n.ownPadding = new double[]{ImportSession.dbl(s.getAttribute("paddingTop"), 0),
                    ImportSession.dbl(s.getAttribute("paddingBottom"), 0)};
                distances(n);
            }
            session.log("layout: " + n.name + " uses the design's auto layout (" + Text.lower(n.layout.name()) + ")");
            return;
        }
        String axis = s.getAttribute("groupLayout.axis");
        if (axis != null && (n.layout == DNode.Layout.BOX_X || n.layout == DNode.Layout.BOX_Y)) {
            n.layout = "0".equals(axis) ? DNode.Layout.BOX_X : DNode.Layout.BOX_Y;
        }
    }

    /// Marks where the screen's column leaves its free height, as the reader of a page does:
    /// before its children, after them or between them, or where an empty layer takes it, which
    /// draws nothing. Only the screen is as high as the phone, and in it what grows: any other
    /// column is as high as the design has it.
    private static void free(DNode n) {
        if (n.ownPadding == null || n.layout != DNode.Layout.BOX_Y || n.layoutLocked || n.children.isEmpty()) {
            return;
        }
        boolean grows = false;
        for (DNode c : n.children) {
            grows |= c.grow;
        }
        if (!grows) {
            justified(n);
        }
        for (int i = n.children.size() - 1; i >= 0 && n.children.size() > 1; i--) {
            DNode c = n.children.get(i);
            if (c.role == DNode.Role.SPACER && c.grow) {
                n.children.remove(i);
                if (i < n.children.size()) {
                    n.children.get(i).freeBefore = true;
                } else {
                    n.freeAfter = true;
                }
            }
        }
        for (DNode c : n.children) {
            if (c.grow) {
                free(c);
            }
        }
    }

    /// The free height of a column that has its children at its end, in its middle or far apart.
    private static void justified(DNode n) {
        String primary = primary(n);
        DNode first = n.children.get(0);
        DNode last = n.children.get(n.children.size() - 1);
        double top = first.y - n.y - n.ownPadding[0];
        double bottom = n.bottom() - n.ownPadding[1] - last.bottom();
        if ("CENTER".equals(primary) || "MAX".equals(primary)) {
            first.freeBefore = top > 1;
            n.freeAfter = first.freeBefore && "CENTER".equals(primary);
        } else if ("SPACE_BETWEEN".equals(primary)) {
            // A status bar that was left out had the edge, and there is space next to it.
            first.freeBefore = top > 1;
            n.freeAfter = bottom > 1;
            for (int i = 1; i < n.children.size(); i++) {
                n.children.get(i).freeBefore = true;
            }
        }
    }

    /// The distances in a column with an empty layer in it, or with its children far apart, are
    /// not the design's one gap, nor those around children in its middle its padding.
    private static void distances(DNode n) {
        String primary = primary(n);
        boolean between = "SPACE_BETWEEN".equals(primary);
        if ("CENTER".equals(primary) || "MAX".equals(primary)) {
            n.padding[0] = Math.max(0, n.children.get(0).y - n.y);
            n.padding[2] = Math.max(0, n.bottom() - n.children.get(n.children.size() - 1).bottom());
        }
        boolean skipped = false;
        double end = n.y + n.padding[0];
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            if (c.role == DNode.Role.SPACER) {
                skipped = true;
                continue;
            }
            if (skipped || between && i > 0) {
                c.before = Math.max(0, c.y - end);
            }
            skipped = false;
            end = c.bottom();
        }
    }

    /// A page's own layout. The browser says where every element is, margins and all, so the
    /// distances the structure stage measured stand; what the style sheet adds is which child
    /// takes the free space, and that a row wraps or is made of equal parts.
    private void fromPage(DNode n, ArtNode s, String mode) {
        if (mode == null || n.layout == DNode.Layout.LAYERED) {
            return;
        }
        n.centerCross = "CENTER".equals(s.getAttribute("counterAxisAlignItems"));
        int growing = 0;
        for (DNode c : n.children) {
            c.grow = c.source != null && "1".equals(c.source.getAttribute("layoutGrow"));
            growing += c.grow ? 1 : 0;
        }
        if (n.layout == DNode.Layout.BOX_Y && n.role != DNode.Role.BUTTON) {
            // Free height before the first child or after the last is not the column's padding.
            if (n.children.get(0).freeBefore) {
                n.padding[0] = Math.min(n.padding[0], ImportSession.dbl(s.getAttribute("paddingTop"), 0));
            }
            if (n.freeAfter) {
                n.padding[2] = Math.min(n.padding[2], ImportSession.dbl(s.getAttribute("paddingBottom"), 0));
            }
        }
        if ("VERTICAL".equals(mode) || n.layout == DNode.Layout.GRID || n.layout == DNode.Layout.BOX_Y) {
            return;
        }
        int count = n.children.size();
        boolean grid = s.getAttribute("gridColumns") != null;
        if (count > 1 && grid && equalParts(n)) {
            columns(n);
        } else if (growing > 0) {
            growingRow(n);
        } else if ("WRAP".equals(s.getAttribute("layoutWrap")) && !grid) {
            n.layout = DNode.Layout.FLOW;
        }
        session.log("layout: " + n.name + " uses the page's own layout (" + Text.lower(n.layout.name()) + ")");
    }

    /// Lays out a row in which something takes the free space. A row holds one component that
    /// does, with what is beside it on its sides. Several share the row when they are equal
    /// parts of it, or tabs about as wide as each other. Each tab is a component of the bar, so
    /// none may be put in a group with others.
    private void growingRow(DNode n) {
        int count = n.children.size();
        int growing = 0;
        int first = -1;
        for (int i = 0; i < count; i++) {
            if (n.children.get(i).grow) {
                growing++;
                first = first < 0 ? i : first;
            }
        }
        boolean tabs = n.role == DNode.Role.TABS;
        // A side of the row holds one component.
        boolean groups = first > 1 || count - first > 2;
        if (growing > 1 && (tabs && alike(n) || growing == count && equalParts(n))) {
            columns(n);
        } else if ((tabs || growing > 1) && groups) {
            n.layout = DNode.Layout.BOX_X;
        } else if (growing > 0) {
            n.layout = DNode.Layout.BORDER;
            assignRowSlots(n, first);
        }
    }

    /// Lays out a row whose free space is before its children or between them: "Cancel, Save" at
    /// the right, or a title and "See all" at the two ends. The sides stay at the edges at any
    /// width, and what is between them stays in the middle.
    private void spread(DNode n) {
        int count = n.children.size();
        double left = n.padding[3];
        double right = n.padding[1];
        double free = n.w - left - right;
        for (DNode c : n.children) {
            free -= c.w;
        }
        double beside = free - own(n, "itemSpacing") * (count - 1);
        // A row that hugs its children has no free space, whatever the column it is in has.
        String sizing = n.source == null ? null : n.source.getAttribute("layoutSizingHorizontal");
        boolean end = "MAX".equals(primary(n)) && beside > 2;
        // A gap the user set takes the place of the free space between them.
        boolean between = "SPACE_BETWEEN".equals(primary(n)) && count > 1 && !n.gapLocked
                && (sizing == null ? beside > 2 : !"HUG".equals(sizing) && free >= 0);
        if (!end && !between) {
            return;
        }
        asDrawn(n);
        n.padding[1] = right;
        n.padding[3] = left;
        List<DNode> ch = new ArrayList<DNode>(n.children);
        n.children.clear();
        n.layout = DNode.Layout.BORDER;
        if (end) {
            side(n, ch, "EAST");
            return;
        }
        for (DNode c : ch) {
            c.before = c == ch.get(0) || c == ch.get(count - 1) || c == ch.get(1) ? 0 : c.before; // NOPMD CompareObjectsWithEquals - identity
        }
        DNode start = ch.get(0);
        // Words may grow into the free space; what is painted keeps its width.
        side(n, ch.subList(0, 1), count == 2 && grows(start) ? "CENTER" : "WEST");
        if (count > 2) {
            DNode middle = group(n, ch.subList(1, count - 1), "CENTER");
            middle.centerMain = true;
            n.children.add(middle);
        }
        side(n, ch.subList(count - 1, count), "EAST");
    }

    /// Whether what is at the start of a row may take the free space without moving: text, or a
    /// column of it that begins at its left.
    private static boolean grows(DNode c) {
        if (c.background != null || c.borderColor != null) {
            return false;
        }
        String side = c.flow == null ? null : c.flow.getAttribute("counterAxisAlignItems");
        return c.role == DNode.Role.LABEL || auto(c) && c.layout == DNode.Layout.BOX_Y && c.role == DNode.Role.CONTAINER
                && !"CENTER".equals(side) && !"MAX".equals(side) && !FormWalker.keepsItsWidth(c);
    }

    /// Whether no child of a row is more than twice as wide as another, as tabs around a round
    /// button are, and an icon beside two buttons is not.
    private static boolean alike(DNode n) {
        double least = Double.MAX_VALUE;
        double most = 0;
        for (DNode c : n.children) {
            least = Math.min(least, c.w);
            most = Math.max(most, c.w);
        }
        return most <= 2 * least;
    }

    /// Makes a row's children its columns, each as wide as the others.
    private static void columns(DNode n) {
        n.layout = DNode.Layout.GRID;
        n.columns = n.children.size();
        n.fixedColumns = true;
        n.gap = n.children.get(1).before;
    }

    /// Whether a row's children are as wide as each other and as far apart, and fill it.
    private static boolean equalParts(DNode n) {
        List<DNode> ch = n.children;
        for (int i = 1; i < ch.size(); i++) {
            if (Math.abs(ch.get(i).w - ch.get(0).w) > 2 || Math.abs(ch.get(i).before - ch.get(1).before) > 1) {
                return false;
            }
        }
        return true;
    }

    /// A line of text drawn across most of the screen wraps on a narrower one instead of
    /// running past its edge.
    static void wrapLongText(DNode root, DNode n) {
        if (n.role == DNode.Role.LABEL && n.text != null && (n.ink > 0 ? n.ink : n.w) >= root.w * 0.6 && n.text.indexOf(' ') > 0) {
            n.multiline = true;
        }
        for (int i = 0; i < n.children.size(); i++) {
            wrapLongText(root, n.children.get(i));
        }
    }

    /// A price and a wide button, a label and a field: when a row's button or field runs to the
    /// row's far edge and takes most of it, it takes what the row has left on any screen, as
    /// the design draws it, instead of shrinking to its text.
    private void stretchRows(DNode n) {
        if (n.layout == DNode.Layout.BOX_X && n.role != DNode.Role.TOOLBAR && n.role != DNode.Role.TABS
                && !n.layoutLocked && n.children.size() >= 2 && n.children.size() <= 3) {
            for (int i = 0; i < n.children.size(); i++) {
                DNode c = n.children.get(i);
                boolean control = c.role == DNode.Role.BUTTON || c.role == DNode.Role.TEXT_FIELD;
                boolean last = i == n.children.size() - 1;
                if (control && last && c.right() >= n.right() - 2 && c.w >= n.w * 0.4) {
                    n.layout = DNode.Layout.BORDER;
                    assignRowSlots(n, i);
                    // The row spans its column, or the control would have nothing to take.
                    n.align = n.alignLocked ? n.align : DNode.Align.FILL;
                    break;
                }
            }
        }
        for (int i = 0; i < n.children.size(); i++) {
            stretchRows(n.children.get(i));
        }
    }

    /// A row whose child at `grow` stretches: what comes before it goes west, after it east.
    private void assignRowSlots(DNode n, int grow) {
        List<DNode> ch = new ArrayList<DNode>(n.children);
        n.children.clear();
        side(n, ch.subList(0, grow), "WEST");
        side(n, ch.subList(grow, grow + 1), "CENTER");
        side(n, ch.subList(grow + 1, ch.size()), "EAST");
    }

    /// Adds `items` to a side of the row. A side holds one component, so several share a row of
    /// their own there.
    private void side(DNode n, List<DNode> items, String slot) {
        if (items.isEmpty()) {
            return;
        }
        DNode d = items.size() > 1 ? group(n, items, slot) : items.get(0);
        d.slot = slot;
        n.children.add(d);
    }

    /// Several of a row's children as a row of their own, for one place in it.
    private DNode group(DNode n, List<DNode> items, String slot) {
        DNode d = StructureStage.union(items, n.id + "-" + Text.lower(slot));
        d.y = n.y + n.padding[0];
        d.h = n.h - n.padding[0] - n.padding[2];
        for (DNode c : items) {
            // The place it had in the row is the group's now.
            c.slot = null;
            d.children.add(c);
        }
        d.layout = DNode.Layout.BOX_X;
        d.gap = n.gap;
        d.flow = n.flow;
        d.centerCross = n.centerCross;
        d.reason = "what is beside the part of a row that grows";
        // Nothing in it grows: what does is beside it.
        d.layoutLocked = true;
        d.before = items.get(0).before;
        items.get(0).before = 0;
        d.slot = slot;
        set(d);
        return d;
    }

    /// Kits wrap a whole screen in one group. It paints nothing and holds everything, so its
    /// children are the screen's: only then can a toolbar and a tab bar be the screen's own.
    /// Its layout comes along: a page's one `main` has the screen's padding and its columns.
    private void hoistWrapper(DNode root) {
        while (root.children.size() == 1) {
            DNode c = root.children.get(0);
            boolean plain = c.background == null && c.gradientTo == null && c.borderColor == null && !c.shadow
                    && !c.imageBackground && !c.rasterize && c.text == null;
            // Pages nest them: a body in a root in a main.
            boolean wrapsOne = c.children.size() == 1 && measured(c) && c.children.get(0).isContainer()
                    && c.children.get(0).w >= root.w * 0.9 && c.children.get(0).h >= root.h * 0.9;
            if (!plain || c.children.size() < 2 && !wrapsOne || c.w < root.w * 0.9 || c.h < root.h * 0.9
                    || c.layout == DNode.Layout.LAYERED || hasOverlap(c)) {
                return;
            }
            fromSource(c);
            ImportSession.Override o = session.overrides.get(c.id);
            if (o != null && (o.layout != null || o.gap != null || o.columns != null)) {
                // Saved while the wrapper was a node of its own.
                session.override(root.id).takeLayout(o);
            }
            root.children.clear();
            root.children.addAll(c.children);
            root.layout = c.layout;
            root.gap = c.gap;
            root.columns = c.columns;
            root.fixedColumns = c.fixedColumns;
            root.centerCross = c.centerCross;
            root.freeAfter = c.freeAfter;
            root.flow = c.source;
            root.insetLeft = Math.max(0, c.x - root.x);
            root.insetRight = Math.max(0, root.right() - c.right());
            root.padding[0] = c.padding[0] + Math.max(0, c.y - root.y);
            root.padding[1] = c.padding[1] + root.insetRight;
            root.padding[2] = c.padding[2] + Math.max(0, root.bottom() - c.bottom());
            root.padding[3] = c.padding[3] + root.insetLeft;
            root.ownPadding = c.ownPadding == null ? null : new double[]{c.ownPadding[0] + Math.max(0, c.y - root.y),
                c.ownPadding[1] + Math.max(0, root.bottom() - c.bottom())};
        }
    }

    private static boolean hasOverlap(DNode n) {
        for (int i = 0; i < n.children.size(); i++) {
            DNode a = n.children.get(i);
            for (int j = i + 1; j < n.children.size(); j++) {
                DNode b = n.children.get(j);
                if (Math.min(a.right(), b.right()) - Math.max(a.x, b.x) > 1
                        && Math.min(a.bottom(), b.bottom()) - Math.max(a.y, b.y) > 1) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Nothing is wider than the screen. A row that runs past its right edge is a strip that
    /// scrolls sideways (the design shows its start); anything else that grew past it only
    /// because of such a row is cut back to the screen.
    static boolean fitToScreen(DNode root, DNode n) {
        // Top down: a column is cut back before its children are looked at, and what is inside
        // a strip that scrolls sideways is left as it is, since it scrolls.
        boolean cut = false;
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            boolean row = c.layout == DNode.Layout.BOX_X || c.layout == DNode.Layout.FLOW
                    || c.layout == DNode.Layout.LAYERED && c.children.size() > 2;
            // Only a strip is cut: a single layer hanging off the canvas is the designer's,
            // drawn there on purpose, and is left as it is.
            if (row && c.right() > root.right() + 1 && c.x < root.right()) {
                c.scrollX = true;
                // Kits keep the same margin on both sides of a column: a strip that starts 30
                // in ends 30 before the edge.
                double left = c.x - root.x;
                double edge = left < root.w / 3 ? root.right() - left : root.right();
                c.w = Math.max(1, edge - c.x);
                cut = true;
            }
            if (!c.scrollX && fitToScreen(root, c)) {
                cut = true;
            }
        }
        // A plain group that only grew because of a strip shrinks back around what it holds,
        // keeping its left inset on the right too, and its padding is measured again.
        boolean plain = n.background == null && n.borderColor == null && n.gradientTo == null && !n.shadow;
        if (cut && n != root && plain && !n.children.isEmpty()) { // NOPMD CompareObjectsWithEquals - the root itself
            double minX = Double.MAX_VALUE;
            double maxR = -Double.MAX_VALUE;
            for (int i = 0; i < n.children.size(); i++) {
                minX = Math.min(minX, n.children.get(i).x);
                maxR = Math.max(maxR, n.children.get(i).right());
            }
            n.w = Math.max(1, maxR + Math.max(0, minX - n.x) - n.x);
            StructureStage.padding(n);
        }
        return cut;
    }

    /// Toolbar north, tab bar south, the rest a scrolling column in the centre.
    private void screen(DNode root) {
        if (root.layoutLocked || root.layout == DNode.Layout.LAYERED) {
            return;
        }
        List<DNode> ch = root.children;
        DNode north = !ch.isEmpty() && ch.get(0).role == DNode.Role.TOOLBAR ? ch.get(0) : null;
        DNode south = ch.size() > 1 && ch.get(ch.size() - 1).role == DNode.Role.TABS ? ch.get(ch.size() - 1) : null;
        // A sheet at the bottom of the screen has its header with it, far from the top.
        if (north != null && north.freeBefore && north.y - root.y > root.h / 10) {
            north = null;
        }
        if (south != null && root.freeAfter && root.bottom() - south.bottom() > root.h / 10) {
            south = null;
        }
        if (north == null && south == null) {
            return;
        }
        if (root.ownPadding != null && (ch.get(0).freeBefore || root.freeAfter)) {
            // The bars are at the edges, and what is between them has the free height.
            root.padding[0] = root.ownPadding[0];
            root.padding[2] = root.ownPadding[1];
        }
        List<DNode> middle = new ArrayList<DNode>();
        for (int i = 0; i < ch.size(); i++) {
            DNode c = ch.get(i);
            if (c != north && c != south) { // NOPMD CompareObjectsWithEquals - identity
                middle.add(c);
            }
        }
        DNode content = StructureStage.union(middle.isEmpty() ? ch : middle, root.id + "-content");
        content.name = "Content";
        content.x = 0;
        content.w = root.w;
        content.children.addAll(middle);
        content.role = DNode.Role.CONTAINER;
        content.confidence = 1;
        content.reason = "the screen between its bars";
        measure(root, content);
        if (root.ownPadding != null) {
            content.ownPadding = new double[]{content.padding[0], content.padding[2]};
        }
        content.flow = root.flow;
        content.insetLeft = root.insetLeft;
        content.insetRight = root.insetRight;
        content.freeAfter = root.freeAfter || south != null && south.freeBefore;
        set(content);
        if (!middle.isEmpty()) {
            if (middle.get(0).freeBefore || content.freeAfter) {
                // The free height is the content's own: it reaches from bar to bar.
                double bottom = south == null ? root.bottom() - root.padding[2] : south.y;
                content.y = north == null ? root.y + root.padding[0] : north.bottom();
                content.h = bottom - content.y;
            }
            middle.get(0).before = 0;
        }
        ch.clear();
        if (north != null) {
            north.slot = "NORTH";
            north.before = 0;
            ch.add(north);
        }
        content.slot = "CENTER";
        content.scrolls = true;
        ch.add(content);
        if (south != null) {
            south.slot = "SOUTH";
            south.before = 0;
            ch.add(south);
        }
        root.layout = DNode.Layout.BORDER;
        session.log("layout: screen is a BorderLayout" + (north != null ? " with a toolbar" : "")
                + (south != null ? " with a tab bar" : ""));
    }

    /// Fields for the nodes a developer will want to reach: everything interactive, every
    /// text, every container with a real name. Names come from the design where it has them.
    private void name(DNode n) {
        ImportSession.Override o = session.overrides.get(n.id);
        String base = null;
        if (o != null && o.fieldName != null) {
            base = o.fieldName;
        } else if (n.role == DNode.Role.SCREEN) {
            base = null;
        } else if (!Text.isGenericName(n.name)) {
            base = Text.camel(n.name);
        } else if (n.role == DNode.Role.BUTTON || n.role == DNode.Role.TEXT_FIELD || n.role == DNode.Role.LABEL
                || n.role == DNode.Role.SWITCH || n.role == DNode.Role.CHECKBOX) {
            String t = n.text != null ? n.text : n.allText();
            base = Text.camel((t.length() > 0 ? firstWords(t) + " " : "") + suffix(n.role));
        } else if (n.isContainer() || n.role == DNode.Role.IMAGE || n.role == DNode.Role.ICON) {
            base = Text.camel(Text.lower(n.role.name()).replace('_', ' '));
        }
        if (base != null) {
            n.fieldName = unique(javaSafe(base));
        }
        for (int i = 0; i < n.children.size(); i++) {
            name(n.children.get(i));
        }
    }

    private static String suffix(DNode.Role r) {
        switch (r) {
            case BUTTON:
                return "button";
            case TEXT_FIELD:
                return "field";
            case SWITCH:
                return "switch";
            case CHECKBOX:
                return "check";
            default:
                return "label";
        }
    }

    static String firstWords(String t) {
        String s = t.trim();
        int words = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == ' ' && ++words == 3) {
                return s.substring(0, i);
            }
        }
        return s.length() > 24 ? s.substring(0, 24) : s;
    }

    private static final String[] RESERVED = {"abstract", "assert", "boolean", "break", "byte", "case", "catch",
        "char", "class", "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
        "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface",
        "long", "native", "new", "package", "private", "protected", "public", "return", "short", "static",
        "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
        "volatile", "while", "true", "false", "null", "title", "toolbar", "content", "layout", "style"};

    private static String javaSafe(String s) {
        for (int i = 0; i < RESERVED.length; i++) {
            if (RESERVED[i].equals(s)) {
                return s + "Item";
            }
        }
        return s;
    }

    private String unique(String base) {
        String n = base;
        int k = 2;
        while (usedFields.contains(n)) {
            n = base + k++;
        }
        usedFields.add(n);
        return n;
    }
}
