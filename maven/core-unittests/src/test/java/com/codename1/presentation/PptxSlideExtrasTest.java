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

/// What a slide carries beside its shapes: its transition markup, links that jump to another
/// slide, its comments and the deck's change history.
class PptxSlideExtrasTest extends UITestBase {
    private static final String TRANSITION = "<p:transition spd=\"slow\" advTm=\"3000\">"
            + "<p:randomBar dir=\"vert\"/><p:sndAc><p:stSnd><p:snd r:embed=\"\" name=\"x.wav\"/>"
            + "</p:stSnd></p:sndAc></p:transition>";
    private static final String NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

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

    private static void insert(Map<String, byte[]> parts, String part, String before, String add)
            throws Exception {
        String s = str(parts.get(part));
        int at = s.indexOf(before);
        parts.put(part, (s.substring(0, at) + add + s.substring(at)).getBytes("UTF-8"));
    }

    /// Two slides; the first has a transition PowerPoint names and the model does not, a
    /// run jumping to the second slide and a comment, and the deck keeps a change history.
    private static byte[] source() throws Exception {
        List<Slide> slides = new ArrayList<Slide>();
        List<SlideElement> one = new ArrayList<SlideElement>();
        one.add(Decks.title("a", "first"));
        slides.add(new Slide("s1", null, Fill.NO_FILL, one, null, Transition.DEFAULT, null, false));
        slides.add(new Slide("s2", null, Fill.NO_FILL, new ArrayList<SlideElement>(), null,
                Transition.DEFAULT, null, false));
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        Map<String, byte[]> parts = unzip(p.toBytes(Presentation.Format.PPTX));
        String s1 = "ppt/slides/slide1.xml";
        String s = str(parts.get(s1));
        int run = s.indexOf("<a:t>first</a:t>");
        int rpr = s.lastIndexOf("</a:rPr>", run);
        parts.put(s1, (s.substring(0, rpr) + "<a:hlinkClick r:id=\"rId77\""
                + " action=\"ppaction://hlinksldjump\"/>" + s.substring(rpr)).getBytes("UTF-8"));
        insert(parts, s1, "</p:sld>", TRANSITION);
        String rels = "ppt/slides/_rels/slide1.xml.rels";
        insert(parts, rels, "</Relationships>", "<Relationship Id=\"rId77\" Type=\"" + NS_R
                + "/slide\" Target=\"slide2.xml\"/><Relationship Id=\"rId78\" Type=\"" + NS_R
                + "/comments\" Target=\"../comments/comment1.xml\"/>");
        parts.put("ppt/comments/comment1.xml", ("<?xml version=\"1.0\"?><p:cmLst xmlns:p=\""
                + "http://schemas.openxmlformats.org/presentationml/2006/main\"><p:cm authorId=\"0\""
                + " idx=\"1\"><p:pos x=\"10\" y=\"10\"/><p:text>Check this</p:text></p:cm>"
                + "</p:cmLst>").getBytes("UTF-8"));
        parts.put("ppt/commentAuthors.xml", ("<?xml version=\"1.0\"?><p:cmAuthorLst xmlns:p=\""
                + "http://schemas.openxmlformats.org/presentationml/2006/main\"><p:cmAuthor id=\"0\""
                + " name=\"Reviewer\" initials=\"R\" lastIdx=\"1\" clrIdx=\"0\"/></p:cmAuthorLst>")
                .getBytes("UTF-8"));
        parts.put("ppt/changesInfos/changesInfo1.xml", ("<?xml version=\"1.0\"?><pc:chgInfo"
                + " xmlns:pc=\"http://schemas.microsoft.com/office/powerpoint/2013/main/command\"/>")
                .getBytes("UTF-8"));
        insert(parts, "ppt/_rels/presentation.xml.rels", "</Relationships>",
                "<Relationship Id=\"rId90\" Type=\"" + NS_R + "/commentAuthors\""
                + " Target=\"commentAuthors.xml\"/><Relationship Id=\"rId91\" Type=\"http://"
                + "schemas.microsoft.com/office/2016/11/relationships/changesInfo\""
                + " Target=\"changesInfos/changesInfo1.xml\"/>");
        insert(parts, "[Content_Types].xml", "</Types>", "<Override PartName=\"/ppt/comments/"
                + "comment1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument."
                + "presentationml.comments+xml\"/><Override PartName=\"/ppt/commentAuthors.xml\""
                + " ContentType=\"application/vnd.openxmlformats-officedocument.presentationml."
                + "commentAuthors+xml\"/><Override PartName=\"/ppt/changesInfos/changesInfo1.xml\""
                + " ContentType=\"application/vnd.ms-powerpoint.changesinfo+xml\"/>");
        return zip(parts);
    }

