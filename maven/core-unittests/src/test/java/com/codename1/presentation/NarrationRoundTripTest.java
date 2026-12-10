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
import com.codename1.io.FileSystemStorage;
import com.codename1.junit.UITestBase;
import com.codename1.wordprocessing.Picture;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A recorded narration survives a save: PPTX (as PowerPoint stores a recorded show, plus the
/// exact timeline) and the native format, and plays from the reopened file.
class NarrationRoundTripTest extends UITestBase {

    private static final byte[] AUDIO = {0, 0, 0, 8, 'f', 't', 'y', 'p', 'M', '4', 'A', ' '};

    /// Three slides; a 12 s recording visiting a, b (with one build at 4 s), c, and back to a,
    /// with two narration segments: one from 0 s spanning a and b, one from 7.5 s.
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

    private static void assertSameRecording(Presentation saved, Presentation back) {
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
            assertEquals(AUDIO.length, b.audio(i).data().length);
        }
    }

    @Test
    void pptxKeepsTheNarrationAndItsTimings() throws IOException {
        Presentation p = narrated();
        byte[] pptx = p.toBytes(Presentation.Format.PPTX);
        Presentation back = Presentation.read(new ByteArrayInputStream(pptx), Presentation.Format.PPTX);
        assertSameRecording(p, back);
        assertEquals(3, back.slides.size(), "the narration shapes are not slide content");
        for (Slide s : back.slides) {
            assertTrue(s.elements.isEmpty(), "a narration sound shape was read as a clip");
            assertTrue(s.transition == null || s.transition.advanceAfter < 0,
                    "the recorded timing leaked into the slide's own advance");
        }
        assertEquals(Transition.FADE, back.slides.get(2).transition.type);
        // twice more: a reopened file saves the same narration again, without growing
        Presentation again = Presentation.read(new ByteArrayInputStream(
                back.toBytes(Presentation.Format.PPTX)), Presentation.Format.PPTX);
        assertSameRecording(p, again);
        assertTrue(again.slides.get(0).elements.isEmpty());
    }

    @Test
    void pptxStoresARecordedShowPowerPointPlays() throws IOException {
        Map<String, byte[]> parts = unzip(narrated().toBytes(Presentation.Format.PPTX));
        String s1 = new String(parts.get("ppt/slides/slide1.xml"), "UTF-8");
        String s2 = new String(parts.get("ppt/slides/slide2.xml"), "UTF-8");
        String s3 = new String(parts.get("ppt/slides/slide3.xml"), "UTF-8");
        // slide timings: each first visit's length
        assertTrue(s1.indexOf("advTm=\"2500\"") > 0, s1);
        assertTrue(s2.indexOf("advTm=\"3500\"") > 0, s2);
        assertTrue(s3.indexOf("advTm=\"4000\"") > 0, s3);
        // segment 1 plays from the start on a, and from 2.5 s into it on b; segment 2 starts
        // 1.5 s after c arrives
        assertTrue(s1.indexOf("isNarration=\"1\"") > 0 && s1.indexOf("playFrom(0.0)") > 0, s1);
        assertTrue(s2.indexOf("playFrom(2.5)") > 0, s2);
        assertTrue(s3.indexOf("delay=\"1500\"") > 0 && s3.indexOf("<a:audioFile") > 0, s3);
        int clips = 0;
        for (String name : parts.keySet()) {
            if (name.startsWith("ppt/media/") && name.endsWith(".m4a")) {
                clips++;
            }
        }
        assertEquals(2, clips, "each segment is stored once, however many slides play it");
        assertTrue(new String(parts.get("[Content_Types].xml"), "UTF-8").indexOf("audio/mp4") > 0);
    }

    @Test
    void carryingSaveKeepsTheNarrationOnce() throws IOException {
        byte[] src = narrated().toBytes(Presentation.Format.PPTX);
        Presentation read = Presentation.read(new ByteArrayInputStream(src), Presentation.Format.PPTX);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        read.writeForCarry(bo);
        List<String> sources = new ArrayList<String>();
        for (Slide s : read.getSlides()) {
            sources.add(s.getSource());
        }
        byte[] carried = PackagePassthrough.carry(src, bo.toByteArray(), null, sources,
                new HashSet<Integer>());
        assertSameRecording(narrated(), Presentation.read(new ByteArrayInputStream(carried),
                Presentation.Format.PPTX));
        int clips = 0;
        for (String name : unzip(carried).keySet()) {
            if (name.endsWith(".m4a")) {
                clips++;
            }
        }
        assertEquals(2, clips, "a carrying save stores each segment once");
    }

    @Test
    void nativeFormatKeepsTheNarration() throws IOException {
        Presentation p = narrated();
        Presentation back = Presentation.read(new ByteArrayInputStream(
                p.toBytes(Presentation.Format.NATIVE)), Presentation.Format.NATIVE);
        assertSameRecording(p, back);
        assertNull(back.withoutRecording().getRecording());
    }

    @Test
    void reopenedNarrationPlaysAndAdvances() throws IOException {
        Presentation back = Presentation.read(new ByteArrayInputStream(
                narrated().toBytes(Presentation.Format.PPTX)), Presentation.Format.PPTX);
        SlideShow show = new SlideShow(back);
        assertTrue(show.hasRecording());
        show.playRecording();
        assertTrue(show.isPlayingRecording());
        show.tickRecording(100);
        assertEquals(0, show.getSlideIndex());
        assertEquals(0, show.narrationSegment());
        show.tickRecording(2600);
        assertEquals(1, show.getSlideIndex());
        assertEquals(0, show.getBuildStep());
        show.tickRecording(4100);
        assertEquals(1, show.getSlideIndex());
        show.tickRecording(7600);
        assertEquals(2, show.getSlideIndex());
        assertEquals(1, show.narrationSegment(), "the second segment starts at 7.5 s");
        show.tickRecording(10100);
        assertEquals(0, show.getSlideIndex(), "the revisit is kept");
        show.stopRecording();
    }

    @Test
    void savingOverAStreamedPptxReattachesTheNarration() throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String path = fs.getAppHomePath() + "narration-roundtrip.pptx";
        String next = fs.getAppHomePath() + "narration-roundtrip-next.pptx";
        write(fs, path, narrated().toBytes(Presentation.Format.PPTX));
        try {
            Presentation opened = Presentation.read(path, Presentation.Format.PPTX);
            assertTrue(opened.hasStreamedClips(), "the narration is left in the file");
            write(fs, next, opened.toBytes(Presentation.Format.PPTX));
            fs.delete(path);
            fs.rename(next, "narration-roundtrip.pptx");
            opened.reattach(path, Presentation.Format.PPTX);
            assertEquals(AUDIO.length, opened.getRecording().audio(1).data().length,
                    "the narration reads from the file that replaced it");
            assertSameRecording(narrated(), Presentation.read(path, Presentation.Format.PPTX));
        } finally {
            fs.delete(path);
            if (fs.exists(next)) {
                fs.delete(next);
            }
        }
    }

    private static Map<String, byte[]> unzip(byte[] b) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(b));
        for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                o.write(buf, 0, n);
            }
            m.put(e.getName(), o.toByteArray());
        }
        return m;
    }

    private static void write(FileSystemStorage fs, String path, byte[] data) throws IOException {
        OutputStream o = fs.openOutputStream(path);
        try {
            o.write(data);
        } finally {
            o.close();
        }
    }
}
