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
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// A change that is made to something that never is the same twice, or beside it. In each of
/// these both captures of the changed code agree on what was changed.
class RealBesideNoiseTest {
    private static final long NOON = 1797249600000L;   // 2026-12-14T12:00:00Z
    private static final long MINUTE = 60_000L;
    private static final String LABEL = "com.codename1.ui.Label";
    private static final String BOX = "com.codename1.ui.Container";

    @TempDir
    Path tmp;
    private int sides;

    private Screens.Side side(String layout, Screens.C... cs) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>(Arrays.asList(cs));
        Screens.C form = Screens.form();
        form.line = form.line.replace("\tBoxLayout-Y\t", "\t" + layout + "\t");
        all.add(0, form);
        return new Screens.Side(new File(tmp.toFile(), "side" + sides++)).add("Cart", all.toArray(new Screens.C[0]));
    }

    private Screens.Side side(Screens.C... cs) throws IOException {
        return side("BoxLayout-Y", cs);
    }

    private static Screens.Side at(long minutes, Screens.Side s) {
        assertTrue(new File(s.dir, "phone-light/Cart.tsv").setLastModified(NOON + minutes * MINUTE));
        return s;
    }

    private ScreenDiff compare(Screens.Side before, Screens.Side after, Screens.Side again) throws IOException {
        return ScreenDiff.compare("Cart", "Cart", "Cart", new Capture(before.dir), new Capture(after.dir),
                again == null ? null : new Capture(again.dir), new File(tmp.toFile(), "diff"));
    }

    private static List<String> real(ScreenDiff d) {
        List<String> out = new ArrayList<String>();
        for (Change c : d.changes) {
            if (!c.unstable && c.follows == null) {
                out.add(c.kind + " " + c.component);
            }
        }
        Collections.sort(out);
        return out;
    }

    private static String print(ScreenDiff d, String kind) {
        for (Change c : d.changes) {
            if (c.kind.equals(kind) && !c.unstable && c.follows == null) {
                return c.identity() + " | " + c.sightings.get("phone-light").print();
            }
        }
        throw new AssertionError("nothing is " + kind + ": " + real(d));
    }

    /// Whether an approval of the one change of a kind in `first` is one of that in `then`.
    private static boolean isHeld(ScreenDiff first, ScreenDiff then, String kind) {
        String[] a = print(first, kind).split(" \\| ");
        String[] b = print(then, kind).split(" \\| ");
        return a[0].equals(b[0]) && Change.isSamePrint(a[1], b[1]);
    }

    private static Screens.C c(int depth, String cls, int x, int y, int w, int h, String text) {
        return Screens.at(depth, cls, x, y, w, h, text, text.length() == 0 ? null : Color.DARK_GRAY);
    }

    private static Screens.C label(int depth, int x, int y, int w, int h, String text) {
        return c(depth, LABEL, x, y, w, h, text);
    }

    private static Screens.C button(int depth, int x, int y, int w, int h, String text) {
        return c(depth, "com.codename1.ui.Button", x, y, w, h, text);
    }

    private static Screens.C box(int depth, String layout, int x, int y, int w, int h) {
        Screens.C c = c(depth, BOX, x, y, w, h, "");
        c.line = c.line.replace("\tBoxLayout-Y\t", "\t" + layout + "\t");
        return c;
    }

    private static Screens.C icon(int size, String checksum) {
        Screens.C c = c(1, LABEL, 0, 0, 200, size, "");
        c.style = c.style.substring(0, c.style.length() - 1) + size + "x" + size + ":" + checksum;
        return c;
    }

    @Test
    void anAvatarThatWasMadeLarger() throws IOException {
        Screens.Side was = side(icon(40, "a"), label(1, 0, 40, 200, 20, "Foot"));
        assertEquals(Collections.singletonList("restyled Label"), real(compare(was,
                side(icon(80, "b"), label(1, 0, 80, 200, 20, "Foot")),
                side(icon(80, "c"), label(1, 0, 80, 200, 20, "Foot")))));
        assertEquals(Collections.emptyList(), real(compare(was,
                side(icon(40, "b"), label(1, 0, 40, 200, 20, "Foot")),
                side(icon(40, "c"), label(1, 0, 40, 200, 20, "Foot")))));
        // Pictures of any size.
        assertEquals(Collections.emptyList(), real(compare(was,
                side(icon(60, "b"), label(1, 0, 60, 200, 20, "Foot")),
                side(icon(50, "c"), label(1, 0, 50, 200, 20, "Foot")))));
    }

    private Screens.Side slider(int h, String value) throws IOException {
        return side(Screens.value(c(1, "com.codename1.ui.Slider", 0, 0, 200, h, ""), value),
                label(1, 0, h, 200, 20, "Foot"));
    }

    @Test
    void aProgressBarThatWasMadeHigher() throws IOException {
        assertEquals(Collections.singletonList("resized Slider"),
                real(compare(slider(20, "30"), slider(60, "50"), slider(60, "70"))));
        assertEquals(Collections.emptyList(), real(compare(slider(20, "30"), slider(20, "50"), slider(20, "70"))));
    }

    private Screens.Side clock(int minute, String time, int h) throws IOException {
        return at(minute, side(label(1, 0, 0, 200, h, time), label(1, 0, h, 200, 20, "Foot")));
    }

    @Test
    void aClockThatWasMadeHigher() throws IOException {
        String was = ClockText.mask("9:59", NOON - 121 * MINUTE).startsWith("{time") ? "9:59" : "11:59";
        int back = was.length() == 4 ? -121 : -1;
        assertEquals(1, real(compare(clock(back, was, 34), clock(42, "12:42", 64), clock(43, "12:43", 64))).size());
        assertEquals(0, real(compare(clock(back, was, 34), clock(42, "12:42", 34), clock(43, "12:43", 34))).size());
    }

    private Screens.Side counter(int w, String text) throws IOException {
        return side(box(1, "BoxLayout-X", 0, 0, 200, 20), label(2, 0, 0, w, 20, text));
    }

    @Test
    void aNumberThatWasMadeWider() throws IOException {
        assertEquals(Collections.singletonList("resized Label \"345\""),
                real(compare(counter(60, "812"), counter(130, "345"), counter(130, "921"))));
        assertEquals(Collections.emptyList(),
                real(compare(counter(20, "8"), counter(40, "345"), counter(40, "921"))));
    }

    private Screens.Side tip(int h, String text, int bar) throws IOException {
        return side("BorderLayout", c(1, "com.codename1.ui.TextArea", 0, 0, 200, h, text),
                box(1, "BoxLayout-Y", 0, h, 200, 300 - h - bar), label(2, 0, h, 200, 20, "Milk"),
                c(1, "com.codename1.ui.Button", 0, 300 - bar, 200, bar, "Pay"));
    }

    /// The tip and the bar are at the two ends, and only the middle is what they leave.
    @Test
    void aBarUnderATipOfTheDay() throws IOException {
        Screens.Side was = tip(60, "A long tip that takes three lines", 40);
        assertEquals(Collections.singletonList("resized Button \"Pay\""),
                real(compare(was, tip(20, "Short tip", 80), tip(40, "Another one, of two lines", 80))));
        assertEquals(Collections.singletonList("resized Button \"Pay\""),
                real(compare(was, tip(20, "Short tip", 80), tip(20, "Other tip", 80))));
        assertEquals(Collections.emptyList(),
                real(compare(was, tip(20, "Short tip", 40), tip(40, "Another one, of two lines", 40))));
    }

    private Screens.Side feed(int bar, String... rows) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>();
        all.add(box(1, "BoxLayout-Y", 0, 0, 200, 300 - bar));
        for (int i = 0; i < rows.length; i++) {
            all.add(box(2, "BoxLayout-Y", 0, 20 * i, 200, 20));
            all.add(label(3, 0, 20 * i, 200, 20, rows[i]));
        }
        all.add(c(1, "com.codename1.ui.Button", 0, 300 - bar, 200, bar, "Pay"));
        return side("BorderLayout", all.toArray(new Screens.C[0]));
    }

    @Test
    void aBarUnderAFeed() throws IOException {
        List<String> found = real(compare(feed(40, "alpha", "beta", "gamma"), feed(60, "delta", "omega"),
                feed(60, "kappa", "sigma", "theta")));
        assertTrue(found.contains("resized Button \"Pay\""), found.toString());
    }

    /// The feed has a row more or less every time, and a row for the settings that is new.
    @Test
    void aNewRowInAFeed() throws IOException {
        Screens.Side was = feed(40, "alpha", "beta", "gamma");
        for (String[] again : new String[][]{{"kappa", "Settings"}, {"kappa", "sigma", "theta", "iota", "Settings"}}) {
            assertEquals(Collections.singletonList("added Container"),
                    real(compare(was, feed(40, "delta", "omega", "epsilon", "Settings"), feed(40, again))));
        }
        assertEquals(Collections.emptyList(),
                real(compare(was, feed(40, "delta", "omega", "epsilon"), feed(40, "kappa"))));
    }

    /// The row is known in the next run, however many there are above it then.
    @Test
    void aNewRowInAFeedStaysApproved() throws IOException {
        Screens.Side was = feed(40, "alpha", "beta");
        ScreenDiff first = compare(was, feed(40, "delta", "omega", "epsilon", "Settings"),
                feed(40, "kappa", "sigma", "Settings"));
        ScreenDiff then = compare(was, feed(40, "zeta", "eta", "theta", "iota", "Settings"),
                feed(40, "kappa", "sigma", "omicron", "Settings"));
        assertEquals(Collections.singletonList("added Container"), real(first));
        assertEquals(Collections.singletonList("added Container"), real(then));
        assertTrue(isHeld(first, then, Change.ADDED));
    }

    /// Three rows, one of them new.
    private Screens.Side rows(String... words) throws IOException {
        List<Screens.C> rows = new ArrayList<Screens.C>();
        for (int i = 0; i < words.length; i++) {
            rows.add(label(1, 0, 20 * i, 200, 20, words[i]));
        }
        return side(rows.toArray(new Screens.C[0]));
    }

    private Screens.Side badge(int x, int y) throws IOException {
        return side(box(1, "LayeredLayout", 0, 0, 200, 60), label(2, x, y, 40, 20, "Beta"));
    }

    /// Whoever approved the row approved it where it was.
    @Test
    void whereANewComponentWasPut() throws IOException {
        Screens.Side was = rows("Name", "Pay");
        ScreenDiff top = compare(was, rows("Promo", "Name", "Pay"), null);
        assertFalse(isHeld(top, compare(was, rows("Name", "Pay", "Promo"), null), Change.ADDED));
        assertTrue(isHeld(top, compare(was, rows("Promo", "Name", "Terms", "Pay"), null), Change.ADDED));
        ScreenDiff first = compare(was, rows("Promo", "Offer", "Name", "Pay"), null);
        assertFalse(isHeld(first, compare(was, rows("Offer", "Promo", "Name", "Pay"), null), Change.ADDED));
        Screens.Side none = side(box(1, "LayeredLayout", 0, 0, 200, 60));
        assertFalse(isHeld(compare(none, badge(0, 0), null), compare(none, badge(160, 40), null), Change.ADDED));
        assertTrue(isHeld(compare(none, badge(0, 0), null), compare(none, badge(0, 0), null), Change.ADDED));
    }

    /// A list as high as the button went down, and it did not push it there.
    @Test
    void fromTheTopOfABorderLayoutToItsBottom() throws IOException {
        Screens.Side was = side(box(1, "BorderLayout", 0, 0, 200, 300), button(2, 0, 0, 200, 40, "Pay"));
        assertEquals(Arrays.asList("added Container", "moved Button \"Pay\""), real(compare(was,
                side(box(1, "BorderLayout", 0, 0, 200, 300), box(2, "FlowLayout", 0, 0, 200, 260),
                        button(2, 0, 260, 200, 40, "Pay")), null)));
    }

    /// The list is as much lower as the bar is higher, and only one of the two was changed.
    @Test
    void aBarThatWasMadeHigher() throws IOException {
        assertEquals(Collections.singletonList("resized Button \"Pay\""), real(compare(
                side("BorderLayout", box(1, "BoxLayout-Y", 0, 0, 200, 260), button(1, 0, 260, 200, 40, "Pay")),
                side("BorderLayout", box(1, "BoxLayout-Y", 0, 0, 200, 240), button(1, 0, 240, 200, 60, "Pay")),
                null)));
    }

    /// The day of the captures, or another one, as a pattern writes it.
    private static String day(int days, String pattern) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(pattern, java.util.Locale.ENGLISH);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(NOON + days * 1440 * MINUTE));
    }

    private ScreenDiff since(int days, String was, String is) throws IOException {
        Screens.Side now = at(days * 1440, side(label(1, 0, 0, 200, 20, day(days, is))));
        return compare(at(0, side(label(1, 0, 0, 200, 20, day(0, was)))), now, now);
    }

    @Test
    void aDateThatIsWrittenAnotherWay() throws IOException {
        for (String p : new String[]{"MM/dd/yyyy", "MM/dd/yy", "MMM d, yyyy", "EEEE", "dd-MMM-yyyy", "dd.MM."}) {
            assertEquals(Collections.emptyList(), real(since(1, p, p)), p);
        }
        assertEquals(1, real(since(1, "MM/dd/yy", "dd/MM/yy")).size());
        // Approved, and then written a third way: on the same day, and on another.
        ScreenDiff first = since(0, "MMM d, yyyy", "MM/dd/yyyy");
        for (int days = 0; days < 3; days++) {
            assertTrue(isHeld(first, since(days, "MMM d, yyyy", "MM/dd/yyyy"), Change.REWORDED));
            assertFalse(isHeld(first, since(days, "MMM d, yyyy", "dd/MM/yyyy"), Change.REWORDED));
        }
    }

    /// Texts one below the other in a new card, each so wide for a letter.
    private Screens.Side card(int days, int minutes, int letter, String... rows) throws IOException {
        Screens.C[] all = new Screens.C[rows.length + 2];
        all[0] = label(1, 0, 0, 200, 20, "Store");
        all[1] = box(1, "BoxLayout-Y", 0, 20, 200, 20 * rows.length);
        for (int i = 0; i < rows.length; i++) {
            all[i + 2] = label(2, 0, i * 20, letter * rows[i].length(), 20, rows[i]);
        }
        return at(days * 1440 + minutes, side(all));
    }

    /// Monday is the day of the capture on one day of the week, and the clock beside it every day.
    @Test
    void anApprovedCardWithAClockAndTheDaysItIsOpen() throws IOException {
        Screens.Side was = side(label(1, 0, 0, 200, 20, "Store"));
        String open = "Open " + day(0, "EEE") + " to " + day(3, "EEE");
        String sent = "Order of " + day(0, "MMM d");
        String[] clocks = {"Updated " + day(0, "HH:mm"), "Updated " + clockAt(60), "Updated " + clockAt(75)};
        Screens.Side first = card(0, 0, 8, open, sent, clocks[0]);
        ScreenDiff approved = compare(was, first, first);
        for (int days = 0; days < 4; days++) {
            Screens.Side then = card(days, 60, 8, open, sent, clocks[1]);
            assertTrue(isHeld(approved, compare(was, then, then), Change.ADDED), days + " days later");
            // Not the day it is then: that could as well be a label that always shows it.
            for (String other : new String[]{"Open " + day(5, "EEE") + " to " + day(3, "EEE"), "Closed", "Opens "
                    + day(0, "EEEE")}) {
                then = card(days, 60, 8, other, sent, clocks[1]);
                assertFalse(isHeld(approved, compare(was, then, then), Change.ADDED), other + " " + days);
            }
        }
        // On the same day it is known which of them stay, so how wide those are counts there.
        Screens.Side later = card(1, 0, 8, open, sent, clocks[0]);
        Screens.Side wider = card(1, 75, 9, open, sent, clocks[2]);
        assertFalse(isHeld(compare(was, later, later), compare(was, wider, wider), Change.ADDED));
    }

    /// What one second capture finds to be random the next one can find to be the same, by chance.
    @Test
    void anApprovalOfWhatIsNotAlwaysFoundToBeRandom() throws IOException {
        Screens.Side was = side(label(1, 0, 0, 200, 20, "Store"));
        Screens.Side is = card(0, 0, 8, "Ready");
        assertTrue(isHeld(compare(was, is, card(0, 0, 8, "Loading")), compare(was, is, is), Change.ADDED));
    }

    private static String clockAt(int minutes) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ENGLISH);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(NOON + minutes * MINUTE));
    }

    /// 12/12 says nothing about which is the day, so a verdict given on it holds on the next one.
    @Test
    void aVerdictOnADayThatSaysLess() throws IOException {
        int twelfth = 0;
        while (!"12/12".equals(day(twelfth, "MM/dd"))) {
            twelfth++;
        }
        ScreenDiff first = since(twelfth, "MMM d, yyyy", "MM/dd/yyyy");
        assertTrue(isHeld(first, since(twelfth + 1, "MMM d, yyyy", "MM/dd/yyyy"), Change.REWORDED));
        assertFalse(isHeld(first, since(twelfth + 1, "MMM d, yyyy", "yyyy-MM-dd"), Change.REWORDED));
    }

    @Test
    void aHintWithTheDateInIt() throws IOException {
        Screens.Side was = at(0, field(200, "e.g. " + day(0, "MM/dd/yyyy")));
        Screens.Side is = at(1440, field(200, "e.g. " + day(1, "MM/dd/yyyy")));
        assertEquals(Collections.emptyList(), real(compare(was, is, is)));
        is = at(1440, field(200, "e.g. " + day(1, "yyyy-MM-dd")));
        assertEquals(1, real(compare(was, is, is)).size());
    }

    private Screens.Side feed(boolean pay, String... rows) throws IOException {
        Screens.C[] all = new Screens.C[rows.length + (pay ? 1 : 0)];
        for (int i = 0; i < rows.length; i++) {
            all[i] = label(1, 0, i * 20, 200, 20, rows[i]);
        }
        if (pay) {
            all[rows.length] = button(1, 0, rows.length * 20, 200, 20, "Pay");
        }
        return side(all);
    }

    /// It stands after another row and after another number of them each time.
    @Test
    void anApprovalBelowAListOfAnyLength() throws IOException {
        Screens.Side was = feed(false, "ant", "bee", "cat");
        ScreenDiff first = compare(was, feed(true, "dog", "eel", "fox", "gnu"), feed(true, "hen", "ibis"));
        ScreenDiff then = compare(was, feed(true, "jay", "koi", "lynx", "mole", "newt", "owl"),
                feed(true, "pig", "quail", "rat", "seal"));
        assertTrue(isHeld(first, then, Change.ADDED));
    }

    /// A tip that is there in one run and not in the next says nothing about where the button is.
    @Test
    void anApprovalBelowATipOfTheDay() throws IOException {
        Screens.C name = label(1, 0, 0, 200, 20, "Name");
        Screens.C tip = label(1, 0, 20, 200, 20, "Tip");
        Screens.Side with = side(name, tip, button(1, 0, 40, 200, 20, "Pay"));
        Screens.Side without = side(name, button(1, 0, 20, 200, 20, "Pay"));
        for (Screens.Side base : new Screens.Side[]{side(name), side(name, tip)}) {
            assertTrue(isHeld(compare(base, with, without), compare(base, without, with), Change.ADDED));
        }
    }

    private Screens.Side byline(int minutes, int w, int h, String time) throws IOException {
        Screens.Side s = time == null ? side(label(1, 0, 0, 200, 20, "Foot"))
                : side(box(1, "BorderLayout", 0, 0, 200, h), label(2, 0, 0, w, h, time),
                c(2, "com.codename1.ui.TextArea", w, 0, 200 - w, h, "A long line that is broken where the clock"
                        + " leaves off"), label(1, 0, h, 200, 20, "Foot"));
        return at(minutes, s);
    }

    /// The clock takes a digit more, and the text beside it a line more.
    @Test
    void anApprovalOfTextThatIsBrokenBesideAClock() throws IOException {
        Screens.Side was = byline(-200, 0, 0, null);
        ScreenDiff first = compare(was, byline(-121, 60, 40, "9:59"), byline(-121, 60, 40, "9:59"));
        ScreenDiff then = compare(was, byline(-120, 72, 60, "10:00"), byline(-120, 72, 60, "10:00"));
        assertTrue(isHeld(first, then, Change.ADDED));
    }

    private Screens.Side badge(int minutes, int w, String text) throws IOException {
        Screens.C[] all = text == null ? new Screens.C[]{c(1, BOX, 0, 0, 200, 300, "")}
                : new Screens.C[]{c(1, BOX, 0, 0, 200, 300, ""), label(1, 80 - w, 0, w, 20, text)};
        return at(minutes, side("LayeredLayout", all));
    }

    /// Near a corner, and wider by a digit an hour later.
    @Test
    void anApprovalOfAClockInACorner() throws IOException {
        Screens.Side was = badge(-200, 0, null);
        ScreenDiff first = compare(was, badge(-121, 60, "Now 9:59"), badge(-121, 60, "Now 9:59"));
        ScreenDiff then = compare(was, badge(-120, 72, "Now 10:00"), badge(-120, 72, "Now 10:00"));
        assertTrue(isHeld(first, then, Change.ADDED));
    }

    private Screens.Side dated(int minute, String name, int w, String time) throws IOException {
        return at(minute, side(box(1, "BorderLayout", 0, 0, 200, 20), label(2, 0, 0, 200 - w, 20, name),
                label(2, 200 - w, 0, w, 20, time)));
    }

    /// The name is given what the clock leaves, so it is narrower for a wider hour.
    @Test
    void anApprovalBesideAClockHolds() throws IOException {
        Screens.Side was = dated(-123, "Name", 40, "9:57 am");
        Screens.Side early = dated(-121, "Full name", 40, "9:59 am");
        Screens.Side late = dated(-120, "Full name", 48, "10:00 am");
        ScreenDiff first = compare(was, early, early);
        ScreenDiff then = compare(was, late, late);
        assertTrue(isHeld(first, then, Change.REWORDED));
        assertFalse(isHeld(first, compare(was, dated(-120, "Name in full", 48, "10:00 am"),
                dated(-120, "Name in full", 48, "10:00 am")), Change.REWORDED));
    }

    /// Nobody could see the card before: that it is white is no news.
    @Test
    void aCardThatWasCovered() throws IOException {
        Screens.C small = box(1, "BoxLayout-Y", 0, 0, 200, 20);
        Screens.C large = box(1, "BoxLayout-Y", 0, 0, 200, 40);
        assertEquals(Collections.singletonList("added Label \"Caption\""), real(compare(
                side(small, Screens.at(2, "com.codename1.ui.Button", 0, 0, 200, 20, "Pay", Color.GREEN)),
                side(large, Screens.at(2, "com.codename1.ui.Button", 0, 0, 200, 20, "Pay", Color.GREEN),
                        label(2, 0, 20, 100, 20, "Caption")), null)));
    }

    /// Both messages fill the row, so that they are as wide says nothing about the first.
    @Test
    void aMessageThatIsCutOff() throws IOException {
        assertEquals(Collections.emptyList(), real(compare(
                side(box(1, "FlowLayout", 0, 0, 200, 20), label(2, 0, 0, 30, 20, "Hi")),
                side(box(1, "FlowLayout", 0, 0, 200, 20), label(2, 0, 0, 200, 20, "Your parcel is on its way")),
                side(box(1, "FlowLayout", 0, 0, 200, 20), label(2, 0, 0, 200, 20,
                        "Your parcel is on its way and will be at your door tomorrow morning")))));
    }

    private Screens.Side field(int w, String hint) throws IOException {
        Screens.C c = Screens.value(Screens.at(1, "com.codename1.ui.TextField", 0, 0, w, 20, "", Color.WHITE), "-");
        c.style = c.style.substring(0, c.style.length() - 1) + hint;
        return side(c);
    }

    /// The hint is what an empty field shows, and a wider field does not account for another.
    @Test
    void theHintOfAField() throws IOException {
        ScreenDiff d = compare(field(200, "Your name"), field(190, "Your email"), null);
        assertEquals(Arrays.asList("resized TextField", "reworded TextField"), real(d));
    }

    /// As in a text, the words of a hint are the same though the number in it never is.
    @Test
    void theWordsAroundANumberInAHint() throws IOException {
        Screens.Side was = field(200, "Search 120 shops");
        ScreenDiff first = compare(was, field(200, "Find in 131 shops"), field(200, "Find in 144 shops"));
        assertEquals(Arrays.asList("reworded TextField"), real(first));
        assertTrue(isHeld(first, compare(was, field(200, "Find in 150 shops"), field(200, "Find in 161 shops")),
                Change.REWORDED));
        assertFalse(isHeld(first, compare(was, field(200, "Look in 150 shops"), field(200, "Look in 161 shops")),
                Change.REWORDED));
        assertEquals(Collections.emptyList(), real(compare(was, field(200, "Search 131 shops"),
                field(200, "Search 144 shops"))));
        for (String[] s : new String[][]{{"Try soup", "Try pizza", "Drink tea"}, {"1 shop", "3 shops", "5 shops"}}) {
            assertEquals(Collections.emptyList(), real(compare(field(200, s[0]), field(200, s[1]), field(200, s[2]))));
        }
    }

    @Test
    void theWordsAroundANumber() throws IOException {
        Screens.Side was = side(label(1, 0, 0, 200, 20, "Visitors today: 812"));
        ScreenDiff error = compare(was, side(label(1, 0, 0, 200, 20, "ERROR 345")),
                side(label(1, 0, 0, 200, 20, "ERROR 921")));
        assertEquals(Collections.singletonList("reworded Label \"ERROR 345\""), real(error));
        assertTrue(isHeld(error, compare(was, side(label(1, 0, 0, 200, 20, "ERROR 777")),
                side(label(1, 0, 0, 200, 20, "ERROR 12"))), Change.REWORDED), "it is the same error");
        assertFalse(isHeld(error, compare(was, side(label(1, 0, 0, 200, 20, "FAILED 777")),
                side(label(1, 0, 0, 200, 20, "FAILED 12"))), Change.REWORDED), "it is another one");
        for (String[] s : new String[][]{{"1 item", "3 items", "5 items"}, {"Sleep well", "Stay calm", "Drink water"},
            {"800 m away", "3 km away", "5 km away"}}) {
            assertEquals(Collections.emptyList(), real(numbers(s)), s[0]);
        }
        for (String[] s : new String[][]{{"5 orders waiting", "3 orders", "7 orders"}, {"Visitors: 8", "VISITORS: 5",
                "VISITORS: 9"}, {"$812.00", "812.00 EUR", "345.00 EUR"}, {"Battery 81%", "Battery 34", "Battery 92"},
                {"Connected 5s", "Connecting 8s", "Connecting 9s"}, {"5 km/h", "8 mph", "9 mph"}}) {
            assertEquals(1, real(numbers(s)).size(), s[0]);
        }
    }

    private ScreenDiff numbers(String... s) throws IOException {
        return compare(side(label(1, 0, 0, 200, 20, s[0])), side(label(1, 0, 0, 200, 20, s[1])),
                side(label(1, 0, 0, 200, 20, s[2])));
    }

    private Screens.Side besideAChart(int minute, String time, int w, int color) throws IOException {
        return at(minute, side(box(1, "BorderLayout", 0, 0, 200, 60), label(2, 0, 0, w, 60, time),
                Screens.at(2, "com.example.Chart", w, 0, 200 - w, 60, "", new Color(color))));
    }

    private Screens.Side pictured(String time, int w, int bars) throws IOException {
        return pictured(time, w, bars, "ffffff");
    }

    private Screens.Side pictured(String time, int w, int bars, String bg) throws IOException {
        Screens.C chart = Screens.at(1, "com.example.Chart", w, 0, 200 - w, 60, "", Color.GREEN);
        chart.line = chart.line.replace("\tffffff\t", "\t" + bg + "\t");
        Screens.Side s = side("BorderLayout", label(1, 0, 0, w, 60, time), chart);
        File png = new File(s.dir, "phone-light/Cart.png");
        BufferedImage img = ImageIO.read(png);
        for (int i = 0; i < 20 * bars; i++) {
            img.setRGB(w + 50 + i / 20, 20 + i % 20, 0xff0000);
        }
        ImageIO.write(img, "png", png);
        return at(-120, s);
    }

    /// Of another size the two cannot be compared, and of the same they have to be.
    @Test
    void anotherChartBesideAClock() throws IOException {
        Screens.Side was = at(-180, pictured("9:00 am", 48, 0));
        ScreenDiff first = compare(was, pictured("10:00 am", 48, 5), pictured("10:00 am", 48, 5));
        assertTrue(isHeld(first, compare(was, pictured("10:00 am", 48, 5), pictured("10:00 am", 48, 5)),
                Change.PAINTED));
        assertFalse(isHeld(first, compare(was, pictured("10:00 am", 48, 9), pictured("10:00 am", 48, 9)),
                Change.PAINTED));
    }

    /// It was given another background, which was approved, and then it drew something else.
    @Test
    void anotherChartWithTheSameStyle() throws IOException {
        Screens.Side was = at(-180, pictured("9:00 am", 48, 0));
        Screens.Side is = pictured("10:00 am", 48, 5, "eeeeee");
        ScreenDiff first = compare(was, is, is);
        assertTrue(isHeld(first, compare(was, is, is), Change.RESTYLED));
        Screens.Side then = pictured("10:00 am", 48, 9, "eeeeee");
        assertFalse(isHeld(first, compare(was, then, then), Change.RESTYLED));
    }

    /// A chart that is given the width a clock leaves is drawn anew for every digit.
    @Test
    void aChartBesideAClock() throws IOException {
        Screens.Side was = besideAChart(-121, "9:59 am", 40, 0x2266cc);
        assertEquals(Collections.emptyList(), real(compare(was, besideAChart(-120, "10:00 am", 48, 0x2266cc),
                besideAChart(-120, "10:00 am", 48, 0x2266cc))));
        assertEquals(Collections.singletonList("painted Chart"), real(compare(was,
                besideAChart(-120, "10:00 am", 48, 0xcc2222), besideAChart(-120, "10:00 am", 48, 0xcc2222))));
    }

    /// What is seen through the label is not the label.
    @Test
    void aLabelOverAChartStaysApproved() throws IOException {
        ScreenDiff[] runs = new ScreenDiff[2];
        for (int i = 0; i < runs.length; i++) {
            Screens.Side[] s = new Screens.Side[3];
            for (int j = 0; j < s.length; j++) {
                Screens.C words = Screens.transparent(Screens.at(1, LABEL, 50, 50, 100, 20, "Sales", null));
                words.style = j == 0 ? words.style : words.style.replace("\t000000\tMain", "\tff0000\tMain");
                s[j] = side("LayeredLayout", Screens.at(1, "com.example.Chart", 0, 0, 200, 200, "",
                        new Color(0x102030 * (1 + j) + i * 0x603010)), words);
            }
            runs[i] = compare(s[0], s[1], s[2]);
            assertEquals(Collections.singletonList("restyled Label \"Sales\""), real(runs[i]));
        }
        assertTrue(isHeld(runs[0], runs[1], Change.RESTYLED));
    }

    private Screens.Side bubble(int minute, String time, int w, int color) throws IOException {
        return at(minute, side("FlowLayout", Screens.at(1, "com.example.Bubble", 0, 0, w, 60, "", new Color(color)),
                label(2, 4, 20, w - 8, 20, time)));
    }

    @Test
    void aBubbleAroundAClockIsApprovedInOneColour() throws IOException {
        Screens.Side was = bubble(-1, "11:59", 100, 0x2266cc);
        ScreenDiff red = compare(was, bubble(42, "12:42", 100, 0xcc2222), bubble(42, "12:42", 100, 0xcc2222));
        assertEquals(Collections.singletonList("painted Bubble"), real(red));
        assertTrue(isHeld(red, compare(was, bubble(43, "12:43", 100, 0xcc2222), bubble(43, "12:43", 100, 0xcc2222)),
                Change.PAINTED));
        assertFalse(isHeld(red, compare(was, bubble(43, "12:43", 100, 0x22cc22), bubble(43, "12:43", 100, 0x22cc22)),
                Change.PAINTED));
    }

    private Screens.Side board(int column, boolean first, boolean more) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>();
        all.add(box(1, "GridLayout", 0, 0, 198, 200));
        for (int i = 0; i < 3; i++) {
            all.add(box(2, "BoxLayout-Y", 66 * i, 0, 66, 200));
            int y = 0;
            for (String s : new String[]{column == i && first ? "Task" : "", more && i > 0 ? "New" + i : "", "Card" + i,
                column == i && !first ? "Task" : ""}) {
                if (s.length() > 0) {
                    all.add(label(3, 66 * i, 20 * y++, 66, 20, s));
                }
            }
        }
        return side(all.toArray(new Screens.C[0]));
    }

    /// "Container" and "Container" is not where it went.
    @Test
    void aCardThatWasMovedIsApprovedWhereItIs() throws IOException {
        Screens.Side was = board(0, true, false);
        ScreenDiff second = compare(was, board(1, true, false), board(1, true, false));
        assertTrue(isHeld(second, compare(was, board(1, true, false), board(1, true, false)), Change.MOVED));
        assertTrue(isHeld(second, compare(was, board(1, true, true), board(1, true, true)), Change.MOVED),
                "others are new, and this one is where it was");
        assertFalse(isHeld(second, compare(was, board(2, true, false), board(2, true, false)), Change.MOVED));
        assertFalse(isHeld(second, compare(was, board(1, false, false), board(1, false, false)), Change.MOVED));
    }

    private Screens.Side cards(boolean above, boolean button) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>();
        int y = 0;
        for (String s : new String[]{above ? "New" : "", "One", "Two", "Three"}) {
            if (s.length() > 0) {
                boolean has = button && "Two".equals(s);
                all.add(box(1, "BoxLayout-Y", 0, y, 200, has ? 60 : 30));
                all.add(label(2, 0, y, 200, 30, s));
                if (has) {
                    all.add(c(2, "com.codename1.ui.Button", 0, y + 30, 200, 30, "Delete card"));
                }
                y += has ? 60 : 30;
            }
        }
        return side(all.toArray(new Screens.C[0]));
    }

    /// Rejected, it would be called resolved if it had another id with a card above it.
    @Test
    void whatIsNewIsKnownByWhatItWasPutInto() throws IOException {
        Screens.Side was = cards(false, false);
        ScreenDiff first = compare(was, cards(false, true), cards(false, true));
        ScreenDiff then = compare(was, cards(true, true), cards(true, true));
        assertEquals(Collections.singletonList("added Button \"Delete card\""), real(first));
        assertEquals(Arrays.asList("added Button \"Delete card\"", "added Container"), real(then));
        assertTrue(then.find(print(first, Change.ADDED).split(" \\| ")[0]) != null, "it has another id");
    }

    /// A card of rows, which is as high as they are, between two labels.
    private Screens.Side list(String... rows) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>();
        all.add(label(1, 0, 0, 200, 20, "Settings"));
        all.add(box(1, "BoxLayout-Y", 0, 20, 200, 20 * rows.length));
        for (int i = 0; i < rows.length; i++) {
            all.add(label(2, 0, 20 + 20 * i, 200, 20, rows[i]));
        }
        all.add(label(1, 0, 20 + 20 * rows.length, 200, 20, "Foot"));
        return side(all.toArray(new Screens.C[0]));
    }

    private List<String> listed(Screens.Side was, String... rows) throws IOException {
        return real(compare(was, list(rows), list(rows)));
    }

    /// What is new can take the place of one of the two, which then has not moved at all.
    @Test
    void rowsThatWereSwappedWhereOthersCameOrWent() throws IOException {
        Screens.Side was = list("Sound", "Language", "Privacy");
        assertEquals(Arrays.asList("added Label \"Wifi\"", "moved Label \"Language\""),
                listed(was, "Wifi", "Sound", "Privacy", "Language"));
        // Of these it is the one that stayed where it was that is out of order, and not both others.
        assertEquals(Arrays.asList("added Label \"Phone\"", "added Label \"Wifi\"", "moved Label \"Privacy\""),
                listed(was, "Wifi", "Phone", "Privacy", "Sound", "Language"));
        assertEquals(Arrays.asList("added Label \"Wifi\""), listed(was, "Wifi", "Sound", "Language", "Privacy"));
        assertEquals(Arrays.asList("moved Label \"Privacy\"", "removed Label \"Sound\""),
                listed(was, "Privacy", "Language"));
        // The new row was approved, and the two below it are swapped after that.
        ScreenDiff order = compare(was, list("Wifi", "Phone", "Privacy", "Sound", "Language"), null);
        assertTrue(isHeld(order, compare(was, list("Wifi", "Phone", "Privacy", "Sound", "Language"), null),
                Change.MOVED));
        assertFalse(isHeld(order, compare(was, list("Wifi", "Sound", "Privacy", "Phone", "Language"), null),
                Change.MOVED));
    }

    /// A row of labels, where `date` stands for the day's.
    private Screens.Side row(int days, String... words) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>();
        all.add(box(1, "BoxLayout-X", 0, 0, 200, 20));
        int x = 0;
        for (String s : words) {
            String text = "date".equals(s) ? of(days * 1440, "EEEE") : s;
            all.add(label(2, x, 0, 7 * text.length(), 20, text));
            x += 7 * text.length();
        }
        return at(days * 1440, side(all.toArray(new Screens.C[0])));
    }

    /// Where it is says only that it is right after what is before it, on whichever day.
    @Test
    void anotherOrderAfterADate() throws IOException {
        Screens.Side was = row(0, "Copy", "date", "Sent", "Print");
        ScreenDiff approved = compare(was, row(1, "date", "Sent", "Copy", "Print"), null);
        assertEquals(Arrays.asList("moved Label \"Copy\""), real(approved));
        assertTrue(isHeld(approved, compare(was, row(2, "date", "Sent", "Copy", "Print"), null), Change.MOVED));
        assertFalse(isHeld(approved, compare(was, row(2, "date", "Sent", "Print", "Copy"), null), Change.MOVED));
    }

    /// 9:58 has no number that begins with a zero, and 10:05 has.
    @Test
    void aClockThatIsToldFromANewLabelBesideIt() throws IOException {
        for (String[] f : new String[][]{{"HH:mm", "10", "65"}, {"dd/MM/yyyy", "0", "" + 5 * 1440},
            {"d.M.yyyy", "" + -3 * 1440, "" + 1440}, {"MM/dd", "" + -2 * 1440, "" + 4 * 1440},
            {"h:mm a", "-125", "65"}, {"HH:mm:ss", "5", "15"}}) {
            long then = Long.parseLong(f[1]);
            long now = then + Long.parseLong(f[2]);
            Screens.Side was = at(then, side(label(1, 0, 0, 200, 20, "Store"),
                    label(1, 0, 20, 200, 20, of(then, f[0]))));
            Screens.Side is = at(now, side(label(1, 0, 0, 200, 20, "Store"), label(1, 0, 20, 200, 20, "Open daily"),
                    label(1, 0, 40, 200, 20, of(now, f[0]))));
            assertEquals(Arrays.asList("added Label \"Open daily\""), real(compare(was, is, is)), f[0]);
            assertEquals(Arrays.asList("removed Label \"Open daily\""), real(compare(is, was, was)), f[0]);
        }
    }

    /// Cards of a title and a number under it, 40 high.
    private Screens.Side cards(String... words) throws IOException {
        return cards(2, words);
    }

    /// Cards with `of` words one under the other in each.
    private Screens.Side cards(int of, String... words) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>();
        for (int i = 0; i < words.length; i++) {
            if (i % of == 0) {
                all.add(box(1, "BoxLayout-Y", 0, 20 * i, 200, 20 * of));
            }
            all.add(label(2, 0, 20 * i, 200, 20, words[i]));
        }
        return side("BoxLayout-Y", all.toArray(new Screens.C[0]));
    }

    /// The card has another balance every time, and is no less the card it was for that.
    @Test
    void aCardAboveOneWithARandomNumber() throws IOException {
        Screens.Side one = cards("Balance", "394.11");
        for (String[] random : new String[][]{{"550.22", "871.05"}, {"12.40", "1,310.96"}}) {
            Screens.Side two = cards("Sale today", "20% off", "Balance", random[0]);
            assertEquals(Arrays.asList("added Container"),
                    real(compare(one, two, cards("Sale today", "20% off", "Balance", random[1]))));
            assertEquals(Arrays.asList("removed Container"),
                    real(compare(two, one, cards("Balance", random[1]))));
        }
        // The first and the last of a list, and what is in the middle has a new title as well.
        Screens.Side was = cards("Cash", "1.10", "Stocks", "2.20", "Bonds", "3.30");
        assertEquals(Arrays.asList("added Container"), real(compare(was,
                cards("Gold", "9.10", "Cash", "8.10", "Stocks", "7.20", "Bonds", "6.30"),
                cards("Gold", "5.10", "Cash", "4.10", "Stocks", "3.20", "Bonds", "2.30"))));
    }

    /// Half of what the card says is what it said, and nothing of the one that is new.
    @Test
    void aCardAboveOneWithANewTitle() throws IOException {
        Screens.Side was = cards("Balance", "Paid monthly");
        Screens.Side is = cards("Sale today", "All of it", "Your balance", "Paid monthly");
        for (Screens.Side again : new Screens.Side[]{is, null}) {
            assertEquals(Arrays.asList("added Container", "reworded Label \"Your balance\""),
                    real(compare(was, is, again)));
            assertEquals(Arrays.asList("removed Container", "reworded Label \"Balance\""),
                    real(compare(is, was, again == null ? null : was)));
        }
    }

    /// One row for each three words, 40 high: a picture, two lines and, after them, `end`.
    private Screens.Side rows(String[] end, String... words) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>();
        for (int i = 0; i < words.length / 2; i++) {
            int y = 40 * i;
            all.add(box(1, "BorderLayout", 0, y, 200, 40));
            all.add(c(2, "com.example.Icon", 0, y, 20, 40, ""));
            all.add(box(2, "BoxLayout-Y", 20, y, 100, 40));
            all.add(label(3, 20, y, 100, 20, words[2 * i]));
            all.add(label(3, 20, y + 20, 100, 20, words[2 * i + 1]));
            for (int k = 0; k < end.length; k++) {
                all.add(c(2, end[k].length() == 0 ? "com.codename1.components.Switch" : "com.codename1.ui.Button",
                        120 + 40 * k, y, 40, 40, end[k]));
            }
        }
        return side("BoxLayout-Y", all.toArray(new Screens.C[0]));
    }

    /// An icon and a switch say nothing about which row it is, and two buttons that every row has
    /// are less than those and its second line.
    @Test
    void aRowAboveOneWithANewTitle() throws IOException {
        for (String[] end : new String[][]{{}, {""}, {"Edit"}, {"Edit", "Delete"}}) {
            Screens.Side was = rows(end, "Orders", "What you bought", "Returns", "What you sent");
            Screens.Side is = rows(end, "Gift card", "For a friend", "Orders and more", "What you bought", "Returns",
                    "What you sent");
            for (Screens.Side again : new Screens.Side[]{is, null}) {
                assertEquals(Arrays.asList("added Container", "reworded Label \"Orders and more\""),
                        real(compare(was, is, again)), end.length + " at the end");
            }
            assertEquals(Arrays.asList("removed Container", "reworded Label \"Orders\""), real(compare(is, was, was)));
        }
        // Nothing but one word of the title, and only one of the two can be the row that was.
        Screens.Side was = side("BoxLayout-Y", label(1, 0, 0, 200, 20, "Orders"));
        Screens.Side is = side("BoxLayout-Y", label(1, 0, 0, 200, 20, "Gift card"),
                label(1, 0, 20, 200, 20, "Your orders"));
        assertEquals(Arrays.asList("added Label \"Gift card\"", "reworded Label \"Your orders\""),
                real(compare(was, is, is)));
    }

    /// In a table a random tip and a button have a column each, and in both captures the button is as
    /// wide as somebody made it.
    @Test
    void aButtonThatWasMadeWiderBesideARandomTip() throws IOException {
        List<String> found = real(compare(table(100, "Tip of the day", 40), table(76, "Have a tea", 60),
                table(88, "Good mornings", 60)));
        assertEquals(Arrays.asList("resized Button \"Pay\""), found);
    }

    private Screens.Side table(int tip, String text, int button) throws IOException {
        return side(box(1, "TableLayout", 0, 0, 200, 20), label(2, 0, 0, tip, 20, text),
                button(2, 150 - button / 2, 0, button, 20, "Pay"));
    }

    /// The new card is approved with a line in it that is only there at times.
    @Test
    void aNewCardWithALineThatComesAndGoes() throws IOException {
        Screens.Side was = side(label(1, 0, 0, 200, 20, "Total"));
        ScreenDiff first = compare(was, card(true), card(false));
        assertEquals(1, real(first).size(), real(first).toString());
        ScreenDiff then = compare(was, card(false), card(true));
        assertTrue(isHeld(first, then, Change.ADDED));
        // By chance both captures of the next run have what the first of this one did.
        assertTrue(isHeld(first, compare(was, card(true), card(true)), Change.ADDED));
        assertTrue(isHeld(then, compare(was, card(false), card(false)), Change.ADDED));
    }

    private Screens.Side card(boolean line) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>(Arrays.asList(label(1, 0, 0, 200, 20, "Total"),
                box(1, "BoxLayout-Y", 0, 20, 200, 60), button(2, 0, 20, 200, 20, "Buy")));
        if (line) {
            all.add(label(2, 0, 40, 200, 20, "Rate us"));
        }
        return side(all.toArray(new Screens.C[0]));
    }

    /// The tip has a word of the last one by chance, and the next time it does not.
    @Test
    void aRowAboveATipThatIsNeverTheSame() throws IOException {
        Screens.Side was = side("BoxLayout-Y", label(1, 0, 0, 200, 20, "Drink water"));
        ScreenDiff first = compare(was, tips("Drink tea"), tips("Sleep well"));
        ScreenDiff next = compare(was, tips("Stay calm"), tips("Be kind"));
        assertEquals(Arrays.asList("added Label \"Drink tea\"", "reworded Label \"New here\""), real(first));
        assertEquals(Arrays.asList("added Label \"Stay calm\"", "reworded Label \"New here\""), real(next));
    }

    private Screens.Side tips(String tip) throws IOException {
        return side("BoxLayout-Y", label(1, 0, 0, 200, 20, "New here"), label(1, 0, 20, 200, 20, tip));
    }

    /// Two rows with the date in them that changed places are the two that there were.
    @Test
    void twoRowsWithADateChangePlaces() throws IOException {
        Screens.Side was = at(-2880, side("BoxLayout-Y", label(1, 0, 0, 200, 20, "Milk " + of(-2880, "dd/MM/yyyy")),
                label(1, 0, 20, 200, 20, "Eggs " + of(-2880, "dd/MM/yyyy"))));
        Screens.Side is = at(0, side("BoxLayout-Y", label(1, 0, 0, 200, 20, "Eggs " + of(0, "dd/MM/yyyy")),
                label(1, 0, 20, 200, 20, "Milk " + of(0, "dd/MM/yyyy"))));
        List<String> found = real(compare(was, is, is));
        assertEquals(1, found.size(), found.toString());
        assertTrue(found.get(0).startsWith("moved Label"), found.toString());
    }

    /// Every row has a "Buy" and a price that is another every time: only the name tells them apart.
    @Test
    void aRowAboveOthersThatAreHalfTheSame() throws IOException {
        Screens.Side was = cards(3, "Milk", "Buy", "1.10", "Eggs", "Buy", "2.20");
        assertEquals(Arrays.asList("added Container"), real(compare(was,
                cards(3, "Salt", "Buy", "9.10", "Milk", "Buy", "8.10", "Eggs", "Buy", "7.20"),
                cards(3, "Salt", "Buy", "5.10", "Milk", "Buy", "4.10", "Eggs", "Buy", "3.20"))));
        // Nor is it the one that has the most in common by chance, with a word changed as well.
        was = cards(4, "Milk", "Fresh", "Buy", "2 l");
        Screens.Side is = cards(4, "Bread", "Dark", "Buy", "500 g", "Milk", "Fresh", "Buy", "1 bottle");
        assertEquals(Arrays.asList("added Container", "reworded Label \"1 bottle\""), real(compare(was, is, is)));
    }

    /// Nothing in the new panel is ever the same, so it could be anything that was there.
    @Test
    void aPanelOfQuotesAboveACardWithANewTitle() throws IOException {
        Screens.Side was = cards("Balance", "Paid monthly");
        assertEquals(Arrays.asList("added Container", "reworded Label \"Your balance\""), real(compare(was,
                cards("Stay calm", "Be kind", "Your balance", "Paid monthly"),
                cards("Think big", "Go far", "Your balance", "Paid monthly"))));
        // One word stays of a card of five, and three of the others are random.
        was = cards(5, "Balance", "Today", "1.1", "2.2", "3.3");
        assertEquals(Arrays.asList("added Container", "reworded Label \"Your balance\""), real(compare(was,
                cards(5, "Sale", "Now", "All", "of", "it", "Your balance", "Today", "4.4", "5.5", "6.6"),
                cards(5, "Sale", "Now", "All", "of", "it", "Your balance", "Today", "7.7", "8.8", "9.9"))));
    }

    /// The same for a text on its own.
    @Test
    void aTextAboveOneWithARandomNumber() throws IOException {
        String visitors = "Visitors today: ";
        assertEquals(Arrays.asList("added Label \"Errors: 5\""), real(compare(
                side(label(1, 0, 0, 200, 20, visitors + 812)),
                side(label(1, 0, 0, 200, 20, "Errors: 5"), label(1, 0, 20, 200, 20, visitors + 921)),
                side(label(1, 0, 0, 200, 20, "Errors: 5"), label(1, 0, 20, 200, 20, visitors + 433)))));
    }

    private static String of(long minutes, String pattern) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(pattern, java.util.Locale.ENGLISH);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(NOON + minutes * MINUTE));
    }

    /// A row with a title in the middle and at its end a text that is `w` wide.
    private Screens.Side header(long minutes, String title, String end, int w) throws IOException {
        return at(minutes, side(box(1, "BorderLayout", 0, 0, 200, 20), label(2, 0, 0, 200 - w, 20, title),
                label(2, 200 - w, 0, w, 20, end)));
    }

    /// As `header`, with a button after the date.
    private Screens.Side tools(long minutes, String title, int w) throws IOException {
        return at(minutes, side(box(1, "BorderLayout", 0, 0, 200, 20), label(2, 0, 0, 160 - w, 20, title),
                box(2, "BoxLayout-X", 160 - w, 0, 40 + w, 20), label(3, 160 - w, 0, w, 20, of(minutes, "EEEE")),
                button(3, 160, 0, 40, 20, "Edit")));
    }

    @Test
    void aTitleBesideADateAndAButton() throws IOException {
        Screens.Side is = tools(2 * 1440, "Invoices", 80);
        assertFalse(compare(tools(0, "Invoices", 60), is, is).isDifferent(), "nothing was changed");
        is = tools(2 * 1440, of(2 * 1440, "HH:mm"), 80);
        assertFalse(compare(tools(0, of(0, "HH:mm"), 60), is, is).isDifferent(), "nothing was changed");
        is = tools(0, "Invoices", 80);
        assertTrue(compare(tools(0, "Invoices", 60), is, is).isDifferent());
    }

    /// The date in the middle has room left, so its own width moves nothing.
    @Test
    void aButtonBesideADateThatWasMadeWider() throws IOException {
        List<Screens.Side> sides = new ArrayList<Screens.Side>();
        for (int i = 0; i < 2; i++) {
            int w = 70 + 20 * i;
            sides.add(at(i * 2880, side(box(1, "BorderLayout", 0, 0, 200, 20),
                    box(2, "BoxLayout-X", 0, 0, 200 - w, 20), label(3, 0, 0, 60 + 20 * i, 20, of(i * 2880, "EEEE")),
                    button(2, 200 - w, 0, w, 20, "Edit"))));
        }
        assertEquals(Arrays.asList("resized Button \"Edit\""), real(compare(sides.get(0), sides.get(1), sides.get(1))));
    }

    /// The date is wider than the title, which has what it leaves.
    @Test
    void aTitleBesideALongDate() throws IOException {
        long days = 4 * 1440;
        Screens.Side was = header(0, "Invoices", of(0, "EEEE, MMMM d"), 118);
        Screens.Side is = header(days, "Invoices", of(days, "EEEE, MMMM d"), 126);
        ScreenDiff same = compare(was, is, is);
        assertEquals(Collections.emptyList(), real(same));
        assertFalse(same.isDifferent(), "nothing was changed");
        // Neither has other words, so somebody has made one of them wider.
        assertEquals(1, real(compare(was, header(0, "Invoices", of(0, "EEEE, MMMM d"), 126), null)).size());
        // Approved on one day, and nothing changed until the next.
        Screens.Side old = side(box(1, "BorderLayout", 0, 0, 200, 20));
        ScreenDiff first = compare(old, was, was);
        assertTrue(isHeld(first, compare(old, is, is), Change.ADDED));
    }
}
