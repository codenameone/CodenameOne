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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.GradientPaint;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// What another change on the screen may account for, and what it may not.
class ShownTest {
    private static final String VIEWER = "com.codename1.components.ImageViewer";
    private static final String BUTTON = "com.codename1.ui.Button";
    private static final String LABEL = "com.codename1.ui.Label";
    private static final String CONTAINER = "com.codename1.ui.Container";

    @TempDir
    Path tmp;
    private int sides;

    private Screens.Side side(Screens.C... cs) throws IOException {
        return new Screens.Side(new File(tmp.toFile(), "side" + sides++)).add("Cart", cs);
    }

    private ScreenDiff compare(Screens.Side before, Screens.Side after, Screens.Side again) throws IOException {
        return ScreenDiff.compare("Cart", "Cart", "Cart", new Capture(before.dir), new Capture(after.dir),
                again == null ? null : new Capture(again.dir), new File(tmp.toFile(), "diff"));
    }

    private static List<String> kinds(ScreenDiff d) {
        List<String> out = new ArrayList<String>();
        for (Change c : d.changes) {
            if (!c.unstable && c.follows == null) {
                out.add(c.kind + " " + c.component);
            }
        }
        return out;
    }

    private static Screens.C viewer(int depth, int y, Color picture) {
        return Screens.at(depth, VIEWER, 0, y, Screens.W, 60, "", picture);
    }

    /// A form with a gradient, which is another one wherever a row goes on it.
    private static Screens.C gradient() {
        Screens.C form = Screens.drawn(Screens.form(), "-", "a1b2c3");
        form.paint = new GradientPaint(0, 0, Color.RED, 0, Screens.H, Color.BLUE);
        return form;
    }

    private static Screens.C price(int y, int h, String by) {
        return Screens.by(Screens.transparent(Screens.at(1, "com.example.PriceLabel", 0, y, Screens.W, h, "9.50",
                null)), by);
    }

    /// An application's own label is a label, unless it draws something itself.
    @Test
    void aClassThatDrawsNothingItselfIsWhatItExtends() throws IOException {
        Screens.C row = Screens.label(1, 0, "New row");
        for (String by : new String[]{LABEL, "com.codename1.ui.Component", CONTAINER, "com.example.PriceLabel", "-"}) {
            boolean draws = !by.startsWith("com.codename1.");
            List<String> kinds = kinds(compare(side(gradient(), price(0, 40, by)), side(gradient(), row,
                    price(20, 40, by)), null));
            assertEquals(draws ? Arrays.asList("added Label \"New row\"", "painted PriceLabel \"9.50\"")
                    : Arrays.asList("added Label \"New row\""), kinds, by);
            // It only grew, and in the one case what it draws can be another picture in that size.
            Screens.C is = price(0, 60, by);
            is.paint = Color.GREEN;
            Screens.C was = price(0, 40, by);
            was.paint = Color.BLUE;
            assertEquals(draws, kinds(compare(side(Screens.form(), was), side(Screens.form(), is), null))
                    .contains("painted PriceLabel \"9.50\""), by);
        }
        // One that draws itself since the change can show anything.
        Screens.C is = price(0, 60, "com.example.PriceLabel");
        is.paint = Color.GREEN;
        for (Screens.Side[] s : new Screens.Side[][]{
            {side(Screens.form(), price(0, 40, LABEL)), side(Screens.form(), is)},
            {side(Screens.form(), is), side(Screens.form(), price(0, 40, LABEL))},
            {side(gradient(), is), side(gradient(), row, price(20, 60, LABEL))}}) {
            assertTrue(kinds(compare(s[0], s[1], null)).contains("painted PriceLabel \"9.50\""));
        }
    }

    @Test
    void aPictureThatIsAnotherOneIsSeenThoughARowPushedItDown() throws IOException {
        Screens.C row = Screens.label(1, 0, "New row");
        Screens.Side was = side(Screens.form(), viewer(1, 0, Color.RED));
        assertEquals(Arrays.asList("added Label \"New row\"", "painted ImageViewer"),
                kinds(compare(was, side(Screens.form(), row, viewer(1, 20, Color.BLUE)), null)));
        assertEquals(Arrays.asList("added Label \"New row\""),
                kinds(compare(was, side(Screens.form(), row, viewer(1, 20, Color.RED)), null)));
    }

    @Test
    void aPictureThatIsAnotherOneIsSeenInAPanelThatGrew() throws IOException {
        Screens.C row = Screens.label(2, 60, "New row");
        List<String> kinds = kinds(compare(side(Screens.form(), Screens.box(1, "panel", 0, 60),
                viewer(2, 0, Color.RED)), side(Screens.form(), Screens.box(1, "panel", 0, 80),
                viewer(2, 0, Color.BLUE), row), null));
        assertTrue(kinds.contains("painted ImageViewer"), kinds.toString());
    }

