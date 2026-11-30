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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/// The answers that explain a change rather than list it: how the changed classes fit
/// together with each other and with the code around them (`changegraph`), and what a
/// file declares and what it is wired to (`outline`).
final class ChangeQueries {
    /// Above this many changed classes the graph starts at modules.
    static final int TYPE_LIMIT = 40;
    /// Unchanged classes shown around the changed ones.
    private static final int NEIGHBOUR_LIMIT = 8;
    /// Strongest relations drawn out of each class; the rest is noise at this scale.
    private static final int EDGES_PER_NODE = 4;
    private static final int REF_LIMIT = 6;

    private final CodeModel model;

    ChangeQueries(CodeModel model) {
        this.model = model;
    }

    // ------------------------------------------------------------------ graph

    /// One directed relation between two nodes, with how many uses make it up.
    private static final class Edge {
        final String from;
        final String to;
        String kind;
        int weight;
        /// Relations counted into this edge, and how many of them the branch introduced.
        int parts;
        int fresh;

        /// `A` when the branch introduced every relation on the edge, `M` some, else empty.
        String change() {
            return fresh == 0 ? "" : fresh >= parts ? "A" : "M";
        }

        Edge(String from, String to, String kind) {
            this.from = from;
            this.to = to;
            this.kind = kind;
        }
    }

    static CodeModel.Type top(CodeModel.Type t) {
        CodeModel.Type o = t;
        while (o.outer != null) {
            o = o.outer;
        }
        return o;
    }

    private static boolean changed(CodeModel.Type t) {
        return t.change != null;
    }

    /// Every top-level type that changed itself or in one of its nested types.
    private Set<CodeModel.Type> changedTypes(String module) {
        Set<CodeModel.Type> out = new LinkedHashSet<CodeModel.Type>();
        for (CodeModel.Type t : model.types) {
            if (changed(t) && (module == null || module.equals(t.file.module))) {
                out.add(top(t));
            }
        }
        return out;
    }

    /// Relations between top-level types: extends/implements first, then calls, then other
    /// uses (fields, parameters). Keyed `from \n to`.
    private Map<String, Edge> typeEdges() {
        Map<String, Edge> edges = new LinkedHashMap<String, Edge>();
        for (CodeModel.Type t : model.types) {
            CodeModel.Type from = top(t);
            boolean isNew = "A".equals(t.change);
            if (t.superType != null) {
                add(edges, from, top(t.superType), "extends", 1, isNew);
            }
            for (CodeModel.Type i : t.interfaces) {
                add(edges, from, top(i), "extends", 1, isNew);
            }
            for (CodeModel.Type d : t.dependencies) {
                add(edges, from, top(d), "uses", 1, isNew);
            }
        }
        for (CodeModel.Method m : model.methods) {
            CodeModel.Type from = top(m.owner);
            for (CodeModel.Method c : m.calls) {
                add(edges, from, top(c.owner), "calls", 1, m.isNewCall(c));
            }
        }
        return edges;
    }

    private static void add(Map<String, Edge> edges, CodeModel.Type from, CodeModel.Type to, String kind, int w,
                            boolean isNew) {
        if (from == to) {
            return;
        }
        String key = from.qualifiedName + "\n" + to.qualifiedName;
        Edge e = edges.get(key);
        if (e == null) {
            e = new Edge(from.qualifiedName, to.qualifiedName, kind);
            edges.put(key, e);
        } else if ("extends".equals(kind) || ("calls".equals(kind) && "uses".equals(e.kind))) {
            e.kind = kind;
        }
        if (!"uses".equals(kind)) {
            e.weight += w;
        }
        e.parts++;
        if (isNew) {
            e.fresh++;
        }
    }

