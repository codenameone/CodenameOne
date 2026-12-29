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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Finds where the change each finding asks for is made. What a rule names is often the cause, such
/// as the class that opens the camera, while the change belongs in the settings file.
final class Places {
    private static final Pattern AT_LINE = Pattern.compile("(.+):(\\d+)");
    private static final Pattern BINARY = Pattern.compile("(?i).*\\.(png|jpe?g|gif|mp4|mov|m4v|jar|aar|cn1lib)");
    private static final Pattern HINT_NAME = Pattern.compile("[a-zA-Z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");
    private static final Pattern VERSION = Pattern.compile("-\\d.*$");

    private static final String SURFACES = "surfaces.json";

    private final Project project;
    private final Hints hints;
    private final Sources sources;
    private final Map<String, List<String>> read = new HashMap<String, List<String>>();

    Places(Project project, Hints hints, Sources sources) {
        this.project = project;
        this.hints = hints;
        this.sources = sources;
    }

    /// Gives every finding its place. One about a class without a source gets none: a wrong place
    /// is worse than the name of the class.
    void fill(List<Check> checks) throws IOException {
        Suggestions suggestions = new Suggestions(hints, settings());
        for (Check c : checks) {
            if (c.outcome().isFinding()) {
                c.change(of(c));
                Place p = c.change();
                c.suggest(suggestions.of(c, p == null ? "" : Suggestion.join(lines(p.path()))));
            }
        }
    }

    private Place of(Check c) throws IOException {
        if (c.fix() != null) {
            return hint(c.fix().hint());
        }
        // A rule about a hint can name the class that needs it.
        if (hints.originOf(c.subject()) != null || c.subject().matches("ios\\.\\w+")) {
            return hint(c.subject());
        }
        Place p = file(c.where());
        if (p == null) {
            p = library(c.where());
        }
        if (p == null) {
            p = mention(c.where());
        }
        if (p == null) {
            p = named(c.message());
        }
        if (p == null && "NO-PRIVACY-LINK".equals(c.rule().id())) {
            p = mainClass();
        }
        if (p == null && c.message().contains(SURFACES)) {
            File f = new File(project.module(), "src/main/resources/" + SURFACES);
            p = f.isFile() ? file(project.path(f)) : new Place(project.path(f), 0, "", false);
        }
        if (p == null && c.where().equals(Permissions.LAST_BUILD)) {
            // Nothing in the project asks for it, so what is written is the line that takes it out.
            p = hint(hints.originOf("android.gradleDep") == null ? "android.xpermissions" : "android.gradleDep");
        }
        return p;
    }

    private String settings() {
        return project.path(project.settings());
    }

    /// Where a hint is set, or the end of the settings file, where it goes.
    private Place hint(String name) throws IOException {
        Hints.Origin o = hints.originOf(name);
        Place p = o == null ? null : file(o.where());
        if (p != null && p.line() > 0) {
            return p;
        }
        return new Place(settings(), Math.max(1, lines(settings()).size()),
                com.codename1.build.shared.BuildHints.ARG_PREFIX + name + '=', false);
    }

    /// The file `where` names, at its line; null when it names something else.
    private Place file(String where) throws IOException {
        Matcher m = AT_LINE.matcher(where);
        boolean lined = m.matches();
        String path = lined ? m.group(1) : where;
        if (path.isEmpty() || path.contains("://")) {
            return null;
        }
        File f = new File(path);
        if (!f.isAbsolute()) {
            f = new File(project.root(), path);
        }
        if (f.isDirectory() || f.isFile() && BINARY.matcher(path).matches()) {
            return new Place(path, 0, "", true);
        }
        if (!f.isFile()) {
            // A path to make has a directory or a known type; `Android build` and a class name do not.
            return path.endsWith("/") || path.matches("[^ ]+\\.(png|txt|properties|md)")
                    ? new Place(path, 0, "", false) : null;
        }
        int line = lined ? Integer.parseInt(m.group(2)) : first(path);
        List<String> all = lines(path);
        return new Place(path, line, line <= all.size() ? all.get(line - 1).trim() : "", true);
    }