    @Test
    void aButtonThatIsNotShownAnyMoreIsSeen() throws IOException {
        Screens.C gone = Screens.at(1, BUTTON, 0, 20, Screens.W, 40, "Pay", null);
        assertEquals(Arrays.asList("added Label \"New row\"", "restyled Button \"Pay\""), kinds(compare(
                side(Screens.form(), Screens.value(Screens.at(1, BUTTON, 0, 0, Screens.W, 40, "Pay", Color.GREEN), "-")),
                side(Screens.form(), Screens.label(1, 0, "New row"), Screens.value(gone, "invisible")), null)));
    }

    /// What an invisible panel holds is not on the screen, and hides nothing that is.
    @Test
    void whatIsNotShownHidesNothing() throws IOException {
        Screens.C panel = Screens.value(Screens.box(1, "overlay", 0, 100), "invisible");
        Screens.C in = Screens.at(2, BUTTON, 0, 0, Screens.W, 100, "Retry", null);
        List<String> kinds = kinds(compare(side(Screens.form(), viewer(1, 0, Color.RED), panel, in),
                side(Screens.form(), Screens.label(1, 60, "New row"), viewer(1, 0, Color.BLUE), panel, in), null));
        assertTrue(kinds.contains("painted ImageViewer"), kinds.toString());
    }

    /// The panel's new colour shows through what is on it, and is one change.
    @Test
    void aBackgroundThatShowsThroughIsNotTheComponents() throws IOException {
        Screens.C[][] sides = new Screens.C[3][];
        Color[] panel = {Color.WHITE, new Color(0xdddddd), new Color(0xdddddd)};
        Color[] words = {Color.RED, Color.RED, Color.BLUE};
        for (int i = 0; i < sides.length; i++) {
            Screens.C p = new Screens.C(1, CONTAINER, "Panel", 0, 0, Screens.W, 100, "", "",
                    Integer.toHexString(panel[i].getRGB() & 0xffffff), "0,0,0,0", panel[i]);
            Screens.C badge = Screens.transparent(Screens.at(2, "com.example.Badge", 10, 20, 100, 40, "", words[i]));
            sides[i] = new Screens.C[]{Screens.form(), p, badge};
        }
        assertEquals(Arrays.asList("restyled Container [Panel]"), kinds(compare(side(sides[0]), side(sides[1]), null)));
        List<String> kinds = kinds(compare(side(sides[0]), side(sides[2]), null));
        assertTrue(kinds.contains("painted Badge"), "the badge has another colour as well: " + kinds);
    }

    /// Rows pushed down under a button that floats over the list are hidden, not repainted.
    @Test
    void whatLiesOverAComponentIsNotTheComponents() throws IOException {
        // Round, so the rows show at its corners.
        Screens.C floating = Screens.transparent(Screens.at(1, BUTTON, 100, 45, 60, 30, "+", Color.ORANGE));
        assertEquals(Arrays.asList("added Label \"New row\""), kinds(compare(
                side(Screens.form(), Screens.box(1, "list", 0, 200), Screens.label(2, 0, "One"),
                        Screens.label(2, 20, "Two"), floating),
                side(Screens.form(), Screens.box(1, "list", 0, 200), Screens.label(2, 0, "New row"),
                        Screens.label(2, 20, "One"), Screens.label(2, 40, "Two"), floating), null)));
    }

    private Screens.C[] beside(String clock, int clockWidth, int buttonHeight) {
        Screens.C row = Screens.box(1, "row", 0, 100);
        row.line = row.line.replace("BoxLayout-Y", "BoxLayout-X");
        return new Screens.C[]{Screens.form(), row,
            Screens.at(2, LABEL, 0, 0, clockWidth, 20, clock, null),
            Screens.at(2, BUTTON, clockWidth, 0, 60, buttonHeight, "Pay", Color.GREEN)};
    }

    /// A counter eight pixels wider moves the button by eight, and does not make it taller.
    @Test
    void noiseAccountsForNoMoreThanItCanHaveCaused() throws IOException {
        Screens.Side was = side(beside("Visit 9", 40, 20));
        ScreenDiff moved = compare(was, side(beside("Visit 10", 48, 20)), side(beside("Visit 11", 48, 20)));
        assertEquals(ScreenDiff.UNSTABLE, moved.state, kinds(moved).toString());
        ScreenDiff taller = compare(was, side(beside("Visit 10", 48, 80)), side(beside("Visit 11", 48, 80)));
        assertEquals(ScreenDiff.CHANGED, taller.state);
        assertTrue(kinds(taller).contains("resized Button \"Pay\""), kinds(taller).toString());
    }

