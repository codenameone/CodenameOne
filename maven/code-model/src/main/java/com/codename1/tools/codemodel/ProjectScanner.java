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
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Finds the source files of a tree and builds a `CodeModel` from them.
///
/// It recognises two layouts by their marker directories and names each file's
/// module from its path, so a chart can group by it:
///
/// - **cn1-app**: a Codename One application (`common/src/main/java`, `ios/...`).
/// - **cn1-repo**: the Codename One framework tree (`CodenameOne/src`, `Ports/*`).
///
/// Anything else is **generic**, and is indexed all the same.
public final class ProjectScanner {
    private static final Map<String, String> LANGUAGES = new HashMap<String, String>();
    private static final Set<String> SKIPPED_DIRS = new HashSet<String>(Arrays.asList(
            "target", "build", "node_modules", ".m2-repo", "dist", "out", "bin", "DerivedData", "Pods",
            "cn1-binaries", "__pycache__"));
    private static final long MAX_FILE_BYTES = 4L * 1024 * 1024;

    static {
        LANGUAGES.put("java", "java");
        LANGUAGES.put("kt", "kotlin");
        LANGUAGES.put("m", "objc");
        LANGUAGES.put("mm", "objc");
        LANGUAGES.put("h", "c");
        LANGUAGES.put("c", "c");
        LANGUAGES.put("cpp", "cpp");
        LANGUAGES.put("cc", "cpp");
        LANGUAGES.put("cxx", "cpp");
        LANGUAGES.put("hpp", "cpp");
        LANGUAGES.put("swift", "swift");
        LANGUAGES.put("cs", "csharp");
        LANGUAGES.put("js", "javascript");
        LANGUAGES.put("py", "python");
        LANGUAGES.put("css", "css");
    }

    private final File root;
    private final List<String> excludes = new ArrayList<String>();
    private boolean includeTests = true;
    private Progress progress;

    /// A scanner for the tree under `root`.
    public ProjectScanner(File root) {
        this.root = root.getAbsoluteFile();
    }

    /// Skips every path starting with `prefix` (relative to the root, `/` separated).
    public ProjectScanner exclude(String prefix) {
        excludes.add(prefix);
        return this;
    }

    /// Whether test sources are indexed (they are by default, and flagged).
    public ProjectScanner includeTests(boolean include) {
        this.includeTests = include;
        return this;
    }

    /// Reports progress while `scan` runs.
    public ProjectScanner progress(Progress listener) {
        this.progress = listener;
        return this;
    }

    /// Indexes the tree.
    public CodeModel scan() throws IOException {
        CodeModel model = new CodeModel(root.getPath());
        model.layout = detectLayout(root);
        List<File> found = gitFiles();
        if (found == null) {
            found = new ArrayList<File>();
            walk(root, "", found);
        }
        int done = 0;
        for (File f : found) {
            if (progress != null && done++ % 50 == 0) {
                progress.progress("Reading sources", done, found.size());
            }
            String rel = relative(f);
            String lang = languageOf(f.getName());
            String text;
            try {
                text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            } catch (java.nio.file.NoSuchFileException gone) {
                // An untracked file deleted since the listing, such as a regenerated source.
                continue;
            }
            CodeModel.SourceFile sf = model.addFile(rel, lang);
            sf.module = moduleOf(rel);
            sf.test = isTest(rel);
            countLines(sf, text);
            if ("java".equals(lang)) {
                ModelBuilder.add(model, sf, text);
            } else if (NativeIndexer.handles(lang)) {
                NativeIndexer.add(model, sf, text);
            }
        }
        if (progress != null) {
            progress.progress("Resolving types and calls", found.size(), found.size());
        }
        new Resolver(model).resolve();
        NativeIndexer.linkToJava(model);
        return model;
    }

