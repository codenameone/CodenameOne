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

import com.codename1.wordprocessing.Picture;

/// A picture on a slide, optionally cropped and outlined. The image is a word processing
/// `Picture`, so it is decoded, cached and exported by the same code a document's pictures
/// use.
public final class PictureElement extends SlideElement {
    /// The image.
    public final Picture picture;

    /// The fraction of the image cut from the left, 0 to 1.
    public final float cropLeft;

    /// The fraction cut from the top.
    public final float cropTop;

    /// The fraction cut from the right.
    public final float cropRight;

    /// The fraction cut from the bottom.
    public final float cropBottom;

    /// The outline.
    public final LineStyle line;

    /// The video or sound the picture is the poster of, played when the slide is presented, or
    /// null for a still picture. It is a `Picture` only as a holder of bytes and a MIME type.
    public final Picture media;

    /// A picture filling a box.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// - `picture`: the image, not null
    ///
    /// - `x`: left edge in points
    ///
    /// - `y`: top edge
    ///
    /// - `width`: width
    ///
    /// - `height`: height
    public PictureElement(String id, Picture picture, float x, float y, float width,
            float height) {
        this(id, null, picture, x, y, width, height, 0, false, false, 0, 0, 0, 0, null);
    }

    /// A picture with every property.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// - `name`: a name, or null
    ///
    /// - `picture`: the image
    ///
    /// - `x`: left edge
    ///
    /// - `y`: top edge
    ///
    /// - `width`: width
    ///
    /// - `height`: height
    ///
    /// - `rotation`: degrees clockwise
    ///
    /// - `flipH`: mirrored horizontally
    ///
    /// - `flipV`: mirrored vertically
    ///
    /// - `cropLeft`: fraction cut from the left
    ///
    /// - `cropTop`: fraction cut from the top
    ///
    /// - `cropRight`: fraction cut from the right
    ///
    /// - `cropBottom`: fraction cut from the bottom
    ///
    /// - `line`: the outline, or null
    public PictureElement(String id, String name, Picture picture, float x, float y,
            float width, float height, float rotation, boolean flipH, boolean flipV,
            float cropLeft, float cropTop, float cropRight, float cropBottom, LineStyle line) {
        this(id, name, picture, x, y, width, height, rotation, flipH, flipV, cropLeft, cropTop, cropRight,
                cropBottom, line, null);
    }

    private PictureElement(String id, String name, Picture picture, float x, float y,
            float width, float height, float rotation, boolean flipH, boolean flipV,
            float cropLeft, float cropTop, float cropRight, float cropBottom, LineStyle line, Picture media) {
        super(id, name, x, y, width, height, rotation, flipH, flipV);
        if (picture == null) {
            throw new IllegalArgumentException("A picture element needs a picture");
        }
        this.picture = picture;
        this.cropLeft = crop(cropLeft);
        this.cropTop = crop(cropTop);
        this.cropRight = crop(cropRight);
        this.cropBottom = crop(cropBottom);
        this.line = line == null ? LineStyle.NONE : line;
        this.media = media;
    }

    private static float crop(float f) {
        return Float.isNaN(f) || f < 0 ? 0 : f > 0.99f ? 0.99f : f;
    }

    /// True when part of the image is cut away.
    ///
    /// #### Returns
    ///
    /// true when cropped
    public boolean isCropped() {
        return cropLeft > 0 || cropTop > 0 || cropRight > 0 || cropBottom > 0;
    }

    @Override
    public SlideElement withTransform(float nx, float ny, float nw, float nh, float rot,
            boolean fh, boolean fv) {
        return keepLink(new PictureElement(id, name, picture, nx, ny, nw, nh, rot, fh, fv, cropLeft,
                cropTop, cropRight, cropBottom, line, media).keepObject(object).keepClipSource(clipSource).keepPlayback(playback));
    }

    @Override
    public SlideElement withId(String value) {
        return keepLink(new PictureElement(value, name, picture, x, y, width, height, rotation, flipH,
                flipV, cropLeft, cropTop, cropRight, cropBottom, line, media).keepObject(object).keepClipSource(clipSource).keepPlayback(playback));
    }

    /// This picture cropped.
    ///
    /// #### Parameters
    ///
    /// - `l`: fraction from the left
    ///
    /// - `t`: from the top
    ///
    /// - `r`: from the right
    ///
    /// - `b`: from the bottom
    ///
    /// #### Returns
    ///
    /// the picture element
    public PictureElement withCrop(float l, float t, float r, float b) {
        return keepLink(new PictureElement(id, name, picture, x, y, width, height, rotation, flipH, flipV,
                l, t, r, b, line, media).keepObject(object).keepClipSource(clipSource).keepPlayback(playback));
    }

    /// A copy that plays a clip, the picture being its poster.
    ///
    /// #### Parameters
    ///
    /// - `value`: the clip's bytes and MIME type (`video/mp4`...), or null for a still picture
    ///
    /// #### Returns
    ///
    /// the copy
    public PictureElement withMedia(Picture value) {
        return keepLink(new PictureElement(id, name, picture, x, y, width, height, rotation, flipH, flipV,
                cropLeft, cropTop, cropRight, cropBottom, line, value));
    }

    /// A copy whose clip plays only part of itself, or plays over and over. Ignored by a
    /// picture that plays nothing.
    ///
    /// #### Parameters
    ///
    /// - `start`: where playing starts, in seconds from the clip's beginning
    ///
    /// - `end`: where playing stops, in seconds from the clip's beginning, or 0 for its end
    ///
    /// - `loop`: true to start again from `start` whenever playing reaches `end`
    ///
    /// #### Returns
    ///
    /// the copy
    public PictureElement withPlayback(float start, float end, boolean loop) {
        float s = Float.isNaN(start) || start < 0 ? 0 : start;
        float e = Float.isNaN(end) || end <= s ? 0 : end;
        Playback pb = s == 0 && e == 0 && !loop ? null : new Playback(s, e, loop);
        return keepLink(new PictureElement(id, name, picture, x, y, width, height, rotation, flipH, flipV,
                cropLeft, cropTop, cropRight, cropBottom, line, media)).keepObject(object)
                .keepClipSource(clipSource).keepPlayback(pb);
    }

