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
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScreenDiffTest {
    @TempDir
    Path tmp;

    private Screens.Side side(String name) {
        return new Screens.Side(new File(tmp.toFile(), name));
    }

    private ScreenDiff compare(Screens.Side before, Screens.Side after, Screens.Side again) throws IOException {
        Capture b = new Capture(before.dir);
        Capture a = new Capture(after.dir);
        for (String[] names : UiDiffRun.pair(b, a)) {
            if ("Cart".equals(names[0])) {
                return ScreenDiff.compare("Cart", names[1], names[2], b, a,
                        again == null ? null : new Capture(again.dir),
                        new File(tmp.toFile(), "diff"));
            }
        }
        throw new IOException("neither side has the screen");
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

    @Test
    void sameScreenIsUnchanged() throws IOException {
        Screens.C[] cs = {Screens.form(), Screens.label(1, 0, "Total")};
        ScreenDiff d = compare(side("b").add("Cart", cs), side("a").add("Cart", cs), side("n").add("Cart", cs));
        assertEquals(ScreenDiff.UNCHANGED, d.state);
        assertEquals(0, d.shots.get("phone-light").fraction);
        assertEquals("", d.reason);
    }

    private static Screens.C[] cart(String pay, String uiid, String bg, int tip) {
        Screens.C button = Screens.button(0, 40, pay, uiid, bg, "1,1,1,1");
        // The box has a style of its own as well, and the label in it has not.
        Screens.C box = new Screens.C(1, "com.codename1.ui.Container", uiid + "Box", 0, tip, Screens.W, 40, "", "",
                "none", "0,0,0,0", null);
        return tip == 200 ? new Screens.C[]{Screens.form(), button, box, Screens.label(2, 200, "Tip"),
            Screens.button(100, 40, "Skip", uiid, "cccccc", "1,1,1,1")}
                : new Screens.C[]{Screens.form(), button, box, Screens.label(2, tip, "Tip 10%")};
    }

    /// An application that names the styles of its dark mode itself has made each change once.
    @Test
    void stylesOfTheirOwnInDarkModeAreNotAnotherChange() throws IOException {
        Screens.Side b = side("b").add("Cart", cart("Pay", "Pay", "cccccc", 200)).in("phone-dark", "Cart",
                cart("Pay", "PayDark", "cccccc", 200));
        Screens.Side a = side("a").add("Cart", cart("Pay now", "Pay", "eeeeee", 220)).in("phone-dark", "Cart",
                cart("Pay now", "PayDark", "111111", 223));
        ScreenDiff d = compare(b, a, null);
        List<String> found = new ArrayList<String>();
        for (Change c : d.changes) {
            found.add(c.kind + " " + c.component + " " + c.sightings.keySet());
        }
        assertEquals(Arrays.asList("removed Button \"Skip\" [Pay] [phone-light, phone-dark]",
                "reworded Button \"Pay now\" [Pay] [phone-light, phone-dark]",
                "restyled Button \"Pay now\" [Pay] [phone-light]",
                "moved Container [PayBox] [phone-light, phone-dark]",
                "reworded Label \"Tip 10%\" [phone-light, phone-dark]",
                "restyled Button \"Pay now\" [PayDark] [phone-dark]"), found);
    }

    /// Nothing in the component tree differs, only what `paint` draws.
    @Test
    void customPaintingIsSeen() throws IOException {
        ScreenDiff d = compare(side("b").add("Cart", Screens.form(), Screens.badge(0, 0x336699)),
                side("a").add("Cart", Screens.form(), Screens.badge(0, 0xcc3311)), null);
        assertEquals(java.util.Collections.singletonList("painted Badge"), kinds(d));
        assertTrue(d.shots.get("phone-light").diff.isFile());
    }

    /// A row right under the badge differs as well: its area must not swallow the badge's.
    @Test
    void customPaintingBesideAnotherChangeIsSeen() throws IOException {
        ScreenDiff d = compare(
                side("b").add("Cart", Screens.form(), Screens.badge(0, 0x336699), Screens.label(1, 30, "Total")),
                side("a").add("Cart", Screens.form(), Screens.badge(0, 0xcc3311), Screens.label(1, 30, "Sum")), null);
        assertTrue(kinds(d).contains("painted Badge"), kinds(d).toString());
        assertTrue(kinds(d).contains("reworded Label \"Sum\""), kinds(d).toString());
    }

    /// Pushed down by a new row, every pixel of the badge differs and the row explains them;
    /// that it is also drawn differently has to be said all the same.
    @Test
    void customPaintingThatAlsoMovedIsSeen() throws IOException {
        Screens.C row = Screens.label(1, 0, "New row");
        ScreenDiff repainted = compare(side("b").add("Cart", Screens.form(), Screens.badge(0, 0x336699)),
                side("a").add("Cart", Screens.form(), row, Screens.badge(20, 0xcc3311)), null);
        assertTrue(kinds(repainted).contains("painted Badge"), kinds(repainted).toString());
        ScreenDiff moved = compare(side("b2").add("Cart", Screens.form(), Screens.badge(0, 0x336699)),
                side("a2").add("Cart", Screens.form(), row, Screens.badge(20, 0x336699)), null);
        assertEquals(java.util.Collections.singletonList("added Label \"New row\""), kinds(moved));
    }

    @Test
    void whatTwoRunsDisagreeOnIsNoiseAndStillListed() throws IOException {
        ScreenDiff d = compare(side("b").add("Cart", Screens.form(), clock("10:00"), Screens.label(1, 40, "Total")),
                side("a").add("Cart", Screens.form(), clock("10:01"), Screens.label(1, 40, "Total")),
                side("n").add("Cart", Screens.form(), clock("10:02"), Screens.label(1, 40, "Total")));
        assertEquals(ScreenDiff.UNSTABLE, d.state);
        assertFalse(d.isDifferent());
        assertEquals(1, d.changes.size());
        assertTrue(d.changes.get(0).unstable);
    }

    @Test
    void noiseDoesNotHideAChangeBesideIt() throws IOException {
        ScreenDiff d = compare(side("b").add("Cart", Screens.form(), clock("10:00"), Screens.label(1, 20, "Total")),
                side("a").add("Cart", Screens.form(), clock("10:01"), Screens.label(1, 20, "Sum")),
                side("n").add("Cart", Screens.form(), clock("10:02"), Screens.label(1, 20, "Sum")));
        assertEquals(ScreenDiff.CHANGED, d.state);
        assertEquals(java.util.Collections.singletonList("reworded Label \"Sum\""), kinds(d));
    }

    private static Screens.C clock(String time) {
        return new Screens.C(1, "com.codename1.ui.Label", "Label", 0, 0, 200, 20, "clock", time, "ffffff", "0,0,0,0",
                new java.awt.Color(0xff000000 | time.hashCode()));
    }

    @Test
    void addedRemovedAndUncapturedScreens() throws IOException {
        Screens.C[] cs = {Screens.form(), Screens.label(1, 0, "Total")};
        Screens.Side empty = side("empty").add("Other", cs);
        Screens.Side has = side("has").add("Cart", cs);
        assertEquals(ScreenDiff.ADDED, compare(empty, has, null).state);
        assertEquals(ScreenDiff.REMOVED, compare(has, empty, null).state);
        Screens.Side broken = side("broken").add("Cart", "form", "NullPointerException");
        ScreenDiff fails = compare(has, broken, null);
        assertEquals(ScreenDiff.UNCOMPARED, fails.state);
        assertTrue(fails.reason.contains("NullPointerException"), fails.reason);
        assertEquals(ScreenDiff.UNCOVERED, compare(broken, side("broken2").add("Cart", "form", "NullPointerException"),
                null).state);
        assertEquals(ScreenDiff.UNCOMPARED, compare(side("f1").add("Cart", "flow", "line 2: no Pay"),
                side("f2").add("Cart", "flow", "line 2: no Pay"), null).state);
    }

    private static String print(ScreenDiff d, String kind) {
        for (Change c : d.changes) {
            if (c.kind.equals(kind)) {
                return c.sightings.get("phone-light").print();
            }
        }
        throw new AssertionError("nothing is " + kind + " on " + d.name);
    }

    /// The same name at the same place is not the same button.
    @Test
    void aVerdictOnANewComponentIsOnWhatItShows() throws IOException {
        Screens.Side b = side("b").add("Cart", Screens.form());
        ScreenDiff pay = compare(b, side("a").add("Cart", Screens.form(), pay("Pay now", "00aa00")), null);
        ScreenDiff same = compare(b, side("a2").add("Cart", Screens.form(), pay("Pay now", "00aa00")), null);
        ScreenDiff delete = compare(b, side("a3").add("Cart", Screens.form(), pay("Delete account", "cc0000")), null);
        assertEquals(print(pay, Change.ADDED), print(same, Change.ADDED));
        assertFalse(Change.isSamePrint(print(pay, Change.ADDED), print(delete, Change.ADDED)));
        ScreenDiff gone = compare(side("a4").add("Cart", Screens.form(), pay("Pay now", "00aa00")), b, null);
        ScreenDiff other = compare(side("a5").add("Cart", Screens.form(), pay("Delete account", "cc0000")), b, null);
        assertFalse(Change.isSamePrint(print(gone, Change.REMOVED), print(other, Change.REMOVED)));
    }

    private static Screens.C pay(String text, String bg) {
        return new Screens.C(1, "com.codename1.ui.Button", "Button", 0, 0, 200, 40, "pay", text, bg, "2,2,2,2",
                new java.awt.Color(Integer.parseInt(bg, 16)));
    }

    /// What is in a new card is part of what was approved: where it is, and what the card paints around it.
    @Test
    void aVerdictOnANewCardIsOnHowItIsLaidOut() throws IOException {
        Screens.Side b = side("b").add("Cart", Screens.form());
        String card = print(compare(b, side("a").add("Cart", card(10, Color.LIGHT_GRAY)), null), Change.ADDED);
        assertEquals(card, print(compare(b, side("a2").add("Cart", card(10, Color.LIGHT_GRAY)), null), Change.ADDED));
        assertFalse(Change.isSamePrint(card, print(compare(b, side("a3").add("Cart", card(50, Color.LIGHT_GRAY)), null),
                Change.ADDED)), "the label is at the bottom of it now");
        assertFalse(Change.isSamePrint(card, print(compare(b, side("a4").add("Cart", card(10, Color.PINK)), null),
                Change.ADDED)), "a card that paints itself has no style to tell this by");
    }

    /// "9:59" is followed by "10:00", and what is in the middle of a card or at the end of it is elsewhere then.
    @Test
    void aVerdictOnANewCardDoesNotDependOnHowWideAClockIs() throws IOException {
        Screens.Side b = side("b").add("Cart", Screens.form());
        int i = 0;
        for (String layout : new String[]{"FlowLayout-center", "FlowLayout-right", "BorderLayout"}) {
            for (boolean beside : new boolean[]{false, true}) {
                String[] prints = new String[2];
                for (int wider = 0; wider < 2; wider++) {
                    int w = 60 + 10 * wider;
                    int x = (layout.endsWith("center") ? (200 - w) / 2 : 200 - w) - (beside ? 20 : 0);
                    Screens.C clock = Screens.at(2, "com.codename1.ui.Label", x, 10, w, 20, "Updated "
                            + (wider == 0 ? "9:59" : "10:00"), Color.GRAY);
                    Screens.C box = Screens.at(1, "com.codename1.ui.Container", 0, 0, 200, 100, "", null);
                    box.line = box.line.replace("BoxLayout-Y", layout);
                    Screens.C icon = Screens.at(2, "com.codename1.ui.Label", x + w, 10, 20, 20, "i", Color.BLUE);
                    Screens.C[] all = beside ? new Screens.C[]{Screens.form(), box, clock, icon}
                            : new Screens.C[]{Screens.form(), box, clock};
                    Screens.Side now = side("card" + i).add("Cart", all);
                    clock.line = clock.line.replace(wider == 0 ? "9:59" : "10:00", wider == 0 ? "9:58" : "10:01");
                    prints[wider] = print(compare(b, now, side("again" + i++).add("Cart", all)), Change.ADDED);
                }
                assertTrue(Change.isSamePrint(prints[0], prints[1]), layout + (beside ? " with an icon" : ""));
            }
        }
    }

    private static Screens.C[] card(int y, Color paint) {
        return new Screens.C[]{Screens.form(), Screens.at(1, "com.example.Card", 0, 0, 200, 100, "", paint),
            Screens.label(2, y, "Total")};
    }

    /// Painted once more in another colour, a new screen is another screen.
    @Test
    void aVerdictOnANewScreenIsOnItsPicture() throws IOException {
        Screens.Side none = side("none").add("Other", Screens.form());
        String blue = print(compare(none, side("a").add("Cart", Screens.form(), Screens.badge(0, 0x336699)), null),
                Change.ADDED);
        String red = print(compare(none, side("a2").add("Cart", Screens.form(), Screens.badge(0, 0xcc3311)), null),
                Change.ADDED);
        assertFalse(Change.isSamePrint(blue, red));
        Screens.C total = Screens.label(1, 40, "Total");
        String ten = print(compare(none, side("a3").add("Cart", Screens.form(), clock("10:00"), total),
                side("n3").add("Cart", Screens.form(), clock("10:01"), total)), Change.ADDED);
        String eleven = print(compare(none, side("a4").add("Cart", Screens.form(), clock("11:00"), total),
                side("n4").add("Cart", Screens.form(), clock("11:01"), total)), Change.ADDED);
        assertTrue(Change.isSamePrint(ten, eleven), "a clock on it is not what was approved");
    }

    /// Only the radius changed: neither the border's type nor any other field says so.
    @Test
    void aBorderDrawnDifferentlyIsARestyle() throws IOException {
        Screens.C was = Screens.drawn(Screens.button(0, 40, "Pay", "Button", "0a84ff", "2,2,2,2"), "1a2b", "-");
        Screens.C is = Screens.drawn(Screens.button(0, 40, "Pay", "Button", "0a84ff", "2,2,2,2"), "3c4d", "-");
        ScreenDiff d = compare(side("b").add("Cart", Screens.form(), was),
                side("a").add("Cart", Screens.form(), is), null);
        assertEquals(java.util.Collections.singletonList("restyled Button \"Pay\""), kinds(d));
        assertTrue(d.changes.get(0).values().contains("border none 1a2b -> none 3c4d"), d.changes.get(0).values());
    }

    /// A chart that is never drawn the same way twice is noise, and is listed as that.
    @Test
    void whatPaintsDifferentlyEveryTimeIsUnstable() throws IOException {
        ScreenDiff own = compare(side("b").add("Cart", Screens.form(), Screens.badge(0, 0x336699)),
                side("a").add("Cart", Screens.form(), Screens.badge(0, 0xcc3311)),
                side("n").add("Cart", Screens.form(), Screens.badge(0, 0x11cc33)));
        assertEquals(ScreenDiff.UNSTABLE, own.state);
        assertEquals(1, own.changes.size());
        ScreenDiff builtIn = compare(side("b2").add("Cart", Screens.form(), spinner(0x336699)),
                side("a2").add("Cart", Screens.form(), spinner(0xcc3311)),
                side("n2").add("Cart", Screens.form(), spinner(0x11cc33)));
        assertEquals(ScreenDiff.UNSTABLE, builtIn.state, "pixels alone differ, and that is not nothing");
    }

    private static Screens.C spinner(int color) {
        return new Screens.C(1, "com.codename1.components.InfiniteProgress", "InfiniteProgress", 0, 0, 200, 30, "", "",
                "ffffff", "0,0,0,0", new java.awt.Color(color));
    }

    /// The text of a clock is noise; its new font is not.
    @Test
    void aRestyledClockIsAChange() throws IOException {
        Screens.C later = clock("10:01");
        later.style = later.style.replace("MainRegular:18", "MainBold:24");
        Screens.C again = clock("10:02");
        again.style = later.style;
        ScreenDiff d = compare(side("b").add("Cart", Screens.form(), clock("10:00")),
                side("a").add("Cart", Screens.form(), later), side("n").add("Cart", Screens.form(), again));
        assertEquals(ScreenDiff.CHANGED, d.state);
        assertEquals(java.util.Collections.singletonList("restyled Label #clock"), kinds(d));
    }

    /// The base was captured yesterday, and both captures of today agree on the date.
    @Test
    void aDateIsNoiseThoughTwoRunsAgreeOnIt() throws IOException {
        Screens.Side b = side("b").add("Cart", Screens.form(), clock("Monday, Dec 21"));
        Screens.Side a = side("a").add("Cart", Screens.form(), clock("Tuesday, Dec 22"));
        Screens.Side late = side("late").add("Cart", Screens.form(), clock("Friday, Dec 25"));
        long monday = 1797854400000L;   // 2026-12-21T12:00:00Z
        for (Screens.Side s : new Screens.Side[]{b, a, late}) {
            File tsv = new File(s.dir, "phone-light/Cart.tsv");
            assertTrue(tsv.setLastModified(monday + (s == b ? 0 : 24 * 3600_000L))); // NOPMD CompareObjectsWithEquals
        }
        assertEquals(ScreenDiff.UNSTABLE, compare(b, a, a).state);
        assertEquals(ScreenDiff.CHANGED, compare(b, late, late).state, "a delivery date is not today's");
    }

    @Test
    void aScreenTheCaptureDidNotReachIsNotAGap() throws IOException {
        String lost = "not captured; see the logs beside the pictures";
        assertEquals(ScreenDiff.UNCOMPARED, compare(side("b").add("Cart", "form", lost),
                side("a").add("Cart", "form", lost), null).state);
        assertEquals(ScreenDiff.UNCOVERED, compare(side("b2").add("Cart", "form", "(needs constructor arguments)"),
                side("a2").add("Cart", "form", "(needs constructor arguments)"), null).state);
        String at = "NullPointerException at com.example.Cart.<init>(Cart.java:";
        assertEquals(ScreenDiff.UNCOVERED, compare(side("b3").add("Cart", "form", at + "10)"),
                side("a3").add("Cart", "form", at + "14)"), null).state, "the same failure, four lines down");
        assertEquals(ScreenDiff.UNCOMPARED, compare(side("b4").add("Cart", "form", at + "10)"),
                side("a4").add("Cart", "form", "IllegalStateException"), null).state);
    }

    /// Named with `forms`, a new class is one the base cannot find.
    @Test
    void aFormTheBaseDoesNotHaveIsAdded() throws IOException {
        Screens.Side missing = side("m").add("Cart", "form", "java.lang.ClassNotFoundException: com.example.Cart");
        Screens.Side has = side("h").add("Cart", Screens.form());
        assertEquals(ScreenDiff.ADDED, compare(missing, has, null).state);
        assertEquals(ScreenDiff.REMOVED, compare(has, missing, null).state);
        assertEquals(ScreenDiff.UNCOMPARED, compare(missing, side("m2").add("Cart", "form",
                "java.lang.ClassNotFoundException: com.example.Cart"), null).state, "a mistyped name");
        assertEquals(ScreenDiff.ADDED, compare(side("crash").add("Cart", "form", "NullPointerException"), has,
                null).state, "seen for the first time, now that it does not crash");
    }

    /// A flow gives its pictures names of their own, and what it shows is not a gap any more.
    @Test
    void aFormThatAFlowShowsIsNotUncovered() throws IOException {
        String why = "(needs a flow: the class has no public constructor without arguments)";
        Screens.Side was = side("b").add("OrderForm", "form", why).add("OtherForm", "form", why)
                .add("order.Placed", "flow", "ok", Screens.form("com.example.OrderForm"));
        Report r = UiDiffRun.compare(new Capture(was.dir), new Capture(was.dir), null, null,
                java.util.Collections.<String, String>emptyMap(), new File(tmp.toFile(), "reached"));
        List<String> all = new ArrayList<String>();
        for (org.json.JSONObject s : r.screens()) {
            all.add(s.getString("name") + " " + s.getString("state"));
        }
        java.util.Collections.sort(all);
        assertEquals(java.util.Arrays.asList("OtherForm uncovered", "order.Placed unchanged"), all);
        // The change gave the constructor an argument, and the flow that was written then shows both.
        Screens.Side old = side("b0").add("OrderForm", Screens.form("com.example.OrderForm"))
                .add("order.Placed", "flow", "ok", Screens.form("com.example.OrderForm"));
        Screens.Side now = side("a0").add("OrderForm", "form", why)
                .add("order.Placed", "flow", "ok", Screens.form("com.example.OrderForm"));
        r = UiDiffRun.compare(new Capture(old.dir), new Capture(now.dir), null, null,
                java.util.Collections.<String, String>emptyMap(), new File(tmp.toFile(), "reached"));
        assertEquals(1, r.screens().size(), r.json.toString());
        now = side("a1").add("OrderForm", "form", why);
        r = UiDiffRun.compare(new Capture(old.dir), new Capture(now.dir), null, null,
                java.util.Collections.<String, String>emptyMap(), new File(tmp.toFile(), "reached"));
        assertEquals(ScreenDiff.UNCOMPARED, r.find("OrderForm").getString("state"));
    }

    /// A dark capture of an application without a dark look is the light one again. That is said once
    /// for all of them, and of no application where one screen does look different.
    @Test
    void darkPicturesThatAreTheLightOnesAreSaidToBe() throws IOException {
        Screens.C[] cart = {Screens.form(), Screens.label(1, 40, "Total")};
        Screens.C[] night = {Screens.form(), Screens.label(1, 40, "Night")};
        Screens.Side was = side("b").add("CartForm", cart).in("phone-dark", "CartForm", cart);
        java.util.Map<String, String> about = new java.util.LinkedHashMap<String, String>();
        about.put("run.sizes", "phone=390x844@6:ios,desktop=1280x800@3.78");
        Report r = UiDiffRun.compare(new Capture(was.dir), new Capture(was.dir), null, null, about,
                new File(tmp.toFile(), "dark"));
        assertTrue(r.json.optString("note").contains("the same in dark mode as in light"), r.json.toString());
        org.json.JSONObject shots = r.find("CartForm").getJSONObject("shots");
        assertTrue(shots.getJSONObject("phone-dark").getBoolean(Report.AS_LIGHT));
        assertFalse(shots.getJSONObject("phone-light").has(Report.AS_LIGHT));
        assertTrue(ReportText.list(r.json).contains("Note: every screen looks the same in dark mode"),
                ReportText.list(r.json));

        Screens.Side now = side("a").add("CartForm", cart).in("phone-dark", "CartForm", cart)
                .add("AboutForm", cart).in("phone-dark", "AboutForm", night);
        r = UiDiffRun.compare(new Capture(now.dir), new Capture(now.dir), null, null, about,
                new File(tmp.toFile(), "dark"));
        assertEquals("", r.json.optString("note"));
        assertTrue(r.find("CartForm").getJSONObject("shots").getJSONObject("phone-dark").has(Report.AS_LIGHT));
        assertFalse(r.find("AboutForm").getJSONObject("shots").getJSONObject("phone-dark").has(Report.AS_LIGHT));
        // Without a dark capture there is nothing to say about one.
        Screens.Side light = side("l").add("CartForm", cart);
        assertEquals("", UiDiffRun.compare(new Capture(light.dir), new Capture(light.dir), null, null, about,
                new File(tmp.toFile(), "dark")).json.optString("note"));
    }

    @Test
    void aMillimeterIsWhatTheRunSaysItIs() {
        String sizes = "phone=390x844@6:ios, desktop=1280x800@3.78";
        assertEquals(6, UiModelSession.density(sizes, "phone-dark"), 0);
        assertEquals(3.78, UiModelSession.density(sizes, "desktop-light"), 0);
        assertEquals(0, UiModelSession.density(sizes, "tablet-light"), 0);
        assertEquals(0, UiModelSession.density("", "phone-light"), 0);
        assertEquals(0, UiModelSession.density("phone=390x844@six", "phone-light"), 0);
    }

    /// Once a second form has its simple name, each is known by its full one.
    @Test
    void aFormIsPairedByItsClass() throws IOException {
        Capture b = new Capture(side("b").of("a.Detail", "Detail", "ok", Screens.form())
                .of("x.Old", "Old", "ok", Screens.form()).dir);
        Capture a = new Capture(side("a").of("a.Detail", "a_Detail", "ok", Screens.form())
                .of("b.Detail", "b_Detail", "ok", Screens.form()).of("y.Old", "Old", "ok", Screens.form()).dir);
        List<String> pairs = new ArrayList<String>();
        for (String[] p : UiDiffRun.pair(b, a)) {
            pairs.add(String.join(" ", p[0], String.valueOf(p[1]), String.valueOf(p[2])));
        }
        assertEquals(java.util.Arrays.asList("a_Detail Detail a_Detail", "b_Detail null b_Detail", "Old Old Old"),
                pairs);
        pairs.clear();
        Capture c = new Capture(side("c").of("b.Detail", "Detail", "ok", Screens.form()).dir);
        for (String[] p : UiDiffRun.pair(a, c)) {
            pairs.add(String.join(" ", p[0], String.valueOf(p[1]), String.valueOf(p[2])));
        }
        assertEquals(java.util.Arrays.asList("Detail b_Detail Detail", "a_Detail a_Detail null", "Old Old null"),
                pairs);
    }

    /// A whole comparison asks for the causes last, and still knows what stands beside a component.
    @Test
    void sectionsThatTradedPlacesHaveACauseInTheReport() throws IOException {
        Screens.Side was = side("was");
        Screens.Side is = side("is");
        was.add("Cart", Screens.form(), Screens.label(1, 0, "Promo"),
                Screens.label(1, 40, "Tip your courier"));
        is.add("Cart", Screens.form(), Screens.label(1, 0, "Tip your courier"),
                Screens.label(1, 40, "Promo"));
        String line = "section(page, tr(\"Tip your courier\"));";
        String file = "common/src/main/java/com/example/Checkout.java";
        SourceChanges s = new SourceChanges(null);
        s.parse("diff --git a/" + file + " b/" + file + "\n--- a/" + file + "\n+++ b/" + file + "\n@@ -9,0 +10 @@\n+"
                + line + "\n@@ -30 +31,0 @@\n-" + line + "\n");
        Report r = UiDiffRun.compare(new Capture(was.dir), new Capture(is.dir), null, s,
                java.util.Collections.<String, String>emptyMap(), new File(tmp.toFile(), "report"));
        org.json.JSONArray causes = r.json.getJSONArray("causes");
        assertEquals(1, causes.length(), causes.toString());
        assertEquals(10, causes.getJSONObject(0).getInt("line"));
    }
}
