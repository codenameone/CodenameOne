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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FormDiffTest {
    private static List<Change> diff(Screens.C[] before, Screens.C... after) throws IOException {
        return FormDiff.compare(Screens.model(before), Screens.model(after), "phone-light");
    }

    private static Screens.C[] of(Screens.C... cs) {
        return cs;
    }

    private static List<String> lines(List<Change> changes) {
        List<String> out = new ArrayList<String>();
        for (Change c : changes) {
            if (c.follows == null) {
                out.add((c.kind + " " + c.component + " " + c.values()).trim());
            }
        }
        return out;
    }

    private static List<String> only(String... s) {
        return java.util.Arrays.asList(s);
    }

    /// The second `row` is known as `row~2`, which an application can call a component as well.
    @Test
    void aNameThatLooksLikeASecondOneIsAnother() throws IOException {
        Screens.C[] three = {Screens.form(), Screens.named(Screens.label(1, 0, "One"), "row"),
            Screens.named(Screens.label(1, 20, "Two"), "row~2"), Screens.named(Screens.label(1, 40, "Three"), "row"),
            Screens.label(1, 60, "a~2"), Screens.label(1, 80, "a"), Screens.label(1, 100, "a")};
        java.util.Set<String> keys = new java.util.HashSet<String>();
        for (Node n : Screens.model(three).nodes) {
            assertTrue(keys.add(n.key), n.key + " is two components");
        }
        assertEquals(three.length, keys.size());
        Screens.C[] worded = {Screens.form(), Screens.named(Screens.label(1, 0, "One"), "row"),
            Screens.named(Screens.label(1, 20, "Zwei"), "row~2"), Screens.named(Screens.label(1, 40, "Drei"), "row"),
            Screens.label(1, 60, "a~2"), Screens.label(1, 80, "a"), Screens.label(1, 100, "a")};
        java.util.Set<String> ids = new java.util.HashSet<String>();
        for (Change c : diff(three, worded)) {
            assertTrue(ids.add(c.identity()), "one verdict would be on two components");
        }
        assertEquals(2, ids.size());
    }

    @Test
    void theSameFormHasNoDifferences() throws IOException {
        Screens.C[] form = of(Screens.form(), Screens.label(1, 0, "Total"), Screens.label(1, 20, "Total"));
        assertEquals(only(), lines(diff(form, form)));
    }

    @Test
    void newWordsAreTheSameLabel() throws IOException {
        assertEquals(only("reworded Label \"Sum\" text \"Total\" -> \"Sum\""),
                lines(diff(of(Screens.form(), Screens.label(1, 0, "Total"), Screens.label(1, 20, "Tax")),
                        Screens.form(), Screens.label(1, 0, "Sum"), Screens.label(1, 20, "Tax"))));
    }

    /// Both are in the one line, and the text is what it is called by.
    @Test
    void newWordsAndANewHintAreBothSaid() throws IOException {
        Change c = diff(of(Screens.form(), hinted("Bob", "Name")), Screens.form(), hinted("Ann", "Full name")).get(0);
        assertEquals("text \"Bob\" -> \"Ann\", hint \"Name\" -> \"Full name\"", c.values().trim());
        assertEquals("Bob>Ann", c.textBefore + ">" + c.textAfter);
        c = diff(of(Screens.form(), hinted("", "Name")), Screens.form(), hinted("", "Full name")).get(0);
        assertEquals("Name>Full name", c.textBefore + ">" + c.textAfter);
    }

    private static Screens.C hinted(String text, String hint) {
        Screens.C c = Screens.value(Screens.at(1, "com.codename1.ui.TextField", 0, 0, 200, 20, text, null), "-");
        c.style = c.style.substring(0, c.style.length() - 1) + hint;
        return c;
    }

    /// The second says most of what the first did, and is no less the second for that.
    @Test
    void twoLabelsWithNewWordsAreStillTheTwo() throws IOException {
        assertEquals(only("reworded Label \"Sum\" text \"Total of all items\" -> \"Sum\"",
                "reworded Label \"Tax on the total of all items\" text \"Tax\" -> \"Tax on the total of all items\""),
                lines(diff(of(Screens.form(), Screens.label(1, 0, "Total of all items"), Screens.label(1, 20, "Tax")),
                        Screens.form(), Screens.label(1, 0, "Sum"),
                        Screens.label(1, 20, "Tax on the total of all items"))));
    }

    @Test
    void whatIsPushedDownFollowsFromWhatWasAdded() throws IOException {
        List<Change> found = diff(of(Screens.form(), Screens.label(1, 0, "A"), Screens.label(1, 20, "B")),
                Screens.form(), Screens.label(1, 0, "A"), Screens.label(1, 20, "New"), Screens.label(1, 40, "B"));
        assertEquals(only("added Label \"New\""), lines(found));
        assertEquals(2, found.size(), "B moved, and the list has to say so");
    }

    @Test
    void newWordsThatTakeTheSameRoomDoNotExplainATallerButton() throws IOException {
        assertEquals(only("reworded Label \"Sum\" text \"Total\" -> \"Sum\"",
                "resized Button \"Pay\" [PayButton] size 200x40 -> 200x60"),
                lines(diff(of(Screens.form(), Screens.label(1, 0, "Total"),
                        Screens.button(20, 40, "Pay", "PayButton", "0a5fd6", "2,2,2,2")),
                        Screens.form(), Screens.label(1, 0, "Sum"),
                        Screens.button(20, 60, "Pay", "PayButton", "0a5fd6", "2,2,2,2"))));
    }

    @Test
    void whatATallerButtonPushesDownIsNotAChangeOfItsOwn() throws IOException {
        List<Change> found = diff(of(Screens.form(), Screens.button(0, 40, "Pay", "PayButton", "0a5fd6", "2,2,2,2"),
                Screens.label(1, 40, "A"), Screens.label(1, 60, "B")),
                Screens.form(), Screens.button(0, 60, "Pay", "PayButton", "0a5fd6", "2,2,2,2"),
                Screens.label(1, 60, "A"), Screens.label(1, 80, "B"));
        assertEquals(only("resized Button \"Pay\" [PayButton] size 200x40 -> 200x60"), lines(found));
        assertEquals(3, found.size());
    }

    /// "Total:" is ten pixels wider than "Total", and nothing under it is taller for that.
    @Test
    void aNeighbourThatGrewDoesNotExplainMoreThanItGrew() throws IOException {
        List<Change> found = diff(of(Screens.form(), Screens.at(1, "com.codename1.ui.Label", 0, 40, 60, 20,
                "Total", null), Screens.at(1, "com.codename1.ui.Button", 0, 60, 200, 40, "Pay", null)),
                Screens.form(), Screens.at(1, "com.codename1.ui.Label", 0, 40, 70, 20, "Total:", null),
                Screens.at(1, "com.codename1.ui.Button", 0, 60, 200, 100, "Pay", null));
        for (Change c : found) {
            assertEquals(Change.RESIZED.equals(c.kind) && c.component.startsWith("Label"), c.follows != null,
                    c.kind + " " + c.component);
        }
        assertEquals(3, found.size());
    }

    /// Two buttons that changed places: one of them went past the other, which made room.
    @Test
    void aSwapIsOneMove() throws IOException {
        List<Change> found = diff(of(Screens.form(), Screens.button(40, 40, "Pay", "Button", "ffffff",
                "0,0,0,0"), Screens.button(80, 40, "Cancel", "Button", "ffffff", "0,0,0,0")),
                Screens.form(), Screens.button(40, 40, "Cancel", "Button", "ffffff", "0,0,0,0"),
                Screens.button(80, 40, "Pay", "Button", "ffffff", "0,0,0,0"));
        assertEquals(2, found.size());
        assertEquals(1, (found.get(0).follows == null ? 1 : 0) + (found.get(1).follows == null ? 1 : 0));
    }

    @Test
    void aComponentTakenToAnotherContainerMoved() throws IOException {
        List<Change> found = diff(
                of(Screens.form(), Screens.box(1, "top", 0, 40), Screens.label(2, 0, "A"), Screens.label(2, 20, "B"),
                        Screens.box(1, "end", 40, 20), Screens.label(2, 40, "C")),
                Screens.form(), Screens.box(1, "top", 0, 20), Screens.label(2, 0, "A"), Screens.box(1, "end", 20, 40),
                Screens.label(2, 20, "C"), Screens.label(2, 40, "B"));
        assertEquals(only("moved Label \"B\" parent Container #top -> Container #end"), lines(found));
    }

    @Test
    void aStyleNamesThePropertiesAndTheStyle() throws IOException {
        List<Change> found = diff(of(Screens.form(), Screens.button(0, 40, "Pay", "PayButton", "0a5fd6", "2,2,2,2")),
                Screens.form(), Screens.button(0, 54, "Pay", "PayButton", "18794e", "9,9,9,9"));
        assertEquals(only("restyled Button \"Pay\" [PayButton] bg 0a5fd6 -> 18794e, padding 2,2,2,2 -> 9,9,9,9"),
                lines(found));
    }

    @Test
    void aNamedComponentIsFoundWhereverItWent() throws IOException {
        Screens.C was = new Screens.C(1, "com.codename1.ui.Label", "Label", 0, 0, 50, 20, "total", "1", "ffffff",
                "0,0,0,0", null);
        Screens.C now = new Screens.C(2, "com.codename1.ui.Label", "Label", 0, 20, 50, 20, "total", "2", "ffffff",
                "0,0,0,0", null);
        List<String> found = lines(diff(of(Screens.form(), was, Screens.box(1, "end", 20, 20)), Screens.form(),
                Screens.box(1, "end", 20, 20), now));
        assertTrue(found.contains("reworded Label #total text \"1\" -> \"2\""), found.toString());
        for (String f : found) {
            assertTrue(!f.startsWith("added") && !f.startsWith("removed"), found.toString());
        }
    }

    @Test
    void anIgnoredComponentIsLeftOut() throws IOException {
        FormModel before = FormModel.parse(Screens.tsv(Screens.form(), Screens.label(1, 0, "10:01"))
                + "IGNORE\t10:01\n");
        FormModel after = FormModel.parse(Screens.tsv(Screens.form(), Screens.label(1, 0, "10:02"))
                + "IGNORE\t10:02\n");
        assertEquals(0, FormDiff.compare(before, after, "phone-light").size());
    }

    @Test
    void identitySurvivesAnotherRun() throws IOException {
        Screens.C[] before = of(Screens.form(), Screens.label(1, 0, "Total"));
        String first = diff(before, Screens.form(), Screens.label(1, 0, "Sum")).get(0).identity();
        String second = diff(before, Screens.form(), Screens.label(1, 0, "Sum"), Screens.label(1, 20, "More")).get(0)
                .identity();
        assertNotNull(first);
        assertEquals(first, second);
    }

    @Test
    void aModelWithoutAFormIsRefused() {
        IOException e = org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> FormModel.parse("DISPLAY\t1\t1\n"));
        assertTrue(e.getMessage().contains("no components"));
    }

    /// The first without a twin is the new one, and the one between the same two is the old.
    @Test
    void aNewRowIsNotTheOneFurtherDownThatWasReworded() throws IOException {
        assertEquals(only("added Label \"Zoe\"", "reworded Label \"Caroline\" text \"Carol\" -> \"Caroline\""),
                lines(diff(of(Screens.form(), Screens.label(1, 0, "Alice"), Screens.label(1, 20, "Bob"),
                        Screens.label(1, 40, "Carol"), Screens.label(1, 60, "Dave")),
                        Screens.form(), Screens.label(1, 0, "Zoe"), Screens.label(1, 20, "Alice"),
                        Screens.label(1, 40, "Bob"), Screens.label(1, 60, "Caroline"), Screens.label(1, 80, "Dave"))));
    }

    /// The card is found by its name wherever it is, and what is in it with it.
    @Test
    void whatIsInANamedCardStaysInIt() throws IOException {
        List<String> found = lines(diff(
                of(Screens.form(), Screens.at(1, "com.codename1.ui.Tabs", 0, 0, Screens.W, 60, "", null),
                        Screens.box(2, "card", 0, 60), Screens.label(3, 0, ""), Screens.label(3, 20, "Title")),
                Screens.form(), Screens.box(1, "card", 0, 60), Screens.label(2, 0, ""), Screens.label(2, 20, "Title")));
        assertEquals(2, found.size(), found.toString());
        assertTrue(found.get(0).startsWith("removed Tabs") && found.get(1).startsWith("moved Container #card"),
                found.toString());
    }

    /// Every row has a "Delete", so the one of a row that is gone is not that of a new one.
    @Test
    void whatEveryRowHasIsNotLookedForElsewhere() throws IOException {
        List<String> found = lines(diff(
                of(Screens.form(), Screens.box(1, "one", 0, 40), Screens.box(2, "", 0, 20), Screens.label(3, 0, "Ann"),
                        Screens.label(3, 10, "Delete"), Screens.box(1, "two", 40, 20), Screens.label(2, 40, "Delete")),
                Screens.form(), Screens.box(1, "one", 0, 0), Screens.box(1, "two", 0, 60), Screens.label(2, 0, "Delete"),
                Screens.box(2, "", 20, 20), Screens.label(3, 20, "Eve"), Screens.label(3, 30, "Delete")));
        assertTrue(!found.toString().contains("moved Label"), found.toString());
        assertTrue(found.toString().contains("removed Container") && found.toString().contains("added Container"),
                found.toString());
    }

    @Test
    void aNewNameIsNothingToSee() throws IOException {
        Screens.C was = new Screens.C(1, "com.codename1.ui.Button", "Button", 0, 0, 40, 40, "pay", "", "ffffff",
                "0,0,0,0", null);
        Screens.C is = new Screens.C(1, "com.codename1.ui.Button", "Button", 0, 0, 40, 40, "payNow", "", "ffffff",
                "0,0,0,0", null);
        assertEquals(only(), lines(diff(of(Screens.form(), was), Screens.form(), is)));
    }
}