    /// `changegraph [module]`: the changed classes and how they relate, with the unchanged
    /// classes they touch most; or, when that is too many to read, the changed modules.
    void changeGraph(Json.Writer w, String module) {
        String mod = module == null || module.length() == 0 ? null : ROOT_MODULE.equals(module) ? "" : module;
        Set<CodeModel.Type> changedTypes = changedTypes(mod);
        Map<String, Edge> edges = typeEdges();
        if (mod == null && changedTypes.size() > TYPE_LIMIT) {
            moduleGraph(w, changedTypes, edges);
            return;
        }
        edges = strongest(edges);
        Map<String, CodeModel.Type> byName = new HashMap<String, CodeModel.Type>();
        for (CodeModel.Type t : model.types) {
            byName.put(t.qualifiedName, t);
        }
        Set<String> inGraph = new LinkedHashSet<String>();
        for (CodeModel.Type t : changedTypes) {
            inGraph.add(t.qualifiedName);
        }
        // Unchanged neighbours, the most connected first.
        final Map<String, Integer> score = new HashMap<String, Integer>();
        for (Edge e : edges.values()) {
            boolean fromIn = inGraph.contains(e.from);
            boolean toIn = inGraph.contains(e.to);
            if (fromIn != toIn) {
                String other = fromIn ? e.to : e.from;
                CodeModel.Type o = byName.get(other);
                if (o != null && !changed(o) && !library(other)) {
                    Integer s = score.get(other);
                    score.put(other, (s == null ? 0 : s) + Math.max(1, e.weight) + ("extends".equals(e.kind) ? 5 : 0));
                }
            }
        }
        List<String> neighbours = new ArrayList<String>(score.keySet());
        Collections.sort(neighbours, (a, b) -> {
            int d = score.get(b) - score.get(a);
            return d != 0 ? d : a.compareTo(b);
        });
        Set<String> shownNeighbours = new LinkedHashSet<String>();
        for (int i = 0; i < neighbours.size() && i < NEIGHBOUR_LIMIT; i++) {
            shownNeighbours.add(neighbours.get(i));
        }
        w.beginObject();
        w.name("level").value("type");
        if (mod != null) {
            w.name("module").value(mod);
        }
        w.name("more").value(Math.max(0, neighbours.size() - shownNeighbours.size()));
        w.name("nodes").beginArray();
        for (CodeModel.Type t : changedTypes) {
            typeNode(w, t, false);
        }
        for (String n : shownNeighbours) {
            typeNode(w, byName.get(n), true);
        }
        w.endArray();
        Set<String> all = new LinkedHashSet<String>(inGraph);
        all.addAll(shownNeighbours);
        w.name("edges").beginArray();
        for (Edge e : edges.values()) {
            boolean between = all.contains(e.from) && all.contains(e.to);
            boolean touchesChange = inGraph.contains(e.from) || inGraph.contains(e.to);
            if (between && touchesChange) {
                w.beginObject().name("f").value(e.from).name("t").value(e.to).name("k").value(e.kind)
                        .name("w").value(e.weight).name("ch").value(e.change());
                if (e.fresh > 0) {
                    tip(w, e.from, e.to);
                }
                w.endObject();
            }
        }
        w.endArray();
        w.endObject();
    }

    /// Drops plain type uses (a field or parameter type says little a call does not), and
    /// keeps each class's `EDGES_PER_NODE` heaviest calls; `extends` is always kept.
    private static Map<String, Edge> strongest(Map<String, Edge> edges) {
        Map<String, List<Edge>> bySource = new LinkedHashMap<String, List<Edge>>();
        for (Edge e : edges.values()) {
            if ("uses".equals(e.kind)) {
                continue;
            }
            List<Edge> l = bySource.get(e.from);
            if (l == null) {
                l = new ArrayList<Edge>();
                bySource.put(e.from, l);
            }
            l.add(e);
        }
        Map<String, Edge> out = new LinkedHashMap<String, Edge>();
        for (List<Edge> l : bySource.values()) {
            Collections.sort(l, new Comparator<Edge>() {
                @Override
                public int compare(Edge a, Edge b) {
                    return b.weight - a.weight;
                }
            });
            int calls = 0;
            for (Edge e : l) {
                if ("extends".equals(e.kind) || calls++ < EDGES_PER_NODE) {
                    out.put(e.from + "\n" + e.to, e);
                }
            }
        }
        return out;
    }

    /// The platform library and test frameworks: every class uses them, so as context they
    /// crowd out the project's own code without saying anything about the change.
    static boolean library(String qualifiedName) {
        return qualifiedName.startsWith("java.") || qualifiedName.startsWith("javax.")
                || qualifiedName.startsWith("org.junit.") || qualifiedName.startsWith("kotlin.");
    }

