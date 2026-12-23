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
import com.codename1.ui.Label;
import com.codename1.ui.Tabs;
import com.codename1.ui.chart.Chart;
import com.codename1.ui.chart.ChartTheme;
import com.codename1.ui.chart.TreeNode;
import com.codename1.ui.chart.series.SankeySeries;
import com.codename1.ui.chart.series.TreemapSeries;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.table.DefaultTableModel;
import com.codename1.ui.table.Table;
import com.codename1.ui.table.TableLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Builds the content pane for a `Place`: a header naming what is shown, and one view
/// under it.
///
/// The review views (`queue`, `map`, `impact`, `file`, `method`, `flow`, `calls`) are the
/// branch's; `overview`, `package`, `type` and `search` explore the whole code base.
final class Screens {
    /// Hands a built view back to the window.
    interface Callback {
        void ready(Component main);

        void failed(String message);
    }

    private Screens() {
    }

    static void build(CodeVisualizer app, Place p, Callback cb) {
        String k = p.kind;
        if ("graph".equals(k)) {
            ChangeViews.graph(app, p, cb);
        } else if ("summary".equals(k)) {
            SummaryView.build(app, cb);
        } else if ("highlights".equals(k)) {
            HighlightsView.build(app, p, cb);
        } else if ("queue".equals(k)) {
            queue(app, cb);
        } else if ("map".equals(k)) {
            changeMap(app, cb);
        } else if ("impact".equals(k)) {
            impact(app, cb);
        } else if ("file".equals(k)) {
            file(app, p, cb);
        } else if ("method".equals(k) || "flow".equals(k) || "calls".equals(k) || "change".equals(k)) {
            method(app, p, cb);
        } else if ("members".equals(k)) {
            ChangeLens.members(app, p, cb);
        } else if ("overview".equals(k)) {
            overview(app, cb);
        } else if ("package".equals(k)) {
            pkg(app, p.arg, cb);
        } else if ("type".equals(k)) {
            type(app, p.arg, cb);
        } else if ("screens".equals(k)) {
            app.screens().build(p, cb);
        } else if ("search".equals(k)) {
            search(app, p.arg, cb);
        } else {
            cb.failed("Unknown view " + k);
        }
    }

    /// The line a pane shows when it has nothing to list; it wraps where the pane is narrow.
    private static Component empty(String text) {
        SpanLabel l = new SpanLabel(text);
        l.setTextUIID("VizEmpty");
        return l;
    }

    /// A pane: a header line (title, detail, optional actions on the right) above `body`.
    static Container pane(String title, String detail, Component actions, Component body) {
        Container header = new Container(new BorderLayout());
        header.setUIID("VizPaneHeader");
        Container text = new Container(BoxLayout.x());
        text.add(new Label(title, "VizPaneTitle"));
        if (detail != null && detail.length() > 0) {
            text.add(new Label(detail, "VizPaneDetail"));
        }
        header.add(BorderLayout.CENTER, text);
        if (actions != null) {
            header.add(BorderLayout.EAST, actions);
        }
        Container c = new Container(new BorderLayout());
        c.setUIID("VizContent");
        c.add(BorderLayout.NORTH, header);
        c.add(BorderLayout.CENTER, body);
        return c;
    }

    // ------------------------------------------------------------------ changed files

    /// One changed file and what makes it worth a look.
    static final class FileChange {
        String path;
        String module;
        String change;
        int added;
        int deleted;
        int methods;
        int maxComplexity;
        int score;
        boolean test;
    }

    /// The changed files, the most review-worthy first: lines changed, plus weight for each
    /// changed method and for the most complex one; tests last.
    static List<FileChange> rank(Map<String, Object> diff) {
        Map<String, FileChange> byPath = new LinkedHashMap<String, FileChange>();
        for (Map<String, Object> f : Data.maps(diff, "files")) {
            FileChange c = new FileChange();
            c.path = Data.s(f, "p", "");
            c.module = Data.s(f, "mod", "");
            c.change = Data.s(f, "ch", "M");
            c.added = Data.i(f, "add", 0);
            c.deleted = Data.i(f, "del", 0);
            c.test = c.path.contains("/test/") || c.path.contains("/tests/");
            byPath.put(c.path, c);
        }
        for (Map<String, Object> m : Data.maps(diff, "methods")) {
            FileChange c = byPath.get(Data.s(m, "p", ""));
            if (c != null) {
                c.methods++;
                c.maxComplexity = Math.max(c.maxComplexity, Data.i(m, "cx", 1));
            }
        }
        List<FileChange> out = new ArrayList<FileChange>(byPath.values());
        for (FileChange c : out) {
            c.score = Math.min(c.added + c.deleted, 400) + 15 * c.methods + 8 * c.maxComplexity - (c.test ? 1000 : 0);
        }
        Collections.sort(out, new Comparator<FileChange>() {
            @Override
            public int compare(FileChange a, FileChange b) {
                return b.score - a.score;
            }
        });
        return out;
    }

