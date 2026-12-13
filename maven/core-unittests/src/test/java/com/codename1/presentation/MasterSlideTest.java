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
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/// The slide master: kept by the model and the formats, and followed by the layouts, which the
/// slides follow in turn (slide, then layout, then master).
class MasterSlideTest extends UITestBase {

    private static ShapeElement ph(String id, String role, float x, float y, float w, float h) {
        return new ShapeElement(id, role, "rect", x, y, w, h, 0, false, false, Fill.NO_FILL,
                LineStyle.NONE, null, role, null);
    }

    private static Slide layout(String id, String name, int bg, float titleY) {
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(ph("t" + id, ShapeElement.TITLE, 40, titleY, 880, 80));
        return new Slide(id, name, Fill.solid(bg), els, null, null, null, false);
    }

    private static Slide master(int bg, float titleY) {
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(new ShapeElement("logo", "Logo", "rect", 900, 500, 40, 20, 0, false, false,
                Fill.solid(0xffcc3333), LineStyle.NONE, null, null, null));
        els.add(ph("mt", ShapeElement.TITLE, 40, titleY, 880, 80));
        return new Slide("m", "Office Theme", Fill.solid(bg), els, null, null, null, false);
    }

    private static int art(Slide s) {
        int n = 0;
        for (SlideElement e : s.elements) {
            n += e.id.startsWith(SlideLayouts.ART) ? 1 : 0;
        }
        return n;
    }

    private static Presentation deck() {
        Presentation p = new Presentation().withSlides(Arrays.asList(
                new Slide("s1").withElements(Arrays.<SlideElement>asList(
                        ph("e1", ShapeElement.TITLE, 0, 0, 10, 10))),
                new Slide("s2"))).withNextId(100);
        p = p.withLayouts(Arrays.asList(layout("l1", "Title", 0xffffffff, 40),
                layout("l2", "Dark", 0xff000000, 200)));
        p = p.withLayoutApplied(0, "Title");
        return p.withMasterChanged(master(0xffffffff, 40));
    }

    @Test
    void layoutsAndSlidesTakeTheMastersArtwork() {
        Presentation p = deck();
        assertEquals("Office Theme", p.getMaster().layout);
        assertEquals(1, art(p.getLayout("Title")));
        assertEquals(1, art(p.getLayout("Dark")));
        // the slide sees the master's artwork through its layout
        assertEquals(1, art(p.slides.get(0)));
        assertNull(p.slides.get(1).layout);
        assertEquals(0, art(p.slides.get(1)));
        // attaching the master moved nothing
        assertEquals(200f, p.getLayout("Dark").find("tl2").y);
    }

    @Test
    void aMasterChangeReachesLayoutsAndThroughThemTheSlides() {
        Presentation p = deck();
        Presentation q = p.withMasterChanged(master(0xff0000ff, 60));
        // the layout that kept the master's frame and background follows it
        assertEquals(60f, q.getLayout("Title").find("tl1").y);
        assertEquals(Fill.solid(0xff0000ff), q.getLayout("Title").background);
        // the one that set its own keeps them
        assertEquals(200f, q.getLayout("Dark").find("tl2").y);
        assertEquals(Fill.solid(0xff000000), q.getLayout("Dark").background);
        // the slide on the changed layout follows it
        assertEquals(60f, q.slides.get(0).find("e1").y);
        assertEquals(Fill.solid(0xff0000ff), q.slides.get(0).background);
        assertEquals(1, art(q.slides.get(0)));
        assertEquals(1, art(q.getLayout("Title")));
    }

    @Test
    void theMasterSurvivesTheNativeFormat() throws IOException {
        Presentation p = deck();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.write(out, Presentation.Format.NATIVE);
        Presentation back = Presentation.read(new ByteArrayInputStream(out.toByteArray()),
                Presentation.Format.NATIVE);
        assertEquals(p.getMaster(), back.getMaster());
        assertEquals(p, back);
        assertNotNull(back.withTitle("x").getMaster());
    }

    @Test
    void theMasterSurvivesPptx() throws IOException {
        Presentation p = deck();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.write(out, Presentation.Format.PPTX);
        Presentation back = Presentation.read(new ByteArrayInputStream(out.toByteArray()),
                Presentation.Format.PPTX);
        Slide m = back.getMaster();
        assertNotNull(m);
        assertEquals("Office Theme", m.layout);
        assertEquals(0xffffff, m.background.color & 0xffffff);
        int logos = 0;
        float titleY = -1;
        for (SlideElement e : m.elements) {
            String role = SlideLayouts.roleOf(e);
            if (role == null) {
                logos++;
            } else if (ShapeElement.TITLE.equals(role)) {
                titleY = e.y;
            }
        }
        assertEquals(1, logos);
        assertEquals(40f, titleY, 0.01f);
        // the master's artwork is written once, on the master, and comes back once per layout
        // and per slide
        Slide l = back.getLayout("Dark");
        assertNotNull(l);
        assertEquals(1, art(l));
        assertEquals("Title", back.slides.get(0).layout);
        assertEquals(1, art(back.slides.get(0)));
        // and a master change still reaches the read deck's slides
        Presentation q = back.withMasterChanged(m.withBackground(Fill.solid(0xff112233)));
        assertEquals(0x112233, q.getLayout("Title").background.color & 0xffffff);
        assertEquals(0x112233, q.slides.get(0).background.color & 0xffffff);
    }

    @Test
    void reSavingAReadDeckKeepsEachSlidesLayoutAndTheMaster() throws IOException {
        Presentation p = deck();
        Presentation back = p;
        for (int round = 0; round < 2; round++) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            back.write(out, Presentation.Format.PPTX);
            back = Presentation.read(new ByteArrayInputStream(out.toByteArray()),
                    Presentation.Format.PPTX);
        }
        assertEquals("Title", back.slides.get(0).layout);
        assertEquals(1, art(back.slides.get(0)));
        StringBuilder names = new StringBuilder();
        for (Slide l : back.getLayouts()) {
            names.append(l.layout).append(':').append(l.elements.size()).append(' ');
        }
        assertEquals(2, back.getLayouts().size(), names.toString());
        assertNotNull(back.getMaster());
        assertEquals(1, art(back.getLayout("Title")));
        assertEquals(200f, back.getLayout("Dark").find(titleId(back.getLayout("Dark"))).y, 0.01f);
    }

    private static String titleId(Slide l) {
        for (SlideElement e : l.elements) {
            if (ShapeElement.TITLE.equals(SlideLayouts.roleOf(e))) {
                return e.id;
            }
        }
        return null;
    }
}