    private void typeNode(Json.Writer w, CodeModel.Type t, boolean neighbour) {
        int changedMethods = 0;
        int methods = 0;
        for (CodeModel.Method m : model.methods) {
            if (top(m.owner) == t) {
                methods++;
                if (m.change != null) {
                    changedMethods++;
                }
            }
        }
        String change = t.change;
        if (change == null && !neighbour) {
            change = "M";
        }
        w.beginObject();
        w.name("id").value(t.qualifiedName);
        w.name("n").value(t.name);
        w.name("k").value(t.kind);
        w.name("mod").value(t.file.module);
        w.name("p").value(t.file.path);
        w.name("l").value(t.line);
        w.name("e").value(t.endLine);
        if (change != null) {
            w.name("ch").value(change);
        }
        w.name("nb").value(neighbour);
        w.name("cm").value(changedMethods);
        w.name("nm").value(methods);
        w.name("add").value(t.file.added);
        w.name("del").value(t.file.deleted);
        String doc = docLine(t.file, t.line);
        if (doc != null) {
            w.name("doc").value(doc);
        }
        w.endObject();
    }

    /// The id of the files outside any module in the module graph; "" would open the module
    /// graph again instead of those files' classes.
    static final String ROOT_MODULE = ".";

    private static String moduleId(String module) {
        return module == null || module.length() == 0 ? ROOT_MODULE : module;
    }

    private void moduleGraph(Json.Writer w, Set<CodeModel.Type> changedTypes, Map<String, Edge> typeEdges) {
        Map<String, int[]> modules = new LinkedHashMap<String, int[]>();
        Map<String, String> moduleOf = new HashMap<String, String>();
        for (CodeModel.Type t : model.types) {
            moduleOf.put(t.qualifiedName, moduleId(t.file.module));
        }
        for (CodeModel.Type t : changedTypes) {
            int[] c = modules.get(moduleId(t.file.module));
            if (c == null) {
                c = new int[3];
                modules.put(moduleId(t.file.module), c);
            }
            c[0]++;
            if ("A".equals(t.change)) {
                c[1]++;
            }
        }
        for (CodeModel.SourceFile f : model.files) {
            int[] c = modules.get(moduleId(f.module));
            if (c != null && f.change != null) {
                c[2] += f.added + f.deleted;
            }
        }
        Set<String> changedNames = new LinkedHashSet<String>();
        for (CodeModel.Type t : changedTypes) {
            changedNames.add(t.qualifiedName);
        }
        Map<String, Edge> edges = new LinkedHashMap<String, Edge>();
        Map<String, Integer> outside = new HashMap<String, Integer>();
        for (Edge e : typeEdges.values()) {
            if (!changedNames.contains(e.from) && !changedNames.contains(e.to)) {
                continue;
            }
            String a = moduleOf.get(e.from);
            String b = moduleOf.get(e.to);
            if (a == null || b == null || a.equals(b)) {
                continue;
            }
            if (!modules.containsKey(a) || !modules.containsKey(b)) {
                String other = modules.containsKey(a) ? b : a;
                Integer n = outside.get(other);
                outside.put(other, (n == null ? 0 : n) + 1);
                if (!modules.containsKey(a) && !modules.containsKey(b)) {
                    continue;
                }
            }
            String key = a + "\n" + b;
            Edge m = edges.get(key);
            if (m == null) {
                m = new Edge(a, b, e.kind);
                edges.put(key, m);
            }
            m.weight += Math.max(1, e.weight);
            m.parts += e.parts;
            m.fresh += e.fresh;
        }
        w.beginObject();
        w.name("level").value("module");
        w.name("nodes").beginArray();
        for (Map.Entry<String, int[]> m : modules.entrySet()) {
            int[] c = m.getValue();
            w.beginObject().name("id").value(m.getKey()).name("n").value(m.getKey()).name("k").value("module")
                    .name("mod").value(m.getKey()).name("ch").value(c[1] == c[0] ? "A" : "M").name("nb").value(false)
                    .name("types").value(c[0]).name("addedTypes").value(c[1]).name("lines").value(c[2]).endObject();
        }
        List<Map.Entry<String, Integer>> out = new ArrayList<Map.Entry<String, Integer>>(outside.entrySet());
        Collections.sort(out, (a, b) -> b.getValue() - a.getValue());
        for (int i = 0; i < out.size() && i < 6; i++) {
            w.beginObject().name("id").value(out.get(i).getKey()).name("n").value(out.get(i).getKey())
                    .name("k").value("module").name("mod").value(out.get(i).getKey()).name("nb").value(true)
                    .endObject();
        }
        w.endArray();
        w.name("edges").beginArray();
        for (Edge e : edges.values()) {
            w.beginObject().name("f").value(e.from).name("t").value(e.to).name("k").value(e.kind)
                    .name("w").value(e.weight).name("ch").value(e.change()).endObject();
        }
        w.endArray();
        w.endObject();
    }