    private static String changeName(String ch) {
        return "A".equals(ch) ? "Added" : "D".equals(ch) ? "Deleted" : "R".equals(ch) ? "Renamed" : "Modified";
    }

    private static final int[] COLUMN_WIDTHS = {40, 12, 10, 7, 7, 10, 14};

    private static void queue(final CodeVisualizer app, final Callback cb) {
        app.diff(diff -> {
            if (Data.error(diff) != null) {
                cb.failed(Data.error(diff));
                return;
            }
            List<FileChange> files = rank(diff);
            Object[][] rows = new Object[files.size()][];
            for (int i = 0; i < rows.length; i++) {
                FileChange f = files.get(i);
                rows[i] = new Object[]{f.path, f.module, changeName(f.change), Integer.valueOf(f.added),
                    Integer.valueOf(f.deleted), Integer.valueOf(f.methods), Integer.valueOf(f.maxComplexity)};
            }
            final DefaultTableModel model = new DefaultTableModel(new String[]{"File", "Module", "Change", "+",
                "-", "Methods", "Complexity"}, rows, false);
            Table table = new Table(model) {
                @Override
                protected Component createCell(Object value, final int row, int column, boolean editable) {
                    if (row < 0) {
                        return super.createCell(value, row, column, editable);
                    }
                    Button b = new Button(String.valueOf(value), "TableCell");
                    b.addActionListener(e -> {
                        String path = String.valueOf(getModel().getValueAt(row, 0));
                        app.go(new Place("file", path, Data.fileName(path)));
                    });
                    return b;
                }

                @Override
                protected TableLayout.Constraint createCellConstraint(Object value, int row, int column) {
                    TableLayout.Constraint c = super.createCellConstraint(value, row, column);
                    c.setWidthPercentage(COLUMN_WIDTHS[column]);
                    return c;
                }
            };
            table.setDrawBorder(false);
            table.setSortSupported(true);
            table.setScrollableY(true);
            cb.ready(pane("Changed files", files.size() + " files, in review order. Click one to see its diff.",
                    null, table));
        });
    }

    // ------------------------------------------------------------------ charts

    private static Chart chart() {
        Chart c = new Chart();
        c.setUIID("VizContent");
        c.setTheme(new ChartTheme(Theme.isDark()));
        c.setLegendPosition(Chart.LEGEND_NONE);
        return c;
    }

