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
    static final String STAGE = "layout";
    private final ImportSession session;
    private final List<String> usedFields = new ArrayList<String>();

    LayoutStage(ImportSession session) {
        this.session = session;
    }

    void run(DNode root) {
        visit(root);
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
        content.layout = DNode.Layout.BOX_Y;
        StructureStage.padding(content);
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
