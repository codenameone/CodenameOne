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
package com.codename1.wordprocessing;

import com.codename1.impl.office.ClipSource;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/// An immutable picture block: the original encoded image bytes, kept as they were read so a
/// document written back carries the same image, plus its displayed size in points.
public final class Picture implements Block, Inline {
    /// The block id.
    public final String id;

    /// The MIME type of `data()`, such as `image/png`; empty for a linked picture.
    public final String mimeType;

    /// The URL a linked picture names, as Markdown's `![alt](url)` or HTML's `<img src>`
    /// gives it; null for a picture that holds its own bytes. A linked picture has no bytes:
    /// HTML, Markdown and `.cn1doc` write the URL back, while DOCX, ODT, RTF, a page view and
    /// PDF export, which can only show an image they hold, leave its box empty or skip it.
    public final String source;

    /// The displayed width in points.
    public final float width;

    /// The displayed height in points.
    public final float height;

    /// Alternative text for readers that cannot show the picture.
    public final String description;

    /// Laid out in the line like a large character; the default.
    public static final String INLINE = "inline";

    /// The type a drawing carries in place of an image type.
    public static final String SHAPE_TYPE = "application/x-cn1-shape";

    /// Floats at a side of the column; text wraps around its box.
    public static final String SQUARE = "square";

    /// Floats on lines of its own; no text beside it.
    public static final String TOP_BOTTOM = "topAndBottom";

    /// Floats behind the text, which ignores it.
    public static final String BEHIND = "behind";

    /// Floats over the text, which ignores it.
    public static final String IN_FRONT = "inFront";

    /// Horizontal placement of a floating picture: at the left edge of the column.
    public static final String LEFT = "left";

    /// Horizontal placement of a floating picture: centered in the column.
    public static final String CENTER = "center";

    /// Horizontal placement of a floating picture: at the right edge of the column.
    public static final String RIGHT = "right";

    /// How text flows around the picture: `INLINE`, `SQUARE`, `TOP_BOTTOM`, `BEHIND` or
    /// `IN_FRONT`.
    public final String wrap;

    /// Where a floating picture sits across the column: `LEFT`, `CENTER` or `RIGHT`.
    public final String align;

    /// How far below the top of its anchor paragraph a floating picture starts, in points.
    public final float offsetY;

    /// A floating picture's distance in points from the left of the column, or NaN when the
    /// picture is placed by its `align` instead.
    public final float offsetX;

    /// The gap kept between a floating picture and the text wrapped around it, in points.
    public final float distance;

    /// Cropping, border, transparency, corrections and effects; never null.
    public final PictureFormat format;

    /// The drawing this picture shows instead of image bytes, or null for an image.
    public final DrawingShape shape;

    private final byte[] data;
    // the media left in its package (see streamed), or null when `data` holds the bytes
    private ClipSource stream;
    private static final byte[] STREAMED = new byte[0];

    // the markup the picture was read from; see Paragraph.markup
    MarkupSource markup;

    // wp:effectExtent and wp:cNvGraphicFramePr as the source wrote them, or null for Word's
    // defaults; an edited copy drops them with the rest of what was read
    String effectExtentXml;
    String frameLocksXml;
    // the run content (mc:AlternateContent, w:pict, w:object) of the main part as read, with
    // its relationship ids prefixed (see DocxReader.keptRun); written back while unedited
    String runXml;
    // the OpenDocument frame as read (see OdfFrames); written back while unedited
    OdfFrames.Kept odfKept;

    /// Creates a picture.
    ///
    /// #### Parameters
    ///
    /// - `id`: the block id
    ///
    /// - `data`: the encoded image; the array is copied
    ///
    /// - `mimeType`: its MIME type
    ///
    /// - `width`: the displayed width in points, greater than zero
    ///
    /// - `height`: the displayed height in points, greater than zero
    ///
    /// - `description`: alternative text, or null
    public Picture(String id, byte[] data, String mimeType, float width, float height,
            String description) {
        this(id, data, null, mimeType, width, height, description, INLINE, LEFT, 0, 9,
                PictureFormat.NONE, null, Float.NaN);
    }