    /// The line a file without one opens at: its type when it is source.
    private int first(String path) throws IOException {
        List<String> all = lines(path);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).matches("\\s*(@\\w+\\s+)*((public|final|abstract|open|internal|data)\\s+)*"
                    + "(class|interface|enum|object)\\s+\\w+.*")) {
                return i + 1;
            }
        }
        return 1;
    }

    /// The line of the build file that brings in the library of `name.jar (com.x.Type)`.
    private Place library(String where) throws IOException {
        int space = where.indexOf(" (");
        String jar = space < 0 ? where : where.substring(0, space);
        if (!BINARY.matcher(jar).matches()) {
            return null;
        }
        String name = VERSION.matcher(jar.substring(jar.lastIndexOf('/') + 1).replaceAll("\\.\\w+$", "")).replaceAll("");
        for (File dir : new File[] {project.module(), project.root()}) {
            for (String build : new String[] {"pom.xml", "build.gradle", "build.gradle.kts"}) {
                Place p = in(project.path(new File(dir, build)), name);
                if (p != null) {
                    return p;
                }
            }
        }
        return null;
    }

    /// The line that has an address or a host the rule names.
    private Place mention(String text) throws IOException {
        if (!text.matches("[^ /]+\\.[^ /]+|https?://.*")) {
            return null;
        }
        List<String> paths = new ArrayList<String>(sources.paths());
        for (String store : new String[] {"apple", "google"}) {
            File[] locales = new File(project.metadata(), store).listFiles();
            if (locales != null) {
                Arrays.sort(locales);
                for (File locale : locales) {
                    for (String f : new String[] {"privacy_url.txt", "support_url.txt", "marketing_url.txt"}) {
                        paths.add(project.path(new File(locale, f)));
                    }
                }
            }
        }
        for (String path : paths) {
            Place p = in(path, text);
            if (p != null) {
                return p;
            }
        }
        return null;
    }

    private Place in(String path, String text) throws IOException {
        List<String> all = lines(path);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).contains(text)) {
                return new Place(path, i + 1, all.get(i).trim(), true);
            }
        }
        return null;
    }

    /// The first hint a message of a build names that is set, else the first it says is missing.
    private Place named(String message) throws IOException {
        Matcher m = HINT_NAME.matcher(message.replace("codename1.arg.", ""));
        String missing = null;
        while (m.find()) {
            String name = m.group();
            if (hints.originOf(name) != null) {
                return hint(name);
            }
            if (missing == null && com.codename1.build.shared.BuildHints.byName(name) != null) {
                missing = name;
            }
        }
        return missing == null ? null : hint(missing);
    }

    private Place mainClass() throws IOException {
        String type = hints.setting("codename1.packageName") + '.' + hints.setting("codename1.mainName");
        for (String path : sources.paths()) {
            if (path.matches(".*/" + Pattern.quote(type.replace('.', '/')) + "\\.(java|kt)")) {
                return file(path);
            }
        }
        for (String path : sources.paths()) {
            if (path.matches(".*\\.(java|kt|py|cs|dart)")) {
                return file(path);
            }
        }
        return null;
    }

    private List<String> lines(String path) throws IOException {
        List<String> all = sources.lines(path);
        if (all.isEmpty()) {
            all = read.get(path);
        }
        if (all == null) {
            File f = new File(path).isAbsolute() ? new File(path) : new File(project.root(), path);
            all = f.isFile() ? Arrays.asList(new String(Files.readAllBytes(f.toPath()),
                    f.equals(project.settings()) ? SettingsFile.CHARSET : StandardCharsets.UTF_8)
                    .replaceAll("\\r?\\n$", "").split("\\r?\\n")) : Collections.<String>emptyList();
            read.put(path, all);
        }
        return all;
    }
}
