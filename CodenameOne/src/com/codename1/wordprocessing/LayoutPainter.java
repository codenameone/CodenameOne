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

import com.codename1.presentation.ShapeGeometry;
import com.codename1.ui.EncodedImage;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Stroke;
import com.codename1.ui.geom.GeneralPath;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Paints laid out items on a `Graphics`, the way `DocumentView` paints its pages.
///
/// Anything that shows text laid out by `DocumentLayout` -- a slide's text box, a thumbnail,
/// a print preview -- paints it with this class, so it looks exactly as it does in the word
/// processor: each word is drawn where the layout measured it, underlines and strike lines
/// follow the measured text, and pictures are decoded once and kept.
///
/// ```java
/// void paintFirstPage(Graphics g, Document doc, int x, int y) {
///     DocumentLayout layout = new DocumentLayout(doc, new ScreenMeasurer());
///     LayoutPainter painter = new LayoutPainter(layout.getMeasurer());
///     painter.paint(g, layout.getPage(0).getItems(), x, y, 2f);
/// }
/// ```
public class LayoutPainter {
    private static final int INSERT_COLOR = 0x1f6feb;
    private static final int DELETE_COLOR = 0xc0392b;
    private static final int FRAME = 0xc5cad1;
    private final EffectsMeasurer measurer;
    private final ScreenMeasurer screenFonts;
    private final Map<String, Image> images = new HashMap<String, Image>();
    private boolean gridlines;

    /// A painter for items laid out with a measurer.
    ///
    /// #### Parameters
    ///
    /// - `measurer`: the measurer the items were laid out with; word positions are computed
    ///   with it
    /// Whether table gridlines, the edges of cells without borders, are drawn.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to draw them
    public void setGridlines(boolean value) {
        gridlines = value;
    }

    /// Digit shapes: the European digits 0-9 as they are stored.
    public static final int NUMERALS_ARABIC = 0;

    /// Digit shapes: every digit drawn as an Arabic-Indic (Hindi) digit.
    public static final int NUMERALS_HINDI = 1;

    /// Digit shapes: Arabic-Indic digits in text that holds Arabic letters, European elsewhere.
    public static final int NUMERALS_CONTEXT = 2;

    private int numerals;

    /// How digits are shown: `NUMERALS_ARABIC`, `NUMERALS_HINDI` or `NUMERALS_CONTEXT`. Only
    /// the drawing changes; the document keeps the digits it stores.
    ///
    /// #### Parameters
    ///
    /// - `value`: the digit shape
    public void setNumerals(int value) {
        numerals = value == NUMERALS_HINDI || value == NUMERALS_CONTEXT ? value : NUMERALS_ARABIC;
    }

    /// How digits are shown.
    ///
    /// #### Returns
    ///
    /// `NUMERALS_ARABIC`, `NUMERALS_HINDI` or `NUMERALS_CONTEXT`
    public int getNumerals() {
        return numerals;
    }

