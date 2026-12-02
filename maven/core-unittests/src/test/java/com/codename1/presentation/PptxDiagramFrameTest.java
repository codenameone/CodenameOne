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
package com.codename1.presentation;

import com.codename1.impl.office.PackagePassthrough;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A SmartArt frame is read as the group of shapes its drawing holds and an embedded object
/// as its preview picture; a save of an edited slide over the source puts either back as it
/// was, with every part it names, so a re-read holds the same elements.
class PptxDiagramFrameTest extends UITestBase {
    private static final String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final String MS = "http://schemas.microsoft.com/office/";
    private static final String SLIDE = "ppt/slides/slide1.xml";
    private static final String RELS = "ppt/slides/_rels/slide1.xml.rels";

    private static final String DIAGRAM = "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"7\""
            + " name=\"Diagram 1\"/><p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr><p:xfrm>"
            + "<a:off x=\"127000\" y=\"254000\"/><a:ext cx=\"1270000\" cy=\"635000\"/></p:xfrm><a:graphic>"
            + "<a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/diagram\">"
            + "<dgm:relIds xmlns:dgm=\"http://schemas.openxmlformats.org/drawingml/2006/diagram\""
            + " r:dm=\"rId21\" r:lo=\"rId22\"/></a:graphicData></a:graphic></p:graphicFrame>";

    private static final String OLE = "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"8\" name=\"O\"/>"
            + "<p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr><p:xfrm><a:off x=\"0\" y=\"0\"/>"
            + "<a:ext cx=\"635000\" cy=\"635000\"/></p:xfrm><a:graphic><a:graphicData uri=\"http://schemas."
            + "openxmlformats.org/presentationml/2006/ole\"><p:oleObj progId=\"Package\" r:id=\"rId24\">"
            + "<p:embed/><p:pic><p:nvPicPr><p:cNvPr id=\"9\" name=\"\"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr>"
            + "<p:blipFill><a:blip r:embed=\"rId25\"/><a:stretch/></p:blipFill><p:spPr><a:xfrm>"
            + "<a:off x=\"0\" y=\"0\"/><a:ext cx=\"635000\" cy=\"635000\"/></a:xfrm><a:prstGeom prst=\"rect\">"
            + "<a:avLst/></a:prstGeom></p:spPr></p:pic></p:oleObj></a:graphicData></a:graphic>"
            + "</p:graphicFrame>";

