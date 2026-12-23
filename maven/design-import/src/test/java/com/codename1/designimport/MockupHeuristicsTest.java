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
package com.codename1.designimport;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What a UI kit mockup draws that is not the app: the phone's home indicator, a picture
/// drawn as a pile of shapes, a tab bar wrapped in its own backdrop. Each shape here is the
/// geometry a real kit used, rebuilt by hand.
class MockupHeuristicsTest {
    private static DNode node(String name, double x, double y, double w, double h) {
        return new DNode(name, name, x, y, w, h);
    }

    @Test
    void namesMatchWordsNotLettersInsideWords() {
        String[] field = {"input", "field", "edit"};
        assertFalse(Text.hasWord("credits", field), "Credits holds \"edit\" and is a chip");
        assertTrue(Text.hasWord("edit name", field));
        assertTrue(Text.hasWord("emailfield", field), "a lowered camel-case name ends with the word");
        assertTrue(Text.hasWord("input/email", field));
    }

    @Test
    void homeIndicatorIsPhoneChrome() {
        DNode screen = node("screen", 0, 0, 375, 812);
        DNode bar = node("Rectangle", 120, 799, 134, 5);
        assertTrue(StructureStage.isChrome(screen, bar, 1), "a thin centred bar at the bottom");
        DNode off = node("Rectangle", 10, 799, 134, 5);
        assertFalse(StructureStage.isChrome(screen, off, 1), "not centred: a divider, not the indicator");
        DNode button = node("Button", 120, 760, 134, 44);
        assertFalse(StructureStage.isChrome(screen, button, 1), "too tall to be the indicator");
        DNode named = node("Home Indicator", 0, 0, 10, 10);
        assertTrue(StructureStage.isChrome(screen, named, 2), "named for it");
        DNode tabletScreen = node("screen", 0, 0, 1024, 768);
        assertFalse(StructureStage.isChrome(tabletScreen, node("Rectangle", 412, 760, 200, 5), 1),
                "landscape: no home indicator rule");
    }

    @Test
    void overlappingShapesWithoutTextAreOnePicture() {
        DNode art = node("Illustration", 0, 0, 200, 160);
        DNode a = node("Oval", 0, 0, 120, 120);
        DNode b = node("Path", 60, 40, 140, 120);
        art.children.add(a);
        art.children.add(b);
        assertTrue(ClassifyStage.isIllustration(art, 0));
        assertFalse(ClassifyStage.isIllustration(art, 1), "text makes it UI");

        DNode row = node("Row", 0, 0, 200, 40);
        row.children.add(node("Oval", 0, 0, 40, 40));
        row.children.add(node("Oval", 60, 0, 40, 40));
        assertFalse(ClassifyStage.isIllustration(row, 0), "shapes side by side are separate items");
    }

    @Test
    void bareWrapperAroundAPictureIsLeftAlone() {
        DNode wrap = node("Screen Shot", 0, 0, 300, 200);
        DNode pic = node("Image", 0, 0, 300, 200);
        pic.role = DNode.Role.IMAGE;
        wrap.children.add(pic);
        assertFalse(ClassifyStage.isIllustration(wrap, 0), "a group around one picture adds nothing");
        DNode backdrop = node("Avatar", 0, 0, 80, 80);
        backdrop.background = Integer.valueOf(0xffeeeeee);
        backdrop.backgroundAlpha = 1;
        DNode face = node("Image", 10, 10, 60, 60);
        face.role = DNode.Role.IMAGE;
        backdrop.children.add(face);
        assertTrue(ClassifyStage.isIllustration(backdrop, 0), "a backdrop showing around the picture");
    }

    /// A row of Figma's auto layout, 360 wide: a letter for each child, capital when it fills.
    /// Four chips 230 wide in a column of 312. A frame that hugs them has no room on either side,
    /// which is not the same room on both: they start where the column does.
    @Test
    void aRowThatHugsItsChildrenStaysAtTheLeft() {
        assertFalse(chips(24, 230, 24).centerMain);
        assertTrue(chips(24, 312, 65).centerMain, "in the middle of a wider row");
        assertFalse(chips(24, 312, 24).centerMain, "at the left of a wider row");
    }

