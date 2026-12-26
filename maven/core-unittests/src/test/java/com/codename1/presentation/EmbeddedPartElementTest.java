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
import com.codename1.ui.Component;
import com.codename1.ui.Label;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// An embedded part shows its preview everywhere and a live component from the factory.
class EmbeddedPartElementTest extends UITestBase {
    @AfterEach
    void clearFactory() {
        EmbeddedPartElement.setPartFactory(null);
    }

    private static Presentation deck(SlideElement e) {
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(e);
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s1", null, Fill.NO_FILL, els, null, Transition.DEFAULT, null,
                false));
        return new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT, slides,
                Theme.DEFAULT, "Embed", 100, null);
    }

    @Test
    void exportsThePreviewAsAPicture() throws Exception {
        EmbeddedPartElement e = new EmbeddedPartElement("e1", "sheet", "part-7",
                Decks.picture("p1"), 100, 100, 300, 200);
        for (Presentation.Format f : new Presentation.Format[] {Presentation.Format.PPTX,
            Presentation.Format.ODP}) {
            Presentation back = Presentation.read(deck(e).toBytes(f));
            SlideElement got = back.getSlides().get(0).elements.get(0);
            assertTrue(got instanceof PictureElement, f + " " + got);
            assertEquals(300, got.width, 1);
        }
    }

    @Test
    void copiesKeepThePart() {
        EmbeddedPartElement e = new EmbeddedPartElement("e1", "sheet", "part-7", null, 0, 0,
                10, 10);
        EmbeddedPartElement moved = (EmbeddedPartElement) e.withBounds(5, 5, 20, 20);
        assertEquals("part-7", moved.partId);
        assertEquals("sheet", moved.partType);
        assertNull(e.toPictureElement());
        assertEquals(e, e.withId("e1"));
        assertNotNull(e.withPreview(Decks.picture("p")).toPictureElement());
    }

    @Test
    void factoryMakesTheLiveComponent() {
        EmbeddedPartElement e = new EmbeddedPartElement("e1", "sheet", "part-7", null, 0, 0,
                10, 10);
        assertNull(e.createComponent());
        EmbeddedPartElement.setPartFactory(new EmbeddedPartElement.PartFactory() {
            @Override
            public Component createComponent(EmbeddedPartElement el) {
                return "sheet".equals(el.partType) ? new Label(el.partId) : null;
            }
        });
        Component c = e.createComponent();
        assertTrue(c instanceof Label);
        assertEquals("part-7", ((Label) c).getText());
    }
}
