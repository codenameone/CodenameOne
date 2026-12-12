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
import com.codename1.wordprocessing.TextStyle;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Keynote's transitions read where the model keeps them, Magic Move's in-between frames,
/// and Magic Move through PowerPoint's Morph.
class MagicMoveTest extends UITestBase {

    private static Pb transition(String effect, double seconds, long direction, boolean auto,
            double delay) {
        Pb anim = new Pb().s(1, "Transition").s(2, effect).d(3, seconds).d(5, delay)
                .v(6, auto ? 1 : 0);
        if (direction != 0) {
            anim.v(4, direction);
        }
        return new Pb().m(2, new Pb().m(8, anim));
    }

    @Test
    void keynoteTransitionsMoveToTheSlideTheyLeadTo() throws IOException {
        Archive a = new Archive();
        a.add(1, 1, new Pb().ref(2, 2));
        a.add(2, 2, new Pb().m(3, new Pb().ref(2, 11).ref(2, 12).ref(2, 13).ref(2, 14))
                .m(4, KeynoteReaderTest.pair(1920, 1080)));
        long[] slides = {21, 22, 23, 24};
        Pb[] leaving = {transition("apple:dissolve", 0.8, 0, false, 0.5),
            transition("apple:wipe", 1.5, 14, false, 88.81),
            transition("apple:magic-move-implied-motion-path", 2, 0, true, 3),
            transition("none", 1, 0, false, 0)};
        for (int i = 0; i < 4; i++) {
            a.add(11 + i, 4, new Pb().ref(2, slides[i]));
            a.add(slides[i], 5, new Pb().m(4, leaving[i]).ref(7, 30 + i));
            a.add(30 + i, 2011, new Pb().m(1, new Pb().m(1, KeynoteReaderTest.drawable(
                    10 * i, 10, 100, 100))).ref(2, 50 + i));
            a.add(50 + i, 2001, new Pb().s(3, "Slide " + i));
        }
        List<Slide> s = KeynoteReaderTest.read(KeynoteReaderTest.pack(a, false)).getSlides();
        assertEquals(Transition.NONE, s.get(0).transition.type);
        assertEquals(Transition.FADE, s.get(1).transition.type);
        assertEquals(800, s.get(1).transition.duration);
        assertTrue(s.get(1).transition.advanceOnClick);
        assertEquals(-1, s.get(1).transition.advanceAfter);
        assertEquals(Transition.WIPE, s.get(2).transition.type);
        assertEquals(1500, s.get(2).transition.duration);
        assertEquals(Transition.FROM_BOTTOM, s.get(2).transition.direction);
        // slide 3 moves on by itself three seconds in, by the Magic Move slide 4 arrives with
        assertEquals(3000, s.get(2).transition.advanceAfter);
        assertTrue(!s.get(2).transition.advanceOnClick);
        assertEquals(Transition.MAGIC_MOVE, s.get(3).transition.type);
        assertEquals(2000, s.get(3).transition.duration);
    }

