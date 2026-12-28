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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// A review that stays open: the window holds one, and changes the project through it.
///
/// Every answer is a JSON document; one that could not be given has a single member, `error`.
public final class AdvisorSession implements java.io.Closeable {

    private final String[] args;
    private Options options;
    private Report report;
    private Workbench bench;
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
                report = Advisor.review(reviewed(), options.network(), options.urls(), Options.quiet());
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
            if (bench != null) {
                // A build may have run since: its classes, and over them what it has not seen.
                Workbench old = bench;
                bench = null;
                bench().follow(old);
                old.close();
            }
        } catch (IOException | IllegalArgumentException e) {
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

    /// Opens a file for the editor: `{path, text, line, language, there, undo, suggested, suggestedLine}`.
    /// `suggested` is the text with the suggested fix of a finding made, when it has one that says
    /// where it goes.
    ///
    /// @param finding the number of the finding in the report's `checks`, or -1
    public synchronized String edit(String path, int line, int finding) {
        try {
            Workbench w = bench();
            guard(path);
            if (!w.isText(path)) {
                throw new IOException(path + " cannot be shown as text");
            }
            String text = w.read(path);
            Suggestion s = suggestion(finding);
            Check c = s == null ? null : report.checks().get(finding);
            String after = s == null || s.isCode() || !path.equals(c.change().path()) ? null : s.apply(text);
            StringBuilder sb = new StringBuilder();
            Json.Writer j = new Json.Writer(sb).beginObject().name("path").value(path).name("text").value(text)
                    .name("line").value(line).name("language").value(Workbench.language(path))
                    .name("there").value(w.file(path).isFile()).name("undo").value(w.canUndo(path));
            if (after != null) {
                j.name("suggested").value(after).name("suggestedLine").value(firstChange(text, after));
            }
            j.endObject();
            return sb.toString();
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    /// The text with the suggested code of a finding put in at `offset`: `{text, line}`.
    public synchronized String insert(int finding, String text, int offset) {
        try {
            Suggestion s = suggestion(finding);
            if (s == null || !s.isCode()) {
                throw new IllegalArgumentException("There is no code to insert");
            }
            String after = s.placed(text, offset);
            int line = 1;
            for (String l : Suggestion.lines(after)) {
                if (l.trim().equals(s.after().get(0).trim())) {
                    break;
                }
                line++;
            }
            StringBuilder sb = new StringBuilder();
            new Json.Writer(sb).beginObject().name("text").value(after).name("line").value(line).endObject();
            return sb.toString();
        } catch (RuntimeException e) {
            return error(e);
        }
    }

    /// The compiler's errors in a text that is not saved: `{errors: [{path, line, column, message}]}`.
    public synchronized String check(String path, String text) {
        try {
            return marks(bench().check(path, text), path);
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    /// Writes a text over a file that still has `base`. Java is compiled, beside the project's own
    /// classes, so the next report is about what was written: `{errors, needsBuild}`.
    public synchronized String save(String path, String base, String text) {
        try {
            guard(path);
            String answer = marks(bench().save(path, base, text), path);
            refresh();
            return answer;
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    /// Takes the last change of a file back: `{errors, needsBuild}`.
    public synchronized String undo(String path) {
        try {
            bench().undo(path);
            refresh();
            return marks(Collections.<SourceCompiler.Mark>emptyList(), path);
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    /// Fills the transparent pixels of the icon, and answers like [#save].
    public synchronized String fillIcon(String path) {
        try {
            guard(path);
            bench().fillIcon(path);
            refresh();
            return marks(Collections.<SourceCompiler.Mark>emptyList(), path);
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    /// What can be written at `offset`: `{items: [{shown, inserted, type, detail}]}`.
    public synchronized String complete(String path, String text, int offset) {
        try {
            StringBuilder sb = new StringBuilder();
            Json.Writer w = new Json.Writer(sb).beginObject().name("items").beginArray();
            for (SourceCompiler.Member m : bench().complete(path, text, offset)) {
                w.beginObject().name("shown").value(m.shown).name("inserted").value(m.inserted).name("type").value(m.type)
                        .name("detail").value(m.detail).endObject();
            }
            w.endArray().endObject();
            return sb.toString();
        } catch (IOException | RuntimeException e) {
            return error(e);
        }
    }

    private Suggestion suggestion(int finding) {
        return report == null || finding < 0 || finding >= report.checks().size() ? null
                : report.checks().get(finding).suggestion();
    }

    private static int firstChange(String a, String b) {
        List<String> x = Suggestion.lines(a);
        List<String> y = Suggestion.lines(b);
        int i = 0;
        while (i < Math.min(x.size(), y.size()) && x.get(i).equals(y.get(i))) {
            i++;
        }
        return Math.max(1, Math.min(i + 1, y.size()));
    }

    /// Made on the first use: a run that only reads needs no copy of the classes.
    private Workbench bench() throws IOException {
        if (bench == null) {
            List<File> with = options.compiledWith();
            if (with.isEmpty()) {
                with = new ArrayList<File>(options.project().libraries());
                for (String p : System.getProperty("java.class.path", "").split(File.pathSeparator)) {
                    with.add(new File(p));
                }
            }
            bench = new Workbench(options.project(), with);
        }
        return bench;
    }

    /// Reviews what is on the disk now, with the arguments read again: a hint can switch a file on.
    private void refresh() {
        report = null;
    }

    private Project reviewed() {
        return bench == null ? options.project() : options.project().withClasses(bench.compiler().staged());
    }

    /// Only a file of this project is opened or written.
    private void guard(String path) throws IOException {
        Project p = options.project();
        String file = bench().file(path).getCanonicalPath();
        List<File> dirs = new ArrayList<File>(p.sourceDirs());
        dirs.add(p.root());
        dirs.add(p.metadata());
        for (File d : dirs) {
            if (file.startsWith(d.getCanonicalPath() + File.separator)) {
                return;
            }
        }
        for (File f : new File[] {p.accepted(), p.capabilities(), p.policy()}) {
            if (f != null && file.equals(f.getCanonicalPath())) {
                return;
            }
        }
        throw new IllegalArgumentException(path + " is not a file of this project");
    }

    private String marks(List<SourceCompiler.Mark> errors, String path) throws IOException {
        StringBuilder sb = new StringBuilder();
        Json.Writer w = new Json.Writer(sb).beginObject().name("errors").beginArray();
        for (SourceCompiler.Mark m : errors) {
            w.beginObject().name("path").value(m.path).name("line").value(m.line).name("column").value(m.column)
                    .name("message").value(m.text).endObject();
        }
        w.endArray().name("needsBuild").value(bench().needsBuild(path)).endObject();
        return sb.toString();
    }

    /// Deletes the copy of the classes.
    @Override
    public synchronized void close() throws IOException {
        if (bench != null) {
            bench.close();
            bench = null;
        }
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
