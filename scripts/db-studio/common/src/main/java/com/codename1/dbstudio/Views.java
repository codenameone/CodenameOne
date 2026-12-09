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
    private static final int BOX_H = 56;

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
        Container c = new Container(BoxLayout.y());
        c.setScrollableY(true);
        c.add(new Label("Summary", "StudioTitle"));
        c.add(new Label(Data.s(s, "flavour", "") + " ORM, " + Data.i(s, "entities", 0) + " entities, "
                + Data.i(s, "queries", 0) + " repository queries, " + Data.i(s, "migrations", 0)
                + " migrations; engines " + Data.strings(s, "engines") + "; compared with " + Data.s(s, "compared", "none"),
                "StudioSubtle"));
        Container tiles = new Container(new GridLayout(1, 3));
        tiles.add(tile(app, "Errors", Data.i(s, "errors", 0), ERROR, "ERROR"));
        tiles.add(tile(app, "Warnings", Data.i(s, "warnings", 0), WARNING, "WARNING"));
        tiles.add(tile(app, "Notes", Data.i(s, "infos", 0), INFO, "INFO"));
        c.add(tiles);
        c.add(new Label("Findings by category", "StudioTitle"));
        Chart chart = categoryChart(model);
        Container chartBox = new Container(new BorderLayout()) {
            @Override
            protected com.codename1.ui.geom.Dimension calcPreferredSize() {
                return new com.codename1.ui.geom.Dimension(600, 360);
            }
        };
        chartBox.add(BorderLayout.CENTER, chart);
        c.add(chartBox);
        c.add(new Label("Entity by engine (worst finding)", "StudioTitle"));
        c.add(matrix(app, model));
        return c;
    }

    private static Component tile(final DbStudio app, String title, int count, int color, final String severity) {
        Button b = new Button(count + " " + title);
        b.getAllStyles().setFgColor(color);
        b.addActionListener(e -> app.go("findings", severity));
        return b;
    }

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
        chart.setYAxis(new NumberAxis(Axis.LEFT));
        for (int k = 0; k < sev.length; k++) {
            BarSeries series = new BarSeries(sev[k]);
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
        List<Map<String, Object>> rows = Data.maps(m, "rows");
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
            name.addActionListener(ev -> app.go("entity", entity));
            grid.add(name);
            for (String cell : Data.strings(row, "cells")) {
                Label l = new Label(cell, "StudioCell");
                l.getAllStyles().setBgColor(color(cell));
                l.getAllStyles().setBgTransparency(255);
                grid.add(l);
            }
        }
        return grid;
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
        DefaultGraphNodeRenderer nodes = new DefaultGraphNodeRenderer();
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

    /// Entities on the left, the tables they map to on the right; the link from an entity
    /// to its table, and the box of each, takes the color of its worst finding. Relations
    /// between entities are dashed.
    static Component mapping(final DbStudio app, Map<String, Object> model) {
        DefaultGraphModel g = new DefaultGraphModel();
        List<Map<String, Object>> entities = Data.maps(model, "entities");
        Map<String, Object> schema = schema(model);
        int y = 0;
        for (Map<String, Object> e : entities) {
            String name = Data.s(e, "name", "");
            String table = Data.s(e, "table", "");
            String worst = worst(model, name, table);
            GraphNode n = new GraphNode("e:" + name, Data.simple(name), 0, y, BOX_W, BOX_H);
            n.setStyleKey(worst);
            n.setDescription(Data.maps(e, "fields").size() + " fields, " + Data.maps(e, "relations").size() + " relations");
            n.setTooltip(name);
            n.setUserData(new String[]{"entity", name});
            n.setPinned(true);
            g.addNode(n);
            String tid = "t:" + Data.asciiLower(table);
            if (g.getNode(tid) == null) {
                GraphNode t = new GraphNode(tid, table, BOX_W * 2, y, BOX_W, BOX_H);
                Map<String, Object> ts = tableIn(schema, table);
                t.setStyleKey(ts == null ? "ERROR" : "table");
                t.setDescription(ts == null ? "missing" : Data.maps(ts, "columns").size() + " columns");
                t.setUserData(new String[]{"table", table});
                t.setPinned(true);
                g.addNode(t);
            }
            GraphEdge link = new GraphEdge("map:" + name, n.getId(), tid);
            link.setStyleKey(worst);
            link.setTargetArrow(GraphEdge.ARROW_FILLED);
            g.addEdge(link);
            y += BOX_H + 48;
        }
        for (Map<String, Object> e : entities) {
            String name = Data.s(e, "name", "");
            for (Map<String, Object> r : Data.maps(e, "relations")) {
                String to = "e:" + Data.s(r, "target", "");
                String id = "rel:" + name + "." + Data.s(r, "field", "");
                if (g.getNode(to) != null && g.getEdge(id) == null && !to.equals("e:" + name)) {
                    GraphEdge rel = new GraphEdge(id, "e:" + name, to);
                    rel.setTooltip(Data.s(r, "field", "") + " (" + Data.s(r, "kind", "") + ")");
                    rel.setLineStyle(GraphEdge.LINE_DASHED);
                    rel.setTargetArrow(GraphEdge.ARROW_OPEN);
                    g.addEdge(rel);
                }
            }
        }
        if (entities.isEmpty()) {
            return new SpanLabel("The project has no @Entity classes, or they are not compiled yet.");
        }
        return titled("ORM mapping: entities and the tables they map to", graph(app, g));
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
        if (focus != null && focus.length() > 0) {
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
            StringBuilder cols = new StringBuilder();
            List<String> pk = Data.strings(t, "primaryKey");
            for (Map<String, Object> c : Data.maps(t, "columns")) {
                String cn = Data.s(c, "name", "");
                cols.append(pk.contains(cn) ? "* " : "  ").append(cn).append(' ').append(Data.s(c, "type", "")).append('\n');
            }
            int rows = Data.maps(t, "columns").size();
            GraphNode n = new GraphNode("t:" + Data.asciiLower(name), name, 0, 0, BOX_W, Math.max(BOX_H, 28 + rows * 16));
            n.setDescription(cols.toString().trim());
            n.setStyleKey(worst(model, null, name));
            n.setUserData(new String[]{"table", name});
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
        Map<String, Object> s = schema;
        return titled("Schema diagram (" + Data.s(s, "source", "") + ", " + Data.s(s, "engine", "") + ")"
                + (keep == null ? "" : ": " + focus), graph(app, g));
    }

    private static Component titled(String title, Component body) {
        Container c = new Container(new BorderLayout());
        c.add(BorderLayout.NORTH, new Label(title, "StudioTitle"));
        c.add(BorderLayout.CENTER, body);
        return c;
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
        Container c = new Container(BoxLayout.y());
        c.setScrollableY(true);
        c.add(new Label("Findings" + (filter == null || filter.length() == 0 ? "" : ": " + filter), "StudioTitle"));
        Container filters = new Container(new FlowLayout());
        String[] names = {"", "ERROR", "WARNING", "INFO", "ORM", "MAP", "PERF", "XDB"};
        for (final String f : names) {
            Button b = new Button(f.length() == 0 ? "All" : f);
            b.addActionListener(e -> app.go("findings", f));
            filters.add(b);
        }
        c.add(filters);
        int count = 0;
        for (Map<String, Object> f : matching(model, filter)) {
            c.add(findingRow(app, f));
            count++;
        }
        if (count == 0) {
            c.add(new Label("Nothing to report", "StudioSubtle"));
        }
        return c;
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
        Label head = new Label(severity + "  " + Data.s(f, "rule", "") + "  " + Data.s(f, "subject", ""));
        head.getAllStyles().setFgColor(color(severity));
        row.add(head);
        row.add(new SpanLabel(Data.s(f, "message", "")));
        String hint = Data.s(f, "hint", "");
        List<String> engines = Data.strings(f, "engines");
        if (hint.length() > 0 || !engines.isEmpty()) {
            SpanLabel h = new SpanLabel(hint + (engines.isEmpty() ? "" : " [" + engines + "]"));
            h.setTextUIID("StudioSubtle");
            row.add(h);
        }
        final String subject = Data.s(f, "subject", "");
        Button open = new Button("Open");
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
            row.add(FlowLayout.encloseRight(open));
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

    static Component entity(final DbStudio app, Map<String, Object> model, String name) {
        Map<String, Object> e = null;
        for (Map<String, Object> x : Data.maps(model, "entities")) {
            if (Data.s(x, "name", "").equals(name) || Data.simple(Data.s(x, "name", "")).equals(name)) {
                e = x;
            }
        }
        if (e == null) {
            return new SpanLabel("No entity " + name);
        }
        final String full = Data.s(e, "name", "");
        final String table = Data.s(e, "table", "");
        Container c = new Container(BoxLayout.y());
        c.setScrollableY(true);
        c.add(new Label(full, "StudioTitle"));
        Button t = new Button("Table " + table);
        t.addActionListener(ev -> app.go("table", table));
        c.add(FlowLayout.encloseIn(new Label("Maps to", "StudioSubtle"), t,
                new Label("key generation: " + Data.s(e, "generation", ""), "StudioSubtle")));
        List<Map<String, Object>> fields = Data.maps(e, "fields");
        Object[][] data = new Object[fields.size()][];
        for (int k = 0; k < fields.size(); k++) {
            Map<String, Object> f = fields.get(k);
            data[k] = new Object[]{Data.s(f, "field", ""), Data.s(f, "column", ""), Data.s(f, "javaType", ""),
                Data.s(f, "explicitType", ""), flags(f)};
        }
        c.add(new Label("Fields", "StudioTitle"));
        c.add(new Table(new DefaultTableModel(new String[]{"Field", "Column", "Java type", "SQL type", "Flags"}, data)));
        List<Map<String, Object>> rels = Data.maps(e, "relations");
        if (!rels.isEmpty()) {
            c.add(new Label("Relations", "StudioTitle"));
            Object[][] rd = new Object[rels.size()][];
            for (int k = 0; k < rels.size(); k++) {
                Map<String, Object> r = rels.get(k);
                rd[k] = new Object[]{Data.s(r, "field", ""), Data.s(r, "kind", ""), Data.simple(Data.s(r, "target", "")),
                    Data.s(r, "mappedBy", ""), Data.b(r, "lazy") ? "lazy" : "eager", Data.s(r, "joinTable", "")};
            }
            c.add(new Table(new DefaultTableModel(new String[]{"Field", "Kind", "Target", "Mapped by", "Fetch", "Join table"}, rd)));
        }
        c.add(new Label("Findings", "StudioTitle"));
        int n = 0;
        for (Map<String, Object> f : Data.maps(model, "findings")) {
            if (about(f, full, table)) {
                c.add(findingRow(app, f));
                n++;
            }
        }
        if (n == 0) {
            c.add(new Label("None", "StudioSubtle"));
        }
        return c;
    }

    private static String flags(Map<String, Object> f) {
        StringBuilder b = new StringBuilder();
        String[] keys = {"id", "generated", "version", "unique", "nullable"};
        for (String k : keys) {
            if (Data.b(f, k)) {
                b.append(b.length() == 0 ? "" : ", ").append(k);
            }
        }
        return b.toString();
    }

    static Component table(final DbStudio app, Map<String, Object> model, final String name, ModelService service) {
        Map<String, Object> t = tableIn(schema(model), name);
        Container c = new Container(BoxLayout.y());
        c.setScrollableY(true);
        c.add(new Label("Table " + name, "StudioTitle"));
        if (t == null) {
            c.add(new SpanLabel("The table is not in the schema."));
            return c;
        }
        Button diagram = new Button("Show in diagram");
        diagram.addActionListener(e -> app.go("er", name));
        c.add(FlowLayout.encloseIn(diagram));
        List<String> pk = Data.strings(t, "primaryKey");
        List<Map<String, Object>> cols = Data.maps(t, "columns");
        Object[][] data = new Object[cols.size()][];
        for (int k = 0; k < cols.size(); k++) {
            Map<String, Object> col = cols.get(k);
            data[k] = new Object[]{Data.s(col, "name", ""), Data.s(col, "type", ""),
                Data.b(col, "nullable") ? "yes" : "no", pk.contains(Data.s(col, "name", "")) ? "key" : "",
                Data.s(col, "collation", "")};
        }
        c.add(new Table(new DefaultTableModel(new String[]{"Column", "Type", "Null", "Key", "Collation"}, data)));
        List<Map<String, Object>> fks = Data.maps(t, "foreignKeys");
        if (!fks.isEmpty()) {
            c.add(new Label("Foreign keys", "StudioTitle"));
            for (Map<String, Object> fk : fks) {
                c.add(new Label(Data.strings(fk, "columns") + " -> " + Data.s(fk, "target", "") + Data.strings(fk, "targetColumns")));
            }
        }
        List<Map<String, Object>> ixs = Data.maps(t, "indexes");
        if (!ixs.isEmpty()) {
            c.add(new Label("Indexes", "StudioTitle"));
            for (Map<String, Object> ix : ixs) {
                c.add(new Label((Data.b(ix, "unique") ? "unique " : "") + Data.s(ix, "name", "") + " " + Data.strings(ix, "columns")));
            }
        }
        if (service != null && service.hasDatabase() && Data.map(model, "actual") != null) {
            c.add(new Label("Rows (first 100)", "StudioTitle"));
            Container rows = new Container(new BorderLayout());
            c.add(rows);
            answerInto(rows, service, "query SELECT * FROM " + quote(name));
        }
        return c;
    }

    /// An identifier in ANSI double quotes. MySQL and MariaDB read those as a string
    /// unless ANSI_QUOTES is on, so the table's rows show there only in that mode.
    static String quote(String name) {
        StringBuilder b = new StringBuilder("\"");
        for (int k = 0; k < name.length(); k++) {
            char ch = name.charAt(k);
            if (ch == '"') {
                b.append('"');
            }
            b.append(ch);
        }
        return b.append('"').toString();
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
        return new Table(new DefaultTableModel(names, data));
    }

    /// The read-only console: a statement, Run and Explain. Writes are refused by the
    /// analyzer before they reach the database.
    static Component console(final DbStudio app, final ModelService service, String sql) {
        final Container c = new Container(new BorderLayout());
        c.add(BorderLayout.NORTH, new Label("SQL console (read only)", "StudioTitle"));
        final TextArea input = new TextArea(sql == null ? "" : sql, 4, 60);
        final Container result = new Container(new BorderLayout());
        Container top = new Container(BoxLayout.y());
        top.add(input);
        Button run = new Button("Run");
        Button explain = new Button("Explain");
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
        body.add(BorderLayout.NORTH, top);
        body.add(BorderLayout.CENTER, result);
        c.add(BorderLayout.CENTER, body);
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
