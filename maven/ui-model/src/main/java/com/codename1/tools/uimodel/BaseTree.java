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
package com.codename1.tools.uimodel;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The files of the project as a revision had them, written to a directory of their own.
///
/// They come out of a temporary index rather than a `git worktree`: nothing is added to the
/// repository's list of worktrees for a `clean` of the build directory to leave dangling,
/// only the project's own directory is written when it sits inside a larger repository and its
/// build reads nothing else of that, and filters such as Git LFS still apply.
final class BaseTree {
    /// A path that goes up, from the file it is in or from the directory of the build.
    private static final Pattern ABOVE = Pattern.compile("((?:rootDir|multiModuleProjectDirectory)\\}?/)?"
            + "(?<![\\w.])(\\.\\.(?:/[\\w.-]+)*)(?![\\w.])");

    private BaseTree() {
    }

    /// The commit to compare the working tree with: the merge base with `ref`, or without one
    /// with the repository's main branch. On that branch itself, with nothing that was not pushed,
    /// this is `HEAD`, and the comparison is of the uncommitted work.
    ///
    /// A checkout that does not have the main branch, which is what most build servers make,
    /// is an error: compared with `HEAD` it would show no difference, whatever changed.
    static String resolve(File root, String ref) throws IOException {
        requireCommit(root);
        if (ref != null) {
            try {
                return Proc.git(root, "merge-base", ref, "HEAD").trim();
            } catch (IOException e) {
                throw new IOException("git has no common ancestor of HEAD and " + ref + (isShallow(root)
                        ? "; this is a shallow clone, so fetch the history first: git fetch --unshallow"
                        : "; fetch it, or name a branch, tag or commit that exists here"), e);
            }
        }
        // The latest of those there are. A clone keeps the name the main branch had when it was made,
        // and that branch may have been given up for another; and few people update their own main
        // branch before they start from the one on the server.
        String on = Proc.git(root, "rev-parse", "--abbrev-ref", "HEAD").trim();
        String from = null;
        for (String candidate : new String[]{"origin/HEAD", "origin/main", "origin/master", "main", "master"}) {
            // What is on the main branch here and not on the server's yet is a change as well.
            String next = from != null && candidate.equals(on) ? null : since(root, candidate, "HEAD");
            from = from == null || next != null && from.equals(since(root, from, next)) ? next : from;
        }
        if (from != null) {
            return from;
        }
        String branches = Proc.git(root, "for-each-ref", "--format=%(refname:short)", "refs/heads", "refs/remotes")
                .trim();
        boolean detached = "HEAD".equals(on);
        if (isShallow(root) || detached || branches.indexOf('\n') >= 0) {
            throw new IOException("cannot tell which revision this change started from: the main branch is not "
                    + "in this checkout" + (isShallow(root) ? ", which is a shallow clone. Fetch the history first (git "
                    + "fetch --unshallow; on a build server, a full checkout)" : "") + ". Then name the branch the "
                    + "change goes into: cn1.uidiff.base=origin/develop");
        }
        return Proc.git(root, "rev-parse", "HEAD").trim();
    }

    /// Whether `HEAD` comes after a commit, or is that commit.
    static boolean isBehindHead(File root, String sha) {
        return sha.equals(since(root, sha, "HEAD"));
    }

    /// Where two revisions parted, or null when there is no such revision here.
    private static String since(File root, String one, String two) {
        try {
            return Proc.git(root, "merge-base", one, two).trim();
        } catch (IOException none) {
            return null;
        }
    }

    private static void requireCommit(File root) throws IOException {
        try {
            Proc.git(root, "rev-parse", "--git-dir");
        } catch (IOException e) {
            if (String.valueOf(e.getMessage()).contains("not a git repository")) {
                throw new IOException(root + " is not in a git repository, and the screens before the change come from "
                        + "one. Create it with: git init && git add . && git commit -m Start", e);
            }
            throw e;
        }
        try {
            Proc.git(root, "rev-parse", "--verify", "--quiet", "HEAD^{commit}");
        } catch (IOException e) {
            throw new IOException("the git repository of " + root + " has no commit yet, so there is nothing to compare "
                    + "with. Make one with: git add . && git commit -m Start", e);
        }
    }

