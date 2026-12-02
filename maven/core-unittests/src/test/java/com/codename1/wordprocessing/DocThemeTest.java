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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Document themes, style sets, spacing and effects, and WordArt text warps.
class DocThemeTest extends UITestBase {

    private static Document doc(DrawingShape s) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p0", RichText.of("Title", TextStyle.DEFAULT)).withStyle("Heading1"));
        blocks.add(new Paragraph("p1", RichText.of("Body text", TextStyle.DEFAULT)));
        blocks.add(new Paragraph("p2", RichText.of(Picture.shape("i1", s, 200, 100), TextStyle.DEFAULT)));
        return new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
    }

    private static DrawingShape shapeOf(Document d) {
        for (int i = 0; i < d.size(); i++) {
            if (d.get(i) instanceof Picture) {
                return ((Picture) d.get(i)).shape;
            }
            if (!(d.get(i) instanceof Paragraph)) {
                continue;
            }
            RichText t = ((Paragraph) d.get(i)).text;
            for (int c = 0; c < t.length(); c++) {
                if (t.objectAt(c) instanceof Picture) {
                    return ((Picture) t.objectAt(c)).shape;
                }
            }
        }
        throw new AssertionError("no shape");
    }

    private static Document back(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    private static LayoutItem first(Document d, String text) {
        DocumentLayout l = new DocumentLayout(d, DocumentLayoutTest.FIXED);
        for (LayoutItem it : l.getPage(0).getItems()) {
            if (it.text != null && it.text.startsWith(text)) {
                return it;
            }
        }
        throw new AssertionError("no " + text);
    }

    @Test
    void themeRestylesHeadingsBodyAndShapes() {
        Document d = doc(DrawingShape.of("rect"));
        DocTheme ion = DocTheme.preset("Ion");
        LayoutItem plain = first(d, "Title");
        Document themed = d.withTheme(DocTheme.OFFICE.withTheme(ion));
        LayoutItem h = first(themed, "Title");
        assertEquals("Century Gothic", h.style.font);
        assertEquals(ion.color(DocTheme.ACCENT1), h.style.color);
        assertEquals("Century Gothic", first(themed, "Body").style.font);
        assertNotEquals(plain.style.font, h.style.font);
        assertEquals(ion.color(DocTheme.ACCENT1), shapeOf(themed).fill);
        // and back: the shape returns to Office's accent
        assertEquals(0x4472c4, shapeOf(themed.withTheme(DocTheme.OFFICE)).fill);
        assertEquals(plain.style.font, first(themed.withTheme(DocTheme.OFFICE), "Title").style.font);
    }

    @Test
    void styleSetSpacingAndEffects() {
        Document d = doc(DrawingShape.of("rect"));
        Document el = d.withTheme(d.theme.withStyleSet("Elegant"));
        assertTrue(first(el, "Title").style.italic);
        float y0 = first(d, "Body").y;
        Document sp = d.withTheme(d.theme.withSpacing("Double"));
        assertTrue(first(sp, "Body").y > y0, "double spacing moves the body down");
        Document fx = d.withTheme(d.theme.withEffects("Intense"));
        assertTrue(shapeOf(fx).shadow);
        DocTheme fonts = d.theme.withFonts("Georgia", "Arial");
        assertEquals("Arial", first(d.withTheme(fonts), "Body").style.font);
        DocTheme colors = d.theme.withColors(DocTheme.preset("Facet"));
        assertEquals(0x90c226, colors.color(DocTheme.ACCENT1));
        assertEquals(colors, DocTheme.decode(colors.encode()));
    }

    @Test
    void themeSurvivesEveryFormat() throws IOException {
        DocTheme t = DocTheme.OFFICE.withTheme(DocTheme.preset("Slice")).withStyleSet("Casual")
                .withSpacing("Open").withEffects("Shadowed").withFonts("Georgia", "Arial");
        Document d = doc(DrawingShape.of("rect")).withTheme(t);
        Document.Format[] formats = {Document.Format.NATIVE, Document.Format.DOCX, Document.Format.ODT};
        for (Document.Format f : formats) {
            Document got = back(d, f);
            assertEquals(t, got.theme, f.toString());
            assertEquals(shapeOf(d).fill, shapeOf(got).fill, f.toString());
        }
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(d, pdf);
        assertTrue(pdf.size() > 100);
    }

    @Test
    void docxSchemeColoursResolveAgainstTheDocumentTheme() throws IOException {
        DocTheme t = DocTheme.OFFICE.withTheme(DocTheme.preset("Organic"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(DrawingShape.of("rect")).withTheme(t).write(out, Document.Format.DOCX);
        String xml = new String(out.toByteArray(), "ISO-8859-1");
        assertTrue(xml.indexOf("word/theme/theme1.xml") >= 0);
        // a shape coloured by scheme reference, as Word writes one
        byte[] doc = replaceShapeFill(out.toByteArray(),
                "<a:schemeClr val=\"accent2\"/>");
        Document got = Document.read(new ByteArrayInputStream(doc), Document.Format.DOCX);
        assertEquals(t.color(DocTheme.ACCENT1 + 1), shapeOf(got).fill);
    }

    /// Rewrites the first `a:srgbClr` of `word/document.xml` (the shape's fill) as `with`.
    private static byte[] replaceShapeFill(byte[] docx, String with) throws IOException {
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new ByteArrayInputStream(docx));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        java.util.zip.ZipOutputStream zo = new java.util.zip.ZipOutputStream(out);
        java.util.zip.ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = z.read(buf)) > 0) {
                b.write(buf, 0, n);
            }
            byte[] data = b.toByteArray();
            if ("word/document.xml".equals(e.getName())) {
                String x = new String(data, "UTF-8");
                int a = x.indexOf("<a:srgbClr val=\"");
                int end = x.indexOf("/>", a) + 2;
                x = x.substring(0, a) + with + x.substring(end);
                data = x.getBytes("UTF-8");
            }
            zo.putNextEntry(new java.util.zip.ZipEntry(e.getName()));
            zo.write(data);
            zo.closeEntry();
        }
        zo.close();
        return out.toByteArray();
    }

    @Test
    void wordArtWarpPaintsAndSurvivesEveryFormat() throws IOException {
        String[] warps = {DrawingShape.ARCH_UP, DrawingShape.ARCH_DOWN, DrawingShape.WAVE,
            DrawingShape.SLANT_UP};
        Document.Format[] formats = {Document.Format.NATIVE, Document.Format.DOCX, Document.Format.ODT};
        for (String w : warps) {
            DrawingShape s = DrawingShape.of("rect").withText("Curved words").withWarp(w);
            assertTrue(s.warpOffset(0.25f, 100) != 0, w);
            for (Document.Format f : formats) {
                assertEquals(w, shapeOf(back(doc(s), f)).warp, f + " " + w);
            }
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(240, 140, 0xffffffff);
            new LayoutPainter(DocumentLayoutTest.FIXED).paintPicture(img.getGraphics(),
                    Picture.shape("i1", s, 200, 100), 10, 10, 200, 100);
            ByteArrayOutputStream pdf = new ByteArrayOutputStream();
            PdfExport.write(doc(s), pdf);
            assertTrue(pdf.size() > 100);
        }
        assertTrue(DrawingShape.of("rect").withWarp(DrawingShape.ARCH_UP).warpOffset(0.5f, 100) < 0);
        assertEquals(DrawingShape.NO_WARP, DrawingShape.of("rect").withWarp("bogus").warp);
    }

    /// A theme with a picture fill of its own is carried with its relationships and picture,
    /// rather than replaced by a minimal theme.
    @Test
    void themeWithPictureFillKeepsItsPicture() throws IOException {
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        doc(DrawingShape.of("rect")).write(first, Document.Format.DOCX);
        String theme = "<?xml version=\"1.0\"?><a:theme xmlns:a=\"http://schemas.openxmlformats.org/"
                + "drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/"
                + "2006/relationships\" name=\"Pic\"><a:themeElements><a:clrScheme name=\"c\">"
                + "<a:dk1><a:srgbClr val=\"000000\"/></a:dk1></a:clrScheme><a:fontScheme name=\"f\">"
                + "<a:majorFont><a:latin typeface=\"Georgia\"/></a:majorFont><a:minorFont>"
                + "<a:latin typeface=\"Verdana\"/></a:minorFont></a:fontScheme><a:fmtScheme name=\"m\">"
                + "<a:bgFillStyleLst><a:blipFill><a:blip r:embed=\"rId1\"><a:satMod val=\"155000\"/>"
                + "</a:blip></a:blipFill></a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>";
        String rels = "<?xml version=\"1.0\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/"
                + "package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas."
                + "openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"../media/"
                + "bg.jpg\"/></Relationships>";
        byte[] pic = {1, 2, 3, 4, 5};
        java.util.Map<String, byte[]> put = new java.util.LinkedHashMap<String, byte[]>();
        put.put("word/theme/theme1.xml", theme.getBytes("UTF-8"));
        put.put("word/theme/_rels/theme1.xml.rels", rels.getBytes("UTF-8"));
        put.put("word/media/bg.jpg", pic);
        byte[] src = withParts(first.toByteArray(), put);
        Document d = Document.read(new ByteArrayInputStream(src), Document.Format.DOCX);
        ByteArrayOutputStream again = new ByteArrayOutputStream();
        d.write(again, Document.Format.DOCX);
        java.util.Map<String, byte[]> out = entries(again.toByteArray());
        String wrote = new String(out.get("word/theme/theme1.xml"), "UTF-8");
        assertTrue(wrote.indexOf("r:embed=\"rId1\"") > 0, wrote);
        assertTrue(wrote.indexOf("satMod val=\"155000\"") > 0, wrote);
        String wroteRels = new String(out.get("word/theme/_rels/theme1.xml.rels"), "UTF-8");
        assertTrue(wroteRels.indexOf("Target=\"media/cn1theme1.jpeg\"") > 0, wroteRels);
        assertTrue(java.util.Arrays.equals(pic, out.get("word/theme/media/cn1theme1.jpeg")));
        String ct = new String(out.get("[Content_Types].xml"), "UTF-8");
        assertTrue(ct.indexOf("/word/theme/media/cn1theme1.jpeg\" ContentType=\"image/jpeg\"") > 0, ct);
    }

    private static java.util.Map<String, byte[]> entries(byte[] zip) throws IOException {
        java.util.Map<String, byte[]> m = new java.util.LinkedHashMap<String, byte[]>();
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new ByteArrayInputStream(zip));
        java.util.zip.ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = z.read(buf)) > 0) {
                b.write(buf, 0, n);
            }
            m.put(e.getName(), b.toByteArray());
        }
        return m;
    }

    private static byte[] withParts(byte[] zip, java.util.Map<String, byte[]> put) throws IOException {
        java.util.Map<String, byte[]> m = entries(zip);
        m.putAll(put);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        java.util.zip.ZipOutputStream zo = new java.util.zip.ZipOutputStream(out);
        for (java.util.Map.Entry<String, byte[]> e : m.entrySet()) {
            zo.putNextEntry(new java.util.zip.ZipEntry(e.getKey()));
            zo.write(e.getValue());
            zo.closeEntry();
        }
        zo.close();
        return out.toByteArray();
    }
}
