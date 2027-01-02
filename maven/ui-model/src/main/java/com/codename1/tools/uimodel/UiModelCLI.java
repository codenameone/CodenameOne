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
package com.codename1.tools.uimodel;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import org.json.JSONObject;

/// The command line of the UI diff: what `cn1:ui-diff` and `cn1UiDiff` run, and what an
/// agent reviews the result with, no window and no build tool needed.
///
/// ```
/// run      --root DIR [--module DIR] [--base REF] [--expect A,B|none] [--review FILE] [--out DIR]
///          [--flows DIR] [--forms A,B] [--sizes name=WxH@PPMM[:ios|:android],...] [--modes light,dark]
///          [--maven CMD] [--build-arg ARG]... [--classpath FILE --classes DIR]
/// compare  --before DIR --after DIR [--out DIR] [--root DIR] [--expect A,B|none]
/// list     every screen and change, with its state in the review
/// show     SCREEN|CHANGE       one screen in full, with the paths of its pictures
/// approve  SCREEN|CHANGE...    [--reason TEXT] [--by NAME] [--role agent|person]
/// reject   SCREEN|CHANGE...    --reason TEXT
/// comment  SCREEN|CHANGE...    --reason TEXT
/// json     the report with the review's states, as one JSON document
/// ```
///
/// `run` leaves `ui-diff.jar` in the output directory, which runs the other commands on that
/// result: `java -jar target/cn1-ui-diff/ui-diff.jar show Cart`.
///
/// Exit status is 0 when the work was done, whatever it found; 1 when `--expect` was given
/// and a screen it does not name differs or could not be compared; 2 for a bad command line;
/// 3 when the work failed.
public final class UiModelCLI {
    static final String JAR = "ui-diff.jar";
    static final String PAGE = "index.html";
    /// Set by a build that waits for this program, see `stopWithParent`.
    private static final String PARENT = "CN1_UI_DIFF_PARENT";
    private static final int EXIT_UNEXPECTED = 1;
    private static final int EXIT_USAGE = 2;
    private static final int EXIT_FAILED = 3;

    private final Map<String, String> options = new LinkedHashMap<String, String>();
    private final List<String> buildArgs = new ArrayList<String>();
    private final List<String> targets = new ArrayList<String>();
    private final PrintStream out;

    private UiModelCLI(PrintStream out) {
        this.out = out;
    }

    /// Runs the command line.
    public static void main(String[] args) throws IOException {
        // A build log and a pipe may not be UTF-8, and an application's words need not be ASCII.
        PrintStream utf8 = new PrintStream(System.out, true, "UTF-8");
        int code = run(args, utf8, System.err);
        utf8.flush();
        if (code != 0) {
            System.exit(code);
        }
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        UiModelCLI cli = new UiModelCLI(out);
        if (System.getenv(PARENT) != null) {
            stopWithParent();
        }
        try {
            if (args.length == 0 || !cli.parse(args)) {
                err.println("usage: ui-diff run|compare|list|show|approve|reject|comment|json ... "
                        + "(see the comment on UiModelCLI, or the developer guide's cn1:ui-diff section)");
                return EXIT_USAGE;
            }
            return cli.command(args[0], err);
        } catch (IOException e) {
            err.println("ui-diff: " + e.getMessage());
            return EXIT_FAILED;
        } catch (RuntimeException | Error e) {
            // Left to the machine it would end with 1, which says that a screen changed.
            err.println("ui-diff: failed, and this says nothing about the screens");
            e.printStackTrace(err);
            return EXIT_FAILED;
        }
    }

    /// A cancelled build leaves its programs running, on Windows without so much as a signal,
    /// and this one would go on capturing and hold the lock of the next. The build that starts
    /// it keeps its standard input open: when that ends, so do this and what it has started.
    private static void stopWithParent() {
        Thread t = new Thread("ui-diff parent") {
            @Override
            public void run() {
                try {
                    while (System.in.read() >= 0) { // NOPMD EmptyControlStatement - nothing is ever sent
                        continue;
                    }
                } catch (IOException closed) {
                    // As good as the end.
                    System.err.println("ui-diff: " + closed.getMessage());
                }
                Proc.stopForGood();
                Runtime.getRuntime().halt(EXIT_FAILED);
            }
        };
        t.setDaemon(true);
        t.start();
    }

