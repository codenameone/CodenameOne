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
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;

/// Captures a project's screens at a base revision and as they are now, and compares them.
///
/// The pictures are taken by the project skill's own `UiShots.java` and `DumpForm.java`,
/// which this module packs, each side running on the class path its own build made. The
/// current side is captured twice, so what differs between two runs of the same code is
/// known to be noise.
final class UiDiffRun {
    private static final String[] TOOLS = {"UiShots.java", "DumpForm.java"};
    /// Base captures kept: a branch that moves between a few bases does not rebuild them.
    private static final int KEPT_BASES = 4;
    private static final String DONE = "complete";
    /// How the last run built, for "Compare Again".
    private static final String BUILD = "build.json";
    private static final String REPORT = "report";
    /// What a result is made of, and where the last one is while another takes its place. They are taken in this
    /// order and put back in the other: `restore` goes by that.
    private static final String[] RESULT = {BUILD, REPORT, "current", "again"};
    static final String LAST = "last";
    private static final String BASE = "base";
    /// Gradle's option for a script of its own, whose file comes after it.
    private static final String INIT = "--init-script";
    /// Beside a base's directory: it has been captured before.
    private static final String RETRIED = ".retried";
    /// As `UiShots` takes one.
    private static final String SIZE = "[^\\s=,/]+=\\d+x\\d+(@\\d+(\\.\\d+)?)?(:(ios|and(roid)?))?";
    private static final String NO_DISPLAY = "java.awt.HeadlessException";
    /// The phone looks as it does in the simulator, native theme and all; the second size is
    /// the application in a desktop window.
    private static final String SIZES = "phone=390x844@6:ios,desktop=1280x800@3.78";
    /// Goes up when a base has to be captured again though its commit and settings are the
    /// same: when what `Project` builds changes.
    private static final String CACHE_FORMAT = "6";
    /// The next display number to start looking from, apart from another run's on this machine.
    private static final AtomicInteger DISPLAYS =
            new AtomicInteger(100 + ThreadLocalRandom.current().nextInt(500) * 10);

    File root;
    /// The application's directory in a project that has several, or null.
    String module;
    /// What `--base` named, or null for the merge base with the main branch.
    String base;
    File out;
    File flows;
    /// Where verdicts go when not in the project's own `ui-review.jsonl`.
    File review;
    String sizes = SIZES;
    String modes;
    String forms;
    /// `true` to film how every form comes up as well.
    String transitions;
    String maven;
    /// Whether this is "Compare Again": it runs as the last one did, whatever that was.
    boolean again;
    final List<String> buildArgs = new ArrayList<String>();
    /// Set together when the caller has already compiled the current side.
    String classpath;
    String classes;

    private final AtomicReference<String> phase = new AtomicReference<String>();

    /// Takes over how the run that wrote `last` was made. "Compare Again" is to say what became of that
    /// result, not of one with other sizes or another base, whatever the window was opened on.
    void likeLast(JSONObject last) {
        if (last.has("run.sizes")) {
            base = last.optString("run.base", null);
        }
        module = last.optString("run.module", null);
        sizes = last.optString("run.sizes", sizes);
        modes = last.optString("run.modes", null);
        forms = last.optString("run.forms", null);
        transitions = last.optString("run.transitions", null);
        flows = file(last, "run.flows");
        review = file(last, "reviewFile");
    }

    /// As `likeLast`, for how the last run built. That is no part of the report, which is passed around:
    /// a build can be given a password.
    void buildLikeLast() throws IOException {
        File last = new File(out, BUILD);
        if (last.isFile()) {
            JSONObject how = new JSONObject(new String(Files.readAllBytes(last.toPath()), StandardCharsets.UTF_8));
            maven = how.optString("maven", null);
            if (maven != null && maven.indexOf(File.separatorChar) >= 0 && !new File(maven).isFile()) {
                // Another one was installed since: the project's wrapper or the one on the path does.
                maven = null;
            }
            buildArgs.clear();
            List<String> args = Report.strings(how.getJSONArray("args"));
            for (int i = 0; i < args.size(); i++) {
                if (INIT.equals(args.get(i)) && i + 1 < args.size() && !new File(args.get(i + 1)).isFile()) {
                    // An IDE writes one for each of its builds.
                    i++;
                } else {
                    buildArgs.add(args.get(i));
                }
            }
        }
    }

