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
import java.util.ArrayList;
import java.util.List;

/// The findings the developer checked and accepted, one a line: `<ID> [<path or name>] -- <reason>`.
///
/// `<ID>` alone accepts every finding of the rule; with a path, those whose place starts with it;
/// with the name of a hint or a permission, the one about it.
final class Accepted {
    private static final String SEPARATOR = " -- ";
    /// The rules about this file, which it cannot dismiss.
    private static final List<String> OWN = java.util.Collections.unmodifiableList(
            java.util.Arrays.asList("ACCEPT-NO-REASON", "STALE-ACCEPT"));

    private Accepted() {
    }

    /// Marks the findings the file accepts, and reports the lines that accept nothing.
    static void apply(Findings out, Project project) throws IOException {
        File file = project.accepted();
        if (!file.isFile()) {
            if (project.isAcceptedNamed()) {
                throw new UsageException("No file of dismissed findings at " + file);
            }
            out.notApplicable("ACCEPT-NO-REASON", "Nothing is dismissed.");
            out.notApplicable("STALE-ACCEPT", "Nothing is dismissed.");
            return;
        }
        String path = project.path(file);
        List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        List<Check> all = new ArrayList<Check>(out.all());
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i).trim();
            if (l.isEmpty() || l.charAt(0) == '#') {
                continue;
            }
            int dash = l.indexOf(SEPARATOR);
            String reason = dash < 0 ? "" : l.substring(dash + SEPARATOR.length()).trim();
            String[] head = (dash < 0 ? l : l.substring(0, dash)).trim().split("\\s+", 2);
            String where = path + ':' + (i + 1);
            if (reason.isEmpty()) {
                out.warning("ACCEPT-NO-REASON", where, head[0] + " is dismissed without a reason, so it still counts.",
                        "Write it as \"" + head[0] + " [path] -- <why, as you would tell the reviewer>\".");
                continue;
            }
            boolean used = false;
            for (Check c : all) {
                if (c.outcome().isFinding() && c.rule().id().equals(head[0]) && (head.length == 1 || matches(c, head[1]))) {
                    // One an earlier line accepts keeps that line's reason, and this line is not stale.
                    if (c.isOpen()) {
                        c.accept(reason);
                    }
                    used = true;
                }
            }
            if (!used) {
                out.note("STALE-ACCEPT", where, "Nothing matches " + (dash < 0 ? l : l.substring(0, dash)).trim()
                        + " any more.", "Delete the line, so the file excuses only what is still there.");
            }
        }
        out.settle("ACCEPT-NO-REASON", "Read " + path + '.');
        out.settle("STALE-ACCEPT", "Read " + path + '.');
    }

    static boolean matches(Check c, String place) {
        String p = written(place);
        String where = written(c.where());
        return !p.isEmpty() && (p.equals(written(c.subject())) || where.startsWith(p)
                // The older checks named the settings file without its directory.
                || p.equals(PermissionRules.SETTINGS) && where.contains('/' + p));
    }

    /// A place as a line of the file can have it: on one line, and without what separates the reason.
    private static String written(String place) {
        String p = place.replace('\\', '/').replaceAll("(?<=^|\\s)--(?=\\s|$)", "-");
        String before;
        do {
            before = p;
            // Without the line numbers, which change with every edit above them. In an address it is a port.
            p = p.replaceAll("(?<!\\S)((?:(?!://)\\S)*?)(:[0-9]+)+(?=\\s|$)", "$1").replaceAll("\\s+", " ").trim();
        } while (!p.equals(before));
        return p;
    }

    /// The line that accepts a finding. `where` is its subject, or its place when it has none.
    static String line(String id, String where, String reason) {
        if (OWN.contains(id)) {
            // What the file is wrong about is put right in the file. A line that dismissed it would be another.
            throw new IllegalArgumentException(id + " is about a line of the file itself. Change that line.");
        }
        String r = reason == null ? "" : reason.replaceAll("\\s+", " ").trim();
        if (r.isEmpty()) {
            throw new IllegalArgumentException("A finding is dismissed with a reason, written for the reviewer.");
        }
        String place = where == null ? "" : written(where);
        return id + (place.isEmpty() ? "" : ' ' + place) + SEPARATOR + r;
    }

    /// Adds a line to the project's file, which is made when there is none.
    static void add(Project project, String line) throws IOException {
        File file = project.accepted();
        String text = file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                : "# Findings of the App Advisor that were checked and do not apply.\n"
                + "# <ID> [<path>] -- <reason, written for the reviewer>\n";
        String nl = text.contains("\r\n") ? "\r\n" : "\n";
        Files.write(file.toPath(), (text + (text.isEmpty() || text.endsWith("\n") ? "" : nl) + line + nl)
                .getBytes(StandardCharsets.UTF_8));
    }
}
