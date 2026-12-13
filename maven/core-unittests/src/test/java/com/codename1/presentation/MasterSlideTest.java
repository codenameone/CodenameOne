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

import com.codename1.junit.UITestBase;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The slide master: kept by the model and the formats, and followed by the layouts, which the
/// slides follow in turn (slide, then layout, then master).
class MasterSlideTest extends UITestBase {

    private static ShapeElement ph(String id, String role, float x, float y, float w, float h) {
        return new ShapeElement(id, role, "rect", x, y, w, h, 0, false, false, Fill.NO_FILL,
                LineStyle.NONE, null, role, null);
    }

    private static Slide layout(String id, String name, int bg, float titleY) {
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(ph("t" + id, ShapeElement.TITLE, 40, titleY, 880, 80));
        return new Slide(id, name, Fill.solid(bg), els, null, null, null, false);
    }

    private static Slide master(int bg, float titleY) {
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(new ShapeElement("logo", "Logo", "rect", 900, 500, 40, 20, 0, false, false,
                Fill.solid(0xffcc3333), LineStyle.NONE, null, null, null));
        els.add(ph("mt", ShapeElement.TITLE, 40, titleY, 880, 80));
        return new Slide("m", "Office Theme", Fill.solid(bg), els, null, null, null, false);
    }

    private static int art(Slide s) {
        int n = 0;
        for (SlideElement e : s.elements) {
            n += e.id.startsWith(SlideLayouts.ART) ? 1 : 0;
        }
        return n;
    }

    private static Presentation deck() {
        Presentation p = new Presentation().withSlides(Arrays.asList(
                new Slide("s1").withElements(Arrays.<SlideElement>asList(
                        ph("e1", ShapeElement.TITLE, 0, 0, 10, 10))),
                new Slide("s2"))).withNextId(100);
        p = p.withLayouts(Arrays.asList(layout("l1", "Title", 0xffffffff, 40),
                layout("l2", "Dark", 0xff000000, 200)));
        p = p.withLayoutApplied(0, "Title");
        return p.withMasterChanged(master(0xffffffff, 40));
    }

    @Test
    void layoutsAndSlidesTakeTheMastersArtwork() {
        Presentation p = deck();
        assertEquals("Office Theme", p.getMaster().layout);
        assertEquals(1, art(p.getLayout("Title")));
        assertEquals(1, art(p.getLayout("Dark")));
        // the slide sees the master's artwork through its layout
        assertEquals(1, art(p.slides.get(0)));
        assertNull(p.slides.get(1).layout);
        assertEquals(0, art(p.slides.get(1)));
        // attaching the master moved nothing
        assertEquals(200f, p.getLayout("Dark").find("tl2").y);
    }

    @Test
    void aMasterChangeReachesLayoutsAndThroughThemTheSlides() {
        Presentation p = deck();
        Presentation q = p.withMasterChanged(master(0xff0000ff, 60));
        // the layout that kept the master's frame and background follows it
        assertEquals(60f, q.getLayout("Title").find("tl1").y);
        assertEquals(Fill.solid(0xff0000ff), q.getLayout("Title").background);
        // the one that set its own keeps them
        assertEquals(200f, q.getLayout("Dark").find("tl2").y);
        assertEquals(Fill.solid(0xff000000), q.getLayout("Dark").background);
        // the slide on the changed layout follows it
        assertEquals(60f, q.slides.get(0).find("e1").y);
        assertEquals(Fill.solid(0xff0000ff), q.slides.get(0).background);
        assertEquals(1, art(q.slides.get(0)));
        assertEquals(1, art(q.getLayout("Title")));
    }

    @Test
    void theMasterSurvivesTheNativeFormat() throws IOException {
        Presentation p = deck();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.write(out, Presentation.Format.NATIVE);
        Presentation back = Presentation.read(new ByteArrayInputStream(out.toByteArray()),
                Presentation.Format.NATIVE);
        assertEquals(p.getMaster(), back.getMaster());
        assertEquals(p, back);
        assertNotNull(back.withTitle("x").getMaster());
    }

