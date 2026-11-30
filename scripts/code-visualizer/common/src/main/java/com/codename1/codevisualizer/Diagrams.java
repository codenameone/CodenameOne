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

import com.codename1.graph.DefaultGraphModel;
import com.codename1.graph.GraphEdge;
import com.codename1.graph.GraphNode;
import com.codename1.graph.GraphShapes;
import com.codename1.graph.arrange.LayeredArrangement;
import com.codename1.ui.CN;
import com.codename1.ui.graph.GraphAdapter;
import com.codename1.ui.graph.NodeGraph;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The three diagrams, each scoped to one thing so that it stays readable: a method's
/// callers and callees, a method's flow chart, and one class with its direct relatives.
///
/// None shows more than `MAX_SIDE` neighbours on a side; the rest are one "+N more" box.
/// A double click on a box opens what it stands for, one level down.
final class Diagrams {
    static final int MAX_SIDE = 7;
    private static final double BOX_W = 260;
    private static final double BOX_H = 52;
    private static final double GAP_Y = 22;
    private static final double COLUMN = 420;

    private Diagrams() {
    }

    /// A graph over `model`, opening a box's `Place` on double click.
    static NodeGraph graph(final CodeVisualizer app, DefaultGraphModel model, UmlRenderer renderer) {
        return graph(app, model, renderer, false);
    }

    /// As above; `readable` opens a long chart at its top at a size its labels can be read at,
    /// in place of shrinking it whole into the view (for flow charts).
    static NodeGraph graph(final CodeVisualizer app, DefaultGraphModel model, UmlRenderer renderer,
                           boolean readable) {
        final NodeGraph g = fitted(model, readable);
        g.setEditingEnabled(false);
        g.setGridVisible(false);
        g.setMinimapVisible(false);
        g.setEdgeStyle(NodeGraph.EDGE_ORTHOGONAL);
        g.setNodeRenderer(renderer);
        g.addGraphListener(new GraphAdapter() {
            @Override
            public void nodeOpened(NodeGraph graph, GraphNode node) {
                // A step of a base-revision chart points at a line of the diff beside it, not a view.
                if (node.getUserData() instanceof Place && !"old".equals(((Place) node.getUserData()).kind)) {
                    app.go((Place) node.getUserData());
                }
            }
        });
        return g;
    }

    /// A graph that fits itself to the view whenever its size changes: the first layout
    /// pass can run at a transitional size, and a fit made then leaves the boxes off screen
    /// once the pane settles.
    static NodeGraph fitted(DefaultGraphModel model) {
        return fitted(model, false);
    }

    static NodeGraph fitted(DefaultGraphModel model, final boolean readable) {
        return new NodeGraph(model) {
            private int fittedW;
            private int fittedH;

            @Override
            protected void laidOut() {
                super.laidOut();
                if (getWidth() > 0 && (getWidth() != fittedW || getHeight() != fittedH)) {
                    fittedW = getWidth();
                    fittedH = getHeight();
                    // Once now and once more after the panes around it settle: a split pane
                    // can lay out its children again without resizing this graph.
                    CN.callSerially(() -> {
                        fitReadable();
                        CN.callSerially(this::fitReadable);
                    });
                }
            }

            // A long flow chart fitted whole is drawn too small for its labels; past
            // READABLE_ZOOM it opens at its top at a size that can be read, and scrolls.
            private void fitReadable() {
                fitToView();
                if (!readable || getZoom() >= READABLE_ZOOM || getModel().getNodes().isEmpty()) {
                    return;
                }
                GraphNode first = null;
                double left = Double.MAX_VALUE;
                double right = -Double.MAX_VALUE;
                double bottom = -Double.MAX_VALUE;
                for (GraphNode n : getModel().getNodes()) {
                    if (first == null || n.getY() < first.getY()) {
                        first = n;
                    }
                    left = Math.min(left, n.getX());
                    right = Math.max(right, n.getX() + n.getWidth());
                    bottom = Math.max(bottom, n.getY() + n.getHeight());
                }
                // Only a chart too tall for the view opens zoomed in; one that is merely wide
                // keeps the whole-chart fit, or its side branches would be cut off.
                if ((bottom - first.getY()) * getWidth() <= (right - left) * getHeight()) {
                    return;
                }
                setZoom(READABLE_ZOOM);
                centerOn(first);
                setView(getViewX(), first.getY() - 20);
            }
        };
    }

