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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// An indexed tree that answers requests: the line protocol of `CodeModelCLI serve`,
/// callable in process. Each answer is one JSON document; a request that fails answers
/// an object with an `error` member instead of throwing.
///
/// The requests are `summary`, `packages [MODULE]`, `package NAME`, `type NAME|ID`,
/// `method ID|Type#name`, `callgraph ID [DEPTH]`, `diff`, `search TEXT`, `flow LINE PATH`,
/// `flowdiff ID`, `filediff PATH`, `filediffsince COMMIT PATH` (against that commit and not the
/// base, which there need not be), `highlights`, `history [WEEKS]` and `reload [REF|-]` (index again
/// against another base, or with `-` against none). A path is relative to the root; that of `flow`
/// can be absolute.
///
/// A session is not thread safe; callers ask one question at a time.
public final class CodeModelSession {
    private final String root;
    private final int depth;
    private final boolean tests;
    private final List<String> excludes;
    private String base;
    private CodeModel model;
    private ModelQueries queries;
    private Progress progress;
    /// The approvals hidden from every answer, key to fingerprint; kept across reloads.
    private Map<String, String> hidden = new HashMap<String, String>();

    private CodeModelSession(String root, String base, int depth, boolean tests, List<String> excludes) {
        this.root = root;
        this.base = base;
        this.depth = depth;
        this.tests = tests;
        this.excludes = new ArrayList<String>(excludes);
    }

    /// Indexes `root`, and with a non-null `base` marks what changed since the merge base
    /// with it, test sources included.
    public static CodeModelSession open(String root, String base) throws IOException {
        return open(root, base, Impact.DEFAULT_DEPTH, true, new ArrayList<String>());
    }

    /// As `open(String, String)`, with the impact depth, whether test sources count, and
    /// path prefixes to leave out.
    public static CodeModelSession open(String root, String base, int depth, boolean tests, List<String> excludes)
            throws IOException {
        return open(root, base, depth, tests, excludes, null);
    }

    /// As the five-argument `open`, reporting each indexing phase to `progress` (may be null),
    /// which is also told about every later `reload`.
    public static CodeModelSession open(String root, String base, int depth, boolean tests, List<String> excludes,
                                        Progress progress) throws IOException {
        CodeModelSession s = new CodeModelSession(root, base, depth, tests, excludes);
        s.progress = progress;
        s.index();
        return s;
    }

    private void index() throws IOException {
        ProjectScanner scanner = new ProjectScanner(new File(root)).includeTests(tests).progress(progress);
        for (String e : excludes) {
            scanner.exclude(e);
        }
        CodeModel m = scanner.scan();
        if (base != null) {
            report("Comparing with " + base);
            new GitChanges(m).apply(base);
            report("Tracing the impact of the changes");
            Impact.compute(m, depth);
            report("Reading the commits");
            m.commits = new Commits(m, new File(root));
            m.approvals = new Approvals(m);
            if (!hidden.isEmpty()) {
                m.approvals.apply(hidden, depth);
            }
        }
        model = m;
        queries = new ModelQueries(m);
    }

    private void report(String phase) {
        if (progress != null) {
            progress.progress(phase, 0, 0);
        }
    }

    /// The model as indexed, for tests in this package.
    CodeModel model() {
        return model;
    }

    /// The indexed root, as given.
    public String getRoot() {
        return root;
    }

    /// The revision changes are measured against, or null.
    public String getBase() {
        return base;
    }

    /// The whole model, `CodeModel.toJson`'s format.
    public String toJson() {
        return model.toJson();
    }

