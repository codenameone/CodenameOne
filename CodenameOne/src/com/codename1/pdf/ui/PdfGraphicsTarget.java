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
package com.codename1.pdf.ui;

import com.codename1.pdf.PdfCanvas;
import com.codename1.pdf.PdfFont;
import com.codename1.ui.Font;
import com.codename1.ui.Stroke;
import com.codename1.ui.VectorGraphicsTarget;
import com.codename1.ui.geom.PathIterator;
import com.codename1.ui.geom.Shape;

/// Writes what a [com.codename1.ui.Graphics] draws onto a [PdfCanvas] as PDF paths and
/// text, so a chart or any painter exported to a PDF stays vector: text can be selected
/// and searched, and lines are sharp at any zoom.
///
/// The painter draws on a surface of `pixelWidth` by `pixelHeight` pixels, which is mapped
/// onto the rectangle `(x, y, width, height)` of the page, in points. Text is set in
/// `regular` or `bold` (Helvetica unless [#setFonts(PdfFont, PdfFont)] says otherwise),
/// sized to the ascent of the font the painter measured with and stretched horizontally to
/// the width that font gave it, so the layout the painter computed holds. A string the
/// font cannot encode (Hebrew, Arabic or CJK in a standard font) is set in the first
/// font added with [#addFallbackFont(PdfFont)] that covers it, embedded as the document's
/// own text is; right-to-left text is reordered by [PdfCanvas#drawText(String, float, float)].
///
/// ```java
/// PdfPage page = new PdfDocument().addPage(PdfPageSize.A4);
/// Chart chart = new Chart();
/// PdfGraphicsTarget t = new PdfGraphicsTarget(page.getCanvas(), 36, 36, 300, 200, 600, 400);
/// chart.toVector(t, 600, 400);
/// t.finish();
/// ```
public final class PdfGraphicsTarget extends VectorGraphicsTarget {
    private final PdfCanvas canvas;
    private final float scale;
    private PdfFont regular = PdfFont.HELVETICA;
    private PdfFont bold = PdfFont.HELVETICA_BOLD;
    private final java.util.List<PdfFont> fallbacks = new java.util.ArrayList<PdfFont>();
    private float opacity = 1;
    private boolean clipped;
    private boolean finished;
    private final float[] coords = new float[6];

    /// Starts drawing onto `canvas`; call [#finish()] when the painter is done.
    ///
    /// #### Parameters
    ///
    /// - `canvas`: the page canvas
    ///
    /// - `x`: left of the target rectangle, points
    ///
    /// - `y`: top of the target rectangle, points
    ///
    /// - `width`: width of the target rectangle, points
    ///
    /// - `height`: height of the target rectangle, points
    ///
    /// - `pixelWidth`: width of the surface the painter draws on
    ///
    /// - `pixelHeight`: height of the surface the painter draws on
    public PdfGraphicsTarget(PdfCanvas canvas, float x, float y, float width, float height,
            int pixelWidth, int pixelHeight) {
        this.canvas = canvas;
        float sx = width / Math.max(1, pixelWidth);
        float sy = height / Math.max(1, pixelHeight);
        scale = sx;
        canvas.save();
        canvas.rect(x, y, width, height).clip();
        canvas.translate(x, y);
        canvas.scale(sx, sy);
    }

    /// The fonts text is set in.
    ///
    /// #### Parameters
    ///
    /// - `regular`: for text in a regular font
    ///
    /// - `bold`: for text in a bold font
    public void setFonts(PdfFont regular, PdfFont bold) {
        if (regular != null) {
            this.regular = regular;
        }
        if (bold != null) {
            this.bold = bold;
        }
    }

    /// Adds a font for text the regular and bold fonts cannot encode, typically a TrueType
    /// font covering the document's scripts. Fonts are tried in the order they were added.
    ///
    /// #### Parameters
    ///
    /// - `font`: the font, ignored when null
    public void addFallbackFont(PdfFont font) {
        if (font != null && !fallbacks.contains(font)) {
            fallbacks.add(font);
        }
    }

    // the font a whole string is set in: the face's own when it covers every character,
    // else the first fallback that does, else whichever covers the most (the face on a tie);
    // one font per string, so the canvas reorders a right-to-left string as one run
    private PdfFont fontFor(String text, PdfFont face) {
        int best = covered(face, text);
        if (best == text.length()) {
            return face;
        }
        PdfFont pick = face;
        for (PdfFont f : fallbacks) {
            int c = covered(f, text);
            if (c > best) {
                best = c;
                pick = f;
                if (c == text.length()) {
                    break;
                }
            }
        }
        return pick;
    }