    /// A panel paints its own chart around what it holds, and a row pushed it down.
    @Test
    void whatAContainerPaintsItselfIsSeenWhereverItWent() throws IOException {
        Screens.C sales = Screens.transparent(Screens.at(2, LABEL, 0, 120, Screens.W, 20, "Sales", Color.BLACK));
        Screens.C lower = Screens.transparent(Screens.at(2, LABEL, 0, 140, Screens.W, 20, "Sales", Color.BLACK));
        Screens.Side was = side(Screens.form(), panel(40, Color.RED), sales);
        assertEquals(Arrays.asList("painted ChartPanel [Container]"),
                kinds(compare(was, side(Screens.form(), panel(40, Color.GREEN), sales), null)));
        Screens.C row = Screens.at(1, LABEL, 0, 40, Screens.W, 20, "New row", null);
        assertEquals(Arrays.asList("added Label \"New row\"", "painted ChartPanel [Container]"),
                kinds(compare(was, side(Screens.form(), row, panel(60, Color.GREEN), lower), null)));
        assertEquals(Arrays.asList("added Label \"New row\""),
                kinds(compare(was, side(Screens.form(), row, panel(60, Color.RED), lower), null)));
    }

    private static Screens.C panel(int y, Color chart) {
        return new Screens.C(1, "com.example.ChartPanel", "Container", 0, y, Screens.W, 100, "", "", "ffffff", "0,0,0,0",
                chart);
    }

    /// The capture before the change was not made in that size, and nobody knows what it had.
    @Test
    void aSizeOnlyOneCaptureHasIsAGap() throws IOException {
        Screens.C same = Screens.label(1, 40, "Same");
        Screens.Side more = side(Screens.form(), same).in("phone-dark", "Cart", Screens.form(),
                Screens.label(1, 40, "Broken"));
        Screens.Side one = side(Screens.form(), same);
        for (ScreenDiff d : new ScreenDiff[]{compare(one, more, null), compare(more, one, null)}) {
            assertEquals(ScreenDiff.UNCOMPARED, d.state);
            assertEquals(Arrays.asList("phone-dark"), d.gaps);
        }
    }

    /// `Session@6d06d69c` is another number in every run, and the same failure.
    @Test
    void anObjectWithoutANameIsNotAnotherFailure() throws IOException {
        Screens.Side was = new Screens.Side(new File(tmp.toFile(), "was")).add("Cart", "form",
                "IllegalStateException: no user in com.example.Session@6d06d69c (Session.java:12)");
        Screens.Side is = new Screens.Side(new File(tmp.toFile(), "is")).add("Cart", "form",
                "IllegalStateException: no user in com.example.Session@7852e922 (Session.java:14)");
        assertEquals(ScreenDiff.UNCOVERED, compare(was, is, null).state);
    }

    /// The same change with a clock in it, captured ten minutes later.
    @Test
    void anApprovalOutlivesTheTimeInTheText() throws IOException {
        long at = 1797847260000L;   // 2026-12-21T10:01:00Z
        List<List<Change>> known = new ArrayList<List<Change>>();
        for (int later = 0; later < 2; later++) {
            String time = later == 0 ? "10:01" : "10:11";
            Screens.Side now = side(Screens.form(), Screens.label(1, 0, "Last updated " + time),
                    Screens.label(1, 20, "As of " + time));
            assertTrue(new File(now.dir, "phone-light/Cart.tsv").setLastModified(at + later * 600_000L));
            known.add(compare(side(Screens.form(), Screens.label(1, 0, "Last updated never")), now, now).changes);
            assertEquals(2, known.get(later).size());
        }
        for (int i = 0; i < 2; i++) {
            Change first = known.get(0).get(i);
            Change then = known.get(1).get(i);
            assertFalse(first.unstable, first.component);
            assertEquals(first.identity(), then.identity());
            assertTrue(Change.isSamePrint(print(first), print(then)), first.identity());
        }
    }

    private static String print(Change c) {
        return c.sightings.get("phone-light").print();
    }

    /// A form that loads its data may not have come in time on a busy machine.
    @Test
    void aFormThatWasLateAtTheBaseIsNotNew() throws IOException {
        Screens.Side late = new Screens.Side(new File(tmp.toFile(), "late")).add("Cart", "form",
                "the application is stuck: the constructor and show() had not returned after 20 seconds");
        assertTrue(new Capture(late.dir).isIncomplete(), "and the base is tried again");
        assertEquals(ScreenDiff.UNCOMPARED, compare(late, side(Screens.form()), null).state);
        assertEquals(ScreenDiff.UNCOVERED, compare(late, late, null).state);
    }