    @Test
    void aSkippedSlideIsPassedOverAndItsOwnTransitionNeverPlays() {
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("a"));
        slides.add(new Slide("b").withHidden(true));
        slides.add(new Slide("c"));
        List<Transition> leaving = new ArrayList<Transition>();
        leaving.add(Transition.of(Transition.MAGIC_MOVE, 1000));
        leaving.add(Transition.of(Transition.WIPE, 500));
        leaving.add(null);
        KeynoteReader.applyTransitions(slides, leaving);
        assertEquals(Transition.NONE, slides.get(1).transition.type);
        assertEquals(Transition.MAGIC_MOVE, slides.get(2).transition.type);
    }

    private static ShapeElement box(String id, float x, float y, String text) {
        return ShapeElement.textBox(id, x, y, 200, 100,
                TextFrame.of(id, text, TextStyle.DEFAULT, null));
    }

    private static Slide slide(String id, SlideElement... e) {
        return new Slide(id, null, Fill.solid(0xffffff), Arrays.asList(e), null, null, null,
                false);
    }

    private static SlideElement named(Slide s, String id) {
        for (SlideElement e : s.elements) {
            if (e.id.equals(id)) {
                return e;
            }
        }
        return null;
    }

    @Test
    void aSharedBoxIsHalfwayAtTheMiddleAndFullyShown() {
        Slide from = slide("a", box("x", 0, 0, "Moves"));
        Slide to = slide("b", box("y", 400, 200, "Moves").withRotation(90));
        Slide mid = MagicMove.plan(from, to).frame(0.5f);
        assertEquals(1, mid.elements.size());
        SlideElement e = mid.elements.get(0);
        assertEquals(200, e.x, 0.01f);
        assertEquals(100, e.y, 0.01f);
        assertEquals(45, e.rotation, 0.01f);
        assertEquals(1, e.getOpacity(), 0.001f);
        // eased: a quarter of the way in, less than a quarter of the way there
        assertTrue(MagicMove.plan(from, to).frame(0.25f).elements.get(0).x < 100);
        assertEquals(400, MagicMove.plan(from, to).frame(1).elements.get(0).x, 0.01f);
    }

    @Test
    void unmatchedElementsFadeOutAndIn() {
        Slide from = slide("a", box("old", 0, 0, "Only here"));
        Slide to = slide("b", box("new", 500, 300, "Only there"));
        Slide mid = MagicMove.plan(from, to).frame(0.5f);
        assertEquals(2, mid.elements.size());
        SlideElement out = named(mid, "0:old");
        SlideElement in = named(mid, "1:new");
        // neither moves; one fades out as the other fades in
        assertEquals(0, out.x, 0.01f);
        assertEquals(500, in.x, 0.01f);
        assertEquals(0.5f, out.getOpacity(), 0.001f);
        assertEquals(0.5f, in.getOpacity(), 0.001f);
        assertEquals(0, named(MagicMove.plan(from, to).frame(1), "0:old").getOpacity(), 0.001f);
        assertEquals(0, named(MagicMove.plan(from, to).frame(0), "1:new").getOpacity(), 0.001f);
    }

    @Test
    void aTitleWhoseWordsChangeCrossfadesInsideTheMovingBox() {
        ShapeElement t1 = new ShapeElement("t1", null, "rect", 0, 0, 200, 100, 0, false, false,
                null, null, TextFrame.of("t1", "Before", TextStyle.DEFAULT, null),
                ShapeElement.TITLE, null);
        ShapeElement t2 = new ShapeElement("t2", null, "rect", 100, 0, 200, 100, 0, false,
                false, null, null, TextFrame.of("t2", "After", TextStyle.DEFAULT, null),
                ShapeElement.TITLE, null);
        Slide mid = MagicMove.plan(slide("a", t1), slide("b", t2)).frame(0.5f);
        assertEquals(2, mid.elements.size());
        assertEquals(50, named(mid, "0:t1").x, 0.01f);
        assertEquals(50, named(mid, "1:t2").x, 0.01f);
        assertEquals(0.5f, named(mid, "1:t2").getOpacity(), 0.001f);
    }

    @Test
    void magicMoveIsWrittenAsMorphAndReadBack() throws IOException {
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(slide("a", box("x", 0, 0, "Moves")));
        slides.add(slide("b", box("y", 400, 200, "Moves"))
                .withTransition(Transition.of(Transition.MAGIC_MOVE, 1500)));
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        byte[] bytes = p.toBytes(Presentation.Format.PPTX);
        String xml = part(bytes, "ppt/slides/slide2.xml");
        assertTrue(xml.contains("<p159:morph"), xml);
        assertTrue(xml.contains("<mc:Fallback><p:transition spd=\"slow\"><p:fade/>"), xml);
        Presentation back = Presentation.read(bytes);
        Transition t = back.slides.get(1).transition;
        assertEquals(Transition.MAGIC_MOVE, t.type);
        assertEquals(1500, t.duration);
        assertEquals(Transition.NONE, back.slides.get(0).transition.type);
        // an edit that drops the markup as read writes it again from the model
        Presentation edited = back.withSlide(1, back.slides.get(1)
                .withTransition(t.withAdvanceAfter(2000)));
        Transition again = Presentation.read(edited.toBytes(Presentation.Format.PPTX))
                .slides.get(1).transition;
        assertEquals(Transition.MAGIC_MOVE, again.type);
        assertEquals(2000, again.advanceAfter);
    }

    private static String part(byte[] zip, String name) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip));
        ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            if (name.equals(e.getName())) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = z.read(buf)) > 0) {
                    o.write(buf, 0, n);
                }
                return new String(o.toByteArray(), StandardCharsets.UTF_8);
            }
        }
        assertNull(name);
        return null;
    }
}
