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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Marks what a branch changed, relative to a base revision, on a `CodeModel`.
///
/// The comparison is between the merge base of `base` and `HEAD` and the **working
/// tree**, so uncommitted and untracked work is reviewed too, and the base's own later
/// commits are not mistaken for the branch's. Every changed file is marked with its
/// changed line ranges; a type or member whose lines intersect them is `M`odified, one
/// the base did not declare is `A`dded, and one the base declared that is gone is
/// recorded in `CodeModel.removed`.
final class GitChanges {
    private final CodeModel model;
    private final File root;
    /// The model root relative to the git root, `""` or ending in `/`.
    private String prefix = "";

    GitChanges(CodeModel model) {
        this.model = model;
        this.root = new File(model.root);
    }

    void apply(String base) throws IOException {
        String top = git("rev-parse", "--show-toplevel").trim();
        String rel = new File(top).getCanonicalFile().toURI().relativize(root.getCanonicalFile().toURI()).getPath();
        prefix = rel;
        CodeModel.GitInfo info = new CodeModel.GitInfo();
        info.base = base;
        info.mergeBase = git("merge-base", base, "HEAD").trim();
        info.head = git("rev-parse", "HEAD").trim();
        info.branch = git("rev-parse", "--abbrev-ref", "HEAD").trim();
        for (String l : lines(git("log", "--format=%h %s", info.mergeBase + "..HEAD"))) {
            info.commits.add(l);
        }
        info.prefix = prefix;
        model.git = info;

        Map<String, String> renamedFrom = info.renamedFrom;
        Set<String> deleted = new HashSet<String>();
        for (String l : lines(git("diff", "--name-status", "-M", info.mergeBase, "--", "."))) {
            String[] parts = l.split("\t");
            if (parts.length < 2) {
                continue;
            }
            char status = parts[0].charAt(0);
            if (status == 'D') {
                deleted.add(parts[1]);
            } else if (status == 'R' && parts.length >= 3) {
                renamedFrom.put(parts[2], parts[1]);
            }
        }
        parseDiff(git("diff", "-U0", "--no-color", "-M", info.mergeBase, "--", "."));
        // A rename with no edit has no hunks, so parseDiff never saw it; it is still a change.
        for (String newPath : renamedFrom.keySet()) {
            CodeModel.SourceFile f = model.filesByPath.get(toModelPath(newPath));
            if (f != null && f.change == null) {
                f.change = "M";
            }
        }
        for (String l : lines(git("ls-files", "--full-name", "--others", "--exclude-standard", "--", "."))) {
            CodeModel.SourceFile f = model.filesByPath.get(toModelPath(l));
            if (f != null) {
                f.change = "A";
                f.added = f.lines;
                f.changedRanges.add(new int[]{1, Math.max(1, f.lines)});
            }
        }
        for (CodeModel.SourceFile f : model.files) {
            if (f.change != null) {
                markMembers(f, renamedFrom.get(gitPath(f.path)), info.mergeBase);
            }
        }
        for (String d : deleted) {
            String mp = toModelPath(d);
            if (mp != null && "java".equals(ProjectScanner.languageOf(mp))) {
                recordAllRemoved(d, info.mergeBase, mp);
            }
        }
    }

    private String gitPath(String modelPath) {
        return prefix + modelPath;
    }

    /// A git path as a model path, or null when it is outside the model root.
    private String toModelPath(String gitPath) {
        return gitPath.startsWith(prefix) ? gitPath.substring(prefix.length()) : null;
    }

    /// The path of a `---` or `+++` header line. Git ends the line with a TAB when the
    /// path holds a space, so a project under "My App" would otherwise match no file.
    static String headerPath(String line) {
        String p = line.substring(4);
        return p.endsWith("\t") ? p.substring(0, p.length() - 1) : p;
    }

    private void parseDiff(String diff) {
        CodeModel.SourceFile current = null;
        for (String l : lines(diff)) {
            if (l.startsWith("+++ ")) {
                String p = headerPath(l);
                current = p.startsWith("b/") ? model.filesByPath.get(toModelPath(p.substring(2))) : null;
                if (current != null && current.change == null) {
                    current.change = "M";
                }
            } else if (l.startsWith("@@") && current != null) {
                // @@ -a,b +c,d @@
                int plus = l.indexOf('+', 2);
                int end = l.indexOf(' ', plus);
                int minus = l.indexOf('-', 2);
                int[] oldR = range(l.substring(minus + 1, l.indexOf(' ', minus)));
                int[] newR = range(l.substring(plus + 1, end < 0 ? l.length() : end));
                current.deleted += oldR[1];
                current.added += newR[1];
                current.hunks.add(new int[]{oldR[0], oldR[1], newR[0], newR[1]});
                if (newR[1] > 0) {
                    current.changedRanges.add(new int[]{newR[0], newR[0] + newR[1] - 1});
                } else {
                    // A pure deletion: mark the line it happened after, so the member that
                    // lost lines still reads as modified.
                    current.changedRanges.add(new int[]{Math.max(1, newR[0]), Math.max(1, newR[0])});
                }
            }
        }
        // A file the base did not have: its "---" header names /dev/null.
        String last = null;
        for (String l : lines(diff)) {
            if (l.startsWith("--- ")) {
                last = headerPath(l);
            } else if (l.startsWith("+++ b/") && "/dev/null".equals(last)) {
                CodeModel.SourceFile f = model.filesByPath.get(toModelPath(headerPath(l).substring(2)));
                if (f != null) {
                    f.change = "A";
                }
            }
        }
    }

