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

import com.codename1.presentation.Build;
import com.codename1.presentation.LineStyle;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What the deck commands change is saved: each is applied, the deck is written as PPTX, as ODP
/// and in the native format collaboration shares, read back, and the slide must still say so.
@CodenameOneTest
public class DeckRoundTripTest {
    @Test
    public void deckCommandsSurviveBothFormats() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
            ToolStrips s = new ToolStrips(ed);
            s.build(ed::undo, ed::redo, k -> { });
            CommandSet set = s.getCommands();
            set.run("slide.new", null);
            int at = ed.getView().getSlideIndex();
            set.run("slide.hide", null);
            set.run("slide.transition", "fade");
            set.run("slide.notes", "Say hello");
            set.run("slide.background", "#2f6bff");
            set.run("insert.rect", null);
            set.run("shape.fill", "#d92d20");
            set.run("shape.opacity", "50");
            set.run("shape.rotate", null);
            set.run("shape.flip", null);
            set.run("animate.add", "fade");
            set.run("insert.arrow", null);
            // two more shapes, grouped and locked, and the arrow locked on its own
            set.run("arrange.lock", null);
            String arrowId = ed.getView().getSelection();
            set.run("insert.ellipse", null);
            String one = ed.getView().getSelection();
            set.run("insert.ellipse", null);
            String two = ed.getView().getSelection();
            ed.getView().setSelectedIds(java.util.Arrays.asList(one, two));
            set.run("arrange.group", null);
            String groupId = ed.getView().getSelection();
            set.run("arrange.lock", null);
            Slide want = ed.getModel().getSlide(at);
            for (Presentation.Format f : new Presentation.Format[] {Presentation.Format.PPTX, Presentation.Format.ODP,
                Presentation.Format.NATIVE}) {
                Presentation back = Presentation.read(new java.io.ByteArrayInputStream(ed.getModel().getPresentation().toBytes(f)), f);
                Slide got = back.slides.get(at);
                String n = f + ": ";
                assertTrue(got.hidden, n + "hidden");
                assertEquals(want.transition.type, got.transition.type, n + "transition");
                assertEquals("Say hello", plain(got.notes), n + "notes");
                assertEquals(want.background, got.background, n + "background");
                List<ShapeElement> shapes = shapes(got);
                List<ShapeElement> wantShapes = shapes(want);
                assertEquals(wantShapes.size(), shapes.size(), n + "shapes");
                ShapeElement rect = shapes.get(shapes.size() - 2);
                ShapeElement wantRect = wantShapes.get(wantShapes.size() - 2);
                assertEquals(wantRect.fill.color, rect.fill.color, n + "fill");
                // a format keeps opacity to 1/255
                assertEquals(0.5f, rect.fill.alpha, 0.01f, n + "fill opacity");
                assertEquals(90f, rect.rotation, 0.5f, n + "rotation");
                assertTrue(rect.flipH, n + "flip");
                ShapeElement arrow = shapes.get(shapes.size() - 1);
                assertTrue(arrow.isLocked(), n + "the arrow's lock");
                assertEquals(arrowId == null, false, n + "arrow id");
                SlideElement g = got.elements.get(got.elements.size() - 1);
                assertTrue(g instanceof com.codename1.presentation.GroupElement, n + "group");
                assertTrue(g.isLocked(), n + "the group's lock");
                assertEquals(2, ((com.codename1.presentation.GroupElement) g).children.size(), n + "grouped");
                assertEquals(groupId == null, false, n + "group id");
                assertEquals(LineStyle.ARROW_TRIANGLE, arrow.line.tail, n + "arrow head");
                assertEquals(1, got.builds.size(), n + "animation");
                assertEquals(Build.FADE, got.builds.get(0).effect, n + "animation effect");
                assertEquals(rect.id, got.builds.get(0).elementId, n + "the animation names the shape");
            }
        });
    }

    private static List<ShapeElement> shapes(Slide s) {
        List<ShapeElement> l = new ArrayList<ShapeElement>();
        for (SlideElement e : s.elements) {
            if (e instanceof ShapeElement && ((ShapeElement) e).placeholder == null) {
                l.add((ShapeElement) e);
            }
        }
        return l;
    }

    private static String plain(List<com.codename1.wordprocessing.Block> blocks) {
        StringBuilder b = new StringBuilder();
        for (com.codename1.wordprocessing.Block x : blocks) {
            if (x instanceof com.codename1.wordprocessing.Paragraph) {
                b.append(((com.codename1.wordprocessing.Paragraph) x).plainText());
            }
        }
        return b.toString().trim();
    }
}
