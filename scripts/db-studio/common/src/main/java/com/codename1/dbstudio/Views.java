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
package com.codename1.dbstudio;

import com.codename1.components.SpanLabel;
import com.codename1.graph.DefaultGraphModel;
import com.codename1.graph.GraphEdge;
import com.codename1.graph.GraphNode;
import com.codename1.graph.arrange.LayeredArrangement;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.chart.Chart;
import com.codename1.ui.chart.axis.Axis;
import com.codename1.ui.chart.axis.CategoryAxis;
import com.codename1.ui.chart.axis.NumberAxis;
import com.codename1.ui.chart.series.BarSeries;
import com.codename1.ui.graph.DefaultGraphEdgeRenderer;
import com.codename1.ui.graph.DefaultGraphNodeRenderer;
import com.codename1.ui.graph.GraphAdapter;
import com.codename1.ui.graph.NodeGraph;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.table.DefaultTableModel;
import com.codename1.ui.table.Table;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The studio's views, each built on the EDT from the parsed `model` answer.
final class Views {
    static final int ERROR = 0xd93025;
    static final int WARNING = 0xe8a317;
    static final int INFO = 0x2f6bff;
    static final int OK = 0x2e9e5b;
    static final int NEUTRAL = 0x8a8a8a;

    /// The finding categories, in the order the summary charts them.
    static final String[] CATEGORIES = {"ORM", "MAP", "PERF", "XDB"};

    private static final int BOX_W = 220;

    private Views() {
    }

    static int color(String severity) {
        if ("ERROR".equals(severity)) {
            return ERROR;
        }
        if ("WARNING".equals(severity)) {
            return WARNING;
        }
        if ("INFO".equals(severity)) {
            return INFO;
        }
        return "OK".equals(severity) ? OK : NEUTRAL;
    }

    /// The schema the diagrams draw: the compared one, else the first engine's plan.
    static Map<String, Object> schema(Map<String, Object> model) {
        Map<String, Object> actual = Data.map(model, "actual");
        if (actual != null) {
            return actual;
        }
        Map<String, Object> planned = Data.map(model, "planned");
        if (planned == null) {
            return null;
        }
        for (String engine : Data.strings(Data.map(model, "summary"), "engines")) {
            Map<String, Object> s = Data.map(planned, engine);
            if (s != null) {
                return s;
            }
        }
        return null;
    }

    /// The worst severity among the findings about an entity or its table, or "OK".
    static String worst(Map<String, Object> model, String entity, String table) {
        String worst = "OK";
        for (Map<String, Object> f : Data.maps(model, "findings")) {
            if (about(f, entity, table)) {
                worst = worse(worst, Data.s(f, "severity", "INFO"));
            }
        }
        return worst;
    }

    static boolean about(Map<String, Object> f, String entity, String table) {
        String subject = Data.s(f, "subject", "");
        return entity != null && (subject.equals("entity:" + entity) || subject.startsWith("entity:" + entity + "."))
                || table != null && (subject.equals("table:" + table) || subject.startsWith("table:" + table + ".")
                || subject.startsWith("table:" + table + " "));
    }

    static String worse(String a, String b) {
        return rank(b) < rank(a) ? b : a;
    }

    private static int rank(String severity) {
        if ("ERROR".equals(severity)) {
            return 0;
        }
        if ("WARNING".equals(severity)) {
            return 1;
        }
        return "INFO".equals(severity) ? 2 : 3;
    }

    // ------------------------------------------------------------------ summary

    static Component summary(final DbStudio app, Map<String, Object> model) {
        Map<String, Object> s = Data.map(model, "summary");
        Container c = body();
        Container tiles = new Container(new GridLayout(1, 4));
        tiles.add(tile(app, "Entities", Data.i(s, "entities", 0), -1, "mapping"));
        tiles.add(tile(app, "Errors", Data.i(s, "errors", 0), ERROR, "ERROR"));
        tiles.add(tile(app, "Warnings", Data.i(s, "warnings", 0), WARNING, "WARNING"));
        tiles.add(tile(app, "Notes", Data.i(s, "infos", 0), INFO, "INFO"));
        c.add(tiles);
        c.add(heading("Findings by category"));
        Chart chart = categoryChart(model);
        Container chartBox = new Container(new BorderLayout()) {
            @Override
            protected com.codename1.ui.geom.Dimension calcPreferredSize() {
                return new com.codename1.ui.geom.Dimension(600, 360);
            }
        };
        chartBox.add(BorderLayout.CENTER, chart);
        c.add(chartBox);
        c.add(heading("Entity by engine"));
        SpanLabel legend = new SpanLabel("Each cell is the worst finding that applies to the entity on that engine.");
        legend.setTextUIID("StudioSubtle");
        c.add(legend);
        c.add(matrix(app, model));
        return page(header("Summary", Data.s(s, "flavour", "") + " ORM, " + Data.i(s, "queries", 0)
                + " repository queries, " + Data.i(s, "migrations", 0) + " migrations. Engines: "
                + String.join(", ", Data.strings(s, "engines")) + ". Compared with: " + Data.s(s, "compared", "none") + "."), c);
    }

