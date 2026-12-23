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
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// What two captures of the same code disagree on: neither a difference anyone made, nor an
/// excuse for one, nor the end of an approval.
class NoiseTest {
    private static final long MONDAY = 1797249600000L;   // 2026-12-14T12:00:00Z
    private static final long DAY = 24 * 3600_000L;
    private static final long MINUTE = 60_000L;

    @TempDir
    Path tmp;
    private int sides;

    private Screens.Side side(Screens.C... cs) throws IOException {
        List<Screens.C> all = new ArrayList<Screens.C>(Arrays.asList(cs));
        all.add(0, Screens.form());
        return new Screens.Side(new File(tmp.toFile(), "side" + sides++)).add("Cart", all.toArray(new Screens.C[0]));
    }

    private Screens.Side at(long when, Screens.C... cs) throws IOException {
        Screens.Side s = side(cs);
        assertTrue(new File(s.dir, "phone-light/Cart.tsv").setLastModified(when));
        return s;
    }

    private ScreenDiff compare(Screens.Side before, Screens.Side after, Screens.Side again) throws IOException {
        return ScreenDiff.compare("Cart", "Cart", "Cart", new Capture(before.dir), new Capture(after.dir),
                new Capture(again.dir), new File(tmp.toFile(), "diff"));
    }

    private static List<String> real(ScreenDiff d) {
        List<String> out = new ArrayList<String>();
        for (Change c : d.changes) {
            if (!c.unstable && c.follows == null) {
                out.add(c.kind + " " + c.component);
            }
        }
        return out;
    }

    private static Screens.C chart(int y, int color) {
        return Screens.at(1, "com.example.Chart", 0, y, Screens.W, 40, "", new Color(color));
    }

    private static Screens.C label(int y, int h, String text) {
        return Screens.at(1, "com.codename1.ui.Label", 0, y, Screens.W, h, text, Color.DARK_GRAY);
    }

    private static Screens.C button(int y, int h, String text) {
        return Screens.at(1, "com.codename1.ui.Button", 0, y, Screens.W, h, text, Color.BLUE);
    }

    /// Side by side, the two are one area to whoever looks at the pixels alone.
    @Test
    void twoChartsThatTouchAreBothNoise() throws IOException {
        ScreenDiff d = compare(side(chart(40, 0xff0000), chart(80, 0x00ff00)),
                side(chart(40, 0x0000ff), chart(80, 0xffff00)), side(chart(40, 0x00ffff), chart(80, 0xff00ff)));
        assertEquals(ScreenDiff.UNSTABLE, d.state, real(d).toString());
        assertEquals(2, d.changes.size(), "each is listed once");
    }

    /// Only the caret of the field blinks; what is new in the rest of it is a change.
    @Test
    void aCaretDoesNotExcuseTheRestOfItsField() throws IOException {
        Screens.C field = Screens.at(1, "com.example.Field", 0, 40, Screens.W, 40, "", Color.LIGHT_GRAY);
        Screens.C caret = Screens.at(1, "com.example.Overlay", 8, 44, 10, 24, "", Color.BLACK);
        Screens.C noCaret = Screens.at(1, "com.example.Overlay", 8, 44, 10, 24, "", null);
        Screens.C dot = Screens.at(1, "com.example.Field", 150, 40, 40, 40, "", Color.RED);
        assertEquals(ScreenDiff.UNSTABLE, compare(side(field, noCaret), side(field, caret), side(field, noCaret)).state);
        Screens.Side was = side(field, noCaret);
        Screens.Side is = side(field, caret);
        Screens.Side again = side(field, noCaret);
        for (Screens.Side s : new Screens.Side[]{is, again}) {
            java.awt.image.BufferedImage img = Screens.picture(Screens.form(), field, s == is ? caret : noCaret, dot); // NOPMD CompareObjectsWithEquals
            javax.imageio.ImageIO.write(img, "png", new File(s.dir, "phone-light/Cart.png"));
        }
        assertEquals(Collections.singletonList("painted Field"), real(compare(was, is, again)));
    }