    void rememberBuild() throws IOException {
        File file = new File(out, BUILD);
        File part = new File(out, BUILD + ".part");
        try {
            rememberBuild(file, part);
        } catch (IOException e) {
            // The comparison is made, and is worth more than this.
            Files.deleteIfExists(file.toPath());
            System.err.println("ui-diff: Compare Again will build without the options of this run: " + e.getMessage());
        }
    }

    private void rememberBuild(File file, File part) throws IOException {
        Files.deleteIfExists(file.toPath());
        Files.deleteIfExists(part.toPath());
        if (!part.createNewFile() || !isKeptFromOthers(part)) {
            // What it was given can be a password, and is not written where others read it.
            Files.deleteIfExists(part.toPath());
            System.err.println("ui-diff: files in " + out + " can be read by others, so Compare Again will build "
                    + "without the options of this run");
            return;
        }
        Files.write(part.toPath(), new JSONObject().put("maven", maven).put("args", new org.json.JSONArray(buildArgs))
                .toString().getBytes(StandardCharsets.UTF_8));
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /// Sees to it that only this user can read `file`, and says whether that is so.
    private static boolean isKeptFromOthers(File file) {
        AclFileAttributeView acl = Files.getFileAttributeView(file.toPath(), AclFileAttributeView.class);
        if (acl == null) {
            return file.setReadable(false, false) && file.setReadable(true, true);
        }
        // Windows: in place of what it has from its directory.
        try {
            acl.setAcl(Collections.singletonList(AclEntry.newBuilder().setType(AclEntryType.ALLOW)
                    .setPrincipal(acl.getOwner()).setPermissions(EnumSet.allOf(AclEntryPermission.class)).build()));
            return true;
        } catch (IOException | UnsupportedOperationException none) {
            return false;
        }
    }

    private void likeLast() {
        if (UiModelSession.reportFile(out).isFile()) {
            try {
                likeLast(UiModelSession.open(out).json);
                buildLikeLast();
            } catch (IOException | org.json.JSONException unreadable) {
                // This run writes another.
                System.err.println("ui-diff: " + unreadable.getMessage());
            }
        }
    }

    private static File file(JSONObject last, String key) {
        String path = last.optString(key);
        return path.length() == 0 ? null : new File(path);
    }

    /// Writes down how this run was made, for `likeLast`.
    void describe(Map<String, String> about) {
        String[][] run = {{"base", base}, {"module", module}, {"sizes", sizes}, {"modes", modes}, {"forms", forms},
                {"transitions", transitions},
                {"flows", flows == null ? null : flows.getAbsolutePath()}};
        for (String[] s : run) {
            if (s[1] != null) {
                about.put("run." + s[0], s[1]);
            }
        }
    }

    /// What the run is doing, for a progress line; null when it is not running.
    String progress() {
        return phase.get();
    }

    private void phase(String what) {
        phase.set(what);
        System.err.println("ui-diff: " + what);
    }

    /// Whether everything in a directory is there because of this tool. `Sim.java` can have been
    /// there first: it keeps its marks and the flow it records beside the reports.
    private static boolean isOurs(File dir) {
        String[] have = dir.list();
        if (have == null || new File(dir, "lock").isFile() || UiModelSession.reportFile(dir).isFile()) {
            return true;
        }
        List<String> others = new ArrayList<String>(Arrays.asList(have));
        others.removeAll(Arrays.asList("marks", "recording.flow", ".DS_Store"));
        return others.isEmpty();
    }

    /// Runs the whole comparison and writes `report.json`.
    Report run() throws IOException {
        root = root.getCanonicalFile();
        out = out.getCanonicalFile();
        if (!isOurs(out)) {
            throw new IOException(out + " has files that are not a UI diff's, and this would write over them; name a "
                    + "new directory");
        }
        if (sizes != null && !sizes.trim().matches(SIZE + "(\\s*,\\s*" + SIZE + ")*")) {
            throw new IOException("cn1.uidiff.sizes takes sizes such as phone=390x844@6:ios, with ios or android at "
                    + "the end or nothing, not \"" + sizes + "\"");
        }
        if (modes != null && !modes.trim().matches("(light|dark)(\\s*,\\s*(light|dark))*")) {
            throw new IOException("cn1.uidiff.modes takes light, dark or both, not \"" + modes + "\"");
        }
        Proc.mkdirs(out);
        try (RandomAccessFile f = new RandomAccessFile(new File(out, "lock"), "rw"); FileLock lock = tryLock(f)) {
            if (lock == null) {
                throw new IOException("another UI diff of this project is running (" + new File(out, "lock") + ")");
            }
            restore(out);
            if (again) {
                // Not before: until then another run could still have been writing down how it was made.
                likeLast();
            }
            return locked();
        } finally {
            phase.set(null);
        }
    }

    private static FileLock tryLock(RandomAccessFile f) throws IOException {
        try {
            return f.getChannel().tryLock();
        } catch (OverlappingFileLockException sameProcess) {
            return null;
        }
    }

    private Report locked() throws IOException {
        final Project now = new Project(root, module);
        if (module == null) {
            now.requireOnly();
        }
        if (review == null) {
            review = now.reviewFile();
        }
        final String sha = BaseTree.resolve(root, base);
        if (flows == null) {
            flows = new File(now.module, "src/test/ui-flows");
        }
        final File tools = new File(out, "tools");
        Proc.mkdirs(tools);
        StringBuilder settings = new StringBuilder(CACHE_FORMAT + "|" + now.path() + "|" + sizes + "|" + modes
                + "|" + forms + "|" + isOn(transitions) + "|" + System.getProperty("java.version") + "|" + content(buildArgs));
        for (String t : TOOLS) {
            String text = Report.resource("/tools/" + t);
            Files.write(new File(tools, t).toPath(), text.getBytes(StandardCharsets.UTF_8));
            settings.append(text);
        }
        File[] steps = flows.listFiles();
        if (steps != null) {
            Arrays.sort(steps);
            for (File s : steps) {
                if (s.getName().endsWith(".flow")) {
                    settings.append(s.getName()).append(new String(Files.readAllBytes(s.toPath()),
                            StandardCharsets.UTF_8));
                }
            }
        }
        final File baseDir = new File(out, BASE + File.separator + sha.substring(0, 12) + "-"
                + Hash.shortHash(settings.toString()));
        // Captured beside the ones the last report shows, and put in their place with the new report: until
        // then, and when this fails, that one still has the pictures it is about.
        final File next = new File(out, "next");
        if (next.isDirectory()) {
            Proc.deleteTree(next);
        }
        final File current = new File(out, "current");
        final File again = new File(out, "again");
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            // One build at a time: two write the same local repository, and on a machine that
            // has never built, both install the build client. Only the captures overlap.
            buildCurrent(now);
            Future<Void> before = pool.submit(new Callable<Void>() {
                @Override
                public Void call() throws IOException {
                    captureBase(now, sha, baseDir, tools);
                    return null;
                }
            });
            Future<Void> second = pool.submit(new Callable<Void>() {
                @Override
                public Void call() throws IOException {
                    capture(now, new File(next, "again"), again, tools);
                    return null;
                }
            });
            phase("capturing the screens as they are now");
            capture(now, new File(next, "current"), current, tools);
            get(second);
            if (!before.isDone()) {
                phase("waiting for the base " + sha.substring(0, 10));
            }
            get(before);
        } finally {
            end(pool);
        }
        phase("comparing");
        final Map<String, String> about = new LinkedHashMap<String, String>();
        about.put("root", root.getPath());
        about.put("out", out.getPath());
        about.put("base", (base == null ? "" : base + " at ") + sha.substring(0, 10));
        about.put("sha", sha);
        about.put("against", "the working tree");
        about.put("everyScreen", String.valueOf(forms == null));
        describe(about);
        if (review != null) {
            about.put("reviewFile", review.getAbsolutePath());
        }
        if (BaseTree.isUntouched(root, sha)) {
            about.put("note", "the working tree is exactly " + sha.substring(0, 10) + ", so there was nothing to "
                    + "compare. To compare a finished change, name what it goes into: cn1.uidiff.base=origin/main");
        }
        Report r = replace(out, new Comparison() {
            @Override
            public Report compare() throws IOException {
                Report made = UiDiffRun.compare(new Capture(baseDir), new Capture(current), new Capture(again),
                        SourceChanges.read(root, sha), about, new File(out, REPORT));
                // Part of the result: with another run's options, "Compare Again" would build something else.
                rememberBuild();
                return made;
            }
        });
        prune(baseDir);
        return r;
    }

