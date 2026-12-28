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

import com.codename1.maven.StoreMetadata;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;

/// A review that stays open: the window holds one, and changes the project through it.
///
/// Every answer is a JSON document; one that could not be given has a single member, `error`.
public final class AdvisorSession {
    private static final int CONTEXT = 12;

    private final String[] args;
    private Options options;
    private Report report;
    /// Why the project could not be read again. What was read before is not it any more.
    private String gone;

    private AdvisorSession(String... args) {
        this.args = args.clone();
        this.options = Options.parse(args);
    }

    /// Opens a session with the arguments of [AdvisorCLI].
    public static AdvisorSession open(String... args) {
        return new AdvisorSession(args);
    }

    /// The report, reviewed on the first call.
    public synchronized String report() {
        if (gone != null) {
            return gone;
        }
        try {
            if (report == null) {
                report = Advisor.review(options.project(), options.network(), options.urls(), Options.quiet());
            }
            return report.toJson();
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    /// Reads the project again, with what a build made since: classes of another language, or an
    /// Android project with its manifest.
    public synchronized String reload() {
        report = null;
        try {
            options = Options.parse(args);
            gone = null;
        } catch (IllegalArgumentException e) {
            gone = error(e);
        }
        return report();
    }

    /// The report as a Markdown checklist.
    public synchronized String markdown() {
        String json = report();
        return report == null ? json : report.toMarkdown();
    }

    /// What [#apply] would change: `{file, removed, added}`.
    ///
    /// @param value the new value, or null to remove the hint
    public synchronized String preview(String hint, String value) {
        try {
            return json(edit(hint, value));
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    /// Changes a build hint in `codenameone_settings.properties`, and answers like [#preview].
    public synchronized String apply(String hint, String value) {
        try {
            SettingsFile.Edit e = edit(hint, value);
            Files.write(options.project().settings().toPath(), e.text.getBytes(SettingsFile.CHARSET));
            report = null;
            return json(e);
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    /// Accepts a finding, and answers `{file, line}`.
    ///
    /// @param where the finding's `subject`, or its `where` when it has none
    public synchronized String accept(String id, String where, String reason) {
        try {
            RuleCatalog.get(id);
            String line = Accepted.line(id, where, reason);
            Accepted.add(options.project(), line);
            report = null;
            StringBuilder sb = new StringBuilder();
            new Json.Writer(sb).beginObject().name("file").value(options.project().path(options.project().accepted()))
                    .name("line").value(line).endObject();
            return sb.toString();
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    /// The absolute path of a file the report names as the place of a change, made first when it is
    /// a text file that is not there yet: `{file, line}`.
    public synchronized String locate(String path, int line) {
        try {
            File f = new File(path);
            if (!f.isAbsolute()) {
                f = new File(options.project().root(), path);
            }
            if (!f.exists() && isPlaceToMake(path)) {
                Files.createDirectories(f.getParentFile().toPath());
                Files.write(f.toPath(), (f.getName().equals(StoreMetadata.APPLE_AGE_RATING_FILE)
                        ? StoreMetadata.ageRatingTemplate() : "").getBytes(StandardCharsets.UTF_8));
            }
            // Of a picture to make, the directory it goes to.
            while (f != null && !f.exists()) {
                f = f.getParentFile();
            }
            if (f == null) {
                throw new IllegalArgumentException("There is no " + path);
            }
            StringBuilder sb = new StringBuilder();
            new Json.Writer(sb).beginObject().name("file").value(f.getPath()).name("line").value(line).endObject();
            return sb.toString();
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    private boolean isPlaceToMake(String path) {
        if (report != null && path.matches(".*\\.(txt|properties|md)")) {
            for (Check c : report.checks()) {
                if (c.change() != null && !c.change().isThere() && c.change().line() == 0 && path.equals(c.change().path())) {
                    return true;
                }
            }
        }
        return false;
    }

    /// The lines around a place the report names: `{path, first, line, lines}`.
    public synchronized String source(String where) {
        try {
            Sources sources = Sources.read(options.project().root(), options.project().sourceDirs());
            int colon = where.lastIndexOf(':');
            String path = colon < 0 ? where : where.substring(0, colon);
            int line = colon < 0 ? 1 : Integer.parseInt(where.substring(colon + 1));
            List<String> lines = sources.lines(path);
            if (lines.isEmpty()) {
                lines = other(path);
            }
            if (lines.isEmpty()) {
                throw new IllegalArgumentException("There is no source for " + where);
            }
            int first = Math.max(1, line - CONTEXT);
            StringBuilder sb = new StringBuilder();
            Json.Writer w = new Json.Writer(sb).beginObject().name("path").value(path).name("first").value(first)
                    .name("line").value(line).name("lines").beginArray();
            for (int i = first; i <= Math.min(lines.size(), line + CONTEXT); i++) {
                w.value(lines.get(i - 1));
            }
            w.endArray().endObject();
            return sb.toString();
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    /// The files beside the sources that a finding can name.
    private List<String> other(String path) throws IOException {
        Project p = options.project();
        if (path.equals(p.path(p.settings()))) {
            return Files.readAllLines(p.settings().toPath(), SettingsFile.CHARSET);
        }
        for (File f : new File[] {p.accepted(), p.capabilities()}) {
            if (path.equals(p.path(f)) && f.isFile()) {
                return Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
            }
        }
        return Collections.emptyList();
    }

    private SettingsFile.Edit edit(String hint, String value) throws IOException {
        if (!options.project().settings().isFile()) {
            throw new IllegalArgumentException("There is no " + options.project().settings());
        }
        if (hint == null || !hint.matches("[A-Za-z0-9_.-]+")) {
            throw new IllegalArgumentException("Not the name of a build hint: " + hint);
        }
        Project p = options.project();
        Hints hints = Hints.read(p, Options.quiet());
        Hints.Origin o = hints.originOf(hint);
        if (o != null && "annotation".equals(o.kind())) {
            throw new IllegalArgumentException(hint + " is set by an annotation. Change it there: " + o.where());
        }
        if (o != null && Hints.OVERRIDE.equals(o.kind())) {
            throw new IllegalArgumentException(hint + " is given on the command line or in the Gradle build script, "
                    + "which win over the settings file. Change it there.");
        }
        SettingsFile file = SettingsFile.read(p.settings());
        String arg = com.codename1.build.shared.BuildHints.ARG_PREFIX + hint;
        // An entry point is declared beside the main class, and the hint wins over that one.
        String beside = Hints.isEntryPoint(hint) ? "codename1." + hint : arg;
        boolean library = o != null && "library".equals(o.kind());
        if (value == null) {
            if (library || file.lineOf(arg) == 0 && file.lineOf(beside) == 0) {
                throw new IllegalArgumentException(o == null ? hint + " is not set." : hint + " is set by " + o.where()
                        + ", not by this project.");
            }
            allowed(hints.refused(arg, null));
            return file.apply(null, arg, beside);
        }
        String key = library || file.lineOf(arg) > 0 ? arg : beside;
        allowed(hints.refused(key, value));
        return file.apply(value, key);
    }

    private static void allowed(String refused) {
        if (refused != null) {
            throw new IllegalArgumentException(refused);
        }
    }

    private String json(SettingsFile.Edit e) {
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb).beginObject().name("file")
                .value(options.project().path(options.project().settings())).name("removed").beginArray();
        for (String l : e.removed) {
            w.value(l);
        }
        w.endArray().name("added").beginArray();
        for (String l : e.added) {
            w.value(l);
        }
        w.endArray().endObject();
        return sb.toString();
    }

    private static String error(Exception e) {
        StringBuilder sb = new StringBuilder();
        new Json.Writer(sb).beginObject().name("error").value(e.getMessage() == null ? e.toString() : e.getMessage())
                .endObject();
        return sb.toString();
    }
}
