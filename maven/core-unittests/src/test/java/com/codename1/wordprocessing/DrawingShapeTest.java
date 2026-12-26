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

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Floating shapes and text boxes: through every format that stores them, layout and PDF.
class DrawingShapeTest extends UITestBase {
    private static Picture shape() {
        DrawingShape s = DrawingShape.of("rightArrow").withFill(0x00ff00).withLine(0x112233, 2)
                .withText("Go\nnow").withTextLook(0x330000, -1, 18, true)
                .withAnchor(DrawingShape.BOTTOM).withShadow(true);
        return Picture.shape("i1", s, 144, 72).withWrap(Picture.SQUARE, Picture.RIGHT, 12, 9);
    }

    private static Picture textBox() {
        return Picture.shape("i2", DrawingShape.textBox("Hello box"), 180, 54);
    }

    private static Document doc(Picture p) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p0", RichText.of("before", TextStyle.DEFAULT)));
        blocks.add(new Paragraph("p1", RichText.of(p, TextStyle.DEFAULT)));
        blocks.add(new Paragraph("p2", RichText.of("after the drawing", TextStyle.DEFAULT)));
        return new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
    }

    private static Picture back(Picture p, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(p).write(out, f);
        Document d = Document.read(new ByteArrayInputStream(out.toByteArray()), f);
        for (int i = 0; i < d.size(); i++) {
            // a paragraph holding nothing but a picture reads back as a picture block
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
        throw new AssertionError(f + " lost the drawing");
    }

    @Test
    void altTextAndImageReplacementSurviveEveryFormat() throws IOException {
        Picture s = shape().withDescription("An arrow pointing on");
        Document.Format[] fs = {Document.Format.DOCX, Document.Format.ODT, Document.Format.NATIVE};
        for (Document.Format f : fs) {
            assertEquals("An arrow pointing on", back(s, f).description, f + " keeps a drawing's alt text");
        }
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};
        Picture img = s.withImage(png, null);
        assertEquals(144f, img.width, 0.01f);
        assertEquals("image/png", img.mimeType);
        assertEquals("An arrow pointing on", img.description);
        assertTrue(img.shape == null && Picture.SQUARE.equals(img.wrap));
    }

    @Test
    void shapeHyperlinkSurvivesEveryFormat() throws IOException {
        Document.Format[] fs = {Document.Format.DOCX, Document.Format.ODT, Document.Format.NATIVE};
        for (Document.Format f : fs) {
            List<Block> blocks = new ArrayList<Block>();
            blocks.add(new Paragraph("p1", RichText.of("x", TextStyle.DEFAULT)
                    .append(RichText.of(shape(), TextStyle.DEFAULT.withLink("https://example.com/a")))));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false).write(out, f);
            byte[] bytes = out.toByteArray();
            if (f == Document.Format.DOCX) {
                java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new ByteArrayInputStream(bytes));
                String xml = null;
                for (java.util.zip.ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                    if ("word/document.xml".equals(e.getName())) {
                        ByteArrayOutputStream b = new ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                            b.write(buf, 0, n);
                        }
                        xml = new String(b.toByteArray(), "UTF-8");
                    }
                }
                assertNotNull(xml);
                assertTrue(xml.indexOf("<a:hlinkClick") > 0, "Word's own drawing hyperlink is written");
            }
            Document d = Document.read(new ByteArrayInputStream(bytes), f);
            String link = null;
            for (int i = 0; i < d.size(); i++) {
                if (d.get(i) instanceof Paragraph) {
                    RichText t = ((Paragraph) d.get(i)).text;
                    for (int c = 0; c < t.length(); c++) {
                        if (t.objectAt(c) instanceof Picture) {
                            link = t.styleAt(c).link;
                        }
                    }
                }
            }
            assertEquals("https://example.com/a", link, f + " keeps the shape's hyperlink");
        }
    }

    @Test
    void valuesAreClamped() {
        DrawingShape s = DrawingShape.of("noSuchShape").withLine(0xff, 99).withTextLook(-5, -7, 1,
                false);
        assertEquals("rect", s.geometry);
        assertEquals(24, s.lineWidth, 0.001f);
        assertEquals(4, s.textSize, 0.001f);
        assertEquals(-1, s.textOutline);
        assertTrue(DrawingShape.of("line").isLine());
        assertEquals(DrawingShape.MIDDLE, s.withAnchor("sideways").anchor);
    }

    @Test
    void drawingSurvivesEveryFormat() throws IOException {
        Document.Format[] formats = {Document.Format.NATIVE, Document.Format.DOCX,
            Document.Format.ODT};
        Picture[] all = {shape(), textBox(), shape().withWrap(Picture.INLINE, Picture.LEFT, 0, 0)};
        for (Document.Format f : formats) {
            for (Picture p : all) {
                Picture got = back(p, f);
                assertNotNull(got.shape, f + " kept no drawing");
                assertEquals(p.shape, got.shape, f + " drawing");
                assertEquals(p.wrap, got.wrap, f + " wrap");
                assertEquals(p.align, got.align, f + " align");
                assertEquals(p.offsetY, got.offsetY, 0.01f, f + " offset");
                assertEquals(p.width, got.width, 0.01f, f + " width");
                assertEquals(p.height, got.height, 0.01f, f + " height");
            }
        }
    }

    @Test
    void drawingLaysOutPaintsAndExports() throws IOException {
        Document d = doc(shape());
        DocumentLayout layout = new DocumentLayout(d, DocumentLayoutTest.FIXED);
        LayoutItem found = null;
        for (int p = 0; p < layout.getPageCount(); p++) {
            for (LayoutItem it : layout.getPage(p).getItems()) {
                if (it.picture != null && it.picture.shape != null) {
                    found = it;
                }
            }
        }
        assertNotNull(found, "the drawing is laid out");
        assertEquals(144, found.width, 0.01f);
        assertEquals(72, found.height, 0.01f);
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(300, 200, 0xffffffff);
        new LayoutPainter(DocumentLayoutTest.FIXED).paintPicture(img.getGraphics(), shape(), 10,
                10, 144, 72);
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(d, pdf);
        assertTrue(pdf.size() > 100);
    }
}
