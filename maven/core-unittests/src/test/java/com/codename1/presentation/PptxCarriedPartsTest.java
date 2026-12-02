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

/// Slide custom data and preview-less embedded objects survive a carrying save of an edited
/// deck exactly while the model leaves them alone.
class PptxCarriedPartsTest extends UITestBase {
    private static final String R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";

    // an embedded object whose only preview is a legacy drawing the model does not read
    private static final String OLE = "<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id=\"8\" name=\"O\"/>"
            + "<p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr><p:xfrm><a:off x=\"0\" y=\"0\"/>"
            + "<a:ext cx=\"635000\" cy=\"635000\"/></p:xfrm><a:graphic><a:graphicData uri=\"http://schemas."
            + "openxmlformats.org/presentationml/2006/ole\"><p:oleObj spid=\"_x0000_s1025\" progId=\"Package\""
            + " r:id=\"rId24\"><p:embed/></p:oleObj></a:graphicData></a:graphic></p:graphicFrame>";

    /// A deck of `count` titled slides; the first also holds `extra` at the end of its shape
    /// tree and `after` right after it, with relationship `rel`, parts `more` and `types`.
    private static byte[] source(int count, String extra, String after, String rel,
            Map<String, byte[]> more, String types) throws Exception {
        List<Slide> slides = new ArrayList<Slide>();
        for (int i = 0; i < count; i++) {
            List<SlideElement> els = new ArrayList<SlideElement>();
            els.add(Decks.title("t" + i, "slide" + i));
            slides.add(new Slide("s" + i, null, Fill.NO_FILL, els, null, Transition.DEFAULT, null,
                    false));
        }
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        Map<String, byte[]> parts = unzip(p.toBytes(Presentation.Format.PPTX));
        String s = str(parts.get("ppt/slides/slide1.xml"));
        int at = s.indexOf("</p:spTree>");
        parts.put("ppt/slides/slide1.xml", utf(s.substring(0, at) + extra + "</p:spTree>" + after
                + s.substring(at + 11)));
        String r = str(parts.get("ppt/slides/_rels/slide1.xml.rels"));
        int end = r.indexOf("</Relationships>");
        parts.put("ppt/slides/_rels/slide1.xml.rels", utf(r.substring(0, end) + rel + r.substring(end)));
        parts.putAll(more);
        String ct = str(parts.get("[Content_Types].xml"));
        int t = ct.indexOf("</Types>");
        parts.put("[Content_Types].xml", utf(ct.substring(0, t) + types + ct.substring(t)));
        return zip(parts);
    }

    private static byte[] tagged() throws Exception {
        Map<String, byte[]> more = new LinkedHashMap<String, byte[]>();
        more.put("ppt/tags/tag1.xml", utf("<p:tagLst xmlns:p=\"http://schemas.openxmlformats.org/"
                + "presentationml/2006/main\"><p:tag name=\"KEY\" val=\"kept\"/></p:tagLst>"));
        return source(1, "", "<p:custDataLst><p:tags r:id=\"rId30\"/></p:custDataLst>",
                "<Relationship Id=\"rId30\" Type=\"" + R + "tags\" Target=\"../tags/tag1.xml\"/>", more,
                "<Override PartName=\"/ppt/tags/tag1.xml\" ContentType=\"application/vnd.openxmlformats-"
                + "officedocument.presentationml.tags+xml\"/>");
    }

    private static byte[] embedded(int count) throws Exception {
        Map<String, byte[]> more = new LinkedHashMap<String, byte[]>();
        more.put("ppt/embeddings/o1.bin", new byte[] {1, 2, 3});
        return source(count, OLE, "", "<Relationship Id=\"rId24\" Type=\"" + R + "package\""
                + " Target=\"../embeddings/o1.bin\"/>", more, "<Override PartName=\"/ppt/embeddings/"
                + "o1.bin\" ContentType=\"application/vnd.openxmlformats-officedocument.oleObject\"/>");
    }

