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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The inside of a text box is a flow of formatted paragraphs, not a string, and a chain of
/// linked boxes survives Word and OpenDocument round trips.
class TextBoxFlowTest extends UITestBase {

    private static String box(String txbx, String id) {
        return "<w:p><w:r><w:drawing><wp:inline><wp:extent cx=\"1270000\" cy=\"635000\"/>"
                + "<wp:docPr id=\"" + id + "\" name=\"Box " + id + "\"/><a:graphic><a:graphicData uri=\"wps\">"
                + "<wps:wsp><wps:cNvSpPr txBox=\"1\"/><wps:spPr><a:prstGeom prst=\"rect\"/></wps:spPr>"
                + txbx + "<wps:bodyPr/></wps:wsp></a:graphicData></a:graphic></wp:inline></w:drawing>"
                + "<w:t>after</w:t></w:r></w:p>";
    }

    private static Document read(String body) throws IOException {
        String xml = "<w:document xmlns:w=\"w\" xmlns:wp=\"wp\" xmlns:a=\"a\" xmlns:wps=\"wps\"><w:body>"
                + body + "</w:body></w:document>";
        return DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"}, new String[] {xml}));
    }

    private static List<Picture> pictures(Document d) {
        List<Picture> out = new ArrayList<Picture>();
        for (int i = 0; i < d.size(); i++) {
            if (d.get(i) instanceof Paragraph) {
                RichText t = ((Paragraph) d.get(i)).text;
                for (int c = 0; c < t.runCount(); c++) {
                    if (t.runObject(c) instanceof Picture) {
                        out.add((Picture) t.runObject(c));
                    }
                }
            }
        }
        return out;
    }

    private static Document again(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    private static final String RICH = "<wps:txbx id=\"7\"><w:txbxContent>"
            + "<w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Bold</w:t></w:r><w:r><w:t xml:space=\"preserve\"> plain</w:t></w:r></w:p>"
            + "<w:p><w:r><w:rPr><w:i/></w:rPr><w:t>Second</w:t></w:r></w:p>"
            + "<w:tbl><w:tblGrid><w:gridCol w:w=\"2000\"/><w:gridCol w:w=\"2000\"/></w:tblGrid><w:tr><w:tc><w:p><w:r><w:t>cell</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>two</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"
            + "</w:txbxContent></wps:txbx>";

    private static void assertRich(DrawingShape s, String where) {
        List<Block> c = s.content();
        assertNotNull(c, where + ": the box keeps blocks");
        Paragraph p = (Paragraph) c.get(0);
        assertEquals("Bold plain", p.text.plainText(), where);
        assertTrue(p.text.styleAt(0).bold, where + ": the first run stays bold");
        assertTrue(!p.text.styleAt(6).bold, where + ": the second run stays plain");
        assertTrue(((Paragraph) c.get(1)).text.styleAt(0).italic, where + ": italic survives");
        boolean table = false;
        for (Block b : c) {
            table |= b instanceof Table;
        }
        assertTrue(table, where + ": the table inside the box survives");
        assertTrue(s.text.startsWith("Bold plain\nSecond\n"), where + ": " + s.text);
    }

    @Test
    void wordTextBoxReadsAsFormattedBlocks() throws IOException {
        Document d = read(box(RICH, "1"));
        Picture p = pictures(d).get(0);
        assertRich(p.shape, "read");
        String around = ((Paragraph) d.get(0)).text.plainText();
        assertTrue(around.endsWith("after") && around.indexOf("Bold") < 0,
                "the paragraph around the box keeps its own text: " + around);
        assertRich(pictures(again(d, Document.Format.DOCX)).get(0).shape, "docx");
        assertRich(pictures(again(d, Document.Format.ODT)).get(0).shape, "odt");
    }

    @Test
    void linkedBoxesKeepTheirChain() throws IOException {
        Document d = read(box(RICH, "1") + box("<wps:linkedTxbx id=\"7\" seq=\"1\"/>", "2"));
        List<Picture> ps = pictures(d);
        assertEquals(2, ps.size());
        assertNotNull(ps.get(0).shape.chain());
        assertEquals(ps.get(0).shape.chain(), ps.get(1).shape.chain());
        assertEquals(1, ps.get(1).shape.chainSequence());
        assertNull(ps.get(1).shape.content());
        Document.Format[] formats = {Document.Format.DOCX, Document.Format.ODT};
        for (Document.Format f : formats) {
            List<Picture> back = pictures(again(d, f));
            assertEquals(2, back.size(), f.toString());
            assertNotNull(back.get(0).shape.chain(), f + ": the chain survives");
            assertEquals(back.get(0).shape.chain(), back.get(1).shape.chain(), f.toString());
            assertEquals(0, back.get(0).shape.chainSequence(), f.toString());
            assertEquals(1, back.get(1).shape.chainSequence(), f.toString());
            assertEquals(0, back.get(1).shape.text.length(), f + ": the text stays on the first box");
            assertRich(back.get(0).shape, f.toString());
        }
    }

    // the text each placed box of a layout shows, by picture id
    private static java.util.Map<String, String> shown(DocumentLayout l) {
        java.util.Map<String, String> out = new java.util.HashMap<String, String>();
        for (int pg = 0; pg < l.getPageCount(); pg++) {
            for (LayoutItem it : l.getPage(pg).getItems()) {
                if (it.picture != null && it.picture.shape != null) {
                    out.put(it.picture.id, it.picture.shape.text);
                }
            }
        }
        return out;
    }

    @Test
    void overflowFlowsIntoTheNextBoxOfTheChain() throws IOException {
        StringBuilder words = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            words.append(i == 0 ? "" : " ").append("word").append(i);
        }
        String full = words.toString();
        String head = "<wps:txbx id=\"7\"><w:txbxContent><w:p><w:r><w:t>" + full
                + "</w:t></w:r></w:p></w:txbxContent></wps:txbx>";
        Document d = read(box(head, "1") + box("<wps:linkedTxbx id=\"7\" seq=\"1\"/>", "2"));
        List<Picture> ps = pictures(d);
        DocumentLayout l = new DocumentLayout(d, new PdfMeasurer());
        java.util.Map<String, String> s = shown(l);
        String first = s.get(ps.get(0).id);
        String second = s.get(ps.get(1).id);
        assertTrue(first.length() > 0 && first.length() < full.length(), "the first box shows what fits: " + first);
        assertTrue(second.length() > 0, "the rest flows on");
        assertEquals(full, first + second, "the boxes show the chain's text once, in order");
        assertEquals(first.length(), l.chainStart(ps.get(1).id));
        assertEquals(0, l.chainStart(ps.get(0).id));
        assertEquals(ps.get(0).id, l.chainHead(ps.get(1).id));
        assertEquals(full, ps.get(0).shape.text, "the model keeps the whole text on the first box");
    }

