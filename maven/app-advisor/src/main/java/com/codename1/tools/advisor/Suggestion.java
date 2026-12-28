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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// An edit that settles a finding, or the piece of code to start from. Made from the project alone,
/// so the same project always gets the same one.
public final class Suggestion {
    private final String title;
    private final boolean ready;
    private final List<String> removed;
    private final List<String> added;
    private final List<String> imports;
    /// The hint or setting it writes, the line it replaces, or neither for code to insert.
    private final String[] keys;
    private final String[] values;
    private final int line;

    private Suggestion(String title, boolean ready, List<String> removed, List<String> added, List<String> imports,
                       String[] keys, String[] values, int line) {
        this.title = title;
        this.ready = ready;
        this.removed = removed;
        this.added = added;
        this.imports = imports;
        this.keys = keys;
        this.values = values;
        this.line = line;
    }

    /// Sets settings, each to its value, or removes them for null.
    static Suggestion settings(String title, boolean ready, String text, String[] keys, String[] values) {
        List<String> removed = new ArrayList<String>();
        List<String> added = new ArrayList<String>();
        for (int i = 0; i < keys.length; i++) {
            SettingsFile.Edit e = SettingsFile.parse(text).apply(values[i], keys[i]);
            removed.addAll(e.removed);
            added.addAll(e.added);
        }
        return new Suggestion(title, ready, removed, added, Collections.<String>emptyList(), keys, values, 0);
    }

    /// Replaces a line, or takes it out for null.
    static Suggestion line(String title, boolean ready, int line, String before, String after) {
        return new Suggestion(title, ready, Collections.singletonList(before),
                after == null ? Collections.<String>emptyList() : Collections.singletonList(after),
                Collections.<String>emptyList(), null, null, line);
    }

    /// Code only the developer can place.
    static Suggestion code(String title, List<String> imports, List<String> lines) {
        return new Suggestion(title, false, Collections.<String>emptyList(), lines, imports, null, null, 0);
    }

    /// What it does, in a few words.
    public String title() {
        return title;
    }

    /// Whether it settles the finding as it is. Otherwise the developer has something to fill in.
    public boolean isReady() {
        return ready;
    }

    /// Whether it goes where the developer puts it.
    public boolean isCode() {
        return keys == null && line == 0;
    }

    /// The lines it takes out.
    public List<String> removed() {
        return Collections.unmodifiableList(removed);
    }

    /// The lines it puts in.
    public List<String> added() {
        return Collections.unmodifiableList(added);
    }

    /// `text` with the edit made, or null when the line it is about is not there any more.
    String apply(String text) {
        if (keys != null) {
            String out = text;
            for (int i = 0; i < keys.length; i++) {
                out = SettingsFile.parse(out).apply(values[i], keys[i]).text;
            }
            return out;
        }
        List<String> lines = lines(text);
        if (line < 1 || line > lines.size() || !lines.get(line - 1).trim().equals(removed.get(0).trim())) {
            return null;
        }
        String old = lines.get(line - 1);
        if (added.isEmpty()) {
            lines.remove(line - 1);
        } else {
            lines.set(line - 1, old.substring(0, old.indexOf(old.trim())) + added.get(0).trim());
        }
        return join(lines);
    }

    /// `text` with the code put in before the line `offset` is on, in that line's indentation, and its
    /// imports added.
    String insert(String text, int offset) {
        List<String> lines = lines(text);
        int at = lines(text.substring(0, Math.max(0, Math.min(offset, text.length())))).size() - 1;
        String indent = "";
        for (int i = at; i < lines.size(); i++) {
            String l = lines.get(i);
            if (!l.trim().isEmpty()) {
                indent = l.substring(0, l.indexOf(l.trim())) + (l.trim().startsWith("}") ? "    " : "");
                break;
            }
        }
        List<String> code = new ArrayList<String>();
        for (String l : added) {
            code.add(l.isEmpty() ? l : indent + l);
        }
        lines.addAll(at, code);
        for (String i : imports) {
            add(lines, "import " + i + ';');
        }
        return join(lines);
    }

    private static void add(List<String> lines, String statement) {
        int after = -1;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i).trim();
            if (l.equals(statement) || l.equals(statement.substring(0, statement.lastIndexOf('.')) + ".*;")) {
                return;
            }
            if (l.startsWith("import ") && !l.startsWith("import static") || after < 0 && l.startsWith("package ")) {
                after = i;
            }
        }
        lines.add(after + 1, statement);
    }

    static List<String> lines(String text) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int end = text.indexOf('\n'); end >= 0; end = text.indexOf('\n', start)) {
            out.add(text.substring(start, end));
            start = end + 1;
        }
        out.add(text.substring(start));
        return out;
    }

    static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            sb.append(i == 0 ? "" : "\n").append(lines.get(i));
        }
        return sb.toString();
    }
}
