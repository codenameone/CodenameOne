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
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Slide comments through PPTX: modern threads with replies and a resolved state, and legacy lists.
class SlideCommentsTest extends UITestBase {
    private static Presentation deck(Slide s) {
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(s);
        return new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT, slides,
                Theme.DEFAULT, "t", 10, null);
    }

    private static Slide slide() {
        List<SlideElement> one = new ArrayList<SlideElement>();
        one.add(Decks.title("a", "first"));
        return new Slide("s1", null, Fill.NO_FILL, one, null, Transition.DEFAULT, null, false);
    }

    @Test
    void threadWithReplyAndResolvedSurvivesPptx() throws Exception {
        Slide s = slide();
        List<SlideComment> in = new ArrayList<SlideComment>();
        in.add(new SlideComment("c1", null, "Ann", "2026-01-02T03:04:05Z", "Fix this\nplease & <that>", "a",
                120, 80.5, true));
        in.add(new SlideComment("c2", "c1", "Bob", "2026-01-03T00:00:00Z", "Done", "a", 120, 80.5, true));
        in.add(new SlideComment("c3", null, "Bob", "", "Another", null, 10, 20, false));
        s.setComments(in);
        byte[] bytes = deck(s).toBytes(Presentation.Format.PPTX);
        Map<String, byte[]> parts = unzip(bytes);
        assertTrue(parts.containsKey("ppt/authors.xml"));
        String xml = new String(parts.get("ppt/comments/modernComment_1.xml"), "UTF-8");
        assertTrue(xml.indexOf("p188:replyLst") > 0 && xml.indexOf("status=\"resolved\"") > 0, xml);
        Presentation back = Presentation.read(new ByteArrayInputStream(bytes), Presentation.Format.PPTX);
        List<SlideComment> out = back.slides.get(0).getComments();
        assertEquals(3, out.size());
        SlideComment r = out.get(0);
        assertEquals("c1", r.id);
        assertNull(r.parentId);
        assertEquals("Ann", r.author);
        assertEquals("2026-01-02T03:04:05Z", r.date);
        assertEquals("Fix this\nplease & <that>", r.text);
        assertEquals("a", r.elementId);
        assertEquals(120, r.x, 0.01);
        assertEquals(80.5, r.y, 0.01);
        assertTrue(r.resolved);
        assertEquals("c2", out.get(1).id);
        assertEquals("c1", out.get(1).parentId);
        assertEquals("Bob", out.get(1).author);
        assertEquals("Done", out.get(1).text);
        assertEquals("c3", out.get(2).id);
        assertEquals("", out.get(2).date);
        assertFalse(out.get(2).resolved);
        assertNull(out.get(2).elementId);
        // and it survives a second round
        Presentation again = Presentation.read(new ByteArrayInputStream(
                back.toBytes(Presentation.Format.PPTX)), Presentation.Format.PPTX);
        assertEquals(3, again.slides.get(0).getComments().size());
        assertEquals(s.withHidden(false).getComments().size(), 3);
    }

    @Test
    void legacyCommentListReads() throws Exception {
        Map<String, byte[]> parts = unzip(deck(slide()).toBytes(Presentation.Format.PPTX));
        String rels = "ppt/slides/_rels/slide1.xml.rels";
        String r = new String(parts.get(rels), "UTF-8");
        parts.put(rels, r.replace("</Relationships>", "<Relationship Id=\"rId78\" Type=\"http://schemas."
                + "openxmlformats.org/officeDocument/2006/relationships/comments\" Target=\"../comments/"
                + "comment1.xml\"/></Relationships>").getBytes("UTF-8"));
        parts.put("ppt/comments/comment1.xml", ("<?xml version=\"1.0\"?><p:cmLst xmlns:p=\""
                + "http://schemas.openxmlformats.org/presentationml/2006/main\"><p:cm authorId=\"0\""
                + " dt=\"2026-02-01T10:00:00.000\" idx=\"1\"><p:pos x=\"80\" y=\"160\"/>"
                + "<p:text>Check this</p:text></p:cm></p:cmLst>").getBytes("UTF-8"));
        parts.put("ppt/commentAuthors.xml", ("<?xml version=\"1.0\"?><p:cmAuthorLst xmlns:p=\""
                + "http://schemas.openxmlformats.org/presentationml/2006/main\"><p:cmAuthor id=\"0\""
                + " name=\"Reviewer\" initials=\"R\" lastIdx=\"1\" clrIdx=\"0\"/></p:cmAuthorLst>")
                .getBytes("UTF-8"));
        Presentation p = Presentation.read(new ByteArrayInputStream(zip(parts)), Presentation.Format.PPTX);
        List<SlideComment> c = p.slides.get(0).getComments();
        assertEquals(1, c.size());
        assertEquals("Reviewer", c.get(0).author);
        assertEquals("Check this", c.get(0).text);
        assertEquals("2026-02-01T10:00:00.000", c.get(0).date);
        assertNull(c.get(0).parentId);
        assertEquals(10, c.get(0).x, 0.01);
        assertEquals(20, c.get(0).y, 0.01);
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