    /// A sound or movie read from its package only when it is played or saved, so a
    /// presentation of large clips does not hold them in memory. [#data()] still answers
    /// the bytes, read whole; the writers and the slide show stream them through
    /// [#openStream()] instead.
    ///
    /// Not an end-user API: the presentation readers create these.
    ///
    /// #### Parameters
    ///
    /// - `id`: the block id
    /// - `source`: where the bytes are
    /// - `mimeType`: their MIME type
    /// - `width`: the displayed width in points, greater than zero
    /// - `height`: the displayed height in points, greater than zero
    ///
    /// #### Returns
    ///
    /// the picture
    public static Picture streamed(String id, ClipSource source, String mimeType, float width,
            float height) {
        if (source == null) {
            throw new IllegalArgumentException("A source is required");
        }
        Picture p = new Picture(id, STREAMED, null, mimeType, width, height, null, INLINE, LEFT,
                0, 9, PictureFormat.NONE, null, Float.NaN);
        p.stream = source;
        return p;
    }

    private Picture carry(Picture p) {
        p.stream = stream;
        return p;
    }

    /// Whether the bytes stay in the package until read; see
    /// [#streamed(String, ClipSource, String, float, float)].
    ///
    /// #### Returns
    ///
    /// true for a streamed picture
    public boolean isStreamed() {
        return stream != null;
    }

    /// Opens the bytes, from memory or from the package they were left in.
    ///
    /// #### Returns
    ///
    /// the bytes, which the caller closes
    ///
    /// #### Throws
    ///
    /// - `IOException`: when a streamed picture's file is gone or changed
    public InputStream openStream() throws IOException {
        return stream != null ? stream.open() : new ByteArrayInputStream(data);
    }

    /// The byte count, which for a streamed picture may pass what an int holds.
    ///
    /// #### Returns
    ///
    /// the byte count
    public long length() {
        return stream != null ? stream.length() : data.length;
    }