    private static int covered(PdfFont f, String text) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch <= ' ' || f.canDisplay(ch)) {
                n++;
            }
        }
        return n;
    }

    /// Multiplies every color's alpha, for a drawing that fades as a whole.
    ///
    /// #### Parameters
    ///
    /// - `opacity`: 0 to 1
    public void setOpacity(float opacity) {
        this.opacity = Math.max(0, Math.min(1, opacity));
    }

    private float alpha(int argb) {
        return (argb >>> 24) / 255f * opacity;
    }

    /// Restores the canvas state the constructor saved. Further drawing is ignored.
    public void finish() {
        if (finished) {
            return;
        }
        finished = true;
        if (clipped) {
            canvas.restore();
            clipped = false;
        }
        canvas.restore();
    }

    private boolean path(Shape shape) {
        PathIterator it = shape.getPathIterator();
        boolean any = false;
        while (!it.isDone()) {
            switch (it.currentSegment(coords)) {
                case PathIterator.SEG_MOVETO:
                    canvas.moveTo(coords[0], coords[1]);
                    any = true;
                    break;
                case PathIterator.SEG_LINETO:
                    canvas.lineTo(coords[0], coords[1]);
                    break;
                case PathIterator.SEG_QUADTO:
                    canvas.quadTo(coords[0], coords[1], coords[2], coords[3]);
                    break;
                case PathIterator.SEG_CUBICTO:
                    canvas.curveTo(coords[0], coords[1], coords[2], coords[3], coords[4], coords[5]);
                    break;
                default:
                    canvas.closePath();
                    break;
            }
            it.next();
        }
        return any;
    }

    @Override
    public void fillShape(Shape shape, int argb) {
        if (finished || (argb >>> 24) == 0) {
            return;
        }
        canvas.setFillColor(argb & 0xffffff).setFillAlpha(alpha(argb));
        if (path(shape)) {
            if (shape.getPathIterator().getWindingRule() == PathIterator.WIND_EVEN_ODD) {
                canvas.fillEvenOdd();
            } else {
                canvas.fill();
            }
        }
    }

    @Override
    public void strokeShape(Shape shape, Stroke stroke, int argb) {
        if (finished || (argb >>> 24) == 0) {
            return;
        }
        canvas.setStrokeColor(argb & 0xffffff).setStrokeAlpha(alpha(argb));
        float w = stroke == null ? 1 : stroke.getLineWidth();
        canvas.setLineWidth(w);
        if (stroke != null) {
            canvas.setLineCap(stroke.getCapStyle()).setLineJoin(stroke.getJoinStyle())
                    .setMiterLimit(Math.max(1, stroke.getMiterLimit()));
        }
        if (path(shape)) {
            canvas.stroke();
        }
    }

    @Override
    public void drawString(String text, Font font, int x, int y, int argb) {
        if (finished || text == null || text.length() == 0 || (argb >>> 24) == 0) {
            return;
        }
        boolean isBold = font != null && (font.getStyle() & Font.STYLE_BOLD) != 0;
        PdfFont pf = fontFor(text, isBold ? bold : regular);
        float ascentPx = font == null ? 12 : font.getAscent();
        float unitAscent = pf.getAscent(1);
        float size = unitAscent > 0 ? ascentPx / unitAscent : ascentPx;
        canvas.save();
        canvas.setFillColor(argb & 0xffffff).setFillAlpha(alpha(argb));
        canvas.setFont(pf, size);
        if (font != null) {
            float want = font.stringWidth(text);
            float have = pf.getStringWidth(text, size);
            if (want > 0 && have > 0) {
                // Tz: horizontal scaling in percent, so the text spans what the painter measured
                canvas.appendRaw(fmt(100f * want / have) + " Tz");
            }
        }
        canvas.drawText(text, x, y + ascentPx);
        canvas.restore();
    }

    // a positive number with two decimals, the way content streams write numbers
    private static String fmt(float v) {
        int i = Math.max(1, Math.round(v * 100));
        int frac = i % 100;
        return (i / 100) + (frac < 10 ? ".0" : ".") + frac;
    }

    @Override
    public void setClip(int x, int y, int width, int height) {
        if (finished) {
            return;
        }
        if (clipped) {
            canvas.restore();
        }
        canvas.save();
        canvas.rect(x, y, Math.max(0, width), Math.max(0, height)).clip();
        clipped = true;
    }

    /// The points one surface pixel covers horizontally.
    ///
    /// #### Returns
    ///
    /// the scale
    public float getScale() {
        return scale;
    }
}
