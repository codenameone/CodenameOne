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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The reviewer's questions about a branch: what its commits are, what it amounts to, and
/// why a class changed. Every answer honours the commit focused with `commit`.
///
/// - `commits`: the branch's commits, newest first.
/// - `commit SHA|uncommitted|all`: focuses one commit, or the whole branch again.
/// - `prsummary`: totals, change per module and file, the commits, and the hotspots.
/// - `why QNAME`: the commits that touched a top-level class and the comments they added,
///   per changed method.
final class ReviewQueries {
    private static final int HOTSPOTS = 12;

    private final CodeModel model;
    private final Commits commits;

    ReviewQueries(CodeModel model) {
        this.model = model;
        this.commits = model.commits;
    }

    String answer(String req) {
        StringBuilder sb = new StringBuilder(4096);
        Json.Writer w = new Json.Writer(sb);
        if ("commits".equals(req)) {
            w.beginObject();
            focus(w);
            commitList(w);
            w.endObject();
        } else if (req.startsWith("commit ")) {
            String id = req.substring(7).trim();
            if ("all".equals(id) || "-".equals(id)) {
                commits.focus(null);
            } else {
                String sha = commits.resolve(id);
                if (sha == null) {
                    return ModelQueries.error("no commit " + id + " on this branch");
                }
                commits.focus(sha);
            }
            w.beginObject();
            focus(w);
            w.endObject();
        } else if ("prsummary".equals(req)) {
            summary(w);
        } else {
            why(w, req.substring(4).trim());
        }
        return sb.toString();
    }

    private void focus(Json.Writer w) {
        Commits.Info f = commits.get(commits.focus());
        w.name("focus");
        if (f == null) {
            w.value("");
        } else {
            ref(w, f);
        }
    }

    static String shortSha(String sha) {
        return Commits.UNCOMMITTED.equals(sha) ? "working tree" : sha.substring(0, Math.min(8, sha.length()));
    }

    static void ref(Json.Writer w, Commits.Info c) {
        w.beginObject().name("sha").value(c.sha).name("short").value(shortSha(c.sha)).name("s").value(c.subject)
                .name("b").value(c.body).name("t").value(c.time).name("au").value(c.author)
                .name("a").value(c.added).name("d").value(c.deleted).name("files").value(c.files.size()).endObject();
    }

    private void commitList(Json.Writer w) {
        w.name("commits").beginArray();
        for (Commits.Info c : commits.all()) {
            ref(w, c);
        }
        w.endArray();
    }

    // ------------------------------------------------------------------ prsummary

