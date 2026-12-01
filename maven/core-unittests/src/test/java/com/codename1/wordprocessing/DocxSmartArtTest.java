/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Word SmartArt: read from the diagram parts, edited as an outline, written back as SmartArt.
class DocxSmartArtTest extends UITestBase {
    static final String LAYOUT = "<dgm:layoutDef xmlns:dgm=\"d\" uniqueId=\"urn:microsoft.com/office/"
            + "officeart/2005/8/layout/hProcess9\"><dgm:title val=\"\"/></dgm:layoutDef>";

    static String pt(String id, String text) {
        return "<dgm:pt modelId=\"" + id + "\"><dgm:prSet/><dgm:t><a:bodyPr/><a:p><a:r><a:t>" + text
                + "</a:t></a:r></a:p></dgm:t></dgm:pt>";
    }

    static String cxn(String src, String dest, int ord) {
        return "<dgm:cxn modelId=\"c" + dest + "\" srcId=\"" + src + "\" destId=\"" + dest + "\" srcOrd=\""
                + ord + "\" destOrd=\"0\"/>";
    }

    static byte[] wordFile(String data, String drawing) throws IOException {
        String body = "<w:document xmlns:w=\"w\"><w:body><w:p><w:r><w:drawing><wp:inline xmlns:wp=\"wp\">"
                + "<wp:extent cx=\"3048000\" cy=\"1524000\"/><wp:docPr id=\"1\" name=\"Diagram 1\"/>"
                + "<a:graphic xmlns:a=\"a\"><a:graphicData uri=\"http://schemas.openxmlformats.org/"
                + "drawingml/2006/diagram\"><dgm:relIds xmlns:dgm=\"d\" xmlns:r=\"r\" r:dm=\"rId1\" "
                + "r:lo=\"rId2\" r:qs=\"rId3\" r:cs=\"rId4\"/></a:graphicData></a:graphic></wp:inline>"
                + "</w:drawing></w:r></w:p></w:body></w:document>";
        String t = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
        String rels = "<Relationships xmlns=\"r\">"
                + "<Relationship Id=\"rId1\" Type=\"" + t + "diagramData\" Target=\"diagrams/data1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"" + t + "diagramLayout\" Target=\"diagrams/layout1.xml\"/>"
                + "<Relationship Id=\"rId3\" Type=\"" + t + "diagramQuickStyle\" Target=\"diagrams/qs1.xml\"/>"
                + "<Relationship Id=\"rId4\" Type=\"" + t + "diagramColors\" Target=\"diagrams/colors1.xml\"/>"
                + "<Relationship Id=\"rId9\" Type=\"http://schemas.microsoft.com/office/2007/relationships/"
                + "diagramDrawing\" Target=\"diagrams/drawing1.xml\"/></Relationships>";
        return DocxFormatTest.zip(new String[] {"word/document.xml", "word/_rels/document.xml.rels",
            "word/diagrams/data1.xml", "word/diagrams/layout1.xml", "word/diagrams/qs1.xml",
            "word/diagrams/colors1.xml", "word/diagrams/drawing1.xml"},
            new String[] {body, rels, data, LAYOUT, "<dgm:styleDef xmlns:dgm=\"d\"/>",
                "<dgm:colorsDef xmlns:dgm=\"d\" uniqueId=\"urn:microsoft.com/office/officeart/2005/8/"
                + "colors/colorful1\"/>", drawing});
    }

    static final String DATA = "<dgm:dataModel xmlns:dgm=\"d\" xmlns:a=\"a\"><dgm:ptLst>"
            + "<dgm:pt modelId=\"0\" type=\"doc\"><dgm:prSet/><dgm:t><a:p/></dgm:t></dgm:pt>"
            + pt("2", "Second") + pt("1", "First") + pt("11", "Child")
            + "<dgm:pt modelId=\"9\" type=\"sibTrans\"><dgm:t><a:p><a:r><a:t>x</a:t></a:r></a:p></dgm:t></dgm:pt>"
            + "</dgm:ptLst><dgm:cxnLst>" + cxn("0", "2", 1) + cxn("0", "1", 0) + cxn("1", "11", 0)
            + "</dgm:cxnLst><dgm:extLst><a:ext><dsp:dataModelExt xmlns:dsp=\"s\" relId=\"rId9\"/></a:ext>"
            + "</dgm:extLst></dgm:dataModel>";

