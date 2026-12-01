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
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Which commit of the branch wrote each line: the material of "why did this change".
///
/// One primitive answers every question: `git blame` of the working tree, so uncommitted
/// edits appear too, lazily per file and cached, keeping only the commits of
/// `mergeBase..HEAD`. A line older than the branch answers null; an uncommitted line answers [#UNCOMMITTED], which is listed
/// as a commit of its own ("Uncommitted changes") because that is what a branch in progress
/// has. From it come the commit of a call, the commits of a method, the comments the
/// branch added, and the commit filter ([#focus]).
///
/// Deletions are not on HEAD, so blame cannot place them: a removed method or call belongs
/// to the whole range and is shown only when no commit is focused, never guessed at.
final class Commits {
    /// The id git gives a line that is not committed.
    static final String UNCOMMITTED = "0000000000000000000000000000000000000000";

    /// One commit of the branch.
    static final class Info {
        final String sha;
        final long time;
        final String author;
        final String subject;
        final String body;
        int added;
        int deleted;
        final List<String> files = new ArrayList<String>();
        /// Model path to {added, deleted} in this commit.
        final Map<String, int[]> perFile = new LinkedHashMap<String, int[]>();

        Info(String sha, long time, String author, String subject, String body) {
            this.sha = sha;
            this.time = time;
            this.author = author;
            this.subject = subject;
            this.body = body;
        }
    }

    private final CodeModel model;
    private final File root;
    private final String prefix;
    private final Map<String, Info> bySha = new LinkedHashMap<String, Info>();
    private final Map<String, String[]> blames = new HashMap<String, String[]>();
    private final Map<String, String[]> texts = new HashMap<String, String[]>();
    private String focus;
    private Map<Object, String> saved;

    Commits(CodeModel model, File root) throws IOException {
        this.model = model;
        this.root = root;
        this.prefix = Git.run(root, "rev-parse", "--show-prefix").trim();
        String range = model.git.mergeBase + "..HEAD";
        String log = Git.run(root, "-c", "core.quotePath=false", "log", "--numstat", "--no-renames",
                "--format=%x1e%H%x1f%ct%x1f%an%x1f%s%x1f%b%x1f", range, "--", ".");
        for (String rec : log.split("\u001e")) {
            String[] p = rec.split("\u001f", -1);
            if (p.length < 6) {
                continue;
            }
            Info c = new Info(p[0].trim(), parseLong(p[1]), p[2], p[3], trailerless(p[4]));
            numstat(c, p[5]);
            bySha.put(c.sha, c);
        }
        String dirty = Git.run(root, "-c", "core.quotePath=false", "diff", "--numstat", "--no-renames", "HEAD",
                "--", ".");
        Info u = new Info(UNCOMMITTED, System.currentTimeMillis() / 1000, "", "Uncommitted changes",
                "Edits in the working tree that are not committed yet.");
        numstat(u, dirty);
        for (String untracked : Git.lines(Git.run(root, "-c", "core.quotePath=false", "ls-files", "--others",
                "--exclude-standard", "--", "."), '\n')) {
            if (ProjectScanner.languageOf(untracked) != null) {
                int n = lines(strip(untracked)).length;
                u.files.add(strip(untracked));
                u.perFile.put(strip(untracked), new int[]{n, 0});
                u.added += n;
            }
        }
        if (!u.files.isEmpty()) {
            // Newest first, like the log: the working tree is newer than any commit.
            Map<String, Info> all = new LinkedHashMap<String, Info>();
            all.put(UNCOMMITTED, u);
            all.putAll(bySha);
            bySha.clear();
            bySha.putAll(all);
        }
    }

    /// The body without its trailers (co-authors, sign-offs), which say nothing about why.
    private static String trailerless(String body) {
        StringBuilder sb = new StringBuilder();
        for (String l : body.split("\n", -1)) {
            String t = l.trim().toLowerCase(java.util.Locale.ROOT);
            if (!t.startsWith("co-authored-by:") && !t.startsWith("signed-off-by:")) {
                sb.append(l).append('\n');
            }
        }
        return sb.toString().replaceAll("\n{3,}", "\n\n").trim();
    }

    /// The first line of the comment and annotations directly above `line`, or `line`.
    int docStart(String path, int line) {
        String[] t = lines(path);
        int i = line - 1;
        while (i >= 1) {
            String s = t[i - 1].trim();
            if (s.startsWith("//") || s.startsWith("*") || s.startsWith("/*") || s.startsWith("@")) {
                i--;
            } else {
                break;
            }
        }
        return i + 1;
    }

