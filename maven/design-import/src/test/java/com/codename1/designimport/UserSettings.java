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

import com.codename1.ui.CN;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/// Sets every distance, layout and side on every layer of an open design, one at a time, and
/// asserts that the finished layout has it: each stage that measures or groups the layers again
/// runs after some of these were set.
final class UserSettings {
    private static final double GAP = 37;

    private final ImportSession session;
    private final Set<String> layers = new HashSet<String>();
    private final List<String> lost = new ArrayList<String>();
    private int tried;

    private UserSettings(ImportSession session) {
        this.session = session;
    }

    /// How many settings were tried; none of them was lost.
    static int areKept(DesignImportService service) throws Exception {
        UserSettings u = new UserSettings(service.getSession());
        CN.callSeriallyAndWait(u::sweep);
        assertEquals(new ArrayList<String>(), u.lost, "settings the finished layout does not have");
        return u.tried;
    }

    private void sweep() {
        List<DNode> all = new ArrayList<DNode>();
        list(run(), all);
        for (DNode n : all) {
            if (n.source != null || n.role == DNode.Role.SCREEN) {
                layers.add(n.id);
            }
        }
        LinkedHashMap<String, List<String>> boxes = new LinkedHashMap<String, List<String>>();
        List<String> inColumns = new ArrayList<String>();
        for (DNode n : all) {
            boolean one = n.role == DNode.Role.BUTTON || n.role == DNode.Role.TEXT_FIELD;
            if (one || !layers.contains(n.id)) {
                continue;
            }
            List<String> in = new ArrayList<String>();
            for (DNode c : own(n)) {
                in.add(c.id);
            }
            if (in.size() > 1) {
                boxes.put(n.id, in);
            }
            if (n.layout == DNode.Layout.BOX_Y || n.flow != null && "VERTICAL".equals(n.flow.getAttribute("layoutMode"))) {
                for (DNode c : own(n)) {
                    if (!bar(c)) {
                        inColumns.add(c.id);
                    }
                }
            }
        }
        for (java.util.Map.Entry<String, List<String>> e : boxes.entrySet()) {
            gap(e.getKey());
            for (DNode.Layout l : new DNode.Layout[]{DNode.Layout.BOX_X, DNode.Layout.BOX_Y, DNode.Layout.GRID, DNode.Layout.FLOW}) {
                layout(e.getKey(), l, e.getValue());
            }
        }
        for (DNode n : all) {
            // A group of the import's own can be set too.
            if (!layers.contains(n.id) && n.children.size() > 1) {
                List<String> in = new ArrayList<String>();
                for (DNode c : n.children) {
                    in.add(c.id);
                }
                gap(n.id);
                if (layers.containsAll(in)) {
                    layout(n.id, DNode.Layout.FLOW, in);
                }
            }
        }
        for (String id : inColumns) {
            for (DNode.Align a : DNode.Align.values()) {
                align(id, a);
            }
        }
    }

    private void gap(String id) {
        session.override(id).gap = Double.valueOf(GAP);
        List<Double> gaps = new ArrayList<Double>();
        gaps(changed(id), 0, gaps);
        for (int i = 1; i < gaps.size(); i++) {
            // Where a page leaves its free height there may be more.
            check(gaps.get(i).doubleValue() > GAP - 0.5, id + ": a gap of " + gaps.get(i) + " and not " + GAP);
        }
    }

    private void layout(String id, DNode.Layout layout, List<String> in) {
        session.override(id).layout = layout;
        session.override(id).columns = Integer.valueOf(2);
        DNode n = changed(id);
        List<String> now = new ArrayList<String>();
        for (DNode c : n.children) {
            now.add(c.id);
        }
        check(n.layout == layout && now.equals(in), id + ": " + n.layout + " of " + now + " and not " + layout + " of " + in);
        check(layout != DNode.Layout.GRID || n.columns == 2 && !n.fixedColumns, id + ": not a grid of 2 columns");
    }

    private void align(String id, DNode.Align align) {
        session.override(id).align = align;
        DNode n = changed(id);
        check(n.align == align && parent(session.variants.get(0).root, n).layout == DNode.Layout.BOX_Y || fills(n, align),
                id + ": at the " + n.align + " and not at the " + align);
    }

    /// Whether this is at an edge of a border layout, which gives it the whole width.
    private boolean fills(DNode n, DNode.Align align) {
        return align == DNode.Align.FILL && parent(session.variants.get(0).root, n).layout == DNode.Layout.BORDER;
    }

    private void check(boolean kept, String what) {
        tried++;
        if (!kept) {
            lost.add(what);
        }
    }

    private DNode changed(String id) {
        DNode n = run().find(id);
        session.overrides.remove(id);
        assertNotNull(n, id + " is gone");
        return n;
    }

    private DNode run() {
        Pipeline.run(session);
        return session.variants.get(0).root;
    }

    private static void list(DNode n, List<DNode> out) {
        out.add(n);
        for (DNode c : n.children) {
            list(c, out);
        }
    }

    private static DNode parent(DNode in, DNode n) {
        for (DNode c : in.children) {
            DNode p = c == n ? in : parent(c, n);
            if (p != null) {
                return p;
            }
        }
        return null;
    }

    /// Whether this is a bar, which is at the edge of the screen and what is beside it next to it.
    private static boolean bar(DNode n) {
        return n.role == DNode.Role.TOOLBAR || n.role == DNode.Role.TABS;
    }

    /// The design's layers in a node, those in a group the import made included.
    private List<DNode> own(DNode n) {
        List<DNode> out = new ArrayList<DNode>();
        for (DNode c : n.children) {
            if (layers.contains(c.id)) {
                out.add(c);
            } else {
                out.addAll(own(c));
            }
        }
        return out;
    }

    /// The distance before each of the layers `own` lists.
    private void gaps(DNode n, double before, List<Double> out) {
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            double d = i == 0 ? before : c.before;
            if (i > 0 && n.layout == DNode.Layout.BORDER) {
                DNode last = n.children.get(i - 1);
                d = Math.max(d, Math.max(layers.contains(c.id) ? 0 : c.padding[0], layers.contains(last.id) ? 0 : last.padding[2]));
            }
            if (i > 0 && (bar(c) || bar(n.children.get(i - 1)))) {
                d = GAP;
            }
            if (layers.contains(c.id)) {
                out.add(Double.valueOf(d));
            } else {
                gaps(c, d, out);
            }
        }
    }
}