    @Test
    void vmlTextBoxIsReadFromTheFallback() throws IOException {
        String body = "<w:p><w:r><mc:AlternateContent><mc:Choice Requires=\"wpg\"><w:drawing><wp:anchor>"
                + "<wp:extent cx=\"1270000\" cy=\"635000\"/><a:graphic><a:graphicData uri=\"wpg\"/></a:graphic>"
                + "</wp:anchor></w:drawing></mc:Choice><mc:Fallback><w:pict><v:shape style=\"width:100pt;height:50pt\">"
                + "<v:textbox><w:txbxContent><w:p><w:r><w:t>Legacy box</w:t></w:r></w:p></w:txbxContent></v:textbox>"
                + "</v:shape></w:pict></mc:Fallback></mc:AlternateContent></w:r></w:p>";
        String xml = "<w:document xmlns:w=\"w\" xmlns:wp=\"wp\" xmlns:a=\"a\" xmlns:wps=\"wps\" xmlns:mc=\"mc\" "
                + "xmlns:v=\"v\"><w:body>" + body + "</w:body></w:document>";
        Document d = DocxFormatTest.read(DocxFormatTest.zip(new String[] {"word/document.xml"}, new String[] {xml}));
        List<Picture> ps = pictures(d);
        if (ps.isEmpty() && d.size() == 1 && d.get(0) instanceof Picture) {
            // a box alone in its paragraph floats as a block of its own
            ps.add((Picture) d.get(0));
        }
        assertEquals(1, ps.size());
        assertNotNull(ps.get(0).shape);
        assertEquals("Legacy box", ps.get(0).shape.text);
        assertEquals(100f, ps.get(0).width, 0.01f);
    }

