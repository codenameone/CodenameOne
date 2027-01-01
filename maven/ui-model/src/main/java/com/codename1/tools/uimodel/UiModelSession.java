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

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/// The comparison of one project, asked one request at a time: how the visualizer reads and
/// reviews the same report and the same `ui-review.jsonl` the command line does.
///
/// Requests are `screens`, `screen NAME|ID`, `parts JSON`, `verdict JSON` and `run`; each is
/// answered by one JSON object, a failure by one with an `error`. The report is read again on every
/// request, so a run started elsewhere shows up.
public final class UiModelSession {
    static final String PERSON = "person";
    static final String AGENT = "agent";

    private final File root;
    private final String base;
    private final File out;
    /// Held while the page is written.
    private final Object page = new Object();
    private UiDiffRun running;

    public UiModelSession(File root, String base) {
        this.root = root;
        this.base = base;
        this.out = outputDir(root);
    }

    /// Whether `root` is a Codename One application, or the root of one.
    public static boolean isApplication(File root) {
        try {
            return new Project(root, null).mainClass.length() > 0;
        } catch (IOException e) {
            return false;
        }
    }

    /// Where a project's comparisons go: under `target`, or `build` in a Gradle project.
    public static File outputDir(File root) {
        String dir = new File(root, "pom.xml").isFile() || !hasGradle(root) ? "target" : "build";
        return new File(new File(root, dir), "cn1-ui-diff");
    }

    private static boolean hasGradle(File root) {
        return new File(root, "build.gradle").isFile() || new File(root, "build.gradle.kts").isFile()
                || new File(root, "settings.gradle").isFile() || new File(root, "settings.gradle.kts").isFile();
    }

    static File reportFile(File out) {
        return new File(out, "report" + File.separator + "report.json");
    }

    /// Reads the report in `out`. A project can be renamed, or copied with all that it built, and
    /// the paths in its report are then those of the project it was: a verdict must not go there.
    static Report open(File out) throws IOException {
        Report r = Report.read(reportFile(out));
        String root = r.json.optString("root");
        String was = r.json.optString("out");
        String is = out.getCanonicalPath();
        if (was.equals(is) || !was.startsWith(root + File.separator) || !is.endsWith(was.substring(root.length()))) {
            return r;
        }
        String home = is.substring(0, is.length() - was.length() + root.length());
        JSONObject here = new JSONObject(r.json.toString().replace(start(root), start(home)));
        return new Report(here.put("root", home));
    }

    /// How a path under `dir` starts in JSON.
    private static String start(String dir) {
        String quoted = JSONObject.quote(dir + File.separator);
        return quoted.substring(0, quoted.length() - 1);
    }

    /// The verdicts that go with a report: `ui-review.jsonl` in the project, unless the run
    /// that wrote the report was given another file.
    static Review review(Report report, File root) throws IOException {
        String given = report.json.optString("reviewFile");
        File file = given.length() > 0 ? new File(given) : new File(root, "ui-review.jsonl");
        String sha = report.json.optString("sha");
        return new Review(file, sha.length() == 0 ? Collections.<String>emptyList() : BaseTree.lines(root, sha, file));
    }

    /// The commit the last comparison was made with, or null.
    public String comparedWith() {
        try {
            return base(open(out).json.optString("sha"));
        } catch (IOException | JSONException none) {
            return null;
        }
    }

    /// What to compare the code with beside screens that were compared with `sha`, or null. There may be no such
    /// commit; and once another branch is checked out, it says nothing about the code that is here now.
    public String base(String sha) {
        return sha.matches("[0-9a-f]{11,64}") && BaseTree.isBehindHead(root, sha) ? sha.substring(0, 10) : null;
    }

    /// What a `run` is doing, or null. Safe to call from any thread while one is going.
    public String progress() {
        UiDiffRun r;
        synchronized (this) {
            r = running;
        }
        return r == null ? null : r.progress();
    }