    /// Makes a report of what is in place.
    interface Comparison {
        Report compare() throws IOException;
    }

    /// Puts the captures in `next` in the place of the last ones and compares them. When that fails, for want
    /// of memory or of room on the disk, the last result is put back.
    static Report replace(File out, Comparison of) throws IOException {
        File last = new File(out, LAST);
        File next = new File(out, "next");
        Proc.mkdirs(last);
        boolean done = false;
        try {
            for (String part : RESULT) {
                if (new File(out, part).exists()) {
                    Files.move(new File(out, part).toPath(), new File(last, part).toPath());
                }
            }
            for (String part : new String[]{"current", "again"}) {
                Files.move(new File(next, part).toPath(), new File(out, part).toPath());
            }
            for (File made : bases(next)) {
                if (base(out, made).exists()) {
                    Proc.mkdirs(new File(last, BASE));
                    Files.move(base(out, made).toPath(), base(last, made).toPath());
                }
                Proc.mkdirs(new File(out, BASE));
                Files.move(made.toPath(), base(out, made).toPath());
            }
            Report r = of.compare();
            done = true;
            return r;
        } finally {
            if (done) {
                Proc.deleteTree(next);
                // Under this name it is nothing a later run would put back, also when this one ends here.
                Files.move(last.toPath(), next.toPath());
                Proc.deleteTree(next);
            } else {
                restore(out);
            }
        }
    }

