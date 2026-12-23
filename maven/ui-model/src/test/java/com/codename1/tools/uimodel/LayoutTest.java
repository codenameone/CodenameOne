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

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/// Which moves and resizes only follow from another change. Whatever is taken to follow is not
/// on the list by itself, so each of these is a change somebody could miss, or one nobody made.
class LayoutTest {
    private static final String BOX_Y = "BoxLayout-Y";

    private static Screens.C at(int depth, String cls, String layout, int x, int y, int w, int h, String text) {
        Screens.C c = Screens.at(depth, "com.codename1.ui." + cls, x, y, w, h, text, null);
        c.line = c.line.replace("\tBoxLayout-Y\t", "\t" + layout + "\t");
        return c;
    }

    private static Screens.C form(String layout) {
        Screens.C c = Screens.form();
        c.line = c.line.replace("\tBoxLayout-Y\t", "\t" + layout + "\t");
        return c;
    }

    private static Screens.C box(int depth, String layout, int x, int y, int w, int h) {
        return at(depth, "Container", layout, x, y, w, h, "");
    }

    private static Screens.C label(int depth, int x, int y, int w, int h, String text) {
        return at(depth, "Label", "-", x, y, w, h, text);
    }

    private static Screens.C button(int depth, int x, int y, int w, int h, String text) {
        return at(depth, "Button", "-", x, y, w, h, text);
    }

    private static Screens.C padded(Screens.C c, String padding) {
        c.style = c.style.replace("\t0,0,0,0\t0,0,0,0\t", "\t" + padding + "\t0,0,0,0\t");
        return c;
    }

    private static Screens.C scrolling(Screens.C c) {
        c.line = c.line.replace("\t0\t0\t1\t1\t", "\t0\t1\t1\t1\t");
        return c;
    }

    private static Screens.C[] of(Screens.C... cs) {
        return cs;
    }

    private static void assertOwn(Screens.C[] before, Screens.C[] after, String... own) throws IOException {
        List<String> found = new ArrayList<String>();
        for (Change c : FormDiff.compare(Screens.model(before), Screens.model(after), "phone-light")) {
            if (c.follows == null) {
                found.add(c.kind + " " + c.component);
            }
        }
        Collections.sort(found);
        assertEquals(Arrays.asList(own), found);
    }

    /// The title is ten pixels taller, and the button below it six more than that further down.
    @Test
    void whatMovesFurtherThanItWasPushedIsMovedByItself() throws IOException {
        Screens.C[] was = of(form(BOX_Y), label(1, 0, 0, 200, 20, "Title"), button(1, 0, 20, 200, 30, "Pay"));
        assertOwn(was, of(form(BOX_Y), label(1, 0, 0, 200, 30, "Title"), button(1, 0, 30, 200, 30, "Pay")),
                "resized Label \"Title\"");
        assertOwn(was, of(form(BOX_Y), label(1, 0, 0, 200, 30, "Title"), button(1, 0, 36, 200, 30, "Pay")),
                "moved Button \"Pay\"", "resized Label \"Title\"");
    }

    /// A row that went leaves room, and nothing gets taller because of that.
    @Test
    void aButtonDoesNotGrowIntoRoomThatWasThere() throws IOException {
        assertOwn(of(form(BOX_Y), label(1, 0, 0, 200, 20, "Title"), label(1, 0, 20, 200, 60, "Promo"),
                button(1, 0, 80, 200, 30, "Pay")),
                of(form(BOX_Y), label(1, 0, 0, 200, 20, "Title"), button(1, 0, 20, 200, 80, "Pay")),
                "removed Label \"Promo\"", "resized Button \"Pay\"");
    }

    /// The last in its row had no more room than that, and has it now.
    @Test
    void whatWasCutOffGrowsIntoTheRoomThereIs() throws IOException {
        assertOwn(of(form(BOX_Y), box(1, "BoxLayout-X", 0, 0, 200, 20), label(2, 0, 0, 120, 20, "Now 20% off"),
                button(2, 120, 0, 80, 20, "Add to the cart")),
                of(form(BOX_Y), box(1, "BoxLayout-X", 0, 0, 200, 20), button(2, 0, 0, 160, 20, "Add to the cart")),
                "removed Label \"Now 20% off\"");
    }

    @Test
    void whatIsLaidOverOneAnotherPushesNothing() throws IOException {
        assertOwn(of(form("BorderLayout"), box(1, "LayeredLayout", 0, 0, 200, 300), button(2, 100, 240, 40, 40, "+")),
                of(form("BorderLayout"), box(1, "LayeredLayout", 0, 0, 200, 300), button(2, 60, 200, 40, 40, "+"),
                        label(2, 0, 0, 50, 50, "Beta")),
                "added Label \"Beta\"", "moved Button \"+\"");
    }

