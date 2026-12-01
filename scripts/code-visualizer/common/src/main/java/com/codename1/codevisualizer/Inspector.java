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
import com.codename1.ui.FontImage;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The panel beside the change graph that explains what is selected: why it changed (the
/// commits that wrote it and the comments they added), what changed (each method or call,
/// green when new), and the code itself, as diffs in place.
final class Inspector extends Container {
    /// Calls listed with their diff open; the rest open on a click.
    private static final int OPEN_DIFFS = 4;
    private static final int BODY_CHARS = 360;

    private final CodeVisualizer app;
    private final Map<String, Map<String, Object>> fileDiffs = new HashMap<String, Map<String, Object>>();
    /// Bumped by every selection, so an answer for an older one is dropped.
    private int seq;

    Inspector(CodeVisualizer app) {
        super(BoxLayout.y());
        this.app = app;
        setUIID("VizInspector");
        setScrollableY(true);
    }

    private int begin() {
        seq++;
        removeAll();
        setScrollY(0);
        return seq;
    }

    private void done() {
        Theme.applyScale(this);
        revalidate();
    }

    /// A line of guidance in place of a selection.
    void hint(String title, String text) {
        begin();
        add(new SpanLabel(title, "VizPanelTitle"));
        add(new SpanLabel(text, "VizDetailText"));
        done();
    }

    // ------------------------------------------------------------------ pieces

    private static Label section(String text) {
        return new Label(text.toUpperCase(), "VizSection");
    }

    private static Component pill(String text, String ch) {
        return new Label(text, "A".equals(ch) ? "VizPillAdded" : "M".equals(ch) ? "VizPillModified" : "VizPill");
    }

    /// A commit: its subject, id and author, and its body folded to a few lines.
    private Component commit(Map<String, Object> c) {
        Container card = new Container(BoxLayout.y());
        card.setUIID("VizCommit");
        card.add(new SpanLabel(Data.s(c, "s", ""), "VizCommitSubject"));
        String sh = Data.s(c, "short", "");
        String meta = ("working tree".equals(sh) ? "Not committed yet" : sh) + (Data.s(c, "au", "").length() > 0 ? "  -  " + Data.s(c, "au", "") : "")
                + (Data.i(c, "t", 0) > 0 ? "  -  " + ago(Data.i(c, "t", 0)) : "");
        card.add(new Label(meta, "VizMeta"));
        final String body = "working tree".equals(sh) ? "" : Data.s(c, "b", "");
        if (body.length() > 0) {
            final SpanLabel text = new SpanLabel(body.length() > BODY_CHARS ? body.substring(0, BODY_CHARS) + "..." : body,
                    "VizCommitBody");
            card.add(text);
            if (body.length() > BODY_CHARS) {
                final Button more = new Button("Show the whole message", "VizLink");
                more.addActionListener(e -> {
                    text.setText(body);
                    more.remove();
                    done();
                });
                card.add(FlowLayout.encloseIn(more));
            }
        }
        return card;
    }

    static String ago(long seconds) {
        long d = System.currentTimeMillis() / 1000 - seconds;
        if (d < 3600) {
            return Math.max(1, d / 60) + " min ago";
        }
        if (d < 86400) {
            return d / 3600 + " h ago";
        }
        return d / 86400 + (d / 86400 == 1 ? " day ago" : " days ago");
    }

    private static Component quote(String text) {
        return new SpanLabel(text, "VizQuote");
    }

    /// The diff of `path` around lines `from..to`, fetched once per file.
    private void diff(final Container into, final String path, final int from, final int to) {
        final Label wait = new Label("Loading the diff...", "VizMeta");
        into.add(wait);
        Map<String, Object> cached = fileDiffs.get(path);
        if (cached != null) {
            showDiff(into, wait, cached, path, from, to);
            return;
        }
        final int my = seq;
        app.ask("filediff " + path, fd -> {
            if (my != seq) {
                return;
            }
            fileDiffs.put(path, fd);
            showDiff(into, wait, fd, path, from, to);
        });
    }

    private void showDiff(Container into, Label wait, Map<String, Object> fd, String path, int from, int to) {
        wait.remove();
        if (Data.error(fd) != null) {
            into.add(new Label(Data.error(fd), "VizMeta"));
        } else {
            DiffView v = new DiffView(fd, Data.language(path), Math.max(1, from), to);
            v.setShowAll(true);
            v.setUIID("VizSnippet");
            into.add(v);
        }
        done();
    }

    private Button action(String text, Runnable r) {
        Button b = new Button(text, "VizAction");
        b.addActionListener(e -> r.run());
        return b;
    }

    // ------------------------------------------------------------------ a highlight

    /// The name a highlight's kind goes by.
    static String kindName(String kind) {
        return "flow".equals(kind) ? "Control flow" : "wiring".equals(kind) ? "New wiring"
                : "ripple".equals(kind) ? "Reaches callers" : "New logic";
    }

    /// One highlight of the branch: why it was picked, the facts behind that, the comment and
    /// commits that wrote it, its diff on request, and the list of all highlights to jump to.
    void showHighlight(final List<Map<String, Object>> all, final int index) {
        begin();
        final Map<String, Object> h = all.get(index);
        final String id = String.valueOf(Data.i(h, "id", -1));
        final String title = Data.s(h, "on", "") + "." + Data.s(h, "n", "?");
        final String ch = Data.s(h, "ch", "");
        Container pills = new Container(new FlowLayout(Component.LEFT));
        pills.add(pill(kindName(Data.s(h, "kind", "")), ch));
        pills.add(pill("A".equals(ch) ? "New method" : "Changed method", ch));
        add(pills);
        // The strip above the diagram already names the method and says why it was picked.
        Container facts = new Container(new FlowLayout(Component.LEFT));
        if (Data.i(h, "sa", 0) + Data.i(h, "sr", 0) > 0) {
            facts.add(new Label("+" + Data.i(h, "sa", 0) + " / -" + Data.i(h, "sr", 0) + " steps", "VizPill"));
        }
        if (!"A".equals(ch) && Data.i(h, "db", 0) != Data.i(h, "da", 0)) {
            facts.add(new Label("decisions " + Data.i(h, "db", 0) + " -> " + Data.i(h, "da", 0), "VizPill"));
        }
        int ocx = Data.i(h, "ocx", 0);
        facts.add(new Label(ocx > 0 && ocx != Data.i(h, "cx", 0) ? "complexity " + ocx + " -> " + Data.i(h, "cx", 0)
                : "complexity " + Data.i(h, "cx", 0), "VizPill"));
        add(facts);
        String comment = Data.s(h, "comment", "");
        if (comment.length() > 0) {
            add(section("Comment the branch wrote here"));
            add(quote(comment));
        }
        names("Now calls", Data.list(h, "newCalls"));
        names("No longer calls", Data.list(h, "dropped"));
        names("Untouched callers that run the new code", Data.list(h, "ripple"));
        List<Map<String, Object>> cs = Data.maps(h, "commits");
        if (!cs.isEmpty()) {
            add(section(cs.size() == 1 ? "The commit" : "The commits"));
            for (Map<String, Object> c : cs) {
                add(commit(c));
            }
        }
        final String path = Data.s(h, "p", "");
        final Container diffBox = new Container(BoxLayout.y());
        Container acts = new Container(new FlowLayout(Component.LEFT));
        final Button diffButton = new Button("Diff", "VizAction");
        diffButton.addActionListener(e -> {
            if (diffBox.getComponentCount() == 0) {
                diff(diffBox, path, Data.i(h, "l", 1), Data.i(h, "e", 1));
                diffButton.setText("Hide Diff");
            } else {
                diffBox.removeAll();
                diffButton.setText("Diff");
                done();
            }
        });
        acts.add(diffButton);
        acts.add(action("Call Graph", () -> {
            app.select(id, title, "M".equals(ch));
            app.go(new Place("calls", id, title));
        }));
        acts.add(action("A".equals(ch) ? "Flowchart" : "Flow Before and After", () -> {
            app.select(id, title, "M".equals(ch));
            app.go(new Place("A".equals(ch) ? "flow" : "change", id, title));
        }));
        acts.add(Approvals.button(app, h));
        add(acts);
        add(diffBox);
        related(all, index, h, path);
        done();
    }

    /// Other views that bear on this highlight, one click away: the rest of its file, the
    /// other highlights there, the change graph around its class, the methods it now calls
    /// or stopped calling, and the callers that run it.
    private void related(List<Map<String, Object>> all, int index, Map<String, Object> h, String path) {
        Container links = new Container(BoxLayout.y());
        if (path.length() > 0) {
            links.add(link("The whole diff of " + Data.fileName(path), new Place("file", path, Data.fileName(path))));
        }
        String on = Data.s(h, "on", "");
        if (on.length() > 0) {
            links.add(link("Change graph around " + on, new Place("graph", on, "Change graph: " + on)));
        }
        for (int i = 0; i < all.size(); i++) {
            Map<String, Object> o = all.get(i);
            if (i != index && path.equals(Data.s(o, "p", ""))) {
                links.add(link("Highlight " + (i + 1) + ": " + Data.s(o, "on", "") + "." + Data.s(o, "n", "?"),
                        new Place("highlights", String.valueOf(i), "Highlights")));
            }
        }
        searchLinks(links, "Now calls ", Data.list(h, "newCalls"));
        searchLinks(links, "No longer calls ", Data.list(h, "dropped"));
        searchLinks(links, "Called by ", Data.list(h, "ripple"));
        if (links.getComponentCount() > 0) {
            add(section("Related"));
            add(links);
        }
    }

    private void searchLinks(Container links, String prefix, List<Object> names) {
        int n = 0;
        for (Object v : names) {
            if (n++ == 4) {
                break;
            }
            String name = String.valueOf(v);
            String q = name.endsWith("()") ? name.substring(0, name.length() - 2) : name;
            int dot = q.lastIndexOf('.');
            links.add(link(prefix + name, new Place("search", dot >= 0 ? q.substring(dot + 1) : q,
                    CodeVisualizer.defaultTitle("search", q))));
        }
    }

    private Button link(String text, final Place p) {
        Button b = new Button(text, "VizLink");
        b.addActionListener(e -> app.go(p));
        return b;
    }

    private void names(String heading, List<Object> values) {
        if (values.isEmpty()) {
            return;
        }
        add(section(heading));
        StringBuilder sb = new StringBuilder();
        for (Object v : values) {
            sb.append(sb.length() == 0 ? "" : ", ").append(v);
        }
        add(new SpanLabel(sb.toString(), "VizDetailText"));
    }

    // ------------------------------------------------------------------ a changed class

    /// A changed class: why it changed, then each changed method with its commits, the
    /// comments the branch wrote on it, and its diff on request.
    void showClass(final Map<String, Object> n) {
        final int my = begin();
        final String q = Data.s(n, "id", "");
        add(new SpanLabel(Data.s(n, "n", "?"), "VizPanelTitle"));
        Container tags = new Container(new FlowLayout(Component.LEFT));
        tags.add(pill("A".equals(Data.s(n, "ch")) ? "New class" : "Changed class", Data.s(n, "ch")));
        tags.add(new Label(Data.s(n, "mod", ""), "VizMeta"));
        add(tags);
        if (Data.s(n, "doc") != null) {
            add(new SpanLabel(Data.s(n, "doc"), "VizDetailText"));
        }
        add(new Label("Loading what changed...", "VizMeta"));
        done();
        app.ask("why " + q, w -> {
            if (my != seq) {
                return;
            }
            getComponentAt(getComponentCount() - 1).remove();
            if (Data.error(w) != null) {
                add(new SpanLabel(Data.error(w), "VizDetailText"));
                done();
                return;
            }
            final String path = Data.s(w, "p", "");
            List<Map<String, Object>> commits = Data.maps(w, "commits");
            Map<String, Map<String, Object>> bySha = new HashMap<String, Map<String, Object>>();
            add(section(commits.size() == 1 ? "Why: the commit" : "Why: " + commits.size() + " commits"));
            for (Map<String, Object> c : commits) {
                bySha.put(Data.s(c, "sha", ""), c);
                add(commit(c));
            }
            if (commits.isEmpty()) {
                add(new SpanLabel("No commit of the branch wrote these lines.", "VizMeta"));
            }
            List<Map<String, Object>> methods = Data.maps(w, "methods");
            add(section(methods.size() + (methods.size() == 1 ? " method changed" : " methods changed")));
            for (Map<String, Object> m : methods) {
                add(method(m, bySha, path));
            }
            // Comments outside the methods: those quoted on a method card are not repeated.
            java.util.Set<String> shown = new java.util.HashSet<String>();
            for (Map<String, Object> m : methods) {
                for (Map<String, Object> c : Data.maps(m, "comments")) {
                    shown.add(Data.s(c, "text", ""));
                }
            }
            boolean header = false;
            for (Map<String, Object> c : Data.maps(w, "comments")) {
                if (shown.add(Data.s(c, "text", ""))) {
                    if (!header) {
                        add(section("Comments the branch wrote here"));
                        header = true;
                    }
                    add(quote(Data.s(c, "text", "")));
                }
            }
            Container acts = new Container(new FlowLayout(Component.LEFT));
            acts.add(action("Whole File Diff", () -> app.go(new Place("file", path, Data.fileName(path)))));
            add(acts);
            done();
        });
    }

    private Component method(final Map<String, Object> m, Map<String, Map<String, Object>> commits,
                             final String path) {
        final Container card = new Container(BoxLayout.y());
        card.setUIID("VizMethodCard");
        final String ch = Data.s(m, "ch");
        final String id = String.valueOf(Data.i(m, "id", -1));
        final String title = Data.s(m, "on", "") + "." + Data.s(m, "n", "?");
        Container head = new Container(new BorderLayout());
        head.add(BorderLayout.CENTER, new SpanLabel(Data.s(m, "sig", "?"), "A".equals(ch) ? "VizSigAdded" : "VizSigModified"));
        head.add(BorderLayout.EAST, pill("A".equals(ch) ? "new" : "changed", ch));
        card.add(head);
        for (Object sha : Data.list(m.get("commits"))) {
            Map<String, Object> c = commits.get(String.valueOf(sha));
            if (c != null) {
                String sh = Data.s(c, "short", "");
                card.add(new SpanLabel(("working tree".equals(sh) ? "" : sh + "  ") + Data.s(c, "s", ""), "VizMeta"));
            }
        }
        for (Map<String, Object> c : Data.maps(m, "comments")) {
            card.add(quote(Data.s(c, "text", "")));
        }
        final Container diffBox = new Container(BoxLayout.y());
        Container acts = new Container(new FlowLayout(Component.LEFT));
        final Button diffButton = new Button("Diff", "VizAction");
        diffButton.addActionListener(e -> {
            if (diffBox.getComponentCount() == 0) {
                diff(diffBox, path, Data.i(m, "l", 1), Data.i(m, "e", 1));
                diffButton.setText("Hide Diff");
            } else {
                diffBox.removeAll();
                diffButton.setText("Diff");
                done();
            }
        });
        acts.add(diffButton);
        acts.add(action("Call Graph", () -> {
            app.select(id, title, "M".equals(ch));
            app.go(new Place("calls", id, title));
        }));
        acts.add(action("A".equals(ch) ? "Flowchart" : "Flow Before and After", () -> {
            app.select(id, title, "M".equals(ch));
            app.go(new Place("A".equals(ch) ? "flow" : "change", id, title));
        }));
        acts.add(Approvals.button(app, m));
        card.add(acts);
        card.add(diffBox);
        return card;
    }

    // ------------------------------------------------------------------ calls

    /// The calls behind an arrow (or every arrow of a class): grouped by the commit that
    /// wrote them, each with the comment at the call and its diff; calls older than the
    /// branch fold into one line.
    void showCalls(final String title, final String status, final String statusCh, final List<String[]> pairs) {
        final int my = begin();
        add(new SpanLabel(title, "VizPanelTitle"));
        Container tags = new Container(new FlowLayout(Component.LEFT));
        tags.add(pill(status, statusCh));
        add(tags);
        if (pairs.isEmpty()) {
            add(new SpanLabel("Nothing in the graph calls it, or it calls nothing there.", "VizDetailText"));
            done();
            return;
        }
        add(new Label("Loading the calls...", "VizMeta"));
        done();
        final List<Map<String, Object>> calls = new ArrayList<Map<String, Object>>();
        final int[] pending = {pairs.size()};
        for (String[] p : pairs) {
            app.ask("edgecalls " + p[0] + " " + p[1], a -> {
                if (my != seq) {
                    return;
                }
                calls.addAll(Data.maps(a, "calls"));
                if (--pending[0] == 0) {
                    getComponentAt(getComponentCount() - 1).remove();
                    listCalls(calls);
                }
            });
        }
    }

    private static boolean fresh(Map<String, Object> c) {
        return "true".equals(String.valueOf(c.get("new")));
    }

    private void listCalls(List<Map<String, Object>> calls) {
        Map<String, List<Map<String, Object>>> byCommit = new LinkedHashMap<String, List<Map<String, Object>>>();
        Map<String, Map<String, Object>> commitOf = new HashMap<String, Map<String, Object>>();
        List<Map<String, Object>> old = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> c : calls) {
            if (!fresh(c)) {
                old.add(c);
                continue;
            }
            String sha = Data.s(c, "c", "");
            List<Map<String, Object>> l = byCommit.get(sha);
            if (l == null) {
                l = new ArrayList<Map<String, Object>>();
                byCommit.put(sha, l);
                Map<String, Object> info = new HashMap<String, Object>();
                info.put("short", Data.s(c, "cshort", ""));
                info.put("s", Data.s(c, "cs", "Added by this branch"));
                info.put("b", Data.s(c, "cb", ""));
                commitOf.put(sha, info);
            }
            l.add(c);
        }
        int open = 0;
        if (byCommit.isEmpty()) {
            add(new SpanLabel("The branch added none of these calls; what changed is at the ends of the arrow.",
                    "VizDetailText"));
        }
        for (Map.Entry<String, List<Map<String, Object>>> e : byCommit.entrySet()) {
            int n = e.getValue().size();
            add(section(n + (n == 1 ? " call added by" : " calls added by")));
            add(commit(commitOf.get(e.getKey())));
            // One card per calling method: its new calls, their comments, and one diff over them.
            Map<String, List<Map<String, Object>>> byCaller = new LinkedHashMap<String, List<Map<String, Object>>>();
            for (Map<String, Object> c : e.getValue()) {
                String key = Data.i(Data.map(c, "f"), "id", -1) + "";
                List<Map<String, Object>> l = byCaller.get(key);
                if (l == null) {
                    l = new ArrayList<Map<String, Object>>();
                    byCaller.put(key, l);
                }
                l.add(c);
            }
            for (List<Map<String, Object>> group : byCaller.values()) {
                add(caller(group, open++ < OPEN_DIFFS));
            }
        }
        if (!old.isEmpty()) {
            final Container olds = new Container(BoxLayout.y());
            final Button toggle = new Button("+" + old.size() + (old.size() == 1 ? " call" : " calls")
                    + " from before the branch", "VizLink");
            final List<Map<String, Object>> list = old;
            toggle.addActionListener(e -> {
                if (olds.getComponentCount() == 0) {
                    for (Map<String, Object> c : list) {
                        olds.add(new Label(callText(c), "VizSigPlain"));
                    }
                } else {
                    olds.removeAll();
                }
                done();
            });
            add(section("Unchanged"));
            add(FlowLayout.encloseIn(toggle));
            add(olds);
        }
        done();
    }

    private static String callText(Map<String, Object> c) {
        Map<String, Object> f = Data.map(c, "f");
        Map<String, Object> t = Data.map(c, "t");
        return Data.s(f, "on", "") + "." + Data.s(f, "n", "?") + "()  ->  " + Data.s(t, "on", "") + "."
                + Data.s(t, "n", "?") + "()";
    }

    private Component caller(List<Map<String, Object>> group, boolean openDiff) {
        final Container card = new Container(BoxLayout.y());
        card.setUIID("VizMethodCard");
        final Map<String, Object> f = Data.map(group.get(0), "f");
        card.add(new SpanLabel(Data.s(f, "on", "") + "." + Data.s(f, "n", "?") + "()  now calls", "VizMeta"));
        int from = Integer.MAX_VALUE;
        int to = 0;
        java.util.Set<String> notes = new java.util.LinkedHashSet<String>();
        for (Map<String, Object> c : group) {
            Map<String, Object> t = Data.map(c, "t");
            card.add(new SpanLabel(Data.s(t, "on", "") + "." + Data.s(t, "n", "?") + "()", "VizSigAdded"));
            if (Data.s(c, "note") != null && notes.add(Data.s(c, "note"))) {
                card.add(quote(Data.s(c, "note")));
            }
            int l = Data.i(c, "l", 0);
            if (l > 0) {
                from = Math.min(from, l);
                to = Math.max(to, l);
            }
        }
        final String path = Data.s(group.get(0), "p");
        final int line = from;
        final int last = to;
        if (path != null && to > 0) {
            final Container diffBox = new Container(BoxLayout.y());
            final Button toggle = new Button(openDiff ? "Hide Diff" : "Diff", "VizAction");
            toggle.addActionListener(e -> {
                if (diffBox.getComponentCount() == 0) {
                    diff(diffBox, path, line - 2, last + 2);
                    toggle.setText("Hide Diff");
                } else {
                    diffBox.removeAll();
                    toggle.setText("Diff");
                    done();
                }
            });
            Container acts = new Container(new FlowLayout(Component.LEFT));
            acts.add(toggle);
            acts.add(action("Open " + Data.s(f, "n", "?") + "()", () -> {
                String id = String.valueOf(Data.i(f, "id", -1));
                String title = Data.s(f, "on", "") + "." + Data.s(f, "n", "?");
                app.select(id, title, Data.s(f, "ch") != null);
                app.go(new Place("method", id, title, line, last));
            }));
            card.add(acts);
            card.add(diffBox);
            if (openDiff) {
                diff(diffBox, path, line - 2, last + 2);
            }
        }
        return card;
    }

    // ------------------------------------------------------------------ a module

    void showModule(Map<String, Object> n) {
        begin();
        add(new SpanLabel(Data.s(n, "n", "?"), "VizPanelTitle"));
        add(new SpanLabel(Data.i(n, "types", 0) + " classes changed, " + Data.i(n, "lines", 0) + " lines.",
                "VizDetailText"));
        final String mod = Data.s(n, "id", "");
        add(FlowLayout.encloseIn(action("Show Its Classes", () -> app.go(new Place("graph", mod,
                "Change graph: " + mod)))));
        done();
    }
}
