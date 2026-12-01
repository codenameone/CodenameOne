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
        stretchRows(root);
        fitToScreen(root, root);
        screen(root);
        name(root);
    }

    private void visit(DNode n) {
        for (int i = 0; i < n.children.size(); i++) {
            visit(n.children.get(i));
        }
        fromSource(n);
        ImportSession.Override o = session.overrides.get(n.id);
        if (o != null) {
            if (o.layout != null) {
                n.layout = o.layout;
                n.layoutLocked = true;
                if (n.layout == DNode.Layout.GRID && n.columns < 1) {
                    n.columns = Math.max(1, Math.min(4, n.children.size()));
                }
            }
            if (o.columns != null) {
                n.columns = o.columns.intValue();
            }
            if (o.gap != null) {
                n.gap = o.gap.doubleValue();
                for (int i = 1; i < n.children.size(); i++) {
                    n.children.get(i).before = n.gap;
                }
            }
            if (o.align != null) {
                n.align = o.align;
            }
        }
        if (n.isContainer() && n.layout == DNode.Layout.NONE) {
            n.layout = DNode.Layout.BOX_Y;
        }
        if (n.role == DNode.Role.BUTTON || n.role == DNode.Role.TEXT_FIELD) {
            // A button's text and icon become one component, not a container of them.
            n.layout = DNode.Layout.NONE;
        }
    }

    /// Figma auto layout and Sketch's inferred group layout are the designer's own answer.
    private void fromSource(DNode n) {
        ArtNode s = n.source;
        if (s == null || n.layoutLocked || n.children.isEmpty()) {
            return;
        }
        String mode = s.getAttribute("layoutMode");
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
                if (fill && n.layout == DNode.Layout.BOX_Y) {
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
                for (int i = 0; i < n.children.size(); i++) {
                    if (n.children.get(i).grow) {
                        n.layout = DNode.Layout.BORDER;
                        assignRowSlots(n, i);
                        break;
                    }
                }
            }
            session.log("layout: " + n.name + " uses the design's auto layout (" + Text.lower(n.layout.name()) + ")");
            return;
        }
        String axis = s.getAttribute("groupLayout.axis");
        if (axis != null && (n.layout == DNode.Layout.BOX_X || n.layout == DNode.Layout.BOX_Y)) {
            n.layout = "0".equals(axis) ? DNode.Layout.BOX_X : DNode.Layout.BOX_Y;
        }
    }

    /// A line of text drawn across most of the screen wraps on a narrower one instead of
    /// running past its edge.
    static void wrapLongText(DNode root, DNode n) {
        if (n.role == DNode.Role.LABEL && n.text != null && n.w >= root.w * 0.6 && n.text.indexOf(' ') > 0) {
            n.multiline = true;
        }
        for (int i = 0; i < n.children.size(); i++) {
            wrapLongText(root, n.children.get(i));
        }
    }

    /// A price and a wide button, a label and a field: when a row's button or field runs to the
    /// row's far edge and takes most of it, it takes what the row has left on any screen, as
    /// the design draws it, instead of shrinking to its text.
    static void stretchRows(DNode n) {
        if (n.layout == DNode.Layout.BOX_X && n.role != DNode.Role.TOOLBAR && n.role != DNode.Role.TABS
                && !n.layoutLocked && n.children.size() >= 2 && n.children.size() <= 3) {
            for (int i = 0; i < n.children.size(); i++) {
                DNode c = n.children.get(i);
                boolean control = c.role == DNode.Role.BUTTON || c.role == DNode.Role.TEXT_FIELD;
                boolean last = i == n.children.size() - 1;
                if (control && last && c.right() >= n.right() - 2 && c.w >= n.w * 0.4) {
                    n.layout = DNode.Layout.BORDER;
                    assignRowSlots(n, i);
                    if (n.layout == DNode.Layout.BORDER) {
                        // The row spans its column, or the control would have nothing to take.
                        n.align = DNode.Align.FILL;
                    }
                    break;
                }
            }
        }
        for (int i = 0; i < n.children.size(); i++) {
            stretchRows(n.children.get(i));
        }
    }

    /// A row whose child at `grow` stretches: what comes before it goes west, after it east.
    private static void assignRowSlots(DNode n, int grow) {
        List<DNode> ch = n.children;
        if (ch.size() > 3 || grow == 0 && ch.size() == 3) {
            n.layout = DNode.Layout.BOX_X;
            return;
        }
        for (int i = 0; i < ch.size(); i++) {
            ch.get(i).slot = i < grow ? "WEST" : i == grow ? "CENTER" : "EAST";
        }
    }

    /// Kits wrap a whole screen in one group. It paints nothing and holds everything, so its
    /// children are the screen's: only then can a toolbar and a tab bar be the screen's own.
    static void hoistWrapper(DNode root) {
        while (root.children.size() == 1) {
            DNode c = root.children.get(0);
            boolean plain = c.background == null && c.gradientTo == null && c.borderColor == null && !c.shadow
                    && !c.imageBackground && !c.rasterize && c.text == null;
            if (!plain || c.children.size() < 2 || c.w < root.w * 0.9 || c.h < root.h * 0.9
                    || c.layout == DNode.Layout.LAYERED || hasOverlap(c)) {
                return;
            }
            root.children.clear();
            root.children.addAll(c.children);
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
        if (north == null && south == null) {
            return;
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
        new StructureStage(session).column(content);
        if (!middle.isEmpty()) {
            middle.get(0).before = 0;
        }
        ch.clear();
        if (north != null) {
            north.slot = "NORTH";
            ch.add(north);
        }
        content.slot = "CENTER";
        ch.add(content);
        if (south != null) {
            south.slot = "SOUTH";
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