    @Test
    void aSizeNeitherSideHasIsAGapOnlyWhenBothFailAlike() throws IOException {
        Screens.Side a = side(Screens.form());
        Screens.Side b = side(Screens.form());
        for (Screens.Side s : new Screens.Side[]{a, b}) {
            s.in("phone-dark", "Cart");
            SourceChangesTest.write(new File(s.dir, "phone-dark/Cart.error.txt"), "NullPointerException: no theme\n");
        }
        ScreenDiff same = compare(a, b, null);
        assertEquals(ScreenDiff.UNCHANGED, same.state);
        assertTrue(same.reason.contains("phone-dark: NullPointerException: no theme"), same.reason);
        SourceChangesTest.write(new File(b.dir, "phone-dark/Cart.error.txt"), "the application is stuck; EDT\n");
        ScreenDiff other = compare(a, b, null);
        assertEquals(ScreenDiff.UNCOMPARED, other.state);
        assertEquals(Arrays.asList("phone-dark"), other.gaps);
    }

    private static Screens.C sized(String cls, int y, int w, int h, Color paint) {
        return Screens.at(1, cls, 0, y, w, h, "", paint);
    }

    /// In another size the two pictures cannot be held against each other, and that is said.
    @Test
    void aChartOfAnotherSizeIsLookedAt() throws IOException {
        String chart = "com.example.Chart";
        Screens.C row = Screens.label(1, 160, "New row");
        List<String> kinds = kinds(compare(side(Screens.form(), sized(chart, 0, 200, 100, Color.BLUE)),
                side(Screens.form(), sized(chart, 0, 196, 100, Color.RED), row), null));
        assertTrue(kinds.contains("painted Chart"), kinds.toString());
        // It draws nothing, and is wider: there is nothing to look at.
        kinds = kinds(compare(side(Screens.form(), sized("com.example.Space", 0, 200, 100, null)),
                side(Screens.form(), sized("com.example.Space", 0, 196, 100, null), row), null));
        assertFalse(kinds.contains("painted Space"), kinds.toString());
    }

    private static Screens.C taller(int h, Color paint) {
        Screens.C c = panel(0, paint);
        return new Screens.C(1, "com.example.ChartPanel", "Container", 0, 0, c.w, h, "", "", "ffffff", "0,0,0,0", paint);
    }

    /// A row makes the panel higher. The colour it paints itself in is another matter.
    @Test
    void aPanelThatGrewIsSeenToBeOfAnotherColour() throws IOException {
        Screens.C one = Screens.label(2, 0, "One");
        Screens.C two = Screens.label(2, 20, "Two");
        Screens.Side was = side(Screens.form(), taller(100, Color.BLUE), one);
        assertEquals(Arrays.asList("added Label \"Two\""),
                kinds(compare(was, side(Screens.form(), taller(120, Color.BLUE), one, two), null)));
        List<String> kinds = kinds(compare(was, side(Screens.form(), taller(120, Color.RED), one, two), null));
        assertTrue(kinds.contains("painted ChartPanel [Container]"), kinds.toString());
    }

    /// The thumb is shorter because there is more in the list.
    @Test
    void aScrollBarIsNotPainted() throws IOException {
        List<Screens.Side> sides = new ArrayList<Screens.Side>();
        for (int rows = 2; rows <= 3; rows++) {
            List<Screens.C> all = new ArrayList<Screens.C>(Arrays.asList(Screens.form(), Screens.box(1, "list", 0, 200)));
            all.get(1).line = all.get(1).line.replace("\t0\t0\t1\t1\t", "\t0\t1\t1\t1\t");
            for (int i = 0; i < rows; i++) {
                all.add(Screens.at(2, LABEL, 0, 20 * i, Screens.W - 6, 20, "Row " + i, null));
            }
            Screens.C[] cs = all.toArray(new Screens.C[0]);
            Screens.Side s = side(cs);
            java.awt.image.BufferedImage img = Screens.picture(cs);
            java.awt.Graphics2D g = img.createGraphics();
            g.setColor(Color.GRAY);
            g.fillRect(Screens.W - 6, 0, 6, rows == 2 ? 180 : 120);
            g.dispose();
            javax.imageio.ImageIO.write(img, "png", new File(s.dir, "phone-light/Cart.png"));
            sides.add(s);
        }
        assertEquals(Arrays.asList("added Label \"Row 2\""), kinds(compare(sides.get(0), sides.get(1), null)));
    }
}
