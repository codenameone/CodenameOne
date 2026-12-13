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
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Keynote builds read into the model: which object, its effect, when it starts and how
/// its text arrives.
class KeynoteBuildsTest extends UITestBase {
    private static KeynoteReaderTest.Pb anim(String effect, double seconds) {
        return new KeynoteReaderTest.Pb().s(2, effect).d(3, seconds).v(4, 11);
    }

    @Test
    void buildsFollowTheChunkOrder() throws IOException {
        // two shapes; build 60 dissolves 32 in, build 61 wipes 33 out by word; the chunks
        // play 61 first on a click, then 60 automatically after half a second
        KeynoteReaderTest.Archive a = KeynoteReaderTest.oneSlide(new KeynoteReaderTest.Pb()
                .ref(7, 32).ref(7, 33).ref(2, 60).ref(2, 61)
                .m(3, new KeynoteReaderTest.Pb().ref(1, 61).d(3, 0).d(4, 2).v(5, 0))
                .m(3, new KeynoteReaderTest.Pb().ref(1, 60).d(3, 0.5).d(4, 1).v(5, 1)));
        a.add(32, 3004, new KeynoteReaderTest.Pb().m(1, KeynoteReaderTest.drawable(0, 0, 50, 50)));
        a.add(33, 3004, new KeynoteReaderTest.Pb().m(1, KeynoteReaderTest.drawable(60, 0, 50, 50)));
        a.add(60, 8, new KeynoteReaderTest.Pb().s(1, "In").ref(2, 32)
                .m(4, new KeynoteReaderTest.Pb().m(23, anim("apple:dissolve", 1))));
        a.add(61, 8, new KeynoteReaderTest.Pb().s(1, "Out").ref(2, 33)
                .m(4, new KeynoteReaderTest.Pb().m(23, anim("apple:wipe", 2))
                        .s(7, "By Word")));
        Slide s = KeynoteReaderTest.read(KeynoteReaderTest.pack(a, false)).getSlides().get(0);
        List<Build> b = s.builds;
        assertEquals(2, b.size());
        assertEquals(s.elements.get(1).id, b.get(0).elementId);
        assertEquals(Build.EXIT, b.get(0).kind);
        assertEquals(Build.WIPE, b.get(0).effect);
        assertEquals(Build.BY_WORD, b.get(0).delivery);
        assertEquals(2000, b.get(0).duration);
        assertEquals(Build.ON_CLICK, b.get(0).trigger);
        assertEquals(s.elements.get(0).id, b.get(1).elementId);
        assertEquals(Build.ENTRANCE, b.get(1).kind);
        assertEquals(Build.FADE, b.get(1).effect, "Keynote's dissolve is a fade");
        assertEquals(Build.AFTER_PREVIOUS, b.get(1).trigger);
        assertEquals(500, b.get(1).delay);
        assertEquals(Transition.FROM_LEFT, b.get(1).direction);
    }

    @Test
    void effectNames() {
        assertEquals(Build.APPEAR, KeynoteReader.buildEffect("apple:typewriter"));
        assertEquals(Build.FLY, KeynoteReader.buildEffect("apple:move-in"));
        assertEquals(Build.DISSOLVE, KeynoteReader.buildEffect("apple:pixel-dissolve"));
        assertEquals(Build.FADE, KeynoteReader.buildEffect("apple:something-new"));
        assertEquals(Build.BY_PARAGRAPH, KeynoteReader.textDelivery("By Bullet"));
        assertTrue(Build.ALL_AT_ONCE.equals(KeynoteReader.textDelivery("All at Once")));
    }
}