    // ------------------------------------------------------------------ outline

    /// `outline PATH`: every class the file declares, with its supertypes, each method's
    /// signature and doc line, and the code outside the file each one calls and is called
    /// by -- what a reviewer wants of a new file instead of hundreds of green lines.
    String outline(String path) {
        CodeModel.SourceFile file = model.filesByPath.get(path);
        if (file == null) {
            return ModelQueries.error("no file " + path);
        }
        StringBuilder sb = new StringBuilder(4096);
        Json.Writer w = new Json.Writer(sb);
        w.beginObject();
        w.name("p").value(path);
        w.name("mod").value(file.module);
        if (file.change != null) {
            w.name("ch").value(file.change);
        }
        w.name("add").value(file.added);
        w.name("del").value(file.deleted);
        w.name("lines").value(file.lines);
        w.name("types").beginArray();
        for (CodeModel.Type t : model.types) {
            if (t.file != file) {
                continue;
            }
            w.beginObject();
            w.name("id").value(t.id);
            w.name("n").value(t.name);
            w.name("q").value(t.qualifiedName);
            w.name("k").value(t.kind);
            w.name("l").value(t.line);
            w.name("e").value(t.endLine);
            if (t.change != null) {
                w.name("ch").value(t.change);
            }
            String doc = docLine(file, t.line);
            if (doc != null) {
                w.name("doc").value(doc);
            }
            w.name("supers").beginArray();
            if (t.superType != null) {
                ref(w, t.superType);
            }
            for (CodeModel.Type i : t.interfaces) {
                ref(w, i);
            }
            w.endArray();
            Set<CodeModel.Type> usedBy = new LinkedHashSet<CodeModel.Type>();
            for (CodeModel.Type o : model.types) {
                if (o.file != file && o.dependencies.contains(t)) {
                    usedBy.add(top(o));
                }
            }
            w.name("usedBy").beginArray();
            int n = 0;
            for (CodeModel.Type o : usedBy) {
                if (n++ < REF_LIMIT * 2) {
                    ref(w, o);
                }
            }
            w.endArray();
            w.name("usedByCount").value(usedBy.size());
            w.name("methods").beginArray();
            for (CodeModel.Method m : t.methods) {
                method(w, file, m);
            }
            w.endArray();
            w.endObject();
        }
        w.endArray();
        w.endObject();
        return sb.toString();
    }

    private void method(Json.Writer w, CodeModel.SourceFile file, CodeModel.Method m) {
        w.beginObject();
        w.name("id").value(m.id);
        w.name("n").value(m.name);
        StringBuilder sig = new StringBuilder();
        if (m.returnType != null) {
            sig.append(m.returnType).append(' ');
        }
        sig.append(m.name).append('(');
        for (int i = 0; i < m.paramTypes.size(); i++) {
            if (i > 0) {
                sig.append(", ");
            }
            sig.append(m.paramTypes.get(i));
            if (i < m.paramNames.size()) {
                sig.append(' ').append(m.paramNames.get(i));
            }
        }
        w.name("sig").value(sig.append(')').toString());
        w.name("l").value(m.line);
        w.name("e").value(m.endLine);
        w.name("cx").value(m.complexity);
        w.name("m").value(m.modifiers);
        if (m.change != null) {
            w.name("ch").value(m.change);
        }
        String doc = docLine(file, m.line);
        if (doc != null) {
            w.name("doc").value(doc);
        }
        List<CodeModel.Method> outCalls = new ArrayList<CodeModel.Method>();
        for (CodeModel.Method c : m.calls) {
            if (c.owner.file != file) {
                outCalls.add(c);
            }
        }
        List<CodeModel.Method> inCalls = new ArrayList<CodeModel.Method>();
        for (CodeModel.Method c : m.callers) {
            if (c.owner.file != file) {
                inCalls.add(c);
            }
        }
        refs(w, "calls", outCalls, m, true);
        refs(w, "callers", inCalls, m, false);
        w.endObject();
    }