    /// A summary card: a large count over its label; a click opens what it counts.
    private static Component tile(final DbStudio app, String title, int count, int color, final String target) {
        Container card = new Container(BoxLayout.y());
        card.setUIID("StudioCard");
        Label value = new Label(String.valueOf(count), "StudioStatValue");
        if (color >= 0 && count > 0) {
            value.getAllStyles().setFgColor(color);
        }
        card.add(value);
        card.add(new Label(title, "StudioStatLabel"));
        Button lead = new Button();
        lead.addActionListener(e -> {
            if ("mapping".equals(target)) {
                app.go("mapping", "");
            } else {
                app.go("findings", target);
            }
        });
        card.setLeadComponent(lead);
        card.add(lead);
        lead.setVisible(false);
        return card;
    }

    private static final String[] SEVERITY_LABELS = {"Errors", "Warnings", "Notes"};

    /// Bars per category, one series per severity, so the chart reads as stacked counts.
    static Chart categoryChart(Map<String, Object> model) {
        double[] xs = new double[CATEGORIES.length];
        double[][] counts = new double[3][CATEGORIES.length];
        String[] sev = {"ERROR", "WARNING", "INFO"};
        for (int k = 0; k < CATEGORIES.length; k++) {
            xs[k] = k;
        }
        for (Map<String, Object> f : Data.maps(model, "findings")) {
            String cat = Data.s(f, "category", "");
            for (int k = 0; k < CATEGORIES.length; k++) {
                if (CATEGORIES[k].equals(cat)) {
                    counts[rank(Data.s(f, "severity", "INFO"))][k]++;
                }
            }
        }
        Chart chart = new Chart();
        chart.setXAxis(new CategoryAxis(Axis.BOTTOM, CATEGORIES));
        double top = 0;
        for (double[] row : counts) {
            for (double v : row) {
                top = Math.max(top, v);
            }
        }
        // Counts are whole: a range of at least five keeps every tick a whole number.
        chart.setYAxis(new NumberAxis(Axis.LEFT).setRange(0.0, Math.max(5.0, Math.ceil(top * 1.1))));
        for (int k = 0; k < sev.length; k++) {
            BarSeries series = new BarSeries(SEVERITY_LABELS[k]);
            series.setData(xs, counts[k]);
            series.setColor(color(sev[k]));
            chart.addSeries(series);
        }
        chart.setLegendPosition(Chart.LEGEND_TOP);
        return chart;
    }

    /// The entity by engine heat map: each cell is the worst finding that applies on
    /// that engine; a click opens the entity.
    static Component matrix(final DbStudio app, Map<String, Object> model) {
        Map<String, Object> m = Data.map(model, "matrix");
        List<String> engines = Data.strings(m, "engines");
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>(Data.maps(m, "rows"));
        // Worst first, so the entities that need attention are at the top.
        java.util.Collections.sort(rows, (x, y) -> rowRank(x) - rowRank(y));
        if (rows.isEmpty()) {
            return new Label("No entities", "StudioSubtle");
        }
        Container grid = new Container(new GridLayout(rows.size() + 1, engines.size() + 1));
        grid.add(new Label("", "StudioHeaderCell"));
        for (String e : engines) {
            grid.add(new Label(e, "StudioHeaderCell"));
        }
        for (Map<String, Object> row : rows) {
            final String entity = Data.s(row, "entity", "");
            Button name = new Button(Data.simple(entity));
            name.setUIID("StudioRowName");
            name.addActionListener(ev -> app.go("mapping", entity));
            grid.add(name);
            for (String cell : Data.strings(row, "cells")) {
                Label l = new Label(cellText(cell), "StudioCell");
                l.getAllStyles().setBgColor(color(cell));
                l.getAllStyles().setBgTransparency(255);
                grid.add(l);
            }
        }
        return grid;
    }

