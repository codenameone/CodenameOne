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

import com.codename1.media.VideoWriter;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Writes a presentation as a movie: Keynote's File > Export To > Movie. Each slide, and
/// each stage of its builds, is held for a set time, or the deck plays exactly as its
/// recorded narration timed it. Frames go to any `VideoWriter`, so the container and codec
/// are the writer's (`VideoWriterBuilder`, mp4 where the platform has an encoder).
///
/// Slides change by cutting; transitions and build motion are not animated in the movie.
/// A narration recorded as WAV is written as the movie's sound track; one in a compressed
/// format is left out, since the writer takes PCM.
///
/// ```java
/// VideoWriter w = new VideoWriterBuilder().path(path).width(1920).height(1080)
///         .frameRate(30).build();
/// SlideMovieExport.write(presentation, w, new SlideMovieExport.Options().slideSeconds(5));
/// ```
public final class SlideMovieExport {
    private SlideMovieExport() {
    }

    /// Writes the movie and closes the writer.
    ///
    /// #### Parameters
    ///
    /// - `p`: the presentation
    ///
    /// - `w`: the writer, sized for the movie
    ///
    /// - `o`: the timing
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the writer fails
    public static void write(Presentation p, VideoWriter w, Options o) throws IOException {
        try {
            Frames f = new Frames(p, w.getWidth(), w.getHeight());
            float fps = w.getFrameRate() > 0 ? w.getFrameRate() : 30;
            Recording r = p.getRecording();
            long t = 0;
            long frame = 0;
            for (long[] step : plan(p, o)) {
                long end = t + step[2];
                int[] argb = f.frame((int) step[0], (int) step[1]);
                // one frame at least for a step, then as many as its time asks
                do {
                    w.writeFrame(argb, f.width, f.height, Math.round(frame * 1000.0 / fps));
                    frame++;
                } while (frame * 1000.0 / fps < end);
                t = end;
            }
            if (o.recorded && r != null) {
                narration(r, w);
            }
        } finally {
            w.close();
        }
    }

    /// The steps the movie plays, each as slide index, build step and milliseconds; for tests
    /// and for estimating the movie's length.
    static List<long[]> plan(Presentation p, Options o) {
        Recording r = p.getRecording();
        return o.recorded && r != null && r.steps() > 0 ? recorded(p, r) : timed(p, o);
    }

    private static List<long[]> timed(Presentation p, Options o) {
        List<long[]> out = new ArrayList<long[]>();
        for (int i = 0; i < p.slides.size(); i++) {
            Slide s = p.slides.get(i);
            if (s.hidden) {
                continue;
            }
            int steps = SlideAnimation.clickSteps(s);
            for (int k = 0; k <= steps; k++) {
                out.add(new long[] {i, k, k == 0 ? o.slideMillis : o.buildMillis});
            }
        }
        return out;
    }

    private static List<long[]> recorded(Presentation p, Recording r) {
        List<long[]> out = new ArrayList<long[]>();
        for (int i = 0; i < r.steps(); i++) {
            long end = i + 1 < r.steps() ? r.stepAt(i + 1) : Math.max(r.duration, r.stepAt(i));
            long len = end - r.stepAt(i);
            int slide = p.indexOf(r.stepSlide(i));
            if (slide >= 0 && len > 0) {
                out.add(new long[] {slide, r.stepBuild(i), len});
            }
        }
        return out;
    }

    // a WAV narration as the sound track, each segment at its moment
    private static void narration(Recording r, VideoWriter w) throws IOException {
        for (int i = 0; i < r.audioSegments(); i++) {
            byte[] wav = r.audio(i).data();
            int[] fmt = wavFormat(wav);
            if (fmt == null) {
                continue;
            }
            int count = (Math.min(wav.length, fmt[3] + fmt[4]) - fmt[3]) / 2;
            short[] pcm = new short[count];
            for (int k = 0; k < count; k++) {
                int at = fmt[3] + k * 2;
                pcm[k] = (short) ((wav[at] & 0xff) | (wav[at + 1] << 8));
            }
            w.writeAudio(pcm, fmt[0], fmt[1], r.audioAt(i));
        }
    }

