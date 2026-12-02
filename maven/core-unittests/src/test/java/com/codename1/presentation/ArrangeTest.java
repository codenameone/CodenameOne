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

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Multiple selection, distributing, grouping and locking.
class ArrangeTest extends UITestBase {
    private static PresentationModel threeBoxes() {
        PresentationModel m = new PresentationModel(Decks.everything());
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(new ShapeElement("a", "rect", 0, 0, 10, 10, Fill.solid(0xff0000), null, null));
        els.add(new ShapeElement("b", "rect", 20, 50, 30, 20, Fill.solid(0x00ff00), null, null));
        els.add(new ShapeElement("c", "rect", 90, 100, 10, 10, Fill.solid(0x0000ff), null, null));
        m.setSlide(0, m.getSlide(0).withElements(els));
        m.reset(m.getPresentation());
        return m;
    }

    @FormTest
    void distributeSpacesEvenly() {
        PresentationModel m = threeBoxes();
        List<String> ids = Arrays.asList("c", "a", "b");
        assertTrue(m.distribute(0, ids, true));
        // span 0..100, sizes 50, two gaps of 25
        assertEquals(35, m.getSlide(0).find("b").x, 0.01f);
        assertEquals(50, m.getSlide(0).find("b").y, 0.01f);
        assertTrue(m.distribute(0, ids, false));
        // span 0..110, sizes 40, gaps 35
        assertEquals(45, m.getSlide(0).find("b").y, 0.01f);
        assertTrue(m.undo());
        assertTrue(m.undo());
        assertEquals(20, m.getSlide(0).find("b").x, 0.01f);
        assertFalse(m.distribute(0, Arrays.asList("a", "b"), true), "two are not distributed");
    }

    @FormTest
    void groupAndUngroupKeepPlaces() {
        PresentationModel m = threeBoxes();
        assertTrue(m.group(0, Arrays.asList("a", "b"), "g"));
        Slide s = m.getSlide(0);
        assertEquals(2, s.elements.size());
        GroupElement g = (GroupElement) s.elements.get(0);
        assertEquals(2, g.children.size());
        assertEquals(50, g.width, 0.01f);
        assertEquals(20, s.find("b").x, 0.01f);
        List<String> kids = m.ungroup(0, "g");
        assertEquals(Arrays.asList("a", "b"), kids);
        assertEquals(3, m.getSlide(0).elements.size());
        assertEquals("b", m.getSlide(0).elements.get(1).id);
        assertTrue(m.undo());
        assertTrue(m.undo());
        assertEquals(3, m.getSlide(0).elements.size());
        assertNull(m.ungroup(0, "a"), "a shape is not a group");
    }

    @FormTest
    void aLockedElementCannotBeMovedOrDeleted() {
        PresentationModel m = threeBoxes();
        assertTrue(m.setLocked(0, "a", true));
        assertFalse(m.setBounds(0, "a", 5, 5, 10, 10));
        assertFalse(m.setRotation(0, "a", 45));
        assertFalse(m.removeElement(0, "a"));
        assertFalse(m.group(0, Arrays.asList("a", "b"), "g"));
        assertFalse(m.distribute(0, Arrays.asList("a", "b", "c"), true));
        // other edits keep the lock
        SlideElement a = m.getSlide(0).find("a");
        assertTrue(m.replaceElement(0, ((ShapeElement) a).withFill(Fill.solid(0x123456))));
        assertTrue(m.getSlide(0).find("a").isLocked());
        assertTrue(m.setLocked(0, "a", false));
        assertTrue(m.setBounds(0, "a", 5, 5, 10, 10));
        assertTrue(m.undo());
        assertTrue(m.undo());
        assertTrue(m.getSlide(0).find("a").isLocked());
    }

    @FormTest
    void theLockIsSavedInEveryFormat() throws Exception {
        PresentationModel m = threeBoxes();
        m.setLocked(0, "a", true);
        m.group(0, Arrays.asList("b", "c"), "g");
        m.setLocked(0, "g", true);
        for (Presentation.Format f : new Presentation.Format[] {Presentation.Format.PPTX,
            Presentation.Format.ODP, Presentation.Format.NATIVE}) {
            Presentation back = Presentation.read(new java.io.ByteArrayInputStream(
                    m.getPresentation().toBytes(f)), f);
            Slide s = back.slides.get(0);
            int locked = 0;
            int groups = 0;
            for (SlideElement e : s.elements) {
                if (e.isLocked()) {
                    locked++;
                }
                if (e instanceof GroupElement) {
                    groups++;
                    assertFalse(((GroupElement) e).children.get(0).isLocked(), f + " child");
                }
            }
            assertEquals(2, locked, f + " locks");
            assertEquals(1, groups, f + " group");
        }
    }

    @FormTest
    void multipleSelection() {
        PresentationModel m = threeBoxes();
        SlideView v = new SlideView(m);
        Form f = new Form("Edit", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        v.selectAll();
        assertEquals(3, v.getSelectedIds().size());
        assertEquals("c", v.getSelection());
        v.setSelectedIds(Arrays.asList("b", "a"));
        assertEquals("a", v.getSelection());
        m.setLocked(0, "a", true);
        assertTrue(v.deleteSelection());
        assertNull(m.getSlide(0).find("b"));
        assertNotNull(m.getSlide(0).find("a"), "the locked one stays");
        assertEquals(Arrays.asList("a"), v.getSelectedIds());
        v.setSelection("c");
        assertEquals(Arrays.asList("c"), v.getSelectedIds());
        v.setSelection(null);
        assertTrue(v.getSelectedIds().isEmpty());
    }
}
