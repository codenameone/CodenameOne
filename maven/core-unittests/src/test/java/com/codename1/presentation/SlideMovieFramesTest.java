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
import com.codename1.media.AudioBuffer;
import com.codename1.media.VideoCodec;
import com.codename1.media.VideoFrame;
import com.codename1.media.VideoIO;
import com.codename1.media.VideoReader;
import com.codename1.media.VideoWriter;
import com.codename1.media.VideoWriterBuilder;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Picture;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The movie export renders transitions and builds frame by frame with the show's own
/// animation code, and mixes a compressed narration into the sound track.
class SlideMovieFramesTest extends UITestBase {

    private static Slide slide(String id, int bg, List<SlideElement> els, Transition t, List<Build> builds) {
        return new Slide(id, "blank", Fill.solid(bg), els, new ArrayList<Block>(), t,
                builds == null ? new ArrayList<Build>() : builds, false);
    }

    private static List<SlideElement> box(float x) {
        List<SlideElement> l = new ArrayList<SlideElement>();
        l.add(new ShapeElement("box", "rect", x, 200, 120, 120, Fill.solid(0xff0000), null, null));
        return l;
    }

    private static Presentation deck(Slide... s) {
        return new Presentation(960, 540, Arrays.asList(s), null, null, 1, null);
    }

    // frames at 10 fps: slide 1 for 1 s (frames 0-9), slide 2 from frame 10 with a 1 s transition
    private static SlideExportOptionsTest.FakeWriter movie(Presentation p) throws Exception {
        SlideExportOptionsTest.FakeWriter w = new SlideExportOptionsTest.FakeWriter();
        SlideMovieExport.write(p, w, new SlideMovieExport.Options().slideSeconds(1).buildSeconds(1));
        return w;
    }

    private static void assertMidTransition(SlideExportOptionsTest.FakeWriter w, String what) {
        int[] before = w.frames.get(9);
        int[] mid = w.frames.get(15);
        int[] after = w.frames.get(w.frames.size() - 1);
        assertFalse(Arrays.equals(before, after), what + ": the slides differ");
        assertFalse(Arrays.equals(mid, before), what + ": mid transition is not the old slide");
        assertFalse(Arrays.equals(mid, after), what + ": mid transition is not the new slide");
        assertFalse(Arrays.equals(w.frames.get(13), w.frames.get(16)), what + ": it moves");
    }

    @Test
    void fadeIsRenderedFrameByFrame() throws Exception {
        Presentation p = deck(slide("a", 0x0000ff, null, null, null),
                slide("b", 0xffff00, null, Transition.of(Transition.FADE, 1000), null));
        SlideExportOptionsTest.FakeWriter w = movie(p);
        assertEquals(20, w.frames.size());
        assertMidTransition(w, "fade");
    }

    @Test
    void magicMoveIsRenderedFrameByFrame() throws Exception {
        Presentation p = deck(slide("a", 0xffffff, box(40), null, null),
                slide("b", 0xffffff, box(760), Transition.of(Transition.MAGIC_MOVE, 1000), null));
        assertMidTransition(movie(p), "magic move");
    }

    @Test
    void aTransitionLongerThanTheSlideTimeIsPlayedWhole() throws Exception {
        Presentation p = deck(slide("a", 0x0000ff, null, null, null),
                slide("b", 0xffff00, null, Transition.of(Transition.FADE, 3000), null));
        assertEquals(40, movie(p).frames.size(), "1 s, then the 3 s transition");
    }

    @Test
    void buildsAnimateFrameByFrame() throws Exception {
        List<Build> builds = new ArrayList<Build>();
        builds.add(new Build("box", Build.ENTRANCE, Build.FADE, Build.ON_CLICK, 1000, 0, null));
        Presentation p = deck(slide("a", 0xffffff, box(400), null, builds));
        SlideExportOptionsTest.FakeWriter w = movie(p);
        assertEquals(20, w.frames.size());
        int[] hidden = w.frames.get(9);
        int[] mid = w.frames.get(15);
        int[] shown = w.frames.get(19);
        assertFalse(Arrays.equals(mid, hidden), "the build has started");
        assertFalse(Arrays.equals(mid, shown), "the build has not finished");
    }

