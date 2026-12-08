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
package com.codename1.ai.edit;

import com.codename1.art.ArtDocument;
import com.codename1.art.ArtRenderer;
import com.codename1.art.Raster;
import com.codename1.art.RasterNode;
import com.codename1.media.AudioBuffer;
import com.codename1.media.VideoFrame;
import com.codename1.media.VideoIO;
import com.codename1.media.VideoReader;
import com.codename1.media.VideoWriter;
import com.codename1.media.VideoWriterBuilder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Renders a document's timeline to a video file: every frame is the document rendered by
/// `ArtRenderer` with each clip showing its frame for that moment, and the clips' audio is
/// mixed under it. Trimming, joining, transcoding, overlays and picture in picture are all
/// documents exported this way.
///
/// ```java
/// String input = FileSystemStorage.getInstance().getAppHomePath() + "in.mp4";
/// String output = FileSystemStorage.getInstance().getAppHomePath() + "out.mp4";
/// try {
///     RasterNode clip = VideoClips.open(input, 0);
///     ArtDocument doc = new ArtDocument(clip.getImage().getWidth(), clip.getImage().getHeight());
///     doc.getRoot().add(clip);
///     VideoClips.setRange(clip, 2000, 7000);            // keep seconds 2 to 7
///     VideoExporter.export(doc, new VideoWriterBuilder().path(output).frameRate(30));
/// } catch (IOException err) {
///     Log.e(err);
/// }
/// ```
///
/// Exporting blocks while it works; call it off the EDT, and do not edit the document
/// meanwhile -- the exporter renders a copy, but makes that copy when it starts.
public final class VideoExporter {

    /// Told how far an export got.
    public interface Progress {
        /// Called after each frame.
        ///
        /// #### Parameters
        ///
        /// - `millis`: timeline position written so far
        /// - `duration`: the timeline's length
        void onProgress(long millis, long duration);
    }

    private static final long AUDIO_CHUNK_MILLIS = 5000;

    private final Map<String, VideoReader> readers = new HashMap<String, VideoReader>();

    private VideoExporter() {
    }

    /// Exports the whole timeline.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document; it is not changed
    /// - `cfg`: output settings with the path set; a width or height of 0 uses the
    ///   document's size, a frame rate of 0 uses 30
    public static void export(ArtDocument doc, VideoWriterBuilder cfg) throws IOException {
        export(doc, cfg, null);
    }

    /// Exports the whole timeline, reporting progress.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document; it is not changed
    /// - `cfg`: output settings with the path set
    /// - `progress`: told after each frame, or null
    public static void export(ArtDocument doc, VideoWriterBuilder cfg, Progress progress) throws IOException {
        if (!VideoIO.isSupported()) {
            throw new IOException("Video is not supported on this platform");
        }
        ArtDocument copy = doc.copy();
        long duration = VideoClips.duration(copy);
        if (duration <= 0) {
            throw new IOException("The document has no video clips");
        }
        if (cfg.getWidth() <= 0 || cfg.getHeight() <= 0) {
            cfg.width(even(copy.getWidth())).height(even(copy.getHeight()));
        }
        if (cfg.getFrameRate() <= 0) {
            cfg.frameRate(30);
        }
        VideoExporter ex = new VideoExporter();
        try {
            ex.run(copy, cfg, duration, progress);
        } finally {
            ex.closeReaders();
        }
    }

    /// Shows, in a document, every clip's frame at a timeline position, hiding clips that do
    /// not play then. This is what an editor calls to preview a moment.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document to change
    /// - `millis`: the timeline position
    public static void seek(ArtDocument doc, long millis) throws IOException {
        VideoExporter ex = new VideoExporter();
        try {
            ex.showFrame(doc, millis);
        } finally {
            ex.closeReaders();
        }
    }

    private static int even(double v) {
        int i = (int) Math.round(v);
        return Math.max(2, i - (i & 1));
    }

    private void run(ArtDocument doc, VideoWriterBuilder cfg, long duration, Progress progress)
            throws IOException {
        int w = cfg.getWidth();
        int h = cfg.getHeight();
        double scale = Math.min(w / doc.getWidth(), h / doc.getHeight());
        VideoWriter writer = cfg.build();
        try {
            if (cfg.isHasAudio()) {
                writeAudio(doc, writer, cfg, duration);
            }
            double step = 1000.0 / cfg.getFrameRate();
            int frames = (int) Math.ceil(duration / step);
            int[] out = new int[w * h];
            for (int i = 0; i < frames; i++) {
                long t = (long) (i * step);
                showFrame(doc, t);
                Raster r = ArtRenderer.render(doc, scale);
                fit(r, out, w, h);
                writer.writeFrame(out, w, h, t);
                if (progress != null) {
                    progress.onProgress(t, duration);
                }
            }
        } finally {
            writer.close();
        }
    }

    private static void fit(Raster r, int[] out, int w, int h) {
        for (int i = 0; i < out.length; i++) {
            out[i] = 0xff000000;
        }
        int[] px = r.getPixels();
        int rw = r.getWidth();
        int cw = Math.min(w, rw);
        int ch = Math.min(h, r.getHeight());
        for (int y = 0; y < ch; y++) {
            for (int x = 0; x < cw; x++) {
                int p = px[y * rw + x];
                int a = p >>> 24;
                if (a == 255) {
                    out[y * w + x] = p;
                } else if (a > 0) {
                    out[y * w + x] = 0xff000000 | ((((p >> 16) & 0xff) * a / 255) << 16)
                            | ((((p >> 8) & 0xff) * a / 255) << 8) | ((p & 0xff) * a / 255);
                }
            }
        }
    }