    private static byte[] source() throws Exception {
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, new ArrayList<SlideElement>(), null,
                Transition.DEFAULT, null, false));
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        Map<String, byte[]> parts = unzip(p.toBytes(Presentation.Format.PPTX));
        String s = str(parts.get(SLIDE));
        int at = s.indexOf("</p:grpSpPr>") + 12;
        parts.put(SLIDE, utf(s.substring(0, at) + DIAGRAM + OLE + s.substring(at)));
        String r = str(parts.get(RELS));
        int end = r.indexOf("</Relationships>");
        parts.put(RELS, utf(r.substring(0, end)
                + "<Relationship Id=\"rId21\" Type=\"" + R + "diagramData\" Target=\"../diagrams/data1.xml\"/>"
                + "<Relationship Id=\"rId22\" Type=\"" + R + "diagramLayout\" Target=\"../diagrams/layout1.xml\"/>"
                + "<Relationship Id=\"rId23\" Type=\"" + MS + "2007/relationships/diagramDrawing\""
                + " Target=\"../diagrams/drawing1.xml\"/>"
                + "<Relationship Id=\"rId24\" Type=\"" + R + "package\" Target=\"../embeddings/o1.bin\"/>"
                + "<Relationship Id=\"rId25\" Type=\"" + R + "image\" Target=\"../media/prev1.png\"/>"
                + r.substring(end)));
        // the data names its drawing by a relationship of the slide, which a save renames
        parts.put("ppt/diagrams/data1.xml", utf("<dgm:dataModel xmlns:dgm=\"http://schemas.openxmlformats"
                + ".org/drawingml/2006/diagram\"><dgm:ptLst/><dgm:extLst><a:ext xmlns:a=\"http://schemas."
                + "openxmlformats.org/drawingml/2006/main\" uri=\"x\"><dsp:dataModelExt xmlns:dsp=\"" + MS
                + "drawing/2008/diagram\" relId=\"rId23\"/></a:ext></dgm:extLst></dgm:dataModel>"));
        parts.put("ppt/diagrams/layout1.xml", utf("<dgm:layoutDef xmlns:dgm=\"http://schemas.openxmlformats"
                + ".org/drawingml/2006/diagram\" uniqueId=\"urn:test\"/>"));
        parts.put("ppt/diagrams/drawing1.xml", utf("<dsp:drawing xmlns:dsp=\"" + MS + "drawing/2008/diagram\""
                + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><dsp:spTree>"
                + "<dsp:nvGrpSpPr><dsp:cNvPr id=\"0\" name=\"\"/><dsp:cNvGrpSpPr/></dsp:nvGrpSpPr>"
                + "<dsp:grpSpPr/><dsp:sp modelId=\"{1}\"><dsp:nvSpPr><dsp:cNvPr id=\"0\" name=\"\"/>"
                + "<dsp:cNvSpPr/></dsp:nvSpPr><dsp:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"635000\""
                + " cy=\"317500\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>"
                + "<a:solidFill><a:srgbClr val=\"FF0000\"/></a:solidFill></dsp:spPr></dsp:sp>"
                + "</dsp:spTree></dsp:drawing>"));
        parts.put("ppt/embeddings/o1.bin", new byte[] {1, 2, 3});
        parts.put("ppt/media/prev1.png", tinyPng());
        String ct = str(parts.get("[Content_Types].xml"));
        String dgm = "application/vnd.openxmlformats-officedocument.drawingml.diagram";
        int ctEnd = ct.indexOf("</Types>");
        parts.put("[Content_Types].xml", utf(ct.substring(0, ctEnd)
                + "<Override PartName=\"/ppt/diagrams/data1.xml\" ContentType=\"" + dgm + "Data+xml\"/>"
                + "<Override PartName=\"/ppt/diagrams/layout1.xml\" ContentType=\"" + dgm + "Layout+xml\"/>"
                + "<Override PartName=\"/ppt/diagrams/drawing1.xml\" ContentType=\"application/vnd.ms-office."
                + "drawingml.diagramDrawing+xml\"/>"
                + "<Override PartName=\"/ppt/embeddings/o1.bin\" ContentType=\"application/vnd.openxmlformats-"
                + "officedocument.oleObject\"/>"
                + "<Override PartName=\"/ppt/media/prev1.png\" ContentType=\"image/png\"/>"
                + ct.substring(ctEnd)));
        return zip(parts);
    }

    @Test
    void anEditedSlideKeepsItsSmartArtAndEmbeddedObjectWithTheirParts() throws Exception {
        byte[] src = source();
        Presentation p = read(src);
        List<SlideElement> els = p.getSlides().get(0).elements;
        assertEquals(2, els.size(), String.valueOf(p.getWarnings()));
        assertTrue(els.get(0) instanceof GroupElement);
        GroupElement g = (GroupElement) els.get(0);
        assertEquals(1, g.children.size());
        // the drawing's shapes stand at the frame's own place
        assertEquals(g.x, g.children.get(0).x, 0.01);
        assertEquals(10f, g.x, 0.01);
        assertEquals(20f, g.y, 0.01);
        assertTrue(els.get(1) instanceof PictureElement);

        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        p.writeForCarry(bo);
        List<String> sources = new ArrayList<String>();
        sources.add(p.getSlides().get(0).getSource());
        byte[] saved = PackagePassthrough.carry(src, bo.toByteArray(), null, sources,
                new HashSet<Integer>());
        Map<String, byte[]> parts = unzip(saved);
        String slide = str(parts.get(SLIDE));
        String rels = str(parts.get(RELS));
        assertFalse(slide.indexOf("cn1-src") >= 0, slide);
        // once each: the kept-frame path must not write a frame the model holds a second time
        assertEquals(slide.indexOf("relIds"), slide.lastIndexOf("relIds"), slide);
        assertEquals(slide.indexOf("oleObj "), slide.lastIndexOf("oleObj "), slide);
        String dm = attr(slide, "r:dm=\"");
        String data = str(parts.get(target(rels, dm)));
        String drawingId = attr(data, "relId=\"");
        String drawing = target(rels, drawingId);
        assertTrue(drawing != null && drawing.indexOf("drawing") >= 0, rels + "\n" + data);
        assertTrue(rels.indexOf("Id=\"" + drawingId + "\" Type=\"" + MS + "2007/relationships/diagramDrawing\"")
                >= 0, rels);
        assertTrue(parts.containsKey(target(rels, attr(slide.substring(slide.indexOf("oleObj ")), "r:id=\""))));

        Presentation q = read(saved);
        assertEquals(2, q.getSlides().get(0).elements.size(), String.valueOf(q.getWarnings()));
        assertTrue(q.getSlides().get(0).elements.get(0) instanceof GroupElement);
    }

    @Test
    void aDiagramWithAnEmptyDrawingIsStillKeptOutsideTheModel() throws Exception {
        Map<String, byte[]> parts = unzip(source());
        parts.put("ppt/diagrams/drawing1.xml", utf("<dsp:drawing xmlns:dsp=\"" + MS
                + "drawing/2008/diagram\"><dsp:spTree/></dsp:drawing>"));
        byte[] src = zip(parts);
        Presentation p = read(src);
        assertEquals(1, p.getSlides().get(0).elements.size());
        byte[] saved = PackagePassthrough.carry(src, p.toBytes(Presentation.Format.PPTX));
        String slide = str(unzip(saved).get(SLIDE));
        assertEquals(slide.indexOf("relIds"), slide.lastIndexOf("relIds"), slide);
        assertTrue(slide.indexOf("relIds") > 0, slide);
    }

    @Test
    void anEditedSlideKeepsAPlaceholderDiagramWithNoDrawingOnce() throws Exception {
        Map<String, byte[]> parts = unzip(source());
        parts.remove("ppt/diagrams/drawing1.xml");
        String s = str(parts.get(SLIDE));
        String plain = "name=\"Diagram 1\"/><p:cNvGraphicFramePr/><p:nvPr/>";
        assertTrue(s.indexOf(plain) > 0, s);
        int at = s.indexOf(plain);
        parts.put(SLIDE, utf(s.substring(0, at) + "name=\"Diagram 1\"/><p:cNvGraphicFramePr/>"
                + "<p:nvPr><p:ph idx=\"4294967295\"/></p:nvPr>" + s.substring(at + plain.length())));
        byte[] src = zip(parts);
        Presentation p = read(src);
        int diagrams = 0;
        for (SlideElement e : p.getSlides().get(0).elements) {
            if (e instanceof EmbeddedPartElement && "Diagram 1".equals(e.name)) {
                diagrams++;
            }
        }
        assertEquals(1, diagrams, String.valueOf(p.getSlides().get(0).elements));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        p.writeForCarry(bo);
        List<String> sources = new ArrayList<String>();
        sources.add(p.getSlides().get(0).getSource());
        Map<String, byte[]> out = unzip(PackagePassthrough.carry(src, bo.toByteArray(), null,
                sources, new HashSet<Integer>()));
        String slide = str(out.get(SLIDE));
        assertFalse(slide.indexOf("cn1-src") >= 0, slide);
        assertTrue(slide.indexOf("relIds") > 0, slide);
        assertEquals(slide.indexOf("relIds"), slide.lastIndexOf("relIds"), slide);
        String dm = attr(slide.substring(slide.indexOf("relIds")), "r:dm=\"");
        assertTrue(out.containsKey(target(str(out.get(RELS)), dm)), str(out.get(RELS)));
    }

    @Test
    void anEditedSlideKeepsADiagramWithNoDrawingAndALegacyFrame() throws Exception {
        Map<String, byte[]> parts = unzip(source());
        parts.remove("ppt/diagrams/drawing1.xml");
        String legacy = "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"11\" name=\"Org 1\"/>"
                + "<p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr><p:xfrm><a:off x=\"0\" y=\"0\"/>"
                + "<a:ext cx=\"635000\" cy=\"635000\"/></p:xfrm><a:graphic><a:graphicData uri=\"http://"
                + "schemas.openxmlformats.org/drawingml/2006/compatibility\"><com:legacyDrawing xmlns:com="
                + "\"http://schemas.openxmlformats.org/drawingml/2006/compatibility\" spid=\"_x0000_s2056\"/>"
                + "</a:graphicData></a:graphic></p:graphicFrame>";
        String number = "<p:sp><p:nvSpPr><p:cNvPr id=\"12\" name=\"N\"/><p:cNvSpPr/><p:nvPr>"
                + "<p:ph type=\"sldNum\" idx=\"2\"/></p:nvPr></p:nvSpPr><p:spPr/><p:txBody><a:bodyPr/>"
                + "<a:p><a:fld id=\"{5775C580-996F-4114-9A7A-38CBA10C3DB4}\" type=\"slidenum\"><a:t>1</a:t>"
                + "</a:fld></a:p></p:txBody></p:sp>";
        String s = str(parts.get(SLIDE));
        int at = s.indexOf("</p:spTree>");
        parts.put(SLIDE, utf(s.substring(0, at) + legacy + number + s.substring(at)));
        String r = str(parts.get(RELS));
        int end = r.indexOf("</Relationships>");
        parts.put(RELS, utf(r.substring(0, end) + "<Relationship Id=\"rId30\" Type=\"" + MS
                + "2006/relationships/legacyDrawing\" Target=\"../drawings/legacyDrawing1.vml\"/>"
                + r.substring(end)));
        parts.put("ppt/drawings/legacyDrawing1.vml", utf("<xml><v:shape xmlns:v=\"urn:schemas-"
                + "microsoft-com:vml\" id=\"_x0000_s2056\"/></xml>"));
        String ct = str(parts.get("[Content_Types].xml"));
        int ctEnd = ct.indexOf("</Types>");
        parts.put("[Content_Types].xml", utf(ct.substring(0, ctEnd) + "<Default Extension=\"vml\""
                + " ContentType=\"application/vnd.openxmlformats-officedocument.vmlDrawing\"/>"
                + ct.substring(ctEnd)));
        byte[] src = zip(parts);
        Presentation p = read(src);
        List<SlideElement> els = p.getSlides().get(0).elements;
        // object, legacy frame and the unplaced slide number; the diagram with no drawing
        // stays out of the model and is kept as a frame
        assertEquals(3, els.size(), String.valueOf(p.getWarnings()));
        assertTrue(els.get(1) instanceof EmbeddedPartElement);
        assertEquals(0f, els.get(2).width, 0.001);

        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        p.writeForCarry(bo);
        List<String> sources = new ArrayList<String>();
        sources.add(p.getSlides().get(0).getSource());
        byte[] saved = PackagePassthrough.carry(src, bo.toByteArray(), null, sources,
                new HashSet<Integer>());
        Map<String, byte[]> out = unzip(saved);
        String slide = str(out.get(SLIDE));
        String rels = str(out.get(RELS));
        assertFalse(slide.indexOf("cn1-src") >= 0, slide);
        assertEquals(slide.indexOf("relIds"), slide.lastIndexOf("relIds"), slide);
        assertTrue(slide.indexOf("relIds") > 0, slide);
        assertEquals(slide.indexOf("legacyDrawing "), slide.lastIndexOf("legacyDrawing "), slide);
        assertTrue(slide.indexOf("legacyDrawing ") > 0, slide);
        assertTrue(slide.indexOf("type=\"slidenum\"") > 0, slide);
        // the drawing the legacy frame names comes back with the slide
        assertTrue(rels.indexOf("relationships/legacyDrawing\"") > 0, rels);
        assertTrue(out.containsKey("ppt/drawings/legacyDrawing1.vml")
                || rels.indexOf("legacyDrawing1.vml") > 0, rels);
    }

    private static String target(String rels, String id) {
        int at = rels.indexOf("Id=\"" + id + "\"");
        if (at < 0) {
            return null;
        }
        int end = rels.indexOf("/>", at);
        String t = attr(rels.substring(at, end), "Target=\"");
        if (t.startsWith("/")) {
            return t.substring(1);
        }
        return "ppt/" + t.substring(3);
    }

    private static String attr(String xml, String head) {
        int at = xml.indexOf(head);
        return at < 0 ? null : xml.substring(at + head.length(), xml.indexOf('"', at + head.length()));
    }

    private static byte[] tinyPng() {
        int[] b = {0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0x0d, 0x49, 0x48, 0x44,
            0x52, 0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0, 0x1f, 0x15, 0xc4, 0x89, 0, 0, 0, 0x0d, 0x49,
            0x44, 0x41, 0x54, 0x78, 0x9c, 0x63, 0xf8, 0xcf, 0xc0, 0xf0, 0x1f, 0, 0x05, 0x00, 0x01,
            0xff, 0x89, 0x99, 0x3d, 0x1d, 0, 0, 0, 0, 0x49, 0x45, 0x4e, 0x44, 0xae, 0x42, 0x60, 0x82};
        byte[] out = new byte[b.length];
        for (int i = 0; i < b.length; i++) {
            out[i] = (byte) b[i];
        }
        return out;
    }

    private static Presentation read(byte[] b) throws Exception {
        return Presentation.read(new ByteArrayInputStream(b), Presentation.Format.PPTX);
    }

    private static byte[] utf(String s) throws Exception {
        return s.getBytes("UTF-8");
    }

    private static String str(byte[] b) throws Exception {
        return new String(b, "UTF-8");
    }

    private static Map<String, byte[]> unzip(byte[] b) throws Exception {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                o.write(buf, 0, n);
            }
            m.put(e.getName(), o.toByteArray());
        }
        return m;
    }

    private static byte[] zip(Map<String, byte[]> parts) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(o);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            z.putNextEntry(new ZipEntry(e.getKey()));
            z.write(e.getValue());
            z.closeEntry();
        }
        z.close();
        return o.toByteArray();
    }
}
