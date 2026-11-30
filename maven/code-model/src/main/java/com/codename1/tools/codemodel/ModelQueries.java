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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/// Answers the questions a view asks of a `CodeModel`, each as one JSON document sized
/// for what that view shows. `CodeModelCLI serve` puts these behind a line protocol; the
/// whole model, which runs to tens of megabytes for a framework-sized tree, never has to
/// cross the process boundary.
///
/// Every answer names members by their numeric `id` (the index into the model's method
/// list) and types by both `id` and qualified name, so a follow-up query can take either.
final class ModelQueries {
    private static final int SEARCH_LIMIT = 60;
    private static final int TOP_LIMIT = 25;

    private static final Comparator<Map.Entry<CodeModel.Type, Integer>> MOST_USED_FIRST =
            new Comparator<Map.Entry<CodeModel.Type, Integer>>() {
                @Override
                public int compare(Map.Entry<CodeModel.Type, Integer> a, Map.Entry<CodeModel.Type, Integer> b) {
                    return b.getValue() - a.getValue();
                }
            };
    private static final Comparator<CodeModel.Method> NEAREST_IMPACT_FIRST = new Comparator<CodeModel.Method>() {
        @Override
        public int compare(CodeModel.Method a, CodeModel.Method b) {
            return a.impact != b.impact ? a.impact - b.impact : b.callers.size() - a.callers.size();
        }
    };

    private final CodeModel model;
    private final Map<CodeModel.Type, List<CodeModel.Type>> subtypes = new HashMap<CodeModel.Type, List<CodeModel.Type>>();
    private final Map<CodeModel.Type, Set<CodeModel.Type>> dependents = new HashMap<CodeModel.Type, Set<CodeModel.Type>>();

    ModelQueries(CodeModel model) {
        this.model = model;
        for (CodeModel.Type t : model.types) {
            if (t.superType != null) {
                listOf(subtypes, t.superType).add(t);
            }
            for (CodeModel.Type i : t.interfaces) {
                listOf(subtypes, i).add(t);
            }
            for (CodeModel.Type d : t.dependencies) {
                Set<CodeModel.Type> s = dependents.get(d);
                if (s == null) {
                    s = new LinkedHashSet<CodeModel.Type>();
                    dependents.put(d, s);
                }
                s.add(t);
            }
        }
    }

    private static List<CodeModel.Type> listOf(Map<CodeModel.Type, List<CodeModel.Type>> m, CodeModel.Type k) {
        List<CodeModel.Type> l = m.get(k);
        if (l == null) {
            l = new ArrayList<CodeModel.Type>();
            m.put(k, l);
        }
        return l;
    }

    /// Runs one request line, `verb arg...`; the answer is one JSON document, or an
    /// object with an `error` member.
    String answer(String request) {
        String r = request.trim();
        int sp = r.indexOf(' ');
        String verb = sp < 0 ? r : r.substring(0, sp);
        String arg = sp < 0 ? "" : r.substring(sp + 1).trim();
        StringBuilder sb = new StringBuilder(4096);
        Json.Writer w = new Json.Writer(sb);
        if ("summary".equals(verb)) {
            summary(w);
        } else if ("packages".equals(verb)) {
            packages(w, arg);
        } else if ("package".equals(verb)) {
            pkg(w, arg);
        } else if ("type".equals(verb)) {
            CodeModel.Type t = findType(arg);
            if (t == null) {
                return error("no type " + arg);
            }
            type(w, t);
        } else if ("method".equals(verb)) {
            CodeModel.Method m = findMethod(arg);
            if (m == null) {
                return error("no method " + arg);
            }
            method(w, m);
        } else if ("callgraph".equals(verb)) {
            String[] parts = arg.split("\\s+");
            CodeModel.Method m = findMethod(parts[0]);
            if (m == null) {
                return error("no method " + parts[0]);
            }
            int depth = parts.length > 1 ? parseInt(parts[1], 2) : 2;
            callGraph(w, m, Math.max(1, Math.min(4, depth)));
        } else if ("diff".equals(verb)) {
            if (model.git == null) {
                return error("the model was indexed without a base revision");
            }
            diff(w);
        } else if ("impactflow".equals(verb)) {
            if (model.git == null) {
                return error("the model was indexed without a base revision");
            }
            impactFlow(w);
        } else if ("search".equals(verb)) {
            search(w, arg);
        } else if ("changegraph".equals(verb)) {
            new ChangeQueries(model).changeGraph(w, arg);
        } else if ("outline".equals(verb)) {
            return new ChangeQueries(model).outline(arg);
        } else if ("edgecalls".equals(verb)) {
            String[] ft = arg.split("\\s+");
            if (ft.length != 2) {
                return error("usage: edgecalls FROM TO");
            }
            new ChangeQueries(model).edgeCalls(w, ft[0], ft[1]);
        } else {
            return error("unknown request " + verb);
        }
        return sb.toString();
    }

