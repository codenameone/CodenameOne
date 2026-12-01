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

import com.codename1.graph.GraphNode;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.graph.DefaultGraphNodeRenderer;
import com.codename1.ui.graph.NodeGraph;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Paints the visualizer's nodes: the default rounded boxes, tinted by change, and for a
/// `UmlNode` a UML class box -- name compartment, then fields, then methods, each
/// member marked with its visibility and colored by its change.
final class UmlRenderer extends DefaultGraphNodeRenderer {
    private static final int MAX_FIELDS = 12;
    private static final int MAX_METHODS = 18;
    private static final double LINE = 17;
    private static final double HEADER = 40;
    private static final double PAD = 8;
    private static final int ACC_PUBLIC = 1;
    private static final int ACC_PRIVATE = 2;
    private static final int ACC_PROTECTED = 4;
    private static final int ACC_STATIC = 8;

    private final Map<Integer, Font> fonts = new HashMap<Integer, Font>();

    UmlRenderer() {
        setAccent("added", Theme.added());
        setAccent("modified", Theme.modified());
        setAccent("impacted", Theme.impacted());
        setAccent("removed", Theme.removed());
        setAccent("plain", Theme.muted());
        setAccent("root", Theme.accent());
    }

    /// One member line of a UML box.
    static final class Member {
        final String text;
        final String change;
        final boolean isStatic;

        Member(String text, String change, boolean isStatic) {
            this.text = text;
            this.change = change;
            this.isStatic = isStatic;
        }
    }

    /// The content and size of a UML box, in world units.
    static final class Box {
        String stereotype;
        String name;
        String change;
        final List<Member> fields = new ArrayList<Member>();
        final List<Member> methods = new ArrayList<Member>();
        int hiddenFields;
        int hiddenMethods;
        double width;
        double height;
    }

    /// A node drawn as a UML class box.
    static final class UmlNode extends GraphNode {
        final Box box;

        UmlNode(String id, Box box) {
            super(id, box.name);
            this.box = box;
        }
    }

    /// The box for a `type` answer.
    static Box box(Map<String, Object> t) {
        Box b = new Box();
        b.name = Data.s(t, "n", "?");
        b.change = Data.s(t, "ch");
        String kind = Data.s(t, "k", "class");
        b.stereotype = "class".equals(kind) ? null : "<<" + kind + ">>";
        List<Map<String, Object>> fields = Data.maps(t, "fields");
        for (int k = 0; k < fields.size(); k++) {
            if (k >= MAX_FIELDS) {
                b.hiddenFields = fields.size() - k;
                break;
            }
            Map<String, Object> f = fields.get(k);
            int mod = Data.i(f, "m", 0);
            b.fields.add(new Member(vis(mod) + Data.s(f, "n", "?") + " : " + Data.s(f, "t", "?"), null,
                    (mod & ACC_STATIC) != 0));
        }
        List<Map<String, Object>> methods = Data.maps(t, "methods");
        for (int k = 0; k < methods.size(); k++) {
            if (k >= MAX_METHODS) {
                b.hiddenMethods = methods.size() - k;
                break;
            }
            Map<String, Object> m = methods.get(k);
            int mod = Data.i(m, "m", 0);
            String r = Data.s(m, "r");
            b.methods.add(new Member(vis(mod) + Data.s(m, "sig", "?") + (r == null ? "" : " : " + r),
                    Data.s(m, "ch"), (mod & ACC_STATIC) != 0));
        }
        int longest = b.name.length() + 4;
        for (Member m : b.fields) {
            longest = Math.max(longest, m.text.length());
        }
        for (Member m : b.methods) {
            longest = Math.max(longest, m.text.length());
        }
        b.width = Math.max(220, Math.min(560, longest * 7.2 + 2 * PAD));
        int rows = b.fields.size() + b.methods.size() + (b.hiddenFields > 0 ? 1 : 0) + (b.hiddenMethods > 0 ? 1 : 0);
        b.height = HEADER + (b.stereotype == null ? 0 : 14) + 2 * PAD + Math.max(1, rows) * LINE + 2 * PAD;
        return b;
    }

