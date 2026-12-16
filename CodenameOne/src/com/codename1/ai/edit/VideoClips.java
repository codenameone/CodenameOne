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
import com.codename1.art.ArtNode;
import com.codename1.art.GroupNode;
import com.codename1.art.Raster;
import com.codename1.art.RasterNode;
import com.codename1.media.VideoFrame;
import com.codename1.media.VideoIO;
import com.codename1.media.VideoReader;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Video clips on the timeline of an `ArtDocument`.
///
/// A clip is a `RasterNode` whose attributes name a video file and say which part of it
/// plays when: `in` and `out` are positions in the file, `start` is where the clip begins
/// on the timeline, all in milliseconds. The node shows the clip's current frame, so a clip
/// is moved, scaled, masked and given effects like any image layer, and `NativeFormat`
/// saves the timing with the document. Overlapping clips stack in layer order, which is
/// how picture in picture and overlays are made.
public final class VideoClips {
    /// Attribute holding the video's file path.
    public static final String SOURCE = "cn1.clip.src";
    /// Attribute holding the first played position in the file, in milliseconds.
    public static final String IN = "cn1.clip.in";
    /// Attribute holding the position in the file where playing stops, in milliseconds.
    public static final String OUT = "cn1.clip.out";
    /// Attribute holding the timeline position where the clip starts, in milliseconds.
    public static final String START = "cn1.clip.start";
    /// Attribute holding the clip's audio volume, 0 to 1.
    public static final String VOLUME = "cn1.clip.volume";
    /// Attribute set to `true` when the user hid the clip.
    public static final String HIDDEN = "cn1.clip.hidden";

    private VideoClips() {
    }

    /// Opens a video and creates a clip layer for all of it, showing its first frame.
    ///
    /// #### Parameters
    ///
    /// - `path`: a `FileSystemStorage` path
    /// - `start`: where it starts on the timeline, in milliseconds
    ///
    /// #### Returns
    ///
    /// the layer; add it to the document
    public static RasterNode open(String path, long start) throws IOException {
        if (!VideoIO.isSupported()) {
            throw new IOException("Video is not supported on this platform");
        }
        VideoReader r = VideoIO.getVideoIO().openReader(path);
        try {
            VideoFrame f = r.frameAt(0);
            RasterNode n = new RasterNode(toRaster(f, r.getWidth(), r.getHeight()));
            n.setAttribute(SOURCE, path);
            n.setAttribute(IN, "0");
            n.setAttribute(OUT, String.valueOf(r.getDurationMillis()));
            n.setAttribute(START, String.valueOf(Math.max(0, start)));
            int slash = path.lastIndexOf('/');
            n.setName(slash < 0 ? path : path.substring(slash + 1));
            return n;
        } finally {
            r.close();
        }
    }

    static Raster toRaster(VideoFrame f, int w, int h) {
        if (f == null) {
            return new Raster(0, 0, w, h);
        }
        return new Raster(0, 0, f.getWidth(), f.getHeight(), f.getARGB());
    }

    /// True when the user hid a clip (see `setHidden`).
    ///
    /// #### Parameters
    ///
    /// - `n`: a layer
    public static boolean isHidden(ArtNode n) {
        return "true".equals(n.getAttribute(HIDDEN));
    }

    /// Records whether the user hid a clip. A clip's visibility flag is rewritten for every
    /// frame shown (it is off whenever the clip does not play), so the user's choice lives in
    /// this attribute instead and showing a frame honours it.
    ///
    /// #### Parameters
    ///
    /// - `n`: the clip
    /// - `hidden`: true to keep it out of every frame
    public static void setHidden(ArtNode n, boolean hidden) {
        n.setAttribute(HIDDEN, hidden ? "true" : null);
    }

    /// True when `n` is a clip.
    ///
    /// #### Parameters
    ///
    /// - `n`: a layer
    public static boolean isClip(ArtNode n) {
        return n instanceof RasterNode && n.getAttribute(SOURCE) != null;
    }

    /// The clip's file.
    ///
    /// #### Parameters
    ///
    /// - `n`: a clip
    public static String getSource(ArtNode n) {
        return n.getAttribute(SOURCE);
    }

    /// The first played position in the file.
    ///
    /// #### Parameters
    ///
    /// - `n`: a clip
    public static long getIn(ArtNode n) {
        return attr(n, IN, 0);
    }

    /// Where playing stops in the file.
    ///
    /// #### Parameters
    ///
    /// - `n`: a clip
    public static long getOut(ArtNode n) {
        return attr(n, OUT, 0);
    }

    /// Where the clip starts on the timeline.
    ///
    /// #### Parameters
    ///
    /// - `n`: a clip
    public static long getStart(ArtNode n) {
        return attr(n, START, 0);
    }

    /// Where the clip ends on the timeline.
    ///
    /// #### Parameters
    ///
    /// - `n`: a clip
    public static long getEnd(ArtNode n) {
        return getStart(n) + Math.max(0, getOut(n) - getIn(n));
    }

    /// The clip's volume, 0 to 1.
    ///
    /// #### Parameters
    ///
    /// - `n`: a clip
    public static float getVolume(ArtNode n) {
        String v = n.getAttribute(VOLUME);
        if (v == null) {
            return 1f;
        }
        try {
            return Float.parseFloat(v);
        } catch (NumberFormatException e) {
            return 1f;
        }
    }

    /// Sets which part of the file plays. Change it inside `ArtModel.edit` to make it undoable.
    ///
    /// #### Parameters
    ///
    /// - `n`: a clip
    /// - `in`: first played position, milliseconds
    /// - `out`: where playing stops, milliseconds, after `in`
    public static void setRange(ArtNode n, long in, long out) {
        if (in < 0 || out <= in) {
            throw new IllegalArgumentException("Clip range must have 0 <= in < out");
        }
        n.setAttribute(IN, String.valueOf(in));
        n.setAttribute(OUT, String.valueOf(out));
    }

    /// Moves the clip on the timeline.
    ///
    /// #### Parameters
    ///
    /// - `n`: a clip
    /// - `start`: new start, milliseconds
    public static void setStart(ArtNode n, long start) {
        n.setAttribute(START, String.valueOf(Math.max(0, start)));
    }

    /// Sets the clip's volume.
    ///
    /// #### Parameters
    ///
    /// - `n`: a clip
    /// - `volume`: 0 (silent) to 1
    public static void setVolume(ArtNode n, float volume) {
        n.setAttribute(VOLUME, String.valueOf(Math.max(0f, Math.min(1f, volume))));
    }

    /// Every clip of the document, in layer order, bottom first.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    public static List<RasterNode> clips(ArtDocument doc) {
        List<RasterNode> out = new ArrayList<RasterNode>();
        collect(doc.getRoot(), out);
        return out;
    }

    private static void collect(GroupNode g, List<RasterNode> out) {
        for (ArtNode n : g.getChildren()) {
            if (isClip(n)) {
                out.add((RasterNode) n);
            } else if (n instanceof GroupNode) {
                collect((GroupNode) n, out);
            }
        }
    }

    /// The timeline's length: where the last clip ends; 0 for a still document.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    public static long duration(ArtDocument doc) {
        long d = 0;
        for (RasterNode n : clips(doc)) {
            if (!isHidden(n)) {
                d = Math.max(d, getEnd(n));
            }
        }
        return d;
    }

    private static long attr(ArtNode n, String key, long def) {
        String v = n.getAttribute(key);
        if (v == null) {
            return def;
        }
        try {
            return (long) Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
