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
