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
import com.codename1.media.VideoWriter;
import com.codename1.pdf.PdfDocument;
import com.codename1.wordprocessing.Picture;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Keynote's File > Export To choices: the PDF's notes, build stages, skipped slides and
/// footer, and the movie's timing by seconds per slide or by the recorded narration.
class SlideExportOptionsTest extends UITestBase {

    private static int visiblePages(Presentation p, boolean stages, boolean skipped) {
        int n = 0;
        for (Slide s : p.slides) {
            if (!s.hidden || skipped) {
                n += stages ? SlideAnimation.clickSteps(s) + 1 : 1;
            }
        }
        return n;
    }

    @Test
    void pdfOptionsShapeTheDocument() throws Exception {
        Presentation p = Decks.everything();
        assertEquals(visiblePages(p, false, false), SlidePdfExport.toPdf(p).getPageCount());
        PdfDocument stages = SlidePdfExport.toPdf(p, new SlidePdfExport.Options().eachBuildStage(true));
        assertEquals(visiblePages(p, true, false), stages.getPageCount(), "a page per build stage");
        assertTrue(stages.getPageCount() > SlidePdfExport.toPdf(p).getPageCount());
        assertEquals(p.slides.size(), SlidePdfExport.toPdf(p, new SlidePdfExport.Options().includeSkipped(true))
                .getPageCount(), "skipped slides included");
        PdfDocument notes = SlidePdfExport.toPdf(p, new SlidePdfExport.Options().includeNotes(true)
                .slideNumbers(true).date("1 May").imageQuality(0.5f));
        assertEquals(p.height * 1.6f, notes.getPage(0).getHeight(), 0.5f, "the notes go under the slide");
        assertEquals(p.width, notes.getPage(0).getWidth(), 0.01f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        notes.save(out);
        assertTrue(out.size() > 0);
    }

    @Test
    void notesAreWrappedToTheirWidth() {
        com.codename1.wordprocessing.PdfMeasurer m = new com.codename1.wordprocessing.PdfMeasurer();
        com.codename1.wordprocessing.TextStyle st = com.codename1.wordprocessing.TextStyle.DEFAULT.withSize(10);
        float w = m.width("aaaa bbbb", st) + 1;
        List<String> lines = SlidePdfExport.wrap("aaaa bbbb cccc dddd\nee", m, st, w);
        assertEquals(3, lines.size(), lines.toString());
        assertEquals("aaaa bbbb", lines.get(0));
        assertEquals("cccc dddd", lines.get(1));
        assertEquals("ee", lines.get(2));
    }

    /// Records the frames and sound a movie export writes.
    static final class FakeWriter extends VideoWriter {
        final List<Long> pts = new ArrayList<Long>();
        final List<int[]> frames = new ArrayList<int[]>();
        final List<Long> audioAt = new ArrayList<Long>();
        final List<short[]> audio = new ArrayList<short[]>();
        int samples;
        boolean closed;

        @Override
        public void writeFrame(int[] argb, int width, int height, long t) {
            assertEquals(width * height, argb.length);
            pts.add(Long.valueOf(t));
            frames.add(argb);
        }

        @Override
        public void writeAudio(short[] pcm, int sampleRate, int channels, long t) {
            audioAt.add(Long.valueOf(t));
            samples += pcm.length;
            audio.add(pcm);
            assertEquals(8000, sampleRate);
        }

        @Override
        public void close() {
            closed = true;
        }

        @Override
        public int getWidth() {
            return 64;
        }

        @Override
        public int getHeight() {
            return 36;
        }

        @Override
        public float getFrameRate() {
            return 10;
        }
    }

    private static Presentation plain(int n) {
        List<Slide> l = new ArrayList<Slide>();
        for (int i = 0; i < n; i++) {
            l.add(new Slide("s" + i));
        }
        return new Presentation(960, 540, l, null, null, 1, null);
    }

    @Test
    void movieHoldsEachSlideForItsSeconds() throws Exception {
        Presentation p = plain(3);
        FakeWriter w = new FakeWriter();
        SlideMovieExport.write(p, w, new SlideMovieExport.Options().slideSeconds(2));
        assertTrue(w.closed);
        assertEquals(60, w.pts.size(), "3 slides x 2 s at 10 fps");
        assertEquals(0L, w.pts.get(0).longValue());
        assertEquals(1900L, w.pts.get(19).longValue());
        assertEquals(5900L, w.pts.get(59).longValue());
    }

    @Test
    void movieFollowsTheRecordingAndItsNarration() throws Exception {
        Recording r = new Recording(3000);
        r.addStep(0, "s0", 0);
        r.addStep(500, "s2", 0);
        byte[] wav = wav(8000, 800);
        r.addAudio(0, new Picture("n1", wav, "audio/wav", 1, 1, null));
        r.addAudio(1000, new Picture("n2", new byte[] {0, 0, 0, 8, 'f', 't', 'y', 'p'}, "audio/mp4", 1, 1, null));
        Presentation p = plain(3).withRecording(r);
        List<long[]> plan = SlideMovieExport.plan(p, new SlideMovieExport.Options().recorded(true));
        assertEquals(2, plan.size());
        assertEquals(2, plan.get(1)[0], "the recorded jump to slide 3");
        assertEquals(2500, plan.get(1)[2]);
        assertTrue(SlideMovieExport.hasSoundTrack(p, new SlideMovieExport.Options().recorded(true)));
        assertTrue(!SlideMovieExport.hasSoundTrack(p, new SlideMovieExport.Options()),
                "timed by seconds, the movie is silent");
        FakeWriter w = new FakeWriter();
        SlideMovieExport.write(p, w, new SlideMovieExport.Options().recorded(true));
        assertEquals(30, w.pts.size(), "the recording's 3 s at 10 fps");
        assertEquals(3, w.audioAt.size(), "the WAV segment is the sound track, a second at a time");
        assertEquals(3 * 8000, w.samples, "as long as the movie; the compressed segment is not decodable here");
    }

    private static byte[] wav(int rate, int samples) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int data = samples * 2;
        o.write('R'); o.write('I'); o.write('F'); o.write('F');
        le(o, 36 + data, 4);
        o.write('W'); o.write('A'); o.write('V'); o.write('E');
        o.write('f'); o.write('m'); o.write('t'); o.write(' ');
        le(o, 16, 4);
        le(o, 1, 2);
        le(o, 1, 2);
        le(o, rate, 4);
        le(o, rate * 2, 4);
        le(o, 2, 2);
        le(o, 16, 2);
        o.write('d'); o.write('a'); o.write('t'); o.write('a');
        le(o, data, 4);
        for (int i = 0; i < data; i++) {
            o.write(i & 0x7f);
        }
        return o.toByteArray();
    }

    private static void le(ByteArrayOutputStream o, int v, int n) {
        for (int i = 0; i < n; i++) {
            o.write((v >> (8 * i)) & 0xff);
        }
    }
}
