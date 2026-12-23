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

import com.codename1.components.SpanLabel;
import com.codename1.components.SplitPane;
import com.codename1.graph.DefaultGraphModel;
import com.codename1.graph.GraphEdge;
import com.codename1.graph.GraphNode;
import com.codename1.graph.arrange.LayeredArrangement;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.graph.GraphAdapter;
import com.codename1.ui.graph.NodeGraph;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.LayeredLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The two views that explain a change instead of listing it.
///
/// - The **change graph**: every changed class as a box (green new, amber modified), the
///   unchanged classes it touches most in grey, and arrows from user to used. A branch that
///   changes too many classes to read starts at its modules; opening a module shows its
///   classes. Selecting a box describes it in the panel on the right; double-clicking opens it.
/// - The **outline** of a file: what it declares, each method's signature and doc line,
///   and which code outside the file it calls and is called by, every name a link.
final class ChangeViews {
    private ChangeViews() {
    }

    // ------------------------------------------------------------------ change graph

    static void graph(final CodeVisualizer app, final Place p, final Screens.Callback cb) {
        app.ask("changegraph " + p.arg, a -> {
            if (Data.error(a) != null) {
                cb.failed(Data.error(a));
                return;
            }
            final boolean modules = "module".equals(Data.s(a, "level"));
            DefaultGraphModel model = model(a, modules);
            if (model.getNodes().isEmpty()) {
                cb.ready(Screens.pane("Change graph", null, null, new Label("Nothing changed.", "VizEmpty")));
                return;
            }
            final NodeGraph g = Diagrams.fitted(model);
            g.setEditingEnabled(false);
            g.setGridVisible(false);
            g.setMinimapVisible(false);
            g.setEdgeStyle(NodeGraph.EDGE_STRAIGHT);
            final GraphFocus focus = new GraphFocus(g, new UmlRenderer());
            LayeredArrangement layered = new LayeredArrangement();
            layered.setDirection(LayeredArrangement.LEFT_TO_RIGHT);
            g.arrange(layered, false);
            final Inspector inspector = new Inspector(app);
            hint(inspector, modules);
            g.addGraphListener(new GraphAdapter() {
                @Override
                public void selectionChanged(NodeGraph graph) {
                    List<GraphNode> sel = graph.getSelectedNodes();
                    GraphEdge edge = graph.getSelectedEdge();
                    if (sel.size() == 1 && sel.get(0).getUserData() instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> n = (Map<String, Object>) sel.get(0).getUserData();
                        String id = sel.get(0).getId();
                        focus.focusNode(id);
                        if (modules) {
                            inspector.showModule(n);
                        } else if (neighbour(n)) {
                            List<String[]> pairs = new ArrayList<String[]>();
                            for (GraphEdge e : graph.getModel().getEdges()) {
                                if (e.touches(id)) {
                                    pairs.add(new String[]{e.getSourceId(), e.getTargetId()});
                                }
                            }
                            inspector.showCalls("How the change uses " + Data.s(n, "n", "?"), "Unchanged class",
                                    null, pairs);
                        } else {
                            inspector.showClass(n);
                        }
                    } else if (edge != null) {
                        focus.focusEdge(edge);
                        String ch = edge.getUserData() instanceof Map ? Data.s(Data.map(edge.getUserData()), "ch", "")
                                : "";
                        if ("added".equals(graph.getModel().getNode(edge.getSourceId()).getStyleKey())
                                || "added".equals(graph.getModel().getNode(edge.getTargetId()).getStyleKey())) {
                            ch = "A";
                        }
                        String status = "A".equals(ch) ? "New connection" : "M".equals(ch)
                                ? "Existing connection, new calls" : "Unchanged connection";
                        String title = label(graph, edge.getSourceId()) + "  ->  " + label(graph, edge.getTargetId());
                        if (modules) {
                            inspector.hint(title, status + ". Double-click either module to see the classes behind "
                                    + "this arrow.");
                        } else {
                            List<String[]> pairs = new ArrayList<String[]>();
                            pairs.add(new String[]{edge.getSourceId(), edge.getTargetId()});
                            inspector.showCalls(title, status, ch, pairs);
                        }
                    } else if (sel.isEmpty()) {
                        focus.focusNode(null);
                        hint(inspector, modules);
                    }
                }

                @Override
                public void nodeOpened(NodeGraph graph, GraphNode node) {
                    if (node.getUserData() instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> n = (Map<String, Object>) node.getUserData();
                        app.go(open(n, modules));
                    }
                }
            });
            Component canvas = LayeredLayout.encloseIn(g, zoomBar(g), legend());
            Component body = new SplitPane(Theme.split("40%", "66%", "100%"), canvas, inspector);
            String title = modules ? "Modules that changed" : p.arg.length() == 0 ? "Classes that changed"
                    : "Classes that changed in " + p.arg;
            int more = Data.i(a, "more", 0);
            String sub = (modules ? "Select a module or arrow to see what changed; double-click a module to open it."
                    : "Select a class or an arrow to see what changed and why. Hover an arrow for the newest call.")
                    + (more > 0 ? " " + more + " more untouched classes are hidden." : "");
            cb.ready(Screens.pane(title, sub, null, body));
        });
    }

