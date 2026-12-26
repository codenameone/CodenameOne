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
/// its text arrives. The archives are synthetic, laid out as the descriptors Keynote
/// carries (`KNArchives.proto`) say: chunks are type 153 objects the slide references in
/// field 43, a build references its drawable in field 1 and keeps its animation in field 18
/// of its attributes.
class KeynoteBuildsTest extends UITestBase {
    private static KeynoteReaderTest.Pb anim(String type, String effect, double seconds,
            int direction) {
        return new KeynoteReaderTest.Pb().s(1, type).s(2, effect).d(3, seconds)
                .v(4, direction);
    }

    private static KeynoteReaderTest.Pb build(long drawable, String delivery,
            KeynoteReaderTest.Pb attributes) {
        return new KeynoteReaderTest.Pb().ref(1, drawable).s(2, delivery).d(3, 1)
                .m(4, attributes);
    }

    private static KeynoteReaderTest.Pb chunk(long build, double delay, double seconds,
            int automatic, int referent) {
        return new KeynoteReaderTest.Pb().ref(1, build).d(3, delay).d(4, seconds)
                .v(5, automatic).v(6, referent);
    }

    private static KeynoteReaderTest.Archive shapes(KeynoteReaderTest.Pb slide) {
        KeynoteReaderTest.Archive a = KeynoteReaderTest.oneSlide(slide);
        a.add(32, 3004, new KeynoteReaderTest.Pb().m(1, KeynoteReaderTest.drawable(0, 0, 50, 50)));
        a.add(33, 3004, new KeynoteReaderTest.Pb().m(1, KeynoteReaderTest.drawable(60, 0, 50, 50)));
        a.add(34, 3004, new KeynoteReaderTest.Pb().m(1, KeynoteReaderTest.drawable(0, 60, 50, 50)));
        return a;
    }

    @Test
    void buildsFollowTheChunkOrder() throws IOException {
        // build 61 wipes 33 out by word on a click; 60 moves 32 in half a second after it;
        // 62 zooms 34 in with it. 61 has a second chunk, as a build by bullet has.
        KeynoteReaderTest.Archive a = shapes(new KeynoteReaderTest.Pb()
                .ref(7, 32).ref(7, 33).ref(7, 34).ref(2, 60).ref(2, 61).ref(2, 62)
                .ref(43, 70).ref(43, 71).ref(43, 72).ref(43, 73));
        a.add(60, 8, build(32, "All at Once", new KeynoteReaderTest.Pb()
                .m(18, anim("In", "apple:move in", 1, 11)).v(20, 1)));
        a.add(61, 8, build(33, "All at Once", new KeynoteReaderTest.Pb()
                .m(18, anim("Out", "apple:wipe", 2, 12)).v(20, 2).v(21, 1)));
        a.add(62, 8, build(34, "All at Once", new KeynoteReaderTest.Pb()
                .m(18, anim("In", "apple:zoom character", 1, 0)).v(20, 1)));
        a.add(70, 153, chunk(61, 0, 2, 0, 1));
        a.add(71, 153, chunk(60, 0.5, 1, 1, 1));
        a.add(72, 153, chunk(62, 0, 1, 1, 0));
        a.add(73, 153, chunk(61, 0, 2, 1, 1));
        Slide s = KeynoteReaderTest.read(KeynoteReaderTest.pack(a, false)).getSlides().get(0);
        List<Build> b = s.builds;
        assertEquals(3, b.size(), "one build per build archive, not per chunk");
        assertEquals(s.elements.get(1).id, b.get(0).elementId);
        assertEquals(Build.EXIT, b.get(0).kind);
        assertEquals(Build.WIPE, b.get(0).effect);
        assertEquals(Build.BY_WORD, b.get(0).delivery);
        assertEquals(2000, b.get(0).duration);
        assertEquals(Build.ON_CLICK, b.get(0).trigger);
        assertEquals(s.elements.get(0).id, b.get(1).elementId);
        assertEquals(Build.ENTRANCE, b.get(1).kind);
        assertEquals(Build.MOVE_IN, b.get(1).effect);
        assertEquals(Build.AFTER_PREVIOUS, b.get(1).trigger);
        assertEquals(500, b.get(1).delay);
        assertEquals(Transition.FROM_LEFT, b.get(1).direction);
        assertEquals(s.elements.get(2).id, b.get(2).elementId);
        assertEquals(Build.WITH_PREVIOUS, b.get(2).trigger);
        assertEquals(Build.ZOOM, b.get(2).effect);
        assertEquals(Build.ALL_AT_ONCE, b.get(2).delivery,
                "a character effect delivered by object is not by letter");
    }

    @Test
    void actionBuilds() throws IOException {
        KeynoteReaderTest.Archive a = shapes(new KeynoteReaderTest.Pb()
                .ref(7, 32).ref(7, 33).ref(2, 60).ref(2, 61));
        a.add(60, 8, build(32, "All at Once", new KeynoteReaderTest.Pb()
                .m(18, anim("Action", "apple:emphasis-rotation", 1, 0)).d(9, 90).v(10, 32)));
        a.add(61, 8, build(33, "All at Once", new KeynoteReaderTest.Pb()
                .m(18, anim("Action", "apple:emphasis-opacity", 1, 0)).d(12, 0.25)));
        Slide s = KeynoteReaderTest.read(KeynoteReaderTest.pack(a, false)).getSlides().get(0);
        assertEquals(2, s.builds.size());
        assertEquals(Build.EMPHASIS, s.builds.get(0).kind);
        assertEquals(Build.ROTATE, s.builds.get(0).effect);
        assertEquals(-90f, s.builds.get(0).amount, 0.001f, "counterclockwise");
        assertEquals(Build.OPACITY, s.builds.get(1).effect);
        assertEquals(0.25f, s.builds.get(1).amount, 0.001f);
    }

    @Test
    void effectNames() {
        assertEquals(Build.MOVE_IN, KeynoteReader.buildEffect("apple:move in"));
        assertEquals(Build.FLY, KeynoteReader.buildEffect("apple:fade and move character"));
        assertEquals(Build.FADE, KeynoteReader.buildEffect("com.apple.iWork.Keynote.Blur"));
        assertEquals(Build.WIPE, KeynoteReader.buildEffect("com.apple.iWork.Keynote.LineDraw"));
        assertEquals(Build.ZOOM, KeynoteReader.buildEffect("apple:bc-zoom-big character"));
        assertEquals(Build.FADE, KeynoteReader.buildEffect("apple:something-new"));
        assertEquals(Build.BY_PARAGRAPH, KeynoteReader.textDelivery("By Bullet"));
        assertTrue(Build.ALL_AT_ONCE.equals(KeynoteReader.textDelivery("By Series")));
    }
}