    private void numstat(Info c, String text) {
        for (String l : Git.lines(text, '\n')) {
            String[] parts = l.split("\t");
            if (parts.length < 3 || ProjectScanner.languageOf(parts[2]) == null) {
                continue;
            }
            int a = "-".equals(parts[0]) ? 0 : Integer.parseInt(parts[0]);
            int d = "-".equals(parts[1]) ? 0 : Integer.parseInt(parts[1]);
            c.added += a;
            c.deleted += d;
            c.files.add(strip(parts[2]));
            c.perFile.put(strip(parts[2]), new int[]{a, d});
        }
    }

    private String strip(String gitPath) {
        return gitPath.startsWith(prefix) ? gitPath.substring(prefix.length()) : gitPath;
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /// The branch's commits, newest first, the working tree first of all when it is dirty.
    List<Info> all() {
        return new ArrayList<Info>(bySha.values());
    }

    Info get(String sha) {
        return sha == null ? null : bySha.get(sha);
    }

    /// The commit currently focused, or null for the whole branch.
    String focus() {
        return focus;
    }

    /// Resolves an abbreviated id (or `uncommitted`) to a commit of the branch.
    String resolve(String id) {
        if ("uncommitted".equalsIgnoreCase(id) && bySha.containsKey(UNCOMMITTED)) {
            return UNCOMMITTED;
        }
        for (String sha : bySha.keySet()) {
            if (id.length() >= 4 && sha.startsWith(id)) {
                return sha;
            }
        }
        return null;
    }

    /// The source text of a model path, one entry per line.
    String[] lines(String path) {
        String[] t = texts.get(path);
        if (t == null) {
            try {
                t = new String(Files.readAllBytes(new File(model.root, path).toPath()), StandardCharsets.UTF_8)
                        .split("\r?\n", -1);
            } catch (IOException e) {
                t = new String[0];
            }
            texts.put(path, t);
        }
        return t;
    }

    /// The commit that wrote line `line` (1-based) of `path`, or null when it predates the branch.
    String at(String path, int line) {
        String[] b = blame(path);
        return line >= 1 && line <= b.length ? b[line - 1] : null;
    }

    /// The commits that wrote any line in `from..to` of `path`, newest first.
    List<String> in(String path, int from, int to) {
        Set<String> seen = new HashSet<String>();
        String[] b = blame(path);
        for (int i = Math.max(1, from); i <= to && i <= b.length; i++) {
            if (b[i - 1] != null) {
                seen.add(b[i - 1]);
            }
        }
        List<String> out = new ArrayList<String>();
        for (String sha : bySha.keySet()) {
            if (seen.contains(sha)) {
                out.add(sha);
            }
        }
        return out;
    }

    private String[] blame(String path) {
        String[] b = blames.get(path);
        if (b != null) {
            return b;
        }
        int n = lines(path).length;
        b = new String[n];
        CodeModel.SourceFile f = file(path);
        if (f != null && "A".equals(f.change) && !tracked(path)) {
            // Untracked: every line is the working tree's.
            java.util.Arrays.fill(b, UNCOMMITTED);
        } else if (f != null && f.change != null) {
            try {
                // Not "mergeBase..": a range blames HEAD, and the working tree's edits are
                // exactly what a branch in progress has. Older commits fall out below.
                String out = Git.run(root, "blame", "--line-porcelain", "--", path);
                String sha = null;
                boolean boundary = false;
                int at = 0;
                for (String l : Git.lines(out, '\n')) {
                    if (l.startsWith("\t")) {
                        if (at < n) {
                            b[at] = boundary || sha == null ? null : bySha.containsKey(sha) ? sha : null;
                        }
                        at++;
                    } else if (l.length() > 41 && l.charAt(40) == ' ' && isHex(l, 40)) {
                        sha = l.substring(0, 40);
                        boundary = false;
                    } else if (l.startsWith("boundary")) {
                        boundary = true;
                    }
                }
            } catch (IOException e) {
                // A file git cannot blame keeps no attribution; its change still shows.
                java.util.Arrays.fill(b, null);
            }
        }
        blames.put(path, b);
        return b;
    }

    private boolean tracked(String path) {
        try {
            return Git.run(root, "ls-files", "--", path).trim().length() > 0;
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean isHex(String s, int n) {
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'f')) {
                return false;
            }
        }
        return true;
    }