    private static int rowRank(Map<String, Object> row) {
        int best = 3;
        int count = 0;
        for (String cell : Data.strings(row, "cells")) {
            int r = rank(cell);
            best = Math.min(best, r);
            if (r < 3) {
                count++;
            }
        }
        return best * 100 - count;
    }

    private static String cellText(String severity) {
        return "ERROR".equals(severity) ? "Error" : "WARNING".equals(severity) ? "Warning"
                : "INFO".equals(severity) ? "Note" : "OK";
    }

    // ------------------------------------------------------------------ diagrams

    static NodeGraph graph(final DbStudio app, DefaultGraphModel model) {
        NodeGraph g = new NodeGraph(model) {
            private int fittedW;
            private int fittedH;

            @Override
            protected void laidOut() {
                super.laidOut();
                if (getWidth() > 0 && (getWidth() != fittedW || getHeight() != fittedH)) {
                    fittedW = getWidth();
                    fittedH = getHeight();
                    com.codename1.ui.CN.callSerially(this::fitToView);
                }
            }
        };
        g.setEditingEnabled(false);
        g.setGridVisible(false);
        g.setMinimapVisible(false);
        g.setEdgeStyle(NodeGraph.EDGE_ORTHOGONAL);
        DefaultGraphNodeRenderer nodes = new TableCardRenderer();
        DefaultGraphEdgeRenderer edges = new DefaultGraphEdgeRenderer();
        String[] keys = {"ERROR", "WARNING", "INFO", "OK", "table"};
        for (String k : keys) {
            nodes.setAccent(k, color(k));
            edges.setColor(k, color(k));
        }
        g.setNodeRenderer(nodes);
        g.setEdgeRenderer(edges);
        g.addGraphListener(new GraphAdapter() {
            @Override
            public void nodeOpened(NodeGraph graph, GraphNode node) {
                Object place = node.getUserData();
                if (place instanceof String[]) {
                    String[] p = (String[]) place;
                    app.go(p[0], p[1]);
                }
            }
        });
        return g;
    }

