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

/// A slide saved through the writer (an edited slide) keeps the markup of its unedited
/// elements, and its fields stay fields.
class PptxEditedSlideTest extends UITestBase {
    private static final String TABLE = "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"4\" name=\"T\"/>"
            + "<p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr><p:xfrm><a:off x=\"0\" y=\"0\"/>"
            + "<a:ext cx=\"914400\" cy=\"370840\"/></p:xfrm><a:graphic><a:graphicData"
            + " uri=\"http://schemas.openxmlformats.org/drawingml/2006/table\"><a:tbl><a:tblPr firstRow=\"1\">"
            + "<a:tableStyleId>{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}</a:tableStyleId></a:tblPr>"
            + "<a:tblGrid><a:gridCol w=\"914400\"/></a:tblGrid><a:tr h=\"370840\"><a:tc><a:txBody>"
            + "<a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang=\"en-US\"/><a:t>x</a:t></a:r></a:p>"
            + "</a:txBody><a:tcPr/></a:tc></a:tr></a:tbl></a:graphicData></a:graphic></p:graphicFrame>";
    private static final String FIELD = "<p:sp><p:nvSpPr><p:cNvPr id=\"5\" name=\"N\">"
            + "<a:hlinkClick r:id=\"rId9\"/></p:cNvPr><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr>"
            + "<p:spPr><a:xfrm><a:off x=\"0\" y=\"914400\"/><a:ext cx=\"914400\" cy=\"370840\"/></a:xfrm>"
            + "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr><p:txBody><a:bodyPr/>"
            + "<a:lstStyle/><a:p><a:fld id=\"{B6F15528-21DE-4FAA-801E-634DDDAF4B2B}\" type=\"slidenum\">"
            + "<a:rPr lang=\"en-US\"/><a:t>1</a:t></a:fld></a:p></p:txBody></p:sp>";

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

    private static String str(byte[] b) throws Exception {
        return new String(b, "UTF-8");
    }