    /// Answers one request.
    public String ask(String request) {
        try {
            String req = request.trim();
            if ("run".equals(req)) {
                return run();
            }
            Report report = open(out);
            Review review = review(report, root);
            if (req.startsWith("verdict ")) {
                JSONObject v = new JSONObject(req.substring(8));
                // One entry of the window's list can stand for many changes, and is decided on as one.
                List<String> targets = v.has("targets") ? Report.strings(v.getJSONArray("targets"))
                        : Arrays.asList(v.getString("target"));
                String look = v.optString("look");
                for (String target : targets) {
                    // All of them or none.
                    decidable(report, target, look);
                }
                // Only the window says it is a person; whoever leaves the role out is not one.
                String role = v.optString("role", AGENT);
                for (String target : targets) {
                    record(report, review, v.getString("verdict"), target, v.optString("by", PERSON.equals(role)
                            ? System.getProperty("user.name", "reviewer") : AGENT), role, v.optString("reason"));
                }
                writePage();
                return report.withReview(review).toString();
            }
            JSONObject all = report.withReview(review);
            if (req.startsWith("screen ")) {
                JSONObject s = new Report(all).find(req.substring(7).trim());
                if (s == null) {
                    return error("no screen or change " + req.substring(7).trim());
                }
                JSONArray causes = new JSONArray();
                for (JSONObject c : Report.objects(all.getJSONArray("causes"))) {
                    if (Report.strings(c.getJSONArray("screens")).contains(s.getString("name"))) {
                        causes.put(c);
                    }
                }
                return s.put("causeList", causes).toString();
            }
            if (req.startsWith("parts ")) {
                JSONObject of = new JSONObject(req.substring(6));
                return parts(new Report(all), of.getString("screen"), of.getString("variant"), of.optInt("ms", -1));
            }
            return "screens".equals(req) ? all.toString() : error("unknown request " + req);
        } catch (IOException | JSONException e) {
            return error(e.getMessage());
        }
    }

    /// Every component a screen shows on either side, changed or not: what it is, and where.
    ///
    /// @param ms of a frame of the film that leads to the screen, or -1 for the screen. The answer then also
    ///     has the `diff` of the two frames, as a picture.
    private String parts(Report report, String name, String variant, int ms) throws IOException {
        JSONObject screen = report.find(name);
        if (screen == null) {
            return error("no screen or change " + name);
        }
        JSONObject shot = screen.getJSONObject("shots").optJSONObject(variant);
        JSONObject answer = new JSONObject();
        List<File> frames = new ArrayList<File>();
        for (String side : new String[]{"before", "after"}) {
            JSONArray list = new JSONArray();
            Map<Node, Integer> listed = new IdentityHashMap<Node, Integer>();
            String picture = shot == null ? "" : ms < 0 ? shot.optString(side) : frame(shot, side, ms);
            File model = new File(picture.replaceAll("\\.png$", ".tsv")).getCanonicalFile();
            // The report does not get to name a file elsewhere.
            if (picture.length() > 0 && model.isFile() && model.toPath().startsWith(out.getCanonicalFile().toPath())) {
                for (Node n : FormModel.read(model).nodes) {
                    if (!n.isInvisible() && n.w > 0 && n.h > 0) {
                        // Padding and margin are top, right, bottom and left, in pixels as the box is.
                        JSONObject part = new JSONObject().put("what", n.describe())
                                .put("box", new JSONArray(n.bounds())).put("key", n.key);
                        for (Node p = n.parent; p != null; p = p.parent) {
                            if (listed.containsKey(p)) {
                                part.put("in", listed.get(p));
                                break;
                            }
                        }
                        listed.put(n, Integer.valueOf(list.length()));
                        list.put(part.put("padding", n.padding).put("margin", n.margin));
                    }
                }
            }
            answer.put(side, list);
            File frame = new File(picture).getCanonicalFile();
            if (ms >= 0 && frame.isFile() && frame.toPath().startsWith(out.getCanonicalFile().toPath())) {
                frames.add(frame);
            }
        }
        if (frames.size() == 2) {
            BufferedImage before = ImageIO.read(frames.get(0));
            BufferedImage after = ImageIO.read(frames.get(1));
            // A file for each: while a film plays, the window asks for the next before it has read this one.
            File diff = new File(reportFile(out).getParentFile(), "frame." + Hash.of(frames.toString(), 12)
                    + ".diff.png").getCanonicalFile();
            ImageIO.write(PixelDiff.compare(before, after).picture(after), "png", diff);
            answer.put("diff", diff.getPath());
        }
        double density = density(report.json.optString("run.sizes"), variant);
        if (density > 0) {
            answer.put("density", density);
        }
        return answer.toString();
    }

    /// The picture that a side of a shot shows at `ms` of its film, or empty.
    private static String frame(JSONObject shot, String side, int ms) {
        JSONObject film = shot.optJSONObject("film");
        film = film == null ? null : film.optJSONObject(side);
        if (film == null) {
            // A side that was not filmed shows its screen at rest all along.
            return shot.optString(side);
        }
        String picture = "";
        for (JSONObject f : Report.objects(film.getJSONArray("frames"))) {
            if (picture.length() == 0 || f.getInt("ms") <= ms) {
                picture = f.getString("picture");
            }
        }
        return picture;
    }

    /// Pixels to a millimeter in the pictures of a variant, or 0 when the run did not say:
    /// `phone=390x844@6:ios,desktop=1280x800@3.78`.
    static double density(String sizes, String variant) {
        String name = variant.substring(0, Math.max(0, variant.lastIndexOf('-')));
        for (String size : sizes.split(",")) {
            int is = size.indexOf('=');
            int at = size.indexOf('@');
            if (is > 0 && at > is && name.equals(size.substring(0, is).trim())) {
                try {
                    return Double.parseDouble(size.substring(at + 1).split(":")[0].trim());
                } catch (NumberFormatException wrong) {
                    return 0;
                }
            }
        }
        return 0;
    }

