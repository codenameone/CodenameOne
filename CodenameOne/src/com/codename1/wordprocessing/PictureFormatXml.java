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

import com.codename1.impl.xml.XmlScanner;

/// Writes and reads a `PictureFormat` in DrawingML (DOCX), OpenDocument graphic properties
/// (ODT) and the native format's attributes, kept apart from the readers and writers so they
/// change by a line each.
final class PictureFormatXml {
    private PictureFormatXml() {
    }

    private static String hex(int rgb) {
        String h = Integer.toHexString(0x1000000 | (rgb & 0xffffff));
        return h.substring(1);
    }

    private static int parseHex(String v) {
        if (v == null) {
            return -1;
        }
        String s = v.startsWith("#") ? v.substring(1) : v;
        if (s.length() != 6) {
            return -1;
        }
        try {
            return Integer.parseInt(s, 16);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------ DOCX

    /// Closes an `a:blip` start tag whose attributes are written, adding the blip effects, and
    /// writes the source rectangle that crops it.
    static void docxBlip(StringBuilder b, PictureFormat f) {
        if (f.transparency == 0 && !f.recolors()) {
            b.append("/>");
        } else {
            b.append('>');
            if (f.transparency > 0) {
                b.append("<a:alphaModFix amt=\"").append((100 - f.transparency) * 1000)
                        .append("\"/>");
            }
            if (f.grayscale) {
                b.append("<a:grayscl/>");
            }
            if (f.brightness != 0 || f.contrast != 0) {
                b.append("<a:lum bright=\"").append(f.brightness * 1000).append("\" contrast=\"")
                        .append(f.contrast * 1000).append("\"/>");
            }
            b.append("</a:blip>");
        }
        if (f.isCropped()) {
            b.append("<a:srcRect l=\"").append(f.cropLeft * 1000).append("\" t=\"")
                    .append(f.cropTop * 1000).append("\" r=\"").append(f.cropRight * 1000)
                    .append("\" b=\"").append(f.cropBottom * 1000).append("\"/>");
        }
    }

    /// The line and effect list that follow the geometry in `pic:spPr`.
    static void docxShapeProperties(StringBuilder b, PictureFormat f) {
        if (f.borderColor >= 0) {
            b.append("<a:ln w=\"").append(Math.round(f.borderWidth * 12700.0))
                    .append("\"><a:solidFill><a:srgbClr val=\"").append(hex(f.borderColor))
                    .append("\"/></a:solidFill></a:ln>");
        }
        if (f.shadow) {
            b.append("<a:effectLst><a:outerShdw blurRad=\"50800\" dist=\"38100\" dir=\"2700000\"")
                    .append(" algn=\"tl\" rotWithShape=\"0\"><a:srgbClr val=\"000000\"><a:alpha")
                    .append(" val=\"40000\"/></a:srgbClr></a:outerShdw></a:effectLst>");
        }
    }

    /// Collects a picture's format while a DrawingML drawing is read, one start tag at a time.
    static final class DocxState {
        private PictureFormat format = PictureFormat.NONE;
        private boolean lineColor;
        private float lineWidth;
        private boolean inLine;

        /// Reads one start tag of the drawing.
        void start(XmlScanner x) {
            String n = x.name;
            if ("srcRect".equals(n)) {
                format = format.withCrop(pct(x, "l"), pct(x, "t"), pct(x, "r"), pct(x, "b"));
            } else if ("alphaModFix".equals(n)) {
                format = format.withTransparency(100 - pct(x, "amt"));
            } else if ("grayscl".equals(n)) {
                format = format.withGrayscale(true);
            } else if ("lum".equals(n)) {
                format = format.withCorrections(pct(x, "bright"), pct(x, "contrast"));
            } else if ("ln".equals(n)) {
                inLine = true;
                lineWidth = (float) (x.doubleAttr("w", 9525) / 12700);
            } else if ("srgbClr".equals(n) && inLine && !lineColor) {
                lineColor = true;
                format = format.withBorder(parseHex(x.attr("val")), lineWidth);
            } else if ("noFill".equals(n) && inLine) {
                inLine = false;
            } else if ("effectLst".equals(n)) {
                inLine = false;
            } else if ("outerShdw".equals(n)) {
                inLine = false;
                format = format.withShadow(true);
            }
        }

        private static int pct(XmlScanner x, String attr) {
            double v = x.doubleAttr(attr, 0);
            return Double.isNaN(v) ? 0 : (int) Math.round(v / 1000);
        }

        /// The format read so far.
        PictureFormat format() {
            return format;
        }
    }

    // ------------------------------------------------------------------ ODT

    /// The attributes of `style:graphic-properties` that carry a format, each with a leading
    /// space, for a frame shown `width` by `height` points.
    static String odtProperties(PictureFormat f, float width, float height) {
        StringBuilder k = new StringBuilder();
        if (f.isCropped()) {
            float ow = width * 100f / (100 - f.cropLeft - f.cropRight);
            float oh = height * 100f / (100 - f.cropTop - f.cropBottom);
            k.append(" fo:clip=\"rect(").append(Ids.fmt(oh * f.cropTop / 100)).append("pt, ")
                    .append(Ids.fmt(ow * f.cropRight / 100)).append("pt, ")
                    .append(Ids.fmt(oh * f.cropBottom / 100)).append("pt, ")
                    .append(Ids.fmt(ow * f.cropLeft / 100)).append("pt)\"");
        }
        if (f.borderColor >= 0) {
            k.append(" fo:border=\"").append(Ids.fmt(f.borderWidth)).append("pt solid #")
                    .append(hex(f.borderColor)).append('"');
        }
        if (f.transparency > 0) {
            k.append(" draw:image-opacity=\"").append(100 - f.transparency).append("%\"");
        }
        if (f.brightness != 0) {
            k.append(" draw:luminance=\"").append(f.brightness).append("%\"");
        }
        if (f.contrast != 0) {
            k.append(" draw:contrast=\"").append(f.contrast).append("%\"");
        }
        if (f.grayscale) {
            k.append(" draw:color-mode=\"greyscale\"");
        }
        if (f.shadow) {
            k.append(" style:shadow=\"#808080 3pt 3pt\"");
        }
        return k.toString();
    }

    /// Reads the format of a `style:graphic-properties` element, all but the crop, which needs
    /// the frame size: see `odtCrop`.
    static PictureFormat odtRead(XmlScanner x) {
        PictureFormat f = PictureFormat.NONE;
        String border = x.attr("border");
        if (border != null) {
            int hash = border.indexOf('#');
            int space = border.indexOf(' ');
            if (hash >= 0 && space > 0) {
                f = f.withBorder(parseHex(border.substring(hash, Math.min(border.length(),
                        hash + 7))), OdtReader.length(border.substring(0, space), 0));
            }
        }
        String op = x.attr("image-opacity");
        if (op != null) {
            f = f.withTransparency(100 - percent(op, 100));
        }
        f = f.withCorrections(percent(x.attr("luminance"), 0), percent(x.attr("contrast"), 0));
        String mode = x.attr("color-mode");
        f = f.withGrayscale("greyscale".equals(mode) || "grayscale".equals(mode));
        String shadow = x.attr("shadow");
        return f.withShadow(shadow != null && shadow.length() > 0 && !"none".equals(shadow));
    }

    private static int percent(String v, int fallback) {
        if (v == null) {
            return fallback;
        }
        String s = v.trim();
        if (s.endsWith("%")) {
            s = s.substring(0, s.length() - 1);
        }
        try {
            return (int) Math.round(Double.parseDouble(s));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /// Adds the crop of an `fo:clip` value to a format, for a frame shown `width` by `height`.
    static PictureFormat odtCrop(PictureFormat f, String clip, float width, float height) {
        if (clip == null) {
            return f;
        }
        int open = clip.indexOf('(');
        int close = clip.indexOf(')');
        if (open < 0 || close < open) {
            return f;
        }
        float[] v = new float[4];
        int n = 0;
        int start = open + 1;
        for (int i = start; i <= close && n < 4; i++) {
            char c = clip.charAt(i);
            if (c == ',' || i == close) {
                v[n++] = Math.max(0, OdtReader.length(clip.substring(start, i).trim(), 0));
                start = i + 1;
            }
        }
        if (n != 4) {
            return f;
        }
        float ow = width + v[1] + v[3];
        float oh = height + v[0] + v[2];
        if (ow <= 0 || oh <= 0) {
            return f;
        }
        return f.withCrop(Math.round(v[3] * 100 / ow), Math.round(v[0] * 100 / oh),
                Math.round(v[1] * 100 / ow), Math.round(v[2] * 100 / oh));
    }

    // ------------------------------------------------------------------ native

    /// The format as one compact attribute value, empty for none.
    static String nativeValue(PictureFormat f) {
        if (f.isNone()) {
            return "";
        }
        return f.cropLeft + " " + f.cropTop + " " + f.cropRight + " " + f.cropBottom + " "
                + f.borderColor + " " + Ids.fmt(f.borderWidth) + " " + f.transparency + " "
                + f.brightness + " " + f.contrast + " " + (f.grayscale ? 1 : 0) + " "
                + (f.shadow ? 1 : 0);
    }

    /// Reads `nativeValue`; anything malformed reads as no format.
    static PictureFormat nativeRead(String v) {
        if (v == null || v.length() == 0) {
            return PictureFormat.NONE;
        }
        double[] n = new double[11];
        int count = 0;
        int start = 0;
        try {
            for (int i = 0; i <= v.length() && count < 11; i++) {
                if (i == v.length() || v.charAt(i) == ' ') {
                    if (i > start) {
                        n[count++] = Double.parseDouble(v.substring(start, i));
                    }
                    start = i + 1;
                }
            }
        } catch (NumberFormatException e) {
            return PictureFormat.NONE;
        }
        if (count != 11) {
            return PictureFormat.NONE;
        }
        return PictureFormat.NONE.withCrop((int) n[0], (int) n[1], (int) n[2], (int) n[3])
                .withBorder((int) n[4], (float) n[5]).withTransparency((int) n[6])
                .withCorrections((int) n[7], (int) n[8]).withGrayscale(n[9] != 0)
                .withShadow(n[10] != 0);
    }
}