    /// A one-slide deck whose slide holds a styled table and a hyperlinked slide number.
    private static byte[] source() throws Exception {
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, new ArrayList<SlideElement>(), null,
                Transition.DEFAULT, null, false));
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        Map<String, byte[]> parts = unzip(p.toBytes(Presentation.Format.PPTX));
        String s = str(parts.get("ppt/slides/slide1.xml"));
        int at = s.indexOf("</p:grpSpPr>") + 12;
        parts.put("ppt/slides/slide1.xml", (s.substring(0, at) + TABLE + FIELD + s.substring(at))
                .getBytes("UTF-8"));
        String r = str(parts.get("ppt/slides/_rels/slide1.xml.rels"));
        int end = r.indexOf("</Relationships>");
        parts.put("ppt/slides/_rels/slide1.xml.rels", (r.substring(0, end) + "<Relationship Id=\"rId9\""
                + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink\""
                + " Target=\"https://example.com/\" TargetMode=\"External\"/>" + r.substring(end))
                .getBytes("UTF-8"));
        return zip(parts);
    }

    private static Presentation read(byte[] b) throws Exception {
        return Presentation.read(new ByteArrayInputStream(b), Presentation.Format.PPTX);
    }

    @Test
    void anUneditedTableKeepsItsStyleAndAnEditedOneFallsBackToTheModel() throws Exception {
        Presentation p = read(source());
        String out = str(unzip(p.toBytes(Presentation.Format.PPTX)).get("ppt/slides/slide1.xml"));
        assertTrue(out.indexOf("{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}") > 0, out);
        TableElement te = null;
        for (SlideElement e : p.getSlides().get(0).elements) {
            if (e instanceof TableElement) {
                te = (TableElement) e;
            }
        }
        List<SlideElement> edited = new ArrayList<SlideElement>();
        edited.add(new TableElement(te.id, te.table, te.x + 10, te.y, te.width, te.height));
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, edited, null, Transition.DEFAULT, null, false));
        Presentation q = new Presentation(p.width, p.height, slides, Theme.DEFAULT, "t", 10,
                null);
        String moved = str(unzip(q.toBytes(Presentation.Format.PPTX)).get("ppt/slides/slide1.xml"));
        assertFalse(moved.indexOf("tableStyleId") >= 0, moved);
    }

    @Test
    void anEditedShapeKeepsItsThemeColorAndModifiers() throws Exception {
        String clr = "<a:schemeClr val=\"accent1\"><a:lumMod val=\"75000\"/></a:schemeClr>";
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, new ArrayList<SlideElement>(), null,
                Transition.DEFAULT, null, false));
        Presentation base = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        Map<String, byte[]> parts = unzip(base.toBytes(Presentation.Format.PPTX));
        String s = str(parts.get("ppt/slides/slide1.xml"));
        int at = s.indexOf("</p:grpSpPr>") + 12;
        String sp = "<p:sp><p:nvSpPr><p:cNvPr id=\"7\" name=\"Box\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>"
                + "<p:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"914400\" cy=\"914400\"/></a:xfrm>"
                + "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:solidFill>" + clr
                + "</a:solidFill></p:spPr></p:sp>";
        parts.put("ppt/slides/slide1.xml", (s.substring(0, at) + sp + s.substring(at))
                .getBytes("UTF-8"));
        Presentation p = read(zip(parts));
        List<SlideElement> edited = new ArrayList<SlideElement>();
        ShapeElement box = null;
        for (SlideElement e : p.getSlides().get(0).elements) {
            if (e instanceof ShapeElement) {
                box = (ShapeElement) e;
            }
            edited.add(e instanceof ShapeElement ? e.withLocked(true) : e);
        }
        assertTrue(box != null && box.fill.getColorSource() != null);
        // rendered resolved: accent1 darkened, not the placeholder white
        assertTrue(box.fill.color != 0xffffff && box.fill.color != 0);
        assertTrue(box.fill.withAlpha(0.5f).getColorSource() == null, "an edit forgets it");
        List<Slide> out = new ArrayList<Slide>();
        out.add(new Slide("s", null, Fill.NO_FILL, edited, null, Transition.DEFAULT, null, false));
        Presentation q = new Presentation(p.width, p.height, out, p.theme, "t", 10, null);
        String xml = str(unzip(q.toBytes(Presentation.Format.PPTX)).get("ppt/slides/slide1.xml"));
        assertTrue(xml.indexOf("<a:solidFill>" + clr + "</a:solidFill>") >= 0, xml);
    }

    @Test
    void anEditedShapeKeepsItsLineThemeColorAndShapeStyle() throws Exception {
        String clr = "<a:schemeClr val=\"accent2\"><a:shade val=\"50000\"/></a:schemeClr>";
        String style = "<p:style><a:lnRef idx=\"2\"><a:schemeClr val=\"accent1\"></a:schemeClr></a:lnRef>"
                + "<a:fillRef idx=\"1\"><a:schemeClr val=\"accent1\"></a:schemeClr></a:fillRef>"
                + "<a:effectRef idx=\"0\"><a:schemeClr val=\"accent1\"></a:schemeClr></a:effectRef>"
                + "<a:fontRef idx=\"minor\"><a:schemeClr val=\"lt1\"></a:schemeClr></a:fontRef></p:style>";
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, new ArrayList<SlideElement>(), null,
                Transition.DEFAULT, null, false));
        Presentation base = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        Map<String, byte[]> parts = unzip(base.toBytes(Presentation.Format.PPTX));
        String s = str(parts.get("ppt/slides/slide1.xml"));
        int at = s.indexOf("</p:grpSpPr>") + 12;
        String sp = "<p:sp><p:nvSpPr><p:cNvPr id=\"7\" name=\"Box\"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>"
                + "<p:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"914400\" cy=\"914400\"/></a:xfrm>"
                + "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:ln w=\"12700\"><a:solidFill>"
                + clr + "</a:solidFill></a:ln></p:spPr>" + style + "</p:sp>";
        parts.put("ppt/slides/slide1.xml", (s.substring(0, at) + sp + s.substring(at))
                .getBytes("UTF-8"));
        Presentation p = read(zip(parts));
        List<SlideElement> edited = new ArrayList<SlideElement>();
        ShapeElement box = null;
        for (SlideElement e : p.getSlides().get(0).elements) {
            if (e instanceof ShapeElement) {
                box = (ShapeElement) e;
                e = box.withTransform(box.x + 5, box.y, box.width, box.height, 0, false, false);
            }
            edited.add(e);
        }
        assertTrue(box != null && clr.equals(box.line.getColorSource()), String.valueOf(box));
        assertTrue(style.equals(box.getStyleSource()), box.getStyleSource());
        assertTrue(box.line.withDash(LineStyle.DASH).getColorSource() != null);
        assertTrue(new LineStyle(0xff0000, 1).getColorSource() == null);
        assertTrue(box.withStyleSource(null).getStyleSource() == null);
        List<Slide> out = new ArrayList<Slide>();
        out.add(new Slide("s", null, Fill.NO_FILL, edited, null, Transition.DEFAULT, null, false));
        Presentation q = new Presentation(p.width, p.height, out, p.theme, "t", 10, null);
        String xml = str(unzip(q.toBytes(Presentation.Format.PPTX)).get("ppt/slides/slide1.xml"));
        assertTrue(xml.indexOf("<a:solidFill>" + clr + "</a:solidFill>") >= 0, xml);
        assertTrue(xml.indexOf("</p:spPr>" + style) >= 0, xml);
    }

    @Test
    void aShapeLinkSurvivesAnEditAndASave() throws Exception {
        ShapeElement box = new ShapeElement("b", "rect", 10, 10, 100, 50, Fill.solid(0x336699),
                null, null);
        SlideElement linked = box.withLink("https://example.com/x");
        SlideElement moved = ((ShapeElement) linked).withFill(Fill.solid(0x112233));
        assertEquals("https://example.com/x", moved.getLink());
        assertTrue(linked.withLink(null).getLink() == null);
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(moved);
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, els, null, Transition.DEFAULT, null, false));
        Presentation q = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        byte[] bytes = q.toBytes(Presentation.Format.PPTX);
        String xml = str(unzip(bytes).get("ppt/slides/slide1.xml"));
        assertTrue(xml.indexOf("<a:hlinkClick r:id=") > 0, xml);
        Presentation back = read(bytes);
        String got = null;
        for (SlideElement e : back.getSlides().get(0).elements) {
            if (e instanceof ShapeElement) {
                got = e.getLink();
            }
        }
        assertEquals("https://example.com/x", got);
    }

    @Test
    void aFieldStaysAFieldWhenItsShapeIsEdited() throws Exception {
        Presentation p = read(source());
        List<SlideElement> edited = new ArrayList<SlideElement>();
        for (SlideElement e : p.getSlides().get(0).elements) {
            edited.add(e instanceof ShapeElement ? e.withLocked(true) : e);
        }
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, edited, null, Transition.DEFAULT, null, false));
        Presentation q = new Presentation(p.width, p.height, slides, Theme.DEFAULT, "t", 10,
                null);
        String out = str(unzip(q.toBytes(Presentation.Format.PPTX)).get("ppt/slides/slide1.xml"));
        assertTrue(out.indexOf("<a:fld id=\"{B6F15528-21DE-4FAA-801E-634DDDAF4B2B}\" type=\"slidenum\">")
                >= 0, out);
    }

    @Test
    void aSaveOverTheSourcePutsBackAnUneditedElementThatRefersToParts() throws Exception {
        byte[] src = source();
        Presentation p = read(src);
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        p.writeForCarry(bo);
        byte[] written = bo.toByteArray();
        assertTrue(str(unzip(written).get("ppt/slides/slide1.xml")).indexOf("cn1-src") >= 0);
        List<String> sources = new ArrayList<String>();
        sources.add(p.getSlides().get(0).getSource());
        byte[] saved = PackagePassthrough.carry(src, written, null, sources, new HashSet<Integer>());
        Map<String, byte[]> parts = unzip(saved);
        String slide = str(parts.get("ppt/slides/slide1.xml"));
        assertTrue(slide.indexOf("hlinkClick") > 0, slide);
        assertFalse(slide.indexOf("cn1-src") >= 0, slide);
        assertTrue(str(parts.get("ppt/slides/_rels/slide1.xml.rels")).indexOf("https://example.com/") > 0);
        // a carry that cannot pair the slides still takes every mark out
        String unpaired = str(unzip(PackagePassthrough.carry(src, written, null, null,
                new HashSet<Integer>())).get("ppt/slides/slide1.xml"));
        assertFalse(unpaired.indexOf("cn1-src") >= 0, unpaired);
    }

    @Test
    void aPlainWriteHoldsNoSourceMarks() throws Exception {
        Presentation p = read(source());
        for (Map.Entry<String, byte[]> e : unzip(p.toBytes(Presentation.Format.PPTX)).entrySet()) {
            assertFalse(str(e.getValue()).indexOf("cn1-src") >= 0, e.getKey());
        }
        for (Map.Entry<String, byte[]> e : unzip(p.toBytes(Presentation.Format.NATIVE)).entrySet()) {
            assertFalse(str(e.getValue()).indexOf("cn1-src") >= 0, e.getKey());
        }
    }

    /// A deck with notes whose source notes page holds a slide number field the model drops.
    private static byte[] notesSource() throws Exception {
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, new ArrayList<SlideElement>(),
                Decks.text("n", "speak"), Transition.DEFAULT, null, false));
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        Map<String, byte[]> parts = unzip(p.toBytes(Presentation.Format.PPTX));
        String n = str(parts.get("ppt/notesSlides/notesSlide1.xml"));
        int at = n.indexOf("</p:spTree>");
        parts.put("ppt/notesSlides/notesSlide1.xml", (n.substring(0, at) + "<p:sp><p:nvSpPr>"
                + "<p:cNvPr id=\"9\" name=\"Num\"/><p:cNvSpPr/><p:nvPr><p:ph type=\"sldNum\"/>"
                + "</p:nvPr></p:nvSpPr><p:spPr/><p:txBody><a:bodyPr/><a:p><a:fld id=\"{X}\""
                + " type=\"slidenum\"><a:t>1</a:t></a:fld></a:p></p:txBody></p:sp>"
                + n.substring(at)).getBytes("UTF-8"));
        return zip(parts);
    }

    private static String savedNotes(byte[] src, Presentation p) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        p.writeForCarry(bo);
        List<String> sources = new ArrayList<String>();
        sources.add(p.getSlides().get(0).getSource());
        Map<String, byte[]> parts = unzip(PackagePassthrough.carry(src, bo.toByteArray(), null,
                sources, new HashSet<Integer>()));
        return str(parts.get("ppt/notesSlides/notesSlide1.xml"));
    }

    @Test
    void anEditedSlideWithUneditedNotesKeepsItsSourceNotesPage() throws Exception {
        byte[] src = notesSource();
        Presentation p = read(src);
        Slide s = p.getSlides().get(0);
        List<SlideElement> more = new ArrayList<SlideElement>(s.elements);
        more.add(Decks.title("x", "added"));
        Presentation edited = p.withSlide(0, s.withElements(more));
        String notes = savedNotes(src, edited);
        assertTrue(notes.indexOf("type=\"slidenum\"") > 0, notes);
        assertFalse(notes.indexOf("cn1-src") >= 0, notes);
        // notes edited: the page is the model's, never the stale source one
        Presentation renoted = p.withSlide(0, s.withNotes(Decks.text("m", "other")));
        notes = savedNotes(src, renoted);
        assertFalse(notes.indexOf("slidenum") >= 0, notes);
        assertTrue(notes.indexOf("other") > 0, notes);
    }
    @Test
    void customShowsFollowTheirSlidesAndAMacroDeckKeepsItsPresentationSettings() throws Exception {
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("a", null, Fill.NO_FILL, new ArrayList<SlideElement>(), null,
                Transition.DEFAULT, null, false));
        slides.add(new Slide("b", null, Fill.NO_FILL, new ArrayList<SlideElement>(), null,
                Transition.DEFAULT, null, false));
        Presentation made = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        Map<String, byte[]> parts = unzip(made.toBytes(Presentation.Format.PPTX));
        String pres = str(parts.get("ppt/presentation.xml"));
        String rels = str(parts.get("ppt/_rels/presentation.xml.rels"));
        String second = null;
        for (String id : new String[] {"rId1", "rId2", "rId3", "rId4", "rId5", "rId6"}) {
            int at = rels.indexOf("Id=\"" + id + "\"");
            int end = at < 0 ? -1 : rels.indexOf('>', at);
            if (end > 0 && rels.substring(at, end).indexOf("slides/slide2.xml") > 0) {
                second = id;
            }
        }
        assertTrue(second != null, rels);
        String shows = "<p:custShowLst><p:custShow name=\"S\" id=\"0\"><p:sldLst><p:sld r:id=\""
                + second + "\"/></p:sldLst></p:custShow></p:custShowLst>";
        String kinsoku = "<p:kinsoku lang=\"ja-JP\" invalStChars=\"x\" invalEndChars=\"y\"/>";
        int at = pres.indexOf("</p:presentation>");
        parts.put("ppt/presentation.xml", (pres.substring(0, at) + shows + kinsoku + pres.substring(at))
                .getBytes("UTF-8"));
        String ct = str(parts.get("[Content_Types].xml"));
        parts.put("[Content_Types].xml", ct.replace(
                "presentationml.presentation.main+xml",
                "presentationml.presentation.main+xml".replace("presentationml.presentation",
                "ms-powerpoint.presentation.macroEnabled")).getBytes("UTF-8"));
        byte[] src = zip(parts);
        Presentation p = read(src);
        // the first slide deleted: the show now lists the second at its new relationship
        List<Slide> kept = new ArrayList<Slide>();
        kept.add(p.getSlides().get(1));
        Presentation edited = p.withSlides(kept);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        edited.writeForCarry(bo);
        List<String> sources = new ArrayList<String>();
        sources.add(kept.get(0).getSource());
        Map<String, byte[]> saved = unzip(PackagePassthrough.carry(src, bo.toByteArray(), null,
                sources, new HashSet<Integer>()));
        String out = str(saved.get("ppt/presentation.xml"));
        assertTrue(out.indexOf("kinsoku") > 0, out);
        int sld = out.indexOf("<p:sld r:id=\"");
        assertTrue(sld > 0, out);
        String rid = out.substring(sld + 13, out.indexOf('"', sld + 13));
        String outRels = str(saved.get("ppt/_rels/presentation.xml.rels"));
        int r = outRels.indexOf("Id=\"" + rid + "\"");
        assertTrue(r >= 0 && outRels.substring(r, outRels.indexOf('>', r)).indexOf("/slide\"") > 0,
                outRels);
        assertFalse(out.indexOf("<p:sld r:id=\"", sld + 1) > 0, out);
    }
    @Test
    void anEditedSlideKeepsItsActiveXControlsAndDeletedNotesNeverComeBack() throws Exception {
        Map<String, byte[]> parts = unzip(source());
        String s = str(parts.get("ppt/slides/slide1.xml"));
        int at = s.indexOf("</p:spTree>") + 11;
        parts.put("ppt/slides/slide1.xml", (s.substring(0, at) + "<p:controls><p:control"
                + " spid=\"1025\" name=\"Box\" r:id=\"rId20\" imgW=\"10\" imgH=\"10\"/></p:controls>"
                + s.substring(at)).getBytes("UTF-8"));
        String r = str(parts.get("ppt/slides/_rels/slide1.xml.rels"));
        int end = r.indexOf("</Relationships>");
        parts.put("ppt/slides/_rels/slide1.xml.rels", (r.substring(0, end) + "<Relationship"
                + " Id=\"rId20\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006"
                + "/relationships/control\" Target=\"../activeX/activeX1.xml\"/>" + r.substring(end))
                .getBytes("UTF-8"));
        parts.put("ppt/activeX/activeX1.xml", ("<?xml version=\"1.0\"?><ax:ocx"
                + " xmlns:ax=\"http://schemas.microsoft.com/office/2006/activeX\""
                + " ax:classid=\"{8BD21D40-EC42-11CE-9E0D-00AA006002F3}\"/>").getBytes("UTF-8"));
        String ct = str(parts.get("[Content_Types].xml"));
        int t = ct.indexOf("</Types>");
        parts.put("[Content_Types].xml", (ct.substring(0, t) + "<Override"
                + " PartName=\"/ppt/activeX/activeX1.xml\" ContentType=\"application/"
                + "vnd.ms-office.activeX+xml\"/>" + ct.substring(t)).getBytes("UTF-8"));
        byte[] src = zip(parts);
        Presentation p = read(src);
        Slide slide = p.getSlides().get(0);
        List<SlideElement> more = new ArrayList<SlideElement>(slide.elements);
        more.add(Decks.title("x", "added"));
        Presentation edited = p.withSlide(0, slide.withElements(more));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        edited.writeForCarry(bo);
        List<String> sources = new ArrayList<String>();
        sources.add(slide.getSource());
        Map<String, byte[]> saved = unzip(PackagePassthrough.carry(src, bo.toByteArray(), null,
                sources, new HashSet<Integer>()));
        String out = str(saved.get("ppt/slides/slide1.xml"));
        int c = out.indexOf("<p:control ");
        assertTrue(c > 0 && c > out.indexOf("</p:spTree>") && c < out.indexOf("</p:cSld>"), out);
        int idAt = out.indexOf("r:id=\"", c) + 6;
        String rid = out.substring(idAt, out.indexOf('"', idAt));
        String rels = str(saved.get("ppt/slides/_rels/slide1.xml.rels"));
        int rel = rels.indexOf("Id=\"" + rid + "\"");
        assertTrue(rel >= 0, rels);
        String tag = rels.substring(rel, rels.indexOf('>', rel));
        int tt = tag.indexOf("Target=\"/") + 9;
        assertTrue(saved.containsKey(tag.substring(tt, tag.indexOf('"', tt))), tag);

        // notes with text deleted: the source page holds text, so it never comes back
        byte[] noted = notesSource();
        Presentation np = read(noted);
        Slide ns = np.getSlides().get(0);
        Presentation cleared = np.withSlide(0, ns.withNotes(null));
        bo = new ByteArrayOutputStream();
        cleared.writeForCarry(bo);
        sources = new ArrayList<String>();
        sources.add(ns.getSource());
        saved = unzip(PackagePassthrough.carry(noted, bo.toByteArray(), null, sources,
                new HashSet<Integer>()));
        assertFalse(str(saved.get("ppt/slides/_rels/slide1.xml.rels")).indexOf("notesSlide") >= 0);
        for (String name : saved.keySet()) {
            assertFalse(name.startsWith("ppt/notesSlides/notesSlide") && name.endsWith(".xml"),
                    name);
        }
    }
}