    private void writePage() throws IOException {
        synchronized (page) {
            writePage(out, root);
        }
    }

    /// Writes the page of the comparison that is in `out` by now, which can be another than the one a verdict was
    /// just given on. A shell and the window can do this at once, and a run can end meanwhile: whoever wrote looks
    /// whether it is still the last word, so the last one to write has everything.
    static void writePage(File out, File root) throws IOException {
        File from = reportFile(out);
        String was;
        String is;
        do {
            try {
                was = stamp(from);
                Report report = open(out);
                File verdicts = review(report, root).getFile();
                was += stamp(verdicts);
                report.writePage(new File(out, UiModelCLI.PAGE), review(report, root));
                is = stamp(from) + stamp(verdicts);
            } catch (IOException e) {
                if (from.isFile()) {
                    throw e;
                }
                // The run that has taken it away writes a page when it is done.
                return;
            }
        } while (!was.equals(is));
    }

    private static String stamp(File file) {
        return file.length() + " " + file.lastModified() + " ";
    }

    /// Closing the window ends this program and not the build it is waiting for.
    private static Thread stopper() {
        return new Thread("ui-diff end") {
            @Override
            public void run() {
                Proc.stopForGood();
            }
        };
    }

    private String run() throws IOException {
        UiDiffRun r = new UiDiffRun();
        r.root = root;
        r.base = base;
        r.out = out;
        r.again = true;
        synchronized (this) {
            running = r;
        }
        Thread end = stopper();
        Runtime.getRuntime().addShutdownHook(end);
        try {
            // As the command line does, which goes on from here: the result is one and the same.
            r.run();
            writePage();
            File jar = new File(out, UiModelCLI.JAR);
            if (!jar.isFile()) {
                UiModelCLI.writeJar(jar);
            }
        } finally {
            synchronized (this) {
                running = null;
            }
            try {
                Runtime.getRuntime().removeShutdownHook(end);
            } catch (IllegalStateException ending) {
                System.err.println("ui-diff: stopped");
            }
        }
        return ask("screens");
    }

    static String error(String message) {
        return new JSONObject().put("error", String.valueOf(message)).toString();
    }

    /// What a verdict on a screen or a change is on, which is an error if there is nothing.
    ///
    /// @param look the `look` of the screen when it was looked at, or empty for one who does not say. That is
    ///     allowed: whoever types an id made the comparison, or has just read it, and nothing else replaces it. The
    ///     verdict holds for the prints it was recorded with and no others, and the command line lists what those
    ///     are of. The window gives the look and `show` prints it, so where it is known it is checked.
    static List<JSONObject> decidable(Report report, String target, String look) throws IOException {
        JSONObject screen = report.find(target);
        if (look.length() > 0 && (screen == null || !look.equals(Report.look(screen)))) {
            // A build can have compared again while the window showed the last result.
            throw new IOException("the screens were compared again since this was shown, and it is not the same "
                    + "now: look at it once more");
        }
        if (screen == null) {
            throw new IOException("no screen or change " + target);
        }
        List<JSONObject> changes = new ArrayList<JSONObject>();
        JSONObject one = Report.change(screen, target);
        for (JSONObject c : one == null ? Report.changes(screen) : Arrays.asList(one)) {
            if (one != null || !c.getBoolean("unstable")) {
                changes.add(c);
            }
        }
        if (changes.isEmpty()) {
            throw new IOException(screen.getString("name") + " has no changes to decide on; it is "
                    + screen.getString("state"));
        }
        return changes;
    }

    /// Records a verdict on a screen, all of its changes, or on one change by its id. Returns
    /// the name of the screen it was recorded for.
    static String record(Report report, Review review, String verdict, String target, String by, String role,
            String reason) throws IOException {
        if (!Arrays.asList(Review.APPROVED, Review.REJECTED, Review.COMMENT).contains(verdict)) {
            throw new IOException("a verdict is approved, rejected or comment, not " + verdict);
        }
        if (!PERSON.equals(role) && !AGENT.equals(role)) {
            throw new IOException("a role is " + PERSON + " or " + AGENT + ", not " + role);
        }
        if (reason.trim().length() == 0 && !Review.APPROVED.equals(verdict)) {
            throw new IOException("say why: a rejection or a comment needs a reason");
        }
        List<JSONObject> changes = decidable(report, target, "");
        JSONObject screen = report.find(target);
        // What only follows from a change is decided with it.
        boolean withFollowers = Report.change(screen, target) != null && !Review.COMMENT.equals(verdict);
        review.add(verdict, by, role, screen, reason, changes, withFollowers ? Report.followers(screen, target)
                : Collections.<JSONObject>emptyList());
        return screen.getString("name");
    }
}