    /// "Tue" says it is Tuesday to a capture made on one, and another day's has it as well.
    @Test
    void theNamesOfTheWeekAreNotTheTime() throws IOException {
        String[] days = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
        Screens.C[] row = new Screens.C[days.length];
        for (int i = 0; i < row.length; i++) {
            row[i] = Screens.at(1, "com.codename1.ui.Label", i * 28, 40, 28, 20, days[i], Color.DARK_GRAY);
        }
        ScreenDiff d = compare(at(MONDAY + DAY, row), at(MONDAY + 2 * DAY, row), at(MONDAY + 2 * DAY, row));
        assertEquals(ScreenDiff.UNCHANGED, d.state, real(d).toString());
    }

    /// A quote that wraps one time and not the next moves both buttons, and swaps neither.
    @Test
    void noiseDoesNotSwapTwoButtons() throws IOException {
        Screens.Side was = side(label(40, 20, "Quote one"), button(60, 40, "Pay"), button(100, 40, "Cancel"));
        ScreenDiff d = compare(was, side(label(40, 20, "Quote two"), button(60, 40, "Cancel"), button(100, 40, "Pay")),
                side(label(40, 40, "Quote three wraps"), button(80, 40, "Cancel"), button(120, 40, "Pay")));
        assertEquals(1, real(d).size(), real(d).toString());
        assertTrue(real(d).get(0).startsWith("moved Button"), real(d).toString());
        ScreenDiff same = compare(was, side(label(40, 20, "Quote two"), button(60, 40, "Pay"), button(100, 40, "Cancel")),
                side(label(40, 40, "Quote three wraps"), button(80, 40, "Pay"), button(120, 40, "Cancel")));
        assertEquals(ScreenDiff.UNSTABLE, same.state, real(same).toString());
    }

    /// A pixel of rounding is a pixel, and not eighty.
    @Test
    void aSizeIsNoiseOnlyAsFarAsItVaries() throws IOException {
        Screens.Side was = side(label(40, 20, "Quote"), button(60, 40, "Pay"));
        assertEquals(Collections.singletonList("resized Button \"Pay\""), real(compare(was,
                side(label(40, 20, "Quote"), button(60, 120, "Pay")),
                side(label(40, 21, "Quote"), button(61, 119, "Pay")))));
        assertEquals(ScreenDiff.UNSTABLE, compare(was, side(label(40, 21, "Quote"), button(61, 39, "Pay")),
                side(label(40, 20, "Quote"), button(60, 40, "Pay"))).state);
    }

    private static void assertHolds(ScreenDiff first, ScreenDiff then) {
        assertFalse(first.changes.isEmpty());
        for (Change c : first.changes) {
            if (!c.unstable) {
                Change d = then.find(c.identity());
                assertTrue(d != null, c.identity() + " is another change now");
                assertTrue(Change.isSamePrint(c.sightings.get("phone-light").print(),
                        d.sightings.get("phone-light").print()), c.identity() + ": " + d.values());
            }
        }
    }

    /// The approved words do not change; which of them is today's day does.
    @Test
    void anApprovalOutlivesTheDayInWordsThatStay() throws IOException {
        Screens.Side was = side(label(40, 20, "Always open"));
        List<ScreenDiff> known = new ArrayList<ScreenDiff>();
        for (int day = 0; day < 2; day++) {
            Screens.Side now = at(MONDAY + day * DAY, label(40, 20, "Open Mon to Fri"), label(60, 20, "Closed on Mon"));
            known.add(compare(was, now, now));
            assertEquals(2, real(known.get(day)).size());
        }
        assertHolds(known.get(0), known.get(1));
        Screens.Side other = at(MONDAY, label(40, 20, "Open Mon to Sat"), label(60, 20, "Closed on Mon"));
        ScreenDiff longer = compare(was, other, other);
        Change c = known.get(0).changes.get(0);
        assertFalse(Change.isSamePrint(c.sightings.get("phone-light").print(),
                longer.find(c.identity()).sightings.get("phone-light").print()), "Saturday was not approved");
    }

    private static Screens.C updated(int w, int h, String time, String padding) {
        Screens.C c = Screens.at(1, "com.codename1.ui.Label", 0, 40, w, h, "Updated " + time, new Color(time.hashCode()));
        c.style = c.style.replace("\t0,0,0,0\t0,0,0,0\t", "\t" + padding + "\t0,0,0,0\t");
        return c;
    }