    private static boolean isShallow(File root) {
        try {
            return "true".equals(Proc.git(root, "rev-parse", "--is-shallow-repository").trim());
        } catch (IOException olderGit) {
            return false;
        }
    }

    /// Whether the project is exactly what `sha` has, so that a comparison with it is of nothing. The
    /// verdicts on an earlier one are no part of what it shows.
    static boolean isUntouched(File root, String sha) throws IOException {
        if (!Proc.git(root, "rev-parse", "HEAD").trim().equals(sha)) {
            return false;
        }
        for (String line : Proc.git(root, "status", "--porcelain", "-z", "--untracked-files=normal", "--",
                ".").split("\0")) {
            if (line.trim().length() > 0 && !line.trim().endsWith("ui-review.jsonl")) {
                return false;
            }
        }
        return true;
    }

    /// The lines `file` had at `sha`; none if it was not there, or is not in the repository.
    static Set<String> lines(File root, String sha, File file) throws IOException {
        Path dir = root.getCanonicalFile().toPath();
        Path path = file.getCanonicalFile().toPath();
        if (!path.startsWith(dir)) {
            return Collections.emptySet();
        }
        try {
            return new HashSet<String>(Arrays.asList(Proc.git(root, "show", sha + ":./"
                    + dir.relativize(path).toString().replace(File.separatorChar, '/')).split("\r?\n")));
        } catch (IOException notThere) {
            return Collections.emptySet();
        }
    }

    /// Writes the project at `sha` under `dir` and returns its root there.
    static File export(File root, String sha, File dir) throws IOException {
        File top = new File(Proc.git(root, "rev-parse", "--show-toplevel").trim());
        String prefix = Proc.git(root, "rev-parse", "--show-prefix").trim();
        List<String[]> own = entries(top, sha, prefix);
        if (own.isEmpty()) {
            throw new IOException("the project is not in git at " + sha.substring(0, 10));
        }
        String scope = needsRepository(root, sha) || readsAbove(root, prefix, sha) || linksAbove(top, prefix, own)
                ? "" : prefix;
        write(top, sha, scope, dir);
        return prefix.length() == 0 ? dir : new File(dir, prefix);
    }

    /// Writes what `scope`, or with an empty one all, of the repository `top` was at `sha` under `dir`,
    /// with its submodules.
    private static void write(File top, String sha, String scope, File dir) throws IOException {
        StringBuilder files = new StringBuilder();
        java.util.Map<String, String> modules = new java.util.LinkedHashMap<String, String>();
        for (String[] entry : entries(top, sha, scope)) {
            if ("commit".equals(entry[1])) {
                modules.put(entry[3], entry[2]);
            } else {
                files.append(entry[3]).append('\0');
            }
        }
        Proc.mkdirs(dir);
        files(top, sha, files.toString(), dir);
        for (java.util.Map.Entry<String, String> m : modules.entrySet()) {
            File at = new File(top, m.getKey());
            if (has(at, m.getValue())) {
                write(at, m.getValue(), "", new File(dir, m.getKey()));
            } else {
                // It may be one the application is not made of, and the build says so if it is.
                System.err.println("ui-diff: the submodule " + m.getKey() + " is not here at "
                        + m.getValue().substring(0, 10) + ", so the base is built without it. If it needs it: "
                        + "git submodule update --init");
            }
        }
    }

    /// What `scope` had at `sha`, each as mode, type, object and path.
    private static List<String[]> entries(File top, String sha, String scope) throws IOException {
        List<String[]> all = new ArrayList<String[]>();
        for (String entry : Proc.git(top, "ls-tree", "-r", "-z", "--full-tree", sha, "--",
                scope.length() == 0 ? "." : scope).split("\0")) {
            int tab = entry.indexOf('\t');
            String[] is = tab < 0 ? new String[0] : entry.substring(0, tab).split(" ");
            if (is.length == 3) {
                all.add(new String[]{is[0], is[1], is[2], entry.substring(tab + 1)});
            }
        }
        return all;
    }

