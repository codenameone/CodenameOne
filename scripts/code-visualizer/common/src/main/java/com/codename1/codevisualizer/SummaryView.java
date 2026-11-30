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
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.chart.Chart;
import com.codename1.ui.chart.ChartTheme;
import com.codename1.ui.chart.TreeNode;
import com.codename1.ui.chart.axis.Axis;
import com.codename1.ui.chart.axis.CategoryAxis;
import com.codename1.ui.chart.axis.NumberAxis;
import com.codename1.ui.chart.series.BarSeries;
import com.codename1.ui.chart.series.TreemapSeries;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The first page of a review: what the branch (or the commit focused) amounts to, in a
/// sentence, six numbers and a few large charts, then its commits and files. Every chart
/// and row leads somewhere: a commit narrows the review to it, a method opens its flow, a
/// file its diff.
final class SummaryView {
    private static final float CHART_MM = 62;
    private static final int HIGHLIGHT_ROWS = 8;

    private SummaryView() {
    }

    static void build(final CodeVisualizer app, final Screens.Callback cb) {
        app.ask("prsummary", s -> {
            if (Data.error(s) != null) {
                cb.failed(Data.error(s));
                return;
            }
            app.ask("highlights", h -> cb.ready(page(app, s, Data.error(h) == null ? Data.maps(h, "items")
                    : new java.util.ArrayList<Map<String, Object>>())));
        });
    }

    /// A SpanLabel that measures itself again once it knows its real width. Its first
    /// preferred height is computed before layout has given it a width, against the whole
    /// display, so a paragraph that wraps to two lines in the page got the height of one
    /// and its second line was cut off.
    static SpanLabel wrapping(String text, String uiid) {
        return new SpanLabel(text, uiid) {
            private int measuredAt = -1;

            @Override
            public void layoutContainer() {
                super.layoutContainer();
                if (getWidth() > 0 && getWidth() != measuredAt) {
                    measuredAt = getWidth();
                    setShouldCalcPreferredSize(true);
                    Form f = getComponentForm();
                    if (f != null) {
                        f.revalidateLater();
                    }
                }
            }
        };
    }

    private static Component page(final CodeVisualizer app, Map<String, Object> s,
                                  List<Map<String, Object>> highlights) {
        Container page = new Container(BoxLayout.y());
        page.setUIID("VizSummary");
        page.setScrollableY(true);
        Map<String, Object> totals = Data.map(s, "totals");
        Object f = s.get("focus");
        final Map<String, Object> focus = f instanceof Map ? Data.map(f) : null;

        Container head = new Container(new BorderLayout());
        Container titles = new Container(BoxLayout.y());
        titles.add(wrapping(focus == null ? Data.s(s, "branch", "This branch") + " compared with "
                + Data.s(s, "base", "the base") : Data.s(focus, "s", ""), "VizSummaryTitle"));
        titles.add(wrapping(takeaway(s, focus, highlights), "VizSummaryLead"));
        head.add(BorderLayout.CENTER, titles);
        if (focus != null) {
            Button all = new Button("Show All Commits", "VizAction");
            all.addActionListener(e -> app.focusOn(null));
            head.add(BorderLayout.EAST, FlowLayout.encloseRight(all));
        }
        page.add(head);

        Container tiles = new Container(new GridLayout(1, 6));
        tiles.add(tile(String.valueOf(Data.i(totals, "files", 0)), "files changed", "VizTileValue"));
        tiles.add(tile("+" + Data.i(totals, "added", 0), "lines added", "VizTileAdded"));
        tiles.add(tile("-" + Data.i(totals, "deleted", 0), "lines removed", "VizTileRemoved"));
        tiles.add(tile(String.valueOf(Data.i(totals, "methodsNew", 0)), "new methods", "VizTileValue"));
        tiles.add(tile(String.valueOf(Data.i(totals, "methodsChanged", 0)), "changed methods", "VizTileValue"));
        tiles.add(tile(String.valueOf(Data.i(totals, "commits", 0)), Data.i(totals, "commits", 0) == 1 ? "commit"
                : "commits", "VizTileValue"));
        page.add(tiles);

        Container row1 = new Container(new GridLayout(1, 2));
        row1.add(card("Where the change is", "Area is lines changed. Green files are new, amber edited. "
                + "Click a module to zoom in, a file to see its diff.", treemap(app, s)));
        row1.add(card(focus == null ? "Change per commit" : "This commit among the others",
                "Lines added and removed by each commit, oldest first. Click a bar to review only that commit.",
                commitChart(app, s, focus)));
        page.add(row1);

        Container row2 = new Container(new GridLayout(1, 2));
        row2.add(card("Highlights: where to look first", "The methods whose steps, decisions, calls or callers "
                + "changed most, not the ones with the most lines. Click one to walk through them.",
                highlights(app, highlights)));
        row2.add(card("Commits", focus == null ? "Newest first. Click one to narrow every view to it."
                : "Click another to switch, or show all commits.", commits(app, s, focus)));
        page.add(row2);

        page.add(card("Changed files", "Largest change first. Click a file to see its diff.", files(app, s)));
        return page;
    }