    /// Inside a git work tree, the files git tracks plus the untracked ones it does not
    /// ignore, so generated output under `.gitignore` is never indexed; null outside one.
    private List<File> gitFiles() {
        List<String> paths;
        try {
            paths = Git.lines(Git.run(root, "-c", "core.quotePath=false", "ls-files", "-z", "--cached", "--others", "--exclude-standard",
                    "--", "."), '\0');
        } catch (IOException e) {
            return null;
        }
        List<File> out = new ArrayList<File>();
        Set<String> seen = new HashSet<String>();
        for (String p : paths) {
            if (!seen.add(p) || isExcluded(p) || languageOf(p) == null || !includeTests && isTest(p)) {
                continue;
            }
            boolean hidden = false;
            for (String seg : p.split("/")) {
                if (seg.startsWith(".") || SKIPPED_DIRS.contains(seg)) {
                    hidden = true;
                    break;
                }
            }
            File f = new File(root, p);
            if (!hidden && f.isFile() && f.length() <= MAX_FILE_BYTES) {
                out.add(f);
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    static String detectLayout(File root) {
        if (new File(root, "CodenameOne/src").isDirectory() && new File(root, "Ports").isDirectory()) {
            return "cn1-repo";
        }
        if (new File(root, "common/src/main").isDirectory()) {
            return "cn1-app";
        }
        return "generic";
    }

    private void walk(File dir, String rel, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        Arrays.sort(children);
        for (File c : children) {
            String name = c.getName();
            String path = rel.length() == 0 ? name : rel + "/" + name;
            if (isExcluded(path)) {
                continue;
            }
            if (c.isDirectory()) {
                // A linked directory can point back up the tree; git does not follow them either.
                if (name.startsWith(".") || SKIPPED_DIRS.contains(name) || Files.isSymbolicLink(c.toPath())) {
                    continue;
                }
                walk(c, path, out);
            } else if (languageOf(name) != null && c.length() <= MAX_FILE_BYTES
                    && (includeTests || !isTest(path))) {
                out.add(c);
            }
        }
    }

    private boolean isExcluded(String path) {
        for (String e : excludes) {
            if (path.startsWith(e)) {
                return true;
            }
        }
        return false;
    }

    private String relative(File f) {
        String r = root.toURI().relativize(f.toURI()).getPath();
        return r.endsWith("/") ? r.substring(0, r.length() - 1) : r;
    }

    static String languageOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? null : LANGUAGES.get(fileName.substring(dot + 1));
    }

    /// The path up to its `src` directory (`maven/core`, `Ports/Android`, `common`),
    /// else its first directory.
    static String moduleOf(String path) {
        String[] parts = path.split("/");
        for (int i = 1; i < parts.length - 1; i++) {
            if ("src".equals(parts[i])) {
                StringBuilder sb = new StringBuilder(parts[0]);
                for (int k = 1; k < i; k++) {
                    sb.append('/').append(parts[k]);
                }
                return sb.toString();
            }
        }
        return parts.length > 1 ? parts[0] : "";
    }

    static boolean isTest(String path) {
        return path.contains("/src/test/") || path.startsWith("test/") || path.contains("/test/")
                || path.contains("/tests/");
    }

    /// Counts lines, and lines that hold code rather than only blanks or comments.
    static void countLines(CodeModel.SourceFile sf, String text) {
        int lines = 0;
        int code = 0;
        boolean inBlock = false;
        int start = 0;
        int n = text.length();
        while (start <= n) {
            int end = text.indexOf('\n', start);
            if (end < 0) {
                end = n;
            }
            if (end == n && start == n) {
                break;
            }
            lines++;
            String line = text.substring(start, end).trim();
            if (inBlock) {
                int close = line.indexOf("*/");
                if (close >= 0) {
                    inBlock = false;
                    if (line.substring(close + 2).trim().length() > 0) {
                        code++;
                    }
                }
            } else if (line.startsWith("/*")) {
                inBlock = line.indexOf("*/", 2) < 0;
            } else if (line.length() > 0 && !line.startsWith("//")
                    && !("python".equals(sf.language) && line.startsWith("#"))) {
                code++;
            }
            start = end + 1;
        }
        sf.lines = lines;
        sf.codeLines = code;
    }
}