    private boolean parse(String[] args) {
        List<String> known = Arrays.asList("--root", "--module", "--base", "--expect", "--review", "--out", "--flows",
                "--forms", "--sizes", "--modes", "--maven", "--classpath", "--classes", "--before", "--after", "--reason",
                "--by", "--role", "--look", "--transitions");
        for (int i = 1; i < args.length; i++) {
            String a = args[i];
            if (!a.startsWith("--")) {
                targets.add(a);
            } else if (i + 1 == args.length) {
                return false;
            } else if ("--build-arg".equals(a)) {
                buildArgs.add(args[++i]);
            } else if (known.contains(a)) {
                options.put(a, args[++i]);
            } else {
                return false;
            }
        }
        return true;
    }

    private String option(String name) {
        String v = options.get(name);
        return v == null || v.trim().length() == 0 ? null : v.trim();
    }

    private File file(String name) throws IOException {
        String v = option(name);
        return v == null ? null : new File(v).getCanonicalFile();
    }

    private File root() throws IOException {
        File r = file("--root");
        return r == null ? new File(".").getCanonicalFile() : r;
    }

    private int command(String name, PrintStream err) throws IOException {
        if ("run".equals(name)) {
            return runDiff(err);
        }
        if ("compare".equals(name)) {
            return compare(err);
        }
        File dir = output();
        Report report = UiModelSession.open(dir);
        Review review = UiModelSession.review(report, new File(report.json.getString("root")));
        if ("list".equals(name)) {
            out.print(ReportText.list(report.withReview(review)));
            return 0;
        }
        if ("json".equals(name)) {
            out.println(report.withReview(review).toString(1));
            return 0;
        }
        String verdict = "approve".equals(name) ? Review.APPROVED : "reject".equals(name) ? Review.REJECTED
                : "comment".equals(name) ? Review.COMMENT : null;
        if (targets.isEmpty() || verdict == null && !"show".equals(name)) {
            err.println(targets.isEmpty() ? "ui-diff: name a screen or a change; `list` prints them"
                    : "ui-diff: unknown command " + name);
            return EXIT_USAGE;
        }
        for (String target : targets) {
            if (report.find(target) == null) {
                throw new IOException("no screen or change " + target + "; `list` prints them");
            }
            if (verdict != null) {
                UiModelSession.decidable(report, target, option("--look") == null ? "" : option("--look"));
            }
        }
        for (String target : targets) {
            if (verdict == null) {
                JSONObject all = report.withReview(review);
                out.print(ReportText.show(all, new Report(all).find(target)));
            } else {
                String by = option("--by");
                String role = option("--role");
                String reason = option("--reason");
                String screen = UiModelSession.record(report, review, verdict, target, by == null
                        ? UiModelSession.AGENT : by, role == null ? UiModelSession.AGENT : role,
                        reason == null ? "" : reason);
                out.println(verdict + " " + (screen.equals(target) ? screen : target + " on " + screen)
                        + "; recorded in " + review.getFile());
                // The screens can have been compared again since they were looked at, and this is what counts.
                for (JSONObject c : UiModelSession.decidable(report, target, "")) {
                    out.println("  " + c.getString("id") + " " + c.optString("summary"));
                }
            }
        }
        if (verdict != null) {
            UiModelSession.writePage(dir, new File(report.json.getString("root")));
        }
        return 0;
    }

    /// Where the result is: `--out`, else beside the `ui-diff.jar` this runs from, else the
    /// project's own output directory.
    private File output() throws IOException {
        File given = file("--out");
        if (given != null) {
            return given;
        }
        File jar = new File(System.getProperty("java.class.path"));
        if (JAR.equals(jar.getName()) && jar.isFile()) {
            return jar.getCanonicalFile().getParentFile();
        }
        return UiModelSession.outputDir(root());
    }

    private int runDiff(PrintStream err) throws IOException {
        UiDiffRun r = new UiDiffRun();
        r.root = root();
        r.module = option("--module");
        r.base = option("--base");
        r.out = option("--out") == null ? UiModelSession.outputDir(r.root) : file("--out");
        r.review = file("--review");
        r.flows = file("--flows");
        r.forms = option("--forms");
        if (option("--sizes") != null) {
            r.sizes = option("--sizes");
        }
        r.modes = option("--modes");
        r.transitions = option("--transitions");
        r.maven = option("--maven");
        r.buildArgs.addAll(buildArgs);
        if (option("--classpath") != null && option("--classes") != null) {
            r.classpath = new String(Files.readAllBytes(file("--classpath").toPath()), StandardCharsets.UTF_8).trim();
            r.classes = option("--classes");
        }
        return finish(r.run(), r.root, r.out, err);
    }

