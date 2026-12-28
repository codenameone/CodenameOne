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
        /// What of its statement is on the lines above.
        final String before;
        /// The line above when it opens a block: `String getRedirectUri() {`.
        final String head;
        /// The line below.
        final String after;

        Hit(String path, int line, String text, String read, String before, String head,
            String after) {
            this.read = read;
            this.before = before;
            this.head = head;
            this.after = after;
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
            // Between two drives of Windows there is no path, and a name alone would open another file.
            return to.toString().replace(File.separatorChar, '/');
        }
    }

    /// How many files were read.
    int count() {
        return files.size();
    }

    /// The files that were read, in order.
    java.util.Set<String> paths() {
        return Collections.unmodifiableSet(files.keySet());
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
            List<String> written = files.get(e.getKey());
            int number = 0;
            String before = "";
            String head = "";
            List<String> lines = e.getValue();
            for (String line : lines) {
                String t = line.trim();
                number++;
                boolean imported = !SourceText.isMarkup(type) && t.matches("import [^;]*;?");
                if (!imported && p.matcher(line).find()) {
                    out.add(new Hit(e.getKey(), number, written.get(number - 1).trim(), t, before, head,
                            number < lines.size() ? lines.get(number).trim() : ""));
                }
                before = statement(before, line, type);
                head = t.isEmpty() ? head : t.endsWith("{") || t.endsWith(":") || t.endsWith("->") ? t : "";
            }
        }
        return out;
    }

    /// What a line adds to the start of its statement, which a formatter spreads over several. A brace
    /// after `]`, `=` or `(` opens a list, and any other a block.
    private static String statement(String before, String line, String type) {
        String t = line.trim();
        if (t.isEmpty()) {
            return LocalAddress.isOpen(before, type) ? before : "";
        }
        if (t.endsWith(";") || t.endsWith("}")) {
            return "";
        }
        if (t.endsWith("{")) {
            String head = t.substring(0, t.length() - 1).trim();
            if (!head.endsWith("]") && !head.endsWith("=") && !head.endsWith("(")) {
                return "";
            }
        }
        // Kotlin and Python end a statement with its line, unless it is open or the next one goes on.
        String all = (LocalAddress.isOpen(before, type) || LocalAddress.goesOn(t) ? before : "") + t + ' ';
        return all.substring(Math.max(0, all.length() - LocalAddress.WINDOW));
    }

    /// The host names of the https and wss URLs in the sources, sorted.
    List<String> hosts() {
        Pattern host = Pattern.compile("(?:https|wss)://([A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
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
