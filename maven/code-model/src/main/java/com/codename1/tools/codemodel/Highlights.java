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
package com.codename1.tools.codemodel;

import com.codename1.tools.javac.SourceOutliner;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The `highlights` request: the few changes of a branch a reviewer should study, ranked
/// by how much they change what the code does rather than by how many lines they add.
///
/// A changed method scores for the steps its flow chart gained or lost and for decisions
/// added or removed (`flow`), for calls it started or stopped making (`wiring`), and for
/// callers outside its file the branch left alone, which now run different code
/// (`ripple`). A new method scores only for its own decisions and for the existing code it
/// calls into (`logic`), so a branch of mostly new boilerplate does not crowd out the one
/// existing method it rewrote. Each item names the view that shows it best.
final class Highlights {
    private static final int MAX_ITEMS = 15;
    private static final int MIN_SCORE = 3;
    private static final int NAMES = 4;
    private static final int LOGIC_CAP = 12;
    private static final int REACH_CAP = 8;

    private final CodeModel model;
    private final Commits commits;
    private final Map<String, String> current = new HashMap<String, String>();
    private Map<String, Boolean> projectNames;

    Highlights(CodeModel model) {
        this.model = model;
        this.commits = model.commits;
    }

    /// One ranked finding.
    static final class Item {
        final CodeModel.Method method;
        String kind;
        String view;
        int score;
        int stepsAdded;
        int stepsRemoved;
        int decisionsBefore;
        int decisionsAfter;
        final List<String> newCalls = new ArrayList<String>();
        final List<String> dropped = new ArrayList<String>();
        final List<String> ripple = new ArrayList<String>();
        String why;

        Item(CodeModel.Method method) {
            this.method = method;
        }
    }

    String answer() {
        List<Item> items = rank();
        StringBuilder sb = new StringBuilder(4096);
        Json.Writer w = new Json.Writer(sb);
        w.beginObject();
        w.name("items").beginArray();
        for (Item it : items) {
            write(w, it);
        }
        w.endArray();
        w.endObject();
        return sb.toString();
    }

    List<Item> rank() {
        String focus = commits == null ? null : commits.focus();
        Map<String, List<CodeModel.Method>> byFile = new LinkedHashMap<String, List<CodeModel.Method>>();
        for (CodeModel.Method m : model.methods) {
            // Tests are read to check the change, not studied to understand it.
            if (m.change == null || !"java".equals(m.owner.file.language) || m.owner.file.test) {
                continue;
            }
            if (focus != null && !commits.in(m.owner.file.path, m.line, m.endLine).contains(focus)) {
                continue;
            }
            List<CodeModel.Method> l = byFile.get(m.owner.file.path);
            if (l == null) {
                l = new ArrayList<CodeModel.Method>();
                byFile.put(m.owner.file.path, l);
            }
            l.add(m);
        }
        List<Item> out = new ArrayList<Item>();
        for (Map.Entry<String, List<CodeModel.Method>> e : byFile.entrySet()) {
            score(e.getKey(), e.getValue(), out);
        }
        Collections.sort(out, (a, b) -> b.score != a.score ? b.score - a.score : a.method.id - b.method.id);
        return out.size() > MAX_ITEMS ? new ArrayList<Item>(out.subList(0, MAX_ITEMS)) : out;
    }

    private void score(String path, List<CodeModel.Method> methods, List<Item> out) {
        int[] now = new int[methods.size()];
        List<Integer> oldLines = new ArrayList<Integer>();
        for (int i = 0; i < now.length; i++) {
            now[i] = methods.get(i).line;
            if (methods.get(i).oldLine > 0) {
                oldLines.add(methods.get(i).oldLine);
            }
        }
        FlowNode[] after = flows(path, text(path), now);
        FlowNode[] before = null;
        String old = model.baseText.get(path);
        if (old != null && !oldLines.isEmpty()) {
            int[] ol = new int[oldLines.size()];
            for (int i = 0; i < ol.length; i++) {
                ol[i] = oldLines.get(i);
            }
            before = flows(path, old, ol);
        }
        int b = 0;
        for (int i = 0; i < methods.size(); i++) {
            CodeModel.Method m = methods.get(i);
            Item it = new Item(m);
            FlowNode was = null;
            if (m.oldLine > 0) {
                was = before == null ? null : before[b];
                b++;
            }
            FlowNode is = after == null ? null : after[i];
            if (m.bodyMovedTo != null) {
                delegate(it);
            } else if ("A".equals(m.change)) {
                newMethod(it, is);
            } else {
                changedMethod(it, was, is);
            }
            if (it.score >= MIN_SCORE) {
                out.add(it);
            }
        }
    }

