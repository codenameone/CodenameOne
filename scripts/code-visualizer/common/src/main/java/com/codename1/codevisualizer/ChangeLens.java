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

import com.codename1.components.SplitPane;
import com.codename1.graph.DefaultGraphModel;
import com.codename1.graph.GraphEdge;
import com.codename1.graph.GraphNode;
import com.codename1.graph.arrange.LayeredArrangement;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.graph.NodeGraph;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.LayeredLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/// The logic of one changed method before and after the branch, side by side: two flow
/// charts in which the steps the branch removed are red on the left, the steps it added
/// green on the right, and what both versions share grey. A reviewer reads what the change
/// did to the method's control flow without reading either body.
final class ChangeLens {
    private ChangeLens() {
    }

    /// The before and after charts of a `flowdiff` answer, stacked on the left with the
    /// file's diff on the right: a step of either chart picked scrolls the diff to it.
    static Component beforeAfter(CodeVisualizer app, Map<String, Object> fd) {
        final Container holder = new Container(new BorderLayout());
        holder.add(BorderLayout.CENTER, beforeAfter(app, fd, true, holder));
        return holder;
    }

    /// One rendering of the lens. Folded, both charts show only what changed with one step
    /// of context on either side; every other run of shared steps is one grey "N unchanged
    /// steps" box, so a method that gained one step reads as that one step.
    private static Component beforeAfter(final CodeVisualizer app, final Map<String, Object> fd,
                                         final boolean folded, final Container holder) {
        Map<String, Object> before = Data.map(fd, "before");
        Map<String, Object> after = Data.map(fd, "after");
        String path = Data.s(fd, "path", "");
        List<Map<String, Object>> was = flatten(before);
        List<Map<String, Object>> now = flatten(after);
        Map<Object, String> beforeStyles = new IdentityHashMap<Object, String>();
        Map<Object, String> afterStyles = new IdentityHashMap<Object, String>();
        int[] counts = compare(was, now, beforeStyles, afterStyles);
        Container body = new Container(new BorderLayout());
        // One line above the charts; the long form waits behind More, so the charts
        // keep the room. The header above already states the counts.
        String why = why(fd);
        StringBuilder more = new StringBuilder(summary(before, was, now, counts));
        if (before != null) {
            more.append("\n\n").append(steps("Removed", was, beforeStyles, "removed"));
        }
        more.append("\n\n").append(steps("Added", now, afterStyles, "added"));
        if (why != null && why.length() > 0) {
            more.append("\n\n").append(why);
        }
        body.add(BorderLayout.NORTH, expandable("Green steps are new, red ones are gone. Click a step to see "
                + "its code.", more.toString()));
        Map<String, Object> shownAfter = after;
        Map<String, Object> shownBefore = before;
        int hidden = 0;
        if (folded && before != null && after != null && counts[0] + counts[1] > 0) {
            Map<Object, String> fa = new IdentityHashMap<Object, String>();
            Map<Object, String> fb = new IdentityHashMap<Object, String>();
            int[] h = new int[1];
            shownAfter = fold(after, afterStyles, fa, h);
            shownBefore = fold(before, beforeStyles, fb, h);
            afterStyles = fa;
            beforeStyles = fb;
            hidden = h[0];
        }
        if (hidden > 0 || !folded) {
            final com.codename1.ui.Button all = new com.codename1.ui.Button(folded
                    ? "Show all steps (" + hidden + " unchanged hidden in the two charts)" : "Hide unchanged steps", "VizLink");
            all.setName("ShowAllSteps");
            all.addActionListener(e -> {
                holder.removeAll();
                holder.add(BorderLayout.CENTER, beforeAfter(app, fd, !folded, holder));
                holder.revalidate();
            });
            body.add(BorderLayout.SOUTH, BorderLayout.east(all));
        }
        NodeGraph ag = chart(app, shownAfter, path, afterStyles, Data.maps(fd, "notes"), false);
        Component right = column("After, on this branch", ag, null);
        NodeGraph bg = null;
        Component charts = right;
        if (before != null) {
            bg = chart(app, shownBefore, path, beforeStyles, Data.maps(fd, "oldNotes"), true);
            Component left = column("Before, at the base", bg, null);
            charts = new SplitPane(Theme.split("20%", "50%", "80%"), left, right);
        }
        body.add(BorderLayout.CENTER, CodeBeside.wrap(app, charts, ag, bg, path, Data.i(fd, "line", 1),
                Data.i(fd, "end", 1)));
        return body;
    }