    private int compare(PrintStream err) throws IOException {
        File before = file("--before");
        File after = file("--after");
        if (before == null || after == null) {
            err.println("ui-diff: compare needs --before and --after");
            return EXIT_USAGE;
        }
        File dir = option("--out") == null ? new File(after.getParentFile(), "diff") : file("--out");
        if (new File(dir, PAGE).exists() && !UiModelSession.reportFile(dir).isFile()) {
            throw new IOException(new File(dir, PAGE)
                    + " is not a UI diff's; name another directory with --out");
        }
        Map<String, String> about = new LinkedHashMap<String, String>();
        about.put("root", root().getPath());
        about.put("out", dir.getCanonicalPath());
        about.put("base", before.getPath());
        about.put("against", after.getPath());
        File review = file("--review");
        if (review == null && option("--module") != null) {
            review = new Project(root(), option("--module")).reviewFile();
        }
        if (review != null) {
            about.put("reviewFile", review.getPath());
        }
        SourceChanges changes = null;
        try {
            changes = SourceChanges.read(root(), "HEAD");
        } catch (IOException notInGit) {
            err.println("ui-diff: no causes, " + root() + " is not in git");
        }
        Report r = UiDiffRun.compare(new Capture(before), new Capture(after), null, changes, about,
                new File(dir, "report"));
        return finish(r, root(), dir, err);
    }

    private int finish(Report r, File root, File dir, PrintStream err) throws IOException {
        Review review = UiModelSession.review(r, root);
        JSONObject reviewed = r.withReview(review);
        UiModelSession.writePage(dir, root);
        writeJar(new File(dir, JAR));
        out.print(ReportText.list(reviewed));
        out.println();
        out.println("Side by side: " + new File(dir, PAGE));
        String jar = new File(dir, JAR).getPath();
        out.println("Next: java -jar " + (jar.indexOf(' ') < 0 ? jar : "\"" + jar + "\"")
                + " show SCREEN | approve SCREEN | reject SCREEN --reason WHY");
        String expect = option("--expect");
        if (expect == null) {
            return 0;
        }
        List<String> names = "none".equals(expect) ? new ArrayList<String>() : Arrays.asList(expect.split(","));
        List<JSONObject> unexpected = new Report(reviewed).unexpected(names);
        for (JSONObject s : unexpected) {
            for (JSONObject c : Report.broken(s)) {
                err.println("ui-diff: a broken animation on " + s.getString("name") + ": " + c.getString("summary"));
            }
            err.println("ui-diff: not expected: " + s.getString("name") + " is " + s.getString("state")
                    + (s.optString("reason").length() == 0 ? "" : " (" + s.getString("reason") + ")"));
        }
        for (String n : names) {
            String state = null;
            boolean different = false;
            for (JSONObject s : r.called(n)) {
                state = s.getString("state");
                different |= Report.isDifferent(s);
            }
            if (!different) {
                // Worth knowing, but nothing broke: the change may simply not show.
                err.println("ui-diff: expected a change to " + n.trim() + ", which "
                        + (state == null ? "is not a screen that was captured" : "is " + state));
            }
        }
        return unexpected.isEmpty() ? 0 : EXIT_UNEXPECTED;
    }

    /// A jar with nothing in it but where this program is, so the review commands need no
    /// build tool and no class path to type.
    static void writeJar(File jar) throws IOException {
        StringBuilder cp = new StringBuilder();
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            File f = new File(entry).getCanonicalFile();
            if (f.equals(jar.getCanonicalFile())) {
                return;
            }
            cp.append(cp.length() == 0 ? "" : " ").append(f.toURI().toASCIIString());
        }
        Manifest m = new Manifest();
        m.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        m.getMainAttributes().put(Attributes.Name.MAIN_CLASS, UiModelCLI.class.getName());
        m.getMainAttributes().put(Attributes.Name.CLASS_PATH, cp.toString());
        try (JarOutputStream j = new JarOutputStream(new FileOutputStream(jar), m)) {
            j.finish();
        }
    }
}