    /// True when the movie of `p` with these options has a sound track: it follows the
    /// recording and at least one segment of the narration is WAV. A writer is built with
    /// audio only then, since an audio track declared and never fed upsets some encoders.
    ///
    /// #### Parameters
    ///
    /// - `p`: the presentation
    ///
    /// - `o`: the options
    ///
    /// #### Returns
    ///
    /// whether `write` writes sound
    public static boolean hasSoundTrack(Presentation p, Options o) {
        Recording r = p.getRecording();
        if (!o.recorded || r == null) {
            return false;
        }
        for (int i = 0; i < r.audioSegments(); i++) {
            if (wavFormat(r.audio(i).data()) != null) {
                return true;
            }
        }
        return false;
    }

    // sample rate, channels, bits, data offset and data length of a 16 bit PCM WAV, or null
    static int[] wavFormat(byte[] b) {
        if (b == null || b.length < 44 || b[0] != 'R' || b[1] != 'I' || b[2] != 'F' || b[3] != 'F'
                || b[8] != 'W' || b[9] != 'A' || b[10] != 'V' || b[11] != 'E') {
            return null;
        }
        int rate = 0;
        int channels = 0;
        int bits = 0;
        int at = 12;
        while (at + 8 <= b.length) {
            int len = le32(b, at + 4);
            if (b[at] == 'f' && b[at + 1] == 'm' && b[at + 2] == 't' && at + 24 <= b.length) {
                if (le16(b, at + 8) != 1) {
                    return null;
                }
                channels = le16(b, at + 10);
                rate = le32(b, at + 12);
                bits = le16(b, at + 22);
            } else if (b[at] == 'd' && b[at + 1] == 'a' && b[at + 2] == 't' && b[at + 3] == 'a') {
                if (bits != 16 || channels <= 0 || rate <= 0) {
                    return null;
                }
                return new int[] {rate, channels, bits, at + 8, Math.max(0, Math.min(len, b.length - at - 8))};
            }
            if (len < 0) {
                return null;
            }
            at += 8 + len + (len & 1);
        }
        return null;
    }

    private static int le16(byte[] b, int at) {
        return (b[at] & 0xff) | ((b[at + 1] & 0xff) << 8);
    }

    private static int le32(byte[] b, int at) {
        return le16(b, at) | (le16(b, at + 2) << 16);
    }

    // the frames of each slide and build stage, painted once each and letterboxed
    private static final class Frames {
        private final Presentation p;
        final int width;
        final int height;
        private final SlideRenderer renderer = new SlideRenderer();
        private final Map<String, int[]> cache = new HashMap<String, int[]>();

        Frames(Presentation p, int width, int height) {
            this.p = p;
            this.width = Math.max(2, width);
            this.height = Math.max(2, height);
        }

        int[] frame(int slide, int step) {
            String key = slide + ":" + step;
            int[] argb = cache.get(key);
            if (argb == null) {
                Image img = Image.createImage(width, height, 0xff000000);
                Graphics g = img.getGraphics();
                float scale = Math.min(width / p.width, height / p.height);
                int x = Math.round((width - p.width * scale) / 2);
                int y = Math.round((height - p.height * scale) / 2);
                Slide s = p.slides.get(slide);
                renderer.paint(g, p, s, x, y, scale, SlideAnimation.states(s, step, Long.MAX_VALUE / 4));
                argb = img.getRGB();
                // a long deck holds only the frames it is about to need
                if (cache.size() > 8) {
                    cache.clear();
                }
                cache.put(key, argb);
            }
            return argb;
        }
    }

    /// How long each slide and build stage is shown, or that the recorded narration times it.
    public static final class Options {
        long slideMillis = 5000;
        long buildMillis = 2000;
        boolean recorded;

        /// How long each slide shows before its first build, in seconds; 5 by default.
        ///
        /// #### Parameters
        ///
        /// - `value`: seconds
        ///
        /// #### Returns
        ///
        /// these options
        public Options slideSeconds(float value) {
            slideMillis = Math.max(100, Math.round(value * 1000));
            return this;
        }

        /// How long each stage of a build shows, in seconds; 2 by default.
        ///
        /// #### Parameters
        ///
        /// - `value`: seconds
        ///
        /// #### Returns
        ///
        /// these options
        public Options buildSeconds(float value) {
            buildMillis = Math.max(100, Math.round(value * 1000));
            return this;
        }

        /// Times the movie by the deck's recorded narration, with it as the sound track, when
        /// the deck has one.
        ///
        /// #### Parameters
        ///
        /// - `value`: true to follow the recording
        ///
        /// #### Returns
        ///
        /// these options
        public Options recorded(boolean value) {
            recorded = value;
            return this;
        }
    }
}