    /// Whether something in the project was a link to elsewhere in the repository, such as styles that several
    /// projects have in common.
    private static boolean linksAbove(File top, String prefix, List<String[]> own) throws IOException {
        for (String[] entry : own) {
            if (prefix.length() > 0 && "120000".equals(entry[0])) {
                Path to = Paths.get(entry[3]).resolveSibling(Proc.git(top, "cat-file", "blob", entry[2])).normalize();
                if (!to.isAbsolute() && !to.startsWith("..") && !to.startsWith(Paths.get(prefix).normalize())) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Whether `module` is a repository of its own that has the commit `sha`. In one that was never
    /// checked out git would answer for the repository around it.
    private static boolean has(File module, String sha) throws IOException {
        if (!new File(module, ".git").exists()) {
            return false;
        }
        try {
            Proc.git(module, "cat-file", "-e", sha + "^{commit}");
            return true;
        } catch (IOException notThere) {
            return false;
        }
    }

    private static void files(File top, String sha, String files, File dir) throws IOException {
        if (files.length() == 0) {
            return;
        }
        File index = new File(dir.getAbsoluteFile().getParentFile(), dir.getName() + ".index");
        try {
            java.util.Map<String, String> env = new java.util.HashMap<String, String>();
            env.put("GIT_INDEX_FILE", index.getAbsolutePath());
            Proc.git(top, env, null, "read-tree", sha);
            // git writes files the way the .gitattributes say, and in the project those can be others by now. It
            // runs in the project all the same, because a filter can be a script of the repository, named by its
            // path in it. A git before 2.41 does not know this setting and goes by what is in the project.
            env.put("GIT_ATTR_SOURCE", sha);
            Proc.git(top, env, files.getBytes(StandardCharsets.UTF_8), "checkout-index", "-q", "-f", "-z", "--stdin",
                    "--prefix=" + dir.getAbsolutePath().replace(File.separatorChar, '/') + "/");
        } finally {
            java.nio.file.Files.deleteIfExists(index.toPath());
        }
    }

    /// Whether a build file of the project had a path to something of the repository outside the project, such
    /// as `${project.basedir}/../../../Themes`. The whole repository is taken then: what a build reads there
    /// can have paths of its own.
    private static boolean readsAbove(File root, String prefix, String sha) {
        String found;
        try {
            found = prefix.length() == 0 ? "" : Proc.git(root, "-c", "grep.fullName=false", "grep", "--no-color", "-I",
                    "-F", "-e", "..", sha, "--", "*pom.xml", "*.gradle", "*.gradle.kts");
        } catch (IOException none) {
            return false;
        }
        for (String line : found.split("\r?\n")) {
            String[] f = line.split(":", 3);
            Matcher m = ABOVE.matcher(f.length < 3 ? "" : f[2]);
            while (m.find()) {
                Path from = Paths.get(prefix + (m.group(1) == null ? f[1] : "x"));
                Path to = from.resolveSibling(m.group(2)).normalize();
                if (!to.startsWith("..") && !to.startsWith(Paths.get(prefix).normalize())) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Whether the build at `sha` read files above the project: a parent pom that was there.
    private static boolean needsRepository(File root, String sha) {
        String text;
        try {
            text = Proc.git(root, "show", sha + ":./pom.xml");
        } catch (IOException noPom) {
            return !was(root, sha, "settings.gradle") && !was(root, sha, "settings.gradle.kts");
        }
        int parent = text.indexOf("<parent>");
        if (parent < 0) {
            return false;
        }
        String block = text.substring(parent, Math.max(parent, text.indexOf("</parent>", parent)));
        int from = block.indexOf("<relativePath>");
        String path = from < 0 ? block.contains("<relativePath/>") ? "" : "../pom.xml"
                : block.substring(from + 14, block.indexOf("</relativePath>", from)).trim();
        return path.length() > 0 && was(root, sha, path);
    }

    private static boolean was(File root, String sha, String path) {
        try {
            Proc.git(root, "cat-file", "-e", sha + ":./" + path);
            return true;
        } catch (IOException notThere) {
            return false;
        }
    }
}
