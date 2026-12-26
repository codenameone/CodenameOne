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

/// The verbatim slide carry of a PowerPoint presentation, through the real pipeline: every
/// source slide holds a comment the model never reads, so a slide that came back verbatim
/// says so, and one that was edited is the writer's.
class PptxVerbatimAuditTest {

    interface Edit {
        Presentation apply(Presentation deck);
    }

    private static byte[] source() throws IOException {
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("One"));
        slides.add(new Slide("Two"));
        slides.add(new Slide("Three"));
        byte[] pptx = new Presentation().withSlides(slides).toBytes(Presentation.Format.PPTX);
        Map<String, byte[]> parts = unzip(pptx);
        for (int i = 1; i <= 3; i++) {
            String name = "ppt/slides/slide" + i + ".xml";
            String x = new String(parts.get(name), StandardCharsets.UTF_8);
            x = x.replace("</p:sld>", "<!--{cn1-test-" + i
                    + "}--></p:sld>");
            parts.put(name, x.getBytes(StandardCharsets.UTF_8));
        }
        return zip(parts);
    }

    /// The marker of every slide of the saved package in deck order, "-" for a writer's slide.
    private static List<String> save(byte[] src, Edit edit) throws IOException {
        Presentation deck = Presentation.read(new ByteArrayInputStream(src), Presentation.Format.PPTX);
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
        byte[] saved = PackagePassthrough.carry(src, deck.toBytes(Presentation.Format.PPTX),
                new HashSet<String>(), sources, unedited);
        Presentation back = Presentation.read(new ByteArrayInputStream(saved), Presentation.Format.PPTX);
        assertEquals(deck.getSlides().size(), back.getSlides().size());
        Map<String, byte[]> parts = unzip(saved);
        List<String> marks = new ArrayList<String>();
        for (Slide s : back.getSlides()) {
            String x = new String(parts.get(s.getSource()), StandardCharsets.UTF_8);
            int at = x.indexOf("{cn1-test-");
            marks.add(at < 0 ? "-" : x.substring(at + 10, x.indexOf('}', at)));
            String rels = new String(parts.get(s.getSource().replace("slides/", "slides/_rels/")
                    + ".rels"), StandardCharsets.UTF_8);
            assertTrue(rels.indexOf("slideLayout") > 0, rels);
        }
        return marks;
    }

    @Test
    void uneditedSlidesComeBackVerbatim() throws IOException {
        assertEquals(Arrays.asList("1", "2", "3"), save(source(), null));
    }

    @Test
    void anEditedSlideIsTheWritersAndTheOthersStay() throws IOException {
        assertEquals(Arrays.asList("1", "-", "3"), save(source(), new Edit() {
            public Presentation apply(Presentation d) {
                return d.withSlide(1, d.getSlides().get(1).withHidden(true));
            }
        }));
    }

    @Test
    void reorderedAndRemovedSlidesKeepTheirOwnParts() throws IOException {
        assertEquals(Arrays.asList("3", "1"), save(source(), new Edit() {
            public Presentation apply(Presentation d) {
                List<Slide> s = d.getSlides();
                return d.withSlides(Arrays.asList(s.get(2), s.get(0)));
            }
        }));
    }

    @Test
    void aDuplicatedSlideIsNew() throws IOException {
        assertEquals(Arrays.asList("1", "2", "3", "-"), save(source(), new Edit() {
            public Presentation apply(Presentation d) {
                return d.insert(3, d.getSlides().get(2).withId("Copy"));
            }
        }));
    }

    @Test
    void aNewSlideIsNeverUnedited() throws IOException {
        Presentation d = Presentation.read(new ByteArrayInputStream(source()), Presentation.Format.PPTX);
        assertTrue(d.getSlides().get(0).isUneditedSinceRead(d));
        assertTrue(!new Slide("x").isUneditedSinceRead(d));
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
