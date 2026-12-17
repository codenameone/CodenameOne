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
package com.codename1.settings.project;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class SettingsProperties {
    public static final String BUILD_HINT_PREFIX = "codename1.arg.";

    private final String path;
    private final Map<String, String> properties = new LinkedHashMap<String, String>();
    private String originalText = "";
    private boolean modified;
    /// What this session changed, and nothing else: a save writes these onto the file as it
    /// is on disk at that moment. The file is shared -- the Certificate Wizard and the build
    /// write signing keys into it while this window is open -- and writing back everything
    /// that was loaded would undo their work.
    private final Map<String, String> changed = new LinkedHashMap<String, String>();
    private final java.util.Set<String> removed = new java.util.HashSet<String>();

    public SettingsProperties(String path) {
        this.path = path;
    }

    public String path() {
        return path;
    }

    public boolean isModified() {
        return modified;
    }

    public void load() throws IOException {
        load(read(path));
    }

    private void load(String text) {
        originalText = text;
        properties.clear();
        if (originalText.length() > 0) {
            parseProperties(originalText, properties);
        }
        changed.clear();
        removed.clear();
        modified = false;
    }

    /// Loads again unless the file is gone or empty at this moment (a branch switch does
    /// that). Loading then would forget every key, and the next save would write a project
    /// file holding only what was edited since.
    public void reloadIfPresent() throws IOException {
        // One read: the text that was found present is the text that is loaded. Reading
        // again could find the file gone in between and forget every key after all.
        String text = read(path);
        if (text.length() > 0) {
            load(text);
        }
    }

    public String get(String key) {
        return get(key, "");
    }

    public String get(String key, String def) {
        String v = properties.get(key);
        return v == null ? def : v;
    }

    public void set(String key, String value) {
        properties.put(key, value == null ? "" : value);
        changed.put(key, value == null ? "" : value);
        removed.remove(key);
        modified = true;
    }

    public void remove(String key) {
        properties.remove(key);
        changed.remove(key);
        removed.add(key);
        modified = true;
    }

    public void setBuildHint(String hint, String value) {
        set(fullBuildHintKey(hint), value);
    }

    public String getBuildHint(String hint) {
        return get(fullBuildHintKey(hint));
    }

    public void removeBuildHint(String hint) {
        remove(fullBuildHintKey(hint));
    }

    public Set<String> keys() {
        return properties.keySet();
    }

    public List<String> buildHintKeys() {
        ArrayList<String> out = new ArrayList<String>();
        for (String key : properties.keySet()) {
            if (key.startsWith(BUILD_HINT_PREFIX)) {
                out.add(key.substring(BUILD_HINT_PREFIX.length()));
            }
        }
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    public int buildHintCount() {
        return buildHintKeys().size();
    }

    public void save() throws IOException {
        String onDisk = read(path);
        if (onDisk.length() == 0) {
            // The file was moved or emptied under this window (a branch switch does it).
            // Writing this session's changes alone would leave a project file of two keys.
            onDisk = merge("", properties, new java.util.HashSet<String>());
        }
        write(path, merge(onDisk, changed, removed));
        // Loading again is what shows the keys another tool wrote in the meantime.
        load();
    }

    public static String fullBuildHintKey(String hint) {
        if (hint == null) {
            return BUILD_HINT_PREFIX;
        }
        return hint.startsWith(BUILD_HINT_PREFIX) ? hint : BUILD_HINT_PREFIX + hint;
    }

    /// The file's text with `values` set and `removed` gone. Every other line -- comments,
    /// and keys this session never touched -- stays as it is. A removed key used to stay
    /// in the file too: its line matched nothing and was copied through, so a build hint
    /// deleted here was back the next time the window opened.
    static String merge(String original, Map<String, String> values, java.util.Set<String> removed) {
        String[] lines = original == null ? new String[0] : original.replace("\r\n", "\n").split("\n");
        StringBuilder out = new StringBuilder(original == null ? 256 : original.length() + 256);
        Map<String, String> remaining = new LinkedHashMap<String, String>();
        remaining.putAll(values);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.length() == 0) {
                continue;
            }
            if (trimmed.startsWith("#") || trimmed.startsWith("!")) {
                out.append(line).append('\n');
                continue;
            }
            // The same reading load() gives the file: '=' or ':' separates, and a value ending
            // in a backslash runs on into the next line. Looking for '=' alone left a removed
            // "key: value" in the file, and replaced only the first line of a continued value,
            // leaving the rest behind as a line of its own.
            // Comments and blank lines inside a continued value are skipped by load() and do
            // not end it, so they belong to the entry here too: ending it at a comment left
            // the value's last line behind as a key of its own when the entry was removed.
            int last = i;
            while (continues(lines[last].trim())) {
                int next = last + 1;
                while (next < lines.length && skipped(lines[next].trim())) {
                    next++;
                }
                if (next >= lines.length) {
                    break;
                }
                last = next;
            }
            int split = separatorIndex(line);
            String key = split > 0 ? line.substring(0, split).trim() : null;
            boolean drop = key != null && removed.contains(key);
            if (!drop && key != null && values.containsKey(key)) {
                // A key written twice keeps one line.
                if (remaining.containsKey(key)) {
                    out.append(key).append('=').append(escape(remaining.get(key))).append('\n');
                    remaining.remove(key);
                }
                drop = true;
            }
            if (!drop) {
                for (int j = i; j <= last; j++) {
                    String kept = lines[j];
                    if (j == last && continues(kept.trim())) {
                        // A value still continuing at the end of the file. Left as it is, the
                        // first key appended below would be read as the rest of this value.
                        kept = kept.substring(0, kept.lastIndexOf('\\'));
                    }
                    out.append(kept).append('\n');
                }
            }
            i = last;
        }
        ArrayList<String> keys = new ArrayList<String>();
        for (String key : remaining.keySet()) {
            keys.add(key);
        }
        Collections.sort(keys, String.CASE_INSENSITIVE_ORDER);
        for (String key : keys) {
            out.append(key).append('=').append(escape(remaining.get(key))).append('\n');
        }
        return out.toString();
    }

    private static void parseProperties(String text, Map<String, String> out) {
        String[] lines = text.replace("\r\n", "\n").split("\n");
        String pendingKey = null;
        StringBuilder pendingValue = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.length() == 0 || trimmed.startsWith("#") || trimmed.startsWith("!")) {
                continue;
            }
            if (pendingKey != null) {
                boolean continued = continues(trimmed);
                pendingValue.append(continued ? trimmed.substring(0, trimmed.length() - 1) : trimmed);
                if (!continued) {
                    out.put(pendingKey, unescape(pendingValue.toString()));
                    pendingKey = null;
                    pendingValue.setLength(0);
                }
                continue;
            }
            int split = separatorIndex(line);
            if (split <= 0) {
                continue;
            }
            String key = line.substring(0, split).trim();
            String value = line.substring(split + 1).trim();
            boolean continued = continues(value);
            if (continued) {
                pendingKey = key;
                pendingValue.append(value.substring(0, value.length() - 1));
            } else {
                out.put(key, unescape(value));
            }
        }
        if (pendingKey != null) {
            out.put(pendingKey, unescape(pendingValue.toString()));
        }
    }

    /// Whether a line runs on into the next: it ends in an odd number of backslashes. An even
    /// number is escaped backslashes, as in a Windows directory, and reading that as a
    /// continuation swallowed the line after it.
    private static boolean continues(String trimmed) {
        int n = 0;
        for (int i = trimmed.length() - 1; i >= 0 && trimmed.charAt(i) == '\\'; i--) {
            n++;
        }
        return (n & 1) == 1;
    }

    private static boolean skipped(String trimmed) {
        return trimmed.length() == 0 || trimmed.startsWith("#") || trimmed.startsWith("!");
    }

    private static int separatorIndex(String line) {
        boolean escaped = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (c == '\\') {
                escaped = true;
                continue;
            }
            if (c == '=' || c == ':') {
                return i;
            }
        }
        return -1;
    }

    private static String read(String settingsPath) throws IOException {
        if (settingsPath == null || settingsPath.length() == 0) {
            return "";
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String url = ProjectIO.fsUrl(settingsPath);
        if (!fs.exists(url)) {
            return "";
        }
        InputStream in = null;
        try {
            in = fs.openInputStream(url);
            return Util.readToString(in, "UTF-8");
        } finally {
            Util.cleanup(in);
        }
    }

    private static void write(String settingsPath, String text) throws IOException {
        OutputStream out = null;
        try {
            out = FileSystemStorage.getInstance().openOutputStream(ProjectIO.fsUrl(settingsPath));
            out.write(text.getBytes("UTF-8"));
            out.flush();
        } finally {
            Util.cleanup(out);
        }
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "");
    }

    private static String unescape(String value) {
        StringBuilder out = new StringBuilder(value.length());
        boolean escaped = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!escaped) {
                if (c == '\\') {
                    escaped = true;
                } else {
                    out.append(c);
                }
                continue;
            }
            switch (c) {
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                default -> out.append(c);
            }
            escaped = false;
        }
        if (escaped) {
            out.append('\\');
        }
        return out.toString();
    }
}