    /// Where the clip starts playing, in seconds from its beginning.
    ///
    /// #### Returns
    ///
    /// 0 unless `withPlayback` trimmed the clip's start
    public float getMediaStart() {
        return playback == null ? 0 : playback.start;
    }

    /// Where the clip stops playing, in seconds from its beginning.
    ///
    /// #### Returns
    ///
    /// 0 when it plays to its end
    public float getMediaEnd() {
        return playback == null ? 0 : playback.end;
    }

    /// Whether the clip starts again whenever it reaches its end.
    ///
    /// #### Returns
    ///
    /// true when it loops
    public boolean isMediaLoop() {
        return playback != null && playback.loop;
    }

    // a trim or a loop, set only on a fresh copy before anyone else holds it
    private Playback playback;

    private PictureElement keepPlayback(Playback value) {
        playback = value;
        return this;
    }

    private static final class Playback {
        final float start;
        final float end;
        final boolean loop;

        Playback(float start, float end, boolean loop) {
            this.start = start;
            this.end = end;
            this.loop = loop;
        }
    }

    // set only on a fresh copy, by withOdfObject and keepObject, before anyone else holds it
    private OdfObject object;

    private PictureElement keepObject(OdfObject value) {
        object = value;
        return this;
    }

    /// The parts of an OpenDocument embedded object (a formula, a drawing, a spreadsheet) this
    /// picture is the replacement image of, carried as read so the object comes back while the
    /// picture is not replaced. Package paths, their bytes (null for a directory entry) and
    /// their manifest media types; `dir` is the object's directory, without a trailing slash.
    static final class OdfObject {
        final String dir;
        final String[] paths;
        final byte[][] data;
        final String[] types;

        OdfObject(String dir, String[] paths, byte[][] data, String[] types) {
            this.dir = dir;
            this.paths = paths;
            this.data = data;
            this.types = types;
        }
    }

    PictureElement withOdfObject(OdfObject value) {
        return keepLink(new PictureElement(id, name, picture, x, y, width, height, rotation, flipH, flipV,
                cropLeft, cropTop, cropRight, cropBottom, line, media)).keepObject(value).keepClipSource(clipSource)
                .keepPlayback(playback);
    }

    /// Where an OpenDocument clip came from, carried as read so it is written back under its own
    /// name: `path` is the clip's package path, `names`/`values` its `draw:param`s, and the
    /// parts beside it that it may reference relatively (a glTF model's buffers and textures)
    /// with their bytes and manifest types. `clip` is the media picture it describes and
    /// `placeholder` the picture drawn for a frame that had no poster image; both are compared
    /// by identity, so a replaced clip or poster falls back to the model.
    static final class ClipSource {
        final Picture clip;
        final String path;
        final String[] names;
        final String[] values;
        final String[] paths;
        final byte[][] data;
        final String[] types;
        final Picture placeholder;

        ClipSource(Picture clip, String path, String[] names, String[] values, String[] paths,
                byte[][] data, String[] types, Picture placeholder) {
            this.clip = clip;
            this.path = path;
            this.names = names;
            this.values = values;
            this.paths = paths;
            this.data = data;
            this.types = types;
            this.placeholder = placeholder;
        }
    }

    // set only on a fresh copy, before anyone else holds it
    private ClipSource clipSource;

    PictureElement keepClipSource(ClipSource value) {
        clipSource = value;
        return this;
    }

    /// The clip's source when it still describes this element's clip, else null.
    ClipSource getClipSource() {
        return clipSource != null && clipSource.clip == media ? clipSource : null; //NOPMD CompareObjectsWithEquals - identity says the clip was not replaced
    }

    /// Whether the picture is only the placeholder drawn for a clip read without a poster.
    boolean isPlaceholderPoster() {
        ClipSource c = getClipSource();
        return c != null && c.placeholder != null && c.placeholder == picture; //NOPMD CompareObjectsWithEquals - identity says the poster was not replaced
    }

    OdfObject getOdfObject() {
        return object;
    }

    /// Whether the picture is the poster of a clip.
    ///
    /// #### Returns
    ///
    /// true when it plays media
    public boolean isMedia() {
        return media != null;
    }

    @Override
    public String plainText() {
        return picture.description == null ? "" : picture.description;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof PictureElement)) {
            return false;
        }
        PictureElement p = (PictureElement) o;
        return sameFrame(p) && picture.equals(p.picture) && Float.floatToIntBits(cropLeft) == Float.floatToIntBits(p.cropLeft)
                && Float.floatToIntBits(cropTop) == Float.floatToIntBits(p.cropTop) && Float.floatToIntBits(cropRight) == Float.floatToIntBits(p.cropRight) && Float.floatToIntBits(cropBottom) == Float.floatToIntBits(p.cropBottom)
                && line.equals(p.line) && (media == null ? p.media == null : media.equals(p.media))
                && Float.floatToIntBits(getMediaStart()) == Float.floatToIntBits(p.getMediaStart())
                && Float.floatToIntBits(getMediaEnd()) == Float.floatToIntBits(p.getMediaEnd())
                && isMediaLoop() == p.isMediaLoop();
    }

    @Override
    public int hashCode() {
        return frameHash() * 31 + picture.hashCode();
    }
}
