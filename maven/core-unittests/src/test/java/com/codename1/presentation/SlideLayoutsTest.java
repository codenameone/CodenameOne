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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Slide layouts (Keynote's master slides): kept by the model and the formats, and followed
/// by the slides that use them.
class SlideLayoutsTest extends UITestBase {

    private static ShapeElement ph(String id, String role, float x, float y, float w, float h) {
        return new ShapeElement(id, role, "rect", x, y, w, h, 0, false, false, Fill.NO_FILL,
                LineStyle.NONE, null, role, null);
    }

    private static Slide layout(String id, String name, int bg, float titleY) {
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(new ShapeElement("a" + id, "Bar", "rect", 0, 0, 960, 20, 0, false, false,
                Fill.solid(0xff3366cc), LineStyle.NONE, null, null, null));
        els.add(ph("t" + id, ShapeElement.TITLE, 40, titleY, 880, 80));
        els.add(ph("b" + id, ShapeElement.BODY, 40, 160, 880, 300));
        return new Slide(id, name, Fill.solid(bg), els, null, null, null, false);
    }

    private static Presentation deck() {
        Presentation p = new Presentation().withSlides(Arrays.asList(
                new Slide("s1").withElements(Arrays.<SlideElement>asList(
                        ph("e1", ShapeElement.TITLE, 0, 0, 10, 10),
                        ph("e2", ShapeElement.BODY, 500, 500, 10, 10))),
                new Slide("s2"))).withNextId(100);
        p = p.withLayouts(Arrays.asList(layout("l1", "Title and Body", 0xffffffff, 40),
                layout("l2", "Title Only", 0xff000000, 200)));
        return p.withLayoutApplied(0, "Title and Body");
    }

    @Test
    void applyingALayoutPlacesTheSlide() {
        Presentation p = deck();
        Slide s = p.slides.get(0);
        assertEquals("Title and Body", s.layout);
        assertEquals(Fill.solid(0xffffffff), s.background);
        SlideElement t = s.find("e1");
        assertEquals(40f, t.x);
        assertEquals(40f, t.y);
        assertEquals(880f, t.width);
        int art = 0;
        for (SlideElement e : s.elements) {
            art += e.id.startsWith(SlideLayouts.ART) ? 1 : 0;
        }
        assertEquals(1, art);
    }

    @Test
    void slidesFollowALayoutChangeButKeepWhatTheyMoved() {
        Presentation p = deck();
        Slide s = p.slides.get(0);
        // the user moves the body on the slide; the title stays where the layout put it
        List<SlideElement> els = new ArrayList<SlideElement>(s.elements);
        els.set(s.indexOf("e2"), s.find("e2").withBounds(5, 5, 100, 100));
        p = p.withSlide(0, s.withElements(els));
        Slide l = p.getLayouts().get(0);
        List<SlideElement> lels = new ArrayList<SlideElement>();
        for (SlideElement e : l.elements) {
            lels.add(e instanceof ShapeElement && ((ShapeElement) e).placeholder != null
                    ? e.withBounds(e.x, e.y + 30, e.width, e.height) : e);
        }
        Slide changed = l.withElements(lels).withBackground(Fill.solid(0xff00ff00))
                .withLayout("Renamed");
        Presentation q = p.withLayoutChanged(0, changed);
        Slide t = q.slides.get(0);
        assertEquals("Renamed", t.layout);
        assertEquals(70f, t.find("e1").y);
        assertEquals(5f, t.find("e2").y);
        assertEquals(Fill.solid(0xff00ff00), t.background);
        assertFalse(p.equals(q));
        assertNull(q.slides.get(1).layout);
        // removing the layout leaves the slide as it is, naming none
        Presentation r = q.withLayoutChanged(0, null);
        assertEquals(1, r.getLayouts().size());
        assertNull(r.slides.get(0).layout);
        assertEquals(70f, r.slides.get(0).find("e1").y);
    }

    @Test
    void layoutsSurviveTheNativeFormat() throws IOException {
        Presentation p = deck();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.write(out, Presentation.Format.NATIVE);
        Presentation back = Presentation.read(new ByteArrayInputStream(out.toByteArray()),
                Presentation.Format.NATIVE);
        assertEquals(2, back.getLayouts().size());
        Slide l = back.getLayout("Title Only");
        assertNotNull(l);
        assertEquals(200f, l.elements.get(1).y);
        assertEquals(ShapeElement.TITLE, ((ShapeElement) l.elements.get(1)).placeholder);
        assertEquals("Title and Body", back.slides.get(0).layout);
        assertTrue(back.getLayouts().equals(p.getLayouts()));
        // carried by every other edit
        assertEquals(2, back.withTitle("x").withSlides(back.slides).getLayouts().size());
    }

    @Test
    void layoutsSurvivePptx() throws IOException {
        Presentation p = deck();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.write(out, Presentation.Format.PPTX);
        Presentation back = Presentation.read(new ByteArrayInputStream(out.toByteArray()),
                Presentation.Format.PPTX);
        Slide l = back.getLayout("Title and Body");
        assertNotNull(l);
        assertEquals(Fill.solid(0xffffffff).color, l.background.color);
        boolean title = false;
        for (SlideElement e : l.elements) {
            if (e instanceof ShapeElement && ShapeElement.TITLE.equals(((ShapeElement) e).placeholder)) {
                title = true;
                assertEquals(40f, e.y, 0.01f);
            }
        }
        assertTrue(title);
        Slide s = back.slides.get(0);
        assertEquals("Title and Body", s.layout);
        // the layout's artwork comes back once, as the layout's, not doubled on the slide
        int art = 0;
        for (SlideElement e : s.elements) {
            art += e.id.startsWith(SlideLayouts.ART) ? 1 : 0;
        }
        assertEquals(1, art);
        // a layout change still reaches the read slide
        Slide moved = l.withBackground(Fill.solid(0xff112233));
        Presentation q = back.withLayoutChanged(back.getLayouts().indexOf(l), moved);
        assertEquals(Fill.solid(0xff112233).color, q.slides.get(0).background.color);
    }
}
