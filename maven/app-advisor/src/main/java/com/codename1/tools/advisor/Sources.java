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

        Hit(String path, int line, String text) {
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
                if (!"Editor".equals(n) || !(relative(root, f) + '/').contains("/src/main/unity/")) {
                    collect(root, f);
                }
            } else if (TYPES.contains(type(n))) {
                String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                files.put(relative(root, f), split(text));
                texts.put(relative(root, f), split(readable(type(n), text)));
            }
        }
    }

    private static List<String> split(String text) {
        return Arrays.asList(text.split("\\r?\\n", -1));
    }

    /// The text with every literal in double quotes, which is what the rules look for. No line moves.
    private static String readable(String type, String text) {
        if ("xml".equals(type) || "fxml".equals(type) || "gui".equals(type)) {
            return markup(text);
        }
        return "py".equals(type) || "dart".equals(type) ? doubleQuoted(text, "py".equals(type)) : text;
    }

    private static final Pattern XML_COMMENT = Pattern.compile("(?s)<!--.*?-->");
    /// Addresses that are names: nothing is ever fetched from them.
    private static final Pattern XML_NAMES = Pattern.compile("<!DOCTYPE[^>\\[]*(\\[[^\\]]*\\])?[^>]*>"
            + "|\\b(xmlns(:[\\w.-]+)?|[\\w.-]+:(schemaLocation|noNamespaceSchemaLocation))\\s*=\\s*(\"[^\"]*\"|'[^']*')");

    private static String markup(String text) {
        String t = blank(XML_NAMES, blank(XML_COMMENT, text)).replaceAll("(?s)<!\\[CDATA\\[(.*?)\\]\\]>", "$1");
        return t.replaceAll("=(\\s*)'([^'<>]*)'", "=$1\"$2\"").replaceAll(">(\\s*)([^<>\\s](?:[^<>]*[^<>\\s])?)(?=\\s*<)",
                ">$1\"$2\"");
    }

    /// What `p` finds, taken out, with the line breaks left in.
    private static String blank(Pattern p, String text) {
        Matcher m = p.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, m.group().replaceAll("[^\\r\\n]+", " "));
        }
        return m.appendTail(sb).toString();
    }

    /// Python and Dart write a text in either quote. A quote of the other kind within one changes places.
    private static String doubleQuoted(String text, boolean python) {
        StringBuilder out = new StringBuilder(text.length());
        String open = "";
        boolean comment = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                comment = false;
                // Only three quotes hold a text of several lines.
                open = open.length() == 1 ? "" : open;
                out.append(c);
            } else if (comment) {
                out.append(c);
            } else if (open.isEmpty()) {
                comment = python ? c == '#' : text.startsWith("//", i);
                if (c == '\'' || c == '"') {
                    String three = "" + c + c + c;
                    open = text.startsWith(three, i) ? three : String.valueOf(c);
                    out.append(open.replace('\'', '"'));
                    i += open.length() - 1;
                } else {
                    out.append(c);
                }
            } else if (c == '\\' && i + 1 < text.length() && text.charAt(i + 1) != '\n') {
                out.append(c).append(text.charAt(++i));
            } else if (text.startsWith(open, i)) {
                out.append(open.replace('\'', '"'));
                i += open.length() - 1;
                open = "";
            } else {
                out.append(c == '"' && open.charAt(0) == '\'' ? '\'' : c);
            }
        }
        return out.toString();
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
                if (!isComment(type, line.trim()) && p.matcher(bundle ? quoted(line) : line).find()) {
                    out.add(new Hit(e.getKey(), number, written.get(number - 1).trim()));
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
        if ("xml".equals(type) || "fxml".equals(type) || "gui".equals(type)) {
            return false;
        }
        int end = t.startsWith("/*") ? t.indexOf("*/") : -1;
        return t.startsWith("//") || t.startsWith("*") || t.startsWith("import ")
                || t.startsWith("/*") && (end < 0 || t.substring(end + 2).trim().isEmpty());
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
