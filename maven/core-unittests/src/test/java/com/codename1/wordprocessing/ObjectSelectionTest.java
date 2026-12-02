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
package com.codename1.wordprocessing;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Floating drawings are selected as a set, deleted, moved, grouped and ungrouped together.
///
/// Every test is a `@FormTest`, so it runs on the EDT like the view's real callers. On the
/// test thread the EDT painted the shown form while a group was being made, cached a layout
/// of the half-edited document (one member gone, the group not yet in), and ungrouping then
/// found no laid out group and answered 0 -- about one run in twenty.
class ObjectSelectionTest extends UITestBase {
    private DocumentView view(Picture... pics) {
        DocumentView view = new DocumentView();
        Form form = new Form("doc", new BorderLayout());
        form.add(BorderLayout.CENTER, view);
        form.show();
        flushSerialCalls();
        Paragraph first = (Paragraph) view.getModel().getBlock(0);
        RichText t = RichText.of("text", TextStyle.DEFAULT);
        for (Picture p : pics) {
            t = t.insert(t.length(), RichText.of(p, TextStyle.DEFAULT));
        }
        view.getModel().replaceParagraph(first.withText(t));
        flushSerialCalls();
        return view;
    }

    private static Picture box(String id, String geometry, float offsetY) {
        return Picture.shape(id, DrawingShape.of(geometry).withText(id), 72, 48)
                .withWrap(Picture.IN_FRONT, Picture.LEFT, offsetY, 9);
    }

    private static List<Picture> pictures(DocumentView v) {
        List<Picture> out = new ArrayList<Picture>();
        RichText t = ((Paragraph) v.getModel().getBlock(0)).text;
        for (int i = 0; i < t.length(); i++) {
            if (t.objectAt(i) instanceof Picture) {
                out.add((Picture) t.objectAt(i));
            }
        }
        return out;
    }

    @FormTest
    void selectsMovesAndDeletesTheSet() {
        DocumentView v = view(box("a", "rect", 0), box("b", "ellipse", 100), box("c", "rect", 200));
        assertEquals(3, v.selectObjects());
        assertEquals(3, v.moveSelectedObjects(10));
        List<Picture> moved = pictures(v);
        assertEquals(10, moved.get(0).offsetY, 0.01f);
        assertEquals(210, moved.get(2).offsetY, 0.01f);
        v.clearObjectSelection();
        assertEquals(0, v.getSelectedObjects().size());
        assertEquals(3, v.selectObjects());
        assertEquals(3, v.deleteSelectedObjects());
        assertEquals(0, pictures(v).size());
        assertEquals("text", ((Paragraph) v.getModel().getBlock(0)).text.plainText());
    }

    @FormTest
    void groupsAndUngroups() throws IOException {
        DocumentView v = view(box("a", "rect", 0), box("b", "ellipse", 100));
        assertEquals(2, v.selectObjects());
        String id = v.groupSelectedObjects();
        assertNotNull(id);
        List<Picture> one = pictures(v);
        assertEquals(1, one.size());
        Picture g = one.get(0);
        assertTrue(g.shape.graphic.isGroup());
        assertEquals(2, g.shape.graphic.members().size());
        float[] boxes = g.shape.graphic.memberBoxes();
        assertEquals(100, boxes[5] - boxes[1], 0.5f);
        assertEquals(148, g.height, 0.5f);
        assertTrue(g.shape.graphic.marks(g.width, g.height, 1).size() >= 4, "both members paint");
        assertEquals("a\nb", g.shape.graphic.plainText());

        Document.Format[] formats = {Document.Format.NATIVE, Document.Format.DOCX, Document.Format.ODT};
        for (Document.Format f : formats) {
            assertEquals(g.shape, back(g, f).shape, f + " keeps the group");
        }
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(doc(g), pdf);
        assertTrue(pdf.size() > 0);

        assertEquals(1, v.ungroupSelectedObjects());
        List<Picture> two = pictures(v);
        assertEquals(2, two.size());
        assertEquals("a", two.get(0).shape.text);
        assertEquals(100, two.get(1).offsetY - two.get(0).offsetY, 0.5f);
        assertEquals(2, v.getSelectedObjects().size());
    }

    @FormTest
    void groupsAndUngroupsOnPagesOfAnySize() {
        float[] zooms = {0.25f, 1, 4, 12};
        for (float z : zooms) {
            DocumentView v = view(box("a", "rect", 0), box("b", "ellipse", 100));
            v.setZoom(z);
            assertEquals(2, v.selectObjects(), "zoom " + z);
            assertNotNull(v.groupSelectedObjects(), "zoom " + z);
            v.setZoom(z * 2);
            assertEquals(1, v.ungroupSelectedObjects(), "zoom " + z);
            assertEquals(2, pictures(v).size(), "zoom " + z);
        }
    }

    private static Document doc(Picture p) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", RichText.of(p, TextStyle.DEFAULT)));
        return new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
    }

    private static Picture back(Picture p, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(p).write(out, f);
        Document d = Document.read(new ByteArrayInputStream(out.toByteArray()), f);
        for (int i = 0; i < d.size(); i++) {
            if (d.get(i) instanceof Picture) {
                return (Picture) d.get(i);
            }
            if (d.get(i) instanceof Paragraph) {
                RichText t = ((Paragraph) d.get(i)).text;
                for (int c = 0; c < t.length(); c++) {
                    if (t.objectAt(c) instanceof Picture) {
                        return (Picture) t.objectAt(c);
                    }
                }
            }
        }
        throw new AssertionError(f + " lost the group");
    }
}