    private static String vis(int mod) {
        if ((mod & ACC_PUBLIC) != 0) {
            return "+ ";
        }
        if ((mod & ACC_PRIVATE) != 0) {
            return "- ";
        }
        if ((mod & ACC_PROTECTED) != 0) {
            return "# ";
        }
        return "~ ";
    }

    private Font font(NodeGraph graph, double worldSize, boolean bold) {
        int px = Math.max(6, graph.worldToScreenLength(worldSize));
        Integer key = Integer.valueOf(bold ? -px : px);
        Font f = fonts.get(key);
        if (f == null) {
            f = Font.isNativeFontSchemeSupported()
                    // createTrueTypeFont takes millimetres, not pixels.
                    ? Font.createTrueTypeFont(bold ? "native:MainBold" : "native:MainRegular",
                    px / (float) Math.max(1, com.codename1.ui.CN.convertToPixels(1)))
                    : Font.createSystemFont(Font.FACE_SYSTEM, bold ? Font.STYLE_BOLD : Font.STYLE_PLAIN,
                    Font.SIZE_SMALL);
            fonts.put(key, f);
        }
        return f;
    }

    @Override
    public void paintNode(Graphics g, NodeGraph graph, GraphNode node, int x, int y, int w, int h, boolean selected) {
        if (!(node instanceof UmlNode)) {
            super.paintNode(g, graph, node, x, y, w, h, selected);
            return;
        }
        Box b = ((UmlNode) node).box;
        int accent = "A".equals(b.change) ? Theme.added() : "M".equals(b.change) ? Theme.modified()
                : Theme.accent();
        g.setAlpha(255);
        g.setColor(Theme.card());
        g.fillRect(x, y, w, h);
        int header = graph.worldToScreenLength(HEADER + (b.stereotype == null ? 0 : 14));
        g.setColor(accent);
        g.fillRect(x, y, w, header);
        g.setColor(0xffffff);
        int pad = graph.worldToScreenLength(PAD);
        int ty = y + pad / 2;
        if (b.stereotype != null) {
            Font sf = font(graph, 11, false);
            g.setFont(sf);
            g.drawString(b.stereotype, x + (w - sf.stringWidth(b.stereotype)) / 2, ty);
            ty += sf.getHeight();
        }
        Font nf = font(graph, 15, true);
        g.setFont(nf);
        g.drawString(b.name, x + (w - nf.stringWidth(b.name)) / 2, ty + Math.max(0, (header - (ty - y) - nf.getHeight()) / 2));
        int line = graph.worldToScreenLength(LINE);
        Font mf = font(graph, 12, false);
        g.setFont(mf);
        int cy = y + header + pad;
        cy = members(g, b.fields, b.hiddenFields, "fields", x + pad, cy, line);
        g.setColor(Theme.line());
        g.drawLine(x, cy + pad / 2, x + w, cy + pad / 2);
        cy += pad;
        members(g, b.methods, b.hiddenMethods, "methods", x + pad, cy, line);
        g.setColor(selected ? Theme.text() : accent);
        g.drawRect(x, y, w - 1, h - 1);
        if (selected) {
            g.drawRect(x + 1, y + 1, w - 3, h - 3);
        }
    }

    private static int members(Graphics g, List<Member> ms, int hidden, String what, int x, int y, int line) {
        int cy = y;
        for (Member m : ms) {
            g.setColor("A".equals(m.change) ? Theme.added() : "M".equals(m.change) ? Theme.modified()
                    : Theme.text());
            g.drawString(m.text, x, cy);
            if (m.isStatic) {
                int base = cy + g.getFont().getHeight() - 1;
                g.drawLine(x, base, x + g.getFont().stringWidth(m.text), base);
            }
            cy += line;
        }
        if (hidden > 0) {
            g.setColor(Theme.muted());
            g.drawString("... " + hidden + " more " + what, x, cy);
            cy += line;
        }
        return cy;
    }
}
