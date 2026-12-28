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
package com.codename1.tools.advisor;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The project's source text: what the user reads, and where a line is.
final class Sources {
    /// One matching line.
    static final class Hit {
        /// `path:line` from the root.
        final String where;
        /// The path alone.
        final String path;
        /// The line, trimmed.
        final String text;
        /// The line as the rules read it, every text in double quotes.
        final String read;

        Hit(String path, int line, String text, String read) {
            this.read = read;
            this.path = path;
            this.where = path + ':' + line;
            this.text = text;
        }
    }

    private final Map<String, List<String>> files = new LinkedHashMap<String, List<String>>();
    /// The same lines as the rules read them, every text in double quotes.
    private final Map<String, List<String>> texts = new LinkedHashMap<String, List<String>>();
    private final Map<String, String> paths = new HashMap<String, String>();

    /// What an application's text can be in: every language a project can be written in, Android's
    /// `res` and the layouts of JavaFX and the GUI Builder.
    private static final List<String> TYPES = Collections.unmodifiableList(Arrays.asList(
            "java", "kt", "cs", "py", "dart", "properties", "xml", "fxml", "gui"));

    /// Reads the files of [#TYPES] under `dirs`.
    static Sources read(File root, List<File> dirs) throws IOException {
        Sources s = new Sources();
        for (File dir : dirs) {
            s.collect(root, dir);
        }
        return s;
    }

    private void collect(File root, File dir) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        Arrays.sort(children);
        for (File f : children) {
            String n = f.getName();
            if (f.isDirectory()) {
                // Unity leaves the scripts of its editor out of the application, and so does the build.
                if (!"Editor".equals(n) || !('/' + relative(root, f) + '/').contains("/src/main/unity/")) {
                    collect(root, f);
                }
            } else if (TYPES.contains(type(n))) {
                String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                files.put(relative(root, f), split(text));
                texts.put(relative(root, f), split(SourceText.readable(type(n), text)));
            }
        }
    }

    private static List<String> split(String text) {
        return Arrays.asList(text.split("\\r?\\n", -1));
    }

    private static String type(String path) {
        return path.substring(path.lastIndexOf('.') + 1);
    }

    /// `f` as a path from `root` with forward slashes.
    static String relative(File root, File f) {
        Path from = root.toPath().toAbsolutePath().normalize();
        Path to = f.toPath().toAbsolutePath().normalize();
        try {
            return from.relativize(to).toString().replace(File.separatorChar, '/');
        } catch (IllegalArgumentException e) {
            // Between two drives of Windows there is no path.
            return f.getName();
        }
    }

    /// How many files were read.
    int count() {
        return files.size();
    }

    /// The lines of a file, empty when there is none.
    List<String> lines(String path) {
        List<String> l = files.get(path);
        return l == null ? Collections.<String>emptyList() : l;
    }

    /// The path of the source of a class, or null.
    String pathOf(String internalName, String sourceFile) {
        if (sourceFile == null) {
            return null;
        }
        String key = internalName + ' ' + sourceFile;
        if (!paths.containsKey(key)) {
            paths.put(key, search(internalName, sourceFile));
        }
        return paths.get(key);
    }

    private String search(String internalName, String sourceFile) {
        int slash = internalName.lastIndexOf('/');
        String tail = '/' + internalName.substring(0, slash + 1) + sourceFile;
        String loose = null;
        int found = 0;
        for (String path : files.keySet()) {
            if (path.endsWith(tail)) {
                return path;
            }
            // Only Java makes a file follow its package.
            if (!sourceFile.endsWith(".java") && path.endsWith('/' + sourceFile)) {
                found++;
                loose = path;
            }
        }
        // With two files of one name, naming one would be a guess.
        return found == 1 ? loose : null;
    }

    /// The lines `regex` is found in, comments and imports left out.
    List<Hit> grep(String regex) {
        Pattern p = Pattern.compile(regex);
        List<Hit> out = new ArrayList<Hit>();
        for (Map.Entry<String, List<String>> e : texts.entrySet()) {
            String type = type(e.getKey());
            boolean bundle = "properties".equals(type);
            List<String> written = files.get(e.getKey());
            int number = 0;
            for (String line : e.getValue()) {
                number++;
                String read = bundle ? quoted(line) : isCode(type) ? withoutComment(afterComment(line)) : line;
                if (!isComment(type, read.trim()) && p.matcher(read).find()) {
                    out.add(new Hit(e.getKey(), number, written.get(number - 1).trim(), read.trim()));
                }
            }
        }
        return out;
    }

    /// Whether a line is a comment or an import. In markup the comments are gone already.
    private static boolean isComment(String type, String t) {
        if ("properties".equals(type)) {
            return t.startsWith("#") || t.startsWith("!");
        }
        if ("py".equals(type)) {
            return t.startsWith("#") || t.startsWith("import ");
        }
        return isCode(type) && (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") || t.startsWith("import "));
    }

    /// Whether comments are the ones of Java.
    private static boolean isCode(String type) {
        return !"properties".equals(type) && !"py".equals(type) && !SourceText.isMarkup(type);
    }

    /// What follows the comments a line starts with.
    private static String afterComment(String line) {
        String t = line.trim();
        while (t.startsWith("/*") && t.indexOf("*/", 2) > 0) {
            t = t.substring(t.indexOf("*/", 2) + 2).trim();
        }
        return t;
    }

    /// The line without a comment that ends it. One within a text is none, nor is the `//` of an
    /// address: a text of several lines has no quotes on most of them.
    private static String withoutComment(String line) {
        boolean text = false;
        for (int i = 0; i < line.length() - 1; i++) {
            char c = line.charAt(i);
            if (c == '\\') {
                i++;
            } else if (!text && line.startsWith("'\"'", i)) {
                i += 2;
            } else if (c == '"') {
                text = !text;
            } else if (!text && i > 0 && line.charAt(i - 1) != ':' && (line.startsWith("//", i) || line.startsWith("/* ", i)
                    && line.indexOf("*/", i) < 0)) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    /// A line of a bundle as code would have it: a text in quotes.
    private static String quoted(String line) {
        int eq = line.indexOf('=');
        return eq < 0 ? line : line.substring(0, eq + 1) + '"' + line.substring(eq + 1).trim() + '"';
    }

    /// The host names of the https URLs in the sources, sorted.
    List<String> hosts() {
        Pattern host = Pattern.compile("https://([A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
        java.util.TreeSet<String> out = new java.util.TreeSet<String>();
        for (List<String> lines : texts.values()) {
            for (String line : lines) {
                Matcher m = host.matcher(line);
                while (m.find()) {
                    out.add(m.group(1).toLowerCase(java.util.Locale.ROOT));
                }
            }
        }
        return new ArrayList<String>(out);
    }
}