    /// Shapes the digits of `text` for display.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text to draw
    ///
    /// - `mode`: `NUMERALS_ARABIC`, `NUMERALS_HINDI` or `NUMERALS_CONTEXT`
    ///
    /// - `context`: the text around it, which decides `NUMERALS_CONTEXT`
    ///
    /// #### Returns
    ///
    /// the text with its digits shaped
    public static String shapeDigits(String text, int mode, String context) {
        if (mode == NUMERALS_ARABIC || text == null) {
            return text;
        }
        if (mode == NUMERALS_CONTEXT && !hasArabicLetter(context == null ? text : context)) {
            return text;
        }
        StringBuilder b = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                if (b == null) {
                    b = new StringBuilder(text.length());
                    b.append(text.substring(0, i));
                }
                b.append((char) (0x0660 + c - '0'));
            } else if (b != null) {
                b.append(c);
            }
        }
        return b == null ? text : b.toString();
    }

    private static boolean hasArabicLetter(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x0620 && c <= 0x064a) {
                return true;
            }
        }
        return false;
    }

    /// Whether table gridlines are drawn.
    ///
    /// #### Returns
    ///
    /// true when they are
    public boolean isGridlines() {
        return gridlines;
    }

    public LayoutPainter(Measurer measurer) {
        if (measurer == null) {
            throw new IllegalArgumentException("A measurer is required");
        }
        this.measurer = EffectsMeasurer.wrap(measurer);
        Measurer plain = this.measurer.getBase();
        this.screenFonts = plain instanceof ScreenMeasurer ? (ScreenMeasurer) plain
                : new ScreenMeasurer();
    }

    /// The measurer items are positioned with.
    ///
    /// #### Returns
    ///
    /// the measurer
    public Measurer getMeasurer() {
        return measurer;
    }

    /// The platform font text of a style is drawn in, at a pixel size.
    ///
    /// #### Parameters
    ///
    /// - `style`: the style
    ///
    /// - `px`: the size in pixels
    ///
    /// #### Returns
    ///
    /// the font
    public Font font(TextStyle style, int px) {
        return screenFonts.font(style, px);
    }

    /// Paints items.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `items`: the items, in points relative to their page
    ///
    /// - `left`: where the page's left edge is, in pixels
    ///
    /// - `top`: where the page's top edge is, in pixels
    ///
    /// - `scale`: pixels per point
    public void paint(Graphics g, List<LayoutItem> items, int left, int top, float scale) {
        for (int i = 0; i < items.size(); i++) {
            LayoutItem it = items.get(i);
            LayoutItem next = i + 1 < items.size() ? items.get(i + 1) : null;
            boolean last = next == null || next.paragraphId == null
                    || !next.paragraphId.equals(it.paragraphId)
                    || Math.abs(next.baseline - it.baseline) > 0.5f;
            paintItem(g, it, left, top, scale, last);
        }
    }

    /// Paints one item.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `it`: the item
    ///
    /// - `left`: the page's left edge in pixels
    ///
    /// - `top`: the page's top edge in pixels
    ///
    /// - `scale`: pixels per point
    ///
    /// - `lastOnLine`: true when it is the last item of its line, whose underline stops at its
    ///   last glyph instead of running through its trailing spaces
    public void paintItem(Graphics g, LayoutItem it, int left, int top, float scale,
            boolean lastOnLine) {
        int x = left + Math.round(it.x * scale);
        int y = top + Math.round(it.y * scale);
        int w = Math.max(1, Math.round(it.width * scale));
        int h = Math.max(1, Math.round(it.height * scale));
        switch (it.kind) {
            case LayoutItem.FILL:
                g.setColor(it.color);
                g.fillRect(x, y, w, h);
                break;
            case LayoutItem.LINE:
                if (it.color == LayoutItem.GRIDLINE && !gridlines) {
                    break;
                }
                g.setColor(it.color & 0xffffff);
                g.drawLine(x, y, left + Math.round((it.x + it.width) * scale),
                        top + Math.round((it.y + it.height) * scale));
                break;
            case LayoutItem.TEXT:
                if (it.turn != 0 && g.isAffineSupported()) {
                    // turned text: set upright about the box's center, then turned into place
                    LayoutItem u = it.unturned();
                    int cx = left + Math.round((it.x + it.width / 2) * scale);
                    int cy = top + Math.round((it.y + it.height / 2) * scale);
                    float q = (float) (it.turn == 90 ? Math.PI / 2 : -Math.PI / 2);
                    g.rotateRadians(q, cx, cy);
                    paintText(g, u, left + Math.round(u.x * scale), top + Math.round(u.baseline * scale),
                            scale, lastOnLine);
                    g.rotateRadians(-q, cx, cy);
                } else {
                    paintText(g, it, x, top + Math.round(it.baseline * scale), scale, lastOnLine);
                }
                break;
            case LayoutItem.WATERMARK:
                paintWatermark(g, it, x, y, w, h, scale);
                break;
            case LayoutItem.PICTURE:
                if (it.turn != 0 && g.isAffineSupported()) {
                    // a picture in a vertical cell turns with the text around it
                    LayoutItem u = it.unturned();
                    int cx = left + Math.round((it.x + it.width / 2) * scale);
                    int cy = top + Math.round((it.y + it.height / 2) * scale);
                    float q = (float) (it.turn == 90 ? Math.PI / 2 : -Math.PI / 2);
                    g.rotateRadians(q, cx, cy);
                    paintPicture(g, u.picture, left + Math.round(u.x * scale), top + Math.round(u.y * scale),
                            Math.round(u.width * scale), Math.round(u.height * scale));
                    g.rotateRadians(-q, cx, cy);
                } else {
                    paintPicture(g, it.picture, x, y, w, h);
                }
                break;
            case LayoutItem.COMPONENT:
                Picture snap = it.component.toPicture("snapshot:" + it.component.type);
                if (snap != null) {
                    paintPicture(g, snap, x, y, w, h);
                } else {
                    g.setColor(FRAME);
                    g.drawRect(x, y, w - 1, h - 1);
                }
                break;
            default:
                break;
        }
    }

    /// Paints a text item: its words, underline, strike line and revision marks.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `it`: a `LayoutItem.TEXT` item
    ///
    /// - `x`: its left edge in pixels
    ///
    /// - `baseline`: its baseline in pixels
    ///
    /// - `scale`: pixels per point
    ///
    /// - `lastOnLine`: true when it ends its line
    public void paintText(Graphics g, LayoutItem it, int x, int baseline, float scale,
            boolean lastOnLine) {
        String s = it.text;
        if (s == null || s.length() == 0) {
            return;
        }
        TextStyle st = it.style;
        if (measurer.isInvisible(st)) {
            return;
        }
        // rounded down: a font drawn a pixel larger than the size it was measured at spills
        // each word into the space after it
        int px = Math.max(1, (int) (PdfMeasurer.drawnSize(st) * scale + 0.001f));
        Font f = font(st, px);
        Revision r = st.revision;
        int color = r == null ? st.color : r.isDeletion() ? DELETE_COLOR : INSERT_COLOR;
        g.setFont(f);
        drawGlyphs(g, it, x, baseline - f.getAscent(), scale, color);
        int textW = offset(it, lastOnLine ? rtrim(s).length() : s.length(), scale);
        int thick = Math.max(1, px / 14);
        if (st.underline || r != null && !r.isDeletion()
                || st.link != null && st.link.length() > 0) {
            underline(g, st, x, baseline + Math.max(1, px / 8), textW, thick);
        }
        if (st.strike || r != null && r.isDeletion()) {
            strike(g, st, x, baseline - px / 3, textW, thick);
        }
    }

    void paintWatermark(Graphics g, LayoutItem it, int x, int y, int w, int h,
            float scale) {
        int px = Math.max(1, (int) (PdfMeasurer.drawnSize(it.style) * scale + 0.001f));
        Font f = font(it.style, px);
        g.setFont(f);
        g.setColor(it.color);
        int cx = x + w / 2;
        int cy = y + h / 2;
        boolean turn = g.isAffineSupported();
        // the page's own diagonal: twice the box centre is the page size
        float angle = (float) LayoutItem.watermarkAngle(it.x * 2 + it.width, it.y * 2 + it.height);
        if (turn) {
            g.rotateRadians(angle, cx, cy);
        }
        g.drawString(it.text, x, cy - f.getHeight() / 2);
        if (turn) {
            // turned back rather than reset, so a zoom the view set stays
            g.rotateRadians(-angle, cx, cy);
        }
    }

    /// Whether a text item takes no room and is not drawn: hidden text, unless the measurer
    /// shows it.
    ///
    /// #### Parameters
    ///
    /// - `it`: a text item
    ///
    /// #### Returns
    ///
    /// true when it is not drawn
    public boolean isInvisible(LayoutItem it) {
        return it.style != null && measurer.isInvisible(it.style);
    }

    /// Draws an item's glyphs with its shadow, emboss, engrave and outline effects, in the
    /// graphics' current font. The graphics is left in `color`.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `it`: a text item
    ///
    /// - `x`: its left edge in pixels
    ///
    /// - `top`: the top of its glyphs in pixels
    ///
    /// - `scale`: pixels per point
    ///
    /// - `color`: the text color
    public void drawGlyphs(Graphics g, LayoutItem it, int x, int top, float scale, int color) {
        TextStyle st = it.style;
        Font f = g.getFont();
        int d = Math.max(1, f.getHeight() / 18);
        if (st.has(TextStyle.SHADOW)) {
            g.setColor(0x9aa0a6);
            drawWords(g, it, x + d, top + d, scale);
        }
        if (st.has(TextStyle.EMBOSS) || st.has(TextStyle.ENGRAVE)) {
            // a light edge on one side and a dark one on the other reads as raised or sunk
            boolean up = st.has(TextStyle.EMBOSS);
            g.setColor(up ? 0xffffff : 0x5f6368);
            drawWords(g, it, x - d, top - d, scale);
            g.setColor(up ? 0x5f6368 : 0xffffff);
            drawWords(g, it, x + d, top + d, scale);
        }
        if (st.has(TextStyle.OUTLINE)) {
            // the glyph in the text color around a hollow of the page color
            g.setColor(color);
            drawWords(g, it, x - d, top, scale);
            drawWords(g, it, x + d, top, scale);
            drawWords(g, it, x, top - d, scale);
            drawWords(g, it, x, top + d, scale);
            g.setColor(0xffffff);
        } else {
            g.setColor(color);
        }
        drawWords(g, it, x, top, scale);
        g.setColor(color);
    }

    /// Draws an underline, doubled for `TextStyle.DOUBLE_UNDERLINE`, in the current color.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `st`: the run style
    ///
    /// - `x`: the left edge
    ///
    /// - `y`: the top of the line
    ///
    /// - `w`: its width
    ///
    /// - `thick`: its thickness
    public static void underline(Graphics g, TextStyle st, int x, int y, int w, int thick) {
        g.fillRect(x, y, w, thick);
        if (st.has(TextStyle.DOUBLE_UNDERLINE)) {
            g.fillRect(x, y + 2 * thick + 1, w, thick);
        }
    }

    /// Draws a strike-through line, doubled for `TextStyle.DOUBLE_STRIKE`, in the current
    /// color.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `st`: the run style
    ///
    /// - `x`: the left edge
    ///
    /// - `y`: the middle of the line
    ///
    /// - `w`: its width
    ///
    /// - `thick`: its thickness
    public static void strike(Graphics g, TextStyle st, int x, int y, int w, int thick) {
        if (st.has(TextStyle.DOUBLE_STRIKE)) {
            g.fillRect(x, y - thick - 1, w, thick);
            g.fillRect(x, y + thick + 1, w, thick);
        } else {
            g.fillRect(x, y, w, thick);
        }
    }

    /// Whether a style's characters are drawn one at a time at their measured places:
    /// capitals, spacing and scale all move characters away from where the font puts them.
    private static boolean perCharacter(TextStyle st) {
        return st.isCapitals() || st.spacing != 0 || st.scale != 100;
    }

    /// Paints a picture scaled into a box, or a frame when it cannot be decoded.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `p`: the picture
    ///
    /// - `x`: the box's left edge
    ///
    /// - `y`: its top edge
    ///
    /// - `w`: its width
    ///
    /// - `h`: its height
    public void paintPicture(Graphics g, Picture p, int x, int y, int w, int h) {
        if (p.shape != null) {
            paintShape(g, p, x, y, w, h);
            return;
        }
        Image img = image(p);
        PictureFormat f = p.format;
        if (img != null && !f.isNone()) {
            paintFormatted(g, p, img, x, y, w, h);
        } else if (img != null) {
            g.drawImage(img, x, y, w, h);
        } else {
            g.setColor(FRAME);
            g.drawRect(x, y, w - 1, h - 1);
        }
    }

    private boolean inkHidden;

    /// Hides or shows every ink drawing; hidden ink is still laid out and saved.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to hide ink
    public void setInkHidden(boolean value) {
        inkHidden = value;
    }

    /// Whether ink drawings are hidden.
    ///
    /// #### Returns
    ///
    /// true while ink is hidden
    public boolean isInkHidden() {
        return inkHidden;
    }

    private void paintShape(Graphics g, Picture p, int x, int y, int w, int h) {
        DrawingShape s = p.shape;
        if (s.graphic != null && s.graphic.isInk() && inkHidden) {
            return;
        }
        float turn = (float) (s.rotation * Math.PI / 180);
        boolean rotated = s.rotation != 0 && g.isAffineSupported();
        if (rotated) {
            g.rotateRadians(turn, x + w / 2, y + h / 2);
        }
        paintShapeBody(g, p, s, x, y, w, h);
        if (rotated) {
            g.rotateRadians(-turn, x + w / 2, y + h / 2);
        }
    }

    private void paintMarks(Graphics g, DrawingGraphic source, Picture p, int x, int y, int w,
            int h) {
        if (source.isChart() && w > 0 && h > 0) {
            // the one chart renderer Sheets and Slides draw with, so a chart looks alike in
            // every editor; exports still write the source's vector marks
            com.codename1.ui.chart.Chart c = source.toChartSpec().toChart();
            c.getAllStyles().setBgTransparency(0);
            c.setX(x);
            c.setY(y);
            c.setWidth(w);
            c.setHeight(h);
            int cx = g.getClipX();
            int cy = g.getClipY();
            int cw = g.getClipWidth();
            int ch = g.getClipHeight();
            g.clipRect(x, y, w, h);
            c.paint(g);
            g.setClip(cx, cy, cw, ch);
            return;
        }
        int alpha = g.getAlpha();
        g.translate(x, y);
        for (DrawingGraphic.Mark m : source.marks(w, h, w / p.width)) {
            if (m.path != null && g.isShapeSupported()) {
                g.setAlpha(Math.round(alpha * m.alpha));
                if (m.fill >= 0) {
                    g.setColor(m.fill);
                    g.fillShape(m.path);
                }
                if (m.line >= 0 && m.lineWidth > 0) {
                    g.setColor(m.line);
                    g.drawShape(m.path, new Stroke(Math.max(1, m.lineWidth), Stroke.CAP_ROUND,
                            Stroke.JOIN_ROUND, 4));
                }
                g.setAlpha(alpha);
            }
            if (m.text != null) {
                Font f = font(TextStyle.DEFAULT.withSize(m.textSize).withColor(m.textColor),
                        Math.max(4, Math.round(m.textSize)));
                List<String> lines = DrawingShape.lines(m.text, m.tw - 4, new FontWidths(f));
                int lh = f.getHeight();
                int ty = Math.round(m.ty + (m.th - lh * lines.size()) / 2);
                g.setFont(f);
                g.setColor(m.textColor);
                for (String line : lines) {
                    g.drawString(line, Math.round(m.tx + (m.tw - f.stringWidth(line)) / 2), ty);
                    ty += lh;
                }
            }
        }
        g.translate(-x, -y);
    }

    private void paintShapeBody(Graphics g, Picture p, DrawingShape s, int x, int y, int w,
            int h) {
        float scale = h / p.height;
        boolean aa = g.isAntiAliased();
        int alpha = g.getAlpha();
        g.setAntiAliased(true);
        if (s.graphic != null) {
            paintMarks(g, s.graphic, p, x, y, w, h);
        }
        boolean filled = s.fill >= 0 && !s.isLine();
        if (g.isShapeSupported()) {
            GeneralPath path = ShapeGeometry.path(s.geometry, w, h);
            if (s.shadow && !s.isLine()) {
                int off = Math.max(1, Math.round(3 * scale));
                g.translate(x + off, y + off);
                g.setColor(0x7f7f7f);
                g.setAlpha(alpha * 110 / 255);
                g.fillShape(path);
                g.setAlpha(alpha);
                g.translate(-x - off, -y - off);
            }
            g.translate(x, y);
            if (filled) {
                g.setColor(s.fill);
                g.fillShape(path);
            }
            if (s.line >= 0 && s.lineWidth > 0) {
                g.setColor(s.line);
                g.drawShape(path, new Stroke(Math.max(1, s.lineWidth * scale), Stroke.CAP_BUTT,
                        Stroke.JOIN_MITER, 4));
            }
            g.translate(-x, -y);
        } else {
            if (filled) {
                g.setColor(s.fill);
                g.fillRect(x, y, w, h);
            }
            if (s.line >= 0) {
                g.setColor(s.line);
                g.drawRect(x, y, w - 1, h - 1);
            }
        }
        if (s.text.length() > 0 && s.verticalText && g.isAffineSupported()) {
            float q = (float) (s.upwardText ? -Math.PI / 2 : Math.PI / 2);
            g.rotateRadians(q, x + w / 2, y + h / 2);
            paintShapeText(g, s, x + (w - h) / 2, y + (h - w) / 2, h, w, scale);
            g.rotateRadians(-q, x + w / 2, y + h / 2);
        } else if (s.text.length() > 0) {
            paintShapeText(g, s, x, y, w, h, scale);
        }
        g.setAntiAliased(aa);
    }

    /// Where the caret at `offset` of a shape's text is painted, mapped through the rotation
    /// of vertical text: the two ends of the caret line, in the coordinates the shape is
    /// painted in.
    ///
    /// #### Parameters
    ///
    /// - `s`: the shape
    /// - `x`: the shape's left
    /// - `y`: the shape's top
    /// - `w`: the shape's width
    /// - `h`: the shape's height
    /// - `scale`: pixels per point
    /// - `offset`: the caret's offset in the shape's text
    ///
    /// #### Returns
    ///
    /// `{x1, y1, x2, y2}`
    public float[] shapeCaret(DrawingShape s, int x, int y, int w, int h, float scale, int offset) {
        float[] frame = shapeFrame(s, x, y, w, h);
        float[] line = shapeCaretInFrame(s, frame, scale, offset);
        float[] a = rotate(s, x, y, w, h, line[0], line[1], false);
        float[] b = rotate(s, x, y, w, h, line[0], line[1] + line[2], false);
        return new float[] {a[0], a[1], b[0], b[1]};
    }

    /// The offset in a shape's text nearest a point, the rotation of vertical text undone.
    ///
    /// #### Parameters
    ///
    /// - `s`: the shape
    /// - `x`: the shape's left
    /// - `y`: the shape's top
    /// - `w`: the shape's width
    /// - `h`: the shape's height
    /// - `scale`: pixels per point
    /// - `px`: the point's x, in the coordinates the shape is painted in
    /// - `py`: the point's y
    ///
    /// #### Returns
    ///
    /// the offset, from 0 to the text's length
    public int shapeOffsetAt(DrawingShape s, int x, int y, int w, int h, float scale, int px, int py) {
        float[] frame = shapeFrame(s, x, y, w, h);
        float[] p = rotate(s, x, y, w, h, px, py, true);
        ShapeText t = shapeText(s, frame, scale);
        int row = Math.max(0, Math.min(t.lines.size() - 1, (int) Math.floor((p[1] - t.top) / t.lh)));
        String line = t.lines.get(row);
        float left = t.left(row);
        int best = 0;
        float bestD = Float.MAX_VALUE;
        for (int k = 0; k <= line.length(); k++) {
            float d = Math.abs(caretX(t.font, line, left, k, s.isRightToLeft(line)) - p[0]);
            if (d < bestD) {
                bestD = d;
                best = k;
            }
        }
        return Math.min(s.text.length(), t.starts[row] + best);
    }

    /// The extent of a shape's painted text, which can run past the shape when even
    /// the smallest fitted size does not fit: clicks there still reach the text.
    ///
    /// #### Parameters
    ///
    /// - `s`: the shape
    /// - `x`: the shape's left
    /// - `y`: the shape's top
    /// - `w`: the shape's width
    /// - `h`: the shape's height
    /// - `scale`: pixels per point
    ///
    /// #### Returns
    ///
    /// `{left, top, right, bottom}` in the coordinates the shape is painted in; the shape's
    /// own for vertical text
    public float[] shapeTextExtent(DrawingShape s, int x, int y, int w, int h, float scale) {
        if (s.verticalText) {
            return new float[] {x, y, x + w, y + h};
        }
        ShapeText t = shapeText(s, new float[] {x, y, w, h}, scale);
        float l = x;
        float r = x + w;
        for (int row = 0; row < t.lines.size(); row++) {
            float left = t.left(row);
            l = Math.min(l, left - 1);
            r = Math.max(r, left + t.font.stringWidth(t.lines.get(row)) + 2);
        }
        return new float[] {l, Math.min(y, t.top), r, Math.max(y + h, t.top + t.lh * t.lines.size())};
    }

    // the one layout of a shape's text that painting, the caret and hit testing all read:
    // the fitted font, the line breaks, where each line starts in the text and the block's top
    private static final class ShapeText {
        final Font font;
        final List<String> lines;
        final int[] starts;
        final int lh;
        final float top;
        final float[] frame;
        final float scale;
        final DrawingShape shape;

        ShapeText(DrawingShape s, float[] frame, float scale, Font font) {
            this.shape = s;
            this.frame = frame;
            this.scale = scale;
            this.font = font;
            lines = DrawingShape.lines(s.text, frame[2] - 2 * Math.round(7.2f * scale), new FontWidths(font));
            starts = lineStarts(s.text, lines);
            lh = font.getHeight();
            top = shapeTextTop(s, frame, scale, lh * lines.size());
        }

        float left(int row) {
            return shapeLineLeft(shape, frame, scale, font, lines.get(row));
        }
    }

    private ShapeText shapeText(DrawingShape s, float[] frame, float scale) {
        return new ShapeText(s, frame, scale, shapeFont(s, scale, frame[2], frame[3]));
    }

    // the box the text is laid out in: the shape's own, or its turned box for vertical text
    private static float[] shapeFrame(DrawingShape s, int x, int y, int w, int h) {
        if (s.verticalText) {
            return new float[] {x + (w - h) / 2, y + (h - w) / 2, h, w};
        }
        return new float[] {x, y, w, h};
    }

    // turns a point of the text frame onto the page, or back with inverse
    private static float[] rotate(DrawingShape s, int x, int y, int w, int h, float px, float py,
            boolean inverse) {
        if (!s.verticalText) {
            return new float[] {px, py};
        }
        double q = s.upwardText ? -Math.PI / 2 : Math.PI / 2;
        if (inverse) {
            q = -q;
        }
        float cx = x + w / 2;
        float cy = y + h / 2;
        float c = (float) Math.cos(q);
        float sn = (float) Math.sin(q);
        float dx = px - cx;
        float dy = py - cy;
        return new float[] {cx + dx * c - dy * sn, cy + dx * sn + dy * c};
    }

    // the shape's font, shrunk when a text box's wrapped text would overflow the box
    private Font shapeFont(DrawingShape s, float scale, float boxWidth, float boxHeight) {
        final TextStyle st = TextStyle.DEFAULT.withSize(s.textSize).withColor(s.textColor).withBold(s.bold);
        int px = Math.max(4, Math.round(s.textSize * scale));
        if (s.textBox) {
            px = s.fittedTextSize(px, boxWidth - 2 * Math.round(7.2f * scale),
                    boxHeight - 2 * Math.round(3.6f * scale), new DrawingShape.SizedMetrics() {
                        @Override
                        public DrawingShape.Widths at(int size) {
                            return new FontWidths(font(st, size));
                        }

                        @Override
                        public int lineHeight(int size) {
                            return font(st, size).getHeight();
                        }
                    });
        }
        return font(st, px);
    }

    private static float shapeTextTop(DrawingShape s, float[] frame, float scale, int total) {
        int pad = Math.round(3.6f * scale);
        return DrawingShape.TOP.equals(s.anchor) ? frame[1] + pad
                : DrawingShape.BOTTOM.equals(s.anchor) ? frame[1] + frame[3] - total - pad
                : frame[1] + (frame[3] - total) / 2;
    }

    private static float shapeLineLeft(DrawingShape s, float[] frame, float scale, Font f, String line) {
        int inset = Math.round(7.2f * scale);
        if (s.textBox && s.isRightToLeft(line)) {
            // a right-to-left paragraph starts at the box's right edge, as in Word
            return frame[0] + frame[2] - inset - f.stringWidth(line);
        }
        return s.textBox ? frame[0] + inset : frame[0] + (frame[2] - f.stringWidth(line)) / 2;
    }

    // where each painted line starts in the text; the painted lines are trimmed
    static int[] lineStarts(String text, List<String> lines) {
        int[] out = new int[lines.size()];
        int pos = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int at = line.length() == 0 ? -1 : text.indexOf(line, pos);
            if (at < 0) {
                // an empty line follows a newline
                int nl = text.indexOf('\n', pos);
                at = i == 0 ? 0 : nl < 0 ? pos : nl + 1;
            }
            out[i] = at;
            pos = at + line.length();
        }
        return out;
    }

    // the caret in the text frame: its top and height, as {x, y, height}
    private float[] shapeCaretInFrame(DrawingShape s, float[] frame, float scale, int offset) {
        ShapeText t = shapeText(s, frame, scale);
        int row = 0;
        for (int i = 0; i < t.starts.length; i++) {
            if (offset >= t.starts[i]) {
                row = i;
            }
        }
        String line = t.lines.get(row);
        int k = Math.max(0, Math.min(line.length(), offset - t.starts[row]));
        return new float[] {caretX(t.font, line, t.left(row), k, s.isRightToLeft(line)), t.top + row * t.lh, t.lh};
    }

    // where the caret after the first k characters of a painted line stands. A line whose
    // first strong character is right to left is drawn right to left: its runs are placed
    // from the line's right end in reading order, and a left-to-right run inside it (Latin
    // words, numbers such as "4" or "31.10.25") keeps its own order. Measuring from the left
    // put the caret, and every click, at the mirror image of the place in the text.
    static float caretX(Font f, String line, float left, int k) {
        return caretX(f, line, left, k, startsRtl(line));
    }

    // the same, for a line whose direction is known: a text box can be set to read right to
    // left whatever its characters are
    static float caretX(Font f, String line, float left, int k, boolean rtl) {
        if (!rtl) {
            return left + f.stringWidth(line.substring(0, k));
        }
        float right = left + f.stringWidth(line);
        int i = 0;
        while (i < line.length()) {
            int e = i + 1;
            boolean ltr = isLtrAt(line, i);
            while (e < line.length() && isLtrAt(line, e) == ltr) {
                e++;
            }
            if (ltr && k > i && k <= e) {
                // the run's left edge is where the text after it ends
                return right - f.stringWidth(line.substring(0, e)) + f.stringWidth(line.substring(i, k));
            }
            if (!ltr && k >= i && k <= e) {
                return right - f.stringWidth(line.substring(0, k));
            }
            i = e;
        }
        return right - f.stringWidth(line.substring(0, Math.min(k, line.length())));
    }

    // whether the character at i belongs to a left-to-right run inside right-to-left text: a
    // Latin letter or digit, or a separator or space between two of them
    private static boolean isLtrAt(String line, int i) {
        char c = line.charAt(i);
        if (isStrongLtr(c)) {
            return true;
        }
        if (c == ' ' || c == '.' || c == ',' || c == ':' || c == '/' || c == '-') {
            int a = i - 1;
            while (a >= 0 && line.charAt(a) == ' ') {
                a--;
            }
            int b = i + 1;
            while (b < line.length() && line.charAt(b) == ' ') {
                b++;
            }
            if (a < 0 || b >= line.length()) {
                return false;
            }
            char pa = line.charAt(a);
            char nb = line.charAt(b);
            if (c == ' ') {
                return isStrongLtr(pa) && isStrongLtr(nb);
            }
            return isDigit(pa) && isDigit(nb) && a == i - 1 && b == i + 1;
        }
        return false;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isStrongLtr(char c) {
        return isDigit(c) || c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= 0x00c0 && c <= 0x024f;
    }

    // whether the first strong character of a text is Hebrew or Arabic
    static boolean startsRtl(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x0590 && c <= 0x08ff || c >= 0xfb1d && c <= 0xfdff || c >= 0xfe70 && c <= 0xfefe) {
                return true;
            }
            if (c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= 0x00c0 && c <= 0x058f) {
                return false;
            }
        }
        return false;
    }

    private static final class FontWidths implements DrawingShape.Widths {
        private final Font font;

        FontWidths(Font font) {
            this.font = font;
        }

        @Override
        public float width(String t) {
            return font.stringWidth(t);
        }
    }

    private void paintShapeText(Graphics g, DrawingShape s, int x, int y, int w, int h,
            float scale) {
        ShapeText t = shapeText(s, new float[] {x, y, w, h}, scale);
        Font f = t.font;
        List<String> lines = t.lines;
        int lh = t.lh;
        int ty = (int) t.top;
        g.setFont(f);
        for (int row = 0; row < lines.size(); row++) {
            String line = lines.get(row);
            int tx = (int) t.left(row);
            if (s.textOutline >= 0) {
                g.setColor(s.textOutline);
                g.drawString(line, tx - 1, ty);
                g.drawString(line, tx + 1, ty);
                g.drawString(line, tx, ty - 1);
                g.drawString(line, tx, ty + 1);
            }
            if (DrawingShape.NO_WARP.equals(s.warp)) {
                g.setColor(s.textColor);
                g.drawString(line, tx, ty);
            } else {
                warped(g, s, f, line, tx, ty, h);
            }
            ty += lh;
        }
    }

    /// One line of WordArt text, each glyph moved by the shape's warp.
    private static void warped(Graphics g, DrawingShape s, Font f, String line, int tx, int ty,
            int h) {
        float lw = Math.max(1, f.stringWidth(line));
        int x = tx;
        g.setColor(s.textColor);
        for (int i = 0; i < line.length(); i++) {
            String c = line.substring(i, i + 1);
            int cw = f.stringWidth(c);
            float dy = s.warpOffset((x - tx + cw / 2f) / lw, h);
            g.drawString(c, x, ty + Math.round(dy));
            x += cw;
        }
    }

    private void paintFormatted(Graphics g, Picture p, Image source, int x, int y, int w, int h) {
        PictureFormat f = p.format;
        Image img = source;
        if (f.recolors()) {
            String key = p.id + ":" + p.dataLength() + ":" + p.hashCode() + ":look";
            img = images.get(key);
            if (img == null) {
                int[] rgb = source.getRGB();
                for (int i = 0; i < rgb.length; i++) {
                    rgb[i] = f.recolor(rgb[i]);
                }
                img = Image.createImage(rgb, source.getWidth(), source.getHeight());
                images.put(key, img);
            }
        }
        if (f.shadow) {
            int d = Math.max(2, w / 60);
            int a = g.getAlpha();
            g.setColor(0);
            g.setAlpha(a * 90 / 255);
            g.fillRect(x + d, y + d, w, h);
            g.setAlpha(a);
        }
        int alpha = g.getAlpha();
        if (f.transparency > 0) {
            g.setAlpha(alpha * (100 - f.transparency) / 100);
        }
        if (f.isCropped()) {
            // the whole image scaled so the kept part fills the box, clipped to the box
            int ow = Math.round(w * 100f / (100 - f.cropLeft - f.cropRight));
            int oh = Math.round(h * 100f / (100 - f.cropTop - f.cropBottom));
            int cx = g.getClipX();
            int cy = g.getClipY();
            int cw = g.getClipWidth();
            int ch = g.getClipHeight();
            g.clipRect(x, y, w, h);
            g.drawImage(img, x - ow * f.cropLeft / 100, y - oh * f.cropTop / 100, ow, oh);
            g.setClip(cx, cy, cw, ch);
        } else {
            g.drawImage(img, x, y, w, h);
        }
        g.setAlpha(alpha);
        if (f.borderColor >= 0) {
            g.setColor(f.borderColor);
            int t = Math.max(1, Math.round(f.borderWidth * w / Math.max(1f, p.width)));
            for (int i = 0; i < t; i++) {
                g.drawRect(x + i, y + i, w - 1 - 2 * i, h - 1 - 2 * i);
            }
        }
    }

    /// The decoded image of a picture, decoded once; null when it is linked or not an image
    /// the platform reads.
    ///
    /// #### Parameters
    ///
    /// - `p`: the picture
    ///
    /// #### Returns
    ///
    /// the image or null
    public Image image(Picture p) {
        String key = p.id + ":" + p.dataLength() + ":" + p.hashCode();
        Image img = images.get(key);
        if (img == null && !images.containsKey(key) && !p.isLinked()) {
            try {
                img = EncodedImage.create(p.data());
            } catch (RuntimeException e) {
                img = null;
            }
            images.put(key, img);
        }
        return img;
    }

    /// Where the first `chars` characters of an item end, in pixels from its left edge, by
    /// the measurer the item was laid out with.
    ///
    /// #### Parameters
    ///
    /// - `it`: a text item
    ///
    /// - `chars`: the number of characters
    ///
    /// - `scale`: pixels per point
    ///
    /// #### Returns
    ///
    /// the offset in pixels
    public int offset(LayoutItem it, int chars, float scale) {
        return chars <= 0 ? 0 : Math.round(measurer.width(it.text.substring(0, chars),
                it.style) * scale);
    }

    /// Draws an item a word at a time, each where the layout put it, in the graphics' current
    /// font and color. The font drawn at a whole pixel size is never exactly the one
    /// measured, and drawn in one piece the difference would add up along the run; this way
    /// it stays inside the space after each word.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `it`: a text item
    ///
    /// - `x`: its left edge in pixels
    ///
    /// - `y`: the top of its glyphs in pixels
    ///
    /// - `scale`: pixels per point
    public void drawWords(Graphics g, LayoutItem it, int x, int y, float scale) {
        String s = it.text;
        int n = s.length();
        int start = 0;
        while (start < n) {
            while (start < n && s.charAt(start) == ' ') {
                start++;
            }
            if (start >= n) {
                break;
            }
            int end = s.indexOf(' ', start);
            if (end < 0) {
                end = n;
            }
            int at = x + offset(it, start, scale);
            int box = x + offset(it, end, scale) - at;
            String word = shapeDigits(s.substring(start, end), numerals, s);
            if (perCharacter(it.style)) {
                drawCharacters(g, it, x, y, start, end, scale);
            } else if (repeated(word) || ScreenMeasurer.isMonospace(it.style)) {
                // a tab leader, or monospaced text: every character at its own measured place,
                // centred in its cell, so a run of them cannot drift into the text after it
                for (int k = start; k < end; k++) {
                    String c = shapeDigits(s.substring(k, k + 1), numerals, s);
                    int cx = x + offset(it, k, scale);
                    int cell = x + offset(it, k + 1, scale) - cx;
                    g.drawString(c, cx + (cell - g.getFont().stringWidth(c)) / 2, y);
                }
            } else {
                Font f = g.getFont();
                int ww = f.stringWidth(word);
                // A pixel past the box is the rounding of the two offsets, not an overflow: it
                // falls in the space after the word. Shrinking for it drew short words ("A",
                // "it", "mc") a visible size smaller than the run around them.
                if (ww > box + 1 && box > 0 && f.isTTFNativeFont()) {
                    // At a few pixels a glyph's advance rounds up, so a word drawn at the
                    // scaled size comes out wider than the box it was measured into, and
                    // centred there it covered its neighbours: a thumbnail's title read
                    // "Shapeandfills". Shrink just that word until it fits, on the same
                    // baseline. At ordinary sizes no word overflows and nothing is derived.
                    Font fit = f.derive(Math.max(1f, f.getPixelSize() * box / (float) ww),
                            f.getStyle());
                    g.setFont(fit);
                    g.drawString(word, at + (box - fit.stringWidth(word)) / 2,
                            y + f.getAscent() - fit.getAscent());
                    g.setFont(f);
                } else {
                    // centring the word splits the rounding difference between the gaps on
                    // either side instead of piling it on one
                    g.drawString(word, at + (box - ww) / 2, y);
                }
            }
            start = end;
        }
    }

    /// Draws characters one at a time, each centred in its measured cell, folded to capitals
    /// and, for small capitals, the lowercase ones in a reduced font on the same baseline.
    private void drawCharacters(Graphics g, LayoutItem it, int x, int y, int start, int end,
            float scale) {
        TextStyle st = it.style;
        Font f = g.getFont();
        Font small = null;
        if (EffectsMeasurer.isSmallCaps(st)) {
            float full = f.getPixelSize() > 0 ? f.getPixelSize() : f.getHeight();
            small = font(st, Math.max(1, (int) (full * EffectsMeasurer.SMALL_CAPS_RATIO)));
        }
        String s = it.text;
        for (int k = start; k < end; k++) {
            char raw = s.charAt(k);
            String c = st.displayText(String.valueOf(raw));
            Font use = small != null && EffectsMeasurer.isLower(raw) ? small : f;
            g.setFont(use);
            int cx = x + offset(it, k, scale);
            int cell = x + offset(it, k + 1, scale) - cx;
            g.drawString(c, cx + (cell - use.stringWidth(c)) / 2, y + f.getAscent() - use.getAscent());
        }
        g.setFont(f);
    }

    private static boolean repeated(String word) {
        if (word.length() < 3) {
            return false;
        }
        char c = word.charAt(0);
        for (int i = 1; i < word.length(); i++) {
            if (word.charAt(i) != c) {
                return false;
            }
        }
        return true;
    }

    static String rtrim(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == ' ') {
            end--;
        }
        return s.substring(0, end);
    }
}
