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

import com.codename1.pdf.PdfCanvas;
import com.codename1.pdf.PdfDocument;
import com.codename1.pdf.PdfFont;
import com.codename1.pdf.PdfImage;
import com.codename1.pdf.PdfPage;
import com.codename1.presentation.ShapeGeometry;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.geom.PathIterator;

import java.io.IOException;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Writes a laid out document as PDF, page for page as `DocumentView` shows it.
///
/// ```java
/// DocumentModel model = new DocumentModel(new Document());
/// model.insertBlock(0, new Paragraph(model.newId('p'), RichText.of("Quarterly review")));
/// PdfMeasurer fonts = new PdfMeasurer();
/// ByteArrayOutputStream out = new ByteArrayOutputStream();
/// try {
///     PdfExport.write(new DocumentLayout(model.getDocument(), fonts), fonts, out);
///     Log.p("PDF bytes: " + out.size());
/// } catch (IOException e) {
///     Log.e(e);
/// }
/// ```
///
/// Links become link annotations, tracked insertions are underlined and deletions struck
/// through, and an embedded component is drawn from its snapshot, or as an empty frame when it
/// has none. Pictures other than PNG and JPEG are drawn as frames.
public final class PdfExport {
    private static final int INSERT_COLOR = 0x1f6feb;
    private static final float MARKUP_PANEL = 180;
    private static final float MARKUP_FONT = 8;
    private static final int MARKUP_COLOR = 0xc8932b;
    private static final int DELETE_COLOR = 0xc0392b;

    private PdfExport() {
    }

    /// Lays a document out with the standard PDF fonts and writes it.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    ///
    /// - `out`: the stream; it is flushed but not closed
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails
    public static void write(Document doc, OutputStream out) throws IOException {
        PdfMeasurer fonts = new PdfMeasurer();
        PdfDocument pdf = toPdf(new DocumentLayout(doc, fonts), fonts);
        if (doc.title != null && doc.title.length() > 0) {
            pdf.setTitle(doc.title);
        }
        pdf.save(out);
        out.flush();
    }

    /// Writes a layout.
    ///
    /// #### Parameters
    ///
    /// - `layout`: the layout; for the text to fit its lines it should have been made with
    ///   `fonts`
    ///
    /// - `fonts`: the fonts text is drawn in
    ///
    /// - `out`: the stream; it is flushed but not closed
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream fails
    public static void write(DocumentLayout layout, PdfMeasurer fonts, OutputStream out)
            throws IOException {
        toPdf(layout, fonts).save(out);
        out.flush();
    }

    /// Writes `doc` as a PDF with its markup: tracked insertions and deletions as in
    /// [#write(Document, OutputStream)], and every comment in a balloon in a panel to the
    /// right of each page, joined by a line to the text it is anchored to.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the document
    /// - `out`: the stream, flushed and left open
    ///
    /// #### Throws
    ///
    /// - `IOException`: when writing fails
    public static void writeWithMarkup(Document doc, OutputStream out) throws IOException {
        PdfMeasurer fonts = new PdfMeasurer();
        PdfDocument pdf = toPdfWithMarkup(new DocumentLayout(doc, fonts), fonts, doc.comments);
        if (doc.title != null && doc.title.length() > 0) {
            pdf.setTitle(doc.title);
        }
        pdf.save(out);
        out.flush();
    }

    /// Builds a PDF of a laid-out document with a comment panel beside every page that has
    /// comments anchored on it.
    ///
    /// #### Parameters
    ///
    /// - `layout`: the laid-out document
    /// - `fonts`: the measurer the layout was made with
    /// - `comments`: the comments to print
    ///
    /// #### Returns
    ///
    /// the PDF, not yet saved
    public static PdfDocument toPdfWithMarkup(DocumentLayout layout, PdfMeasurer fonts, List<Comment> comments) {
        PdfDocument pdf = new PdfDocument();
        Map<String, PdfImage> images = new HashMap<String, PdfImage>();
        for (int i = 0; i < layout.getPageCount(); i++) {
            LayoutPage lp = layout.getPage(i);
            PdfPage page = pdf.addPage(lp.getWidth() + MARKUP_PANEL, lp.getHeight());
            PdfCanvas c = page.getCanvas();
            for (LayoutItem it : lp.getItems()) {
                paint(page, c, it, fonts, false, images);
            }
            balloons(c, lp, fonts, comments);
        }
        return pdf;
    }