    /// Puts back what `replace` took away, also for a run that was ended while it compared.
    private static void restore(File out) throws IOException {
        File last = new File(out, LAST);
        if (new File(last, REPORT).exists() && !new File(last, BUILD).exists()) {
            // Nobody wrote down how that one was built, so what is there is from the one that was not finished.
            Files.deleteIfExists(new File(out, BUILD).toPath());
        }
        for (int i = RESULT.length - 1; i >= 0; i--) {
            String part = RESULT[i];
            File was = new File(last, part);
            if (was.exists()) {
                Proc.deleteTree(new File(out, part));
                Files.move(was.toPath(), new File(out, part).toPath());
            }
        }
        for (File was : bases(last)) {
            Proc.deleteTree(base(out, was));
            Files.move(was.toPath(), base(out, was).toPath());
        }
        Proc.deleteTree(last);
    }

    /// The captures of a base that are in `dir`: in `next` one that takes the place of an earlier try.
    private static File[] bases(File dir) {
        File[] all = new File(dir, BASE).listFiles();
        return all == null ? new File[0] : all;
    }

    private static File base(File dir, File named) {
        return new File(new File(dir, BASE), named.getName());
    }

    /// Ends what `pool` still does and waits until it has: after a failure that is mostly the build of the
    /// base, and the next run would start another in the same directory.
    static void end(ExecutorService pool) {
        pool.shutdownNow();
        try {
            pool.awaitTermination(1, TimeUnit.MINUTES);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /// Compares two captures and writes the report into `reportDir`.
    static Report compare(Capture before, Capture after, Capture again, SourceChanges changes,
            Map<String, String> about, File reportDir) throws IOException {
        // Beside the pictures of the report that is there: until this one is written, that is the last result.
        File json = new File(reportDir, "report.json");
        String[] into = {"diff", "diff-2"};
        int free = isInUse(json, into[0]) ? 1 : 0;
        clear(new File(reportDir, into[free]));
        Capture.shareIgnored(!"false".equals(about.get("everyScreen")), before, after, again);
        List<ScreenDiff> screens = new ArrayList<ScreenDiff>();
        for (String[] names : pair(before, after)) {
            ScreenDiff d = ScreenDiff.compare(names[0], names[1], names[2], before, after, again,
                    new File(reportDir, into[free]));
            for (Change c : d.changes) {
                if (changes != null && !c.unstable && c.follows == null) {
                    c.causes.addAll(changes.explain(c, d.cls));
                }
            }
            d.letGo();
            screens.add(d);
        }
        Report r = Report.of(about, withoutReached(screens));
        r.json.put("variants", new org.json.JSONArray(after.variants));
        r.write(json);
        clear(new File(reportDir, into[1 - free]));
        return r;
    }

    /// `all` but the forms that cannot be shown by themselves and that a flow shows: those have been
    /// compared, under the name the flow gave the picture. One whose constructor was given an argument
    /// by the change could be shown before, so for that one the flow has to show both sides.
    private static List<ScreenDiff> withoutReached(List<ScreenDiff> all) {
        Set<String> shown = new HashSet<String>();
        Set<String> compared = new HashSet<String>();
        for (ScreenDiff d : all) {
            if (!ScreenDiff.UNCOVERED.equals(d.state) && !ScreenDiff.UNCOMPARED.equals(d.state)) {
                shown.add(d.cls);
                if (!ScreenDiff.ADDED.equals(d.state) && !ScreenDiff.REMOVED.equals(d.state)) {
                    compared.add(d.cls);
                }
            }
        }
        List<ScreenDiff> out = new ArrayList<ScreenDiff>();
        for (ScreenDiff d : all) {
            if (!(ScreenDiff.UNCOVERED.equals(d.state) && shown.contains(d.origin)
                    || ScreenDiff.UNCOMPARED.equals(d.state) && d.needsFlow && compared.contains(d.origin))) {
                out.add(d);
            }
        }
        return out;
    }

    /// Whether the pictures the report in `json` names are in the directory `name`.
    private static boolean isInUse(File json, String name) {
        try {
            for (JSONObject s : Report.objects(Report.read(json).json.getJSONArray("screens"))) {
                JSONObject shots = s.getJSONObject("shots");
                for (String variant : shots.keySet()) {
                    JSONObject film = shots.getJSONObject(variant).optJSONObject("film");
                    String diff = shots.getJSONObject(variant).optString("diff", film == null ? ""
                            : film.optString("sheet"));
                    if (diff.length() > 0) {
                        return name.equals(new File(diff).getParentFile().getName());
                    }
                }
            }
        } catch (IOException | org.json.JSONException none) {
            // Then there is no result to keep.
            return false;
        }
        return false;
    }

    /// Deletes the pictures an earlier comparison wrote into `dir`, and nothing else: the directory is in one that
    /// a person can name.
    private static void clear(File dir) throws IOException {
        File[] pictures = dir.listFiles();
        if (pictures != null) {
            for (File f : pictures) {
                if (f.getName().endsWith(".diff.png")) {
                    Files.delete(f.toPath());
                }
            }
        }
    }

    /// Which screen of one side is which of the other, as {name, name before, name after}. A
    /// form is known by its class: its simple name is only its name while no other form has it.
    static List<String[]> pair(Capture before, Capture after) {
        Map<String, String> byClass = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Capture.Screen> e : before.screens.entrySet()) {
            if ("form".equals(e.getValue().source)) {
                byClass.put(e.getValue().origin, e.getKey());
            }
        }
        Map<String, String> was = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Capture.Screen> e : after.screens.entrySet()) {
            String there = "form".equals(e.getValue().source) ? byClass.get(e.getValue().origin) : null;
            if (there != null) {
                was.put(e.getKey(), there);
            }
        }
        for (String name : after.screens.keySet()) {
            // The same name and another class is a form that moved to another package.
            if (!was.containsKey(name) && before.screens.containsKey(name) && !was.containsValue(name)) {
                was.put(name, name);
            }
        }
        List<String[]> out = new ArrayList<String[]>();
        for (String name : after.screens.keySet()) {
            out.add(new String[]{name, was.get(name), name});
        }
        for (Map.Entry<String, Capture.Screen> e : before.screens.entrySet()) {
            if (!was.containsValue(e.getKey())) {
                out.add(new String[]{after.screens.containsKey(e.getKey())
                        ? e.getValue().origin.replace('.', '_').replace('$', '_') : e.getKey(), e.getKey(), null});
            }
        }
        return out;
    }