    /// The tables and their foreign keys, laid out in layers. `focus`, when given,
    /// narrows the diagram to that table and its neighbours.
    static Component er(final DbStudio app, Map<String, Object> model, String focus) {
        Map<String, Object> schema = schema(model);
        List<Map<String, Object>> tables = Data.maps(schema, "tables");
        if (tables.isEmpty()) {
            return new SpanLabel("No tables to draw.");
        }
        DefaultGraphModel g = new DefaultGraphModel();
        List<String> keep = null;
        boolean all = "*".equals(focus);
        boolean overview = !all && (focus == null || focus.length() == 0) && tables.size() > 24;
        if (overview) {
            // A hundred tables at once is unreadable: start from those with findings and
            // what they reference, at most 24; "All tables" and a search show the rest.
            keep = new ArrayList<String>();
            for (Map<String, Object> t : tables) {
                String name = Data.s(t, "name", "");
                if (!"OK".equals(worst(model, null, name)) && keep.size() < 24) {
                    keep.add(Data.asciiLower(name));
                }
            }
            for (int k = 0; k < tables.size() && keep.size() < 24; k++) {
                String name = Data.asciiLower(Data.s(tables.get(k), "name", ""));
                if (!keep.contains(name)) {
                    keep.add(name);
                }
            }
        } else if (!all && focus != null && focus.length() > 0) {
            keep = new ArrayList<String>();
            keep.add(Data.asciiLower(focus));
            for (Map<String, Object> t : tables) {
                String name = Data.asciiLower(Data.s(t, "name", ""));
                for (Map<String, Object> fk : Data.maps(t, "foreignKeys")) {
                    String target = Data.asciiLower(Data.s(fk, "target", ""));
                    if (name.equals(keep.get(0)) && !keep.contains(target)) {
                        keep.add(target);
                    } else if (target.equals(keep.get(0)) && !keep.contains(name)) {
                        keep.add(name);
                    }
                }
            }
        }
        for (Map<String, Object> t : tables) {
            String name = Data.s(t, "name", "");
            if (keep != null && !keep.contains(Data.asciiLower(name))) {
                continue;
            }
            List<String> pk = Data.strings(t, "primaryKey");
            List<String> fkCols = new ArrayList<String>();
            for (Map<String, Object> fk : Data.maps(t, "foreignKeys")) {
                fkCols.addAll(Data.strings(fk, "columns"));
            }
            List<Map<String, Object>> columns = Data.maps(t, "columns");
            // Keys first, then the rest, at most twelve rows: a wide table is a card, not a wall.
            List<String> rowsOut = new ArrayList<String>();
            for (int pass = 0; pass < 2; pass++) {
                for (Map<String, Object> col : columns) {
                    String cn = Data.s(col, "name", "");
                    boolean key = pk.contains(cn) || fkCols.contains(cn);
                    if (key == (pass == 0)) {
                        rowsOut.add((pk.contains(cn) ? "P" : fkCols.contains(cn) ? "F" : " ") + "|" + cn + "|"
                                + Data.s(col, "type", ""));
                    }
                }
            }
            int cap = 12;
            if (rowsOut.size() > cap) {
                int more = rowsOut.size() - (cap - 1);
                rowsOut = new ArrayList<String>(rowsOut.subList(0, cap - 1));
                rowsOut.add(" |+" + more + " more columns|");
            }
            String[] card = new String[rowsOut.size() + 2];
            card[0] = "table";
            card[1] = name;
            for (int k = 0; k < rowsOut.size(); k++) {
                card[k + 2] = rowsOut.get(k);
            }
            GraphNode n = new GraphNode("t:" + Data.asciiLower(name), name, 0, 0, BOX_W,
                    TableCardRenderer.HEADER + Math.max(1, rowsOut.size()) * TableCardRenderer.ROW + 6);
            n.setStyleKey(worst(model, null, name));
            n.setTooltip(name + ": " + columns.size() + " columns");
            n.setUserData(card);
            g.addNode(n);
        }
        for (Map<String, Object> t : tables) {
            String from = "t:" + Data.asciiLower(Data.s(t, "name", ""));
            int k = 0;
            for (Map<String, Object> fk : Data.maps(t, "foreignKeys")) {
                String to = "t:" + Data.asciiLower(Data.s(fk, "target", ""));
                if (g.getNode(from) != null && g.getNode(to) != null && !from.equals(to)) {
                    GraphEdge e = new GraphEdge(from + ">" + to + "#" + (k++), from, to);
                    e.setTooltip(String.valueOf(Data.strings(fk, "columns")));
                    e.setTargetArrow(GraphEdge.ARROW_FILLED);
                    g.addEdge(e);
                }
            }
        }
        LayeredArrangement a = new LayeredArrangement();
        a.setDirection(LayeredArrangement.LEFT_TO_RIGHT);
        a.arrange(g).apply(g);
        gridIsolated(g);
        Map<String, Object> s = schema;
        String what = "compared".equals(Data.s(s, "source", "")) || "database".equals(Data.s(s, "source", ""))
                ? "The " + Data.s(s, "engine", "") + " database" : "The tables the ORM plans on " + Data.s(s, "engine", "");
        final NodeGraph graph = graph(app, g);
        graph.setZoomRange(0.15f, 4f);
        Button in = tool("+", false);
        in.addActionListener(e -> graph.zoomAt(1.25f, graph.getAbsoluteX() + graph.getWidth() / 2,
                graph.getAbsoluteY() + graph.getHeight() / 2));
        Button out = tool("\u2212", false);
        out.addActionListener(e -> graph.zoomAt(0.8f, graph.getAbsoluteX() + graph.getWidth() / 2,
                graph.getAbsoluteY() + graph.getHeight() / 2));
        Button fit = tool("Fit", false);
        fit.addActionListener(e -> graph.fitToView());
        Button allTables = tool(all ? "Overview" : "All " + tables.size() + " tables", all);
        allTables.addActionListener(e -> app.go("er", all ? "" : "*"));
        final com.codename1.ui.TextField find = new com.codename1.ui.TextField("", "Find table", 14,
                com.codename1.ui.TextField.ANY);
        find.setUIID("StudioFilter");
        find.setDoneListener(e -> {
            String q = Data.asciiLower(find.getText().trim());
            for (Map<String, Object> t : tables) {
                String name = Data.s(t, "name", "");
                if (q.length() > 0 && Data.asciiLower(name).indexOf(q) >= 0) {
                    app.go("er", name);
                    return;
                }
            }
        });
        String title = all ? "Schema diagram: all tables" : overview ? "Schema diagram: " + keep.size() + " of "
                + tables.size() + " tables" : keep == null ? "Schema diagram" : "Schema diagram: " + focus;
        return page(header(title, what + ", with foreign keys as arrows. The color of a card is its worst finding; "
                + "drag to pan, Ctrl or Cmd with the wheel to zoom, double-click a card to open the table.",
                find, out, in, fit, allTables), graph);
    }