    private static void balloons(PdfCanvas c, LayoutPage lp, PdfMeasurer fonts, List<Comment> comments) {
        TextStyle st = TextStyle.DEFAULT.withSize(MARKUP_FONT);
        float left = lp.getWidth() + 8;
        float width = MARKUP_PANEL - 16;
        float nextY = 0;
        for (Comment cm : comments) {
            LayoutItem at = anchor(lp, cm);
            if (at == null) {
                continue;
            }
            List<String> lines = wrap((cm.author == null ? "" : cm.author + ": ") + cm.text, fonts, st, width - 8);
            float line = MARKUP_FONT + 2;
            float h = lines.size() * line + 6;
            float y = Math.max(at.y, nextY);
            c.setStrokeColor(MARKUP_COLOR).setLineWidth(0.5f).setDash(new float[]{2, 2}, 0)
                    .moveTo(at.x, at.baseline + 1).lineTo(left, y + line).stroke().setDash(null, 0);
            c.setFillColor(cm.resolved ? 0xf2f2f2 : 0xfdf1d8).fillRect(left, y, width, h);
            c.setStrokeColor(MARKUP_COLOR).rect(left, y, width, h).stroke();
            c.setFillColor(0x202833).setFont(fonts.font(st), MARKUP_FONT);
            for (int k = 0; k < lines.size(); k++) {
                PdfMeasurer.drawText(c, fonts.font(st), MARKUP_FONT, lines.get(k), left + 4,
                        y + 3 + (k + 1) * line - 2);
            }
            nextY = y + h + 4;
        }
    }

    private static LayoutItem anchor(LayoutPage lp, Comment cm) {
        LayoutItem first = null;
        for (LayoutItem it : lp.getItems()) {
            if (it.text != null && cm.startId != null && cm.startId.equals(it.paragraphId)) {
                if (it.start <= cm.start && it.start + it.text.length() >= cm.start) {
                    return it;
                }
                if (first == null) {
                    first = it;
                }
            }
        }
        return first;
    }

