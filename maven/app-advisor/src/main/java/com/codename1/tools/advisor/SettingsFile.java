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

import com.codename1.build.shared.BuildHints;

import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/// `codenameone_settings.properties` as lines, so a hint can be changed without touching the
/// rest of the file: its comments, its order and its line endings.
final class SettingsFile {
    /// What `Properties.load` reads a file as, so what every build reads it as.
    static final Charset CHARSET = StandardCharsets.ISO_8859_1;

    /// Lines with their terminators.
    private final List<String> lines;

    private SettingsFile(List<String> lines) {
        this.lines = lines;
    }

    static SettingsFile read(File f) throws IOException {
        return parse(f.isFile() ? new String(Files.readAllBytes(f.toPath()), CHARSET) : "");
    }

    static SettingsFile parse(String text) {
        List<String> lines = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r' && (i + 1 == text.length() || text.charAt(i + 1) != '\n')) {
                lines.add(text.substring(start, i + 1));
                start = i + 1;
            }
        }
        if (start < text.length()) {
            lines.add(text.substring(start));
        }
        return new SettingsFile(lines);
    }

    /// The line `key` starts on, counted from 1, or 0. Of several, the last, which is the one read.
    int lineOf(String key) {
        int found = 0;
        for (int i = 0; i < lines.size(); i = end(i)) {
            if (key.equals(keyAt(i))) {
                found = i + 1;
            }
        }
        return found;
    }

    /// The first line after the logical line that starts at `i`.
    private int end(int i) {
        int e = i + 1;
        if (!isComment(lines.get(i))) {
            while (e < lines.size() && isContinued(lines.get(e - 1))) {
                e++;
            }
        }
        return e;
    }

    /// Whether the last line is one that the next would go on.
    private boolean isOpen() {
        int start = 0;
        for (int i = 0; i < lines.size(); i = end(i)) {
            start = i;
        }
        return !lines.isEmpty() && !isComment(lines.get(start)) && isContinued(lines.get(lines.size() - 1));
    }

    private static boolean isComment(String line) {
        String t = line.trim();
        return t.isEmpty() || t.charAt(0) == '#' || t.charAt(0) == '!';
    }

    private static boolean isContinued(String line) {
        String t = stripEnd(line);
        int slashes = 0;
        for (int i = t.length() - 1; i >= 0 && t.charAt(i) == '\\'; i--) {
            slashes++;
        }
        return (slashes & 1) != 0;
    }

    private static String stripEnd(String line) {
        int e = line.length();
        while (e > 0 && (line.charAt(e - 1) == '\n' || line.charAt(e - 1) == '\r')) {
            e--;
        }
        return line.substring(0, e);
    }

    private String keyAt(int i) {
        if (isComment(lines.get(i))) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int l = i; l < end(i); l++) {
            sb.append(lines.get(l));
        }
        Properties p = new Properties();
        try {
            p.load(new StringReader(sb.toString()));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return p.isEmpty() ? null : p.stringPropertyNames().iterator().next();
    }

    /// The file after `fix`, whose value is `value`, and the lines that change.
    Edit apply(Fix fix, String value) {
        return apply(value, BuildHints.ARG_PREFIX + fix.hint());
    }

    /// The file with the first of `keys` set to `value` in place of them all, or without any of them
    /// for null, and the lines that change.
    Edit apply(String value, String... keys) {
        List<String> after = new ArrayList<String>();
        List<String> removed = new ArrayList<String>();
        String first = lines.isEmpty() ? "" : lines.get(0);
        String nl = first.length() > stripEnd(first).length() ? first.substring(stripEnd(first).length()) : "\n";
        String line = value == null ? null : keys[0] + '=' + escape(value) + nl;
        boolean written = value == null;
        for (int i = 0; i < lines.size(); i = end(i)) {
            boolean match = Arrays.asList(keys).contains(keyAt(i));
            for (int l = i; l < end(i); l++) {
                if (match) {
                    removed.add(stripEnd(lines.get(l)));
                } else {
                    after.add(lines.get(l));
                }
            }
            if (match && !written) {
                after.add(line);
                written = true;
            }
        }
        if (!written) {
            int last = after.size() - 1;
            if (last >= 0 && stripEnd(after.get(last)).equals(after.get(last))) {
                after.set(last, after.get(last) + nl);
            }
            if (new SettingsFile(after).isOpen()) {
                // The last value goes on in the next line, which must not be this one.
                after.add(nl);
            }
            after.add(line);
        }
        StringBuilder sb = new StringBuilder();
        for (String l : after) {
            sb.append(l);
        }
        return new Edit(sb.toString(), removed,
                line == null ? Collections.<String>emptyList() : Collections.singletonList(stripEnd(line)));
    }

    /// `value` as a properties file spells it.
    static String escape(String value) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\') {
                sb.append("\\\\");
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\r') {
                sb.append("\\r");
            } else if (c == '\t') {
                sb.append("\\t");
            } else if (c == ' ' && i == 0) {
                sb.append("\\ ");
            } else if (c < 0x20 || c > 0x7e) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /// The outcome of a change.
    static final class Edit {
        /// The whole new text.
        final String text;
        /// The lines taken out.
        final List<String> removed;
        /// The lines put in.
        final List<String> added;

        Edit(String text, List<String> removed, List<String> added) {
            this.text = text;
            this.removed = removed;
            this.added = added;
        }
    }
}
