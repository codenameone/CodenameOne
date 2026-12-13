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
package com.codenameone.office.edit;

import com.codename1.presentation.Fill;
import com.codename1.presentation.LineStyle;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/// The slide layout commands: a layout made from a slide is applied to another, a change to
/// it reaches every slide on it, and each step is one undo.
@CodenameOneTest
public class DeckLayoutsTest {

    @Test
    public void layoutsAreMadeAppliedFollowedAndUndone() throws Exception {
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK,
                PartKind.DECK.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, o -> { });
        CommandSet set = s.getCommands();
        PresentationModel model = ed.getModel();
        while (model.getSlideCount() < 2) {
            set.run("slide.new", null);
        }
        ed.getView().setSlideIndex(0);
        Slide first = model.getPresentation().getSlides().get(0);
        model.setSlide(0, first.insert(0, new ShapeElement("t1", "Title", "rect", 40, 30, 880, 80,
                0, false, false, Fill.NO_FILL, LineStyle.NONE, null, ShapeElement.TITLE, null)));
        first = model.getPresentation().getSlides().get(0);
        SlideElement title = null;
        for (SlideElement e : first.elements) {
            if (e instanceof ShapeElement && ShapeElement.TITLE.equals(((ShapeElement) e).placeholder)) {
                title = e;
            }
        }
        assertNotNull(title);
        assertNull(set.run("layout.newFromSlide", "Section"));
        assertEquals(1, model.getPresentation().getLayouts().size());
        assertEquals("Section", model.getPresentation().getSlides().get(0).layout);

        ed.getView().setSlideIndex(1);
        assertNull(set.run("layout.apply", "Section"));
        assertEquals("Section", model.getPresentation().getSlides().get(1).layout);

        // move the title on slide 1 and push it into the layout: slide 2 follows
        ed.getView().setSlideIndex(0);
        Slide s0 = model.getPresentation().getSlides().get(0);
        model.replaceElement(0, s0.find(title.id).withBounds(title.x, title.y + 50, title.width,
                title.height));
        assertNull(set.run("layout.updateFromSlide", null));
        Slide s1 = model.getPresentation().getSlides().get(1);
        float y = -1;
        for (SlideElement e : s1.elements) {
            if (e instanceof ShapeElement && ShapeElement.TITLE.equals(((ShapeElement) e).placeholder)) {
                y = e.y;
            }
        }
        assertEquals(title.y + 50, y, 0.01f);

        assertNull(set.run("layout.rename", "Chapter"));
        assertEquals("Chapter", model.getPresentation().getSlides().get(1).layout);
        ed.undo();
        assertEquals("Section", model.getPresentation().getSlides().get(1).layout);
        assertNull(set.run("layout.duplicate", null));
        assertEquals(2, model.getPresentation().getLayouts().size());
        assertNull(set.run("layout.delete", null));
        assertEquals(1, model.getPresentation().getLayouts().size());
        assertNull(model.getPresentation().getSlides().get(0).layout);
    }
}