    /// The smallest zoom a fitted graph opens at; below it labels are too small to read.
    static final float READABLE_ZOOM = 0.7f;

    /// Hovering a box whose label was shortened, or may be clipped by its box, shows the
    /// whole text.
    static void tip(GraphNode n, String full) {
        if (full != null && (!full.equals(n.getLabel()) || full.length() > 24) && n.getTooltip() == null) {
            n.setTooltip(full);
        }
    }

    static String styleOf(String change, int impact) {
        if ("A".equals(change)) {
            return "added";
        }
        if ("M".equals(change)) {
            return "modified";
        }
        if (impact == 1) {
            return "impacted";
        }
        return "plain";
    }

    private static GraphEdge edge(DefaultGraphModel m, String from, String to, String label, boolean dashed) {
        if (m.getNode(from) == null || m.getNode(to) == null || from.equals(to)) {
            return null;
        }
        String id = from + ">" + to;
        if (m.getEdge(id) != null) {
            return null;
        }
        GraphEdge e = new GraphEdge(id, from, to);
        e.setLineStyle(dashed ? GraphEdge.LINE_DASHED : GraphEdge.LINE_SOLID);
        e.setTargetArrow(dashed ? GraphEdge.ARROW_OPEN : GraphEdge.ARROW_FILLED);
        if (label != null) {
            e.setLabel(label);
        }
        m.addEdge(e);
        return e;
    }

    // ------------------------------------------------------------------ calls

    /// The method of a `method` answer in the middle, its callers on the left and its
    /// callees on the right.
    static NodeGraph calls(CodeVisualizer app, Map<String, Object> answer) {
        Map<String, Object> m = Data.map(answer, "method");
        DefaultGraphModel model = new DefaultGraphModel();
        GraphNode center = methodNode("self", m, 0, -BOX_H / 2);
        center.setStyleKey("A".equals(Data.s(m, "ch")) ? "added" : "M".equals(Data.s(m, "ch")) ? "modified" : "root");
        center.setSize(BOX_W + 40, BOX_H + 12);
        model.addNode(center);
        column(model, Data.maps(answer, "callers"), "in", -COLUMN, true);
        column(model, Data.maps(answer, "callees"), "out", COLUMN, false);
        // The calls the branch introduced are green arrows; the ones it took out are red boxes.
        List<Object> fresh = Data.list(answer.get("newCall"));
        for (int k = 0; k < fresh.size() && k < MAX_SIDE; k++) {
            GraphEdge e = model.getEdge("self>out" + k);
            if (e != null && "true".equals(String.valueOf(fresh.get(k)))) {
                e.setStyleKey(GraphFocus.NEW);
                e.setLabel("new call");
            }
        }
        List<Object> dropped = Data.list(answer.get("dropped"));
        // Side by side under the method and below both columns, so each red arrow forks off on
        // its own; stacked in a column, one arrow ran through the box above and read as a chain.
        int side = Math.max(Math.min(MAX_SIDE, Data.maps(answer, "callees").size() + 1),
                Math.min(MAX_SIDE, Data.maps(answer, "callers").size() + 1));
        double y = (BOX_H + GAP_Y) * (side / 2.0) + GAP_Y * 2;
        int gone = Math.min(dropped.size(), MAX_SIDE);
        double rowLeft = -(gone * (BOX_W + GAP_Y) - GAP_Y) / 2;
        for (int k = 0; k < gone; k++) {
            String id = "gone" + k;
            GraphNode n = new GraphNode(id, Data.shortName(dropped.get(k) + "()", 34),
                    rowLeft + k * (BOX_W + GAP_Y), y, BOX_W, BOX_H);
            n.setStyleKey("removed");
            tip(n, dropped.get(k) + "()");
            n.setDescription("no longer called");
            n.setPinned(true);
            model.addNode(n);
            GraphEdge e = edge(model, "self", id, "removed call", true);
            if (e != null) {
                e.setStyleKey(GraphFocus.GONE);
            }
        }
        NodeGraph g = graph(app, model, new UmlRenderer());
        g.setEdgeRenderer(GraphFocus.changeEdges());
        return g;
    }