    private void showFrame(ArtDocument doc, long t) throws IOException {
        List<RasterNode> clips = VideoClips.clips(doc);
        for (RasterNode n : clips) {
            boolean playing = t >= VideoClips.getStart(n) && t < VideoClips.getEnd(n);
            playing = playing && !VideoClips.isHidden(n);
            n.setVisible(playing);
            if (playing) {
                VideoReader r = reader(VideoClips.getSource(n));
                VideoFrame f = r.frameAt(VideoClips.getIn(n) + t - VideoClips.getStart(n));
                if (f != null) {
                    n.setImage(VideoClips.toRaster(f, r.getWidth(), r.getHeight()));
                }
            }
        }
    }

    private VideoReader reader(String path) throws IOException {
        VideoReader r = readers.get(path);
        if (r == null) {
            r = VideoIO.getVideoIO().openReader(path);
            readers.put(path, r);
        }
        return r;
    }

    private void closeReaders() {
        for (VideoReader r : readers.values()) {
            try {
                r.close();
            } catch (IOException ignored) {
                // closing is best effort; the export result is already decided
            }
        }
        readers.clear();
    }

    private void writeAudio(ArtDocument doc, VideoWriter writer, VideoWriterBuilder cfg, long duration)
            throws IOException {
        int rate = cfg.getSampleRate() > 0 ? cfg.getSampleRate() : 44100;
        int channels = cfg.getAudioChannels() > 0 ? cfg.getAudioChannels() : 2;
        long frames = duration * rate / 1000;
        if (frames <= 0) {
            return;
        }
        // Each source track is decoded once (VideoReader has no streaming audio API); the
        // timeline is mixed and written a few seconds at a time, so the mix buffer stays the
        // same size however long the export is.
        List<RasterNode> clips = new ArrayList<RasterNode>();
        List<AudioBuffer> buffers = new ArrayList<AudioBuffer>();
        Map<String, float[]> decoded = new HashMap<String, float[]>();
        for (RasterNode n : VideoClips.clips(doc)) {
            if (VideoClips.isHidden(n)) {
                continue;
            }
            String path = VideoClips.getSource(n);
            VideoReader r = reader(path);
            if (!r.hasAudio()) {
                continue;
            }
            AudioBuffer buf = r.readAudio();
            if (buf == null || buf.getSize() == 0) {
                continue;
            }
            if (!decoded.containsKey(path)) {
                float[] src = new float[buf.getSize()];
                buf.copyTo(src);
                decoded.put(path, src);
            }
            clips.add(n);
            buffers.add(buf);
        }
        if (clips.isEmpty()) {
            return;
        }
        long chunkFrames = (long) rate * AUDIO_CHUNK_MILLIS / 1000;
        float[] mix = new float[(int) (chunkFrames * channels)];
        short[] pcm = new short[mix.length];
        for (long first = 0; first < frames; first += chunkFrames) {
            int count = (int) Math.min(chunkFrames, frames - first);
            for (int i = 0; i < mix.length; i++) {
                mix[i] = 0;
            }
            long chunkMillis = first * 1000 / rate;
            for (int c = 0; c < clips.size(); c++) {
                RasterNode n = clips.get(c);
                AudioBuffer buf = buffers.get(c);
                mixClip(mix, rate, channels, decoded.get(VideoClips.getSource(n)), buf.getSampleRate(),
                        buf.getNumChannels(), VideoClips.getIn(n), VideoClips.getOut(n),
                        VideoClips.getStart(n), VideoClips.getVolume(n), first);
            }
            short[] out = count * channels == pcm.length ? pcm : new short[count * channels];
            for (int i = 0; i < out.length; i++) {
                float v = Math.max(-1f, Math.min(1f, mix[i]));
                out[i] = (short) (v * 32767);
            }
            writer.writeAudio(out, rate, channels, chunkMillis);
        }
    }

    /// Mixes the `[in, out)` part of `src` into `mix` at timeline position `start`, resampling
    /// linearly and mapping channels (mono is copied to every output channel).
    static void mixClip(float[] mix, int rate, int channels, float[] src, int srcRate, int srcChannels,
                        long in, long out, long start, float volume) {
        mixClip(mix, rate, channels, src, srcRate, srcChannels, in, out, start, volume, 0);
    }

    /// As above, for a mix buffer whose first frame is timeline frame `mixFirst`. The clip's
    /// position is converted to frames once, in absolute terms, so every chunk rounds it the
    /// same way and no source frame is repeated or dropped at a chunk boundary.
    static void mixClip(float[] mix, int rate, int channels, float[] src, int srcRate, int srcChannels,
                        long in, long out, long start, float volume, long mixFirst) {
        if (srcRate <= 0 || srcChannels <= 0) {
            return;
        }
        int srcFrames = src.length / srcChannels;
        int mixFrames = mix.length / channels;
        long first = start * rate / 1000 - mixFirst;
        long count = (out - in) * rate / 1000;
        double ratio = srcRate / (double) rate;
        double srcStart = in * (double) srcRate / 1000.0;
        for (long i = Math.max(0, -first); i < count; i++) {
            long dst = first + i;
            if (dst < 0) {
                continue;
            }
            if (dst >= mixFrames) {
                break;
            }
            double sp = srcStart + i * ratio;
            int s0 = (int) sp;
            if (s0 >= srcFrames) {
                break;
            }
            int s1 = Math.min(srcFrames - 1, s0 + 1);
            float frac = (float) (sp - s0);
            for (int c = 0; c < channels; c++) {
                int sc = srcChannels == 1 ? 0 : Math.min(c, srcChannels - 1);
                float a = src[s0 * srcChannels + sc];
                float b = src[s1 * srcChannels + sc];
                mix[(int) (dst * channels + c)] += (a + (b - a) * frac) * volume;
            }
        }
    }
}