    @Test
    void theMasterSurvivesPptx() throws IOException {
        Presentation p = deck();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.write(out, Presentation.Format.PPTX);
        Presentation back = Presentation.read(new ByteArrayInputStream(out.toByteArray()),
                Presentation.Format.PPTX);
        Slide m = back.getMaster();
        assertNotNull(m);
        assertEquals("Office Theme", m.layout);
        assertEquals(0xffffff, m.background.color & 0xffffff);
        int logos = 0;
        float titleY = -1;
        for (SlideElement e : m.elements) {
            String role = SlideLayouts.roleOf(e);
            if (role == null) {
                logos++;
            } else if (ShapeElement.TITLE.equals(role)) {
                titleY = e.y;
            }
        }
        assertEquals(1, logos);
        assertEquals(40f, titleY, 0.01f);
        // the master's artwork is written once, on the master, and comes back once per layout
        // and per slide
        Slide l = back.getLayout("Dark");
        assertNotNull(l);
        assertEquals(1, art(l));
        assertEquals("Title", back.slides.get(0).layout);
        assertEquals(1, art(back.slides.get(0)));
        // and a master change still reaches the read deck's slides
        Presentation q = back.withMasterChanged(m.withBackground(Fill.solid(0xff112233)));
        assertEquals(0x112233, q.getLayout("Title").background.color & 0xffffff);
        assertEquals(0x112233, q.slides.get(0).background.color & 0xffffff);
    }