    private static void column(DefaultGraphModel model, List<Map<String, Object>> ms, String prefix, double x,
                               boolean incoming) {
        int n = Math.min(ms.size(), MAX_SIDE);
        int rows = n + (ms.size() > n ? 1 : 0);
        double top = -(rows * (BOX_H + GAP_Y) - GAP_Y) / 2;
        for (int k = 0; k < n; k++) {
            Map<String, Object> c = ms.get(k);
            String id = prefix + k;
            GraphNode node = methodNode(id, c, x, top + k * (BOX_H + GAP_Y));
            model.addNode(node);
            if (incoming) {
                edge(model, id, "self", null, false);
            } else {
                edge(model, "self", id, null, false);
            }
        }
        if (ms.size() > n) {
            GraphNode more = new GraphNode(prefix + "more", "+" + (ms.size() - n) + " more "
                    + (incoming ? "callers" : "callees"), x, top + n * (BOX_H + GAP_Y), BOX_W, BOX_H);
            more.setStyleKey("plain");
            more.setPinned(true);
            model.addNode(more);
        }
    }

    private static GraphNode methodNode(String id, Map<String, Object> m, double x, double y) {
        String owner = Data.s(m, "on", "");
        GraphNode node = new GraphNode(id, Data.shortName(owner + "." + Data.s(m, "n", "?"), 34), x - BOX_W / 2, y,
                BOX_W, BOX_H);
        node.setStyleKey(styleOf(Data.s(m, "ch"), -1));
        tip(node, owner + "." + Data.s(m, "n", "?"));
        node.setDescription(Data.s(m, "mod", ""));
        node.setUserData(new Place("method", String.valueOf(Data.i(m, "id", -1)), owner + "." + Data.s(m, "n", "?")));
        node.setPinned(true);
        return node;
    }

    // ------------------------------------------------------------------ type

    /// One class as a UML box, its supertypes above and its subtypes below.
    static NodeGraph type(CodeVisualizer app, Map<String, Object> t) {
        DefaultGraphModel model = new DefaultGraphModel();
        UmlRenderer.Box box = UmlRenderer.box(t);
        GraphNode center = new UmlRenderer.UmlNode("self", box);
        center.setPosition(-box.width / 2, -box.height / 2);
        center.setSize(box.width, box.height);
        center.setPinned(true);
        model.addNode(center);
        List<Map<String, Object>> up = new ArrayList<Map<String, Object>>(Data.maps(t, "supers"));
        up.addAll(Data.maps(t, "interfaces"));
        row(model, up, "up", -box.height / 2 - 130, true);
        row(model, Data.maps(t, "subtypes"), "down", box.height / 2 + 80, false);
        return graph(app, model, new UmlRenderer());
    }

    private static void row(DefaultGraphModel model, List<Map<String, Object>> types, String prefix, double y,
                            boolean up) {
        int n = Math.min(types.size(), MAX_SIDE);
        double w = 220;
        double total = n * (w + 24) - 24;
        for (int k = 0; k < n; k++) {
            Map<String, Object> t = types.get(k);
            String id = prefix + k;
            GraphNode node = new GraphNode(id, Data.s(t, "n", "?"), -total / 2 + k * (w + 24), y, w, BOX_H);
            node.setStyleKey(styleOf(Data.s(t, "ch"), -1));
            node.setUserData(new Place("type", Data.s(t, "q", ""), Data.s(t, "n", "?")));
            node.setPinned(true);
            model.addNode(node);
            if (up) {
                edge(model, "self", id, null, true);
            } else {
                edge(model, id, "self", null, true);
            }
        }
        if (types.size() > n) {
            GraphNode more = new GraphNode(prefix + "more", "+" + (types.size() - n) + " more", total / 2 + 24, y, 140,
                    BOX_H);
            more.setStyleKey("plain");
            more.setPinned(true);
            model.addNode(more);
        }
    }