    static final String DRAWING = "<dsp:drawing xmlns:dsp=\"s\" xmlns:a=\"a\"><dsp:spTree>"
            + "<dsp:sp><dsp:txBody><a:p><a:r><a:t>Alpha</a:t></a:r></a:p></dsp:txBody></dsp:sp>"
            + "<dsp:sp><dsp:txBody><a:p><a:r><a:t>Beta</a:t></a:r></a:p></dsp:txBody></dsp:sp>"
            + "</dsp:spTree></dsp:drawing>";

    static DrawingShape shape(Document d) {
        if (d.get(0) instanceof Picture) {
            return ((Picture) d.get(0)).shape;
        }
        RichText t = ((Paragraph) d.get(0)).text;
        for (int c = 0; c < t.length(); c++) {
            if (t.objectAt(c) instanceof Picture) {
                return ((Picture) t.objectAt(c)).shape;
            }
        }
        throw new AssertionError("no drawing");
    }

    static Document withGraphic(Document d, DrawingGraphic g) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", RichText.of(Picture.shape("i1", DrawingShape.of(g), 240, 120),
                TextStyle.DEFAULT)));
        return new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
    }

    @Test
    void readsTheDataModelAsAnOutline() throws IOException {
        Document d = DocxFormatTest.read(wordFile(DATA, DRAWING));
        DrawingGraphic g = shape(d).graphic;
        assertNotNull(g);
        assertTrue(g.isSmartArt());
        assertEquals("First\n\tChild\nSecond", g.body);
        assertEquals("process", g.style);
        assertEquals(1, g.color);
    }

    @Test
    void fallsBackToTheDrawingPartsText() throws IOException {
        String empty = "<dgm:dataModel xmlns:dgm=\"d\"><dgm:ptLst/><dgm:extLst><a:ext xmlns:a=\"a\">"
                + "<dsp:dataModelExt xmlns:dsp=\"s\" relId=\"rId9\"/></a:ext></dgm:extLst></dgm:dataModel>";
        DrawingGraphic g = shape(DocxFormatTest.read(wordFile(empty, DRAWING))).graphic;
        assertEquals("Alpha\nBeta", g.body);
    }

    @Test
    void unEditedDiagramKeepsItsPartsAndEditedOneIsRegenerated() throws IOException {
        Document d = DocxFormatTest.read(wordFile(DATA, DRAWING));
        byte[] saved = DocxFormatTest.docx(d);
        assertEquals(LAYOUT, part(saved, "word/diagrams/layout1.xml"));
        assertEquals(DRAWING, part(saved, "word/diagrams/drawing1.xml"));
        String doc = part(saved, "word/document.xml");
        assertTrue(doc.indexOf("dgm:relIds") > 0, doc);
        String data = part(saved, "word/diagrams/data1.xml");
        assertTrue(data.indexOf("relId=\"rIdDgm1drawing\"") > 0, data);
        assertEquals("First\n\tChild\nSecond", shape(DocxFormatTest.read(saved)).graphic.body);

        DrawingGraphic edited = shape(d).graphic.withItem(1, "Grandchild").withLevel(2, 1)
                .withoutItem(3).withItemText(0, "Start");
        assertEquals("Start\n\tChild\n\t\tGrandchild", edited.body);
        byte[] out = DocxFormatTest.docx(withGraphic(d, edited));
        String layout = part(out, "word/diagrams/layout1.xml");
        assertTrue(layout.indexOf("layout/process1") > 0, layout);
        String drawing = part(out, "word/diagrams/drawing1.xml");
        assertTrue(drawing.indexOf("Grandchild") > 0, drawing);
        String types = part(out, "[Content_Types].xml");
        assertTrue(types.indexOf("diagramDrawing+xml") > 0, types);
        DrawingGraphic back = shape(DocxFormatTest.read(out)).graphic;
        assertEquals(edited.body, back.body);
        assertEquals("process", back.style);
        assertEquals(1, back.color);
    }

    @Test
    void everyLayoutFamilyRoundTrips() throws IOException {
        String[] layouts = {"list", "process", "cycle", "hierarchy", "pyramid"};
        for (int i = 0; i < layouts.length; i++) {
            DrawingGraphic g = DrawingGraphic.smartArt(layouts[i], i, "A\n\tB\nC");
            DrawingGraphic back = shape(DocxFormatTest.read(DocxFormatTest.docx(withGraphic(null, g))))
                    .graphic;
            assertEquals(g, back, layouts[i]);
        }
    }

    static String part(byte[] docx, String name) throws IOException {
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(docx));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (name.equals(e.getName())) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    o.write(buf, 0, n);
                }
                return new String(o.toByteArray(), "UTF-8");
            }
        }
        throw new AssertionError("no part " + name);
    }
}