    @Test
    void reSavingAReadDeckKeepsEachSlidesLayoutAndTheMaster() throws IOException {
        Presentation p = deck();
        Presentation back = p;
        for (int round = 0; round < 2; round++) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            back.write(out, Presentation.Format.PPTX);
            back = Presentation.read(new ByteArrayInputStream(out.toByteArray()),
                    Presentation.Format.PPTX);
        }
        assertEquals("Title", back.slides.get(0).layout);
        assertEquals(1, art(back.slides.get(0)));
        StringBuilder names = new StringBuilder();
        for (Slide l : back.getLayouts()) {
            names.append(l.layout).append(':').append(l.elements.size()).append(' ');
        }
        assertEquals(2, back.getLayouts().size(), names.toString());
        assertNotNull(back.getMaster());
        assertEquals(1, art(back.getLayout("Title")));
        assertEquals(200f, back.getLayout("Dark").find(titleId(back.getLayout("Dark"))).y, 0.01f);
    }

    private static String titleId(Slide l) {
        for (SlideElement e : l.elements) {
            if (ShapeElement.TITLE.equals(SlideLayouts.roleOf(e))) {
                return e.id;
            }
        }
        return null;
    }

    private static ShapeElement styledPh(String id, String role, float y, String text,
            com.codename1.wordprocessing.TextStyle style) {
        return new ShapeElement(id, role, "rect", 40, y, 880, 80, 0, false, false, Fill.NO_FILL,
                LineStyle.NONE, TextFrame.of(id, text, style, null), role, null);
    }

    private static com.codename1.wordprocessing.TextStyle firstRun(Slide s, String role) {
        for (SlideElement e : s.elements) {
            if (e instanceof ShapeElement && role.equals(((ShapeElement) e).placeholder)
                    && ((ShapeElement) e).text != null) {
                com.codename1.wordprocessing.Paragraph p = (com.codename1.wordprocessing.Paragraph)
                        ((ShapeElement) e).text.blocks.get(0);
                return p.text.runStyle(0);
            }
        }
        return null;
    }

    /// The master's placeholders carry the deck's text styles: written as the master's
    /// `p:txStyles` (title and body), read back onto the master's placeholders.
    @Test
    void theMastersTextStylesSurvivePptx() throws IOException {
        com.codename1.wordprocessing.TextStyle t = com.codename1.wordprocessing.TextStyle.DEFAULT
                .withSize(54).withBold(true);
        com.codename1.wordprocessing.TextStyle b = com.codename1.wordprocessing.TextStyle.DEFAULT
                .withSize(22);
        Slide m = new Slide("m", "Styled", Fill.solid(0xffffffff), Arrays.<SlideElement>asList(
                styledPh("mt", ShapeElement.TITLE, 40, "Title", t),
                styledPh("mb", ShapeElement.BODY, 200, "Body", b)), null, null, null, false);
        Presentation p = deck().withMasterChanged(m);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.write(out, Presentation.Format.PPTX);
        String xml = entry(out.toByteArray(), "ppt/slideMasters/slideMaster1.xml");
        int title = xml.indexOf("<p:titleStyle>");
        assertTrue(title > 0, xml);
        String ts = xml.substring(title, xml.indexOf("</p:titleStyle>"));
        assertTrue(ts.contains("<a:lvl1pPr><a:defRPr") && ts.contains("sz=\"5400\"") && ts.contains("b=\"1\""), ts);
        String bs = xml.substring(xml.indexOf("<p:bodyStyle>"), xml.indexOf("</p:bodyStyle>"));
        assertTrue(bs.contains("sz=\"2200\""), bs);
        Presentation back = Presentation.read(new ByteArrayInputStream(out.toByteArray()),
                Presentation.Format.PPTX);
        com.codename1.wordprocessing.TextStyle rt = firstRun(back.getMaster(), ShapeElement.TITLE);
        assertNotNull(rt);
        assertEquals(54f, rt.size, 0.01f);
        assertTrue(rt.bold);
        assertEquals(22f, firstRun(back.getMaster(), ShapeElement.BODY).size, 0.01f);
    }

    // the master's title restyled: its first paragraph's runs take the given size and colour
    private static Slide restyledTitle(Slide m, final float size, final int color) {
        List<SlideElement> els = new java.util.ArrayList<SlideElement>();
        for (SlideElement e : m.elements) {
            if (e instanceof ShapeElement && ShapeElement.TITLE.equals(((ShapeElement) e).placeholder)
                    && ((ShapeElement) e).text != null) {
                ShapeElement sh = (ShapeElement) e;
                List<com.codename1.wordprocessing.Block> bl = new java.util.ArrayList<com.codename1.wordprocessing.Block>();
                for (com.codename1.wordprocessing.Block b : sh.text.blocks) {
                    if (b instanceof com.codename1.wordprocessing.Paragraph) {
                        com.codename1.wordprocessing.Paragraph q = (com.codename1.wordprocessing.Paragraph) b;
                        b = q.withText(q.text.restyle(0, q.text.length(),
                                new com.codename1.wordprocessing.RichText.StyleMapper() {
                                    @Override
                                    public com.codename1.wordprocessing.TextStyle map(
                                            com.codename1.wordprocessing.TextStyle st) {
                                        return st.withSize(size).withColor(color);
                                    }
                                }));
                    }
                    bl.add(b);
                }
                e = sh.withText(sh.text.withBlocks(bl));
            }
            els.add(e);
        }
        return m.withElements(els);
    }

    /// A master read from PPTX carries its text styles as its placeholders' runs, so restyling
    /// its title reaches the layouts that kept the master's style and, through them, the slides
    /// that kept their layout's.
    @Test
    void aPptxMastersTextStyleChangeReachesLayoutsAndSlides() throws IOException {
        com.codename1.wordprocessing.TextStyle t = com.codename1.wordprocessing.TextStyle.DEFAULT
                .withSize(54).withBold(true);
        Slide m = new Slide("m", "Styled", Fill.solid(0xffffffff), Arrays.<SlideElement>asList(
                styledPh("mt", ShapeElement.TITLE, 40, "Title", t)), null, null, null, false);
        Slide l = new Slide("l1", "Title", Fill.solid(0xffffffff), Arrays.<SlideElement>asList(
                styledPh("lt", ShapeElement.TITLE, 40, "Title", t)), null, null, null, false);
        Presentation p = new Presentation().withSlides(Arrays.asList(new Slide("s1").withElements(
                Arrays.<SlideElement>asList(styledPh("st", ShapeElement.TITLE, 40, "Hello", t)))))
                .withNextId(100).withLayouts(Arrays.asList(l)).withLayoutApplied(0, "Title")
                .withMasterChanged(m);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.write(out, Presentation.Format.PPTX);
        Presentation back = Presentation.read(new ByteArrayInputStream(out.toByteArray()),
                Presentation.Format.PPTX);
        assertEquals(54f, firstRun(back.getMaster(), ShapeElement.TITLE).size, 0.01f);
        Slide layout = back.getLayout(back.slides.get(0).layout);
        assertNotNull(layout);
        Presentation q = back.withMasterChanged(restyledTitle(back.getMaster(), 60, 0xff0000));
        com.codename1.wordprocessing.TextStyle lt = firstRun(q.getLayout(layout.layout), ShapeElement.TITLE);
        assertEquals(60f, lt.size, 0.01f);
        assertEquals(0xff0000, lt.color);
        com.codename1.wordprocessing.TextStyle st = firstRun(q.slides.get(0), ShapeElement.TITLE);
        assertEquals(60f, st.size, 0.01f);
        assertEquals(0xff0000, st.color);
        assertTrue(st.bold);
    }

    private static String entry(byte[] zip, String name) throws IOException {
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new ByteArrayInputStream(zip));
        for (java.util.zip.ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            if (name.equals(e.getName())) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = z.read(buf); n > 0; n = z.read(buf)) {
                    o.write(buf, 0, n);
                }
                return new String(o.toByteArray(), "UTF-8");
            }
        }
        return "";
    }

    /// A deck read from a package and saved over it keeps the layout and master edits made in
    /// between, rather than the source's unedited parts, and keeps the unedited layout as it was.
    @Test
    void editedLayoutsAndMasterAreSavedOverTheSourcePackage() throws IOException {
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        deck().write(first, Presentation.Format.PPTX);
        Presentation read = Presentation.read(new ByteArrayInputStream(first.toByteArray()),
                Presentation.Format.PPTX);
        int dark = read.getLayouts().indexOf(read.getLayout("Dark"));
        Slide l = read.getLayout("Dark");
        String tid = titleId(l);
        Presentation edited = read.withLayoutChanged(dark, l.withBackground(Fill.solid(0xff336699))
                .withElements(movedTitle(l, tid, 321)));
        edited = edited.withMaster(edited.getMaster().withBackground(Fill.solid(0xff445566)));
        ByteArrayOutputStream again = new ByteArrayOutputStream();
        edited.write(again, Presentation.Format.PPTX);
        Presentation back = Presentation.read(new ByteArrayInputStream(again.toByteArray()),
                Presentation.Format.PPTX);
        assertEquals(0x336699, back.getLayout("Dark").background.color & 0xffffff);
        assertEquals(321f, back.getLayout("Dark").find(titleId(back.getLayout("Dark"))).y, 0.01f);
        assertEquals(0x445566, back.getMaster().background.color & 0xffffff);
        assertEquals(0xffffff, back.getLayout("Title").background.color & 0xffffff);
        assertEquals(40f, back.getLayout("Title").find(titleId(back.getLayout("Title"))).y, 0.01f);
        assertEquals("Title", back.slides.get(0).layout);
    }

    private static List<SlideElement> movedTitle(Slide l, String id, float y) {
        List<SlideElement> out = new ArrayList<SlideElement>();
        for (SlideElement e : l.elements) {
            out.add(e.id.equals(id) ? e.withBounds(e.x, y, e.width, e.height) : e);
        }
        return out;
    }
}