    // ------------------------------------------------------------------ flow

    /// The flow chart of a `flow` answer, top to bottom; steps on changed lines are green.
    static NodeGraph flow(CodeVisualizer app, Map<String, Object> flow, String path, List<int[]> changed) {
        DefaultGraphModel model = new DefaultGraphModel();
        FlowBuilder fb = new FlowBuilder(model, path, changed);
        fb.build(flow);
        LayeredArrangement a = new LayeredArrangement();
        a.setDirection(LayeredArrangement.TOP_TO_BOTTOM);
        a.arrange(model).apply(model);
        fb.placeNotes();
        return graph(app, model, new UmlRenderer(), true);
    }

    /// Turns the nested steps of a `FlowNode` answer into boxes and arrows.
    static final class FlowBuilder {
        private final DefaultGraphModel model;
        private final String path;
        private final List<int[]> changed;
        private int next;
        private int changedSteps;
        private Map<Object, String> styles;
        private Map<Integer, String> comments;
        private Map<Integer, String> subjects;
        private final List<String[]> notes = new ArrayList<String[]>();
        private boolean oldSide;

        FlowBuilder(DefaultGraphModel model, String path, List<int[]> changed) {
            this.model = model;
            this.path = path;
            this.changed = changed;
        }

        /// Colours each step by its own entry (`added`, `removed`), plain when absent, in
        /// place of the changed lines; for comparing two versions of one method.
        FlowBuilder styles(Map<Object, String> stepStyles) {
            this.styles = stepStyles;
            return this;
        }

        /// The code comments (`comment`) and commit subjects (`subject`) of a `flowdiff`
        /// `notes` array, by line: a comment becomes a note beside its step, both go into
        /// the step's tooltip.
        FlowBuilder notes(List<Map<String, Object>> lineNotes) {
            comments = new java.util.HashMap<Integer, String>();
            subjects = new java.util.HashMap<Integer, String>();
            for (Map<String, Object> n : lineNotes) {
                Integer line = Integer.valueOf(Data.i(n, "line", 0));
                if (Data.s(n, "comment") != null) {
                    comments.put(line, Data.s(n, "comment"));
                }
                if (Data.s(n, "subject") != null) {
                    subjects.put(line, Data.s(n, "subject"));
                }
            }
            return this;
        }

        /// Puts each comment note beside its step, to the right of everything on its row,
        /// once the steps are arranged; the layout never sees them, so the flow keeps its shape.
        void placeNotes() {
            for (String[] pair : notes) {
                GraphNode step = model.getNode(pair[0]);
                if (step == null) {
                    continue;
                }
                double right = step.getX() + step.getWidth();
                for (GraphNode o : model.getNodes()) {
                    if (o.getY() < step.getY() + step.getHeight() && o.getY() + o.getHeight() > step.getY()) {
                        right = Math.max(right, o.getX() + o.getWidth());
                    }
                }
                GraphNode note = new GraphNode(pair[0] + "n", Data.shortName(pair[1], 46));
                note.setSize(320, 50);
                note.setShape(GraphShapes.NOTE);
                note.setStyleKey("plain");
                tip(note, pair[1]);
                note.setDescription("comment");
                note.setUserData(step.getUserData());
                note.setPosition(right + 40, step.getY());
                model.addNode(note);
                edge(model, pair[0], note.getId(), null, true);
            }
        }

        /// The steps are of the base revision: their lines are old line numbers.
        FlowBuilder oldSide() {
            oldSide = true;
            return this;
        }

        int getChangedSteps() {
            return changedSteps;
        }

        void build(Map<String, Object> method) {
            String start = node(method, GraphShapes.TERMINATOR, "start");
            List<String> exits = new ArrayList<String>();
            exits.add(start);
            for (Map<String, Object> b : Data.maps(method, "b")) {
                exits = sequence(Data.maps(b, "s"), exits, null);
            }
            if (!exits.isEmpty()) {
                GraphNode end = new GraphNode("end", "end");
                end.setSize(120, 44);
                end.setShape(GraphShapes.TERMINATOR);
                end.setStyleKey("plain");
                model.addNode(end);
                for (String e : exits) {
                    edge(model, e, "end", null, false);
                }
            }
        }