    private void summary(Json.Writer w) {
        Commits.Info f = commits.get(commits.focus());
        w.beginObject();
        focus(w);
        commitList(w);
        if (model.git != null) {
            w.name("base").value(model.git.base).name("branch").value(model.git.branch);
        }
        // file -> {added, deleted}: the commit's own numbers when one is focused.
        Map<CodeModel.SourceFile, int[]> files = new LinkedHashMap<CodeModel.SourceFile, int[]>();
        for (CodeModel.SourceFile sf : model.files) {
            if (f != null) {
                int[] ad = f.perFile.get(sf.path);
                // change is null for an approved file while approved changes are hidden,
                // as the method counts below already respect.
                if (ad != null && sf.change != null) {
                    files.put(sf, ad);
                }
            } else if (sf.change != null) {
                files.put(sf, new int[]{sf.added, sf.deleted});
            }
        }
        int added = 0;
        int deleted = 0;
        Map<String, int[]> modules = new LinkedHashMap<String, int[]>();
        for (Map.Entry<CodeModel.SourceFile, int[]> e : files.entrySet()) {
            added += e.getValue()[0];
            deleted += e.getValue()[1];
            String mod = e.getKey().module.length() == 0 ? "(root)" : e.getKey().module;
            int[] m = modules.get(mod);
            if (m == null) {
                m = new int[3];
                modules.put(mod, m);
            }
            m[0] += e.getValue()[0];
            m[1] += e.getValue()[1];
            m[2]++;
        }
        int methodsNew = 0;
        int methodsChanged = 0;
        int typesNew = 0;
        int typesChanged = 0;
        List<Object[]> hot = new ArrayList<Object[]>();
        for (CodeModel.Method m : model.methods) {
            if (m.change == null) {
                continue;
            }
            if ("A".equals(m.change)) {
                methodsNew++;
            } else {
                methodsChanged++;
            }
            int own = 0;
            for (int i = m.line; i <= m.endLine; i++) {
                String sha = commits.at(m.owner.file.path, i);
                if (sha != null && (f == null || f.sha.equals(sha))) {
                    own++;
                }
            }
            hot.add(new Object[]{m, own});
        }
        for (CodeModel.Type t : model.types) {
            if ("A".equals(t.change)) {
                typesNew++;
            } else if (t.change != null) {
                typesChanged++;
            }
        }
        w.name("totals").beginObject().name("files").value(files.size()).name("added").value(added)
                .name("deleted").value(deleted).name("methodsNew").value(methodsNew)
                .name("methodsChanged").value(methodsChanged).name("typesNew").value(typesNew)
                .name("typesChanged").value(typesChanged).name("commits").value(commits.all().size()).endObject();
        w.name("modules").beginArray();
        for (Map.Entry<String, int[]> e : modules.entrySet()) {
            w.beginObject().name("n").value(e.getKey()).name("a").value(e.getValue()[0])
                    .name("d").value(e.getValue()[1]).name("files").value(e.getValue()[2]).endObject();
        }
        w.endArray();
        List<Map.Entry<CodeModel.SourceFile, int[]>> fl = new ArrayList<Map.Entry<CodeModel.SourceFile, int[]>>(
                files.entrySet());
        Collections.sort(fl, (a, b) -> (b.getValue()[0] + b.getValue()[1]) - (a.getValue()[0] + a.getValue()[1]));
        w.name("files").beginArray();
        for (Map.Entry<CodeModel.SourceFile, int[]> e : fl) {
            CodeModel.SourceFile sf = e.getKey();
            w.beginObject().name("p").value(sf.path).name("mod").value(sf.module).name("pkg").value(sf.pkg)
                    .name("ch").value(sf.change == null ? "M" : sf.change).name("a").value(e.getValue()[0])
                    .name("d").value(e.getValue()[1]).endObject();
        }
        w.endArray();
        Collections.sort(hot, (a, b) -> (Integer) b[1] - (Integer) a[1]);
        w.name("hotspots").beginArray();
        for (int i = 0; i < hot.size() && i < HOTSPOTS; i++) {
            CodeModel.Method m = (CodeModel.Method) hot.get(i)[0];
            w.beginObject().name("id").value(m.id).name("n").value(m.name).name("on").value(m.owner.name)
                    .name("q").value(ChangeQueries.top(m.owner).qualifiedName).name("p").value(m.owner.file.path)
                    .name("ch").value(m.change).name("lines").value((Integer) hot.get(i)[1])
                    .name("callers").value(m.callers.size()).endObject();
        }
        w.endArray();
        w.endObject();
    }

    // ------------------------------------------------------------------ why

    private void why(Json.Writer w, String qname) {
        CodeModel.Type type = null;
        for (CodeModel.Type t : model.types) {
            if (t.qualifiedName.equals(qname)) {
                type = t;
            }
        }
        if (type == null) {
            w.beginObject().name("error").value("no class " + qname).endObject();
            return;
        }
        String path = type.file.path;
        w.beginObject();
        w.name("q").value(qname).name("p").value(path);
        w.name("commits").beginArray();
        for (String sha : commits.in(path, type.line, type.endLine)) {
            if (commits.focus() == null || commits.focus().equals(sha)) {
                ref(w, commits.get(sha));
            }
        }
        w.endArray();
        comments(w, path, type.line, type.endLine);
        w.name("methods").beginArray();
        List<CodeModel.Method> ms = new ArrayList<CodeModel.Method>();
        collect(type, ms);
        for (CodeModel.Method m : ms) {
            if (m.change == null) {
                continue;
            }
            w.beginObject().name("id").value(m.id).name("n").value(m.name).name("on").value(m.owner.name)
                    .name("ch").value(m.change).name("sig").value(m.signature())
                    .name("k").value(Approvals.key(m))
                    .name("h").value(model.approvals == null ? "" : model.approvals.fingerprint(m))
                    .name("l").value(m.line)
                    .name("e").value(m.endLine);
            w.name("commits").beginArray();
            for (String sha : commits.in(path, m.line, m.endLine)) {
                if (commits.focus() == null || commits.focus().equals(sha)) {
                    w.value(sha);
                }
            }
            w.endArray();
            // The doc comment right above the method, when the branch wrote it.
            comments(w, path, commits.docStart(path, m.line), m.endLine);
            w.endObject();
        }
        w.endArray();
        w.endObject();
    }

    private static void collect(CodeModel.Type t, List<CodeModel.Method> out) {
        out.addAll(t.methods);
        for (CodeModel.Type n : t.nested) {
            collect(n, out);
        }
    }

    private void comments(Json.Writer w, String path, int from, int to) {
        w.name("comments").beginArray();
        for (Object[] c : commits.addedComments(path, from, to)) {
            w.beginObject().name("l").value((Integer) c[0]).name("text").value((String) c[1])
                    .name("c").value((String) c[2]).endObject();
        }
        w.endArray();
    }
}