    /// Packs the diagram: the layered layout places each group of tables joined by
    /// foreign keys well, but leaves the groups far apart and stacks every unconnected
    /// table in one column, which fitting shrinks to dots. Each group keeps its own
    /// layout and is moved, as a block, into rows about as wide as the whole is tall.
    static void gridIsolated(DefaultGraphModel g) {
        List<GraphNode> nodes = g.getNodes();
        java.util.Map<String, String> parent = new java.util.HashMap<String, String>();
        for (GraphNode n : nodes) {
            parent.put(n.getId(), n.getId());
        }
        for (GraphEdge e : g.getEdges()) {
            String a = root(parent, e.getSourceId());
            String b = root(parent, e.getTargetId());
            if (a != null && b != null && !a.equals(b)) {
                parent.put(a, b);
            }
        }
        java.util.Map<String, List<GraphNode>> groups = new java.util.LinkedHashMap<String, List<GraphNode>>();
        for (GraphNode n : nodes) {
            String r = root(parent, n.getId());
            List<GraphNode> list = groups.get(r);
            if (list == null) {
                list = new ArrayList<GraphNode>();
                groups.put(r, list);
            }
            list.add(n);
        }
        // Largest groups first, so the connected part of the schema leads.
        List<List<GraphNode>> ordered = new ArrayList<List<GraphNode>>(groups.values());
        java.util.Collections.sort(ordered, (x, y) -> y.size() - x.size());
        double area = 0;
        double widest = 0;
        List<double[]> boxes = new ArrayList<double[]>();
        for (List<GraphNode> group : ordered) {
            double x0 = Double.MAX_VALUE;
            double y0 = Double.MAX_VALUE;
            double x1 = -Double.MAX_VALUE;
            double y1 = -Double.MAX_VALUE;
            for (GraphNode n : group) {
                x0 = Math.min(x0, n.getX());
                y0 = Math.min(y0, n.getY());
                x1 = Math.max(x1, n.getX() + n.getWidth());
                y1 = Math.max(y1, n.getY() + n.getHeight());
            }
            boxes.add(new double[]{x0, y0, x1 - x0, y1 - y0});
            area += (x1 - x0 + 40) * (y1 - y0 + 40);
            widest = Math.max(widest, x1 - x0);
        }
        double rowWidth = Math.max(widest, Math.sqrt(area) * 1.6);
        double x = 0;
        double y = 0;
        double rowHeight = 0;
        for (int k = 0; k < ordered.size(); k++) {
            double[] box = boxes.get(k);
            if (x > 0 && x + box[2] > rowWidth) {
                x = 0;
                y += rowHeight + 40;
                rowHeight = 0;
            }
            for (GraphNode n : ordered.get(k)) {
                n.setPosition(n.getX() - box[0] + x, n.getY() - box[1] + y);
            }
            x += box[2] + 40;
            rowHeight = Math.max(rowHeight, box[3]);
        }
    }

    private static String root(java.util.Map<String, String> parent, String id) {
        String r = id;
        while (r != null && !r.equals(parent.get(r))) {
            r = parent.get(r);
        }
        return r;
    }

    /// A view's header: title, an optional subtitle under it, and tools on the right.
    static Container header(String title, String subtitle, Component... tools) {
        Container text = new Container(BoxLayout.y());
        text.add(new Label(title, "StudioTitle"));
        if (subtitle != null && subtitle.length() > 0) {
            SpanLabel sub = new SpanLabel(subtitle);
            sub.setTextUIID("StudioSubtle");
            text.add(sub);
        }
        Container h = new Container(new BorderLayout());
        h.setUIID("StudioHeader");
        h.add(BorderLayout.CENTER, text);
        if (tools.length > 0) {
            Container right = new Container(new FlowLayout(Component.RIGHT, Component.CENTER));
            for (Component t : tools) {
                right.add(t);
            }
            h.add(BorderLayout.EAST, right);
        }
        return h;
    }

