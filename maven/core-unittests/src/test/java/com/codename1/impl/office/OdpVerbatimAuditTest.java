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
package com.codename1.impl.office;

import com.codename1.presentation.Presentation;
import com.codename1.presentation.Slide;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The verbatim page carry of an OpenDocument presentation, through the real pipeline: every
/// source page holds a marker the model never reads, so a page that came back verbatim says
/// so.
class OdpVerbatimAuditTest {

    interface Edit {
        Presentation apply(Presentation deck);
    }

    private static byte[] source() throws IOException {
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("One"));
        slides.add(new Slide("Two"));
        slides.add(new Slide("Three"));
        byte[] odp = new Presentation().withSlides(slides).toBytes(Presentation.Format.ODP);
        Map<String, byte[]> parts = unzip(odp);
        String c = new String(parts.get("content.xml"), StandardCharsets.UTF_8);
        StringBuilder r = new StringBuilder();
        int from = 0;
        String open = "<draw:page ";
        for (int i = c.indexOf(open); i >= 0; i = c.indexOf(open, i + 1)) {
            int gt = c.indexOf('>', i);
            int n = c.indexOf("draw:name=\"", i) + 11;
            r.append(c, from, gt + 1).append("<cn1t:mark xmlns:cn1t=\"urn:cn1-test\" n=\"")
                    .append(c, n, c.indexOf('"', n)).append("\"/>");
            from = gt + 1;
        }
        r.append(c, from, c.length());
        parts.put("content.xml", r.toString().getBytes(StandardCharsets.UTF_8));
        return zip(parts);
    }

    private static String save(byte[] src, Edit edit) throws IOException {
        Presentation deck = Presentation.read(new ByteArrayInputStream(src), Presentation.Format.ODP);
        if (edit != null) {
            deck = edit.apply(deck);
        }
        List<String> sources = new ArrayList<String>();
        Set<Integer> unedited = new HashSet<Integer>();
        for (Slide s : deck.getSlides()) {
            if (s.isUneditedSinceRead(deck)) {
                unedited.add(Integer.valueOf(sources.size()));
            }
            sources.add(s.getSource());
        }
        byte[] saved = PackagePassthrough.carry(src, deck.toBytes(Presentation.Format.ODP),
                new HashSet<String>(), sources, unedited);
        // and it reads back
        Presentation.read(new ByteArrayInputStream(saved), Presentation.Format.ODP);
        return new String(unzip(saved).get("content.xml"), StandardCharsets.UTF_8);
    }

    /// The marker inside the page named `name`, or null when the page is the writer's.
    private static String markerOf(String content, String name) {
        int t = content.indexOf("draw:name=\"" + name + "\"");
        assertTrue(t >= 0, "no page " + name);
        int end = content.indexOf("</draw:page>", t);
        int m = content.indexOf("<cn1t:mark", t);
        if (m < 0 || m > end) {
            return null;
        }
        int n = content.indexOf("n=\"", m) + 3;
        return content.substring(n, content.indexOf('"', n));
    }

    @Test
    void uneditedPagesComeBackVerbatim() throws IOException {
        String c = save(source(), null);
        assertEquals("One", markerOf(c, "One"));
        assertEquals("Two", markerOf(c, "Two"));
        assertEquals("Three", markerOf(c, "Three"));
    }

    @Test
    void anEditedSlideIsTheWritersAndTheOthersStay() throws IOException {
        String c = save(source(), new Edit() {
            public Presentation apply(Presentation d) {
                return d.withSlide(1, d.getSlides().get(1).withHidden(true));
            }
        });
        assertEquals("One", markerOf(c, "One"));
        assertEquals(null, markerOf(c, "Two"), c);
        assertTrue(c.indexOf("presentation:visibility=\"hidden\"") > 0, c);
        assertEquals("Three", markerOf(c, "Three"));
    }

    @Test
    void reorderedAndRemovedSlidesKeepTheirOwnPages() throws IOException {
        String c = save(source(), new Edit() {
            public Presentation apply(Presentation d) {
                List<Slide> s = d.getSlides();
                return d.withSlides(Arrays.asList(s.get(2), s.get(0)));
            }
        });
        assertEquals("One", markerOf(c, "One"));
        assertEquals("Three", markerOf(c, "Three"));
        assertTrue(c.indexOf("draw:name=\"Three\"") < c.indexOf("draw:name=\"One\""), c);
        assertTrue(c.indexOf("draw:name=\"Two\"") < 0, c);
    }

    @Test
    void aRenamedOrDuplicatedSlideIsNew() throws IOException {
        String c = save(source(), new Edit() {
            public Presentation apply(Presentation d) {
                return d.withSlide(0, d.getSlides().get(0).withId("Uno"))
                        .insert(3, d.getSlides().get(2).withId("Copy"));
            }
        });
        assertEquals(null, markerOf(c, "Uno"), c);
        assertEquals(null, markerOf(c, "Copy"), c);
        assertEquals("Three", markerOf(c, "Three"));
    }

    @Test
    void aPageWhoseMasterLinkOrIdsDoNotResolveStaysTheWriters() {
        String head = "<office:document-content><office:automatic-styles>"
                + "<style:style style:name=\"dp1\" style:family=\"drawing-page\"/>"
                + "</office:automatic-styles><office:body><office:presentation>";
        String tail = "</office:presentation></office:body></office:document-content>";
        String src = head + "<draw:page draw:name=\"A\" draw:style-name=\"dp1\" draw:master-page-name=\"M\">"
                + "<draw:custom-shape><draw:enhanced-geometry draw:type=\"star5\"/></draw:custom-shape>"
                + "</draw:page><draw:page draw:name=\"B\" draw:master-page-name=\"Gone\"><x/></draw:page>"
                + "<draw:page draw:name=\"C\" draw:master-page-name=\"M\"><draw:a xlink:href=\"#Deleted\"/>"
                + "</draw:page>" + tail;
        String out = head + "<draw:page draw:name=\"A\" draw:style-name=\"dp1\"></draw:page>"
                + "<draw:page draw:name=\"B\"></draw:page><draw:page draw:name=\"C\"></draw:page>" + tail;
        String styles = "<style:master-page style:name=\"M\"/>";
        Set<Integer> all = new HashSet<Integer>(Arrays.asList(Integer.valueOf(0), Integer.valueOf(1),
                Integer.valueOf(2)));
        String r = PackagePassthrough.odpPages(src, out, Arrays.asList("page:1", "page:2", "page:3"), all,
                styles);
        assertTrue(r.indexOf("draw:type=\"star5\"") > 0, r);
        assertTrue(r.indexOf("draw:style-name=\"cn1sdp1\"") > 0 && r.indexOf("style:name=\"cn1sdp1\"") > 0, r);
        assertTrue(r.indexOf("<draw:page draw:name=\"B\"></draw:page>") > 0, r);
        assertTrue(r.indexOf("<draw:page draw:name=\"C\"></draw:page>") > 0, r);
    }

    private static Map<String, byte[]> unzip(byte[] b) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            m.put(e.getName(), read(z));
        }
        return m;
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            o.write(buf, 0, n);
        }
        return o.toByteArray();
    }

    private static byte[] zip(Map<String, byte[]> parts) throws IOException {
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