    private static List<String> wrap(String text, PdfMeasurer fonts, TextStyle st, float width) {
        List<String> out = new java.util.ArrayList<String>();
        StringBuilder line = new StringBuilder();
        int i = 0;
        int n = text.length();
        while (i < n) {
            int e = i;
            while (e < n && text.charAt(e) != ' ' && text.charAt(e) != '\n') {
                e++;
            }
            String word = text.substring(i, e);
            String tried = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && fonts.width(tried, st) > width) {
                out.add(line.toString());
                line.setLength(0);
                line.append(word);
            } else {
                line.setLength(0);
                line.append(tried);
            }
            if (e < n && text.charAt(e) == '\n') {
                out.add(line.toString());
                line.setLength(0);
            }
            i = e + 1;
        }
        if (line.length() > 0 || out.isEmpty()) {
            out.add(line.toString());
        }
        return out;
    }

    /// Draws a layout into a new PDF document, for callers that add metadata or pages of
    /// their own before saving.
    ///
    /// #### Parameters
    ///
    /// - `layout`: the layout
    ///
    /// - `fonts`: the fonts text is drawn in
    ///
    /// #### Returns
    ///
    /// the PDF document
    public static PdfDocument toPdf(DocumentLayout layout, PdfMeasurer fonts) {
        PdfDocument pdf = new PdfDocument();
        Map<String, PdfImage> images = new HashMap<String, PdfImage>();
        for (int i = 0; i < layout.getPageCount(); i++) {
            LayoutPage lp = layout.getPage(i);
            PdfPage page = pdf.addPage(lp.getWidth(), lp.getHeight());
            PdfCanvas c = page.getCanvas();
            for (LayoutItem it : lp.getItems()) {
                paint(page, c, it, fonts, false, images);
            }
        }
        return pdf;
    }

    /// Draws laid out items on a PDF canvas, the way a page of a document is drawn. Callers
    /// that place text of their own on a page -- a slide's text boxes -- translate the canvas
    /// to the box and call this.
    ///
    /// #### Parameters
    ///
    /// - `page`: the page, which receives the links of linked text
    ///
    /// - `c`: the canvas
    ///
    /// - `items`: the items, in points
    ///
    /// - `fonts`: the fonts the items were measured with
    ///
    /// - `images`: decoded images by picture, shared across calls so each is embedded once
    public static void drawItems(PdfPage page, PdfCanvas c, List<LayoutItem> items,
            PdfMeasurer fonts, Map<String, PdfImage> images) {
        drawItems(page, c, items, fonts, false, images);
    }

    /// As `drawItems(PdfPage, PdfCanvas, List, PdfMeasurer, Map)`, for items laid out with
    /// another measurer (a slide's, laid out as the screen lays it out): each run of text is
    /// drawn in the PDF font and squeezed or stretched to the width it was laid out at, so
    /// centred and right aligned lines end where they do on screen and runs never overlap.
    ///
    /// #### Parameters
    ///
    /// - `page`: the page, which receives the links of linked text
    ///
    /// - `c`: the canvas
    ///
    /// - `items`: the items, in points
    ///
    /// - `fonts`: the fonts the text is drawn in
    ///
    /// - `fitRuns`: true when the items were measured with something other than `fonts`
    ///
    /// - `images`: decoded images by picture, shared across calls so each is embedded once
    public static void drawItems(PdfPage page, PdfCanvas c, List<LayoutItem> items,
            PdfMeasurer fonts, boolean fitRuns, Map<String, PdfImage> images) {
        for (LayoutItem it : items) {
            paint(page, c, it, fonts, fitRuns, images);
        }
    }

    private static void paint(PdfPage page, PdfCanvas c, LayoutItem it, PdfMeasurer fonts,
            boolean fitRuns, Map<String, PdfImage> images) {
        switch (it.kind) {
            case LayoutItem.FILL:
                c.setFillColor(it.color).fillRect(it.x, it.y, it.width, it.height);
                break;
            case LayoutItem.LINE:
                if (it.color == LayoutItem.GRIDLINE) {
                    break;
                }
                c.setStrokeColor(it.color).setLineWidth(0.5f)
                        .drawLine(it.x, it.y, it.x + it.width, it.y + it.height);
                break;
            case LayoutItem.TEXT:
                if (it.turn != 0) {
                    float tx = it.x + it.width / 2;
                    float ty = it.y + it.height / 2;
                    c.save().translate(tx, ty).rotate(it.turn == 90 ? Math.PI / 2 : -Math.PI / 2)
                            .translate(-tx, -ty);
                    text(page, c, it.unturned(), fonts, fitRuns);
                    c.restore();
                } else {
                    text(page, c, it, fonts, fitRuns);
                }
                break;
            case LayoutItem.WATERMARK:
                float cx = it.x + it.width / 2;
                float cy = it.y + it.height / 2;
                c.save().translate(cx, cy)
                        .rotate(LayoutItem.watermarkAngle(page.getWidth(), page.getHeight()))
                        .setFillColor(it.color).setFont(fonts.font(it.style, it.text),
                                PdfMeasurer.drawnSize(it.style))
                        .drawText(it.text, -it.width / 2, it.baseline - cy).restore();
                break;
            case LayoutItem.PICTURE:
                if (it.turn != 0) {
                    float tx = it.x + it.width / 2;
                    float ty = it.y + it.height / 2;
                    c.save().translate(tx, ty).rotate(it.turn == 90 ? Math.PI / 2 : -Math.PI / 2)
                            .translate(-tx, -ty);
                    picture(c, it.unturned(), fonts, images);
                    c.restore();
                } else {
                    picture(c, it, fonts, images);
                }
                break;
            case LayoutItem.COMPONENT:
                Picture snap = it.component.toPicture("snapshot");
                if (snap != null) {
                    image(c, it, snap, images);
                } else {
                    frame(c, it);
                }
                break;
            default:
                break;
        }
    }

    private static void picture(PdfCanvas c, LayoutItem it, PdfMeasurer fonts,
            Map<String, PdfImage> images) {
        if (it.picture.shape != null) {
            shape(c, it, it.picture.shape, fonts);
        } else {
            image(c, it, it.picture, images);
        }
    }

    private static void text(PdfPage page, PdfCanvas c, LayoutItem it, PdfMeasurer fonts,
            boolean fitRuns) {
        String s = it.text;
        if (s == null || s.length() == 0) {
            return;
        }
        TextStyle st = it.style;
        if (st.has(TextStyle.HIDDEN)) {
            // hidden text is laid out zero wide and printed nowhere
            return;
        }
        Revision r = st.revision;
        int color = r == null ? st.color : r.isDeletion() ? DELETE_COLOR : INSERT_COLOR;
        float size = PdfMeasurer.drawnSize(st);
        // the run at the width it was laid out at, when another measurer laid it out
        float drawn = fitRuns ? fonts.width(s, st) : 0;
        float fit = drawn > 0 && Math.abs(drawn - it.width) > 0.01f ? it.width / drawn : 1;
        // small capitals print as capitals at full size: the PDF writer draws a run in one font
        if (fit != 1) {
            c.save().translate(it.x, it.baseline).scale(fit, 1).setFillColor(color)
                    .setFont(fonts.font(st, s), size).drawText(st.displayText(s), 0, 0).restore();
        } else {
            c.setFillColor(color).setFont(fonts.font(st, s), size).drawText(st.displayText(s), it.x,
                    it.baseline);
        }
        String trimmed = s;
        while (trimmed.endsWith(" ")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        float w = fonts.width(trimmed, st) * fit;
        boolean underline = st.underline || r != null && !r.isDeletion()
                || st.link != null && st.link.length() > 0;
        if (underline && w > 0) {
            c.setStrokeColor(color).setLineWidth(Math.max(0.5f, size / 18))
                    .drawLine(it.x, it.baseline + size * 0.12f, it.x + w,
                            it.baseline + size * 0.12f);
        }
        if ((st.strike || r != null && r.isDeletion()) && w > 0) {
            float y = it.baseline - size * 0.3f;
            c.setStrokeColor(color).setLineWidth(Math.max(0.5f, size / 18))
                    .drawLine(it.x, y, it.x + w, y);
        }
        if (st.has(TextStyle.DOUBLE_UNDERLINE) && st.underline && w > 0) {
            float y = it.baseline + size * 0.22f;
            c.drawLine(it.x, y, it.x + w, y);
        }
        if (st.has(TextStyle.DOUBLE_STRIKE) && st.strike && w > 0) {
            float y = it.baseline - size * 0.4f;
            c.drawLine(it.x, y, it.x + w, y);
        }
        if (st.link != null && st.link.length() > 0 && !st.link.startsWith("#") && w > 0) {
            page.addLink(it.x, it.y, w, it.height, st.link);
        }
    }

    private static void shape(PdfCanvas c, LayoutItem it, DrawingShape s, final PdfMeasurer fonts) {
        float cx = it.x + it.width / 2;
        float cy = it.y + it.height / 2;
        if (s.rotation != 0) {
            c.save().translate(cx, cy).rotate(s.rotation * Math.PI / 180).translate(-cx, -cy);
        }
        if (s.graphic != null) {
            marks(c, it, s.graphic, fonts);
        }
        shapeBody(c, it, s, fonts);
        if (s.rotation != 0) {
            c.restore();
        }
    }

    private static void marks(PdfCanvas c, LayoutItem it, DrawingGraphic source,
            final PdfMeasurer fonts) {
        if (source.isChart() && it.width > 0 && it.height > 0) {
            // the renderer the editor draws with, so the export shows the chart the page shows;
            // drawn as vectors, so its title and labels stay text
            c.save();
            source.toChartSpec().drawPdf(c, it.x, it.y, it.width, it.height,
                    fonts.getRegisteredFonts());
            c.restore();
            return;
        }
        c.save().translate(it.x, it.y);
        for (DrawingGraphic.Mark m : source.marks(it.width, it.height, 1)) {
            if (m.path != null && (m.fill >= 0 || m.line >= 0)) {
                c.save().setFillAlpha(m.alpha).setStrokeAlpha(m.alpha);
                walk(c, m.path);
                if (m.line >= 0) {
                    c.setStrokeColor(m.line).setLineWidth(m.lineWidth).setLineCap(1).setLineJoin(1);
                }
                if (m.fill >= 0) {
                    c.setFillColor(m.fill);
                }
                if (m.fill >= 0 && m.line >= 0) {
                    c.fillAndStroke();
                } else if (m.fill >= 0) {
                    c.fill();
                } else {
                    c.stroke();
                }
                c.restore();
            }
            if (m.text != null) {
                final TextStyle st = TextStyle.DEFAULT.withSize(m.textSize).withColor(m.textColor);
                List<String> lines = DrawingShape.lines(m.text, m.tw - 4, new DrawingShape.Widths() {
                    @Override
                    public float width(String t) {
                        return fonts.width(t, st);
                    }
                });
                float lh = m.textSize * 1.2f;
                float ty = m.ty + (m.th - lh * lines.size()) / 2 + fonts.ascent(st);
                c.setFillColor(m.textColor).setFont(fonts.font(st), m.textSize);
                for (String line : lines) {
                    PdfMeasurer.drawText(c, fonts.font(st), m.textSize, line,
                            m.tx + (m.tw - fonts.width(line, st)) / 2, ty);
                    ty += lh;
                }
            }
        }
        c.restore();
    }

    private static void shapeBody(PdfCanvas c, LayoutItem it, DrawingShape s,
            final PdfMeasurer fonts) {
        GeneralPath path = ShapeGeometry.path(s.geometry, it.width, it.height);
        boolean filled = s.fill >= 0 && !s.isLine();
        boolean stroked = s.line >= 0 && s.lineWidth > 0;
        if (s.shadow && !s.isLine()) {
            c.save().translate(it.x + 3, it.y + 3).setFillColor(0x7f7f7f).setFillAlpha(0.45f);
            walk(c, path);
            c.fill().restore();
        }
        if (filled || stroked) {
            c.save().translate(it.x, it.y);
            walk(c, path);
            if (stroked) {
                c.setStrokeColor(s.line).setLineWidth(s.lineWidth);
            }
            if (filled) {
                c.setFillColor(s.fill);
            }
            if (filled && stroked) {
                c.fillAndStroke();
            } else if (filled) {
                c.fill();
            } else {
                c.stroke();
            }
            c.restore();
        }
        if (s.text.length() == 0) {
            return;
        }
        float bx = it.x;
        float by = it.y;
        float bw = it.width;
        float bh = it.height;
        if (s.verticalText) {
            float cx = it.x + it.width / 2;
            float cy = it.y + it.height / 2;
            c.save().translate(cx, cy).rotate(s.upwardText ? -Math.PI / 2 : Math.PI / 2).translate(-cx, -cy);
            bx = cx - bh / 2;
            by = cy - bw / 2;
            bw = it.height;
            bh = it.width;
        }
        final TextStyle st = TextStyle.DEFAULT.withSize(s.textSize).withColor(s.textColor)
                .withBold(s.bold);
        List<String> lines = DrawingShape.lines(s.text, bw - 14.4f, new DrawingShape.Widths() {
            @Override
            public float width(String t) {
                return fonts.width(t, st);
            }
        });
        float lh = s.textSize * 1.2f;
        float total = lh * lines.size();
        float ty = DrawingShape.TOP.equals(s.anchor) ? by + 3.6f
                : DrawingShape.BOTTOM.equals(s.anchor) ? by + bh - total - 3.6f
                : by + (bh - total) / 2;
        float ascent = fonts.ascent(st);
        c.setFillColor(s.textColor).setFont(fonts.font(st), s.textSize);
        for (String line : lines) {
            float tx = s.textBox ? bx + 7.2f : bx + (bw - fonts.width(line, st)) / 2;
            if (DrawingShape.NO_WARP.equals(s.warp)) {
                PdfMeasurer.drawText(c, fonts.font(st), s.textSize, line, tx, ty + ascent);
            } else {
                // WordArt: each glyph moved by the warp for where it sits on the line, set and
                // measured in the font its word is set in on a plain line
                float[] adv = new float[line.length()];
                PdfFont[] gf = glyphFonts(fonts.font(st), s.textSize, line, adv);
                float lw = 0;
                for (int i = 0; i < adv.length; i++) { // NOPMD ForLoopCanBeForeach - parallel to gf
                    lw += adv[i];
                }
                lw = Math.max(1, lw);
                float gx = tx;
                for (int i = 0; i < line.length(); i++) {
                    String ch = line.substring(i, i + 1);
                    float cw = adv[i];
                    c.setFont(gf[i], s.textSize)
                            .drawText(ch, gx, ty + ascent + s.warpOffset((gx - tx + cw / 2) / lw, bh));
                    gx += cw;
                }
            }
            ty += lh;
        }
        if (s.verticalText) {
            c.restore();
        }
    }

    // the font of every character of a line, the one its word is set in (as PdfMeasurer sets
    // a plain line, a word a face cannot encode in a fallback), with its advance in that font
    // in `advances`: a WordArt line's glyphs then add up to the width the line measured at,
    // where a font chosen per character set a Latin letter of a Hebrew word in the face
    static PdfFont[] glyphFonts(PdfFont face, float size, String line, float[] advances) {
        PdfFont[] out = new PdfFont[line.length()];
        List<Object> runs = PdfMeasurer.runs(face, line);
        int k = 0;
        for (int i = 0; i < runs.size(); i += 2) {
            PdfFont f = (PdfFont) runs.get(i);
            String t = (String) runs.get(i + 1);
            for (int j = 0; j < t.length() && k < out.length; j++) {
                out[k] = f;
                advances[k] = f.getStringWidth(t.substring(j, j + 1), size);
                k++;
            }
        }
        return out;
    }

    private static void walk(PdfCanvas c, GeneralPath path) {
        PathIterator pi = path.getPathIterator();
        float[] p = new float[6];
        while (!pi.isDone()) {
            int kind = pi.currentSegment(p);
            if (kind == PathIterator.SEG_MOVETO) {
                c.moveTo(p[0], p[1]);
            } else if (kind == PathIterator.SEG_LINETO) {
                c.lineTo(p[0], p[1]);
            } else if (kind == PathIterator.SEG_QUADTO) {
                c.quadTo(p[0], p[1], p[2], p[3]);
            } else if (kind == PathIterator.SEG_CUBICTO) {
                c.curveTo(p[0], p[1], p[2], p[3], p[4], p[5]);
            } else {
                c.closePath();
            }
            pi.next();
        }
    }

    private static void image(PdfCanvas c, LayoutItem it, Picture p,
            Map<String, PdfImage> images) {
        String key = p.id + ":" + p.dataLength() + ":" + p.hashCode();
        PdfImage img = images.get(key);
        if (img == null && !images.containsKey(key)) {
            if ("image/png".equals(p.mimeType) || "image/jpeg".equals(p.mimeType)) {
                try {
                    img = PdfImage.create(p.data());
                } catch (IOException e) {
                    img = null;
                }
            }
            images.put(key, img);
        }
        PictureFormat f = p.format;
        if (img != null && !f.isNone()) {
            formatted(c, it, f, img);
        } else if (img != null) {
            c.drawImage(img, it.x, it.y, it.width, it.height);
        } else {
            frame(c, it);
        }
    }

    // brightness, contrast and grayscale change pixels the PDF image stream holds encoded; the
    // page shows the original colors and the saved document keeps the corrections
    private static void formatted(PdfCanvas c, LayoutItem it, PictureFormat f, PdfImage img) {
        if (f.shadow) {
            c.save().setFillColor(0).setFillAlpha(0.35f).fillRect(it.x + 3, it.y + 3, it.width,
                    it.height).restore();
        }
        c.save();
        if (f.transparency > 0) {
            c.setFillAlpha((100 - f.transparency) / 100f);
        }
        if (f.isCropped()) {
            float ow = it.width * 100f / (100 - f.cropLeft - f.cropRight);
            float oh = it.height * 100f / (100 - f.cropTop - f.cropBottom);
            c.rect(it.x, it.y, it.width, it.height).clip();
            c.drawImage(img, it.x - ow * f.cropLeft / 100, it.y - oh * f.cropTop / 100, ow, oh);
        } else {
            c.drawImage(img, it.x, it.y, it.width, it.height);
        }
        c.restore();
        if (f.borderColor >= 0) {
            c.setStrokeColor(f.borderColor).setLineWidth(f.borderWidth).strokeRect(it.x, it.y,
                    it.width, it.height);
        }
    }

    private static void frame(PdfCanvas c, LayoutItem it) {
        c.setStrokeColor(0x9aa3ad).setLineWidth(0.5f).strokeRect(it.x, it.y, it.width,
                it.height);
    }
}