    /// The build arguments that can change what is built: not where Maven keeps its files or
    /// whether it may use the network, or the window and a build would each capture the base.
    static List<String> content(List<String> args) throws IOException {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            if ("-s".equals(a) || "-gs".equals(a) || "-t".equals(a) || "--settings".equals(a)
                    || "--global-settings".equals(a) || "--gradle-user-home".equals(a) || "-g".equals(a)) {
                i++;
            } else if (INIT.equals(a) && i + 1 < args.size() && new File(args.get(i + 1)).isFile()) {
                // What it does, wherever it is.
                i++;
                out.add(new String(Files.readAllBytes(new File(args.get(i)).toPath()), StandardCharsets.UTF_8));
            } else if (!"-o".equals(a) && !"--offline".equals(a) && !"--update-snapshots".equals(a)
                    && !"--no-snapshot-updates".equals(a) && !a.startsWith("-Dmaven.repo.local=")
                    && !a.startsWith("-Dcn1.uidiff.")) {
                out.add(a);
            }
        }
        return out;
    }

    private static void get(Future<Void> f) throws IOException {
        try {
            f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) {
                throw (IOException) cause;
            }
            throw new IOException(cause);
        }
    }

    private void buildCurrent(Project now) throws IOException {
        if (classpath != null && classes != null) {
            now.classpath = classpath;
            now.classes = classes;
            return;
        }
        phase("building the working tree");
        now.build(maven, buildArgs, new File(out, "build-current.log"));
    }

    void captureBase(Project now, String sha, File dir, File tools) throws IOException {
        if (new File(dir, DONE).isFile()) {
            return;
        }
        File src = new File(out, "base-src" + File.separator + sha.substring(0, 12));
        if (src.isDirectory()) {
            Proc.deleteTree(src);
        }
        phase("building the base " + sha.substring(0, 10));
        File exported = BaseTree.export(root, sha, src);
        Project then = now.asOf(exported);
        buildBase(then, new File(out, "build-base.log"));
        phase("capturing the base " + sha.substring(0, 10));
        File made = base(new File(out, "next"), dir);
        Proc.mkdirs(dir.getParentFile());
        capture(then, made, dir, tools);
        // A screen the capture did not get to may only have met a busy machine, so the base is
        // captured once more the next time. Once: one that never comes is not worth a build each run.
        File retried = new File(dir.getPath() + RETRIED);
        if (retried.createNewFile() && new Capture(made).isIncomplete()) {
            phase("the base has screens that were not captured; the next run tries them again");
        } else {
            Files.write(new File(made, DONE).toPath(), sha.getBytes(StandardCharsets.UTF_8));
        }
        if (!dir.exists()) {
            Files.move(made.toPath(), dir.toPath());
        }
        // Else the last report can be about an earlier try of this, whose pictures stay until there is a new one.
        // The pictures are what a later run needs; the tree and its build can be large.
        try {
            Proc.deleteTree(src);
        } catch (IOException held) {
            // On Windows a build daemon that is still up holds files in it, and the next run deletes it.
            System.err.println("ui-diff: " + src + " is still in use: " + held.getMessage());
        }
    }

    /// Captures `p` into `dir`. Its log is beside `named`, where it is looked for.
    private void capture(Project p, File dir, File named, File tools) throws IOException {
        if (dir.isDirectory()) {
            Proc.deleteTree(dir);
        }
        Proc.mkdirs(dir);
        File cp = new File(named.getParentFile(), named.getName() + ".classpath");
        Files.write(cp.toPath(), p.classpath.getBytes(StandardCharsets.UTF_8));
        List<String> cmd = new ArrayList<String>(display());
        cmd.add(java());
        cmd.add(new File(tools, TOOLS[0]).getAbsolutePath());
        cmd.addAll(Arrays.asList(p.mainClass, "--cp", "@" + cp.getAbsolutePath(), "--classes",
                p.classes, "--out", dir.getAbsolutePath(), "--tools", tools.getAbsolutePath(),
                "--flows", flows.getAbsolutePath(), "--stable", "--no-lint", "--jobs", String.valueOf(jobs())));
        option(cmd, "--sizes", sizes);
        option(cmd, "--modes", modes);
        option(cmd, "--forms", forms);
        if (isOn(transitions)) {
            cmd.add("--transitions");
        }
        File log = new File(named.getParentFile(), named.getName() + ".log");
        Proc.run(p.module, log, cmd);
        // The directory was empty, and the list is written once every size was captured. The
        // exit status says less: xvfb-run answers with its own when it cannot clean up.
        if (!new File(dir, "screens.tsv").isFile()) {
            throw new IOException("capturing " + p.root + " failed; the end of " + log + ":\n" + Proc.tail(log));
        }
    }

    private static boolean isOn(String value) {
        return value != null && "true".equalsIgnoreCase(value.trim());
    }

    private static void option(List<String> cmd, String name, String value) {
        if (value != null && value.trim().length() > 0) {
            cmd.add(name);
            cmd.add(value.trim());
        }
    }

    /// Three captures can run at once, so each gets a share of the machine.
    private static int jobs() {
        return Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 3));
    }

    /// An older release can need a display to compile a stylesheet, which this one does not.
    void buildBase(Project then, File log) throws IOException {
        try {
            then.build(maven, buildArgs, log);
        } catch (IOException e) {
            if (!new String(Files.readAllBytes(log.toPath()), StandardCharsets.ISO_8859_1).contains(NO_DISPLAY)) {
                throw e;
            }
            then.through.addAll(display());
            then.build(maven, buildArgs, log);
        }
    }

    /// The simulator needs a display; a Linux server without one gets a virtual one.
    private static List<String> display() throws IOException {
        List<String> cmd = new ArrayList<String>();
        String os = System.getProperty("os.name", "");
        if (!os.startsWith("Linux") || System.getenv("DISPLAY") != null || System.getenv("WAYLAND_DISPLAY") != null) {
            return cmd;
        }
        for (String dir : String.valueOf(System.getenv("PATH")).split(File.pathSeparator)) {
            if (new File(dir, "xvfb-run").canExecute()) {
                cmd.add("xvfb-run");
                // From a number of its own: -a looks for a free display and takes it later, so
                // captures that start together from the same number can pick the same one.
                cmd.add("-n");
                cmd.add(String.valueOf(DISPLAYS.getAndIncrement()));
                cmd.add("-a");
                return cmd;
            }
        }
        throw new IOException("the screens are drawn by the simulator, which needs a display, and this machine has "
                + "none. Install Xvfb and run this again: apt-get install xvfb (Debian, Ubuntu) or dnf install "
                + "xorg-x11-server-Xvfb (Fedora)");
    }

    /// A JDK the simulator runs on: this one, or the one `JAVA_HOME` names.
    private static String java() throws IOException {
        String version = System.getProperty("java.specification.version", "");
        String home = System.getProperty("java.home");
        if (version.startsWith("1.")) {
            home = System.getenv("JAVA17_HOME");
            if (home == null) {
                throw new IOException("the simulator runs on JDK 11 through 25 and this is Java " + version
                        + "; run the build on one of those (Azul Zulu from https://www.azul.com/downloads/?package=jdk), or name one "
                        + "in JAVA17_HOME");
            }
        }
        return new File(home, "bin" + File.separator + "java").getPath();
    }

    /// Drops the base captures used longest ago.
    private static void prune(File used) throws IOException {
        if (!used.setLastModified(System.currentTimeMillis())) {
            return;
        }
        File[] all = used.getParentFile().listFiles();
        if (all == null) {
            return;
        }
        List<File> dirs = new ArrayList<File>();
        for (File f : all) {
            if (f.isDirectory()) {
                dirs.add(f);
            }
        }
        java.util.Collections.sort(dirs, new java.util.Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        for (int i = KEPT_BASES; i < dirs.size(); i++) {
            Proc.deleteTree(dirs.get(i));
            for (String ext : new String[]{".log", ".classpath", RETRIED}) {
                Files.deleteIfExists(new File(dirs.get(i).getPath() + ext).toPath());
            }
        }
    }
}