        private List<String> sequence(List<Map<String, Object>> steps, List<String> entries, String label) {
            List<String> exits = entries;
            String pending = label;
            for (Map<String, Object> s : steps) {
                exits = step(s, exits, pending);
                pending = null;
            }
            return exits;
        }

        private List<String> step(Map<String, Object> s, List<String> entries, String label) {
            String kind = Data.s(s, "k", "stmt");
            String shape = "if".equals(kind) || "switch".equals(kind) ? GraphShapes.DECISION
                    : "loop".equals(kind) ? GraphShapes.PREPARATION
                    : "try".equals(kind) || "sync".equals(kind) ? GraphShapes.ROUNDED
                    : "call".equals(kind) ? GraphShapes.SUBPROCESS
                    : "return".equals(kind) || "throw".equals(kind) ? GraphShapes.TERMINATOR : GraphShapes.RECT;
            String id = node(s, shape, null);
            for (String e : entries) {
                edge(model, e, id, label, false);
            }
            List<Map<String, Object>> branches = Data.maps(s, "b");
            List<String> out = new ArrayList<String>();
            if ("return".equals(kind) || "throw".equals(kind) || "break".equals(kind)) {
                return out;
            }
            if (branches.isEmpty()) {
                out.add(id);
                return out;
            }
            List<String> self = new ArrayList<String>();
            self.add(id);
            boolean loop = "loop".equals(kind);
            boolean hasElse = false;
            for (Map<String, Object> b : branches) {
                String bl = Data.s(b, "t", "");
                hasElse |= "no".equals(bl) || "else".equals(bl) || "default".equals(bl);
                List<Map<String, Object>> body = Data.maps(b, "s");
                List<String> ends = body.isEmpty() ? self : sequence(body, self, bl);
                if (loop) {
                    for (String e : ends) {
                        if (!e.equals(id)) {
                            edge(model, e, id, "again", true);
                        }
                    }
                } else {
                    for (String e : ends) {
                        if (!out.contains(e)) {
                            out.add(e);
                        }
                    }
                }
            }
            if ((loop || "try".equals(kind) || "sync".equals(kind) || !hasElse && !"switch".equals(kind))
                    && !out.contains(id)) {
                out.add(id);
            }
            return out;
        }

        private String node(Map<String, Object> s, String shape, String text) {
            String id = "f" + next++;
            int line = Data.i(s, "l", 1);
            String label = text != null ? text : Data.s(s, "t", "");
            boolean decision = GraphShapes.DECISION.equals(shape);
            GraphNode n = new GraphNode(id, Data.shortName(label, decision ? 34 : 42));
            n.setSize(300, decision ? 90 : 50);
            tip(n, label);
            n.setShape(shape);
            String style;
            if (styles != null) {
                style = text == null && styles.containsKey(s) ? styles.get(s) : "plain";
            } else {
                style = text == null && changedLine(line) ? "added" : "plain";
            }
            if (!"plain".equals(style)) {
                changedSteps++;
            }
            n.setStyleKey(style);
            String comment = text == null && comments != null ? comments.get(Integer.valueOf(line)) : null;
            String subject = text == null && subjects != null ? subjects.get(Integer.valueOf(line)) : null;
            n.setDescription("line " + line + (subject == null ? "" : ", from \"" + subject + "\""));
            if (comment != null || subject != null) {
                n.setTooltip(label + (comment == null ? "" : "\n// " + comment)
                        + (subject == null ? "" : "\nCommit: " + subject));
            }
            if (comment != null) {
                notes.add(new String[]{id, comment});
            }
            if (path != null) {
                n.setUserData(new Place(oldSide ? "old" : "file", path, Data.fileName(path), line, line));
            }
            model.addNode(n);
            return id;
        }

        private boolean changedLine(int line) {
            for (int[] r : changed) {
                if (line >= r[0] && line <= r[1]) {
                    return true;
                }
            }
            return false;
        }
    }
}