    /// Answers one request.
    public String ask(String request) {
        String req = request.trim();
        try {
            if (req.startsWith("filediff ")) {
                return FileDiff.of(model, req.substring(9).trim());
            }
            if (req.startsWith("filediffsince ")) {
                String[] arg = req.substring(14).trim().split(" ", 2);
                return arg.length < 2 ? ModelQueries.error("usage: filediffsince COMMIT PATH")
                        : FileDiff.of(model, arg[1].trim(), arg[0]);
            }
            if (req.startsWith("flowdiff ")) {
                return flowDiff(req.substring(9).trim());
            }
            if (req.startsWith("flow ")) {
                return flow(req.substring(5).trim());
            }
            if ("history".equals(req) || req.startsWith("history ")) {
                int weeks = req.length() > 8 ? parseInt(req.substring(8), 26) : 26;
                return History.churn(new File(root), weeks < 1 ? 26 : Math.min(weeks, 520));
            }
            if ("hide".equals(req) || req.startsWith("hide ")) {
                return hide(req.substring(4).trim());
            }
            if ("highlights".equals(req)) {
                return new Highlights(model).answer();
            }
            if (model.commits != null && ("commits".equals(req) || "prsummary".equals(req)
                    || req.startsWith("commit ") || req.startsWith("why "))) {
                return new ReviewQueries(model).answer(req);
            }
            if ("reload".equals(req) || req.startsWith("reload ")) {
                String arg = req.length() > 7 ? req.substring(7).trim() : "";
                String previous = base;
                if (arg.length() > 0) {
                    base = "-".equals(arg) ? null : arg;
                }
                try {
                    index();
                } catch (IOException | RuntimeException e) {
                    // A ref that does not resolve leaves the session on the base it had.
                    base = previous; // NOPMD RestoreOutsideFinally - inside the catch, which throws on
                    throw e;
                }
                return queries.answer("summary");
            }
            return queries.answer(req);
        } catch (IOException | RuntimeException e) {
            return ModelQueries.error(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /// `hide KEY=FINGERPRINT|KEY=FINGERPRINT...`: treats those approved items as unchanged
    /// in every later answer while they still match; a bare `hide` shows everything again.
    private String hide(String arg) {
        if (model.approvals == null) {
            return ModelQueries.error("the model was indexed without a base revision");
        }
        Map<String, String> next = new HashMap<String, String>();
        for (String pair : arg.split("\\|")) {
            int eq = pair.lastIndexOf('=');
            if (eq > 0) {
                next.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        hidden = next;
        model.approvals.apply(hidden, depth);
        return queries.answer("summary");
    }

    private String flow(String arg) throws IOException {
        int sp = arg.indexOf(' ');
        if (sp < 0) {
            return ModelQueries.error("usage: flow LINE PATH");
        }
        int line = parseInt(arg.substring(0, sp), -1);
        File f = new File(arg.substring(sp + 1).trim());
        if (!f.isAbsolute()) {
            f = new File(model.root, f.getPath());
        }
        String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        FlowNode flow = SourceOutliner.flow(f.getPath(), text, line);
        if (flow == null) {
            return ModelQueries.error("no method is declared on line " + line + " of " + f.getPath());
        }
        StringBuilder sb = new StringBuilder();
        flow.toJson(new Json.Writer(sb));
        return sb.toString();
    }

    /// The flow chart of method `id` as the base revision had it (`before`, absent for a new
    /// method) and as it is now (`after`), so a reviewer sees the logic change.
    private String flowDiff(String id) throws IOException {
        CodeModel.Method m = queries.findMethod(id);
        if (m == null) {
            return ModelQueries.error("no method " + id);
        }
        String path = m.owner.file.path;
        File root = new File(model.root);
        String now = new String(Files.readAllBytes(new File(root, path).toPath()), StandardCharsets.UTF_8);
        FlowNode after = SourceOutliner.flow(path, now, m.line);
        FlowNode before = null;
        int oldLine = 0;
        int oldEnd = 0;
        String old = null;
        if (model.git != null && !"A".equals(m.change)) {
            old = model.baseText.get(path);
            if (old == null) {
                try {
                    old = Git.run(root, "show", model.git.mergeBase + ":./" + path);
                } catch (IOException e) {
                    old = null;
                }
            }
            if (old != null) {
                CodeModel was = new CodeModel(model.root);
                ModelBuilder.add(was, was.addFile(path, "java"), old);
                // The old body this method continues, which is another signature's when the
                // body moved (GitChanges.followMovedBodies); a delegate it left behind has none.
                String key = m.oldKey != null ? m.oldKey
                        : m.bodyMovedTo != null ? null : m.owner.qualifiedName + "#" + m.signature();
                for (CodeModel.Method o : key == null ? new ArrayList<CodeModel.Method>() : was.methods) {
                    if (key.equals(o.owner.qualifiedName + "#" + o.signature())) {
                        oldLine = o.line;
                        oldEnd = o.endLine;
                        before = SourceOutliner.flow(path, old, o.line);
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb);
        w.beginObject();
        w.name("path").value(path);
        w.name("ch").value(m.change == null ? "" : m.change);
        w.name("line").value(m.line);
        w.name("end").value(m.endLine);
        w.name("oldLine").value(oldLine);
        notes(w, "notes", path, now.split("\r?\n", -1), m.line, m.endLine, true);
        if (old != null && oldLine > 0) {
            notes(w, "oldNotes", path, old.split("\r?\n", -1), oldLine, oldEnd, false);
        }
        if (model.commits != null) {
            w.name("commits").beginArray();
            for (String sha : model.commits.in(path, m.line, m.endLine)) {
                Commits.Info c = model.commits.get(sha);
                if (c != null) {
                    w.beginObject();
                    w.name("sha").value(sha.length() > 10 ? sha.substring(0, 10) : sha);
                    w.name("subject").value(c.subject);
                    String body = c.body == null ? "" : c.body.trim();
                    w.name("body").value(body.length() > 600 ? body.substring(0, 597) + "..." : body);
                    w.endObject();
                }
            }
            w.endArray();
        }
        sb.append(",\"after\":");
        writeFlow(sb, after);
        sb.append(",\"before\":");
        writeFlow(sb, before);
        sb.append('}');
        return sb.toString();
    }

    /// Per code line of `from..to`: the comment that explains it and, on the new side, the
    /// branch commit that wrote it, so a flow chart can say why a step is there or was removed.
    private void notes(Json.Writer w, String name, String path, String[] text, int from, int to, boolean now) {
        w.name(name).beginArray();
        for (int line = Math.max(1, from); line <= to && line <= text.length; line++) {
            String code = text[line - 1].trim();
            if (code.length() == 0 || code.startsWith("//") || code.startsWith("*") || code.startsWith("/*")) {
                continue;
            }
            String comment = Commits.commentIn(text, line);
            String sha = now && model.commits != null ? model.commits.at(path, line) : null;
            Commits.Info c = sha == null ? null : model.commits.get(sha);
            if (comment == null && c == null) {
                continue;
            }
            w.beginObject();
            w.name("line").value(line);
            if (comment != null) {
                w.name("comment").value(comment);
            }
            if (c != null) {
                w.name("subject").value(c.subject);
            }
            w.endObject();
        }
        w.endArray();
    }

    private static void writeFlow(StringBuilder sb, FlowNode f) {
        if (f == null) {
            sb.append("null");
        } else {
            f.toJson(new Json.Writer(sb));
        }
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