    private static void changeMap(final CodeVisualizer app, final Callback cb) {
        app.diff(diff -> {
            if (Data.error(diff) != null) {
                cb.failed(Data.error(diff));
                return;
            }
            TreeNode root = new TreeNode("Changes");
            Map<String, TreeNode> modules = new HashMap<String, TreeNode>();
            final Map<TreeNode, String> paths = new HashMap<TreeNode, String>();
            for (FileChange f : rank(diff)) {
                String mod = f.module.length() == 0 ? "(root)" : f.module;
                TreeNode m = modules.get(mod);
                if (m == null) {
                    m = new TreeNode(mod);
                    root.add(m);
                    modules.put(mod, m);
                }
                TreeNode leaf = new TreeNode(Data.fileName(f.path), Math.max(1, f.added + f.deleted));
                leaf.setColor("A".equals(f.change) ? Theme.added() : f.test ? Theme.muted() : Theme.modified());
                m.add(leaf);
                paths.put(leaf, f.path);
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
            cb.ready(pane("Change map", "Area is lines changed; green files are new. Click a module to zoom in.",
                    null, c));
        });
    }

    private static void impact(final CodeVisualizer app, final Callback cb) {
        app.ask("impactflow", flow -> {
            if (Data.error(flow) != null) {
                cb.failed(Data.error(flow));
                return;
            }
            List<Object> links = Data.list(flow, "links");
            if (links.isEmpty()) {
                cb.ready(pane("Impact", null, null, empty("Nothing outside the change calls into it.")));
                return;
            }
            SankeySeries s = new SankeySeries("Calls into the change");
            for (int i = 0; i < links.size() && i < 40; i++) {
                List<Object> l = Data.list(links.get(i));
                s.addLink(moduleName(l.get(0)), moduleName(l.get(1)) + " (changed)", Data.num(l.get(2), 1));
            }
            Chart c = chart();
            c.addSeries(s);
            cb.ready(pane("Impact", "Unchanged modules (left) calling changed code (right); width is calls.",
                    null, c));
        });
    }

    private static String moduleName(Object module) {
        String s = String.valueOf(module);
        return s.length() == 0 ? "(root)" : s;
    }

    // ------------------------------------------------------------------ file

    private static void file(final CodeVisualizer app, final Place p, final Callback cb) {
        final String path = p.arg;
        app.ask(Place.fileDiff(path, p.since), fd -> {
            if (Data.error(fd) != null) {
                cb.failed(Data.error(fd));
                return;
            }
            app.ask("outline " + path, outline -> {
                final DiffView view = new DiffView(fd, Data.language(path), 0, 0);
                if (p.removed) {
                    view.focusOld(p.line);
                } else if (p.line > 0) {
                    view.focus(p.line, Math.max(p.line, p.endLine));
                }
                boolean added = "A".equals(Data.s(fd, "ch"));
                boolean hasOutline = Data.error(outline) == null && !Data.maps(outline, "types").isEmpty();
                Component diffBody = view;
                Button toggle = new Button(added ? "Fold Header" : "Show Whole File");
                final boolean[] all = new boolean[1];
                toggle.addActionListener(e -> {
                    all[0] = !all[0];
                    view.setShowAll(all[0]);
                });
                CN.callSerially(view::scrollToFocus);
                String detail = (added ? "New file, " + view.getAdded() + " lines" : "+" + view.getAdded() + "  -"
                        + view.getRemoved()) + (Data.s(outline, "mod", "").length() > 0 ? ", module "
                        + Data.s(outline, "mod", "") : "");
                Map<String, Object> entry = app.diffFile(path);
                Component tools = toggle;
                if (entry != null) {
                    tools = FlowLayout.encloseRightMiddle(toggle, Approvals.button(app, entry, true));
                }
                if (!hasOutline) {
                    cb.ready(pane(path, detail, tools, diffBody));
                    return;
                }
                Tabs tabs = new Tabs();
                tabs.setSwipeActivated(false);
                Component outlineBody = ChangeViews.outline(app, outline);
                if (added && p.line <= 0) {
                    tabs.addTab("Outline", outlineBody);
                    tabs.addTab("Source", diffBody);
                } else {
                    tabs.addTab("Diff", diffBody);
                    tabs.addTab("Outline", outlineBody);
                }
                cb.ready(pane(path, detail, entry == null ? null : tools, tabs));
            });
        });
    }

    // ------------------------------------------------------------------ method

    private static void method(final CodeVisualizer app, final Place p, final Callback cb) {
        app.ask("method " + p.arg, answer -> {
            final Map<String, Object> m = Data.map(answer, "method");
            if (Data.error(answer) != null || m == null) {
                cb.failed(Data.error(answer) == null ? "No method " + p.arg : Data.error(answer));
                return;
            }
            final String path = Data.s(m, "p", "");
            app.retitle(p, Data.s(m, "on", "") + "." + Data.s(m, "n", "?"));
            // A changed method opens on its logic before and after; the other tabs follow.
            final boolean changed = Data.s(m, "ch") != null;
            final List<String> kinds = new ArrayList<String>();
            if (changed) {
                kinds.add("change");
            }
            kinds.add("method");
            kinds.add("flow");
            kinds.add("calls");
            int at = kinds.indexOf(p.kind);
            final int shownIndex = at < 0 ? 0 : at;
            final String kind = kinds.get(shownIndex);
            final Tabs tabs = new Tabs();
            tabs.setSwipeActivated(false);
            final Container holder = new Container(new BorderLayout());
            for (String k : kinds) {
                String name = "change".equals(k) ? "Before and After" : "method".equals(k) ? "Diff"
                        : "flow".equals(k) ? "Flow Chart" : "Callers and Callees";
                tabs.addTab(name, k.equals(kind) ? holder : new Container());
            }
            tabs.setSelectedIndex(shownIndex, false);
            tabs.addSelectionListener((oldIndex, newIndex) -> {
                if (newIndex != shownIndex) {
                    app.replace(new Place(kinds.get(newIndex), p.arg, p.title));
                }
            });
            final Container[] holders = {holder, holder, holder};
            final int tab = "flow".equals(kind) ? 1 : "calls".equals(kind) ? 2 : "change".equals(kind) ? 3 : 0;
            final Container shown = pane(Data.s(m, "on", "") + "." + Data.s(m, "sig", ""), summary(answer, m),
                    changed && Data.s(m, "k") != null ? Approvals.button(app, m, true) : null, tabs);
            if (tab == 3) {
                app.ask("flowdiff " + p.arg, fd -> {
                    if (Data.error(fd) != null) {
                        tabFailed(holder, Data.error(fd), shown, cb);
                        return;
                    }
                    holder.add(BorderLayout.CENTER, ChangeLens.beforeAfter(app, fd));
                    cb.ready(shown);
                });
                return;
            }
            if (tab == 2) {
                holders[2].add(BorderLayout.CENTER, ChangeViews.framed(Diagrams.calls(app, answer)));
                cb.ready(shown);
            } else if (tab == 1) {
                app.ask("flow " + Data.i(m, "l", 1) + " " + path, f -> {
                    if (Data.error(f) != null) {
                        tabFailed(holders[1], Data.error(f), shown, cb);
                        return;
                    }
                    holders[1].add(BorderLayout.CENTER, CodeBeside.flow(app, f, path, app.changedRanges(path), Data.i(m, "l", 1), Data.i(m, "e", 1)));
                    cb.ready(shown);
                });
            } else {
                app.ask("filediff " + path, fd -> {
                    if (Data.error(fd) != null) {
                        tabFailed(holders[0], Data.error(fd), shown, cb);
                        return;
                    }
                    DiffView view = new DiffView(fd, Data.language(path), Data.i(m, "l", 1), Data.i(m, "e", 1));
                    view.setShowAll(true);
                    holders[0].add(BorderLayout.CENTER, view);
                    cb.ready(shown);
                });
            }
        });
    }

    /// A tab of the method screen that cannot be drawn, such as the flow chart of a method with
    /// no body, says so inside the tab; the screen and its other tabs stay.
    private static void tabFailed(Container holder, String error, Container shown, Callback cb) {
        holder.add(BorderLayout.CENTER, new SpanLabel(error, "VizEmpty"));
        cb.ready(shown);
    }

    /// One line a reviewer reads before anything else.
    static String summary(Map<String, Object> answer, Map<String, Object> m) {
        String ch = Data.s(m, "ch");
        int callers = Data.maps(answer, "callers").size();
        int callees = Data.maps(answer, "callees").size();
        return ("A".equals(ch) ? "New" : "M".equals(ch) ? "Changed" : "Unchanged") + ", "
                + Data.fileName(Data.s(m, "p", "")) + " lines " + Data.i(m, "l", 0) + "-" + Data.i(m, "e", 0)
                + ", complexity " + Data.i(m, "cx", 1) + ", " + callers + (callers == 1 ? " caller, " : " callers, ")
                + callees + (callees == 1 ? " callee" : " callees");
    }

    // ------------------------------------------------------------------ code base

    private static void overview(final CodeVisualizer app, final Callback cb) {
        app.ask("packages", a -> {
            if (Data.error(a) != null) {
                cb.failed(Data.error(a));
                return;
            }
            TreeNode root = new TreeNode("Code base");
            Map<String, TreeNode> modules = new HashMap<String, TreeNode>();
            final Map<TreeNode, String> pkgs = new HashMap<TreeNode, String>();
            for (Map<String, Object> p : Data.maps(a, "packages")) {
                String mod = Data.s(p, "mod", "");
                mod = mod.length() == 0 ? "(root)" : mod;
                TreeNode m = modules.get(mod);
                if (m == null) {
                    m = new TreeNode(mod);
                    root.add(m);
                    modules.put(mod, m);
                }
                String name = Data.s(p, "n", "");
                TreeNode leaf = new TreeNode(lastSegments(name, 2), Math.max(1, Data.i(p, "lines", 1)));
                if (Data.i(p, "added", 0) + Data.i(p, "modified", 0) > 0) {
                    leaf.setColor(Theme.modified());
                }
                m.add(leaf);
                pkgs.put(leaf, name);
            }
            final TreemapSeries series = new TreemapSeries("Lines of code", root);
            Chart c = chart();
            c.addSeries(series);
            c.addSelectionListener((chart, point) -> {
                TreeNode n = point == null ? null : series.getNode(point);
                String name = n == null ? null : pkgs.get(n);
                if (name != null) {
                    app.go(new Place("package", name, lastSegments(name, 2)));
                }
            });
            cb.ready(pane("Code base", "Area is lines of code; amber packages changed on this branch.", null, c));
        });
    }

    static String lastSegments(String dotted, int n) {
        int idx = dotted.length();
        for (int i = 0; i < n; i++) {
            int dot = dotted.lastIndexOf('.', idx - 1);
            if (dot < 0) {
                return dotted;
            }
            idx = dot;
        }
        return dotted.substring(idx + 1);
    }

    /// A plain list of rows in the native list look; each opens its place.
    private static Container list(final CodeVisualizer app, List<String[]> rows, List<Place> places) {
        Container c = new Container(BoxLayout.y());
        c.setScrollableY(true);
        for (int i = 0; i < rows.size(); i++) {
            final Place target = places.get(i);
            Button b = new Button(rows.get(i)[0] + (rows.get(i)[1] == null ? "" : "    " + rows.get(i)[1]),
                    "ListRenderer");
            b.addActionListener(e -> app.go(target));
            c.add(b);
        }
        return c;
    }

    private static void pkg(final CodeVisualizer app, final String name, final Callback cb) {
        app.ask("package " + name, a -> {
            if (Data.error(a) != null) {
                cb.failed(Data.error(a));
                return;
            }
            List<Map<String, Object>> types = new ArrayList<Map<String, Object>>(Data.maps(a, "types"));
            Collections.sort(types, new Comparator<Map<String, Object>>() {
                @Override
                public int compare(Map<String, Object> x, Map<String, Object> y) {
                    return Data.i(y, "lines", 0) - Data.i(x, "lines", 0);
                }
            });
            List<String[]> rows = new ArrayList<String[]>();
            List<Place> places = new ArrayList<Place>();
            for (Map<String, Object> t : types) {
                rows.add(new String[]{Data.s(t, "n", "?"), Data.s(t, "k", "class") + ", " + Data.i(t, "lines", 0)
                    + " lines"});
                places.add(new Place("type", Data.s(t, "q", ""), Data.s(t, "n", "?")));
            }
            cb.ready(pane(name, types.size() + " classes, largest first", null, list(app, rows, places)));
        });
    }

    private static void type(final CodeVisualizer app, final String q, final Callback cb) {
        app.ask("type " + q, t -> {
            if (Data.error(t) != null) {
                cb.failed(Data.error(t));
                return;
            }
            final String path = Data.s(t, "p", "");
            Button open = new Button("Open Source");
            open.addActionListener(e -> app.go(new Place("file", path, Data.fileName(path), Data.i(t, "l", 1),
                    Data.i(t, "e", 1))));
            cb.ready(pane(Data.s(t, "q", q), "Supertypes above, subtypes below. Double-click a box to open it.",
                    open, ChangeViews.framed(Diagrams.type(app, t))));
        });
    }

    private static void search(final CodeVisualizer app, final String text, final Callback cb) {
        app.ask("search " + text, a -> {
            if (Data.error(a) != null) {
                cb.failed(Data.error(a));
                return;
            }
            List<String[]> rows = new ArrayList<String[]>();
            List<Place> places = new ArrayList<Place>();
            for (Map<String, Object> t : Data.maps(a, "types")) {
                rows.add(new String[]{Data.s(t, "n", "?"), Data.s(t, "q", "")});
                places.add(new Place("type", Data.s(t, "q", ""), Data.s(t, "n", "?")));
            }
            for (Map<String, Object> m : Data.maps(a, "methods")) {
                String title = Data.s(m, "on", "") + "." + Data.s(m, "n", "?");
                rows.add(new String[]{title + "()", Data.shortName(Data.s(m, "sig", ""), 60)});
                places.add(new Place("method", String.valueOf(Data.i(m, "id", -1)), title));
            }
            Component body = rows.isEmpty() ? new SpanLabel("Nothing matches.") : list(app, rows, places);
            cb.ready(pane("Find: " + text, rows.size() + " matches", null, body));
        });
    }
}
