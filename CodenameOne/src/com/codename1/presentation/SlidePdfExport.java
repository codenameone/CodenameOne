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

import com.codename1.pdf.PdfCanvas;
import com.codename1.pdf.PdfDocument;
import com.codename1.pdf.PdfImage;
import com.codename1.pdf.PdfPage;
import com.codename1.pdf.PdfFont;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.geom.PathIterator;
import com.codename1.wordprocessing.LayoutItem;
import com.codename1.wordprocessing.Measurer;
import com.codename1.wordprocessing.PdfExport;
import com.codename1.wordprocessing.PdfMeasurer;
import com.codename1.wordprocessing.ScreenMeasurer;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.TextStyle;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// PDF export: one page per visible slide, at the slide's size in points, drawn by
/// `SlideRenderer` with a painter over `com.codename1.pdf.PdfCanvas`. Text is real PDF text
/// laid out with `PdfMeasurer` and drawn by `PdfExport.drawItems`, so it is selectable and
/// breaks exactly as a document's does.
public final class SlidePdfExport {

    private SlidePdfExport() {
    }

    static void write(Presentation p, OutputStream out) throws IOException {
        toPdf(p).save(out);
    }

    /// The presentation as a PDF document, one page per visible slide, for adding pages or
    /// metadata before saving.
    ///
    /// #### Parameters
    ///
    /// - `p`: the presentation
    ///
    /// #### Returns
    ///
    /// the document
    public static PdfDocument toPdf(Presentation p) {
        return toPdf(p, new Options());
    }

    /// Writes a presentation as a PDF with Keynote's export choices: presenter notes under
    /// each slide, a page for every stage of its builds, skipped slides, slide numbers and
    /// the date, and the quality pictures are kept at.
    ///
    /// #### Parameters
    ///
    /// - `p`: the presentation
    ///
    /// - `o`: the choices
    ///
    /// #### Returns
    ///
    /// the document
    public static PdfDocument toPdf(Presentation p, Options o) {
        PdfDocument pdf = new PdfDocument();
        PdfMeasurer fonts = new PdfMeasurer();
        Measurer layout = layoutMeasurer();
        Map<String, PdfImage> images = new HashMap<String, PdfImage>();
        float notesH = o.notes ? p.height * 0.6f : 0;
        int number = 0;
        for (Slide s : p.slides) {
            number++;
            if (s.hidden && !o.skipped) {
                continue;
            }
            int stages = o.buildStages ? SlideAnimation.clickSteps(s) : 0;
            for (int step = 0; step <= stages; step++) {
                PdfPage page = pdf.addPage(p.width, p.height + notesH);
                PdfCanvas c = page.getCanvas();
                Map<String, SlideRenderer.ElementState> states = o.buildStages
                        ? SlideAnimation.states(s, step, Long.MAX_VALUE / 4) : null;
                SlideRenderer.paintSlide(new Painter(page, c, fonts, layout, images, o.imageQuality), p, s, states);
                footer(c, p, o, number);
                if (o.notes) {
                    notes(c, p, s, notesH);
                }
            }
        }
        if (pdf.getPageCount() == 0) {
            pdf.addPage(p.width, p.height + notesH);
        }
        return pdf;
    }

    // the slide number at the bottom right and the date at the bottom left, over the slide
    private static void footer(PdfCanvas c, Presentation p, Options o, int number) {
        float size = Math.max(8, p.height / 40);
        float y = p.height - size * 0.8f;
        c.setFillColor(0x808080);
        c.setFont(PdfFont.HELVETICA, size);
        if (o.slideNumbers) {
            String n = Integer.toString(number);
            c.drawText(n, p.width - size * 1.2f - size * 0.55f * n.length(), y);
        }
        if (o.date != null && o.date.length() > 0) {
            c.drawText(o.date, size * 1.2f, y);
        }
    }