    private void newMethod(Item it, FlowNode is) {
        CodeModel.Method m = it.method;
        it.decisionsAfter = is == null ? Math.max(0, m.complexity - 1) : decisions(is);
        for (CodeModel.Method c : m.calls) {
            if (c.change == null && c.owner.file != m.owner.file && own(c) && !it.newCalls.contains(label(c))) {
                it.newCalls.add(label(c));
            }
        }
        // Capped: a long new parser is worth a look, but a rewritten existing method changes
        // what callers already rely on, and should not be pushed off the list by it.
        int logic = it.decisionsAfter >= 3 ? Math.min(it.decisionsAfter, LOGIC_CAP) : 0;
        int reach = it.newCalls.size() >= 3 ? Math.min(it.newCalls.size(), REACH_CAP) / 2 : 0;
        it.score = logic + reach;
        it.kind = "logic";
        it.view = "flow";
        StringBuilder sb = new StringBuilder("New logic with ")
                .append(count(it.decisionsAfter, " decision", " decisions"));
        if (!it.newCalls.isEmpty()) {
            sb.append(", calling existing code: ").append(names(it.newCalls));
        }
        it.why = sb.append('.').toString();
    }

    /// A method that handed its body to another and now calls it: the logic it had is
    /// compared where it went, so here only the hand-off is news.
    private void delegate(Item it) {
        CodeModel.Method m = it.method;
        CodeModel.Method to = m.bodyMovedTo;
        it.newCalls.add(label(to));
        it.score = 0;
        it.kind = "wiring";
        it.view = "calls";
        it.why = "Now delegates to " + to.signature() + ", which carries its former body.";
    }

    private void changedMethod(Item it, FlowNode was, FlowNode is) {
        CodeModel.Method m = it.method;
        if (was != null && is != null) {
            int[] c = compare(flatten(was), flatten(is));
            it.stepsRemoved = c[0];
            it.stepsAdded = c[1];
            it.decisionsBefore = decisions(was);
            it.decisionsAfter = decisions(is);
        }
        for (CodeModel.Method c : m.calls) {
            if (m.isNewCall(c) && own(c) && !it.newCalls.contains(label(c))) {
                it.newCalls.add(label(c));
            }
        }
        // Only the project's own methods: a JDK call dropped is rarely what a reviewer studies.
        for (String d : m.droppedCalls()) {
            if (!"<init>".equals(d) && projectNames().containsKey(d)) {
                it.dropped.add(d + "()");
            }
        }
        for (CodeModel.Method c : m.callers) {
            if (c.change == null && c.owner.file != m.owner.file && !c.owner.file.test
                    && !it.ripple.contains(label(c))) {
                it.ripple.add(label(c));
            }
        }
        int flow = it.stepsAdded + it.stepsRemoved + 3 * Math.abs(it.decisionsAfter - it.decisionsBefore);
        // A dropped call is matched by name alone, so it weighs half what a resolved new one does.
        int wiring = 2 * it.newCalls.size() + it.dropped.size();
        int ripple = Math.min(it.ripple.size(), 8);
        // A caller elsewhere matters only once the method really does something different.
        it.score = flow + wiring + (flow + wiring > 0 ? ripple : 0);
        if (flow >= wiring && flow >= ripple) {
            it.kind = "flow";
            it.view = "change";
        } else if (wiring >= ripple) {
            it.kind = "wiring";
            it.view = "calls";
        } else {
            it.kind = "ripple";
            it.view = "calls";
        }
        List<String> parts = new ArrayList<String>();
        if (flow > 0) {
            StringBuilder sb = new StringBuilder("control flow reworked: ")
                    .append(count(it.stepsAdded, " step added, ", " steps added, ")).append(it.stepsRemoved)
                    .append(" removed");
            if (it.decisionsAfter != it.decisionsBefore) {
                sb.append(", decisions ").append(it.decisionsBefore).append(" -> ").append(it.decisionsAfter);
            }
            parts.add(sb.toString());
        }
        if (!it.newCalls.isEmpty()) {
            parts.add("now calls " + names(it.newCalls));
        }
        if (!it.dropped.isEmpty()) {
            parts.add("no longer calls " + names(it.dropped));
        }
        if (!it.ripple.isEmpty() && flow + wiring > 0) {
            parts.add(count(it.ripple.size(), " untouched caller elsewhere runs", " untouched callers elsewhere run")
                    + " the new code: " + names(it.ripple));
        }
        String oldSig = m.oldKey == null ? null : m.oldKey.substring(m.oldKey.indexOf('#') + 1);
        if (oldSig != null && !oldSig.equals(m.signature())) {
            parts.add(0, "carries the former body of " + oldSig);
        }
        if (parts.isEmpty()) {
            it.why = "Edited inside expressions; the steps and calls are the same.";
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            sb.append(sb.length() == 0 ? Character.toUpperCase(p.charAt(0)) + p.substring(1) : "; " + p);
        }
        it.why = sb.append('.').toString();
    }