    /// The button made its bar higher, and that the middle of the screen lower.
    @Test
    void aTallerButtonIsOneChange() throws IOException {
        assertOwn(of(form("BorderLayout"), box(1, BOX_Y, 0, 0, 200, 260), label(2, 0, 0, 200, 20, "One"),
                box(1, BOX_Y, 0, 260, 200, 40), button(2, 0, 260, 200, 40, "Pay")),
                of(form("BorderLayout"), box(1, BOX_Y, 0, 0, 200, 230), label(2, 0, 0, 200, 20, "One"),
                        box(1, BOX_Y, 0, 230, 200, 70), button(2, 0, 230, 200, 70, "Pay")),
                "resized Button \"Pay\"");
        // Every cell of a row is as high as the row, so it cannot be told which of them it was.
        assertOwn(of(form(BOX_Y), box(1, "BorderLayout", 0, 0, 200, 30), label(2, 0, 0, 140, 30, "Milk"),
                button(2, 140, 0, 60, 30, "Add"), label(1, 0, 30, 200, 20, "Foot")),
                of(form(BOX_Y), box(1, "BorderLayout", 0, 0, 200, 60), label(2, 0, 0, 140, 60, "Milk"),
                        button(2, 140, 0, 60, 60, "Add"), label(1, 0, 60, 200, 20, "Foot")),
                "resized Container");
    }

    /// Less room makes the text narrower, that makes it wrap, and that makes what holds it higher.
    @Test
    void aTextThatWrapsFollowsFromWhatMadeItNarrower() throws IOException {
        Screens.C[] after = {form("BorderLayout"), padded(box(1, BOX_Y, 0, 0, 200, 300), "0,4,0,4"),
            box(2, "BorderLayout", 4, 0, 192, 40), at(3, "TextArea", "-", 4, 0, 192, 40, "Pay within ten days"),
            button(2, 4, 40, 192, 30, "Pay")};
        Screens.C[] before = {form("BorderLayout"), box(1, BOX_Y, 0, 0, 200, 300),
            box(2, "BorderLayout", 0, 0, 200, 20), at(3, "TextArea", "-", 0, 0, 200, 20, "Pay within ten days"),
            button(2, 0, 20, 200, 30, "Pay")};
        assertOwn(before, after, "restyled Container");
    }

    @Test
    void aPaddingAccountsForItsOwnPixelsOnly() throws IOException {
        Screens.C[] before = {form(BOX_Y), padded(button(1, 0, 0, 200, 30, "Pay"), "2,2,2,2")};
        assertOwn(before, of(form(BOX_Y), padded(button(1, 0, 0, 200, 32, "Pay"), "3,3,3,3")),
                "restyled Button \"Pay\"");
        assertOwn(before, of(form(BOX_Y), padded(button(1, 0, 0, 200, 120, "Pay"), "3,3,3,3")),
                "resized Button \"Pay\"", "restyled Button \"Pay\"");
    }

    /// 98 does not divide by three. The cells are a pixel narrower each, and nobody did that.
    @Test
    void roundingFollowsAndExplainsNothing() throws IOException {
        Screens.C[] before = {form(BOX_Y), box(1, "GridLayout", 0, 0, 99, 20), label(2, 0, 0, 33, 20, "A"),
            label(2, 33, 0, 33, 20, "B"), label(2, 66, 0, 33, 20, "C")};
        Screens.C[] narrower = {padded(form(BOX_Y), "0,2,0,1"), box(1, "GridLayout", 1, 0, 96, 20),
            label(2, 1, 0, 32, 20, "A"), label(2, 33, 0, 32, 20, "B"), label(2, 65, 0, 32, 20, "C")};
        assertOwn(before, narrower, "restyled CartForm [Form]");
        for (Change c : FormDiff.compare(Screens.model(before), Screens.model(narrower), "phone-light")) {
            assertEquals(false, c.sightings.get("phone-light").unstable, c.identity() + " is not noise");
        }
        assertOwn(of(form(BOX_Y), label(1, 0, 0, 200, 20, "A")), of(form(BOX_Y), label(1, 0, 0, 200, 21, "A")),
                "resized Label \"A\"");
    }

    /// One more fills the screen, and the list scrolls and has a bar beside it.
    @Test
    void aListThatOverflowsScrollsBecauseOfThat() throws IOException {
        Screens.C[] before = {form("BorderLayout"), box(1, BOX_Y, 0, 0, 200, 60), label(2, 0, 0, 200, 30, "A"),
            label(2, 0, 30, 200, 30, "B")};
        Screens.C[] after = {form("BorderLayout"), scrolling(box(1, BOX_Y, 0, 0, 200, 60)),
            label(2, 0, 0, 194, 30, "A"), label(2, 0, 30, 194, 30, "B"), label(2, 0, 60, 194, 30, "C")};
        assertOwn(before, after, "added Label \"C\"");
        assertOwn(before, of(form("BorderLayout"), scrolling(box(1, BOX_Y, 0, 0, 200, 60)),
                label(2, 0, 0, 200, 30, "A"), label(2, 0, 30, 200, 30, "B")), "restyled Container");
    }

    @Test
    void aGridFillsUpFromTheStart() throws IOException {
        assertOwn(of(form(BOX_Y), box(1, "GridLayout", 0, 0, 200, 40), label(2, 0, 0, 100, 20, "A"),
                label(2, 100, 0, 100, 20, "B"), label(2, 0, 20, 100, 20, "C")),
                of(form(BOX_Y), box(1, "GridLayout", 0, 0, 200, 20), label(2, 0, 0, 100, 20, "B"),
                        label(2, 100, 0, 100, 20, "C")),
                "removed Label \"A\"");
    }
}