    // the presenter notes in the band under the slide, wrapped to its width
    private static void notes(PdfCanvas c, Presentation p, Slide s, float bandH) {
        c.setStrokeColor(0xc0c0c0);
        c.moveTo(0, p.height).lineTo(p.width, p.height).stroke();
        if (s.notes.isEmpty()) {
            return;
        }
        String text = new TextFrame(s.notes).plainText();
        float size = Math.max(9, p.height / 36);
        float margin = size * 2;
        TextStyle st = TextStyle.DEFAULT.withFont("Helvetica").withSize(size);
        PdfMeasurer m = new PdfMeasurer();
        c.setFillColor(0x202020);
        c.setFont(m.font(st), size);
        float y = p.height + margin + size;
        float limit = p.height + bandH - margin;
        List<String> lines = wrap(text, m, st, p.width - 2 * margin);
        for (String line : lines) {
            if (y > limit) {
                break;
            }
            c.drawText(line, margin, y);
            y += size * 1.3f;
        }
    }

    // The measurer a slide's text is laid out with in the PDF: the screen's own, so every
    // line break, baseline and run lands where the slide shows it and a shape drawn round
    // a line marks the same line on paper. The PDF's standard fonts then only draw the
    // glyphs. Laid out with their own metrics, a code listing in Menlo drifted a little
    // more each line (Menlo's line is 1.16 of its size on screen, the PDF's 1.2), about
    // 10 pixels by the box that marked one of its lines.
    static Measurer layoutMeasurer() {
        return new ScreenMeasurer();
    }