    /// A header over a body that fills the rest of the pane.
    static Container page(Container header, Component body) {
        Container c = new Container(new BorderLayout());
        c.add(BorderLayout.NORTH, header);
        c.add(BorderLayout.CENTER, body);
        return c;
    }

    /// The scrolling, padded column most views put their content in.
    static Container body() {
        Container b = new Container(BoxLayout.y());
        b.setUIID("StudioBody");
        b.setScrollableY(true);
        return b;
    }

    static Button tool(String text, boolean on) {
        Button b = new Button(text);
        b.setUIID(on ? "StudioToolOn" : "StudioTool");
        return b;
    }

    /// A table drawn as a list: rows split by a hairline, no cell grid.
    static Table plainTable(DefaultTableModel model) {
        Table t = new Table(model);
        t.setDrawBorder(false);
        t.setCollapseBorder(true);
        return t;
    }

    static Label heading(String text) {
        return new Label(text, "StudioHeading");
    }

    static Map<String, Object> tableIn(Map<String, Object> schema, String name) {
        for (Map<String, Object> t : Data.maps(schema, "tables")) {
            if (Data.s(t, "name", "").equalsIgnoreCase(name)) {
                return t;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ lists

    /// The findings, filtered by `filter`: a severity (ERROR, WARNING, INFO), a category
    /// (ORM, MAP, PERF, XDB), a rule id, or a subject prefix; empty shows them all.
    static Component findings(final DbStudio app, Map<String, Object> model, String filter) {
        Container c = body();
        String current = filter == null ? "" : filter;
        Container filters = new Container(new FlowLayout());
        String[] names = {"", "ERROR", "WARNING", "INFO", "ORM", "MAP", "PERF", "XDB"};
        String[] labels = {"All", "Errors", "Warnings", "Notes", "ORM", "Mapping", "Performance", "Cross-engine"};
        for (int k = 0; k < names.length; k++) {
            final String f = names[k];
            Button b = tool(labels[k], f.equals(current));
            b.addActionListener(e -> app.go("findings", f));
            filters.add(b);
        }
        List<Map<String, Object>> shown = matching(model, filter);
        for (Map<String, Object> f : shown) {
            c.add(findingRow(app, f));
        }
        if (shown.isEmpty()) {
            c.add(new Label("Nothing to report", "StudioSubtle"));
        }
        Container head = header("Findings", shown.size() + (shown.size() == 1 ? " finding" : " findings")
                + (current.length() == 0 ? "" : " matching " + current));
        Container north = new Container(BoxLayout.y());
        north.add(head);
        Container bar = new Container(new BorderLayout());
        bar.setUIID("StudioHeader");
        bar.add(BorderLayout.CENTER, filters);
        north.add(bar);
        Container page = new Container(new BorderLayout());
        page.add(BorderLayout.NORTH, north);
        page.add(BorderLayout.CENTER, c);
        return page;
    }

    static List<Map<String, Object>> matching(Map<String, Object> model, String filter) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> f : Data.maps(model, "findings")) {
            if (filter == null || filter.length() == 0 || filter.equals(Data.s(f, "severity"))
                    || filter.equals(Data.s(f, "category")) || filter.equals(Data.s(f, "rule"))
                    || Data.s(f, "subject", "").startsWith(filter)) {
                out.add(f);
            }
        }
        return out;
    }

    static Component findingRow(final DbStudio app, Map<String, Object> f) {
        Container row = new Container(BoxLayout.y());
        row.setUIID("StudioRow");
        String severity = Data.s(f, "severity", "INFO");
        Label chip = new Label(cellText(severity), "StudioChip");
        chip.getAllStyles().setBgColor(color(severity));
        chip.getAllStyles().setBgTransparency(255);
        final String subject = Data.s(f, "subject", "");
        List<String> engines = Data.strings(f, "engines");
        Container head = new Container(new BorderLayout());
        head.add(BorderLayout.WEST, FlowLayout.encloseIn(chip, new Label(Data.s(f, "rule", ""), "StudioRule"),
                new Label(subject, "StudioSubject")));
        if (!engines.isEmpty()) {
            head.add(BorderLayout.EAST, new Label(String.join(", ", engines), "StudioSubject"));
        }
        row.add(head);
        SpanLabel message = new SpanLabel(Data.s(f, "message", ""));
        message.setTextUIID("StudioMessage");
        row.add(message);
        String hint = Data.s(f, "hint", "");
        if (hint.length() > 0) {
            SpanLabel h = new SpanLabel(hint);
            h.setTextUIID("StudioHint");
            row.add(h);
        }
        Button open = new Button(subject.startsWith("entity:") ? "Open entity" : "Show in diagram");
        open.setUIID("StudioLink");
        open.addActionListener(e -> {
            if (subject.startsWith("entity:")) {
                app.go("entity", entityOf(app.getModel(), subject.substring(7)));
            } else if (subject.startsWith("table:")) {
                String rest = subject.substring(6);
                int dot = rest.indexOf('.');
                int sp = rest.indexOf(' ');
                int end = dot < 0 ? sp : sp < 0 ? dot : Math.min(dot, sp);
                app.go("er", end < 0 ? rest : rest.substring(0, end));
            }
        });
        if (subject.startsWith("entity:") || subject.startsWith("table:")) {
            row.add(FlowLayout.encloseIn(open));
        }
        return row;
    }

    /// The entity a subject `com.example.Customer.name` names: the longest entity name it
    /// starts with.
    static String entityOf(Map<String, Object> model, String subject) {
        String best = subject;
        int len = -1;
        for (Map<String, Object> e : Data.maps(model, "entities")) {
            String name = Data.s(e, "name", "");
            if ((subject.equals(name) || subject.startsWith(name + ".")) && name.length() > len) {
                best = name;
                len = name.length();
            }
        }
        return best;
    }

    static Component table(final DbStudio app, Map<String, Object> model, final String name, ModelService service) {
        Map<String, Object> t = tableIn(schema(model), name);
        Container c = body();
        if (t == null) {
            c.add(new SpanLabel("The table is not in the schema."));
            return page(header(name, null), c);
        }
        Button diagram = tool("Show in diagram", false);
        diagram.addActionListener(e -> app.go("er", name));
        Container tableHeader = header(name, "Table in the " + Data.s(schema(model), "source", "")
                + " schema (" + Data.s(schema(model), "engine", "") + ").", diagram);
        List<String> pk = Data.strings(t, "primaryKey");
        List<Map<String, Object>> cols = Data.maps(t, "columns");
        Object[][] data = new Object[cols.size()][];
        for (int k = 0; k < cols.size(); k++) {
            Map<String, Object> col = cols.get(k);
            data[k] = new Object[]{Data.s(col, "name", ""), Data.s(col, "type", ""),
                Data.b(col, "nullable") ? "yes" : "no", pk.contains(Data.s(col, "name", "")) ? "key" : "",
                Data.s(col, "collation", "")};
        }
        c.add(plainTable(new DefaultTableModel(new String[]{"Column", "Type", "Null", "Key", "Collation"}, data)));
        List<Map<String, Object>> fks = Data.maps(t, "foreignKeys");
        if (!fks.isEmpty()) {
            c.add(heading("Foreign keys"));
            Object[][] fd = new Object[fks.size()][];
            for (int k = 0; k < fks.size(); k++) {
                Map<String, Object> fk = fks.get(k);
                fd[k] = new Object[]{String.join(", ", Data.strings(fk, "columns")), Data.s(fk, "target", ""),
                    String.join(", ", Data.strings(fk, "targetColumns"))};
            }
            c.add(plainTable(new DefaultTableModel(new String[]{"Columns", "References", "Target columns"}, fd)));
        }
        List<Map<String, Object>> ixs = Data.maps(t, "indexes");
        if (!ixs.isEmpty()) {
            c.add(heading("Indexes"));
            Object[][] xd = new Object[ixs.size()][];
            for (int k = 0; k < ixs.size(); k++) {
                Map<String, Object> ix = ixs.get(k);
                xd[k] = new Object[]{Data.s(ix, "name", ""), String.join(", ", Data.strings(ix, "columns")),
                    Data.b(ix, "unique") ? "unique" : ""};
            }
            c.add(plainTable(new DefaultTableModel(new String[]{"Index", "Columns", "Unique"}, xd)));
        }
        if (service != null && service.hasDatabase() && Data.map(model, "actual") != null) {
            c.add(heading("Rows (first 100)"));
            Container rows = new Container(new BorderLayout());
            c.add(rows);
            String engine = Data.s(Data.map(model, "actual"), "engine", "");
            answerInto(rows, service, "query SELECT * FROM " + quote(name,
                    "mysql".equals(engine) || "mariadb".equals(engine) ? '`' : '"'));
        }
        return page(tableHeader, c);
    }

    /// An identifier quoted with `q`: backticks on MySQL and MariaDB, which read double
    /// quotes as a string unless ANSI_QUOTES is on, ANSI double quotes elsewhere.
    static String quote(String name, char q) {
        StringBuilder b = new StringBuilder().append(q);
        for (int k = 0; k < name.length(); k++) {
            char ch = name.charAt(k);
            if (ch == q) {
                b.append(q);
            }
            b.append(ch);
        }
        return b.append(q).toString();
    }

    /// The answer of a `query` request as a table: the first row is the header.
    static Component rows(String json) {
        Map<String, Object> answer = Data.parse(json);
        String error = Data.error(answer);
        if (error != null) {
            return new SpanLabel(error);
        }
        List<Object> rows = Data.list(answer, "root");
        if (rows.isEmpty()) {
            return new Label("No rows", "StudioSubtle");
        }
        List<Object> header = Data.list(rows.get(0));
        String[] names = new String[header.size()];
        for (int k = 0; k < names.length; k++) {
            names[k] = String.valueOf(header.get(k));
        }
        Object[][] data = new Object[rows.size() - 1][];
        for (int r = 1; r < rows.size(); r++) {
            List<Object> row = Data.list(rows.get(r));
            Object[] cells = new Object[names.length];
            for (int k = 0; k < names.length && k < row.size(); k++) {
                cells[k] = row.get(k) == null ? "NULL" : String.valueOf(row.get(k));
            }
            data[r - 1] = cells;
        }
        return plainTable(new DefaultTableModel(names, data));
    }

    /// The read-only console: a statement, Run and Explain. Writes are refused by the
    /// analyzer before they reach the database.
    static Component console(final DbStudio app, final ModelService service, String sql) {
        final TextArea input = new TextArea(sql == null ? "" : sql, 4, 60);
        input.setUIID("StudioMono");
        input.setHint("SELECT * FROM ...");
        final Container result = new Container(new BorderLayout());
        Container top = new Container(BoxLayout.y());
        top.add(input);
        Button run = new Button("Run");
        run.setUIID("StudioPrimary");
        Button explain = tool("Explain", false);
        top.add(FlowLayout.encloseIn(run, explain));
        final boolean db = service != null && service.hasDatabase();
        if (!db) {
            top.add(new SpanLabel("No database is connected. Start the studio with -Ddbstudio.url=JDBC-URL to query it."));
        }
        run.setEnabled(db);
        explain.setEnabled(db);
        run.addActionListener(e -> answerInto(result, service, "query " + input.getText()));
        explain.addActionListener(e -> answerInto(result, service, "explain " + input.getText()));
        Container body = new Container(new BorderLayout());
        body.setUIID("StudioBody");
        body.add(BorderLayout.NORTH, top);
        body.add(BorderLayout.CENTER, result);
        Container c = page(header("SQL console", "Read only: writes are refused, the connection is read only "
                + "and every statement is rolled back. Statements time out after 30 seconds."), body);
        if (db && sql != null && sql.trim().length() > 0) {
            answerInto(result, service, "query " + sql);
        }
        return c;
    }

    /// Asks on a worker thread, never the EDT, and puts the rows into `result` when
    /// they arrive.
    private static void answerInto(final Container result, final ModelService service, final String request) {
        result.removeAll();
        result.add(BorderLayout.CENTER, new Label("Running...", "StudioSubtle"));
        result.revalidate();
        com.codename1.ui.Display.getInstance().startThread(new Runnable() {
            @Override
            public void run() {
                final String answer = service.ask(request);
                com.codename1.ui.CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        result.removeAll();
                        result.add(BorderLayout.CENTER, rows(answer));
                        Container top = result.getParent();
                        (top == null ? result : top).revalidate();
                    }
                });
            }
        }, "dbstudio-query").start();
    }
}