    /// At ten the label is a digit wider, whatever was approved about it.
    @Test
    void anApprovalOutlivesTheWidthOfAClock() throws IOException {
        long nine = MONDAY - 180 * MINUTE;
        Screens.Side was = at(nine, updated(90, 20, "9:00", "0,0,0,0"));
        Screens.Side first = at(nine + 59 * MINUTE, updated(96, 26, "9:59", "3,3,3,3"));
        Screens.Side then = at(nine + 61 * MINUTE, updated(104, 26, "10:01", "3,3,3,3"));
        ScreenDiff d = compare(was, first, first);
        assertTrue(real(d).contains("restyled Label \"Updated 9:59\""), real(d).toString());
        assertHolds(d, compare(was, then, then));
    }

    /// The colour of an avatar is another one each time, its new padding is not.
    @Test
    void anApprovalOutlivesAPropertyThatIsNoise() throws IOException {
        Screens.Side was = side(Screens.button(40, 40, "Avatar", "Avatar", "111111", "2,2,2,2"));
        List<ScreenDiff> known = new ArrayList<ScreenDiff>();
        for (String[] colors : new String[][]{{"222222", "333333"}, {"444444", "555555"}}) {
            known.add(compare(was, side(Screens.button(40, 40, "Avatar", "Avatar", colors[0], "9,9,9,9")),
                    side(Screens.button(40, 40, "Avatar", "Avatar", colors[1], "9,9,9,9"))));
        }
        assertEquals(1, real(known.get(0)).size());
        assertHolds(known.get(0), known.get(1));
        Change c = known.get(0).changes.get(0);
        ScreenDiff wider = compare(was, side(Screens.button(40, 40, "Avatar", "Avatar", "444444", "12,12,12,12")),
                side(Screens.button(40, 40, "Avatar", "Avatar", "555555", "12,12,12,12")));
        assertFalse(Change.isSamePrint(c.sightings.get("phone-light").print(),
                wider.find(c.identity()).sightings.get("phone-light").print()), "more padding was not approved");
    }

    private static Screens.C[] rows(List<String> names) {
        Screens.C[] out = new Screens.C[names.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = label(40 + 20 * i, 20, names.get(i));
        }
        return out;
    }

    /// Nobody can say from the two that were captured which order the third has.
    @Test
    void aListInRandomOrderIsNoiseInEveryOrder() throws IOException {
        List<List<String>> orders = new ArrayList<List<String>>();
        for (String s : new String[]{"ABCD", "BADC", "DCBA", "ACBD", "DABC", "CADB"}) {
            orders.add(Arrays.asList(s.split("")));
        }
        Screens.Side was = side(rows(orders.get(0)));
        for (List<String> now : orders) {
            for (List<String> again : orders) {
                if (!now.equals(again)) {
                    ScreenDiff d = compare(was, side(rows(now)), side(rows(again)));
                    assertEquals(Collections.emptyList(), real(d), now + " and " + again);
                }
            }
        }
        // The order is the same in both, so somebody changed it.
        assertEquals(1, real(compare(was, side(rows(orders.get(4))), side(rows(orders.get(4))))).size());
    }

    private static Screens.C[] unnamed(int rows, Screens.C... more) {
        List<Screens.C> out = new ArrayList<Screens.C>();
        for (int i = 0; i < rows; i++) {
            out.add(new Screens.C(1, "com.codename1.ui.Container", "Row", 0, 40 + 20 * i, Screens.W, 20, "", "", "ffffff",
                    "0,0,0,0", null));
        }
        out.addAll(Arrays.asList(more));
        return out.toArray(new Screens.C[0]);
    }

