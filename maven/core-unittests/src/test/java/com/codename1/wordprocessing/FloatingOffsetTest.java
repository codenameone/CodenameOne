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
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Floating drawings carry a horizontal offset through DOCX, ODT and the native format; the
/// arrows nudge them across; ungrouping keeps the members across; a group's members paint
/// rotated; and a group Word wrote reads back as a group.
class FloatingOffsetTest extends UITestBase {
    private static Picture box(String id, float offsetX) {
        return Picture.shape(id, DrawingShape.of("rect").withText(id), 72, 48)
                .withWrap(Picture.IN_FRONT, Picture.LEFT, 0, 9).withOffsetX(offsetX);
    }

    private static Document doc(Picture p) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", RichText.of(p, TextStyle.DEFAULT)));
        return new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
    }

    private static Picture first(Document d) {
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
        throw new AssertionError("no picture");
    }

    private static String documentXml(byte[] bytes) throws IOException {
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new ByteArrayInputStream(bytes));
        for (java.util.zip.ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("word/document.xml".equals(e.getName())) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        return "";
    }

    @FormTest
    void offsetRoundTrips() throws IOException {
        Picture p = box("a", 120);
        assertTrue(p.hasOffsetX());
        Document.Format[] formats = {Document.Format.NATIVE, Document.Format.DOCX, Document.Format.ODT};
        for (Document.Format f : formats) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc(p).write(out, f);
            if (f == Document.Format.DOCX) {
                String xml = documentXml(out.toByteArray());
                assertTrue(xml.indexOf("<wp:positionH relativeFrom=\"column\"><wp:posOffset>1524000"
                        + "</wp:posOffset>") >= 0, "DOCX writes wp:positionH posOffset");
            }
            if (f == Document.Format.ODT) {
                assertTrue(zipText(out.toByteArray()).indexOf("style:horizontal-pos=\"from-left\"") >= 0,
                        "ODT positions an offset picture from-left, which LibreOffice needs for svg:x");
            }
            Picture back = first(Document.read(new ByteArrayInputStream(out.toByteArray()), f));
            assertEquals(120, back.offsetX, 0.5f, f + " keeps the horizontal offset");
        }
        Picture aligned = Picture.shape("b", DrawingShape.of("rect"), 72, 48)
                .withWrap(Picture.IN_FRONT, Picture.RIGHT, 0, 9);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(aligned).write(out, Document.Format.DOCX);
        Picture back = first(Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.DOCX));
        assertFalse(back.hasOffsetX(), "an aligned picture stays aligned");
        assertEquals(Picture.RIGHT, back.align);
    }

    private DocumentView view(Picture... pics) {
        DocumentView view = new DocumentView();
        Form form = new Form("doc", new BorderLayout());
        form.add(BorderLayout.CENTER, view);
        form.show();
        flushSerialCalls();
        Paragraph para = (Paragraph) view.getModel().getBlock(0);
        RichText t = RichText.of("text", TextStyle.DEFAULT);
        for (Picture p : pics) {
            t = t.insert(t.length(), RichText.of(p, TextStyle.DEFAULT));
        }
        view.getModel().replaceParagraph(para.withText(t));
        view.setCaret(new TextPosition(para.id, 0));
        flushSerialCalls();
        return view;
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

    private static float laidOutX(DocumentView v, String id) {
        for (LayoutItem it : v.getLayout().getPage(0).getItems()) {
            if (it.picture != null && id.equals(it.picture.id)) {
                return it.x;
            }
        }
        throw new AssertionError("not laid out: " + id);
    }

    @FormTest
    void arrowsNudgeAcrossAndUngroupKeepsPositions() {
        DocumentView v = view(box("a", 100), box("b", 250));
        float left = v.getLayout().getPageSpec().left;
        assertEquals(left + 100, laidOutX(v, "a"), 0.5f, "the layout places the offset from the column");

        assertEquals(2, v.selectObjects());
        int right = Display.getInstance().getKeyCode(Display.GAME_RIGHT);
        v.keyPressed(right);
        List<Picture> moved = pictures(v);
        assertEquals(101, moved.get(0).offsetX, 0.01f, "the right arrow nudges a point");
        assertEquals(251, moved.get(1).offsetX, 0.01f);
        v.moveSelectedObjects(-11, 0);
        moved = pictures(v);
        assertEquals(90, moved.get(0).offsetX, 0.01f);

        v.selectObjects();
        v.groupSelectedObjects();
        Picture g = pictures(v).get(0);
        assertEquals(90, g.offsetX, 0.5f, "the group starts at its leftmost member");
        assertEquals(1, v.ungroupSelectedObjects());
        List<Picture> back = pictures(v);
        assertEquals(90, back.get(0).offsetX, 0.5f, "ungroup keeps the members across");
        assertEquals(240, back.get(1).offsetX, 0.5f);
    }

    @FormTest
    void groupMembersPaintRotated() {
        DrawingShape[] members = {DrawingShape.of("rect").withFill(0xff0000).withRotation(90),
            DrawingShape.of("rect").withFill(0x00ff00)};
        float[] boxes = {0, 0, 100, 20, 0, 50, 100, 20};
        DrawingGraphic g = DrawingGraphic.group(members, boxes);
        List<DrawingGraphic.Mark> marks = g.marks(100, 70, 1);
        Rectangle r = null;
        for (DrawingGraphic.Mark m : marks) {
            if (m.path != null && m.fill == 0xff0000) {
                r = m.path.getBounds();
            }
        }
        assertTrue(r != null, "the rotated member paints");
        assertTrue(r.getHeight() > 90 && r.getWidth() < 30, "a quarter turn stands the member up: " + r);
    }

    @FormTest
    void wordGroupReadsAsAGroup() throws IOException {
        String sp1 = "<wps:wsp><wps:cNvSpPr/><wps:spPr><a:xfrm rot=\"5400000\"><a:off x=\"0\" y=\"0\"/>"
                + "<a:ext cx=\"1270000\" cy=\"635000\"/></a:xfrm><a:prstGeom prst=\"rect\"/>"
                + "<a:solidFill><a:srgbClr val=\"FF0000\"/></a:solidFill></wps:spPr><wps:bodyPr/></wps:wsp>";
        String sp2 = "<wps:wsp><wps:cNvSpPr/><wps:spPr><a:xfrm><a:off x=\"2540000\" y=\"1270000\"/>"
                + "<a:ext cx=\"1270000\" cy=\"635000\"/></a:xfrm><a:prstGeom prst=\"ellipse\"/>"
                + "</wps:spPr><wps:txbx><w:txbxContent><w:p><w:r><w:t>Hi</w:t></w:r></w:p>"
                + "</w:txbxContent></wps:txbx><wps:bodyPr/></wps:wsp>";
        String body = "<w:document xmlns:w=\"w\" xmlns:wp=\"wp\" xmlns:a=\"a\" xmlns:wpg=\"wpg\""
                + " xmlns:wps=\"wps\"><w:body><w:p><w:r><w:drawing><wp:anchor behindDoc=\"0\">"
                + "<wp:positionH relativeFrom=\"column\"><wp:posOffset>254000</wp:posOffset></wp:positionH>"
                + "<wp:positionV relativeFrom=\"paragraph\"><wp:posOffset>0</wp:posOffset></wp:positionV>"
                + "<wp:extent cx=\"3810000\" cy=\"1905000\"/><wp:wrapNone/><wp:docPr id=\"1\" name=\"Group 1\"/>"
                + "<a:graphic><a:graphicData uri=\"wpg\"><wpg:wgp><wpg:cNvGrpSpPr/><wpg:grpSpPr><a:xfrm>"
                + "<a:off x=\"0\" y=\"0\"/><a:ext cx=\"3810000\" cy=\"1905000\"/><a:chOff x=\"0\" y=\"0\"/>"
                + "<a:chExt cx=\"3810000\" cy=\"1905000\"/></a:xfrm></wpg:grpSpPr>" + sp1 + sp2
                + "</wpg:wgp></a:graphicData></a:graphic></wp:anchor></w:drawing></w:r></w:p></w:body>"
                + "</w:document>";
        Document d = DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"},
                new String[] {body}));
        Picture p = first(d);
        assertEquals(20, p.offsetX, 0.5f);
        assertTrue(p.shape.graphic != null && p.shape.graphic.isGroup(), "a Word group reads as a group");
        List<DrawingShape> members = p.shape.graphic.members();
        assertEquals(2, members.size());
        assertEquals(90, members.get(0).rotation);
        assertEquals("ellipse", members.get(1).geometry);
        assertEquals("Hi", members.get(1).text);
        float[] b = p.shape.graphic.memberBoxes();
        assertEquals(200, b[4], 0.5f);
        assertEquals(100, b[5], 0.5f);
        assertEquals(100, b[6], 0.5f);
    }

    // every XML entry of a zip, concatenated
    private static String zipText(byte[] zip) throws IOException {
        StringBuilder sb = new StringBuilder();
        java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new ByteArrayInputStream(zip));
        try {
            for (java.util.zip.ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                if (e.getName().endsWith(".xml")) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                        b.write(buf, 0, n);
                    }
                    sb.append(new String(b.toByteArray(), "UTF-8"));
                }
            }
        } finally {
            in.close();
        }
        return sb.toString();
    }

}
