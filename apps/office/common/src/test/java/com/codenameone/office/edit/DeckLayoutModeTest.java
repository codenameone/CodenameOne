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
import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// View > Edit Slide Layouts: edits stay in a staging copy the deck never holds, Done applies
/// them all as one undo step with the slides following, and Cancel changes nothing.
@CodenameOneTest
public class DeckLayoutModeTest {

    private static float titleY(Slide s) {
        for (SlideElement e : s.elements) {
            if (e instanceof ShapeElement && ShapeElement.TITLE.equals(((ShapeElement) e).placeholder)) {
                return e.y;
            }
        }
        return -1;
    }

    @Test
    public void layoutsAreEditedInStagingAndCommittedAsOneUndo() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK,
                    PartKind.DECK.empty());
            ToolStrips strips = new ToolStrips(ed);
            strips.build(ed::undo, ed::redo, o -> { });
            CommandSet set = strips.getCommands();
            PresentationModel model = ed.getModel();
            Form f = new Form("deck", new BorderLayout());
            f.add(BorderLayout.CENTER, ed.getComponent());
            f.show();
            while (model.getSlideCount() < 2) {
                set.run("slide.new", null);
            }
            ed.getView().setSlideIndex(0);
            Slide first = model.getPresentation().getSlides().get(0);
            model.setSlide(0, first.insert(0, new ShapeElement("t1", "Title", "rect", 40, 30, 880, 80,
                    0, false, false, Fill.NO_FILL, LineStyle.NONE, null, ShapeElement.TITLE, null)));
            assertNull(set.run("layout.newFromSlide", "Section"));
            ed.getView().setSlideIndex(1);
            assertNull(set.run("layout.apply", "Section"));
            Presentation before = model.getPresentation();
            final int[] edits = {0};
            model.addPresentationListener((m, a, b) -> edits[0]++);

            assertNull(set.run("view.editLayouts", null));
            DeckLayoutMode mode = DeckLayoutMode.current(ed.getView());
            assertNotNull(mode);
            assertTrue(set.get("view.editLayouts").isOn());
            // the mode took the view's place in the form
            assertSame(mode, f.getContentPane().getComponentAt(0));
            assertEquals("Section", mode.selected().layout);

            // move the title placeholder, rename, duplicate, add and delete -- all in staging
            PresentationModel st = mode.getStaging();
            Slide l = st.getPresentation().getSlides().get(0);
            for (SlideElement e : l.elements) {
                if (e instanceof ShapeElement && ShapeElement.TITLE.equals(((ShapeElement) e).placeholder)) {
                    st.replaceElement(0, e.withBounds(e.x, e.y + 100, e.width, e.height));
                }
            }
            assertNull(mode.rename("Chapter"));
            mode.duplicate();
            assertEquals("Chapter copy", mode.selected().layout);
            mode.add();
            assertEquals(3, st.getPresentation().getSlides().size());
            mode.delete();
            assertEquals(2, st.getPresentation().getSlides().size());
            assertSame(before, model.getPresentation());
            assertEquals(0, edits[0]);

            mode.done();
            assertNull(DeckLayoutMode.current(ed.getView()));
            assertSame(ed.getView(), f.getContentPane().getComponentAt(0));
            assertEquals(1, edits[0]);
            Presentation after = model.getPresentation();
            assertEquals(2, after.getLayouts().size());
            assertEquals("Chapter", after.getLayouts().get(0).layout);
            assertEquals("Chapter copy", after.getLayouts().get(1).layout);
            // both slides on the layout followed the rename and the moved title
            assertEquals("Chapter", after.getSlides().get(1).layout);
            assertEquals(titleY(before.getSlides().get(1)) + 100, titleY(after.getSlides().get(1)), 0.01f);

            ed.undo();
            assertEquals(before.getLayouts(), model.getPresentation().getLayouts());
            assertEquals(before.getSlides(), model.getPresentation().getSlides());

            // cancel leaves the deck alone
            mode = DeckLayoutMode.open(ed.getView(), model, null);
            mode.delete();
            Presentation now = model.getPresentation();
            mode.cancel();
            assertSame(now, model.getPresentation());
            assertNull(DeckLayoutMode.current(ed.getView()));
        });
    }
}