    private static void hint(Inspector inspector, boolean modules) {
        inspector.hint(modules ? "Modules" : "What changed", modules
                ? "Select a module to see how much of it changed, or double-click it to see its classes."
                : "Select a class to see the commits behind it, the comments they added and each changed "
                + "method's diff. Select an arrow to see every call the branch added along it.");
    }

    /// The key to the colours, in the canvas's bottom left corner.
    private static Component legend() {
        Container key = new Container(new FlowLayout(Component.LEFT));
        key.setUIID("VizLegend");
        key.add(new Label("New", "VizKeyAdded"));
        key.add(new Label("Changed", "VizKeyModified"));
        key.add(new Label("Untouched", "VizKeyPlain"));
        key.add(new Label("Arrow: green new, amber more calls", "VizMeta"));
        Container corner = new Container(new BorderLayout());
        corner.add(BorderLayout.SOUTH, FlowLayout.encloseIn(key));
        return corner;
    }

    /// The boxes and arrows of a `changegraph` answer; each node keeps its answer as user data.
    static DefaultGraphModel model(Map<String, Object> a, boolean modules) {
        DefaultGraphModel model = new DefaultGraphModel();
        for (Map<String, Object> n : Data.maps(a, "nodes")) {
            GraphNode g = new GraphNode(Data.s(n, "id", "?"), Data.s(n, "n", "?"));
            g.setSize(modules ? 260 : 220, 64);
            boolean nb = neighbour(n);
            g.setStyleKey(nb ? "plain" : "A".equals(Data.s(n, "ch")) ? "added" : "modified");
            g.setDescription(describe(n, modules));
            g.setUserData(n);
            model.addNode(g);
        }
        for (Map<String, Object> e : Data.maps(a, "edges")) {
            String f = Data.s(e, "f", "");
            String t = Data.s(e, "t", "");
            if (model.getNode(f) == null || model.getNode(t) == null || model.getEdge(f + ">" + t) != null) {
                continue;
            }
            GraphEdge edge = new GraphEdge(f + ">" + t, f, t);
            boolean ext = "extends".equals(Data.s(e, "k"));
            edge.setLineStyle("uses".equals(Data.s(e, "k")) ? GraphEdge.LINE_DASHED : GraphEdge.LINE_SOLID);
            edge.setTargetArrow(ext ? GraphEdge.ARROW_OPEN : GraphEdge.ARROW_FILLED);
            String ch = Data.s(e, "ch", "");
            edge.setStyleKey("A".equals(ch) ? GraphFocus.NEW : "M".equals(ch) ? GraphFocus.GREW : null);
            edge.setUserData(e);
            if (Data.s(e, "tipCall") != null) {
                StringBuilder tip = new StringBuilder(Data.s(e, "tipCall"));
                if (Data.s(e, "tipNote") != null) {
                    tip.append("\n\"").append(Data.s(e, "tipNote")).append('"');
                }
                if (Data.s(e, "tipCommit") != null) {
                    tip.append("\nAdded in: ").append(Data.s(e, "tipCommit"));
                }
                if (Data.i(e, "tipMore", 0) > 0) {
                    tip.append("\n+").append(Data.i(e, "tipMore", 0)).append(" more new calls");
                }
                edge.setTooltip(tip.toString());
            }
            model.addEdge(edge);
        }
        return model;
    }

    private static String label(NodeGraph g, String id) {
        GraphNode n = g.getModel().getNode(id);
        return n == null ? id : n.getLabel();
    }

    /// Whether a node is unchanged context; the parser may hand JSON `true` back as text.
    private static boolean neighbour(Map<String, Object> n) {
        return "true".equals(String.valueOf(n.get("nb")));
    }

    private static String describe(Map<String, Object> n, boolean modules) {
        if (modules) {
            if (neighbour(n)) {
                return "unchanged module";
            }
            return Data.i(n, "types", 0) + " classes changed, " + Data.i(n, "lines", 0) + " lines";
        }
        String mod = Data.s(n, "mod", "");
        if (neighbour(n)) {
            return mod;
        }
        if ("A".equals(Data.s(n, "ch"))) {
            return "new, " + Data.i(n, "nm", 0) + " methods";
        }
        return Data.i(n, "cm", 0) + " of " + Data.i(n, "nm", 0) + " methods changed";
    }

    static Place open(Map<String, Object> n, boolean modules) {
        if (modules) {
            String mod = Data.s(n, "id", "");
            return new Place("graph", mod, "Change graph: " + mod);
        }
        if (neighbour(n)) {
            return new Place("type", Data.s(n, "id", ""), Data.s(n, "n", "?"));
        }
        String path = Data.s(n, "p", "");
        return new Place("file", path, Data.fileName(path));
    }