    private static void refs(Json.Writer w, String name, List<CodeModel.Method> all, CodeModel.Method self,
                             boolean outgoing) {
        // The platform library says nothing about how the change is wired; List.add in every
        // method's list buried the project's own calls.
        List<CodeModel.Method> ms = new ArrayList<CodeModel.Method>();
        for (CodeModel.Method c : all) {
            if (!library(top(c.owner).qualifiedName)) {
                ms.add(c);
            }
        }
        w.name(name).beginArray();
        for (int i = 0; i < ms.size() && i < REF_LIMIT; i++) {
            CodeModel.Method c = ms.get(i);
            w.beginObject().name("id").value(c.id).name("n").value(c.name).name("on").value(c.owner.name)
                    .name("mod").value(c.owner.file.module);
            if (c.change != null) {
                w.name("ch").value(c.change);
            }
            if (outgoing ? self.isNewCall(c) : c.isNewCall(self)) {
                w.name("new").value(true);
            }
            w.endObject();
        }
        w.endArray();
        w.name(name + "Count").value(ms.size());
        // Every class reached, not just the listed few: the graph lights these up.
        w.name(name + "Types").beginArray();
        Set<String> seen = new HashSet<String>();
        for (CodeModel.Method c : ms) {
            String q = top(c.owner).qualifiedName;
            if (seen.add(q)) {
                w.value(q);
            }
        }
        w.endArray();
    }

    /// `edgecalls FROM TO`: every call from a method of top-level class FROM (or its nested
    /// classes) to one of TO, each `{f, t, new}` with `f` and `t` method references: what an
    /// arrow of the change graph stands for.
    void edgeCalls(Json.Writer w, String from, String to) {
        w.beginObject();
        w.name("from").value(from);
        w.name("to").value(to);
        w.name("calls").beginArray();
        int n = 0;
        for (CodeModel.Method m : model.methods) {
            if (!from.equals(top(m.owner).qualifiedName)) {
                continue;
            }
            for (CodeModel.Method c : m.calls) {
                if (to.equals(top(c.owner).qualifiedName) && n++ < 60) {
                    w.beginObject();
                    w.name("f");
                    callRef(w, m);
                    w.name("t");
                    callRef(w, c);
                    w.name("new").value(m.isNewCall(c));
                    Integer line = m.callLines.get(c);
                    if (line != null) {
                        String path = m.owner.file.path;
                        w.name("p").value(path).name("l").value(line);
                        if (model.commits != null) {
                            String sha = model.commits.at(path, line);
                            Commits.Info info = model.commits.get(sha);
                            if (info != null) {
                                w.name("c").value(sha).name("cshort").value(ReviewQueries.shortSha(sha))
                                        .name("cs").value(info.subject).name("cb").value(info.body);
                            }
                            String note = model.commits.commentAt(path, line);
                            if (note != null) {
                                w.name("note").value(note);
                            }
                        }
                    }
                    w.endObject();
                }
            }
        }
        w.endArray();
        w.name("count").value(n);
        w.endObject();
    }

