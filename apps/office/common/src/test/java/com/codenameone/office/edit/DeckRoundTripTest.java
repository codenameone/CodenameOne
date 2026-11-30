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
    public void slideImagesExportAsAZipOfPngs() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
            byte[] zip = Imports.export(ed, "images");
            java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip));
            java.util.zip.ZipEntry e = in.getNextEntry();
            org.junit.jupiter.api.Assertions.assertNotNull(e);
            org.junit.jupiter.api.Assertions.assertEquals("Slide1.png", e.getName());
            byte[] head = new byte[4];
            org.junit.jupiter.api.Assertions.assertEquals(4, in.read(head));
            org.junit.jupiter.api.Assertions.assertEquals((byte) 0x89, head[0]);
            org.junit.jupiter.api.Assertions.assertEquals((byte) 'P', head[1]);
        });
    }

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

    @Test
    public void deckInsertsSurviveEveryFormat() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
            ToolStrips s = new ToolStrips(ed);
            s.build(ed::undo, ed::redo, k -> { });
            CommandSet set = s.getCommands();
            set.run("slide.new", null);
            int at = ed.getView().getSlideIndex();
            set.run("insert.rect", null);
            String rect = ed.getView().getSelection();
            assertEquals(null, set.run("insert.link", "https://www.example.com/"));
            assertEquals(null, set.run("insert.table", "2x3"));
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(8, 6, 0xff2f6bff);
            java.io.OutputStream o = com.codename1.io.Storage.getInstance().createOutputStream("deck-insert.png");
            com.codename1.ui.util.ImageIO.getImageIO().save(img, o, com.codename1.ui.util.ImageIO.FORMAT_PNG, 1);
            o.close();
            assertEquals(null, set.run("insert.image", "deck-insert.png"));
            assertEquals("Not found: nowhere", set.run("edit.find", "nowhere"));
            ed.getView().setSlideIndex(0);
            assertEquals(null, set.run("edit.find", "EXAMPLE"));
            assertEquals(at, ed.getView().getSlideIndex(), "find moves to the hit's slide");
            assertEquals(rect, ed.getView().getSelection(), "find selects the hit");
            assertEquals(null, set.run("edit.replace", "example=>sample"));
            assertEquals("https://www.sample.com/", ed.getModel().getSlide(at).find(rect).plainText().trim());
            ed.undo();
            assertEquals("https://www.example.com/", ed.getModel().getSlide(at).find(rect).plainText().trim(),
                    "replace is one undo step");
            set.run("edit.replace", "example=>sample");
            Slide want = ed.getModel().getSlide(at);
            for (Presentation.Format f : new Presentation.Format[] {Presentation.Format.PPTX, Presentation.Format.ODP,
                Presentation.Format.NATIVE}) {
                Presentation back = Presentation.read(new java.io.ByteArrayInputStream(
                        ed.getModel().getPresentation().toBytes(f)), f);
                Slide got = back.slides.get(at);
                String n = f + ": ";
                assertEquals(want.elements.size(), got.elements.size(), n + "elements");
                String link = null;
                boolean table = false;
                boolean picture = false;
                for (SlideElement e : got.elements) {
                    if (e instanceof ShapeElement && link == null) {
                        link = linkOf((ShapeElement) e);
                    }
                    if (e instanceof com.codename1.presentation.TableElement) {
                        com.codename1.wordprocessing.Table t = ((com.codename1.presentation.TableElement) e).table;
                        table = t.rows() == 2 && t.columns() == 3;
                    }
                    picture |= e instanceof com.codename1.presentation.PictureElement;
                }
                assertEquals("https://www.example.com/", link, n + "link");
                assertTrue(table, n + "table");
                assertTrue(picture, n + "picture");
            }
        });
    }

    // the first link in a shape's text, as a tap in a show finds it on a slide of its own
    private static String linkOf(ShapeElement e) {
        List<SlideElement> one = new ArrayList<SlideElement>();
        one.add(e);
        Slide alone = new Slide("x", null, null, one, null, null, null, false);
        return com.codename1.presentation.SlideShow.linkAt(alone, e.x + 1, e.y + 1);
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
