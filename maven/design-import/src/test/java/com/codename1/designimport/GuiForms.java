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

import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Font;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.plaf.RoundRectBorder;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.table.TableLayout;
import com.codename1.xml.Element;
import com.codename1.xml.XMLParser;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/// Builds the GUI Builder demo forms (`scripts/guibuilder/demo-project`) as live components
/// with a fixed, known theme, so the round trip has a ground truth: every component's type,
/// name and box are known before the design is exported.
final class GuiForms {
    /// The original components by name, with their `.gui` type.
    final Map<String, Component> byName = new LinkedHashMap<String, Component>();
    final Map<String, String> types = new LinkedHashMap<String, String>();

    Container build(Path gui) throws Exception {
        Reader r = new InputStreamReader(Files.newInputStream(gui), StandardCharsets.UTF_8);
        Element root;
        try {
            root = new XMLParser().parse(r);
        } finally {
            r.close();
        }
        Container screen = new Container(new BorderLayout());
        screen.setName("screen");
        Style ss = screen.getAllStyles();
        ss.setBgColor(0xffffff);
        ss.setBgTransparency(255);
        ss.setPadding(0, 0, 0, 0);
        String title = root.getAttribute("title");
        if (title != null) {
            Container bar = new Container(new BorderLayout());
            bar.setName("titleBar");
            Style bs = bar.getAllStyles();
            bs.setBgColor(0x1e3a8a);
            bs.setBgTransparency(255);
            bs.setPaddingUnit(Style.UNIT_TYPE_DIPS);
            bs.setPadding(3, 3, 3, 3);
            Label t = new Label(title);
            t.setName("title");
            Style ts = t.getAllStyles();
            ts.setFgColor(0xffffff);
            ts.setFont(Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_LARGE));
            ts.setBgTransparency(0);
            ts.setAlignment(Component.CENTER);
            bar.add(BorderLayout.CENTER, t);
            screen.add(BorderLayout.NORTH, bar);
        }
        Container content = new Container(layout(root));
        content.setName(root.getAttribute("name"));
        Style cs = content.getAllStyles();
        cs.setPaddingUnit(Style.UNIT_TYPE_DIPS);
        cs.setPadding(3, 3, 3, 3);
        cs.setBgTransparency(0);
        children(root, content);
        screen.add(BorderLayout.CENTER, content);
        return screen;
    }

    private void children(Element e, Container into) {
        for (int i = 0; i < e.getNumChildren(); i++) {
            Element c = e.getChildAt(i);
            if (!"component".equals(c.getTagName())) {
                continue;
            }
            Component k = component(c);
            Layout l = into.getLayout();
            String constraint = c.getAttribute("layoutConstraint");
            if (l instanceof BorderLayout) {
                into.add(constraint == null ? BorderLayout.CENTER : constraint, k);
            } else if (l instanceof TableLayout) {
                TableLayout tl = (TableLayout) l;
                TableLayout.Constraint tc = tl.createConstraint(intAttr(c, "tableRow", -1), intAttr(c, "tableColumn", -1));
                int span = intAttr(c, "tableHorizontalSpan", 1);
                if (span > 1) {
                    tc.horizontalSpan(span);
                }
                into.add(tc, k);
            } else {
                into.add(k);
                String insets = c.getAttribute("layeredInsets");
                if (insets == null) {
                    insets = c.getAttribute("layeredinsets");
                }
                if (l instanceof LayeredLayout && insets != null) {
                    ((LayeredLayout) l).setInsets(k, insets);
                }
            }
        }
    }

    private Component component(Element c) {
        String type = c.getAttribute("type");
        String text = c.getAttribute("text");
        Component k;
        if ("Container".equals(type)) {
            Container box = new Container(layout(c));
            box.getAllStyles().setBgTransparency(0);
            children(c, box);
            k = box;
        } else if ("Button".equals(type)) {
            Button b = new Button(text == null ? "" : text);
            Style s = b.getAllStyles();
            s.setBgColor(0x2563eb);
            s.setBgTransparency(255);
            s.setFgColor(0xffffff);
            s.setBorder(RoundRectBorder.create().cornerRadius(1.2f));
            s.setAlignment(Component.CENTER);
            s.setPaddingUnit(Style.UNIT_TYPE_DIPS);
            s.setPadding(2, 2, 3, 3);
            s.setMarginUnit(Style.UNIT_TYPE_DIPS);
            s.setMargin(1, 1, 1, 1);
            k = b;
        } else if ("TextField".equals(type)) {
            TextField f = new TextField("", c.getAttribute("hint") == null ? "" : c.getAttribute("hint"), 20, TextField.ANY);
            Style s = f.getAllStyles();
            s.setBgColor(0xffffff);
            s.setBgTransparency(255);
            s.setFgColor(0x111827);
            s.setBorder(RoundRectBorder.create().cornerRadius(0.8f).strokeColor(0x94a3b8).strokeOpacity(255)
                    .stroke(0.3f, true));
            s.setPaddingUnit(Style.UNIT_TYPE_DIPS);
            s.setPadding(2, 2, 2, 2);
            s.setMarginUnit(Style.UNIT_TYPE_DIPS);
            s.setMargin(1, 1, 1, 1);
            k = f;
        } else if ("CheckBox".equals(type)) {
            CheckBox cb = new CheckBox(text == null ? "" : text);
            cb.getAllStyles().setFgColor(0x111827);
            cb.getAllStyles().setBgTransparency(0);
            k = cb;
        } else if ("SpanLabel".equals(type)) {
            SpanLabel sl = new SpanLabel(text == null ? "" : text);
            sl.getTextAllStyles().setFgColor(0x4b5563);
            sl.getTextAllStyles().setBgTransparency(0);
            sl.getAllStyles().setBgTransparency(0);
            k = sl;
        } else {
            Label l = new Label(text == null ? "" : text);
            Style s = l.getAllStyles();
            s.setBgTransparency(0);
            if ("Title".equals(c.getAttribute("uiid"))) {
                s.setFont(Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_LARGE));
                s.setFgColor(0x111827);
            } else {
                s.setFgColor(0x374151);
            }
            k = l;
        }
        String name = c.getAttribute("name");
        k.setName(name);
        byName.put(name, k);
        types.put(name, type);
        return k;
    }

    private static Layout layout(Element e) {
        String l = e.getAttribute("layout");
        if ("BorderLayout".equals(l)) {
            return new BorderLayout();
        }
        if ("GridLayout".equals(l)) {
            return new GridLayout(intAttr(e, "gridLayoutRows", 1), intAttr(e, "gridLayoutColumns", 1));
        }
        if ("TableLayout".equals(l)) {
            return new TableLayout(intAttr(e, "tableLayoutRows", 1), intAttr(e, "tableLayoutColumns", 1));
        }
        if ("FlowLayout".equals(l)) {
            return new FlowLayout();
        }
        if ("LayeredLayout".equals(l)) {
            return new LayeredLayout();
        }
        return "X".equals(e.getAttribute("boxLayoutAxis")) ? new BoxLayout(BoxLayout.X_AXIS) : new BoxLayout(BoxLayout.Y_AXIS);
    }

    private static int intAttr(Element e, String name, int def) {
        String v = e.getAttribute(name);
        if (v == null) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    /// Lays a detached tree out at a size, the way a form would.
    static void layout(Container root, int w, int h) {
        root.setX(0);
        root.setY(0);
        root.setWidth(w);
        root.setHeight(h);
        root.setShouldCalcPreferredSize(true);
        all(root);
    }

    private static void all(Container c) {
        c.layoutContainer();
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Container) {
                all((Container) k);
            }
        }
    }
}