    private CodeModel.SourceFile file(String path) {
        for (CodeModel.SourceFile f : model.files) {
            if (f.path.equals(path)) {
                return f;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ comments

    /// The comment that explains line `line`: its own end-of-line comment, else the
    /// comment lines directly above it. Null when there is none.
    String commentAt(String path, int line) {
        return commentIn(lines(path), line);
    }

    /// `#commentAt(String, int)` over any text, one entry per line: the base revision's too.
    static String commentIn(String[] t, int line) {
        if (line < 1 || line > t.length) {
            return null;
        }
        String own = t[line - 1];
        int eol = lineComment(own);
        if (eol >= 0) {
            return own.substring(eol + 2).trim();
        }
        List<String> above = new ArrayList<String>();
        for (int i = line - 2; i >= 0 && above.size() < 8; i--) {
            String s = t[i].trim();
            if (s.startsWith("//") || s.startsWith("*") || s.startsWith("/*")) {
                above.add(0, clean(s));
            } else {
                break;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String s : above) {
            if (s.length() > 0) {
                sb.append(sb.length() == 0 ? "" : " ").append(s);
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /// Where the `//` comment of a line starts, outside string and char literals, or -1.
    static int lineComment(String s) {
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '/') {
                return i;
            }
        }
        return -1;
    }

    private static String clean(String s) {
        String r = s;
        while (r.startsWith("/") || r.startsWith("*")) {
            r = r.substring(1);
        }
        if (r.endsWith("*/")) {
            r = r.substring(0, r.length() - 2);
        }
        return r.trim();
    }

    /// The comments the branch wrote inside `from..to` of `path`: runs of comment lines
    /// whose lines the range (or the focused commit) wrote, each `{line, text, commit}`.
    List<Object[]> addedComments(String path, int from, int to) {
        List<Object[]> out = new ArrayList<Object[]>();
        String[] t = lines(path);
        StringBuilder run = null;
        int runLine = 0;
        String runSha = null;
        for (int i = Math.max(1, from); i <= to + 1 && i <= t.length + 1; i++) {
            String s = i <= t.length && i <= to ? t[i - 1].trim() : "";
            String sha = i <= t.length ? at(path, i) : null;
            boolean comment = (s.startsWith("//") || s.startsWith("*") || s.startsWith("/*"))
                    && sha != null && (focus == null || focus.equals(sha));
            if (comment) {
                if (run == null) {
                    run = new StringBuilder();
                    runLine = i;
                    runSha = sha;
                }
                String c = clean(s);
                if (c.length() > 0) {
                    run.append(run.length() == 0 ? "" : " ").append(c);
                }
            } else if (run != null) {
                if (run.length() > 0) {
                    out.add(new Object[]{runLine, run.toString(), runSha});
                }
                run = null;
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ the filter

    /// Narrows the model's change marks to what commit `sha` wrote, or restores the whole
    /// branch with null. A file, class or method stays marked only when that commit wrote
    /// one of its lines; it stays "new" only when that commit wrote all of the branch's
    /// lines in it. A call counts as new only when that commit wrote its line.
    void focus(String sha) {
        restore();
        focus = sha;
        if (sha == null) {
            return;
        }
        saved = new IdentityHashMap<Object, String>();
        for (CodeModel.SourceFile f : model.files) {
            if (f.change == null) {
                continue;
            }
            saved.put(f, f.change);
            boolean any = in(f.path, 1, Integer.MAX_VALUE).contains(sha);
            for (CodeModel.Type t : f.types) {
                mark(t, t.change, f.path, t.line, t.endLine, sha);
                for (CodeModel.Method m : t.methods) {
                    saved.put(m, m.change == null ? "" : m.change);
                    m.change = narrowed(m.change, f.path, m.line, m.endLine, sha);
                    m.focusNewCalls = new HashSet<CodeModel.Method>();
                    for (Map.Entry<CodeModel.Method, Integer> e : m.callLines.entrySet()) {
                        if (sha.equals(at(f.path, e.getValue()))) {
                            m.focusNewCalls.add(e.getKey());
                        }
                    }
                }
            }
            f.change = any ? f.change : null;
        }
    }

    private void mark(CodeModel.Type t, String change, String path, int from, int to, String sha) {
        saved.put(t, change == null ? "" : change);
        t.change = narrowed(change, path, from, to, sha);
    }

    private String narrowed(String change, String path, int from, int to, String sha) {
        if (change == null) {
            return null;
        }
        List<String> c = in(path, from, to);
        if (!c.contains(sha)) {
            return null;
        }
        return "A".equals(change) && c.size() == 1 ? "A" : "M";
    }

    private void restore() {
        if (saved == null) {
            return;
        }
        for (Map.Entry<Object, String> e : saved.entrySet()) {
            String v = e.getValue().length() == 0 ? null : e.getValue();
            Object o = e.getKey();
            if (o instanceof CodeModel.SourceFile) {
                ((CodeModel.SourceFile) o).change = e.getValue();
            } else if (o instanceof CodeModel.Type) {
                ((CodeModel.Type) o).change = v;
            } else if (o instanceof CodeModel.Method) {
                ((CodeModel.Method) o).change = v;
                ((CodeModel.Method) o).focusNewCalls = null;
            }
        }
        saved = null;
    }
}
