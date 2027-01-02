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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// Films of an action, compared from two captures.
class FilmTest {
    private static final String LATE =
            "laid-out\t48\tLabel one\tcom.example.Cart\tCart.java\t3\tlaid out while it was moving";

    @TempDir
    Path tmp;
    private Path root;
    private Screens.Side before;
    private Screens.Side after;

    @BeforeEach
    void screens() throws IOException {
        root = tmp.resolve("app");
        Files.createDirectories(root.resolve("src/main/java/com/example"));
        Files.write(root.resolve("src/main/java/com/example/Cart.java"), ("package com.example;\nclass Cart {\n"
                + "    void late() { revalidate(); }\n}\n").getBytes(StandardCharsets.UTF_8));
        before = new Screens.Side(tmp.resolve("before").toFile()).add("Cart", frame(100));
        after = new Screens.Side(tmp.resolve("after").toFile()).add("Cart", frame(100));
    }

    private static Screens.C[] frame(int y) {
        return new Screens.C[]{Screens.form(), Screens.label(1, y, "one")};
    }

    /// A film in which a label goes down to 100, `ys` a frame, with `more` lines in its list.
    private static void film(Screens.Side side, int end, int[] ys, String... more) throws IOException {
        File dir = new File(side.dir, "phone-light/Cart.film");
        Files.createDirectories(dir.toPath());
        StringBuilder list = new StringBuilder("# cn1-film v1\nEND\t" + end + "\trest\nTRACE\t"
                + (Arrays.asList(more).contains("old") ? 0 : 1) + "\n");
        for (int i = 0; i < ys.length; i++) {
            String name = String.format(Locale.ROOT, "%04d", Integer.valueOf(i * 48));
            list.append("FRAME\t").append(i * 48).append('\n');
            Files.write(new File(dir, name + ".tsv").toPath(), Screens.tsv(frame(ys[i])).getBytes(StandardCharsets.UTF_8));
            ImageIO.write(Screens.picture(frame(ys[i])), "png", new File(dir, name + ".png"));
        }
        for (String m : more) {
            if (m.contains("\t")) {
                list.append(m.startsWith("PLAYED") ? m : "PROBLEM\t" + m).append('\n');
            }
            if (m.startsWith("laid-out")) {
                ImageIO.write(Screens.picture(frame(100)), "png", new File(dir, "flash-00" + m.split("\t")[1] + ".png"));
            }
        }
        Files.write(new File(dir, "film.tsv").toPath(), list.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static final int[] WAY = {0, 40, 80, 100};

    private Report compare(Screens.Side again) throws IOException {
        return compare(again, "src/main/java/com/example/Cart.java");
    }

    private Report compare(Screens.Side again, String... paths) throws IOException {
        Map<String, String> about = new LinkedHashMap<String, String>();
        about.put("root", root.toString());
        about.put("out", tmp.toFile().getCanonicalPath());
        SourceChanges sources = new SourceChanges(root.toFile());
        for (String path : paths) {
            sources.source(path);
        }
        return UiDiffRun.compare(new Capture(before.dir), new Capture(after.dir), again == null ? null
                : new Capture(again.dir), sources, about, tmp.resolve("report").toFile());
    }

    private static List<JSONObject> changes(Report r) throws IOException {
        return Report.changes(r.find("Cart"));
    }

    @Test
    void theSameFilmIsNoChange() throws IOException {
        film(before, 144, WAY);
        film(after, 144, WAY);
        Report r = compare(null);
        assertEquals("unchanged", r.find("Cart").getString("state"), r.json.toString(1));
        assertTrue(r.unexpected(Collections.<String>emptyList()).isEmpty());
    }

    @Test
    void anotherLengthAndAnotherTransitionAreOneChange() throws IOException {
        film(before, 144, WAY, "PLAYED\tfade 300 ms");
        film(after, 192, new int[]{0, 20, 50, 80, 100}, "PLAYED\tfade 400 ms");
        Report r = compare(null);
        assertEquals(1, changes(r).size(), r.json.toString(1));
        String summary = changes(r).get(0).getString("summary");
        assertTrue(summary.contains("144 ms -> 192 ms") && summary.contains("fade 300 ms -> fade 400 ms"), summary);
        assertTrue(new File(r.find("Cart").getJSONObject("shots").getJSONObject("phone-light").getJSONObject("film")
                .getString("sheet")).isFile());
    }

    @Test
    void motionThatIsGoneOrNewOrOtherIsNamed() throws IOException {
        film(before, 144, WAY);
        film(after, 144, new int[]{100, 100, 100, 100});
        assertTrue(changes(compare(null)).get(0).getString("summary").contains("no longer moves: Label \"one\""));
        film(before, 144, new int[]{100, 100, 100, 100});
        film(after, 144, WAY);
        assertTrue(changes(compare(null)).get(0).getString("summary").contains("moves now: Label \"one\""));
        film(before, 144, new int[]{0, 10, 20, 100});
        assertTrue(changes(compare(null)).get(0).getString("summary").contains("moves another way: Label \"one\""));
    }

    @Test
    void whatTwoFilmsOfTheSameCodeDoNotAgreeOnIsNoChange() throws IOException {
        Screens.Side again = new Screens.Side(tmp.resolve("again").toFile()).add("Cart", frame(100));
        film(before, 144, WAY);
        film(after, 144, new int[]{0, 10, 20, 100});
        film(again, 144, new int[]{0, 70, 90, 100});
        Report r = compare(again);
        assertEquals("unstable", r.find("Cart").getString("state"), r.json.toString(1));
        // But a transition that is another in both is one.
        film(after, 144, new int[]{0, 10, 20, 100}, "PLAYED\tslide 300 ms");
        film(again, 144, new int[]{0, 70, 90, 100}, "PLAYED\tslide 300 ms");
        r = compare(again);
        assertEquals("changed", r.find("Cart").getString("state"), r.json.toString(1));
        assertFalse(changes(r).get(0).getString("summary").contains("moves another way"), r.json.toString(1));
    }

    @Test
    void aBrokenAnimationNamesItsLineAndFailsAlsoOnAScreenThatMayChange() throws IOException {
        film(before, 144, WAY);
        film(after, 144, WAY, LATE);
        Report r = compare(null);
        JSONObject broken = changes(r).get(0);
        assertEquals("broken", broken.getString("kind"));
        JSONObject cause = r.json.getJSONArray("causes").getJSONObject(0);
        assertEquals("src/main/java/com/example/Cart.java", cause.getString("file"));
        assertEquals(3, cause.getInt("line"));
        assertTrue(cause.getString("text").contains("revalidate()"), cause.toString());
        assertEquals(1, r.unexpected(Arrays.asList("Cart")).size());

        Review review = new Review(tmp.resolve("review.jsonl").toFile(), Collections.<String>emptyList());
        UiModelSession.record(r, review, "approved", broken.getString("id"), "me", "person", "");
        assertTrue(new Report(r.withReview(review)).unexpected(Arrays.asList("Cart")).isEmpty());
        // The line moved, and it is the same problem.
        film(after, 144, WAY, LATE.replace("\t3\t", "\t4\t"));
        assertEquals("approved", new Report(compare(null).withReview(review)).find("Cart").getString("review"));
    }

    @Test
    void aProblemTheBaseHasIsSaidAndIsNoChange() throws IOException {
        film(before, 144, WAY, LATE);
        film(after, 144, WAY, LATE);
        Report r = compare(null);
        assertEquals("unchanged", r.find("Cart").getString("state"));
        String text = ReportText.list(r.withReview(new Review(tmp.resolve("none").toFile(),
                Collections.<String>emptyList())));
        assertTrue(text.contains("UNCHANGED Cart\n  broken at the base too: Label one"), text);
        assertTrue(r.unexpected(Collections.<String>emptyList()).isEmpty());
    }

    @Test
    void aBaseOfAnOlderReleaseIsNotSaidToHaveBeenRight() throws IOException {
        film(before, 144, WAY, "old");
        film(after, 144, WAY, LATE);
        JSONObject film = compare(null).find("Cart").getJSONObject("shots").getJSONObject("phone-light")
                .getJSONObject("film");
        assertTrue(film.getString("note").contains("not known"), film.toString());
    }

    /// Of two labels that are wrong now the base had one, whose text was another.
    @Test
    void aProblemIsKnownByAnotherTextAndOnlyOnce() throws IOException {
        film(before, 144, WAY, LATE);
        String two = LATE.replace("Label one", "Label 1");
        assertTrue(!two.equals(LATE));
        film(after, 144, WAY, two);
        assertEquals("unchanged", compare(null).find("Cart").getString("state"));
        film(after, 144, WAY, two, LATE);
        List<JSONObject> broken = changes(compare(null));
        assertEquals(1, broken.size(), broken.toString());
        assertEquals("broken", broken.get(0).getString("kind"));
        assertTrue(broken.get(0).getString("summary").contains("Label 1"), broken.toString());
    }

    /// One frame is another every time. What was approved of the others does not cover what they are next.
    @Test
    void anApprovalHoldsForTheFramesThatWereSeen() throws IOException {
        film(before, 144, WAY);
        film(after, 144, new int[]{0, 44, 80, 100});
        Screens.Side again = new Screens.Side(tmp.resolve("again").toFile()).add("Cart", frame(100));
        film(again, 144, new int[]{0, 44, 84, 100});
        String first = changes(compare(again)).get(0).getJSONObject("prints").toString();
        assertEquals(first, changes(compare(again)).get(0).getJSONObject("prints").toString());
        film(after, 144, new int[]{0, 36, 80, 100});
        film(again, 144, new int[]{0, 36, 84, 100});
        assertNotEquals(first, changes(compare(again)).get(0).getJSONObject("prints").toString());
    }

    /// A release that has no animation clock takes the step of a flow and films nothing.
    @Test
    void aBaseThatCannotBeFilmedIsSaidToBeUnknown() throws IOException {
        film(after, 144, WAY);
        Report r = compare(null);
        JSONObject film = r.find("Cart").getJSONObject("shots").getJSONObject("phone-light").getJSONObject("film");
        assertTrue(film.getString("note").contains("not filmed"), film.toString());
        assertEquals("unchanged", r.find("Cart").getString("state"), r.json.toString(1));
    }

    @Test
    void aHintIsNeitherAChangeNorAFailure() throws IOException {
        film(before, 144, WAY);
        film(after, 144, WAY, "from-corner\t0\tLabel one\t-\t-\t0\tgrows out of the corner");
        Report r = compare(null);
        assertEquals("unchanged", r.find("Cart").getString("state"), r.json.toString(1));
        assertTrue(r.unexpected(Collections.<String>emptyList()).isEmpty());
    }

    @Test
    void aNewScreenWithABrokenAnimationIsBroken() throws IOException {
        film(after, 144, WAY, LATE);
        before = new Screens.Side(tmp.resolve("empty").toFile()).add("Other", frame(100));
        Report r = compare(null);
        assertEquals("added", r.find("Cart").getString("state"));
        assertEquals("added", changes(r).get(0).getString("kind"));
        assertEquals("broken", changes(r).get(1).getString("kind"));
        assertEquals(1, r.unexpected(Arrays.asList("Cart", "Other")).size());
    }

    @Test
    void aFlashIsAFrameForAMomentAndTheWindowGetsItsParts() throws IOException {
        film(before, 144, WAY);
        film(after, 144, WAY, LATE.replace("\t48\t", "\t64\t"));
        Files.createDirectories(root.resolve("target"));
        Path out = UiModelSession.outputDir(root.toFile()).toPath();
        Files.createDirectories(out);
        Files.move(tmp.resolve("before"), out.resolve("before"));
        Files.move(tmp.resolve("after"), out.resolve("after"));
        Report r = UiDiffRun.compare(new Capture(out.resolve("before").toFile()), new Capture(out.resolve("after")
                .toFile()), null, null, Collections.singletonMap("out", out.toFile().getCanonicalPath()),
                out.resolve("report").toFile());
        StringBuilder frames = new StringBuilder();
        for (JSONObject f : Report.objects(r.find("Cart").getJSONObject("shots").getJSONObject("phone-light")
                .getJSONObject("film").getJSONObject("after").getJSONArray("frames"))) {
            frames.append(f.getInt("ms")).append(':').append(new File(f.getString("picture")).getName()).append(' ');
        }
        assertEquals("0:0000.png 48:0048.png 64:flash-0064.png 80:0048.png 96:0096.png 144:0144.png ",
                frames.toString());
        UiModelSession session = new UiModelSession(root.toFile(), null);
        JSONObject parts = new JSONObject(session.ask("parts {\"screen\":\"Cart\",\"variant\":\"phone-light\","
                + "\"ms\":50}"));
        assertEquals(40, parts.getJSONArray("after").getJSONObject(1).getJSONArray("box").getInt(1), parts.toString());
        assertTrue(new File(parts.getString("diff")).isFile());
        assertNotNull(ImageIO.read(new File(parts.getString("diff"))));
    }

    private static final int[] LOW = {200, 200, 200, 200};

    /// A film of two labels, `a` and `b`, and the screen it ends on. What the flow ignores goes with each.
    private static Screens.Side two(Path dir, int[] a, int[] b, String ignored) throws IOException {
        Screens.Side side = new Screens.Side(dir.toFile()).add("Cart", both(a[3], b[3]));
        film(side, 144, a);
        for (int i = 0; i < a.length; i++) {
            String name = "phone-light/Cart.film/" + String.format(Locale.ROOT, "%04d", Integer.valueOf(i * 48));
            model(dir.resolve(name + ".tsv"), ignored, both(a[i], b[i]));
            ImageIO.write(Screens.picture(both(a[i], b[i])), "png", dir.resolve(name + ".png").toFile());
        }
        model(dir.resolve("phone-light/Cart.tsv"), ignored, both(a[3], b[3]));
        return side;
    }

    private static void model(Path file, String ignored, Screens.C... cs) throws IOException {
        Files.write(file, ((ignored == null ? "" : "IGNORE\t" + ignored + "\n") + Screens.tsv(cs))
                .getBytes(StandardCharsets.UTF_8));
    }

    private static Screens.C[] both(int a, int b) {
        return new Screens.C[]{Screens.form(), Screens.label(1, a, "one"), Screens.label(1, b, "two")};
    }

    /// Both move another way than before, and only one of them does so every time.
    @Test
    void aComponentThatVariesTakesNoOtherWithIt() throws IOException {
        int[] down = {160, 240, 250, 260};
        before = two(tmp.resolve("before"), WAY, new int[]{160, 170, 180, 260}, null);
        after = two(tmp.resolve("after"), new int[]{0, 10, 20, 100}, down, null);
        Report r = compare(two(tmp.resolve("again"), new int[]{0, 10, 20, 100}, new int[]{160, 200, 210, 260}, null));
        assertEquals("changed", r.find("Cart").getString("state"), r.json.toString(1));
        String summary = changes(r).get(0).getString("summary");
        assertTrue(summary.contains("Label \"one\"") && !summary.contains("Label \"two\""), summary);
    }

    /// In one frame the first label is always elsewhere, and the other one another time each.
    @Test
    void aFrameKeepsWhatDiffersBesideWhatVaries() throws IOException {
        before = two(tmp.resolve("before"), WAY, new int[]{160, 200, 230, 260}, null);
        after = two(tmp.resolve("after"), new int[]{0, 46, 80, 100}, new int[]{160, 203, 230, 260}, null);
        Report r = compare(two(tmp.resolve("again"), new int[]{0, 46, 80, 100}, new int[]{160, 206, 230, 260}, null));
        assertEquals("changed", r.find("Cart").getString("state"), r.json.toString(1));
        assertEquals(1, r.unexpected(Collections.<String>emptyList()).size());
        // And what only varies is still no change.
        after = two(tmp.resolve("after"), WAY, new int[]{160, 203, 230, 260}, null);
        r = compare(two(tmp.resolve("again"), WAY, new int[]{160, 206, 230, 260}, null));
        assertEquals("unstable", r.find("Cart").getString("state"), r.json.toString(1));
    }

    @Test
    void whatAFlowIgnoresReopensNoApprovalOfAFilm() throws IOException {
        before = two(tmp.resolve("before"), WAY, LOW, "two");
        after = two(tmp.resolve("after"), new int[]{0, 44, 80, 100}, LOW, "two");
        String first = changes(compare(null)).get(0).getJSONObject("prints").toString();
        after = two(tmp.resolve("after"), new int[]{0, 44, 80, 100}, new int[]{200, 240, 200, 200}, "two");
        assertEquals(first, changes(compare(null)).get(0).getJSONObject("prints").toString());
        after = two(tmp.resolve("after"), new int[]{0, 47, 80, 100}, LOW, "two");
        assertNotEquals(first, changes(compare(null)).get(0).getJSONObject("prints").toString());
    }

    /// Classes compiled without line numbers.
    @Test
    void aFaultWithoutALineIsReportedWithoutACause() throws IOException {
        film(before, 144, WAY);
        film(after, 144, WAY, LATE.replace("\t3\t", "\t-1\t"));
        Report r = compare(null);
        assertEquals("broken", changes(r).get(0).getString("kind"));
        assertEquals(0, r.json.getJSONArray("causes").length(), r.json.toString(1));
    }

    /// The window shows the screen at rest for a side that was not filmed, and compares with that.
    @Test
    void aSideThatWasNotFilmedIsItsScreenAtRest() throws IOException {
        film(after, 144, WAY);
        Files.createDirectories(root.resolve("target"));
        Path out = UiModelSession.outputDir(root.toFile()).toPath();
        Files.createDirectories(out);
        Files.move(tmp.resolve("before"), out.resolve("before"));
        Files.move(tmp.resolve("after"), out.resolve("after"));
        UiDiffRun.compare(new Capture(out.resolve("before").toFile()), new Capture(out.resolve("after").toFile()), null,
                null, Collections.singletonMap("out", out.toFile().getCanonicalPath()), out.resolve("report").toFile());
        JSONObject parts = new JSONObject(new UiModelSession(root.toFile(), null).ask(
                "parts {\"screen\":\"Cart\",\"variant\":\"phone-light\",\"ms\":50}"));
        assertEquals(100, parts.getJSONArray("before").getJSONObject(1).getJSONArray("box").getInt(1), parts.toString());
        assertTrue(new File(parts.getString("diff")).isFile());
    }

    /// The second label stands still at the base and in one of two films of the current code.
    @Test
    void whatMovesOnlySometimesDidNotBeginTo() throws IOException {
        int[] on = {160, 200, 230, 260};
        int[] still = {260, 260, 260, 260};
        before = two(tmp.resolve("before"), WAY, still, null);
        after = two(tmp.resolve("after"), WAY, on, null);
        Report r = compare(two(tmp.resolve("again"), WAY, still, null));
        assertEquals("unstable", r.find("Cart").getString("state"), r.json.toString(1));
        // One that moves every time, and every time another way, does move now.
        r = compare(two(tmp.resolve("again"), WAY, new int[]{160, 240, 250, 260}, null));
        assertEquals("changed", r.find("Cart").getString("state"), r.json.toString(1));
        assertTrue(changes(r).get(0).getString("summary").contains("moves now"), changes(r).get(0).toString());
    }

    /// Kotlin lets a file be in any directory, and two packages can have one of the same name.
    @Test
    void theLineIsInTheFileOfThePackageAndNotInAnotherOfItsName() throws IOException {
        String[] in = {"src/main/kotlin/a/Cart.kt", "src/main/kotlin/b/Cart.kt", "src/main/kotlin/c/Cart.kt"};
        String[] of = {"com.example", "org.other", "com.example"};
        for (int i = 0; i < in.length; i++) {
            Path file = root.resolve(in[i]);
            Files.createDirectories(file.getParent());
            Files.write(file, ("/*\n package no.such */ package " + of[i] + "\nline" + i + "()\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        film(before, 144, WAY);
        film(after, 144, WAY, LATE.replace("Cart.java", "Cart.kt"));
        JSONObject cause = compare(null, in[0], in[0], in[1]).json.getJSONArray("causes").getJSONObject(0);
        assertTrue(cause.toString().contains(in[0]) && cause.toString().contains("line0()"), cause.toString());
        // Two that say the same package: which one ran is not known, and none is named.
        String none = compare(null, in).json.getJSONArray("causes").toString();
        assertFalse(none.contains("src/main") || none.contains("line"  + 0), none);
    }
}