    static String error(String message) {
        StringBuilder sb = new StringBuilder();
        new Json.Writer(sb).beginObject().name("error").value(message).endObject();
        return sb.toString();
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    // ------------------------------------------------------------------ lookup

    /// A type by qualified name, numeric id, or unique simple name.
    CodeModel.Type findType(String key) {
        CodeModel.Type t = model.typesByName.get(key);
        if (t != null) {
            return t;
        }
        int id = parseInt(key, -1);
        if (id >= 0 && id < model.types.size() && key.trim().matches("\\d+")) {
            return model.types.get(id);
        }
        CodeModel.Type found = null;
        for (CodeModel.Type c : model.types) {
            if (c.name.equals(key)) {
                if (found != null) {
                    return null;
                }
                found = c;
            }
        }
        return found;
    }

    /// A method by numeric id, or `Type#name` (the first declaration of that name).
    CodeModel.Method findMethod(String key) {
        String k = key.trim();
        if (k.matches("\\d+")) {
            int id = Integer.parseInt(k);
            return id < model.methods.size() ? model.methods.get(id) : null;
        }
        int hash = k.indexOf('#');
        if (hash <= 0) {
            return null;
        }
        CodeModel.Type t = findType(k.substring(0, hash));
        if (t == null) {
            return null;
        }
        String name = k.substring(hash + 1);
        int paren = name.indexOf('(');
        for (CodeModel.Method m : t.methods) {
            if (paren < 0 ? m.name.equals(name) : m.signature().equals(name)) {
                return m;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ writers

    private static String pkgOf(CodeModel.Type t) {
        return t.file.pkg.length() == 0 ? "(default)" : t.file.pkg;
    }

    private void typeRef(Json.Writer w, CodeModel.Type t) {
        w.beginObject();
        w.name("id").value(t.id);
        w.name("n").value(t.name);
        w.name("q").value(t.qualifiedName);
        w.name("k").value(t.kind);
        if (t.change != null) {
            w.name("ch").value(t.change);
        }
        if (t.impact >= 0) {
            w.name("imp").value(t.impact);
        }
        w.endObject();
    }

    private void methodRef(Json.Writer w, CodeModel.Method m) {
        w.beginObject();
        w.name("id").value(m.id);
        w.name("n").value(m.name);
        w.name("sig").value(m.signature());
        w.name("o").value(m.owner.id);
        w.name("on").value(m.owner.name);
        w.name("oq").value(m.owner.qualifiedName);
        w.name("p").value(m.owner.file.path);
        w.name("mod").value(m.owner.file.module);
        w.name("l").value(m.line);
        w.name("e").value(m.endLine);
        w.name("cx").value(m.complexity);
        w.name("m").value(m.modifiers);
        if (m.returnType != null) {
            w.name("r").value(m.returnType);
        }
        if (m.change != null) {
            w.name("ch").value(m.change);
            if (model.approvals != null) {
                w.name("k").value(Approvals.key(m));
                w.name("h").value(model.approvals.fingerprint(m));
            }
        }
        if (m.impact >= 0) {
            w.name("imp").value(m.impact);
        }
        w.endObject();
    }

    private static int typeLines(CodeModel.Type t) {
        return Math.max(1, t.endLine - t.line + 1);
    }

    private void summary(Json.Writer w) {
        Map<String, int[]> languages = new TreeMap<String, int[]>();
        Map<String, int[]> modules = new TreeMap<String, int[]>();
        int sloc = 0;
        int tests = 0;
        for (CodeModel.SourceFile f : model.files) {
            sloc += f.codeLines;
            if (f.test) {
                tests += f.codeLines;
            }
            add(languages, f.language, f);
            add(modules, f.module.length() == 0 ? "(root)" : f.module, f);
        }
        w.beginObject();
        w.name("root").value(model.root);
        w.name("layout").value(model.layout);
        w.name("files").value(model.files.size());
        w.name("types").value(model.types.size());
        w.name("methods").value(model.methods.size());
        w.name("natives").value(model.natives.size());
        w.name("sloc").value(sloc);
        w.name("testSloc").value(tests);
        breakdown(w, "languages", languages);
        breakdown(w, "modules", modules);
        int[] cx = new int[6];
        for (CodeModel.Method m : model.methods) {
            cx[m.complexity <= 1 ? 0 : m.complexity <= 3 ? 1 : m.complexity <= 6 ? 2 : m.complexity <= 10 ? 3
                    : m.complexity <= 20 ? 4 : 5]++;
        }
        w.name("complexity").beginArray();
        for (int c : cx) {
            w.value(c);
        }
        w.endArray();
        if (model.git != null) {
            w.name("git").beginObject();
            w.name("base").value(model.git.base);
            w.name("branch").value(model.git.branch);
            w.name("mergeBase").value(model.git.mergeBase);
            w.name("commits").value(model.git.commits.size());
            int added = 0;
            int deleted = 0;
            int files = 0;
            for (CodeModel.SourceFile f : model.files) {
                if (f.change != null) {
                    files++;
                    added += f.added;
                    deleted += f.deleted;
                }
            }
            w.name("changedFiles").value(files);
            w.name("added").value(added);
            w.name("deleted").value(deleted);
            w.name("removed").value(model.removed.size());
            w.endObject();
        }
        w.endObject();
    }

    private static void add(Map<String, int[]> m, String key, CodeModel.SourceFile f) {
        int[] v = m.get(key);
        if (v == null) {
            v = new int[4];
            m.put(key, v);
        }
        v[0]++;
        v[1] += f.codeLines;
        if (f.change != null) {
            v[2] += f.added;
            v[3] += f.deleted;
        }
    }

    private static void breakdown(Json.Writer w, String name, Map<String, int[]> m) {
        List<Map.Entry<String, int[]>> entries = new ArrayList<Map.Entry<String, int[]>>(m.entrySet());
        Collections.sort(entries, new Comparator<Map.Entry<String, int[]>>() {
            @Override
            public int compare(Map.Entry<String, int[]> a, Map.Entry<String, int[]> b) {
                return b.getValue()[1] - a.getValue()[1];
            }
        });
        w.name(name).beginArray();
        for (Map.Entry<String, int[]> e : entries) {
            int[] v = e.getValue();
            w.beginObject();
            w.name("n").value(e.getKey());
            w.name("files").value(v[0]);
            w.name("sloc").value(v[1]);
            if (v[2] + v[3] > 0) {
                w.name("add").value(v[2]);
                w.name("del").value(v[3]);
            }
            w.endObject();
        }
        w.endArray();
    }

    /// Every package (optionally only those of one module), with size, change counts,
    /// and the dependencies between packages weighted by the type edges behind them.
    private void packages(Json.Writer w, String module) {
        Map<String, int[]> stats = new TreeMap<String, int[]>();
        Map<String, String> moduleOf = new HashMap<String, String>();
        Map<String, Integer> edges = new LinkedHashMap<String, Integer>();
        for (CodeModel.Type t : model.types) {
            if (module.length() > 0 && !module.equals(t.file.module)) {
                continue;
            }
            String p = pkgOf(t);
            moduleOf.put(p, t.file.module);
            int[] s = stats.get(p);
            if (s == null) {
                s = new int[]{0, 0, 0, 0, Integer.MAX_VALUE};
                stats.put(p, s);
            }
            s[0]++;
            if (t.outer == null) {
                s[1] += typeLines(t);
            }
            if ("A".equals(t.change)) {
                s[2]++;
            } else if ("M".equals(t.change)) {
                s[3]++;
            }
            if (t.impact >= 0) {
                s[4] = Math.min(s[4], t.impact);
            }
            for (CodeModel.Type d : t.dependencies) {
                String dp = pkgOf(d);
                if (!dp.equals(p) && (module.length() == 0 || module.equals(d.file.module))) {
                    String key = p + "\n" + dp;
                    Integer c = edges.get(key);
                    edges.put(key, c == null ? 1 : c + 1);
                }
            }
        }
        w.beginObject();
        w.name("packages").beginArray();
        for (Map.Entry<String, int[]> e : stats.entrySet()) {
            int[] s = e.getValue();
            w.beginObject();
            w.name("n").value(e.getKey());
            w.name("mod").value(moduleOf.get(e.getKey()));
            w.name("types").value(s[0]);
            w.name("lines").value(s[1]);
            if (s[2] > 0) {
                w.name("added").value(s[2]);
            }
            if (s[3] > 0) {
                w.name("modified").value(s[3]);
            }
            if (s[4] != Integer.MAX_VALUE) {
                w.name("imp").value(s[4]);
            }
            w.endObject();
        }
        w.endArray();
        w.name("edges").beginArray();
        for (Map.Entry<String, Integer> e : edges.entrySet()) {
            int nl = e.getKey().indexOf('\n');
            if (stats.containsKey(e.getKey().substring(nl + 1))) {
                w.beginArray().value(e.getKey().substring(0, nl)).value(e.getKey().substring(nl + 1))
                        .value(e.getValue()).endArray();
            }
        }
        w.endArray();
        w.endObject();
    }

    /// The top-level and nested types of one package, the edges among them, and the
    /// types outside the package they lean on.
    private void pkg(Json.Writer w, String pkgName) {
        List<CodeModel.Type> in = new ArrayList<CodeModel.Type>();
        for (CodeModel.Type t : model.types) {
            if (pkgOf(t).equals(pkgName)) {
                in.add(t);
            }
        }
        Set<CodeModel.Type> inside = new LinkedHashSet<CodeModel.Type>(in);
        w.beginObject();
        w.name("n").value(pkgName);
        w.name("types").beginArray();
        for (CodeModel.Type t : in) {
            w.beginObject();
            w.name("id").value(t.id);
            w.name("n").value(t.outer == null ? t.name
                    : pkgName.length() == 0 ? t.qualifiedName : t.qualifiedName.substring(pkgName.length() + 1));
            w.name("q").value(t.qualifiedName);
            w.name("k").value(t.kind);
            w.name("m").value(t.modifiers);
            w.name("p").value(t.file.path);
            w.name("l").value(t.line);
            w.name("e").value(t.endLine);
            w.name("lines").value(typeLines(t));
            w.name("methods").value(t.methods.size());
            w.name("fields").value(t.fields.size());
            if (t.outer != null) {
                w.name("o").value(t.outer.id);
            }
            if (t.change != null) {
                w.name("ch").value(t.change);
            }
            if (t.impact >= 0) {
                w.name("imp").value(t.impact);
            }
            w.endObject();
        }
        w.endArray();
        w.name("edges").beginArray();
        Map<CodeModel.Type, Integer> outside = new LinkedHashMap<CodeModel.Type, Integer>();
        for (CodeModel.Type t : in) {
            for (CodeModel.Type d : t.dependencies) {
                if (inside.contains(d)) {
                    String kind = d == t.superType ? "extends" : t.interfaces.contains(d) ? "implements" : "uses";
                    w.beginArray().value(t.id).value(d.id).value(kind).endArray();
                } else {
                    Integer c = outside.get(d);
                    outside.put(d, c == null ? 1 : c + 1);
                }
            }
        }
        w.endArray();
        w.name("external").beginArray();
        List<Map.Entry<CodeModel.Type, Integer>> ext = new ArrayList<Map.Entry<CodeModel.Type, Integer>>(
                outside.entrySet());
        Collections.sort(ext, MOST_USED_FIRST);
        for (int i = 0; i < ext.size() && i < TOP_LIMIT; i++) {
            typeRef(w, ext.get(i).getKey());
        }
        w.endArray();
        w.endObject();
    }

    /// Everything a UML box and its neighbourhood need.
    private void type(Json.Writer w, CodeModel.Type t) {
        w.beginObject();
        w.name("id").value(t.id);
        w.name("n").value(t.name);
        w.name("q").value(t.qualifiedName);
        w.name("k").value(t.kind);
        w.name("m").value(t.modifiers);
        w.name("pkg").value(pkgOf(t));
        w.name("p").value(t.file.path);
        w.name("l").value(t.line);
        w.name("e").value(t.endLine);
        if (t.change != null) {
            w.name("ch").value(t.change);
        }
        if (t.impact >= 0) {
            w.name("imp").value(t.impact);
        }
        if (t.outer != null) {
            w.name("outer");
            typeRef(w, t.outer);
        }
        w.name("supers").beginArray();
        Set<CodeModel.Type> seen = new LinkedHashSet<CodeModel.Type>();
        for (CodeModel.Type s = t.superType; s != null && seen.add(s); s = s.superType) {
            typeRef(w, s);
        }
        w.endArray();
        if (t.superType == null && t.extendsName != null) {
            w.name("extExtends").value(t.extendsName);
        }
        w.name("interfaces").beginArray();
        for (CodeModel.Type i : t.interfaces) {
            typeRef(w, i);
        }
        w.endArray();
        w.name("extImplements").beginArray();
        for (String i : t.implementsNames) {
            boolean resolved = false;
            for (CodeModel.Type r : t.interfaces) {
                if (i.equals(r.name) || i.equals(r.qualifiedName) || i.endsWith("." + r.name)) {
                    resolved = true;
                }
            }
            if (!resolved) {
                w.value(i);
            }
        }
        w.endArray();
        w.name("subtypes").beginArray();
        List<CodeModel.Type> subs = subtypes.get(t);
        if (subs != null) {
            for (CodeModel.Type s : subs) {
                typeRef(w, s);
            }
        }
        w.endArray();
        w.name("nested").beginArray();
        for (CodeModel.Type n : t.nested) {
            typeRef(w, n);
        }
        w.endArray();
        w.name("fields").beginArray();
        for (CodeModel.Field f : t.fields) {
            w.beginObject();
            w.name("n").value(f.name);
            w.name("t").value(f.typeName);
            w.name("m").value(f.modifiers);
            w.name("l").value(f.line);
            if (f.resolved != null) {
                w.name("ti").value(f.resolved.id);
            }
            w.endObject();
        }
        w.endArray();
        w.name("methods").beginArray();
        for (CodeModel.Method m : t.methods) {
            methodRef(w, m);
        }
        w.endArray();
        w.name("dependencies").beginArray();
        for (CodeModel.Type d : t.dependencies) {
            typeRef(w, d);
        }
        w.endArray();
        w.name("dependents").beginArray();
        Set<CodeModel.Type> deps = dependents.get(t);
        if (deps != null) {
            for (CodeModel.Type d : deps) {
                typeRef(w, d);
            }
        }
        w.endArray();
        w.endObject();
    }

    private void method(Json.Writer w, CodeModel.Method m) {
        w.beginObject();
        w.name("method");
        methodRef(w, m);
        w.name("params").beginArray();
        for (int i = 0; i < m.paramTypes.size(); i++) {
            w.beginObject().name("t").value(m.paramTypes.get(i)).name("n").value(m.paramNames.get(i)).endObject();
        }
        w.endArray();
        w.name("callers").beginArray();
        for (CodeModel.Method c : m.callers) {
            methodRef(w, c);
        }
        w.endArray();
        w.name("callees").beginArray();
        for (CodeModel.Method c : m.calls) {
            methodRef(w, c);
        }
        w.endArray();
        // Parallel to callees: the line in this method where each callee is first called.
        w.name("calledAt").beginArray();
        for (CodeModel.Method c : m.calls) {
            Integer at = m.callLines.get(c);
            w.value(at == null ? m.line : at);
        }
        w.endArray();
        // Parallel to callees: whether the branch introduced the call.
        w.name("newCall").beginArray();
        for (CodeModel.Method c : m.calls) {
            w.value(m.isNewCall(c));
        }
        w.endArray();
        w.name("dropped").beginArray();
        for (String d : m.droppedCalls()) {
            w.value(d);
        }
        w.endArray();
        w.name("overrides").beginArray();
        for (CodeModel.Method o : m.overrides) {
            methodRef(w, o);
        }
        w.endArray();
        w.name("overriddenBy").beginArray();
        for (CodeModel.Method o : model.methods) {
            if (o.overrides.contains(m)) {
                methodRef(w, o);
            }
        }
        w.endArray();
        w.name("natives").beginArray();
        for (CodeModel.NativeFunction n : model.natives) {
            if (n.javaMethod == m) {
                w.beginObject().name("n").value(n.name).name("p").value(n.file.path).name("l").value(n.line)
                        .name("e").value(n.endLine).endObject();
            }
        }
        w.endArray();
        w.endObject();
    }

    /// The methods within `depth` calls of `m`, in both directions, and the call edges
    /// among them.
    private void callGraph(Json.Writer w, CodeModel.Method root, int depth) {
        Map<CodeModel.Method, Integer> level = new LinkedHashMap<CodeModel.Method, Integer>();
        level.put(root, 0);
        List<CodeModel.Method> frontier = new ArrayList<CodeModel.Method>();
        frontier.add(root);
        for (int d = 1; d <= depth && !frontier.isEmpty(); d++) {
            List<CodeModel.Method> next = new ArrayList<CodeModel.Method>();
            for (CodeModel.Method m : frontier) {
                int side = level.get(m);
                if (side >= 0) {
                    for (CodeModel.Method c : m.calls) {
                        if (!level.containsKey(c) && level.size() < 400) {
                            level.put(c, d);
                            next.add(c);
                        }
                    }
                }
                if (side <= 0) {
                    for (CodeModel.Method c : m.callers) {
                        if (!level.containsKey(c) && level.size() < 400) {
                            level.put(c, -d);
                            next.add(c);
                        }
                    }
                }
            }
            frontier = next;
        }
        w.beginObject();
        w.name("root").value(root.id);
        w.name("nodes").beginArray();
        for (Map.Entry<CodeModel.Method, Integer> e : level.entrySet()) {
            methodRef(w, e.getKey());
        }
        w.endArray();
        w.name("levels").beginArray();
        for (Integer v : level.values()) {
            w.value(v);
        }
        w.endArray();
        w.name("edges").beginArray();
        for (CodeModel.Method m : level.keySet()) {
            for (CodeModel.Method c : m.calls) {
                if (level.containsKey(c)) {
                    w.beginArray().value(m.id).value(c.id).endArray();
                }
            }
        }
        w.endArray();
        w.endObject();
    }

    private void diff(Json.Writer w) {
        w.beginObject();
        w.name("base").value(model.git.base);
        w.name("branch").value(model.git.branch);
        w.name("commits").beginArray();
        for (String c : model.git.commits) {
            w.value(c);
        }
        w.endArray();
        w.name("files").beginArray();
        for (CodeModel.SourceFile f : model.files) {
            if (f.change != null) {
                w.beginObject();
                w.name("p").value(f.path);
                w.name("lang").value(f.language);
                w.name("mod").value(f.module);
                w.name("ch").value(f.change);
                w.name("add").value(f.added);
                w.name("del").value(f.deleted);
                if (model.approvals != null && !"D".equals(f.change)) {
                    w.name("k").value(Approvals.key(f));
                    w.name("h").value(model.approvals.fingerprint(f));
                }
                w.name("rg").beginArray();
                for (int[] r : f.changedRanges) {
                    w.beginArray().value(r[0]).value(r[1]).endArray();
                }
                w.endArray();
                w.endObject();
            }
        }
        w.endArray();
        w.name("types").beginArray();
        for (CodeModel.Type t : model.types) {
            if (t.change != null) {
                typeRef(w, t);
            }
        }
        w.endArray();
        w.name("methods").beginArray();
        for (CodeModel.Method m : model.methods) {
            if (m.change != null) {
                methodRef(w, m);
            }
        }
        w.endArray();
        int[] rings = new int[Impact.DEFAULT_DEPTH + 2];
        List<CodeModel.Method> reached = new ArrayList<CodeModel.Method>();
        for (CodeModel.Method m : model.methods) {
            if (m.impact >= 0) {
                rings[Math.min(rings.length - 1, m.impact)]++;
                if (m.impact > 0) {
                    reached.add(m);
                }
            }
        }
        w.name("impactRings").beginArray();
        for (int r : rings) {
            w.value(r);
        }
        w.endArray();
        Collections.sort(reached, NEAREST_IMPACT_FIRST);
        w.name("impacted").beginArray();
        for (int i = 0; i < reached.size() && i < 200; i++) {
            methodRef(w, reached.get(i));
        }
        w.endArray();
        w.name("removed").beginArray();
        for (CodeModel.Removed r : model.removed) {
            w.beginObject().name("k").value(r.kind).name("o").value(r.owner).name("s").value(r.signature)
                    .name("p").value(r.path).name("l").value(r.line).endObject();
        }
        w.endArray();
        w.name("natives").beginArray();
        for (CodeModel.NativeFunction n : model.natives) {
            if (n.change != null) {
                w.beginObject().name("n").value(n.name).name("p").value(n.file.path).name("l").value(n.line)
                        .name("ch").value(n.change).endObject();
            }
        }
        w.endArray();
        w.endObject();
    }

    /// Direct calls from unchanged code into changed methods, counted per pair of modules:
    /// `{"links": [[callerModule, changedModule, calls], ...]}`, most calls first.
    private void impactFlow(Json.Writer w) {
        Map<String, Integer> counts = new HashMap<String, Integer>();
        for (CodeModel.Method m : model.methods) {
            if (m.change == null) {
                continue;
            }
            for (CodeModel.Method c : m.callers) {
                if (c.change == null) {
                    String key = c.owner.file.module + "\n" + m.owner.file.module;
                    Integer n = counts.get(key);
                    counts.put(key, n == null ? 1 : n + 1);
                }
            }
        }
        List<Map.Entry<String, Integer>> links = new ArrayList<Map.Entry<String, Integer>>(counts.entrySet());
        Collections.sort(links, (a, b) -> b.getValue().compareTo(a.getValue()));
        w.beginObject();
        w.name("links").beginArray();
        for (Map.Entry<String, Integer> e : links) {
            int nl = e.getKey().indexOf('\n');
            w.beginArray().value(e.getKey().substring(0, nl)).value(e.getKey().substring(nl + 1))
                    .value(e.getValue()).endArray();
        }
        w.endArray();
        w.endObject();
    }

    private void search(Json.Writer w, String text) {
        String needle = asciiLower(text);
        w.beginObject();
        w.name("types").beginArray();
        int n = 0;
        for (CodeModel.Type t : model.types) {
            if (n < SEARCH_LIMIT && asciiLower(t.qualifiedName).contains(needle)) {
                typeRef(w, t);
                n++;
            }
        }
        w.endArray();
        w.name("methods").beginArray();
        n = 0;
        for (CodeModel.Method m : model.methods) {
            if (n < SEARCH_LIMIT && asciiLower(m.name).contains(needle)) {
                methodRef(w, m);
                n++;
            }
        }
        w.endArray();
        w.endObject();
    }

    /// Lower case for identifiers: folded by hand because `String.toLowerCase` depends on
    /// the default locale.
    static String asciiLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c);
        }
        return sb.toString();
    }
}