    /// The sentence that says what the change mostly is.
    private static String takeaway(Map<String, Object> s, Map<String, Object> focus,
                                   List<Map<String, Object>> highlights) {
        Map<String, Object> t = Data.map(s, "totals");
        int lines = Data.i(t, "added", 0) + Data.i(t, "deleted", 0);
        StringBuilder sb = new StringBuilder();
        if (focus != null) {
            sb.append("Commit ").append(Data.s(focus, "short", "")).append(". ");
        }
        sb.append(Data.i(t, "typesNew", 0)).append(" new and ").append(Data.i(t, "typesChanged", 0))
                .append(" changed classes, ").append(lines).append(" lines.");
        Map<String, Object> top = null;
        for (Map<String, Object> m : Data.maps(s, "modules")) {
            if (top == null || Data.i(m, "a", 0) + Data.i(m, "d", 0) > Data.i(top, "a", 0) + Data.i(top, "d", 0)) {
                top = m;
            }
        }
        if (top != null && lines > 0) {
            int pct = (Data.i(top, "a", 0) + Data.i(top, "d", 0)) * 100 / lines;
            sb.append(" Most of it is in ").append(Data.s(top, "n", "")).append(" (").append(pct).append("%).");
        }
        if (!highlights.isEmpty()) {
            sb.append(" Study ").append(Data.s(highlights.get(0), "on", "")).append('.')
                    .append(Data.s(highlights.get(0), "n", "")).append("() first: ")
                    .append(lowerFirst(Data.s(highlights.get(0), "why", "")));
        }
        return sb.toString();
    }

