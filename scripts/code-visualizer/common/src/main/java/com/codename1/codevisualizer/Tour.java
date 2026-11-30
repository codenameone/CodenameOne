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

import com.codename1.components.CoachMarks;
import com.codename1.graph.GraphNode;
import com.codename1.io.Preferences;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.graph.NodeGraph;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Coach marks over the window: the guided tour a first launch offers (and the Help button
/// replays), and the marks an assistant puts up through `visualizer_coach` to point at a
/// control, a box of a chart or a line of code while it explains.
final class Tour {
    private static final String SHOWN = "cv.tourShown";
    private static CoachMarks current;

    private Tour() {
    }

    /// Shows the tour once, on the first launch that has a view on screen.
    static void offer(CodeVisualizer app) {
        if (Preferences.get(SHOWN, false)) {
            return;
        }
        Preferences.set(SHOWN, true);
        show(app);
    }

    /// The guided tour of what is on screen now.
    static void show(CodeVisualizer app) {
        Form f = CN.getCurrentForm();
        if (f == null) {
            return;
        }
        CoachMarks t = new CoachMarks(f);
        step(t, f, "Views", "Views", "Summary, Highlights and Graph show the change from three sides; Calls and "
                + "Flow show the method you picked last.");
        step(t, f, "Commits", "One commit at a time", "Narrow every view to a single commit, or back to the "
                + "whole branch.");
        Component bar = byUiid(f, "VizHighlightBar");
        if (bar != null) {
            t.add(bar, "A highlight", "One method worth studying, with why it matters. Approve it when it is "
                    + "good; Previous, Next and the list walk the rest.");
        }
        NodeGraph g = first(app.getCurrentCenter(), NodeGraph.class);
        if (g != null && g.getWidth() > 0) {
            t.add(g, "Charts", "Pinch or use the zoom buttons. Select a box to scroll the code beside it to that "
                    + "line; notes in folded boxes are the code's own comments. Right-click a box to have it "
                    + "explained.");
        }
        step(t, f, CodeVisualizer.APPROVED_NAME, "Approved changes", "Switch between every change and only the "
                + "ones not approved yet. Approvals survive new pushes; a method changed again comes back.");
        step(t, f, Ask.NAME, "Ask the assistant", "Point at anything and ask about it, or right-click it and "
                + "choose Explain This. An assistant connected over MCP answers in place.");
        step(t, f, "Find", "Find", "Jump to any class or method by name.");
        step(t, f, "Take the tour", "This tour", "Shows these hints again.");
        start(t);
    }

    private static void start(CoachMarks t) {
        dismiss();
        current = t;
        t.show();
    }

    /// Ends the tour or the assistant's marks, if up.
    static void dismiss() {
        if (current != null && current.isShowing()) {
            current.dismiss();
        }
        current = null;
    }

    /// Whether a tour or the assistant's marks are up.
    static boolean isShowing() {
        return current != null && current.isShowing();
    }

    private static void step(CoachMarks t, Form f, String name, String title, String text) {
        Component c = byName(f, name);
        if (c != null && c.isVisible() && c.getWidth() > 0) {
            t.add(c, title, text);
        }
    }

    /// The assistant's marks: each step `{text, title, control | node | line}`; a step that
    /// names nothing on screen lights the whole view. Answers how many steps are shown.
    static int coach(CodeVisualizer app, List<Map<String, Object>> steps) {
        Form f = CN.getCurrentForm();
        Component center = app.getCurrentCenter();
        if (f == null || center == null) {
            return 0;
        }
        CoachMarks t = new CoachMarks(f);
        int n = 0;
        for (Map<String, Object> s : steps) {
            String title = Data.s(s, "title");
            String text = Data.s(s, "text", "");
            if (Data.s(s, "control") != null && byName(f, Data.s(s, "control")) != null) {
                t.add(byName(f, Data.s(s, "control")), title, text);
            } else if (Data.s(s, "node") != null && node(t, center, Data.s(s, "node"), title, text)) {
                // added
            } else if (Data.i(s, "line", 0) > 0 && line(t, center, Data.i(s, "line", 0), title, text)) {
                // added
            } else {
                t.add(center, title, text);
            }
            n++;
        }
        if (n > 0) {
            start(t);
        }
        return n;
    }

    private static boolean node(CoachMarks t, Component center, String id, String title, String text) {
        List<NodeGraph> graphs = new ArrayList<NodeGraph>();
        collect(center, NodeGraph.class, graphs);
        for (NodeGraph g : graphs) {
            GraphNode n = g.getModel().getNode(id);
            if (n != null) {
                g.centerOn(n);
                t.add(g, new Rectangle(g.worldToScreenX(n.getX()), g.worldToScreenY(n.getY()),
                        Math.max(1, g.worldToScreenLength(n.getWidth())),
                        Math.max(1, g.worldToScreenLength(n.getHeight()))), title, text);
                return true;
            }
        }
        return false;
    }

    private static boolean line(CoachMarks t, Component center, int line, String title, String text) {
        List<DiffView> views = new ArrayList<DiffView>();
        collect(center, DiffView.class, views);
        for (DiffView v : views) {
            if (v.textOf(line) != null) {
                v.focus(line, line);
                v.scrollToFocus();
                Rectangle r = v.rowBounds(line);
                if (r != null) {
                    t.add(v, new Rectangle(0, r.getY() - v.getAbsoluteY(), v.getWidth(), r.getHeight()), title,
                            text);
                    return true;
                }
            }
        }
        return false;
    }

    static Component byName(Component c, String name) {
        if (name.equals(c.getName())) {
            return c;
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component r = byName(k.getComponentAt(i), name);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    private static Component byUiid(Component c, String uiid) {
        if (uiid.equals(c.getUIID())) {
            return c;
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component r = byUiid(k.getComponentAt(i), uiid);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    private static <T> T first(Component c, Class<T> type) {
        List<T> out = new ArrayList<T>();
        if (c != null) {
            collect(c, type, out);
        }
        return out.isEmpty() ? null : out.get(0);
    }

    static <T> void collect(Component c, Class<T> type, List<T> out) {
        if (type.isInstance(c)) {
            out.add(type.cast(c));
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                collect(k.getComponentAt(i), type, out);
            }
        }
    }
}