    // lines no wider than `width`, broken at spaces and at the text's own line breaks
    static List<String> wrap(String text, Measurer m, TextStyle st, float width) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        int n = text.length();
        while (start <= n) {
            int nl = text.indexOf('\n', start);
            int end = nl < 0 ? n : nl;
            String para = text.substring(start, end);
            StringBuilder line = new StringBuilder();
            int i = 0;
            while (i < para.length()) {
                int sp = para.indexOf(' ', i);
                String word = sp < 0 ? para.substring(i) : para.substring(i, sp + 1);
                if (line.length() > 0 && m.width(line.toString() + word.trim(), st) > width) {
                    out.add(line.toString().trim());
                    line.setLength(0);
                }
                line.append(word);
                i += word.length();
            }
            out.add(line.toString().trim());
            if (nl < 0) {
                break;
            }
            start = nl + 1;
        }
        return out;
    }

    /// Keynote's PDF export choices. The defaults are the plain export: each slide shown once
    /// as it ends, skipped slides left out, no notes, numbers or date, pictures as they are.
    public static final class Options {
        boolean notes;
        boolean buildStages;
        boolean skipped;
        boolean slideNumbers;
        String date;
        float imageQuality = 1;

        /// Puts each slide's presenter notes on its page, under the slide.
        ///
        /// #### Parameters
        ///
        /// - `value`: true to include the notes
        ///
        /// #### Returns
        ///
        /// these options
        public Options includeNotes(boolean value) {
            notes = value;
            return this;
        }

        /// Gives every stage of a slide's builds its own page, from nothing built to all of it.
        ///
        /// #### Parameters
        ///
        /// - `value`: true for a page per build stage
        ///
        /// #### Returns
        ///
        /// these options
        public Options eachBuildStage(boolean value) {
            buildStages = value;
            return this;
        }

        /// Includes the slides marked to be skipped in the show.
        ///
        /// #### Parameters
        ///
        /// - `value`: true to include them
        ///
        /// #### Returns
        ///
        /// these options
        public Options includeSkipped(boolean value) {
            skipped = value;
            return this;
        }

        /// Numbers each page with its slide's place in the deck.
        ///
        /// #### Parameters
        ///
        /// - `value`: true to number the slides
        ///
        /// #### Returns
        ///
        /// these options
        public Options slideNumbers(boolean value) {
            slideNumbers = value;
            return this;
        }

        /// Writes a date at the foot of every slide.
        ///
        /// #### Parameters
        ///
        /// - `value`: the date as it should read, or null for none
        ///
        /// #### Returns
        ///
        /// these options
        public Options date(String value) {
            date = value;
            return this;
        }

        /// The quality pictures are kept at: 1 keeps them as they are; less re-encodes every
        /// picture as a JPEG of that quality, for a smaller file.
        ///
        /// #### Parameters
        ///
        /// - `value`: from 0.1 to 1
        ///
        /// #### Returns
        ///
        /// these options
        public Options imageQuality(float value) {
            imageQuality = Math.max(0.1f, Math.min(1, value));
            return this;
        }
    }

    private static final class Painter implements SlidePainter {
        private final PdfPage page;
        private final PdfCanvas c;
        private final PdfMeasurer fonts;
        private final Measurer layout;
        private final boolean fitRuns;
        private final Map<String, PdfImage> images;
        private final float quality;
        private final float[] alphas = new float[64];
        private int depth;
        private float alpha = 1;

        Painter(PdfPage page, PdfCanvas c, PdfMeasurer fonts, Measurer layout,
                Map<String, PdfImage> images, float quality) {
            this.page = page;
            this.c = c;
            this.fonts = fonts;
            this.layout = layout;
            // text laid out by another measurer is drawn at its laid out widths
            fitRuns = layout != fonts; //NOPMD CompareObjectsWithEquals - the same measurer or not
            this.images = images;
            this.quality = quality;
        }

        @Override
        public Measurer measurer() {
            return layout;
        }

        @Override
        public void push(float cx, float cy, float rotation, float dx, float dy, float scale,
                float a, float[] clip) {
            c.save();
            if (depth < alphas.length) {
                alphas[depth] = alpha;
            }
            depth++;
            alpha *= a;
            if (rotation != 0 || dx != 0 || dy != 0 || scale != 1) {
                c.translate(cx + dx, cy + dy);
                if (rotation != 0) {
                    c.rotate(Math.toRadians(rotation));
                }
                if (scale != 1) {
                    c.scale(scale, scale);
                }
                c.translate(-cx, -cy);
            }
            if (clip != null) {
                c.rect(clip[0], clip[1], clip[2], clip[3]).clip();
            }
        }

        @Override
        public void pop() {
            c.restore();
            depth--;
            alpha = depth < alphas.length ? alphas[depth] : alpha;
        }

        private void path(GeneralPath path) {
            PathIterator it = path.getPathIterator();
            float[] k = new float[6];
            while (!it.isDone()) {
                switch (it.currentSegment(k)) {
                    case PathIterator.SEG_MOVETO:
                        c.moveTo(k[0], k[1]);
                        break;
                    case PathIterator.SEG_LINETO:
                        c.lineTo(k[0], k[1]);
                        break;
                    case PathIterator.SEG_QUADTO:
                        c.quadTo(k[0], k[1], k[2], k[3]);
                        break;
                    case PathIterator.SEG_CUBICTO:
                        c.curveTo(k[0], k[1], k[2], k[3], k[4], k[5]);
                        break;
                    default:
                        c.closePath();
                        break;
                }
                it.next();
            }
        }

        private void fillPath(GeneralPath p) {
            path(p);
            if (p.getWindingRule() == GeneralPath.WIND_EVEN_ODD) {
                c.fillEvenOdd();
            } else {
                c.fill();
            }
        }

        @Override
        public void fill(GeneralPath p, int color, float a) {
            c.setFillColor(color).setFillAlpha(clamp(a * alpha));
            fillPath(p);
        }

        @Override
        public void gradient(GeneralPath p, int from, int to, float angle, float a, float x,
                float y, float w, float h) {
            // the PDF writer has no shading objects: bands of solid color under the shape's
            // clip, fine enough that adjacent bands differ by under one color step
            c.save();
            path(p);
            c.clip();
            c.setFillAlpha(clamp(a * alpha));
            float[][] bands = SlideRenderer.gradientBands(x, y, w, h, angle, 48);
            for (int i = 0; i < bands.length; i++) {
                float[] q = bands[i];
                c.setFillColor(SlideRenderer.mix(from, to, (i + 0.5f) / bands.length));
                c.moveTo(q[0], q[1]).lineTo(q[2], q[3]).lineTo(q[4], q[5]).lineTo(q[6], q[7])
                        .closePath().fill();
            }
            c.restore();
        }

        @Override
        public void gradient(GeneralPath p, float[] positions, int[] colors, float angle,
                float a, float x, float y, float w, float h) {
            Fill f = Fill.gradient(positions, colors, angle, false);
            c.save();
            path(p);
            c.clip();
            c.setFillAlpha(clamp(a * alpha));
            float[][] bands = SlideRenderer.gradientBands(x, y, w, h, angle, 64);
            for (int i = 0; i < bands.length; i++) {
                float[] q = bands[i];
                c.setFillColor(f.colorAt((i + 0.5f) / bands.length));
                c.moveTo(q[0], q[1]).lineTo(q[2], q[3]).lineTo(q[4], q[5]).lineTo(q[6], q[7])
                        .closePath().fill();
            }
            c.restore();
        }

        @Override
        public void stroke(GeneralPath p, LineStyle line) {
            c.setStrokeColor(line.color).setStrokeAlpha(clamp(line.alpha * alpha))
                    .setLineWidth(Math.max(0.25f, line.width)).setLineCap(1).setLineJoin(1);
            if (LineStyle.DASH.equals(line.dash)) {
                c.setDash(new float[] {line.width * 4, line.width * 3}, 0);
            } else if (LineStyle.DOT.equals(line.dash)) {
                c.setDash(new float[] {line.width, line.width * 2}, 0);
            } else {
                c.setDash(null, 0);
            }
            path(p);
            c.stroke();
            c.setDash(null, 0);
        }

        // the picture re-encoded as a JPEG of that quality; as it was when it cannot be
        private static byte[] jpeg(byte[] data, float quality) {
            ImageIO io = ImageIO.getImageIO();
            if (io == null || !io.isFormatSupported(ImageIO.FORMAT_JPEG)) {
                return data;
            }
            try {
                Image img = Image.createImage(data, 0, data.length);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                io.save(img, out, ImageIO.FORMAT_JPEG, quality);
                byte[] b = out.toByteArray();
                return b.length > 0 && b.length < data.length ? b : data;
            } catch (IOException e) {
                return data;
            }
        }

        private PdfImage image(Picture p) {
            String key = p.id + ":" + p.dataLength() + ":" + p.hashCode();
            PdfImage img = images.get(key);
            if (img == null && !images.containsKey(key)) {
                if (!p.isLinked() && ("image/png".equals(p.mimeType)
                        || "image/jpeg".equals(p.mimeType))) {
                    try {
                        // only JPEGs are re-encoded: a PNG may be transparent, which JPEG loses
                        boolean reencode = quality < 1 && "image/jpeg".equals(p.mimeType);
                        img = PdfImage.create(reencode ? jpeg(p.data(), quality) : p.data());
                    } catch (IOException e) {
                        img = null;
                    }
                }
                images.put(key, img);
            }
            return img;
        }

        @Override
        public void picture(Picture p, float x, float y, float w, float h, float cl, float ct,
                float cr, float cb, boolean flipH, boolean flipV, float a) {
            PdfImage img = image(p);
            if (img == null) {
                c.setStrokeColor(0x9aa3ad).setStrokeAlpha(alpha).setLineWidth(0.5f)
                        .setDash(null, 0).strokeRect(x, y, w, h);
                return;
            }
            float fw = w / Math.max(0.01f, 1 - cl - cr);
            float fh = h / Math.max(0.01f, 1 - ct - cb);
            c.save();
            c.rect(x, y, w, h).clip();
            c.setFillAlpha(clamp(a * alpha));
            float ix = x - cl * fw;
            float iy = y - ct * fh;
            if (flipH || flipV) {
                c.translate(ix + fw / 2, iy + fh / 2);
                c.scale(flipH ? -1 : 1, flipV ? -1 : 1);
                c.translate(-(ix + fw / 2), -(iy + fh / 2));
            }
            c.drawImage(img, ix, iy, fw, fh);
            c.restore();
        }

        @Override
        public void text(List<LayoutItem> items, Measurer m, float x, float y, float s) {
            c.save();
            c.translate(x, y);
            if (s != 1) {
                c.scale(s, s);
            }
            c.setFillAlpha(alpha).setStrokeAlpha(alpha).setDash(null, 0);
            PdfExport.drawItems(page, c, items, fonts, fitRuns, images);
            c.restore();
        }

        @Override
        public void chart(ChartElement chart, float x, float y, float w, float h) {
            // vectors, so the chart's title and labels stay text; the group's fade
            // multiplies the alpha each drawing operation sets
            c.save();
            SlideRenderer.chartPdf(chart, c, x, y, w, h, alpha, fonts.getRegisteredFonts());
            c.restore();
        }

        private static float clamp(float a) {
            return Math.max(0, Math.min(1, a));
        }
    }
}