    /// The graph with its zoom controls over it, so every chart can be zoomed without a
    /// trackpad.
    static Component framed(NodeGraph g) {
        return LayeredLayout.encloseIn(g, zoomBar(g));
    }

    /// Zoom controls over the graph's top right corner; a trackpad pinch or Cmd with the
    /// wheel zooms too, and dragging the background pans.
    static Component zoomBar(final NodeGraph g) {
        Container top = new Container(new BorderLayout());
        top.add(BorderLayout.EAST, zoomButtons(() -> g.setZoom(g.getZoom() / 1.25f),
                () -> g.setZoom(g.getZoom() * 1.25f), g::fitToView));
        Container corner = new Container(new BorderLayout());
        corner.add(BorderLayout.NORTH, top);
        return corner;
    }

    private static Button zoomButton(String name, char icon, Runnable does) {
        Button b = new Button("", "VizZoom");
        b.setMaterialIcon(icon, 4);
        b.setName(name);
        b.setTooltip(name);
        b.addActionListener(e -> does.run());
        return b;
    }

    static Container zoomButtons(Runnable out, Runnable in, Runnable fit) {
        Container bar = BoxLayout.encloseX(zoomButton("Zoom out", FontImage.MATERIAL_ZOOM_OUT, out),
                zoomButton("Zoom in", FontImage.MATERIAL_ZOOM_IN, in),
                zoomButton("Show all of it", FontImage.MATERIAL_FIT_SCREEN, fit));
        bar.setUIID("VizZoomBar");
        return bar;
    }

    static List<String> strings(Map<String, Object> m, String key) {
        List<String> out = new ArrayList<String>();
        Object v = m.get(key);
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                out.add(String.valueOf(o));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ outline

    /// What a file declares and how it is wired to the rest of the code.
    static Component outline(final CodeVisualizer app, Map<String, Object> o) {
        Container c = new Container(BoxLayout.y());
        c.setScrollableY(true);
        c.setUIID("VizOutline");
        for (Map<String, Object> t : Data.maps(o, "types")) {
            Container head = new Container(BoxLayout.y());
            head.setUIID("VizOutlineType");
            StringBuilder decl = new StringBuilder(Data.s(t, "k", "class")).append(' ').append(Data.s(t, "n", "?"));
            head.add(new Label(decl.toString(), "VizPaneTitle"));
            if (Data.s(t, "doc") != null) {
                head.add(new SpanLabel(Data.s(t, "doc"), "VizDetailText"));
            }
            links(app, head, "Extends", Data.maps(t, "supers"), 0, true);
            links(app, head, "Used by", Data.maps(t, "usedBy"), Data.i(t, "usedByCount", 0), true);
            c.add(head);
            for (Map<String, Object> m : Data.maps(t, "methods")) {
                c.add(methodRow(app, t, m));
            }
        }
        return c;
    }

    private static Component methodRow(final CodeVisualizer app, Map<String, Object> t, final Map<String, Object> m) {
        Container row = new Container(BoxLayout.y());
        String ch = Data.s(m, "ch");
        row.setUIID("A".equals(ch) ? "VizOutlineAdded" : "M".equals(ch) ? "VizOutlineModified" : "VizOutlineRow");
        final String title = Data.s(t, "n", "") + "." + Data.s(m, "n", "?");
        Button sig = new Button(Data.s(m, "sig", "?"), "VizSignature");
        sig.addActionListener(e -> app.go(new Place("method", String.valueOf(Data.i(m, "id", -1)), title)));
        row.add(sig);
        if (Data.s(m, "doc") != null) {
            row.add(new SpanLabel(Data.s(m, "doc"), "VizDetailText"));
        }
        links(app, row, "Calls", Data.maps(m, "calls"), Data.i(m, "callsCount", 0), false);
        links(app, row, "Called by", Data.maps(m, "callers"), Data.i(m, "callersCount", 0), false);
        return row;
    }

    /// A caption and a row of links: to classes (`types`) or to methods.
    private static void links(final CodeVisualizer app, Container to, String caption, List<Map<String, Object>> refs,
                              int total, boolean types) {
        if (refs.isEmpty()) {
            return;
        }
        Container row = new Container(new FlowLayout(Component.LEFT));
        row.add(new Label(caption, "VizLinkCaption"));
        for (final Map<String, Object> r : refs) {
            final String name = types ? Data.s(r, "n", "?") : Data.s(r, "on", "") + "." + Data.s(r, "n", "?");
            Button b = new Button(name, "A".equals(Data.s(r, "ch")) || "M".equals(Data.s(r, "ch"))
                    ? "VizLinkChanged" : "VizLink");
            b.addActionListener(e -> app.go(types ? new Place("type", Data.s(r, "q", ""), name)
                    : new Place("method", String.valueOf(Data.i(r, "id", -1)), name)));
            row.add(b);
        }
        if (total > refs.size()) {
            row.add(new Label("+" + (total - refs.size()) + " more", "VizLinkCaption"));
        }
        to.add(row);
    }
}