    @Test
    void aListOfNoFixedLengthIsNoiseWithinReason() throws IOException {
        Screens.Side was = side(unnamed(2));
        assertEquals(ScreenDiff.UNSTABLE, compare(was, side(unnamed(4)), side(unnamed(3))).state);
        assertEquals(ScreenDiff.CHANGED, compare(was, side(unnamed(9)), side(unnamed(8))).state,
                "one more or less does not make seven");
        // At the base all of them fitted.
        Screens.C[][] full = {unnamed(2), unnamed(4), unnamed(3)};
        List<Screens.Side> sides = new ArrayList<Screens.Side>();
        for (Screens.C[] rows : full) {
            Screens.C list = Screens.box(1, "", 40, 50);
            list.line = rows.length > 2 ? list.line.replace("\t0\t0\t1\t1\t", "\t0\t1\t1\t1\t") : list.line;
            List<Screens.C> all = new ArrayList<Screens.C>(Collections.singletonList(list));
            for (Screens.C c : rows) {
                c.line = c.line.replace("C\t1\t", "C\t2\t").replace("\t200\t20\t", rows.length > 2 ? "\t194\t20\t"
                        : "\t200\t20\t");
                all.add(c);
            }
            sides.add(side(all.toArray(new Screens.C[0])));
        }
        ScreenDiff scrolls = compare(sides.get(0), sides.get(1), sides.get(2));
        assertEquals(ScreenDiff.UNSTABLE, scrolls.state, real(scrolls).toString());
        // Both captures have the new row, whatever else they disagree on.
        Screens.Side quotes = side(label(40, 20, "Quote 1"), label(60, 20, "Quote 2"));
        ScreenDiff d = compare(quotes, side(label(40, 20, "Offers"), label(60, 20, "Quote 7"), label(80, 20, "Quote 8")),
                side(label(40, 20, "Offers"), label(60, 20, "Quote 9")));
        assertTrue(real(d).contains("added Label \"Offers\"") || real(d).contains("reworded Label \"Offers\""),
                real(d).toString());
    }

    /// A tip of the day that is new: it is the same change whatever it says today.
    @Test
    void whatIsNewKeepsItsIdWhenItsWordsAreRandom() throws IOException {
        Screens.Side was = side(label(40, 20, "Title"));
        ScreenDiff first = compare(was, side(label(40, 20, "Title"), label(60, 20, "Stay calm")),
                side(label(40, 20, "Title"), label(60, 20, "Never give up")));
        assertEquals(Collections.singletonList("added Label \"Stay calm\""), real(first));
        assertHolds(first, compare(was, side(label(40, 20, "Title"), label(60, 20, "Drink water")),
                side(label(40, 20, "Title"), label(60, 20, "Sleep well"))));
    }

    private static Screens.C in(int depth, String cls, String layout, int x, int w, String text) {
        Screens.C c = Screens.at(depth, cls, x, 40, w, 20, text, Color.DARK_GRAY);
        c.line = c.line.replace("\tBoxLayout-Y\t", "\t" + layout + "\t");
        return c;
    }

    private static Screens.C[] besideTheTime(String time, int w, int to) {
        return new Screens.C[]{in(1, "com.codename1.ui.Container", "BoxLayout-X", 0, 200, ""),
            in(2, "com.codename1.components.SpanLabel", "BorderLayout", 0, w, ""),
            in(3, "com.codename1.ui.TextArea", "-", 0, w, time), in(2, "com.codename1.ui.Button", "-", to, 40, "Go")};
    }

    /// The button is where the time ends, which is a digit further at ten. Away from it, it is
    /// somewhere nobody approved.
    @Test
    void whatStandsBesideAClockIsHeldAgainstTheClock() throws IOException {
        long nine = MONDAY - 180 * MINUTE;
        Screens.Side was = at(nine, in(1, "com.codename1.ui.Container", "BoxLayout-X", 0, 200, ""),
                in(2, "com.codename1.components.SpanLabel", "BorderLayout", 0, 50, ""),
                in(3, "com.codename1.ui.TextArea", "-", 0, 50, "9:00"),
                in(2, "com.codename1.ui.Button", "-", 50, 40, "Go"));
        Screens.Side first = at(nine + 59 * MINUTE, besideTheTime("9:59", 50, 80));
        ScreenDiff approved = compare(was, first, first);
        assertEquals(Collections.singletonList("moved Button \"Go\""), real(approved));
        Screens.Side later = at(nine + 61 * MINUTE, besideTheTime("10:01", 58, 88));
        assertHolds(approved, compare(was, later, later));
        Screens.Side away = at(nine + 61 * MINUTE, besideTheTime("10:01", 58, 150));
        Change c = approved.find("moved " + approved.changes.get(approved.changes.size() - 1).key);
        assertFalse(Change.isSamePrint(c.sightings.get("phone-light").print(),
                compare(was, away, away).find(c.identity()).sightings.get("phone-light").print()));
    }
}