    @Test
    void recordedJumpPlaysItsTransition() throws Exception {
        Recording r = new Recording(2000);
        r.addStep(0, "a", 0);
        r.addStep(1000, "b", 0);
        Presentation p = deck(slide("a", 0x0000ff, null, null, null),
                slide("b", 0xffff00, null, Transition.of(Transition.FADE, 1000), null)).withRecording(r);
        SlideExportOptionsTest.FakeWriter w = new SlideExportOptionsTest.FakeWriter();
        SlideMovieExport.write(p, w, new SlideMovieExport.Options().recorded(true));
        assertEquals(20, w.frames.size());
        assertMidTransition(w, "recorded fade");
    }

    @Test
    void compressedNarrationIsDecodedAndMixedOnTheTimeline() throws Exception {
        Recording r = new Recording(3000);
        r.addStep(0, "a", 0);
        r.addAudio(500, new Picture("n1", new byte[] {0, 0, 0, 8, 'f', 't', 'y', 'p'}, "audio/mp4", 1, 1, null));
        Presentation p = deck(slide("a", 0x0000ff, null, null, null)).withRecording(r);
        implementation.setVideoIO(new FakeIO());
        try {
            SlideMovieExport.Options o = new SlideMovieExport.Options().recorded(true);
            assertTrue(SlideMovieExport.hasSoundTrack(p, o));
            SlideExportOptionsTest.FakeWriter w = new SlideExportOptionsTest.FakeWriter();
            SlideMovieExport.write(p, w, o);
            assertEquals(3 * 8000, w.samples, "the movie's 3 s: 0.5 s of silence, 1 s of narration, silence");
            short[] all = new short[w.samples];
            int at = 0;
            for (int i = 0; i < w.audio.size(); i++) {
                assertEquals(at * 1000L / 8000, w.audioAt.get(i).longValue(), "each block at its moment");
                System.arraycopy(w.audio.get(i), 0, all, at, w.audio.get(i).length);
                at += w.audio.get(i).length;
            }
            assertEquals(0, all[3999]);
            assertTrue(all[4000 + 100] > 10000, "the decoded samples, at their moment");
            assertEquals(0, all[12000 + 10], "silent after the narration");
        } finally {
            implementation.setVideoIO(null);
        }
    }

    // a platform decoder: any clip is 1 s of mono 8 kHz at half scale
    private static final class FakeIO extends VideoIO {
        @Override
        public VideoCodec[] getAvailableEncoders() {
            return new VideoCodec[0];
        }

        @Override
        public VideoCodec[] getAvailableDecoders() {
            return new VideoCodec[0];
        }

        @Override
        public VideoWriter createWriter(VideoWriterBuilder cfg) {
            return null;
        }

        @Override
        public VideoReader openReader(String filePath) {
            return new FakeReader();
        }

        @Override
        public VideoReader openReader(InputStream stream, String mimeType) {
            return new FakeReader();
        }
    }

    private static final class FakeReader extends VideoReader {
        public int getWidth() {
            return 0;
        }

        public int getHeight() {
            return 0;
        }

        public long getDurationMillis() {
            return 1000;
        }

        public float getFrameRate() {
            return 0;
        }

        public boolean hasVideo() {
            return false;
        }

        public boolean hasAudio() {
            return true;
        }

        public int getAudioSampleRate() {
            return 8000;
        }

        public int getAudioChannels() {
            return 1;
        }

        public VideoFrame frameAt(long millis) {
            return null;
        }

        public void readFrames(float fps, FrameCallback callback) {
        }

        public AudioBuffer readAudio() {
            float[] f = new float[8000];
            Arrays.fill(f, 0.5f);
            AudioBuffer b = new AudioBuffer(f.length);
            b.copyFrom(8000, 1, f);
            return b;
        }

        public void close() {
        }
    }
}
