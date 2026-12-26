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
import com.codename1.wordprocessing.Picture;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A deck PowerPoint itself recorded ("Record Slide Show"): per-slide narration sounds marked
/// isNarration with showWhenStopped="0", slide timings in advTm, and none of our own
/// narration table. It reads as a recording, not as hidden clips.
class PptxRecordedNarrationTest extends UITestBase {

    private static Picture sound(int n) {
        byte[] b = new byte[10 + n];
        b[4] = 'f';
        b[5] = 't';
        b[6] = 'y';
        b[7] = 'p';
        return new Picture("n" + n, b, "audio/mp4", 1, 1, null);
    }

    /// Slides a, b, c timed 3 s and 2 s, the last untimed, each with its own narration; c's
    /// starts 1.5 s in. Written by PptxWriter, then stripped of the narration table, which
    /// leaves the markup PowerPoint writes for a recording.
    private static byte[] powerPointRecorded(boolean narrationMarker) throws IOException {
        List<Slide> l = new ArrayList<Slide>();
        l.add(new Slide("a"));
        l.add(new Slide("b"));
        l.add(new Slide("c"));
        Recording r = new Recording(5000);
        r.addStep(0, "a", 0);
        r.addStep(3000, "b", 0);
        r.addStep(5000, "c", 0);
        r.addAudio(0, sound(1));
        r.addAudio(3000, sound(2));
        r.addAudio(5000, sound(3));
        Presentation p = new Presentation(960, 540, l, null, null, 1, null).withRecording(r);
        Map<String, byte[]> parts = OdpNarrationTest.unzip(p.toBytes(Presentation.Format.PPTX));
        String pres = new String(parts.get("ppt/presentation.xml"), "UTF-8");
        int ext = pres.indexOf("<p:extLst><p:ext uri=\"" + PptxWriter.NARRATION_EXT + "\"");
        assertTrue(ext > 0, pres);
        int end = pres.indexOf("</p:extLst>", ext) + "</p:extLst>".length();
        parts.put("ppt/presentation.xml", (pres.substring(0, ext) + pres.substring(end)).getBytes("UTF-8"));
        String s3 = new String(parts.get("ppt/slides/slide3.xml"), "UTF-8");
        String play = "<p:cond delay=\"0\"/></p:stCondLst><p:childTnLst><p:cmd type=\"call\"";
        assertTrue(s3.indexOf(play) > 0, s3);
        s3 = s3.replace(play, "<p:cond delay=\"1500\"/></p:stCondLst><p:childTnLst><p:cmd type=\"call\"");
        parts.put("ppt/slides/slide3.xml", s3.getBytes("UTF-8"));
        if (!narrationMarker) {
            for (int i = 1; i <= 3; i++) {
                String name = "ppt/slides/slide" + i + ".xml";
                parts.put(name, new String(parts.get(name), "UTF-8").replace(" isNarration=\"1\"", "")
                        .getBytes("UTF-8"));
            }
        }
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            z.putNextEntry(new ZipEntry(e.getKey()));
            z.write(e.getValue());
            z.closeEntry();
        }
        z.close();
        return bo.toByteArray();
    }

    private static Presentation read(byte[] b) throws IOException {
        return Presentation.read(new ByteArrayInputStream(b), Presentation.Format.PPTX);
    }

    @Test
    void powerPointRecordingReadsAsARecording() throws IOException {
        Presentation p = read(powerPointRecorded(true));
        Recording r = p.getRecording();
        assertNotNull(r, "PowerPoint's recording was read as hidden clips");
        assertEquals(3, r.steps());
        assertEquals(0, r.stepAt(0));
        assertEquals(3000, r.stepAt(1));
        assertEquals(5000, r.stepAt(2));
        assertEquals(p.slides.get(2).id, r.stepSlide(2));
        assertEquals(6500, r.duration, "the timeline runs until the last narration begins");
        assertEquals(3, r.audioSegments());
        assertEquals(0, r.audioAt(0));
        assertEquals(3000, r.audioAt(1));
        assertEquals(6500, r.audioAt(2), "c's narration starts at its delay");
        assertEquals(13, r.audio(2).data().length);
        assertTrue(r.audio(0).mimeType.startsWith("audio/"), r.audio(0).mimeType);
        for (Slide s : p.slides) {
            assertTrue(s.elements.isEmpty(), "a narration sound was read as a clip");
        }
    }

    @Test
    void slideShowPlaysPowerPointsRecording() throws IOException {
        SlideShow show = new SlideShow(read(powerPointRecorded(true)));
        assertTrue(show.hasRecording());
        show.playRecording();
        show.tickRecording(100);
        assertEquals(0, show.getSlideIndex());
        assertEquals(0, show.narrationSegment());
        show.tickRecording(3100);
        assertEquals(1, show.getSlideIndex());
        assertEquals(1, show.narrationSegment());
        show.tickRecording(5100);
        assertEquals(2, show.getSlideIndex());
        assertTrue(show.narrationSegment() != 2, "c's narration waits for its delay");
        show.tickRecording(6400);
        assertTrue(show.isPlayingRecording(), "the show waits for the last narration");
        show.stopRecording();
    }

    @Test
    void hiddenSoundsWithoutTheNarrationMarkerStayClips() throws IOException {
        Presentation p = read(powerPointRecorded(false));
        assertNull(p.getRecording());
        int clips = 0;
        for (Slide s : p.slides) {
            for (SlideElement e : s.elements) {
                if (e instanceof PictureElement && ((PictureElement) e).media != null) {
                    clips++;
                }
            }
        }
        assertEquals(3, clips);
    }
}
