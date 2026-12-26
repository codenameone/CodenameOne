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

import com.codename1.io.FileSystemStorage;
import com.codename1.junit.UITestBase;
import com.codename1.wordprocessing.Picture;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A recorded narration survives an ODP save, as OpenDocument timings and sounds plus the
/// exact timeline; and a clip read from an ODP file stays in the file.
class OdpNarrationTest extends UITestBase {

    private static final byte[] AUDIO = {0, 0, 0, 8, 'f', 't', 'y', 'p', 'M', '4', 'A', ' '};

    /// Three slides; a 12 s recording visiting a, b (with one build at 4 s), c, and back to a,
    /// with two segments: one from 0 s spanning a and b, one from 7.5 s.
    private static Presentation narrated() {
        List<Slide> l = new ArrayList<Slide>();
        l.add(new Slide("a"));
        l.add(new Slide("b"));
        l.add(new Slide("c").withTransition(new Transition(Transition.FADE, 500,
                Transition.FROM_RIGHT, true, -1)));
        Recording r = new Recording(12000);
        r.addStep(0, "a", 0);
        r.addStep(2500, "b", 0);
        r.addStep(4000, "b", 1);
        r.addStep(6000, "c", 0);
        r.addStep(10000, "a", 0);
        r.addAudio(0, new Picture("n1", AUDIO, "audio/mp4", 1, 1, null));
        r.addAudio(7500, new Picture("n2", AUDIO, "audio/mp4", 1, 1, null));
        return new Presentation(960, 540, l, null, null, 1, null).withRecording(r);
    }

    private static void assertSameRecording(Presentation saved, Presentation back) throws IOException {
        Recording a = saved.getRecording();
        Recording b = back.getRecording();
        assertNotNull(b, "the narration was lost on save");
        assertEquals(a.duration, b.duration);
        assertEquals(a.steps(), b.steps());
        for (int i = 0; i < a.steps(); i++) {
            assertEquals(a.stepAt(i), b.stepAt(i), "step " + i);
            assertEquals(saved.indexOf(a.stepSlide(i)), back.indexOf(b.stepSlide(i)), "step " + i);
            assertEquals(a.stepBuild(i), b.stepBuild(i), "step " + i);
        }
        assertEquals(a.audioSegments(), b.audioSegments());
        for (int i = 0; i < a.audioSegments(); i++) {
            assertEquals(a.audioAt(i), b.audioAt(i));
            assertTrue(b.audio(i).mimeType.startsWith("audio/"), b.audio(i).mimeType);
            assertEquals(a.audio(i).data().length, b.audio(i).data().length);
        }
    }

    private static Presentation odp(byte[] b) throws IOException {
        return Presentation.read(new ByteArrayInputStream(b), Presentation.Format.ODP);
    }

    @Test
    void odpKeepsTheNarrationAndItsTimings() throws IOException {
        Presentation p = narrated();
        Presentation back = odp(p.toBytes(Presentation.Format.ODP));
        assertSameRecording(p, back);
        assertEquals(3, back.slides.size());
        for (Slide s : back.slides) {
            assertTrue(s.elements.isEmpty(), "a narration sound was read as a clip");
            assertTrue(s.transition == null || s.transition.advanceAfter < 0,
                    "the recorded timing leaked into the slide's own advance");
        }
        assertEquals(Transition.FADE, back.slides.get(2).transition.type);
        assertTrue(back.slides.get(2).transition.advanceOnClick);
        Transition own = back.slides.get(0).transition;
        assertTrue(own == null || Transition.DEFAULT.equals(own), "the slide's own transition is restored");
        Presentation again = odp(back.toBytes(Presentation.Format.ODP));
        assertSameRecording(p, again);
    }

    @Test
    void odpStoresTimingsAndSoundsOtherPlayersRead() throws IOException {
        Map<String, byte[]> parts = unzip(narrated().toBytes(Presentation.Format.ODP));
        String content = new String(parts.get("content.xml"), "UTF-8");
        // each slide's first visit: a 2.5 s, b 3.5 s, c 4 s
        assertTrue(content.indexOf("presentation:duration=\"PT2.5S\"") > 0, content);
        assertTrue(content.indexOf("presentation:duration=\"PT3.5S\"") > 0, content);
        assertTrue(content.indexOf("presentation:duration=\"PT4S\"") > 0, content);
        assertTrue(content.indexOf("presentation:transition-type=\"automatic\"") > 0, content);
        // segment 1 starts on a; segment 2 1.5 s into c
        assertTrue(content.indexOf("smil:begin=\"0s\"><anim:audio") > 0, content);
        assertTrue(content.indexOf("smil:begin=\"1.5s\"><anim:audio") > 0, content);
        assertNotNull(parts.get(OdpWriter.NARRATION_PART));
        assertTrue(new String(parts.get("META-INF/manifest.xml"), "UTF-8")
                .indexOf(OdpWriter.NARRATION_PART) > 0);
        int clips = 0;
        for (String name : parts.keySet()) {
            if (name.startsWith("Media/") && name.endsWith(".m4a")) {
                clips++;
            }
        }
        assertEquals(2, clips, "each segment is stored once");
    }