    static String summary(Map<String, Object> before, List<Map<String, Object>> was,
                          List<Map<String, Object>> now, int[] counts) {
        if (before == null) {
            return "A new method: all " + now.size() + " steps are new. Click a step to see its code.";
        }
        int dw = decisions(was);
        int dn = decisions(now);
        StringBuilder sb = new StringBuilder();
        sb.append(counts[1]).append(counts[1] == 1 ? " step added (green), " : " steps added (green), ")
                .append(counts[0]).append(counts[0] == 1 ? " step removed (red)" : " steps removed (red)");
        if (dw != dn) {
            sb.append(", decisions ").append(dw).append(" -> ").append(dn);
        }
        if (counts[0] == 0 && counts[1] == 0) {
            sb.setLength(0);
            sb.append("Same steps before and after: the change is inside expressions or comments");
        }
        return sb.append(". Click a step to see its code beside the charts.").toString();
    }

    private static int decisions(List<Map<String, Object>> steps) {
        int n = 0;
        for (Map<String, Object> s : steps) {
            String k = Data.s(s, "k", "");
            if ("if".equals(k) || "switch".equals(k) || "loop".equals(k)) {
                n++;
            }
        }
        return n;
    }

    /// Why the method changed, in its commits' words: their subjects, and the body of the
    /// newest when it has one. Null when no branch commit touched it.
    static String why(Map<String, Object> fd) {
        List<Map<String, Object>> commits = Data.maps(fd, "commits");
        if (commits.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder("Why: ");
        for (int i = 0; i < commits.size() && i < 3; i++) {
            sb.append(i == 0 ? "" : "; ").append(Data.s(commits.get(i), "subject", ""));
        }
        if (commits.size() > 3) {
            sb.append(" and ").append(commits.size() - 3).append(" more");
        }
        String body = Data.s(commits.get(0), "body", "");
        if (body.length() > 0) {
            sb.append(". ").append(body.length() > 240 ? body.substring(0, 237) + "..." : body);
        }
        return sb.toString();
    }

    private static NodeGraph chart(CodeVisualizer app, Map<String, Object> flow, String path,
                                   Map<Object, String> styles, List<Map<String, Object>> notes, boolean old) {
        DefaultGraphModel model = new DefaultGraphModel();
        Diagrams.FlowBuilder fb = new Diagrams.FlowBuilder(model, path, Collections.<int[]>emptyList())
                .styles(styles).notes(notes);
        if (old) {
            fb.oldSide();
        }
        fb.build(flow);
        LayeredArrangement a = new LayeredArrangement();
        a.setDirection(LayeredArrangement.TOP_TO_BOTTOM);
        a.arrange(model).apply(model);
        fb.placeNotes();
        return Diagrams.graph(app, model, new UmlRenderer(), true);
    }

    /// What one side lost or gained, in the words of its steps: "Removed: return area".
    private static String steps(String verb, List<Map<String, Object>> list, Map<Object, String> styles,
                                String style) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Map<String, Object> st : list) {
            if (!style.equals(styles.get(st))) {
                continue;
            }
            n++;
            if (n <= 3) {
                String t = Data.s(st, "t", "").replaceAll("\\s+", " ").trim();
                if (t.length() > 48) {
                    t = t.substring(0, 45) + "...";
                }
                sb.append(n == 1 ? "" : "; ").append(t);
            }
        }
        if (n == 0) {
            return "Removed".equals(verb) ? "Nothing removed on this side." : "Nothing added on this side.";
        }
        if (n > 3) {
            sb.append("; and ").append(n - 3).append(" more");
        }
        return verb + ": " + sb;
    }

    /// `line` with a More link that shows (and hides again) `details` under it.
    static Component expandable(String line, String details) {
        final com.codename1.components.SpanLabel full = new com.codename1.components.SpanLabel(details,
                "VizMeta");
        full.setHidden(true);
        final com.codename1.ui.Button toggle = new com.codename1.ui.Button("More", "VizLink");
        toggle.setName("More");
        final Container box = com.codename1.ui.layouts.BoxLayout.encloseY(
                BorderLayout.centerEastWest(new Label(line, "VizMeta"), toggle, null), full);
        toggle.addActionListener(e -> {
            boolean show = full.isHidden();
            full.setHidden(!show);
            toggle.setText(show ? "Less" : "More");
            Form f = box.getComponentForm();
            if (f != null) {
                f.revalidate();
            }
        });
        return box;
    }

    private static Component column(String title, NodeGraph g, String why) {
        Container c = new Container(new BorderLayout());
        if (why == null) {
            c.add(BorderLayout.NORTH, new Label(title, "VizLinkCaption"));
        } else {
            c.add(BorderLayout.NORTH, com.codename1.ui.layouts.BoxLayout.encloseY(new Label(title, "VizLinkCaption"),
                    new com.codename1.components.SpanLabel(why, "VizMeta")));
        }
        c.add(BorderLayout.CENTER, ChangeViews.framed(g));
        return c;
    }

    // ------------------------------------------------------------------ members

    /// What the branch did to the classes of one file: each class in the middle, its added
    /// (green), changed (amber) and removed (red) methods around it, and on the right the
    /// classes outside the file that call those methods, which the change can break.
    /// Unchanged methods are one grey box, so the picture stays about the change.
    static void members(final CodeVisualizer app, final Place p, final Screens.Callback cb) {
        app.diff(d -> app.ask("outline " + p.arg, o -> {
            if (Data.error(o) != null) {
                cb.failed(Data.error(o));
                return;
            }
            DefaultGraphModel model = new DefaultGraphModel();
            int added = 0;
            int changed = 0;
            int removed = 0;
            java.util.Set<String> reached = new java.util.LinkedHashSet<String>();
            for (Map<String, Object> t : Data.maps(o, "types")) {
                String tid = "t" + Data.i(t, "id", 0);
                String q = Data.s(t, "q", "");
                GraphNode tn = new GraphNode(tid, Data.s(t, "n", "?"));
                tn.setSize(240, 64);
                tn.setStyleKey("root");
                tn.setDescription(Data.s(t, "k", "class"));
                tn.setUserData(new Place("type", q, Data.s(t, "n", "?")));
                model.addNode(tn);
                int same = 0;
                for (Map<String, Object> m : Data.maps(t, "methods")) {
                    String ch = Data.s(m, "ch");
                    if (ch == null) {
                        same++;
                        continue;
                    }
                    if ("A".equals(ch)) {
                        added++;
                    } else {
                        changed++;
                    }
                    String id = String.valueOf(Data.i(m, "id", -1));
                    String mid = "m" + id;
                    GraphNode mn = new GraphNode(mid, Data.shortName(Data.s(m, "n", "?") + "()", 30));
                    mn.setSize(240, 56);
                    Diagrams.tip(mn, Data.s(m, "n", "?") + "()");
                    mn.setStyleKey("A".equals(ch) ? "added" : "modified");
                    int callers = Data.i(m, "callersCount", 0);
                    mn.setDescription(("A".equals(ch) ? "new" : "changed") + ", " + callers
                            + (callers == 1 ? " caller" : " callers"));
                    mn.setUserData(new Place("change", id, Data.s(t, "n", "") + "." + Data.s(m, "n", "?")));
                    model.addNode(mn);
                    link(model, tid, mid, false);
                    for (String c : ChangeViews.strings(m, "callersTypes")) {
                        if (c.equals(q)) {
                            continue;
                        }
                        String cid = "c" + c;
                        if (model.getNode(cid) == null) {
                            GraphNode cn = new GraphNode(cid, Screens.lastSegments(c, 1));
                            cn.setSize(220, 56);
                            cn.setStyleKey("impacted");
                            cn.setDescription("calls the change");
                            cn.setUserData(new Place("type", c, Screens.lastSegments(c, 1)));
                            model.addNode(cn);
                            reached.add(c);
                        }
                        link(model, mid, cid, true);
                    }
                }
                for (Map<String, Object> r : Data.maps(d, "removed")) {
                    if ("method".equals(Data.s(r, "k")) && q.equals(Data.s(r, "o"))) {
                        removed++;
                        String rid = "r" + removed + Data.s(r, "s", "");
                        GraphNode rn = new GraphNode(rid, Data.shortName(Data.s(r, "s", "?"), 30));
                        rn.setSize(240, 56);
                        Diagrams.tip(rn, Data.s(r, "s", "?"));
                        rn.setStyleKey("removed");
                        rn.setDescription("removed");
                        model.addNode(rn);
                        link(model, tid, rid, false);
                    }
                }
                if (same > 0) {
                    GraphNode sn = new GraphNode("s" + tid, same + " unchanged methods");
                    sn.setSize(240, 48);
                    sn.setStyleKey("plain");
                    sn.setUserData(new Place("file", p.arg, Data.fileName(p.arg)));
                    model.addNode(sn);
                    link(model, tid, "s" + tid, false);
                }
            }
            LayeredArrangement a = new LayeredArrangement();
            a.setDirection(LayeredArrangement.LEFT_TO_RIGHT);
            a.arrange(model).apply(model);
            NodeGraph g = Diagrams.graph(app, model, new UmlRenderer());
            g.setEdgeStyle(NodeGraph.EDGE_STRAIGHT);
            String legend = added + " new (green), " + changed + " changed (amber), " + removed
                    + " removed (red); " + reached.size() + (reached.size() == 1 ? " class" : " classes")
                    + " outside the file call the change (orange). Double-click a method for its logic before"
                    + " and after.";
            Container body = new Container(new BorderLayout());
            body.add(BorderLayout.NORTH, new com.codename1.components.SpanLabel(legend, "VizDetailText"));
            body.add(BorderLayout.CENTER, LayeredLayout.encloseIn(g, ChangeViews.zoomBar(g)));
            cb.ready(Screens.pane("What changed in " + Data.fileName(p.arg), null, null, body));
        }));
    }

    private static void link(DefaultGraphModel model, String from, String to, boolean dashed) {
        String id = from + ">" + to;
        if (model.getEdge(id) != null) {
            return;
        }
        GraphEdge e = new GraphEdge(id, from, to);
        e.setLineStyle(dashed ? GraphEdge.LINE_DASHED : GraphEdge.LINE_SOLID);
        e.setTargetArrow(dashed ? GraphEdge.ARROW_OPEN : GraphEdge.ARROW_NONE);
        model.addEdge(e);
    }

    /// A copy of `flow` in which every run of unchanged steps that is not next to a change
    /// becomes one `fold` step. A step stays when it, or anything nested in it, changed; its
    /// unchanged neighbours stay as context. Styles move to the copies in `out`, and the
    /// number of steps hidden is added to `hidden[0]`.
    static Map<String, Object> fold(Map<String, Object> flow, Map<Object, String> styles,
                                    Map<Object, String> out, int[] hidden) {
        Map<String, Object> copy = new java.util.LinkedHashMap<String, Object>(flow);
        if (!flow.containsKey("b")) {
            if (styles.containsKey(flow)) {
                out.put(copy, styles.get(flow));
            }
            return copy;
        }
        List<Object> branches = new ArrayList<Object>();
        for (Map<String, Object> b : Data.maps(flow, "b")) {
            Map<String, Object> nb = new java.util.LinkedHashMap<String, Object>(b);
            nb.put("s", foldSteps(Data.maps(b, "s"), styles, out, hidden));
            branches.add(nb);
        }
        copy.put("b", branches);
        if (styles.containsKey(flow)) {
            out.put(copy, styles.get(flow));
        }
        return copy;
    }

    private static List<Object> foldSteps(List<Map<String, Object>> steps, Map<Object, String> styles,
                                          Map<Object, String> out, int[] hidden) {
        int n = steps.size();
        boolean[] touched = new boolean[n];
        for (int i = 0; i < n; i++) {
            touched[i] = touched(steps.get(i), styles);
        }
        boolean[] keep = new boolean[n];
        for (int i = 0; i < n; i++) {
            // A step that can leave the flow stays, nested exits included (an if whose
            // branches all return): folded into a plain box it would let the flow run on.
            keep[i] = touched[i] || i > 0 && touched[i - 1] || i + 1 < n && touched[i + 1]
                    || exits(steps.get(i));
        }
        List<Object> result = new ArrayList<Object>();
        int i = 0;
        while (i < n) {
            if (keep[i]) {
                Map<String, Object> s = steps.get(i);
                // An untouched neighbour kept for context folds inside too, so a long loop
                // next to the change shows as the loop and one folded box, not its body.
                result.add(fold(s, styles, out, hidden));
                i++;
                continue;
            }
            int start = i;
            int count = 0;
            while (i < n && !keep[i]) {
                count += 1 + flatten(steps.get(i)).size();
                i++;
            }
            if (i - start == 1 && count == 1) {
                result.add(steps.get(start));
                continue;
            }
            Map<String, Object> f = new java.util.LinkedHashMap<String, Object>();
            f.put("k", "fold");
            f.put("t", "... " + count + " unchanged steps");
            f.put("l", Integer.valueOf(Data.i(steps.get(start), "l", 1)));
            result.add(f);
            hidden[0] += count;
        }
        return result;
    }

    private static boolean exits(Map<String, Object> step) {
        if (isExit(step)) {
            return true;
        }
        for (Map<String, Object> s : flatten(step)) {
            if (isExit(s)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isExit(Map<String, Object> step) {
        String k = Data.s(step, "k", "");
        return "return".equals(k) || "throw".equals(k) || "break".equals(k) || "continue".equals(k);
    }

    private static boolean touched(Map<String, Object> step, Map<Object, String> styles) {
        if (styles.containsKey(step)) {
            return true;
        }
        for (Map<String, Object> s : flatten(step)) {
            if (styles.containsKey(s)) {
                return true;
            }
        }
        return false;
    }

    /// Every step of a flow in reading order.
    static List<Map<String, Object>> flatten(Map<String, Object> flow) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        if (flow != null) {
            walk(Data.maps(flow, "b"), out);
        }
        return out;
    }

    private static void walk(List<Map<String, Object>> branches, List<Map<String, Object>> out) {
        for (Map<String, Object> b : branches) {
            for (Map<String, Object> s : Data.maps(b, "s")) {
                out.add(s);
                walk(Data.maps(s, "b"), out);
            }
        }
    }

    private static String key(Map<String, Object> step) {
        return Data.s(step, "k", "") + "|" + Data.s(step, "t", "").replaceAll("\\s+", " ").trim();
    }

    /// Matches the two step sequences by their longest common subsequence; what is left
    /// over was removed (`was`) or added (`now`). Answers {removed, added}.
    static int[] compare(List<Map<String, Object>> was, List<Map<String, Object>> now,
                         Map<Object, String> beforeStyles, Map<Object, String> afterStyles) {
        int n = was.size();
        int m = now.size();
        String[] a = new String[n];
        String[] b = new String[m];
        for (int i = 0; i < n; i++) {
            a[i] = key(was.get(i));
        }
        for (int j = 0; j < m; j++) {
            b[j] = key(now.get(j));
        }
        int[][] len = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                len[i][j] = a[i].equals(b[j]) ? len[i + 1][j + 1] + 1 : Math.max(len[i + 1][j], len[i][j + 1]);
            }
        }
        boolean[] keptA = new boolean[n];
        boolean[] keptB = new boolean[m];
        int i = 0;
        int j = 0;
        while (i < n && j < m) {
            if (a[i].equals(b[j])) {
                keptA[i++] = true;
                keptB[j++] = true;
            } else if (len[i + 1][j] >= len[i][j + 1]) {
                i++;
            } else {
                j++;
            }
        }
        int removed = 0;
        int added = 0;
        for (int k = 0; k < n; k++) {
            if (!keptA[k]) {
                beforeStyles.put(was.get(k), "removed");
                removed++;
            }
        }
        for (int k = 0; k < m; k++) {
            if (!keptB[k]) {
                afterStyles.put(now.get(k), "added");
                added++;
            }
        }
        return new int[]{removed, added};
    }
}