    private static String lowerFirst(String s) {
        return s.length() == 0 ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    private static Component tile(String value, String caption, String uiid) {
        Container c = new Container(BoxLayout.y());
        c.setUIID("VizTile");
        c.add(new Label(value, uiid));
        c.add(new Label(caption, "VizMeta"));
        return c;
    }

    private static Component card(String title, String takeaway, Component body) {
        Container c = new Container(new BorderLayout());
        c.setUIID("VizCard");
        Container head = new Container(BoxLayout.y());
        head.add(new Label(title, "VizCardTitle"));
        head.add(new SpanLabel(takeaway, "VizMeta"));
        c.add(BorderLayout.NORTH, head);
        c.add(BorderLayout.CENTER, body);
        return c;
    }

    private static Chart chart() {
        Chart c = new Chart() {
            @Override
            protected Dimension calcPreferredSize() {
                return new Dimension(CN.convertToPixels(80), CN.convertToPixels(CHART_MM));
            }
        };
        c.setUIID("VizCardBody");
        c.setTheme(new ChartTheme(Theme.isDark()));
        c.setLegendPosition(Chart.LEGEND_NONE);
        return c;
    }

    private static Component treemap(final CodeVisualizer app, Map<String, Object> s) {
        TreeNode root = new TreeNode("Change");
        Map<String, TreeNode> modules = new HashMap<String, TreeNode>();
        final Map<TreeNode, String> paths = new HashMap<TreeNode, String>();
        for (Map<String, Object> f : Data.maps(s, "files")) {
            String mod = Data.s(f, "mod", "");
            mod = mod.length() == 0 ? "top level" : mod;
            TreeNode m = modules.get(mod);
            if (m == null) {
                m = new TreeNode(mod);
                root.add(m);
                modules.put(mod, m);
            }
            TreeNode leaf = new TreeNode(Data.fileName(Data.s(f, "p", "")),
                    Math.max(1, Data.i(f, "a", 0) + Data.i(f, "d", 0)));
            leaf.setColor("A".equals(Data.s(f, "ch")) ? Theme.added() : Theme.modified());
            m.add(leaf);
            paths.put(leaf, Data.s(f, "p", ""));
        }
        final TreemapSeries series = new TreemapSeries("Changed lines", root);
        Chart c = chart();
        c.addSeries(series);
        c.addSelectionListener((chart, point) -> {
            TreeNode n = point == null ? null : series.getNode(point);
            String path = n == null ? null : paths.get(n);
            if (path != null) {
                app.go(new Place("file", path, Data.fileName(path)));
            }
        });
        return c;
    }

    private static Component commitChart(final CodeVisualizer app, Map<String, Object> s, Map<String, Object> focus) {
        final List<Map<String, Object>> cs = new ArrayList<Map<String, Object>>(Data.maps(s, "commits"));
        Collections.reverse(cs);
        if (cs.isEmpty()) {
            return new SpanLabel("The branch has no commits yet.", "VizMeta");
        }
        String[] labels = new String[cs.size()];
        double[] added = new double[cs.size()];
        double[] removed = new double[cs.size()];
        double[] xs = new double[cs.size()];
        for (int i = 0; i < cs.size(); i++) {
            Map<String, Object> c = cs.get(i);
            boolean on = focus != null && Data.s(focus, "sha", "").equals(Data.s(c, "sha", ""));
            xs[i] = i;
            labels[i] = (on ? "> " : "") + Data.s(c, "short", "");
            added[i] = Data.i(c, "a", 0);
            removed[i] = Data.i(c, "d", 0);
        }
        Chart c = chart();
        c.setXAxis(new CategoryAxis(Axis.BOTTOM, labels));
        c.setYAxis(new NumberAxis(Axis.LEFT));
        BarSeries a = new BarSeries("Added");
        a.setData(xs, added);
        a.setColor(Theme.added());
        BarSeries d = new BarSeries("Removed");
        d.setData(xs, removed);
        d.setColor(Theme.removed());
        c.addSeries(a);
        c.addSeries(d);
        c.setLegendPosition(Chart.LEGEND_TOP);
        c.addSelectionListener((chart, point) -> {
            if (point != null && point.getIndex() >= 0 && point.getIndex() < cs.size()) {
                app.focusOn(Data.s(cs.get(point.getIndex()), "sha", ""));
            }
        });
        return c;
    }

    /// A bar in proportion to `value / max`, in `color`.
    private static final class Meter extends Component {
        private final double fraction;
        private final int color;

        Meter(double fraction, int color) {
            this.fraction = fraction;
            this.color = color;
            getAllStyles().setBgTransparency(0);
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(CN.convertToPixels(30), CN.convertToPixels(2.2f));
        }

        @Override
        public void paint(Graphics g) {
            int h = Math.max(2, getHeight() / 2);
            int y = getY() + (getHeight() - h) / 2;
            g.setColor(Theme.line());
            g.fillRoundRect(getX(), y, getWidth(), h, h, h);
            g.setColor(color);
            g.fillRoundRect(getX(), y, Math.max(h, (int) (getWidth() * fraction)), h, h, h);
        }
    }

    private static Component meterRow(String title, String meta, double fraction, int color, Runnable onClick) {
        Container row = new Container(new BorderLayout());
        row.setUIID("VizRow");
        Button name = new Button(title, "VizRowTitle");
        name.addActionListener(e -> onClick.run());
        Container text = new Container(BoxLayout.y());
        text.add(name);
        text.add(new Label(meta, "VizMeta"));
        row.add(BorderLayout.CENTER, text);
        row.add(BorderLayout.EAST, new Meter(fraction, color));
        row.setLeadComponent(name);
        return row;
    }

    private static Component highlights(final CodeVisualizer app, List<Map<String, Object>> items) {
        Container list = new Container(BoxLayout.y());
        int max = 1;
        for (Map<String, Object> h : items) {
            max = Math.max(max, Data.i(h, "score", 0));
        }
        for (int i = 0; i < items.size() && i < HIGHLIGHT_ROWS; i++) {
            final Map<String, Object> h = items.get(i);
            final int at = i;
            boolean changed = "M".equals(Data.s(h, "ch"));
            list.add(meterRow((i + 1) + ".  " + Data.s(h, "on", "") + "." + Data.s(h, "n", "?") + "()",
                    Data.shortName(Data.s(h, "why", ""), 120),
                    Data.i(h, "score", 0) / (double) max, changed ? Theme.modified() : Theme.added(),
                    () -> app.go(new Place("highlights", String.valueOf(at), "Highlights"))));
        }
        if (items.isEmpty()) {
            list.add(new SpanLabel("Nothing structural stands out: no changed method gained or lost steps or "
                    + "calls, and no new method branches much.", "VizMeta"));
        }
        return list;
    }

    private static Component commits(final CodeVisualizer app, Map<String, Object> s, Map<String, Object> focus) {
        Container list = new Container(BoxLayout.y());
        int max = 1;
        for (Map<String, Object> c : Data.maps(s, "commits")) {
            max = Math.max(max, Data.i(c, "a", 0) + Data.i(c, "d", 0));
        }
        for (final Map<String, Object> c : Data.maps(s, "commits")) {
            boolean on = focus != null && Data.s(focus, "sha", "").equals(Data.s(c, "sha", ""));
            Component row = meterRow(Data.shortName(Data.s(c, "s", ""), 80), Data.s(c, "short", "") + "  -  "
                    + Inspector.ago(Data.i(c, "t", 0)) + "  -  +" + Data.i(c, "a", 0) + " -" + Data.i(c, "d", 0),
                    (Data.i(c, "a", 0) + Data.i(c, "d", 0)) / (double) max, Theme.accent(),
                    () -> app.focusOn(Data.s(c, "sha", "")));
            if (on) {
                row.setUIID("VizRowOn");
            }
            list.add(row);
        }
        return list;
    }

    private static Component files(final CodeVisualizer app, Map<String, Object> s) {
        Container list = new Container(BoxLayout.y());
        int max = 1;
        for (Map<String, Object> f : Data.maps(s, "files")) {
            max = Math.max(max, Data.i(f, "a", 0) + Data.i(f, "d", 0));
        }
        for (Map<String, Object> f : Data.maps(s, "files")) {
            final String path = Data.s(f, "p", "");
            list.add(meterRow(Data.fileName(path), path + "  -  +" + Data.i(f, "a", 0) + " -" + Data.i(f, "d", 0),
                    (Data.i(f, "a", 0) + Data.i(f, "d", 0)) / (double) max,
                    "A".equals(Data.s(f, "ch")) ? Theme.added() : Theme.modified(),
                    () -> app.go(new Place("file", path, Data.fileName(path)))));
        }
        return list;
    }
}