    @Test
    void keynoteRecordingSurvivesOdpAndPlays() throws IOException {
        Presentation key = KeynoteReaderTest.read(SlideShowRecordingTest.recordedDeck());
        assertNotNull(key.getRecording());
        Presentation back = odp(key.toBytes(Presentation.Format.ODP));
        assertSameRecording(key, back);
        SlideShow show = new SlideShow(back);
        assertTrue(show.hasRecording());
        show.playRecording();
        show.tickRecording(100);
        assertEquals(0, show.getSlideIndex());
        show.tickRecording(4600);
        assertEquals(1, show.getSlideIndex(), "the second slide arrives at 4.5 s");
        show.stopRecording();
    }

    private static final String NS = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\"";

    private static byte[] clipDeck() throws IOException {
        String content = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><office:document-content" + NS
                + "><office:body><office:presentation><draw:page draw:name=\"page1\">"
                + "<draw:frame svg:x=\"1cm\" svg:y=\"1cm\" svg:width=\"5cm\" svg:height=\"5cm\">"
                + "<draw:plugin xlink:href=\"Media/clip.mp4\" draw:mime-type=\"video/mp4\"/>"
                + "<draw:image xlink:href=\"Pictures/poster.png\"/></draw:frame>"
                + "</draw:page></office:presentation></office:body></office:document-content>";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        String[] e = {"mimetype", "application/vnd.oasis.opendocument.presentation",
            "content.xml", content, "Media/clip.mp4", "MOVIEBYTES",
            "Pictures/poster.png", "\211PNG\r\n\032\nposter"};
        for (int i = 0; i < e.length; i += 2) {
            z.putNextEntry(new ZipEntry(e[i]));
            z.write(e[i + 1].getBytes("ISO-8859-1"));
            z.closeEntry();
        }
        z.close();
        return bo.toByteArray();
    }

    private static PictureElement onlyClip(Presentation p) {
        for (SlideElement e : p.slides.get(0).elements) {
            if (e instanceof PictureElement && ((PictureElement) e).media != null) {
                return (PictureElement) e;
            }
        }
        throw new AssertionError("no clip");
    }

    @Test
    void pathReadLeavesClipsInTheFileAndAnOdpSaveStreamsThem() throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String path = fs.getAppHomePath() + "odp-lazy-clip.odp";
        write(fs, path, clipDeck());
        try {
            Presentation p = Presentation.read(path, Presentation.Format.ODP);
            PictureElement clip = onlyClip(p);
            assertTrue(clip.media.isStreamed(), "the clip was read into memory");
            assertTrue(p.hasStreamedClips());
            assertEquals("MOVIEBYTES", new String(onlyClip(odp(p.toBytes(Presentation.Format.ODP)))
                    .media.data(), "ISO-8859-1"), "the save carries the clip's bytes");
        } finally {
            fs.delete(path);
        }
    }

    @Test
    void pathReadLeavesTheNarrationInTheFile() throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String path = fs.getAppHomePath() + "odp-lazy-narration.odp";
        write(fs, path, narrated().toBytes(Presentation.Format.ODP));
        try {
            Presentation p = Presentation.read(path, Presentation.Format.ODP);
            assertTrue(p.getRecording().audio(0).isStreamed(), "the narration was read into memory");
            assertSameRecording(narrated(), odp(p.toBytes(Presentation.Format.ODP)));
        } finally {
            fs.delete(path);
        }
    }

    private static void write(FileSystemStorage fs, String path, byte[] b) throws IOException {
        OutputStream o = fs.openOutputStream(path);
        try {
            o.write(b);
        } finally {
            o.close();
        }
    }

    static Map<String, byte[]> unzip(byte[] b) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(b));
        for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                bo.write(buf, 0, n);
            }
            m.put(e.getName(), bo.toByteArray());
        }
        return m;
    }
}
