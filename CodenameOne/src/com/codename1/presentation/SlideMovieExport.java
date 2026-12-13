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

import com.codename1.media.AudioBuffer;
import com.codename1.media.VideoIO;
import com.codename1.media.VideoReader;
import com.codename1.media.VideoWriter;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.wordprocessing.Picture;

import java.io.ByteArrayInputStream;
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
/// Transitions (Magic Move included) and build motion are rendered frame by frame at the
/// writer's frame rate, by the same code the live `SlideShow` paints with, evaluated at
/// the frame's time rather than the clock's, so the same deck always makes the same movie.
/// A transition plays at the start of its slide's time. The recorded narration is mixed
/// into one sound track on the recording's timeline: WAV is read directly, and a
/// compressed segment (m4a/AAC) is decoded through the platform's `VideoIO` where it has
/// one.
///
/// ```java
/// VideoWriter w = new VideoWriterBuilder().path(path).width(1920).height(1080)
///         .frameRate(30).build();
/// SlideMovieExport.write(presentation, w, new SlideMovieExport.Options().slideSeconds(5));
/// ```
public final class SlideMovieExport {
    // plan entry fields
    static final int SLIDE = 0;
    static final int STEP = 1;
    static final int LENGTH = 2;
    static final int FROM = 3;
    static final int ANIMATED = 4;
    static final int START = 5;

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
            List<long[]> plan = plan(p, o);
            long total = 0;
            for (long[] seg : plan) {
                total = Math.max(total, seg[START] + seg[LENGTH]);
            }
            int at = 0;
            for (long frame = 0; at < plan.size() && frame * 1000.0 / fps < total; frame++) {
                long time = Math.round(frame * 1000.0 / fps);
                while (at + 1 < plan.size() && plan.get(at + 1)[START] <= time) {
                    at++;
                }
                long[] seg = plan.get(at);
                int[] argb = f.frame(seg, Math.max(0, time - seg[START]));
                w.writeFrame(argb, f.width, f.height, time);
            }
            if (o.recorded) {
                SoundTrack track = o.soundTrack(p);
                if (track != null) {
                    track.write(w, total);
                }
            }
        } finally {
            w.close();
        }
    }

    /// The steps the movie plays, each as slide index, build step, milliseconds, the slide
    /// index a transition comes from (-1 for none), 1 when the step's builds animate and the
    /// start time; for tests and for estimating the movie's length.
    static List<long[]> plan(Presentation p, Options o) {
        Recording r = p.getRecording();
        return o.recorded && r != null && r.steps() > 0 ? recorded(p, r) : timed(p, o);
    }

    private static List<long[]> timed(Presentation p, Options o) {
        List<long[]> out = new ArrayList<long[]>();
        long t = 0;
        int prev = -1;
        for (int i = 0; i < p.slides.size(); i++) {
            Slide s = p.slides.get(i);
            if (s.hidden) {
                continue;
            }
            int steps = SlideAnimation.clickSteps(s);
            int from = prev >= 0 && SlideAnimation.hasTransition(s) ? prev : -1;
            for (int k = 0; k <= steps; k++) {
                long len;
                if (k == 0) {
                    long hold = s.transition.advanceAfter > 0 && steps == 0
                            ? s.transition.advanceAfter : o.slideMillis;
                    len = Math.max(hold, SlideAnimation.stepDuration(s, 0));
                    if (from >= 0) {
                        len = Math.max(len, s.transition.duration);
                    }
                } else {
                    len = Math.max(o.buildMillis, SlideAnimation.stepDuration(s, k));
                }
                out.add(new long[] {i, k, len, k == 0 ? from : -1, 1, t});
                t += len;
            }
            prev = i;
        }
        return out;
    }

    // the steps as SlideShow plays a recording back (SlideShow.tickRecording)
    private static List<long[]> recorded(Presentation p, Recording r) {
        List<long[]> out = new ArrayList<long[]>();
        int prevSlide = -1;
        int prevStep = -1;
        for (int i = 0; i < r.steps(); i++) {
            int slide = p.indexOf(r.stepSlide(i));
            if (slide < 0) {
                continue;
            }
            Slide s = p.slides.get(slide);
            int build = Math.min(r.stepBuild(i), SlideAnimation.clickSteps(s));
            long start = out.isEmpty() ? 0 : r.stepAt(i);
            if (slide == prevSlide && build == prevStep) {
                continue;
            }
            int from = -1;
            long animated = 1;
            if (slide != prevSlide) {
                from = build == 0 && prevSlide >= 0 && SlideAnimation.hasTransition(s) ? prevSlide : -1;
                // a jump into a slide past its first step shows it finished, as the show does
                animated = build == 0 ? 1 : 0;
            }
            out.add(new long[] {slide, build, 0, from, animated, start});
            prevSlide = slide;
            prevStep = build;
        }
        for (int i = 0; i < out.size(); i++) {
            long[] seg = out.get(i);
            long end = i + 1 < out.size() ? out.get(i + 1)[START] : Math.max(r.duration, seg[START]);
            seg[LENGTH] = Math.max(0, end - seg[START]);
        }
        // a step with no time of its own is never seen
        for (int i = out.size() - 1; i >= 0; i--) {
            if (out.get(i)[LENGTH] <= 0) {
                out.remove(i);
            }
        }
        return out;
    }

    /// True when the movie of `p` with these options has a sound track: it follows the
    /// recording and at least one segment of the narration can be decoded. A writer is built
    /// with audio only then, since an audio track declared and never fed upsets some
    /// encoders.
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
        return o.recorded && o.soundTrack(p) != null;
    }

    /// The narration's segments decoded, each at its moment, mixed into one track as it is
    /// written: a writer takes its audio format from its first write, so every block has the
    /// same rate and channels.
    static final class SoundTrack {
        final int rate;
        final int channels;
        private final List<short[]> pcm;
        private final List<int[]> formats;
        private final long[] offsets;
        private final long frames;

        SoundTrack(int rate, int channels, List<short[]> pcm, List<int[]> formats, List<Long> at) {
            this.rate = rate;
            this.channels = channels;
            this.pcm = pcm;
            this.formats = formats;
            offsets = new long[at.size()];
            long end = 0;
            for (int i = 0; i < offsets.length; i++) {
                offsets[i] = at.get(i).longValue() * rate / 1000;
                int[] f = formats.get(i);
                end = Math.max(end, offsets[i] + (long) pcm.get(i).length / f[1] * rate / f[0]);
            }
            frames = end;
        }

        /// The track's length in frames (samples per channel).
        long frames() {
            return frames;
        }

        /// Writes the track in blocks, cut at the movie's end.
        void write(VideoWriter w, long movieMillis) throws IOException {
            long end = Math.min(frames, movieMillis * rate / 1000);
            // a second at a time, so a long talk never needs a buffer the length of the movie
            int block = Math.max(1, rate);
            for (long start = 0; start < end; start += block) {
                int n = (int) Math.min(block, end - start);
                w.writeAudio(mix(start, n), rate, channels, start * 1000 / rate);
            }
        }

        /// `n` frames of the mix from frame `start`.
        short[] mix(long start, int n) {
            int[] sum = new int[n * channels];
            for (int i = 0; i < pcm.size(); i++) {
                add(sum, start, n, pcm.get(i), formats.get(i), offsets[i]);
            }
            short[] out = new short[sum.length];
            for (int i = 0; i < sum.length; i++) {
                out[i] = (short) Math.max(-32768, Math.min(32767, sum[i]));
            }
            return out;
        }

        // resamples a segment linearly to the track's rate and adds in its part of the block
        private void add(int[] sum, long start, int n, short[] src, int[] fmt, long offset) {
            int srcCh = fmt[1];
            int srcFrames = src.length / srcCh;
            double step = fmt[0] / (double) rate;
            for (int k = Math.max(0, (int) Math.min(n, offset - start)); k < n; k++) {
                double pos = (start + k - offset) * step;
                int a = (int) pos;
                if (a >= srcFrames) {
                    return;
                }
                int b = Math.min(srcFrames - 1, a + 1);
                double wb = pos - a;
                for (int c = 0; c < channels; c++) {
                    double va;
                    double vb;
                    if (srcCh > channels) {
                        // more channels than the track: their average
                        va = 0;
                        vb = 0;
                        for (int q = 0; q < srcCh; q++) {
                            va += src[a * srcCh + q];
                            vb += src[b * srcCh + q];
                        }
                        va /= srcCh;
                        vb /= srcCh;
                    } else {
                        int sc = Math.min(c, srcCh - 1);
                        va = src[a * srcCh + sc];
                        vb = src[b * srcCh + sc];
                    }
                    sum[k * channels + c] += (int) Math.round(va * (1 - wb) + vb * wb);
                }
            }
        }
    }

    // decodes every narration segment; null when none decodes
    static SoundTrack decodeNarration(Recording r) {
        List<short[]> pcm = new ArrayList<short[]>();
        List<int[]> fmts = new ArrayList<int[]>();
        List<Long> at = new ArrayList<Long>();
        int rate = 0;
        int channels = 0;
        for (int i = 0; i < r.audioSegments(); i++) {
            Picture clip = r.audio(i);
            int[] fmt = new int[2];
            short[] samples = decode(clip.data(), clip.mimeType, fmt);
            if (samples != null && samples.length >= fmt[1]) {
                pcm.add(samples);
                fmts.add(fmt);
                at.add(Long.valueOf(r.audioAt(i)));
                rate = Math.max(rate, fmt[0]);
                channels = Math.max(channels, fmt[1]);
            }
        }
        return pcm.isEmpty() ? null : new SoundTrack(rate, Math.min(2, channels), pcm, fmts, at);
    }

    // a segment as 16 bit PCM, its rate and channels in fmt; null when it cannot be decoded
    private static short[] decode(byte[] data, String mime, int[] fmt) {
        int[] wav = wavFormat(data);
        if (wav != null) {
            int count = (Math.min(data.length, wav[3] + wav[4]) - wav[3]) / 2;
            short[] pcm = new short[count];
            for (int k = 0; k < count; k++) {
                int i = wav[3] + k * 2;
                pcm[k] = (short) ((data[i] & 0xff) | (data[i + 1] << 8));
            }
            fmt[0] = wav[0];
            fmt[1] = wav[1];
            return pcm;
        }
        VideoIO io = VideoIO.getVideoIO();
        if (io == null || data == null || data.length == 0) {
            return null;
        }
        VideoReader reader = null;
        try {
            // m4a/AAC and the other compressed formats: the platform's decoder
            reader = io.openReader(new ByteArrayInputStream(data), mime == null ? "audio/mp4" : mime);
            AudioBuffer b = reader == null ? null : reader.readAudio();
            if (b == null || b.getSize() <= 0 || b.getSampleRate() <= 0 || b.getNumChannels() <= 0) {
                return null;
            }
            float[] f = new float[b.getSize()];
            b.copyTo(f);
            short[] pcm = new short[f.length];
            for (int i = 0; i < f.length; i++) {
                pcm[i] = (short) Math.round(Math.max(-1f, Math.min(1f, f[i])) * 32767f);
            }
            fmt[0] = b.getSampleRate();
            fmt[1] = b.getNumChannels();
            return pcm;
        } catch (IOException e) {
            // a segment the platform cannot decode is left out of the sound track
            return null;
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (IOException e) {
                    // the samples are already read
                }
            }
        }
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

    // the movie's frames, painted by the show's own renderer and transition code at a
    // frame's time; a still (no transition or build moving) is painted once and reused
    private static final class Frames {
        private final Presentation p;
        final int width;
        final int height;
        private final SlideRenderer renderer = new SlideRenderer();
        private final Map<String, int[]> cache = new HashMap<String, int[]>();
        private final float scale;
        private final int x;
        private final int y;
        private long[] planned;
        private MagicMove magicMove;
        private Map<String, SlideRenderer.ElementState> fromStates;

        Frames(Presentation p, int width, int height) {
            this.p = p;
            this.width = Math.max(2, width);
            this.height = Math.max(2, height);
            scale = Math.min(this.width / p.width, this.height / p.height);
            x = Math.round((this.width - p.width * scale) / 2);
            y = Math.round((this.height - p.height * scale) / 2);
        }

        int[] frame(long[] seg, long u) {
            Slide s = p.slides.get((int) seg[SLIDE]);
            int step = (int) seg[STEP];
            boolean inTransition = seg[FROM] >= 0 && u < s.transition.duration;
            boolean moving = seg[ANIMATED] != 0 && u < SlideAnimation.stepDuration(s, step);
            if (inTransition || moving) {
                return paint(seg, s, step, u, inTransition);
            }
            String key = seg[SLIDE] + ":" + step;
            int[] argb = cache.get(key);
            if (argb == null) {
                argb = paint(seg, s, step, Long.MAX_VALUE / 4, false);
                // a long deck holds only the frames it is about to need
                if (cache.size() > 8) {
                    cache.clear();
                }
                cache.put(key, argb);
            }
            return argb;
        }

        private int[] paint(long[] seg, Slide s, int step, long u, boolean inTransition) {
            Image img = Image.createImage(width, height, 0xff000000);
            Graphics g = img.getGraphics();
            Map<String, SlideRenderer.ElementState> states = SlideAnimation.states(s, step,
                    seg[ANIMATED] != 0 ? u : Long.MAX_VALUE / 4);
            if (inTransition) {
                Slide from = p.slides.get((int) seg[FROM]);
                if (planned != seg) { //NOPMD CompareObjectsWithEquals - this step's plan, not an equal one
                    planned = seg;
                    fromStates = SlideAnimation.leavingStates(from);
                    magicMove = SlideAnimation.planFor(from, s);
                }
                SlideAnimation.paintTransitionAt(g, renderer, p, from, fromStates, s, states, x, y,
                        scale, u, magicMove);
            } else {
                renderer.paint(g, p, s, x, y, scale, states);
            }
            return img.getRGB();
        }
    }

    /// How long each slide and build stage is shown, or that the recorded narration times it.
    public static final class Options {
        long slideMillis = 5000;
        long buildMillis = 2000;
        boolean recorded;
        // the narration decoded once, for hasSoundTrack and write both
        private Recording decodedFor;
        private SoundTrack decoded;

        SoundTrack soundTrack(Presentation p) {
            Recording r = p.getRecording();
            if (r == null) {
                return null;
            }
            if (decodedFor != r) { //NOPMD CompareObjectsWithEquals - this recording, not an equal one
                decodedFor = r;
                decoded = decodeNarration(r);
            }
            return decoded;
        }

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
