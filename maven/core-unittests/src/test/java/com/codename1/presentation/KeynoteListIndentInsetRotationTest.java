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
package com.codename1.presentation;

import com.codename1.junit.UITestBase;
import com.codename1.presentation.KeynoteReaderTest.Archive;
import com.codename1.presentation.KeynoteReaderTest.Pb;
import com.codename1.wordprocessing.Paragraph;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Code boxes Keynote draws on an unlabeled level-2 list inside a stroked box, turned
/// counterclockwise: the level's 36 point indent, the inset a border adds to the text, and
/// the sign of the angle.
class KeynoteListIndentInsetRotationTest extends UITestBase {

    /// A text box (2011) at the given angle, its style 71 or 72, its text storage 51.
    private static Pb box(float angle, long style) {
        Pb geo = new Pb().m(1, KeynoteReaderTest.pair(100, 100))
                .m(2, KeynoteReaderTest.pair(400, 200)).f(4, angle);
        return new Pb().m(1, new Pb().m(1, new Pb().m(1, geo)).ref(2, style)).ref(2, 51);
    }

    private static Slide read(float angle, long style) throws IOException {
        Archive a = KeynoteReaderTest.oneSlide(new Pb().ref(7, 30));
        a.add(30, 2011, box(angle, style));
        // the text sits at level 2 (index 1) of list style 61, whose levels draw no label
        // and indent 0 and 36 points
        a.add(51, 2001, new Pb().s(3, "int x = 1;")
                .m(6, new Pb().m(1, new Pb().v(1, 0).v(2, 1)))
                .m(7, new Pb().m(1, new Pb().v(1, 0).ref(2, 61))));
        a.add(61, 2023, new Pb().v(11, 0).v(11, 0).f(13, 0).f(13, 36));
        // 71 strokes the box with a 4 point border, 72 has none
        a.add(71, 3016, new Pb().m(11, new Pb().m(2,
                new Pb().m(1, KeynoteReaderTest.color(0, 0, 0)).f(2, 4))));
        a.add(72, 3016, new Pb().m(11, new Pb().m(2,
                new Pb().m(1, KeynoteReaderTest.color(0, 0, 0)).f(2, 0))));
        return KeynoteReaderTest.read(KeynoteReaderTest.pack(a, false)).getSlides().get(0);
    }

    @Test
    void unlabeledLevelTwoKeepsItsIndent() throws IOException {
        ShapeElement e = (ShapeElement) read(0, 71).elements.get(0);
        Paragraph p = (Paragraph) e.text.blocks.get(0);
        assertEquals(36, p.indent, 0.001f);
    }

    @Test
    void aBorderInsetsTheTextByHalfItsWidthAndAPoint() throws IOException {
        ShapeElement stroked = (ShapeElement) read(0, 71).elements.get(0);
        ShapeElement plain = (ShapeElement) read(0, 72).elements.get(0);
        assertEquals(plain.text.left + 3, stroked.text.left, 0.001f);
        assertEquals(plain.text.top + 3, stroked.text.top, 0.001f);
        assertEquals(plain.text.right + 3, stroked.text.right, 0.001f);
        assertEquals(plain.text.bottom + 3, stroked.text.bottom, 0.001f);
    }

    @Test
    void keynoteAnglesTurnCounterclockwise() throws IOException {
        assertEquals(330, read(30, 72).elements.get(0).rotation, 0.001f);
    }
}