    private static int[] range(String spec) {
        int comma = spec.indexOf(',');
        if (comma < 0) {
            return new int[]{Integer.parseInt(spec), 1};
        }
        return new int[]{Integer.parseInt(spec.substring(0, comma)), Integer.parseInt(spec.substring(comma + 1))};
    }

    private void markMembers(CodeModel.SourceFile f, String oldPath, String mergeBase) throws IOException {
        boolean added = "A".equals(f.change);
        CodeModel old = null;
        if (!added && "java".equals(f.language)) {
            old = outlineAt(mergeBase, oldPath != null ? oldPath : gitPath(f.path), f.path);
        }
        Set<String> oldTypes = new HashSet<String>();
        Set<String> oldMethods = new HashSet<String>();
        Map<String, CodeModel.Method> oldByKey = new HashMap<String, CodeModel.Method>();
        if (old != null) {
            for (CodeModel.Type t : old.types) {
                oldTypes.add(t.qualifiedName);
            }
            for (CodeModel.Method m : old.methods) {
                oldMethods.add(m.owner.qualifiedName + "#" + m.signature());
                oldByKey.put(m.owner.qualifiedName + "#" + m.signature(), m);
            }
        }
        Set<String> newTypes = new HashSet<String>();
        Set<String> newMethods = new HashSet<String>();
        for (CodeModel.Type t : f.types) {
            newTypes.add(t.qualifiedName);
            if (added || old != null && !oldTypes.contains(t.qualifiedName)) {
                t.change = "A";
            }
            for (CodeModel.Method m : t.methods) {
                String key = t.qualifiedName + "#" + m.signature();
                newMethods.add(key);
                if (added || old != null && !oldMethods.contains(key)) {
                    m.change = "A";
                } else if (f.touches(m.line, m.endLine)) {
                    m.change = "M";
                    CodeModel.Method was = oldByKey.get(key);
                    if (was != null) {
                        inherit(m, was, key);
                    }
                }
                if (m.change != null && t.change == null) {
                    t.change = "M";
                }
            }
            if (t.change == null && f.touches(t.line, t.endLine)) {
                t.change = "M";
            }
        }
        if (old != null) {
            followMovedBodies(f, oldByKey);
        }
        for (CodeModel.NativeFunction n : model.natives) {
            if (n.file == f) {
                if (added) {
                    n.change = "A";
                } else if (f.touches(n.line, n.endLine)) {
                    n.change = "M";
                }
            }
        }
        if (old != null) {
            for (CodeModel.Type t : old.types) {
                if (!newTypes.contains(t.qualifiedName)) {
                    model.removed.add(new CodeModel.Removed("type", t.qualifiedName, t.name, f.path, t.line));
                }
            }
            for (CodeModel.Method m : old.methods) {
                String key = m.owner.qualifiedName + "#" + m.signature();
                if (!newMethods.contains(key) && newTypes.contains(m.owner.qualifiedName)) {
                    model.removed.add(new CodeModel.Removed("method", m.owner.qualifiedName, m.signature(), f.path,
                            m.line));
                }
            }
        }
    }

    private static void inherit(CodeModel.Method m, CodeModel.Method was, String key) {
        m.oldLine = was.line;
        m.oldKey = key;
        m.oldComplexity = was.complexity;
        m.oldCalls = new LinkedHashSet<String>();
        for (CodeModel.Call c : was.rawCalls) {
            m.oldCalls.add(c.name);
        }
    }

