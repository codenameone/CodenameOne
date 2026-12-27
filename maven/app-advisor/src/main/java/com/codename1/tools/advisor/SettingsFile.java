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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/// `codenameone_settings.properties` as lines, so a hint can be changed without touching the
/// rest of the file: its comments, its order and its line endings.
final class SettingsFile {
    /// Lines with their terminators.
    private final List<String> lines;

    private SettingsFile(List<String> lines) {
        this.lines = lines;
    }

    static SettingsFile read(File f) throws IOException {
        return parse(f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "");
    }

    static SettingsFile parse(String text) {
        List<String> lines = new ArrayList<String>();
        int start = 0;
        for (int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', start)) {
            lines.add(text.substring(start, i + 1));
            start = i + 1;
        }
        if (start < text.length()) {
            lines.add(text.substring(start));
        }
        return new SettingsFile(lines);
    }

    /// The line `key` starts on, counted from 1, or 0.
    int lineOf(String key) {
        for (int i = 0; i < lines.size(); i = end(i)) {
            if (key.equals(keyAt(i))) {
                return i + 1;
            }
        }
        return 0;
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
        String key = BuildHints.ARG_PREFIX + fix.hint();
        List<String> after = new ArrayList<String>();
        List<String> removed = new ArrayList<String>();
        String nl = !lines.isEmpty() && lines.get(0).endsWith("\r\n") ? "\r\n" : "\n";
        String line = value == null ? null : key + '=' + escape(value) + nl;
        boolean written = value == null;
        for (int i = 0; i < lines.size(); i = end(i)) {
            boolean match = key.equals(keyAt(i));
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
            if (last >= 0 && !after.get(last).endsWith("\n")) {
                after.set(last, after.get(last) + nl);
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