    /// `edited` saved over `src` the way the editor saves, every slide counted as edited.
    private static Map<String, byte[]> save(byte[] src, Presentation edited) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        edited.writeForCarry(bo);
        List<String> sources = new ArrayList<String>();
        for (Slide s : edited.getSlides()) {
            sources.add(s.getSource());
        }
        return unzip(PackagePassthrough.carry(src, bo.toByteArray(), null, sources,
                new HashSet<Integer>()));
    }

    private static Slide withAddedTitle(Presentation p, int index) {
        Slide slide = p.getSlides().get(index);
        List<SlideElement> more = new ArrayList<SlideElement>(slide.elements);
        more.add(Decks.title("x" + index, "added"));
        return slide.withElements(more);
    }

    @Test
    void anEditedSlideKeepsItsTagsAndANewSlideGetsNone() throws Exception {
        byte[] src = tagged();
        Presentation p = read(src);
        List<SlideElement> none = new ArrayList<SlideElement>();
        none.add(Decks.title("n", "fresh"));
        Presentation edited = p.withSlide(0, withAddedTitle(p, 0)).insert(1, new Slide("n", null,
                Fill.NO_FILL, none, null, Transition.DEFAULT, null, false));
        Map<String, byte[]> saved = save(src, edited);
        String out = str(saved.get("ppt/slides/slide1.xml"));
        int c = out.indexOf("<p:custDataLst");
        assertTrue(c > out.indexOf("</p:spTree>") && c < out.indexOf("</p:cSld>"), out);
        assertTrue(out.indexOf("added") > 0, out);
        String rid = attr(out.substring(c), "r:id=\"");
        String target = target(str(saved.get("ppt/slides/_rels/slide1.xml.rels")), rid);
        assertTrue(target != null && str(saved.get(target)).indexOf("kept") > 0, target);
        String added = str(saved.get("ppt/slides/slide2.xml"));
        assertTrue(added.indexOf("fresh") > 0, added);
        assertFalse(added.indexOf("custDataLst") >= 0, added);
    }

    @Test
    void aPreviewLessObjectIsKeptOnceWhileUneditedAndStaysDeleted() throws Exception {
        byte[] src = embedded(1);
        Presentation p = read(src);
        List<SlideElement> els = p.getSlides().get(0).elements;
        assertEquals(2, els.size(), String.valueOf(p.getWarnings()));
        assertTrue(els.get(1) instanceof EmbeddedPartElement);

        Map<String, byte[]> saved = save(src, p.withSlide(0, withAddedTitle(p, 0)));
        String out = str(saved.get("ppt/slides/slide1.xml"));
        assertTrue(out.indexOf("oleObj ") > 0, out);
        assertEquals(out.indexOf("oleObj "), out.lastIndexOf("oleObj "), out);
        String rid = attr(out.substring(out.indexOf("oleObj ")), "r:id=\"");
        assertTrue(saved.containsKey(target(str(saved.get("ppt/slides/_rels/slide1.xml.rels")), rid)));

        List<SlideElement> without = new ArrayList<SlideElement>();
        without.add(els.get(0));
        without.add(Decks.title("x", "added"));
        Presentation deleted = p.withSlide(0, p.getSlides().get(0).withElements(without));
        out = str(save(src, deleted).get("ppt/slides/slide1.xml"));
        assertTrue(out.indexOf("added") > 0, out);
        assertFalse(out.indexOf("oleObj") >= 0, out);
    }

    @Test
    void aKeptObjectFollowsItsSlideWhenReordered() throws Exception {
        byte[] src = embedded(2);
        Presentation p = read(src);
        List<Slide> swapped = new ArrayList<Slide>();
        swapped.add(withAddedTitle(p, 1));
        swapped.add(withAddedTitle(p, 0));
        Presentation q = read(zip(save(src, p.withSlides(swapped))));
        Slide first = q.getSlides().get(0);
        Slide second = q.getSlides().get(1);
        assertFalse(hasEmbedded(first), String.valueOf(first.elements));
        assertTrue(hasEmbedded(second), String.valueOf(second.elements));
        assertTrue(text(second).indexOf("slide0") >= 0, text(second));
        assertTrue(text(first).indexOf("slide1") >= 0, text(first));
    }

    @Test
    void aSourceMasterWithoutAnIdIsStillCarriedAndNumbered() throws Exception {
        Map<String, byte[]> parts = unzip(source(1, "", "", "", new LinkedHashMap<String, byte[]>(), ""));
        String pres = str(parts.get("ppt/presentation.xml"));
        String with = "<p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/>";
        assertTrue(pres.indexOf(with) > 0, pres);
        parts.put("ppt/presentation.xml", utf(pres.substring(0, pres.indexOf(with))
                + "<p:sldMasterId r:id=\"rId1\"/>" + pres.substring(pres.indexOf(with) + with.length())));
        byte[] src = zip(parts);
        Presentation p = read(src);
        String out = str(save(src, p.withSlide(0, withAddedTitle(p, 0))).get("ppt/presentation.xml"));
        int carried = out.indexOf("r:id=\"rIdCn1M1\"");
        assertTrue(carried > 0, out);
        String id = attr(out.substring(out.lastIndexOf("<p:sldMasterId ", carried)), "id=\"");
        String own = attr(out.substring(out.indexOf("<p:sldMasterId ")), "id=\"");
        assertTrue(Long.parseLong(id) > 2147483648L && !id.equals(own), out);
        assertFalse(out.indexOf("cn1-missing") >= 0, out);
    }

    @Test
    void anEditedSlideKeepsItsThemeOverride() throws Exception {
        Map<String, byte[]> more = new LinkedHashMap<String, byte[]>();
        more.put("ppt/theme/themeOverride1.xml", utf("<a:themeOverride xmlns:a=\"http://schemas."
                + "openxmlformats.org/drawingml/2006/main\"><a:clrScheme name=\"over\"/></a:themeOverride>"));
        byte[] src = source(1, "", "", "<Relationship Id=\"rId31\" Type=\"" + R + "themeOverride\""
                + " Target=\"../theme/themeOverride1.xml\"/>", more, "<Override PartName=\"/ppt/theme/"
                + "themeOverride1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument."
                + "themeOverride+xml\"/>");
        Presentation p = read(src);
        Map<String, byte[]> saved = save(src, p.withSlide(0, withAddedTitle(p, 0)));
        String rels = str(saved.get("ppt/slides/_rels/slide1.xml.rels"));
        int at = rels.indexOf("/themeOverride\"");
        assertTrue(at > 0, rels);
        String id = attr(rels.substring(rels.lastIndexOf("<Relationship ", at)), "Id=\"");
        assertTrue(str(saved.get(target(rels, id))).indexOf("over") > 0, rels);
        assertTrue(str(saved.get("[Content_Types].xml")).indexOf("themeOverride+xml") > 0);
    }

    @Test
    void lineJoinsAndEndSizesRoundTripAndAnInvisibleOutlineKeepsThem() throws Exception {
        LineStyle line = new LineStyle(0x112233, 2).withArrows(LineStyle.ARROW_NONE,
                LineStyle.ARROW_TRIANGLE).withJoin(LineStyle.JOIN_MITER, 8)
                .withEnds(LineStyle.SIZE_SMALL, null, LineStyle.SIZE_LARGE, LineStyle.SIZE_MEDIUM);
        LineStyle hidden = new LineStyle(0, 0.75f, LineStyle.SOLID, 0, LineStyle.ARROW_NONE,
                LineStyle.ARROW_NONE).withJoin(LineStyle.JOIN_BEVEL, 0).withEnds(null, null, null,
                null);
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(Decks.title("a", "a").withLine(line));
        els.add(Decks.title("b", "b").withLine(hidden));
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, els, null, Transition.DEFAULT, null, false));
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        byte[] b = p.toBytes(Presentation.Format.PPTX);
        String xml = str(unzip(b).get("ppt/slides/slide1.xml"));
        assertTrue(xml.indexOf("<a:miter lim=\"800000\"/><a:headEnd type=\"none\" w=\"sm\"/>"
                + "<a:tailEnd type=\"triangle\" w=\"lg\" len=\"med\"/>") > 0, xml);
        assertTrue(xml.indexOf("<a:ln w=\"9525\"><a:noFill/><a:bevel/><a:headEnd/><a:tailEnd/>"
                + "</a:ln>") > 0, xml);
        List<SlideElement> back = read(b).getSlides().get(0).elements;
        LineStyle l = ((ShapeElement) back.get(0)).line;
        assertEquals(LineStyle.JOIN_MITER, l.getJoin());
        assertEquals(8f, l.getMiterLimit(), 0.001);
        assertEquals(LineStyle.SIZE_SMALL, l.getHeadWidth());
        assertEquals(null, l.getHeadLength());
        assertEquals(LineStyle.SIZE_LARGE, l.getTailWidth());
        assertEquals(LineStyle.ARROW_TRIANGLE, l.tail);
        LineStyle h = ((ShapeElement) back.get(1)).line;
        assertFalse(h.isVisible());
        assertEquals(LineStyle.JOIN_BEVEL, h.getJoin());
        assertTrue(h.hasEnds());
        // a style without them writes neither
        String plain = str(unzip(read(b).withSlide(0, slides.get(0).withElements(
                java.util.Collections.<SlideElement>singletonList(Decks.title("c", "c")
                .withLine(new LineStyle(0, 1))))).toBytes(Presentation.Format.PPTX))
                .get("ppt/slides/slide1.xml"));
        assertFalse(plain.indexOf("headEnd") >= 0 || plain.indexOf("miter") >= 0, plain);
    }

    private static boolean hasEmbedded(Slide s) {
        for (SlideElement e : s.elements) {
            if (e instanceof EmbeddedPartElement) {
                return true;
            }
        }
        return false;
    }

    private static String text(Slide s) {
        StringBuilder b = new StringBuilder();
        for (SlideElement e : s.elements) {
            if (e instanceof ShapeElement) {
                b.append(((ShapeElement) e).plainText()).append(' ');
            }
        }
        return b.toString();
    }

    private static String target(String rels, String id) {
        int at = id == null ? -1 : rels.indexOf("Id=\"" + id + "\"");
        if (at < 0) {
            return null;
        }
        String t = attr(rels.substring(at, rels.indexOf('>', at)), "Target=\"");
        if (t.startsWith("/")) {
            return t.substring(1);
        }
        return t.startsWith("../") ? "ppt/" + t.substring(3) : "ppt/slides/" + t;
    }

    private static String attr(String xml, String head) {
        int at = xml.indexOf(head);
        return at < 0 ? null : xml.substring(at + head.length(), xml.indexOf('"', at + head.length()));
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