    private static Presentation read(byte[] b) throws Exception {
        return Presentation.read(new ByteArrayInputStream(b), Presentation.Format.PPTX);
    }

    private static Map<String, byte[]> carry(byte[] src, Presentation p, List<String> sources)
            throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        p.writeForCarry(bo);
        return unzip(PackagePassthrough.carry(src, bo.toByteArray(), null, sources,
                new HashSet<Integer>()));
    }

    @Test
    void anUneditedTransitionIsWrittenAsReadAndAnEditedOneFromTheModel() throws Exception {
        Presentation p = read(source());
        Transition t = p.getSlides().get(0).transition;
        assertEquals(3000, t.advanceAfter);
        String out = str(unzip(p.toBytes(Presentation.Format.PPTX)).get("ppt/slides/slide1.xml"));
        assertTrue(out.indexOf("<p:randomBar dir=\"vert\"/>") > 0, out);
        assertTrue(out.indexOf("name=\"x.wav\"") > 0, out);
        Presentation q = p.withSlide(0, p.getSlides().get(0).withTransition(t.withAdvanceAfter(5000)));
        String edited = str(unzip(q.toBytes(Presentation.Format.PPTX)).get("ppt/slides/slide1.xml"));
        assertFalse(edited.indexOf("randomBar") >= 0, edited);
        assertTrue(edited.indexOf("advTm=\"5000\"") > 0, edited);
    }

    @Test
    void aLinkToAnotherSlideFollowsThatSlide() throws Exception {
        Presentation p = read(source());
        String out = str(unzip(p.toBytes(Presentation.Format.PPTX)).get("ppt/slides/slide1.xml"));
        assertTrue(out.indexOf("action=\"ppaction://hlinksldjump\"") > 0, out);
        // the slides swapped: the link still names the slide it named, now the first
        List<Slide> swapped = new ArrayList<Slide>();
        swapped.add(p.getSlides().get(1));
        swapped.add(p.getSlides().get(0));
        Presentation q = new Presentation(p.width, p.height, swapped, Theme.DEFAULT, "t", 10, null);
        Map<String, byte[]> parts = unzip(q.toBytes(Presentation.Format.PPTX));
        String rels = str(parts.get("ppt/slides/_rels/slide2.xml.rels"));
        assertTrue(rels.indexOf("relationships/slide\" Target=\"slide1.xml\"") > 0, rels);
        // a link to a slide that was deleted is dropped
        List<Slide> alone = new ArrayList<Slide>();
        alone.add(p.getSlides().get(0));
        Presentation r = new Presentation(p.width, p.height, alone, Theme.DEFAULT, "t", 10, null);
        String lone = str(unzip(r.toBytes(Presentation.Format.PPTX)).get("ppt/slides/slide1.xml"));
        assertFalse(lone.indexOf("hlinkClick") >= 0, lone);
    }

    @Test
    void anEditedSlideKeepsItsCommentsAndTheDeckItsChangeHistory() throws Exception {
        byte[] src = source();
        Presentation p = read(src);
        Slide slide = p.getSlides().get(0);
        List<SlideElement> more = new ArrayList<SlideElement>(slide.elements);
        more.add(Decks.title("x", "added"));
        List<String> sources = new ArrayList<String>();
        sources.add(slide.getSource());
        sources.add(p.getSlides().get(1).getSource());
        Map<String, byte[]> saved = carry(src, p.withSlide(0, slide.withElements(more)), sources);
        String rels = str(saved.get("ppt/slides/_rels/slide1.xml.rels"));
        int at = rels.indexOf("relationships/comments\" Target=\"/");
        assertTrue(at > 0, rels);
        String target = rels.substring(at + 33, rels.indexOf('"', at + 33));
        assertTrue(str(saved.get(target)).indexOf("Check this") > 0);
        assertTrue(str(saved.get("[Content_Types].xml")).indexOf("/" + target) > 0);
        assertFalse(str(saved.get("ppt/slides/_rels/slide2.xml.rels")).indexOf("/comments") >= 0);
        boolean authors = false;
        boolean history = false;
        for (Map.Entry<String, byte[]> e : saved.entrySet()) {
            authors |= str(e.getValue()).indexOf("name=\"Reviewer\"") > 0;
            history |= str(e.getValue()).indexOf("<pc:chgInfo") > 0;
        }
        assertTrue(authors && history);
    }

    /// Three slides; the first jumps to the third, the second has a comment.
    private static Map<String, byte[]> three() throws Exception {
        List<Slide> slides = new ArrayList<Slide>();
        for (int i = 1; i <= 3; i++) {
            List<SlideElement> els = new ArrayList<SlideElement>();
            els.add(Decks.title("a" + i, "text" + i));
            slides.add(new Slide("s" + i, null, Fill.NO_FILL, els, null, Transition.DEFAULT, null,
                    false));
        }
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "t", 10, null);
        Map<String, byte[]> parts = unzip(p.toBytes(Presentation.Format.PPTX));
        String s1 = "ppt/slides/slide1.xml";
        String s = str(parts.get(s1));
        int rpr = s.lastIndexOf("</a:rPr>", s.indexOf("<a:t>text1</a:t>"));
        parts.put(s1, (s.substring(0, rpr) + "<a:hlinkClick r:id=\"rId77\""
                + " action=\"ppaction://hlinksldjump\"/>" + s.substring(rpr)).getBytes("UTF-8"));
        insert(parts, "ppt/slides/_rels/slide1.xml.rels", "</Relationships>",
                "<Relationship Id=\"rId77\" Type=\"" + NS_R + "/slide\" Target=\"slide3.xml\"/>");
        insert(parts, "ppt/slides/_rels/slide2.xml.rels", "</Relationships>",
                "<Relationship Id=\"rId78\" Type=\"" + NS_R
                + "/comments\" Target=\"../comments/comment1.xml\"/>");
        parts.put("ppt/comments/comment1.xml", ("<?xml version=\"1.0\"?><p:cmLst xmlns:p=\""
                + "http://schemas.openxmlformats.org/presentationml/2006/main\"><p:cm authorId=\"0\""
                + " idx=\"1\"><p:pos x=\"10\" y=\"10\"/><p:text>On two</p:text></p:cm>"
                + "</p:cmLst>").getBytes("UTF-8"));
        parts.put("ppt/commentAuthors.xml", ("<?xml version=\"1.0\"?><p:cmAuthorLst xmlns:p=\""
                + "http://schemas.openxmlformats.org/presentationml/2006/main\"><p:cmAuthor id=\"0\""
                + " name=\"Reviewer\" initials=\"R\" lastIdx=\"1\" clrIdx=\"0\"/></p:cmAuthorLst>")
                .getBytes("UTF-8"));
        insert(parts, "ppt/_rels/presentation.xml.rels", "</Relationships>",
                "<Relationship Id=\"rId90\" Type=\"" + NS_R + "/commentAuthors\""
                + " Target=\"commentAuthors.xml\"/>");
        insert(parts, "[Content_Types].xml", "</Types>", "<Override PartName=\"/ppt/comments/"
                + "comment1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument."
                + "presentationml.comments+xml\"/><Override PartName=\"/ppt/commentAuthors.xml\""
                + " ContentType=\"application/vnd.openxmlformats-officedocument.presentationml."
                + "commentAuthors+xml\"/>");
        return parts;
    }

    @Test
    void aJumpPastAnUnreadableSlideStillReachesItsOwnSlide() throws Exception {
        Map<String, byte[]> parts = three();
        parts.put("ppt/slides/slide2.xml", "<p:sld><broken".getBytes("UTF-8"));
        Presentation p = read(zip(parts));
        assertEquals(2, p.getSlides().size());
        assertEquals("ppt/slides/slide3.xml", p.getSlides().get(1).getSource());
        Map<String, byte[]> out = unzip(p.toBytes(Presentation.Format.PPTX));
        String rels = str(out.get("ppt/slides/_rels/slide1.xml.rels"));
        // the third source slide is the second written one
        assertTrue(rels.indexOf("relationships/slide\" Target=\"slide2.xml\"") > 0, rels);
        // a new slide never takes an id a read slide holds
        Slide added = new Slide(p.newId('s'), null, Fill.NO_FILL, new ArrayList<SlideElement>(),
                null, Transition.DEFAULT, null, false);
        for (Slide sl : p.getSlides()) {
            assertFalse(sl.id.equals(added.id), added.id);
        }
    }

    @Test
    void commentsFollowTheirSourceSlideThroughDeleteAndDuplicate() throws Exception {
        byte[] src = zip(three());
        Presentation p = read(src);
        Slide two = p.getSlides().get(1);
        List<Slide> now = new ArrayList<Slide>();
        now.add(two.withElements(new ArrayList<SlideElement>()));
        now.add(p.getSlides().get(2));
        now.add(two.withId("s99"));
        Presentation q = new Presentation(p.width, p.height, now, p.theme, "t", 100, null);
        List<String> sources = new ArrayList<String>();
        for (Slide sl : now) {
            sources.add(sl.getSource());
        }
        Map<String, byte[]> saved = carry(src, q, sources);
        int with = 0;
        for (int i = 1; i <= 3; i++) {
            String r = str(saved.get("ppt/slides/_rels/slide" + i + ".xml.rels"));
            if (r.indexOf("/comments\"") > 0) {
                with++;
                assertEquals(1, i, r);
            }
        }
        assertEquals(1, with);
    }
}