    /// Pairs a changed method with the method its old body really lives in now. Matching by
    /// signature alone reads `void f() { body }` turned into `void f() { f(true); }` plus a new
    /// `void f(boolean b) { body' }` as the whole body deleted from `f()` and an unrelated new
    /// method, although the diff only inserted a few lines. The `-U0` hunks say where each
    /// surviving line of the old body went; when most of them landed in another method, and
    /// more of them than stayed, that method is the old one's continuation: it is compared
    /// against the old body, and `f()` is read as the new delegate it is.
    private static void followMovedBodies(CodeModel.SourceFile f, Map<String, CodeModel.Method> oldByKey) {
        List<CodeModel.Method> now = new ArrayList<CodeModel.Method>();
        for (CodeModel.Type t : f.types) {
            now.addAll(t.methods);
        }
        for (CodeModel.Method m : now) {
            if (!"M".equals(m.change) || m.oldKey == null || m.bodyMovedTo != null) {
                continue;
            }
            CodeModel.Method was = oldByKey.get(m.oldKey);
            // The declaration and closing lines are excluded: they are what a split rewrites.
            int total = 0;
            int stayed = 0;
            Map<CodeModel.Method, Integer> landed = new HashMap<CodeModel.Method, Integer>();
            for (int l = was.line + 1; l < was.endLine; l++) {
                total++;
                int n = f.newLineOf(l);
                if (n == 0) {
                    continue;
                }
                if (n >= m.line && n <= m.endLine) {
                    stayed++;
                    continue;
                }
                for (CodeModel.Method o : now) {
                    if (o.owner == m.owner && n > o.line && n < o.endLine) {
                        Integer c = landed.get(o);
                        landed.put(o, c == null ? 1 : c + 1);
                    }
                }
            }
            CodeModel.Method best = null;
            int most = 0;
            for (Map.Entry<CodeModel.Method, Integer> e : landed.entrySet()) {
                CodeModel.Method o = e.getKey();
                // Only a method no longer paired with a body of its own can take this one.
                // A delegate already left behind has given its body away and takes no other.
                boolean free = o.bodyMovedTo == null
                        && ("A".equals(o.change) || "M".equals(o.change) && o.oldKey == null);
                if (free && e.getValue() > most) {
                    best = e.getKey();
                    most = e.getValue();
                }
            }
            if (best == null || most <= stayed || 2 * most < total || !calls(m, best)) {
                continue;
            }
            best.change = "M";
            inherit(best, was, m.oldKey);
            m.bodyMovedTo = best;
            m.oldLine = 0;
            m.oldKey = null;
            m.oldComplexity = 0;
            // Every call the delegate makes is new; it dropped nothing, its body moved.
            m.oldCalls = new LinkedHashSet<String>();
        }
    }

    /// Whether `m` calls `target` by name: line positions alone can hand a rewritten
    /// method's old lines to a new neighbour that merely shares statements with it, and
    /// "now delegates to" is a claim only a real call backs.
    private static boolean calls(CodeModel.Method m, CodeModel.Method target) {
        for (CodeModel.Call c : m.rawCalls) {
            if (c.creation || !c.name.equals(target.name)) {
                continue;
            }
            int n = target.paramTypes.size();
            // A varargs target takes any count from n - 1 up; the outline may spell the last
            // parameter either way. Same-arity overloads cannot be told apart without types,
            // and the line evidence has already picked the target, so they are accepted.
            String last = n == 0 ? "" : target.paramTypes.get(n - 1);
            boolean varargs = last.endsWith("...") || last.endsWith("[]");
            if (c.argCount == n || varargs && c.argCount >= n - 1) {
                return true;
            }
        }
        return false;
    }

    private void recordAllRemoved(String gitPath, String mergeBase, String modelPath) throws IOException {
        CodeModel old = outlineAt(mergeBase, gitPath, modelPath);
        if (old == null) {
            return;
        }
        for (CodeModel.Type t : old.types) {
            model.removed.add(new CodeModel.Removed("type", t.qualifiedName, t.name, modelPath, t.line));
        }
    }

    /// The outline of a file as it was at `rev`, or null when it did not exist there.
    private CodeModel outlineAt(String rev, String gitPath, String modelPath) throws IOException {
        String text;
        try {
            text = git("show", rev + ":" + gitPath);
        } catch (IOException e) {
            return null;
        }
        model.baseText.put(modelPath, text);
        CodeModel old = new CodeModel(model.root);
        CodeModel.SourceFile sf = old.addFile(modelPath, "java");
        ModelBuilder.add(old, sf, text);
        return old;
    }

    private static List<String> lines(String s) {
        return Git.lines(s, '\n');
    }

    /// Runs git with paths printed unquoted, so a path with non-ASCII characters
    /// matches the model's spelling of it.
    private String git(String... args) throws IOException {
        String[] all = new String[args.length + 2];
        all[0] = "-c";
        all[1] = "core.quotePath=false";
        System.arraycopy(args, 0, all, 2, args.length);
        return Git.run(root, all);
    }
}