    /// What the arrow's hover tip says: the newest call the branch added along it, the
    /// comment written at that call, the commit that added it, and how many more there are.
    private void tip(Json.Writer w, String from, String to) {
        CodeModel.Method bestFrom = null;
        CodeModel.Method bestTo = null;
        int bestRank = Integer.MAX_VALUE;
        int count = 0;
        List<Commits.Info> order = model.commits == null ? new ArrayList<Commits.Info>() : model.commits.all();
        for (CodeModel.Method m : model.methods) {
            if (!from.equals(top(m.owner).qualifiedName)) {
                continue;
            }
            for (CodeModel.Method c : m.calls) {
                if (!to.equals(top(c.owner).qualifiedName) || !m.isNewCall(c)) {
                    continue;
                }
                count++;
                int rank = order.size();
                Integer line = m.callLines.get(c);
                if (line != null && model.commits != null) {
                    rank = order.indexOf(model.commits.get(model.commits.at(m.owner.file.path, line)));
                    rank = rank < 0 ? order.size() : rank;
                }
                if (rank < bestRank) {
                    bestRank = rank;
                    bestFrom = m;
                    bestTo = c;
                }
            }
        }
        if (bestFrom == null) {
            return;
        }
        w.name("tipCall").value(bestFrom.name + "() -> " + bestTo.owner.name + "." + bestTo.name + "()");
        w.name("tipMore").value(count - 1);
        Integer line = bestFrom.callLines.get(bestTo);
        if (line != null && model.commits != null) {
            String note = model.commits.commentAt(bestFrom.owner.file.path, line);
            if (note != null) {
                w.name("tipNote").value(note);
            }
            Commits.Info info = model.commits.get(model.commits.at(bestFrom.owner.file.path, line));
            if (info != null) {
                w.name("tipCommit").value(info.subject);
            }
        }
    }

    private static void callRef(Json.Writer w, CodeModel.Method c) {
        w.beginObject().name("id").value(c.id).name("n").value(c.name).name("on").value(c.owner.name)
                .name("sig").value(c.signature());
        if (c.change != null) {
            w.name("ch").value(c.change);
        }
        w.endObject();
    }

    private static void ref(Json.Writer w, CodeModel.Type t) {
        w.beginObject().name("n").value(t.name).name("q").value(t.qualifiedName).name("mod").value(t.file.module);
        if (t.change != null) {
            w.name("ch").value(t.change);
        }
        w.endObject();
    }

    // ------------------------------------------------------------------ doc lines

    private final Map<String, List<String>> sources = new HashMap<String, List<String>>();

    private List<String> lines(CodeModel.SourceFile f) {
        List<String> l = sources.get(f.path);
        if (l == null) {
            try {
                l = Files.readAllLines(new File(model.root, f.path).toPath(), StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException e) {
                l = new ArrayList<String>();
            }
            sources.put(f.path, l);
        }
        return l;
    }

    /// The first sentence of the doc comment above a declaration at `line` (1-based), skipping
    /// annotations; null when there is none.
    String docLine(CodeModel.SourceFile f, int line) {
        List<String> src = lines(f);
        int i = line - 2;
        while (i >= 0 && src.get(i).trim().startsWith("@")) {
            i--;
        }
        if (i < 0 || i >= src.size()) {
            return null;
        }
        List<String> text = new ArrayList<String>();
        String last = src.get(i).trim();
        if (last.startsWith("///")) {
            while (i >= 0 && src.get(i).trim().startsWith("///")) {
                text.add(0, src.get(i).trim().substring(3).trim());
                i--;
            }
        } else if (last.endsWith("*/")) {
            int end = i;
            while (i >= 0 && !src.get(i).trim().startsWith("/*")) {
                i--;
            }
            // A plain /* */ comment is not documentation; walking past its opening line
            // would take the previous member's javadoc and the code between.
            if (i < 0 || !src.get(i).trim().startsWith("/**")) {
                return null;
            }
            for (int k = i; k <= end; k++) {
                String s = src.get(k).trim();
                s = s.replace("/**", "").replace("*/", "");
                if (s.startsWith("*")) {
                    s = s.substring(1);
                }
                text.add(s.trim());
            }
        } else {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String s : text) {
            if (s.length() == 0) {
                if (sb.length() > 0) {
                    break;
                }
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(s);
        }
        String all = sb.toString().replace("`", "");
        int dot = all.indexOf(". ");
        String first = dot > 0 ? all.substring(0, dot + 1) : all;
        if (first.length() > 160) {
            first = first.substring(0, 157) + "...";
        }
        return first.length() == 0 ? null : first;
    }
}