    @Test
    void aStyleUsedOnlyInACarriedVmlTextBoxIsWrittenBack() throws IOException {
        String body = "<w:p><w:r><mc:AlternateContent><mc:Choice Requires=\"wpg\"><w:drawing><wp:anchor>"
                + "<wp:extent cx=\"1270000\" cy=\"635000\"/><a:graphic><a:graphicData uri=\"wpg\"/></a:graphic>"
                + "</wp:anchor></w:drawing></mc:Choice><mc:Fallback><w:pict><v:shape style=\"width:100pt;height:50pt\">"
                + "<v:textbox><w:txbxContent><w:p><w:pPr><w:pStyle w:val=\"BoxBullet\"/></w:pPr><w:r><w:t>Item</w:t>"
                + "</w:r></w:p></w:txbxContent></v:textbox></v:shape></w:pict></mc:Fallback></mc:AlternateContent>"
                + "</w:r></w:p><w:p><w:r><w:t>Body</w:t></w:r></w:p>";
        String xml = "<w:document xmlns:w=\"w\" xmlns:wp=\"wp\" xmlns:a=\"a\" xmlns:wps=\"wps\" xmlns:mc=\"mc\" "
                + "xmlns:v=\"v\"><w:body>" + body + "</w:body></w:document>";
        String styles = "<w:styles xmlns:w=\"w\"><w:style w:type=\"paragraph\" w:customStyle=\"1\" "
                + "w:styleId=\"BoxBase\"><w:name w:val=\"Box Base\"/></w:style><w:style w:type=\"paragraph\" "
                + "w:customStyle=\"1\" w:styleId=\"BoxBullet\"><w:name w:val=\"Box Bullet\"/>"
                + "<w:basedOn w:val=\"BoxBase\"/><w:pPr><w:numPr><w:numId w:val=\"1\"/></w:numPr></w:pPr></w:style>"
                + "</w:styles>";
        String numbering = "<w:numbering xmlns:w=\"w\"><w:abstractNum w:abstractNumId=\"0\"><w:lvl w:ilvl=\"0\">"
                + "<w:numFmt w:val=\"bullet\"/><w:lvlText w:val=\"o\"/></w:lvl></w:abstractNum>"
                + "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num></w:numbering>";
        Document d = DocxFormatTest.read(DocxFormatTest.zip(
                new String[] {"word/document.xml", "word/styles.xml", "word/numbering.xml"},
                new String[] {xml, styles, numbering}));
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        d.write(out, Document.Format.DOCX);
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(
                new java.io.ByteArrayInputStream(out.toByteArray()));
        String written = null;
        for (java.util.zip.ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if ("word/styles.xml".equals(e.getName())) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    bo.write(buf, 0, n);
                }
                written = new String(bo.toByteArray(), "UTF-8");
            }
        }
        assertNotNull(written);
        assertTrue(written.indexOf("w:styleId=\"BoxBullet\"") >= 0, "the text box's list style is kept: " + written);
        assertTrue(written.indexOf("w:styleId=\"BoxBase\"") >= 0, "and the style it is based on");
    }

    @Test
    void editingTheTextKeepsUnchangedParagraphs() throws IOException {
        DrawingShape s = pictures(read(box(RICH, "1"))).get(0).shape;
        DrawingShape e = s.withText("Bold plain\nChanged\nNew line");
        assertTrue(((Paragraph) e.content().get(0)).text.styleAt(0).bold, "untouched paragraph is kept whole");
        assertEquals("Changed", ((Paragraph) e.content().get(1)).text.plainText());
        assertTrue(((Paragraph) e.content().get(1)).text.styleAt(0).italic, "an edited paragraph keeps its look");
        assertEquals(3, e.content().size());
        assertEquals(s.chain(), e.chain());
        assertEquals("Bold plain\nChanged\nNew line", e.withFill(0xff0000).text);
        assertEquals(e.content(), e.withFill(0xff0000).content(), "other copies carry the blocks");
    }

    /// A shape that is not a text box takes no table in ODF: one whose text holds a table is
    /// written as a text box frame with its outline beside it, so the table survives.
    @Test
    void tableInsideAShapeSurvivesOdt() throws IOException {
        String shape = box(RICH, "1").replace("<wps:cNvSpPr txBox=\"1\"/>", "<wps:cNvSpPr/>")
                .replace("prst=\"rect\"", "prst=\"triangle\"");
        Document d = read(shape);
        assertRich(pictures(d).get(0).shape, "read");
        assertRich(pictures(again(d, Document.Format.ODT)).get(0).shape, "odt");
    }
}