    private static DNode chips(double rowX, double rowW, double firstX) {
        DNode row = node("Chips", rowX, 300, rowW, 32);
        row.role = DNode.Role.CONTAINER;
        row.align = rowW == 312 ? DNode.Align.FILL : DNode.Align.LEFT;
        com.codename1.art.GroupNode source = new com.codename1.art.GroupNode();
        source.setAttribute("layoutMode", "HORIZONTAL");
        row.source = source;
        for (int i = 0; i < 4; i++) {
            DNode c = node("Chip" + i, firstX + i * 60, 300, 50, 32);
            c.role = DNode.Role.LABEL;
            c.text = c.name;
            c.source = new com.codename1.art.GroupNode();
            row.children.add(c);
        }
        DNode screen = node("Screen", 0, 0, 360, 760);
        DNode title = node("Title", 24, 100, 312, 30);
        title.role = DNode.Role.LABEL;
        title.text = "Title";
        screen.children.add(title);
        screen.children.add(row);
        new LayoutStage(new ImportSession(new com.codename1.art.ArtDocument(360, 760), "chips")).run(screen);
        assertEquals(DNode.Layout.BOX_X, row.layout);
        return row;
    }

    private static DNode autoLayout(DNode.Role role, String children, double... widths) {
        DNode row = node("Row", 0, 700, 360, 60);
        row.role = role;
        com.codename1.art.GroupNode source = new com.codename1.art.GroupNode();
        source.setAttribute("layoutMode", "HORIZONTAL");
        row.source = source;
        double x = 0;
        for (int i = 0; i < widths.length; i++) {
            DNode c = node(children.substring(i, i + 1), x, 700, widths[i], 60);
            c.role = DNode.Role.LABEL;
            c.text = c.name;
            c.source = new com.codename1.art.GroupNode();
            if (Character.isUpperCase(children.charAt(i))) {
                c.source.setAttribute("layoutSizingHorizontal", "FILL");
            }
            x += widths[i];
            row.children.add(c);
        }
        DNode screen = node("Screen", 0, 0, 360, 760);
        DNode title = node("Title", 0, 40, 360, 30);
        title.role = DNode.Role.LABEL;
        title.text = "Title";
        screen.children.add(title);
        screen.children.add(row);
        new LayoutStage(new ImportSession(new com.codename1.art.ArtDocument(360, 760), "rows")).run(screen);
        return row;
    }

    private static String laidOut(DNode row) {
        StringBuilder b = new StringBuilder(row.layout.name());
        for (DNode c : row.children) {
            b.append(' ').append(c.slot == null ? "" : c.slot + "=");
            for (DNode in : c.children) {
                b.append(in.name);
            }
            b.append(c.children.isEmpty() ? c.name : "");
        }
        return b.toString();
    }

    @Test
    void tabsThatShareTheBarAreAllItsOwn() {
        assertEquals("GRID A B C D", laidOut(autoLayout(DNode.Role.TABS, "ABCD", 90, 90, 90, 90)));
        assertEquals("GRID A B c D E", laidOut(autoLayout(DNode.Role.TABS, "ABcDE", 76, 76, 56, 76, 76)));
        assertEquals("BOX_X A b c", laidOut(autoLayout(DNode.Role.TABS, "Abc", 240, 60, 60)));
        assertEquals("BOX_X a b C", laidOut(autoLayout(DNode.Role.TABS, "abC", 60, 60, 240)));
        assertEquals("BORDER WEST=a CENTER=B EAST=C", laidOut(autoLayout(DNode.Role.TABS, "aBC", 40, 160, 160)));
    }