    private void write(Json.Writer w, Item it) {
        CodeModel.Method m = it.method;
        String path = m.owner.file.path;
        w.beginObject().name("id").value(m.id).name("n").value(m.name).name("on").value(m.owner.name)
                .name("sig").value(m.signature()).name("q").value(ChangeQueries.top(m.owner).qualifiedName)
                .name("p").value(path).name("ch").value(m.change).name("l").value(m.line).name("e").value(m.endLine)
                .name("kind").value(it.kind).name("view").value(it.view).name("score").value(it.score)
                .name("k").value(Approvals.key(m))
                .name("h").value(model.approvals == null ? "" : model.approvals.fingerprint(m))
                .name("why").value(it.why).name("sa").value(it.stepsAdded).name("sr").value(it.stepsRemoved)
                .name("db").value(it.decisionsBefore).name("da").value(it.decisionsAfter)
                .name("cx").value(m.complexity).name("ocx").value(m.oldComplexity);
        list(w, "newCalls", it.newCalls);
        list(w, "dropped", it.dropped);
        list(w, "ripple", it.ripple);
        w.name("commits").beginArray();
        if (commits != null) {
            String focus = commits.focus();
            for (String sha : commits.in(path, m.line, m.endLine)) {
                Commits.Info c = commits.get(sha);
                if (c != null && (focus == null || focus.equals(sha))) {
                    ReviewQueries.ref(w, c);
                }
            }
        }
        w.endArray();
        if (commits != null) {
            List<Object[]> cs = commits.addedComments(path, commits.docStart(path, m.line), m.endLine);
            if (!cs.isEmpty()) {
                w.name("comment").value((String) cs.get(0)[1]);
            }
        }
        w.endObject();
    }

    private static void list(Json.Writer w, String name, List<String> values) {
        w.name(name).beginArray();
        for (String v : values) {
            w.value(v);
        }
        w.endArray();
    }

    /// Whether `m` is the project's own code rather than the JDK's or a library's.
    private static boolean own(CodeModel.Method m) {
        return !"<init>".equals(m.name) && m.owner.file != null
                && !ChangeQueries.library(m.owner.qualifiedName);
    }

    private static String label(CodeModel.Method m) {
        return m.owner.name + "." + m.name;
    }

    private static String names(List<String> all) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < all.size() && i < NAMES; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(all.get(i));
        }
        if (all.size() > NAMES) {
            sb.append(" and ").append(all.size() - NAMES).append(" more");
        }
        return sb.toString();
    }

    private Map<String, Boolean> projectNames() {
        if (projectNames == null) {
            projectNames = new HashMap<String, Boolean>();
            for (CodeModel.Method m : model.methods) {
                projectNames.put(m.name, Boolean.TRUE);
            }
        }
        return projectNames;
    }

    private static String count(int n, String one, String many) {
        return n + (n == 1 ? one : many);
    }

    private String text(String path) {
        String t = current.get(path);
        if (t == null) {
            try {
                t = new String(Files.readAllBytes(new File(model.root, path).toPath()), StandardCharsets.UTF_8);
            } catch (IOException e) {
                t = "";
            }
            current.put(path, t);
        }
        return t;
    }

    private static FlowNode[] flows(String path, String text, int[] lines) {
        return text.length() == 0 ? null : SourceOutliner.flows(path, text, lines);
    }

    // ------------------------------------------------------------------ step matching

    /// The steps of a chart in reading order, as `ChangeLens` in the app flattens them, so the
    /// counts here are the ones the before-and-after chart colours.
    static List<FlowNode> flatten(FlowNode root) {
        List<FlowNode> out = new ArrayList<FlowNode>();
        walk(root, out);
        return out;
    }

    private static void walk(FlowNode n, List<FlowNode> out) {
        for (List<FlowNode> b : n.getBranches()) {
            for (FlowNode s : b) {
                out.add(s);
                walk(s, out);
            }
        }
    }

    static int decisions(FlowNode root) {
        int n = 0;
        for (FlowNode s : flatten(root)) {
            String k = s.getKind();
            if ("if".equals(k) || "switch".equals(k) || "loop".equals(k)) {
                n++;
            }
        }
        return n;
    }

    /// {removed, added}: the steps left over once both sequences are matched by their
    /// longest common subsequence of kind and text.
    static int[] compare(List<FlowNode> was, List<FlowNode> now) {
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
        int common = len[0][0];
        return new int[]{n - common, m - common};
    }

    private static String key(FlowNode s) {
        return s.getKind() + "|" + s.getLabel().replaceAll("\\s+", " ").trim();
    }
}