    /// A picture that names its image by URL instead of holding it.
    ///
    /// #### Parameters
    ///
    /// - `id`: the block id
    ///
    /// - `source`: the image URL, not empty
    ///
    /// - `width`: the displayed width in points, greater than zero
    ///
    /// - `height`: the displayed height in points, greater than zero
    ///
    /// - `description`: alternative text, or null
    ///
    /// #### Returns
    ///
    /// the picture
    public static Picture linked(String id, String source, float width, float height,
            String description) {
        if (source == null || source.length() == 0) {
            throw new IllegalArgumentException("Picture source is required");
        }
        return new Picture(id, new byte[0], source, "", width, height, description, INLINE, LEFT,
                0, 9, PictureFormat.NONE, null, Float.NaN);
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    private Picture(String id, byte[] data, String source, String mimeType, float width,
            float height, String description, String wrap, String align, float offsetY,
            float distance, PictureFormat format, DrawingShape shape, float offsetX) {
        if (id == null || id.length() == 0) {
            throw new IllegalArgumentException("Picture id is required");
        }
        if (shape == null && source == null && data != STREAMED && (data == null || data.length == 0)) {
            throw new IllegalArgumentException("Picture data is required");
        }
        if (Float.isNaN(width) || Float.isNaN(height) || width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid picture size");
        }
        this.id = id;
        this.data = copy(data);
        this.source = source;
        // the type is read from files and written into markup (a data: URL, a content type):
        // anything but a plain token is replaced by what the bytes say
        this.mimeType = source != null ? "" : isToken(mimeType) ? mimeType : sniff(data);
        this.width = width;
        this.height = height;
        this.description = description == null ? "" : description;
        this.wrap = SQUARE.equals(wrap) || TOP_BOTTOM.equals(wrap) || BEHIND.equals(wrap)
                || IN_FRONT.equals(wrap) ? wrap : INLINE;
        this.align = CENTER.equals(align) || RIGHT.equals(align) ? align : LEFT;
        // hostile values from a file must not push the picture off every page
        this.offsetY = Float.isNaN(offsetY) ? 0 : Math.max(-2000, Math.min(2000, offsetY));
        this.offsetX = Float.isNaN(offsetX) ? Float.NaN : Math.max(-2000, Math.min(2000, offsetX));
        this.distance = Float.isNaN(distance) ? 0 : Math.max(0, Math.min(72, distance));
        this.format = format == null ? PictureFormat.NONE : format;
        this.shape = shape;
    }

    /// A floating drawing: a shape or text box, in front of the text and anchored at the
    /// character it is inserted at.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// - `drawing`: what it draws
    ///
    /// - `width`: the width in points
    ///
    /// - `height`: the height in points
    ///
    /// #### Returns
    ///
    /// the picture
    public static Picture shape(String id, DrawingShape drawing, float width, float height) {
        if (drawing == null) {
            throw new IllegalArgumentException("The drawing is required");
        }
        return new Picture(id, new byte[0], null, SHAPE_TYPE, width, height, "", IN_FRONT, LEFT,
                0, 9, PictureFormat.NONE, drawing, Float.NaN);
    }

    /// A copy drawing something else.
    ///
    /// #### Parameters
    ///
    /// - `drawing`: the new drawing
    ///
    /// #### Returns
    ///
    /// the copy
    public Picture withShape(DrawingShape drawing) {
        if (drawing == null || shape == null) {
            throw new IllegalArgumentException("Only a drawing changes its drawing");
        }
        return carry(new Picture(id, data, source, mimeType, width, height, description, wrap, align,
                offsetY, distance, format, drawing, offsetX));
    }

    /// Whether the picture names its image by URL and holds no bytes.
    ///
    /// #### Returns
    ///
    /// true when `source` is set
    public boolean isLinked() {
        return source != null;
    }

    /// Whether the picture floats instead of sitting in a line.
    ///
    /// #### Returns
    ///
    /// true unless the wrap is `INLINE`
    public boolean isFloating() {
        return !INLINE.equals(wrap);
    }

    /// A copy placed differently.
    ///
    /// #### Parameters
    ///
    /// - `wrapMode`: `INLINE`, `SQUARE`, `TOP_BOTTOM`, `BEHIND` or `IN_FRONT`
    ///
    /// - `alignment`: `LEFT`, `CENTER` or `RIGHT`
    ///
    /// - `offset`: points below the top of the anchor paragraph
    ///
    /// - `gap`: points kept between the picture and wrapped text, 0 to 72
    ///
    /// #### Returns
    ///
    /// the copy
    public Picture withWrap(String wrapMode, String alignment, float offset, float gap) {
        return carry(new Picture(id, data, source, mimeType, width, height, description, wrapMode, alignment,
                offset, gap, format, shape, offsetX));
    }

    /// A copy placed a horizontal distance from the left of the column, which then wins over
    /// its alignment.
    ///
    /// #### Parameters
    ///
    /// - `value`: points from the column's left edge, or NaN to place it by its alignment
    ///
    /// #### Returns
    ///
    /// the copy
    public Picture withOffsetX(float value) {
        return carry(new Picture(id, data, source, mimeType, width, height, description, wrap, align,
                offsetY, distance, format, shape, value));
    }

    /// Whether a horizontal offset places this picture rather than its alignment.
    ///
    /// #### Returns
    ///
    /// true when `offsetX` is a number
    public boolean hasOffsetX() {
        return !Float.isNaN(offsetX);
    }

    /// A copy shown with another format.
    ///
    /// #### Parameters
    ///
    /// - `value`: the format; null for none
    ///
    /// #### Returns
    ///
    /// the copy
    public Picture withFormat(PictureFormat value) {
        return carry(new Picture(id, data, source, mimeType, width, height, description, wrap, align,
                offsetY, distance, value, shape, offsetX));
    }

    private static boolean isToken(String s) {
        if (s == null || s.length() == 0 || s.length() > 100) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || c == '/' || c == '.' || c == '+' || c == '-')) {
                return false;
            }
        }
        return true;
    }

    private static byte[] copy(byte[] b) {
        byte[] out = new byte[b.length];
        System.arraycopy(b, 0, out, 0, b.length);
        return out;
    }

    /// Guesses a MIME type from an image's leading bytes.
    ///
    /// #### Parameters
    ///
    /// - `b`: the encoded image
    ///
    /// #### Returns
    ///
    /// the MIME type, `application/octet-stream` when unknown
    static String sniff(byte[] b) {
        if (b.length > 3 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return "image/png";
        }
        if (b.length > 2 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8) {
            return "image/jpeg";
        }
        if (b.length > 3 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') {
            return "image/gif";
        }
        return "application/octet-stream";
    }

    /// The block id.
    ///
    /// #### Returns
    ///
    /// the id
    @Override
    public String id() {
        return id;
    }

    /// The file a streamed picture is read from, or null for one held in memory.
    ///
    /// #### Returns
    ///
    /// the path, or null
    public String streamFile() {
        return stream == null ? null : stream.file();
    }

    /// Reads this streamed picture from where `fresh` is read from, after a save replaced
    /// its file. Nothing happens unless both are streamed.
    ///
    /// #### Parameters
    ///
    /// - `fresh`: the same clip as read from the replacing file
    public void restreamFrom(Picture fresh) {
        if (stream != null && fresh != null && fresh.stream != null) {
            stream.moveTo(fresh.stream);
        }
    }

    /// The encoded image.
    ///
    /// #### Returns
    ///
    /// a copy of the bytes; empty for a linked picture
    public byte[] data() {
        if (stream != null) {
            // a caller that has not learned to stream: read whole, as it asked
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try {
                stream.copyTo(out);
            } catch (IOException e) {
                IllegalStateException err = new IllegalStateException(e.getMessage());
                err.initCause(e);
                throw err;
            }
            return out.toByteArray();
        }
        return copy(data);
    }

    /// The size of the encoded image.
    ///
    /// #### Returns
    ///
    /// the byte count
    public int dataLength() {
        if (stream != null) {
            return (int) Math.min(Integer.MAX_VALUE, stream.length());
        }
        return data.length;
    }

    /// A copy shown at another size.
    ///
    /// #### Parameters
    ///
    /// - `w`: the width in points
    ///
    /// - `h`: the height in points
    ///
    /// #### Returns
    ///
    /// the copy
    public Picture withSize(float w, float h) {
        return carry(new Picture(id, data, source, mimeType, w, h, description, wrap, align, offsetY,
                distance, format, shape, offsetX));
    }

    /// A copy with other alternative text, keeping the image or drawing, size, wrapping and
    /// format. Works for a drawing too, whose alternative text is written as the same `descr`
    /// (DOCX) or `svg:desc` (ODT) as a picture's.
    ///
    /// #### Parameters
    ///
    /// - `value`: the alternative text, or null for none
    ///
    /// #### Returns
    ///
    /// the copy
    public Picture withDescription(String value) {
        return carry(new Picture(id, data, source, mimeType, width, height, value, wrap, align, offsetY,
                distance, format, shape, offsetX));
    }

    /// A copy showing another image in the same place: the size, alternative text, wrapping and
    /// format are kept, so replacing a picture does not move the text around it.
    ///
    /// #### Parameters
    ///
    /// - `bytes`: the encoded image, not empty; the array is copied
    ///
    /// - `type`: its MIME type, or null to read it from the bytes
    ///
    /// #### Returns
    ///
    /// the copy, an embedded image even when this one was linked or a drawing
    public Picture withImage(byte[] bytes, String type) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("Picture data is required");
        }
        return new Picture(id, bytes, null, type, width, height, description, wrap, align, offsetY,
                distance, format, null, offsetX);
    }

    /// A copy with a different id.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new id
    ///
    /// #### Returns
    ///
    /// the copy
    @Override
    public Picture withId(String value) {
        Picture p = carry(new Picture(value, data, source, mimeType, width, height, description, wrap,
                align, offsetY, distance, format, shape, offsetX));
        p.markup = markup;
        p.effectExtentXml = effectExtentXml;
        p.frameLocksXml = frameLocksXml;
        p.runXml = runXml;
        return p;
    }

    /// Two pictures are equal when their id, bytes, source, type, size, description and placement
    /// are.
    ///
    /// #### Parameters
    ///
    /// - `o`: the other object
    ///
    /// #### Returns
    ///
    /// true when equal
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Picture)) {
            return false;
        }
        Picture p = (Picture) o;
        if (!id.equals(p.id) || !mimeType.equals(p.mimeType) || !description.equals(p.description)
                || Float.floatToIntBits(width) != Float.floatToIntBits(p.width)
                || Float.floatToIntBits(height) != Float.floatToIntBits(p.height)
                || data.length != p.data.length || !(source == null ? p.source == null : source.equals(p.source))
                || !wrap.equals(p.wrap) || !align.equals(p.align)
                || Float.floatToIntBits(offsetY) != Float.floatToIntBits(p.offsetY)
                || Float.floatToIntBits(offsetX) != Float.floatToIntBits(p.offsetX)
                || Float.floatToIntBits(distance) != Float.floatToIntBits(p.distance)
                || !format.equals(p.format)
                || !(shape == null ? p.shape == null : shape.equals(p.shape))
                || !(stream == null ? p.stream == null : stream.equals(p.stream))) {
            return false;
        }
        for (int i = 0; i < data.length; i++) {
            if (data[i] != p.data[i]) {
                return false;
            }
        }
        return true;
    }

    /// A hash consistent with `equals`.
    ///
    /// #### Returns
    ///
    /// the hash
    @Override
    public int hashCode() {
        return ((id.hashCode() * 31 + data.length) * 31 + format.hashCode()) * 31
                + (stream == null ? 0 : stream.hashCode());
    }

    /// A picture in a line reads as nothing in plain text.
    ///
    /// #### Returns
    ///
    /// the empty string
    @Override
    public String displayText() {
        return "";
    }
}