    /// A bar at the bottom of a screen is taken for tabs, and is often one wide button.
    @Test
    void theOnePartOfABarThatFillsItStretches() {
        assertEquals("BORDER CENTER=A", laidOut(autoLayout(DNode.Role.TABS, "A", 360)));
        assertEquals("BORDER WEST=a CENTER=B", laidOut(autoLayout(DNode.Role.TABS, "aB", 60, 300)));
        assertEquals("BORDER WEST=a CENTER=B EAST=c", laidOut(autoLayout(DNode.Role.TABS, "aBc", 60, 240, 60)));
    }

    /// Whichever of up to five children fill the row: each is still in it, in order, no side of
    /// it holds two, the one that fills it stretches when a side can hold what is beside it, and
    /// no tab is in a group, which would make one button of several.
    @Test
    void noRowLosesAChild() {
        for (DNode.Role role : new DNode.Role[]{DNode.Role.TABS, DNode.Role.CONTAINER}) {
            for (int count = 1; count <= 5; count++) {
                for (int fills = 0; fills < 1 << count; fills++) {
                    for (int uneven = 0; uneven < 2; uneven++) {
                        StringBuilder names = new StringBuilder();
                        double[] widths = new double[count];
                        for (int i = 0; i < count; i++) {
                            boolean f = (fills >> i & 1) == 1;
                            names.append((char) ((f ? 'A' : 'a') + i));
                            widths[i] = uneven == 1 && !f ? 30 : 360.0 / count;
                        }
                        DNode row = autoLayout(role, names.toString(), widths);
                        String said = role + " " + names + " " + uneven + ": " + laidOut(row);
                        StringBuilder in = new StringBuilder();
                        List<String> slots = new java.util.ArrayList<String>();
                        for (DNode c : row.children) {
                            for (DNode g : c.children) {
                                in.append(g.name);
                            }
                            in.append(c.children.isEmpty() ? c.name : "");
                            assertFalse(slots.contains(c.slot), said);
                            if (row.layout == DNode.Layout.BORDER) {
                                slots.add(c.slot);
                            }
                        }
                        assertEquals(names.toString(), in.toString(), said);
                        int first = Integer.numberOfTrailingZeros(fills);
                        if (Integer.bitCount(fills) == 1 && (role == DNode.Role.CONTAINER || first < 2 && count - first < 3)) {
                            assertTrue(row.layout == DNode.Layout.BORDER && slots.contains("CENTER"), said);
                        }
                        if (role == DNode.Role.TABS) {
                            assertEquals(count, row.children.size(), said);
                        }
                    }
                }
            }
        }
    }

    @Test
    void aRowGivesItsFreeSpaceToWhatFillsIt() {
        assertEquals("GRID A B C", laidOut(autoLayout(DNode.Role.CONTAINER, "ABC", 120, 120, 120)));
        assertEquals("BORDER WEST=ab CENTER=C EAST=de", laidOut(autoLayout(DNode.Role.CONTAINER, "abCde", 40, 40, 200, 40, 40)));
        assertEquals("BORDER CENTER=A EAST=bc", laidOut(autoLayout(DNode.Role.CONTAINER, "Abc", 280, 40, 40)));
        assertEquals("BOX_X A b C d", laidOut(autoLayout(DNode.Role.CONTAINER, "AbCd", 140, 40, 140, 40)));
    }

    @Test
    void tabBarAdoptsTheBackdropItIsWrappedIn() {
        DNode bar = node("Tab Bar", 0, 730, 375, 82);
        DNode backdrop = node("Background", 0, 730, 375, 82);
        backdrop.background = Integer.valueOf(0xff101010);
        backdrop.backgroundAlpha = 1;
        for (int i = 0; i < 4; i++) {
            backdrop.children.add(node("Tab " + i, 20 + i * 90, 745, 40, 40));
        }
        bar.children.add(backdrop);
        ClassifyStage.absorbWrapper(bar);
        assertEquals(4, bar.children.size(), "the tabs are the bar's own children");
        assertEquals(Integer.valueOf(0xff101010), bar.background, "with the backdrop's colour");
    }
}
