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

import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Stroke;
import com.codename1.ui.Transform;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.geom.Shape;
import com.codename1.util.MathUtil;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentLayout;
import com.codename1.wordprocessing.LayoutItem;
import com.codename1.wordprocessing.LayoutPainter;
import com.codename1.wordprocessing.Measurer;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.ScreenMeasurer;
import com.codename1.wordprocessing.Block;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Paints slides on a `Graphics`: thumbnails, the editor's canvas and the slide show all draw
/// through this class, and PDF export draws the same elements with the same geometry.
///
/// Text is laid out by `com.codename1.wordprocessing.DocumentLayout` and drawn by
/// `LayoutPainter`, charts by `com.codename1.ui.chart.Chart`, and diagrams are arranged by
/// `com.codename1.graph.arrange` -- nothing here measures or draws text by itself.
///
/// ```java
/// Image thumbnail(Presentation deck) {
///     SlideRenderer renderer = new SlideRenderer();
///     return renderer.toImage(deck, deck.getSlides().get(0), 320);
/// }
/// ```
public class SlideRenderer {
    private static final int MAX_CACHE = 256;

    /// How a slide show is showing an element partway through a build: its opacity, offset,
    /// scale and how much of it a wipe has revealed.
    public static final class ElementState {
        /// The opacity, 0 to 1.
        public float alpha = 1;

        /// The horizontal offset in points.
        public float dx;

        /// The vertical offset in points.
        public float dy;

        /// The scale about the element's centre.
        public float scale = 1;

        /// Degrees turned by action builds, on top of the element's own rotation.
        public float rotation;

        /// The fraction revealed left to right by a wipe, 0 to 1.
        public float reveal = 1;

        /// True when the element is not painted at all.
        public boolean hidden;

        /// The fraction of the element's text units shown, 0 to 1, for a build that delivers
        /// text a unit at a time. 1 shows all of it.
        public float textReveal = 1;

        /// What a text unit is while `textReveal` is below 1: a `Build` delivery constant.
        public String textDelivery = Build.ALL_AT_ONCE;

        /// The effect each unit of delivered text arrives or leaves with: a `Build` effect.
        public String textEffect = Build.APPEAR;

        /// The side a moving unit of delivered text comes from: a `Transition.FROM_` constant.
        public String textDirection = Transition.FROM_BOTTOM;
    }

    private final ScreenMeasurer measurer = new ScreenMeasurer();
    private final LayoutPainter painter = new LayoutPainter(measurer);
    private final Map<Object, Object> cache = new HashMap<Object, Object>();
    private int fontGeneration = Font.getInstalledFontGeneration();

    /// The measurer text is laid out with on the screen.
    ///
    /// #### Returns
    ///
    /// the measurer
    public Measurer getMeasurer() {
        return measurer;
    }

    /// Paints a slide.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `presentation`: the presentation the slide belongs to
    ///
    /// - `slide`: the slide
    ///
    /// - `x`: where the slide's left edge goes, in pixels
    ///
    /// - `y`: where its top edge goes
    ///
    /// - `scale`: pixels per point
    public void paint(Graphics g, Presentation presentation, Slide slide, int x, int y,
            float scale) {
        paint(g, presentation, slide, x, y, scale, null);
    }

    /// Paints a slide with some elements partway through their builds.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `presentation`: the presentation
    ///
    /// - `slide`: the slide
    ///
    /// - `x`: left edge in pixels
    ///
    /// - `y`: top edge
    ///
    /// - `scale`: pixels per point
    ///
    /// - `states`: element states by id, or null to paint every element as it is
    public void paint(Graphics g, Presentation presentation, Slide slide, int x, int y,
            float scale, Map<String, ElementState> states) {
        int alpha = g.getAlpha();
        boolean aa = g.isAntiAliased();
        g.setAntiAliased(true);
        g.pushClip();
        g.clipRect(x, y, Math.round(presentation.width * scale),
                Math.round(presentation.height * scale));
        try {
            paintSlide(new ScreenPainter(g, x, y, scale), presentation, slide, states);
        } finally {
            g.popClip();
            g.setAlpha(alpha);
            g.setAntiAliased(aa);
        }
    }

    /// Paints one element, for a view that draws a dragged element by itself.
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics
    ///
    /// - `e`: the element
    ///
    /// - `x`: where the slide's left edge is, in pixels
    ///
    /// - `y`: where its top edge is
    ///
    /// - `scale`: pixels per point
    public void paintElement(Graphics g, SlideElement e, int x, int y, float scale) {
        int alpha = g.getAlpha();
        try {
            element(new ScreenPainter(g, x, y, scale), e, null, cache);
        } finally {
            g.setAlpha(alpha);
        }
    }

    /// Renders a slide into a new image.
    ///
    /// #### Parameters
    ///
    /// - `presentation`: the presentation
    ///
    /// - `slide`: the slide
    ///
    /// - `width`: the image width in pixels; the height follows the slide's proportions
    ///
    /// #### Returns
    ///
    /// the image
    public Image toImage(Presentation presentation, Slide slide, int width) {
        float scale = width / presentation.width;
        int h = Math.max(1, Math.round(presentation.height * scale));
        Image img = Image.createImage(Math.max(1, width), h, 0xffffffff);
        Graphics g = img.getGraphics();
        paint(g, presentation, slide, 0, 0, scale);
        return img;
    }

    /// Forgets laid out text and rendered charts, for when memory is short.
    public void clearCache() {
        cache.clear();
    }

    // --------------------------------------------------------------- shared painting

    /// Paints a slide with a painter: background, then every element back to front.
    static void paintSlide(SlidePainter p, Presentation presentation, Slide slide,
            Map<String, ElementState> states) {
        paintSlide(p, presentation, slide, states, new HashMap<Object, Object>());
    }

    private void paintSlide(ScreenPainter p, Presentation presentation, Slide slide,
            Map<String, ElementState> states) {
        int generation = Font.getInstalledFontGeneration();
        if (cache.size() > MAX_CACHE || generation != fontGeneration) {
            // text laid out in a replacement for a font that has since arrived is
            // laid out again
            fontGeneration = generation;
            cache.clear();
        }
        paintSlide(p, presentation, slide, states, cache);
    }

    private static void paintSlide(SlidePainter p, Presentation presentation, Slide slide,
            Map<String, ElementState> states, Map<Object, Object> cache) {
        GeneralPath all = rect(0, 0, presentation.width, presentation.height);
        background(p, slide.background, all, presentation.width, presentation.height);
        for (SlideElement e : slide.elements) {
            element(p, e, states, cache);
        }
    }

    private static void background(SlidePainter p, Fill f, GeneralPath area, float w,
            float h) {
        if (!f.isVisible()) {
            return;
        }
        if (f.kind == Fill.PICTURE) {
            pictureFill(p, f, 0, 0, w, h);
        } else if (f.kind == Fill.GRADIENT) {
            gradientFill(p, area, f, 0, 0, w, h);
        } else {
            p.fill(area, f.color, f.alpha);
        }
    }

    /// Paints a picture fill over a box: stretched, or repeated as tiles when the fill tiles.
    /// Each tile is one picture call cropped to the part of it inside the box, so every
    /// painter (screen and PDF) repeats the picture without knowing about tiles.
    static void pictureFill(SlidePainter p, Fill f, float x, float y, float w, float h) {
        float[] t = f.getTile();
        float[] n = t == null ? null : com.codename1.impl.office.OdfText.imageSize(
                f.picture.data());
        float tw = n == null ? 0 : n[0] * t[0];
        float th = n == null ? 0 : n[1] * t[1];
        if (n == null || tw < 0.5f || th < 0.5f
                || (w / tw + 2) * (h / th + 2) > MAX_TILES) {
            p.picture(f.picture, x, y, w, h, 0, 0, 0, 0, false, false, f.alpha);
            return;
        }
        String a = f.tileAlign == null ? "tl" : f.tileAlign;
        float ox = x + t[2];
        float oy = y + t[3];
        if (a.endsWith("r") && !"ctr".equals(a)) {
            ox += w - tw;
        } else if (!a.endsWith("l")) {
            ox += (w - tw) / 2;
        }
        if (a.startsWith("b")) {
            oy += h - th;
        } else if (!a.startsWith("t")) {
            oy += (h - th) / 2;
        }
        int i0 = (int) Math.floor((x - ox) / tw);
        int j0 = (int) Math.floor((y - oy) / th);
        for (int j = j0; oy + j * th < y + h; j++) {
            float ty = oy + j * th;
            float iy = Math.max(y, ty);
            float ih = Math.min(y + h, ty + th) - iy;
            boolean fv = t[5] != 0 && (j & 1) != 0;
            for (int i = i0; ox + i * tw < x + w; i++) {
                float tx = ox + i * tw;
                float ix = Math.max(x, tx);
                float iw = Math.min(x + w, tx + tw) - ix;
                if (iw <= 0 || ih <= 0) {
                    continue;
                }
                boolean fh = t[4] != 0 && (i & 1) != 0;
                p.picture(f.picture, ix, iy, iw, ih, (ix - tx) / tw, (iy - ty) / th,
                        (tx + tw - ix - iw) / tw, (ty + th - iy - ih) / th, fh, fv, f.alpha);
            }
        }
    }

    // a picture tiled finer than this many tiles is stretched instead
    private static final int MAX_TILES = 4096;

    // the round play button a clip's poster carries, in its middle
    private static void playBadge(SlidePainter p, SlideElement e) {
        float r = Math.max(6, Math.min(e.width, e.height) / 8);
        float cx = e.x + e.width / 2;
        float cy = e.y + e.height / 2;
        GeneralPath circle = new GeneralPath();
        circle.arc(cx - r, cy - r, 2 * r, 2 * r, 0, Math.PI * 2);
        circle.closePath();
        p.fill(circle, 0x000000, 0.55f);
        GeneralPath tri = new GeneralPath();
        tri.moveTo(cx - r * 0.35f, cy - r * 0.5f);
        tri.lineTo(cx + r * 0.55f, cy);
        tri.lineTo(cx - r * 0.35f, cy + r * 0.5f);
        tri.closePath();
        p.fill(tri, 0xffffff, 0.95f);
    }

    static GeneralPath rect(float x, float y, float w, float h) {
        GeneralPath r = new GeneralPath();
        r.moveTo(x, y);
        r.lineTo(x + w, y);
        r.lineTo(x + w, y + h);
        r.lineTo(x, y + h);
        r.closePath();
        return r;
    }

    static void element(SlidePainter p, SlideElement in, Map<String, ElementState> states,
            Map<Object, Object> cache) {
        // a 3D scene or a glued connector is drawn as its placeholder box or line
        SlideElement e = in instanceof KeptMarkupElement ? ((KeptMarkupElement) in).getFallback() : in;
        ElementState st = states == null ? null : states.get(e.id);
        if (st != null && (st.hidden || st.alpha <= 0)) {
            return;
        }
        float cx = e.x + e.width / 2;
        float cy = e.y + e.height / 2;
        float[] clip = null;
        if (st != null && st.reveal < 1) {
            clip = new float[] {e.x - 2, e.y - 2, (e.width + 4) * Math.max(0, st.reveal),
                e.height + 4};
        }
        p.push(cx, cy, e.rotation + (st == null ? 0 : st.rotation), st == null ? 0 : st.dx, st == null ? 0 : st.dy,
                st == null ? 1 : st.scale, (st == null ? 1 : st.alpha) * e.getOpacity(), clip);
        try {
            if (e instanceof ShapeElement) {
                shape(p, (ShapeElement) e, cache, st);
            } else if (e instanceof PictureElement) {
                PictureElement pe = (PictureElement) e;
                p.picture(pe.picture, e.x, e.y, e.width, e.height, pe.cropLeft, pe.cropTop,
                        pe.cropRight, pe.cropBottom, e.flipH, e.flipV, 1);
                if (pe.line.isVisible()) {
                    p.stroke(rect(e.x, e.y, e.width, e.height), pe.line);
                }
                if (pe.isMedia()) {
                    playBadge(p, e);
                }
            } else if (e instanceof EmbeddedPartElement) {
                embedded(p, (EmbeddedPartElement) e);
            } else if (e instanceof TableElement) {
                table(p, (TableElement) e, cache);
            } else if (e instanceof ChartElement) {
                p.chart((ChartElement) e, e.x, e.y, e.width, e.height);
            } else if (e instanceof DiagramElement) {
                GroupElement g = (GroupElement) cached(cache, e, null);
                if (g == null) {
                    g = ((DiagramElement) e).toGroup();
                    cache.put(e, g);
                }
                for (SlideElement c : g.children) {
                    element(p, c, null, cache);
                }
            } else if (e instanceof GroupElement) {
                for (SlideElement c : ((GroupElement) e).children) {
                    element(p, c, states, cache);
                }
            }
        } finally {
            p.pop();
        }
    }

    /// An embedded part's preview, or a light frame where it has none yet.
    private static void embedded(SlidePainter p, EmbeddedPartElement e) {
        if (e.preview != null) {
            p.picture(e.preview, e.x, e.y, e.width, e.height, 0, 0, 0, 0, false, false, 1);
            return;
        }
        GeneralPath r = rect(e.x, e.y, e.width, e.height);
        p.fill(r, 0xf2f2f2, 1);
        p.stroke(r, new LineStyle(0xb0b0b0, 1));
    }

    private static Object cached(Map<Object, Object> cache, Object key, Object extra) {
        return cache.get(extra == null ? key : new Key(key, extra));
    }

    /// The outline of a shape in slide points, flipped as the shape says.
    ///
    /// #### Parameters
    ///
    /// - `s`: the shape
    ///
    /// #### Returns
    ///
    /// the path
    public static GeneralPath outline(ShapeElement s) {
        return placed(s, ShapeGeometry.path(s, s.width, s.height));
    }

    private static GeneralPath placed(ShapeElement s, GeneralPath local) {
        Transform t = Transform.makeTranslation(s.x, s.y);
        if (s.flipH || s.flipV) {
            t.translate(s.width / 2, s.height / 2);
            t.scale(s.flipH ? -1 : 1, s.flipV ? -1 : 1);
            t.translate(-s.width / 2, -s.height / 2);
        }
        Shape moved = local.createTransformedShape(t);
        return moved instanceof GeneralPath ? (GeneralPath) moved : new GeneralPath(moved);
    }

    /// Paints a drop shadow: the outline moved by the shadow's offset, its soft edge as
    /// strokes of shrinking width whose overlap darkens towards the shape.
    static void shadow(SlidePainter p, ShapeElement s, GeneralPath path, Shadow shadow) {
        Shape moved = path.createTransformedShape(Transform.makeTranslation(shadow.dx(),
                shadow.dy()));
        GeneralPath sh = moved instanceof GeneralPath ? (GeneralPath) moved : new GeneralPath(moved);
        float lineWidth = s.isLine() ? Math.max(1f, s.line.width) : 0;
        int steps = shadow.blur < 0.5f ? 1 : 4;
        float layer = steps == 1 ? shadow.opacity
                : 1 - (float) MathUtil.pow(1 - shadow.opacity, 1.0 / steps);
        for (int i = steps - 1; i >= 1; i--) {
            float w = lineWidth + shadow.blur * i / (steps - 1f);
            p.stroke(sh, new LineStyle(shadow.color, w, LineStyle.SOLID, layer,
                    LineStyle.ARROW_NONE, LineStyle.ARROW_NONE));
        }
        if (s.isLine()) {
            p.stroke(sh, new LineStyle(shadow.color, lineWidth, LineStyle.SOLID, layer,
                    LineStyle.ARROW_NONE, LineStyle.ARROW_NONE));
        } else {
            p.fill(sh, shadow.color, layer);
        }
    }

    private static void shape(SlidePainter p, ShapeElement s, Map<Object, Object> cache,
            ElementState st) {
        GeneralPath path = outline(s);
        CustomGeometry custom = s.getCustomGeometry();
        // a freeform path may be filled but not stroked, or the other way round
        GeneralPath strokePath = custom == null ? path
                : placed(s, custom.toPath(s.width, s.height, false));
        Shadow shadow = s.getShadow();
        if (shadow != null && shadow.opacity > 0) {
            shadow(p, s, path, shadow);
        }
        if (!s.isLine() && s.fill.isVisible()) {
            if (s.fill.kind == Fill.GRADIENT) {
                gradientFill(p, path, s.fill, s.x, s.y, s.width, s.height);
            } else if (s.fill.kind == Fill.PICTURE) {
                pictureFill(p, s.fill, s.x, s.y, s.width, s.height);
            } else {
                p.fill(path, s.fill.color, s.fill.alpha);
            }
        }
        if (s.line.isVisible()) {
            p.stroke(strokePath, s.line);
            if (s.isLine()) {
                arrows(p, s);
            }
        }
        if (s.text != null && !s.text.blocks.isEmpty() && s.width > 1 && s.height > 1) {
            TextBoxLayout tl = textLayout(s, p.measurer(), cache);
            if (tl.layout.getPageCount() > 0) {
                List<LayoutItem> items = tl.layout.getPage(0).getItems();
                float tx = s.x + tl.offsetX;
                float ty = s.y + tl.offsetY;
                if (st != null && st.textReveal < 1) {
                    float[] c = cuts(items, st.textDelivery, st.textReveal);
                    p.text(range(items, 0, (int) c[0]), tl.layout.getMeasurer(), tx, ty,
                            tl.shrink);
                    if (c[1] > c[0] && c[2] > 0) {
                        unit(p, range(items, (int) c[0], (int) c[1]), tl, tx, ty, st, c[2]);
                    }
                } else {
                    p.text(items, tl.layout.getMeasurer(), tx, ty, tl.shrink);
                }
            }
        }
    }

    /// The part of laid out text a build delivering it a unit at a time has shown: whole
    /// paragraphs, words or letters in reading order, `fraction` of them rounded down, with
    /// the shading and underlines under them.
    ///
    /// #### Parameters
    ///
    /// - `items`: the laid out text
    ///
    /// - `delivery`: a `Build` delivery constant
    ///
    /// - `fraction`: how much has arrived, 0 to 1
    ///
    /// #### Returns
    ///
    /// the items to paint
    static List<LayoutItem> revealed(List<LayoutItem> items, String delivery, float fraction) {
        float[] c = cuts(items, delivery, fraction);
        return c[0] >= c[3] ? items : range(items, 0, (int) c[0]);
    }

    // where delivered text is cut: {characters shown, end of the unit arriving, how far
    // that unit has come from 0 to 1, all characters}
    static float[] cuts(List<LayoutItem> items, String delivery, float fraction) {
        // the end of every unit, counted in characters over the text items in order
        int[] ends = new int[16];
        int units = 0;
        int index = 0;
        String para = null;
        boolean inWord = false;
        boolean byPara = Build.BY_PARAGRAPH.equals(delivery);
        boolean byWord = Build.BY_WORD.equals(delivery);
        for (LayoutItem it : items) {
            if (it.kind != LayoutItem.TEXT || it.text == null) {
                continue;
            }
            if (para != null && !para.equals(it.paragraphId) && index > 0) {
                // a paragraph ends its last word as well as itself
                if (byPara || byWord && inWord) {
                    ends = add(ends, units++, index);
                }
                inWord = false;
            }
            para = it.paragraphId;
            for (int k = 0; k < it.text.length(); k++) {
                char c = it.text.charAt(k);
                boolean space = c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == 0xa0;
                if (byWord && inWord && space) {
                    ends = add(ends, units++, index);
                }
                inWord = !space;
                index++;
                if (!byPara && !byWord && !space) {
                    ends = add(ends, units++, index);
                }
            }
        }
        if ((byPara || byWord) && index > 0 && (units == 0 || ends[units - 1] < index)) {
            ends = add(ends, units++, index);
        }
        float exact = Math.max(0, fraction) * units;
        int shown = (int) Math.floor(exact + 0.0001f);
        if (shown >= units) {
            return new float[] {index, index, 0, index};
        }
        int cut = shown == 0 ? 0 : ends[shown - 1];
        return new float[] {cut, ends[shown], Math.max(0, exact - shown), index};
    }

    // the characters from `from` to `to` of laid out text, with every fill and line that
    // lies under them cut to their span; other items go with the text before them
    static List<LayoutItem> range(List<LayoutItem> items, int from, int to) {
        List<LayoutItem> text = new ArrayList<LayoutItem>();
        int at = 0;
        for (LayoutItem it : items) {
            if (it.kind != LayoutItem.TEXT || it.text == null) {
                continue;
            }
            int n = it.text.length();
            if (at + n > from && at < to) {
                text.add(it.slice(Math.max(0, from - at), Math.min(n, to - at)));
            }
            at += n;
        }
        List<LayoutItem> out = new ArrayList<LayoutItem>();
        int ti = 0;
        at = 0;
        for (LayoutItem it : items) {
            if (it.kind == LayoutItem.TEXT && it.text != null) {
                int n = it.text.length();
                if (at + n > from && at < to && ti < text.size()) {
                    out.add(text.get(ti++));
                }
                at += n;
            } else if (it.kind == LayoutItem.FILL || it.kind == LayoutItem.LINE) {
                // a fill or line is cut to the delivered text on the lines it crosses
                float left = Float.MAX_VALUE;
                float right = -Float.MAX_VALUE;
                for (LayoutItem t : text) {
                    if (t.y < it.y + it.height && t.y + t.height > it.y) {
                        left = Math.min(left, t.x);
                        right = Math.max(right, t.x + t.width);
                    }
                }
                LayoutItem cut = right > left ? it.within(left, right) : null;
                if (cut != null) {
                    out.add(cut);
                }
            } else if (at < to && at >= from) {
                out.add(it);
            }
        }
        return out;
    }

    // paints the unit of delivered text that is arriving, `u` of the way in, with the
    // build's effect: it fades, moves, grows or is wiped in rather than popping
    private static void unit(SlidePainter p, List<LayoutItem> unit, TextBoxLayout tl, float tx,
            float ty, ElementState st, float u) {
        if (unit.isEmpty()) {
            return;
        }
        float l = Float.MAX_VALUE;
        float t = Float.MAX_VALUE;
        float r = -Float.MAX_VALUE;
        float b = -Float.MAX_VALUE;
        for (LayoutItem it : unit) {
            l = Math.min(l, it.x);
            t = Math.min(t, it.y);
            r = Math.max(r, it.x + it.width);
            b = Math.max(b, it.y + it.height);
        }
        float k = tl.shrink;
        float cx = tx + (l + r) / 2 * k;
        float cy = ty + (t + b) / 2 * k;
        String e = st.textEffect;
        float alpha = 1;
        float scale = 1;
        float dx = 0;
        float dy = 0;
        float[] clip = null;
        if (Build.APPEAR.equals(e)) {
            if (u < 1) {
                return;
            }
        } else if (Build.FLY.equals(e) || Build.MOVE_IN.equals(e)) {
            float d = (1 - u) * Math.max(12, (b - t) * k * 1.5f);
            String dir = st.textDirection;
            if (Transition.FROM_LEFT.equals(dir)) {
                dx = -d;
            } else if (Transition.FROM_RIGHT.equals(dir)) {
                dx = d;
            } else if (Transition.FROM_TOP.equals(dir)) {
                dy = -d;
            } else {
                dy = d;
            }
            alpha = Build.FLY.equals(e) ? u : 1;
        } else if (Build.ZOOM.equals(e) || Build.SCALE.equals(e) || Build.POP.equals(e)) {
            scale = Build.POP.equals(e) ? u * (1 + 0.25f * (1 - u)) : u;
            alpha = u;
        } else if (Build.WIPE.equals(e)) {
            clip = new float[] {tx + l * k - 1, ty + t * k - 1, (r - l) * k * u + 2,
                (b - t) * k + 2};
        } else {
            alpha = u;
        }
        p.push(cx, cy, 0, dx, dy, scale, alpha, clip);
        try {
            p.text(unit, tl.layout.getMeasurer(), tx, ty, k);
        } finally {
            p.pop();
        }
    }

    private static int[] add(int[] a, int i, int v) {
        int[] r = a;
        if (i >= r.length) {
            r = new int[r.length * 2];
            System.arraycopy(a, 0, r, 0, a.length);
        }
        r[i] = v;
        return r;
    }

    /// The text of a shape laid out, cached by frame and size.
    static TextBoxLayout textLayout(ShapeElement s, Measurer m, Map<Object, Object> cache) {
        Key k = new Key(s.text, new Key(Float.valueOf(s.width), Float.valueOf(s.height)));
        Object o = cache.get(k);
        if (o instanceof TextBoxLayout && ((TextBoxLayout) o).layout.getMeasurer() == m) { // NOPMD CompareObjectsWithEquals - the same measurer instance
            return (TextBoxLayout) o;
        }
        TextBoxLayout t = TextBoxLayout.of(s.text, s.width, s.height, m);
        cache.put(k, t);
        return t;
    }

    private static void arrows(SlidePainter p, ShapeElement s) {
        if (LineStyle.ARROW_NONE.equals(s.line.head) && LineStyle.ARROW_NONE.equals(s.line.tail)) {
            return;
        }
        float x1 = s.flipH ? s.x + s.width : s.x;
        float y1 = s.flipV ? s.y + s.height : s.y;
        float x2 = s.flipH ? s.x : s.x + s.width;
        float y2 = s.flipV ? s.y : s.y + s.height;
        float size = Math.max(6, s.line.width * 3.5f);
        LineStyle solid = s.line.withDash(LineStyle.SOLID);
        // a stated arrowhead size scales the medium one by its width and length together
        GeneralPath head = ShapeGeometry.arrowHead(s.line.head, x1, y1, x2, y2,
                size * endScale(s.line.getHeadWidth(), s.line.getHeadLength()));
        GeneralPath tail = ShapeGeometry.arrowHead(s.line.tail, x2, y2, x1, y1,
                size * endScale(s.line.getTailWidth(), s.line.getTailLength()));
        if (head != null) {
            arrow(p, head, s.line.head, solid);
        }
        if (tail != null) {
            arrow(p, tail, s.line.tail, solid);
        }
    }

    private static float endScale(String w, String len) {
        return (sizeScale(w) + sizeScale(len)) / 2;
    }

    private static float sizeScale(String s) {
        if (LineStyle.SIZE_SMALL.equals(s)) {
            return 0.6f;
        }
        return LineStyle.SIZE_LARGE.equals(s) ? 1.5f : 1;
    }

    private static void arrow(SlidePainter p, GeneralPath path, String kind, LineStyle line) {
        if (LineStyle.ARROW_OPEN.equals(kind)) {
            p.stroke(path, line);
        } else {
            p.fill(path, line.color, line.alpha);
        }
    }

    private static void table(SlidePainter p, TableElement t, Map<Object, Object> cache) {
        Key k = new Key(t.table, new Key(Float.valueOf(t.width), p.measurer()));
        Object o = cache.get(k);
        DocumentLayout l;
        if (o instanceof DocumentLayout) {
            l = (DocumentLayout) o;
        } else {
            List<Block> blocks = new ArrayList<Block>();
            blocks.add(t.table);
            PageSpec page = PageSpec.box(Math.max(2, t.width), 100000, 0, 0, 0, 0);
            l = new DocumentLayout(new Document(blocks, page, null, 1), p.measurer());
            cache.put(k, l);
        }
        if (l.getPageCount() > 0) {
            p.text(l.getPage(0).getItems(), l.getMeasurer(), t.x, t.y, 1);
        }
    }

    /// The line a gradient runs along across a box at an angle in degrees (0 runs left to
    /// right, 90 top to bottom): x1, y1, x2, y2 in the box's units, through its centre and
    /// long enough that both corners on the line's normals get the end colors.
    static float[] gradientLine(float x, float y, float w, float h, float angle) {
        double a = Math.toRadians(angle);
        double ux = Math.cos(a);
        double uy = Math.sin(a);
        double half = Math.abs(w / 2 * ux) + Math.abs(h / 2 * uy);
        double cx = x + w / 2.0;
        double cy = y + h / 2.0;
        return new float[] {(float) (cx - ux * half), (float) (cy - uy * half),
            (float) (cx + ux * half), (float) (cy + uy * half)};
    }

    /// The bands a gradient is painted in where no gradient paint exists (PDF, whose writer
    /// has no shading objects): `count` quadrilaterals across the box at the
    /// gradient's angle, and the color of each.
    static float[][] gradientBands(float x, float y, float w, float h, float angle, int count) {
        double a = Math.toRadians(angle);
        double ux = Math.cos(a);
        double uy = Math.sin(a);
        // the extent of the box along the gradient direction
        double half = Math.abs(w / 2 * ux) + Math.abs(h / 2 * uy);
        double cx = x + w / 2.0;
        double cy = y + h / 2.0;
        double px = -uy;
        double py = ux;
        double side = Math.sqrt(w * w + h * h);
        float[][] bands = new float[count][];
        for (int i = 0; i < count; i++) {
            double t0 = -half + 2 * half * i / count;
            double t1 = -half + 2 * half * (i + 1) / count + 0.5;
            bands[i] = new float[] {
                (float) (cx + ux * t0 - px * side), (float) (cy + uy * t0 - py * side),
                (float) (cx + ux * t1 - px * side), (float) (cy + uy * t1 - py * side),
                (float) (cx + ux * t1 + px * side), (float) (cy + uy * t1 + py * side),
                (float) (cx + ux * t0 + px * side), (float) (cy + uy * t0 + py * side)};
        }
        return bands;
    }

    /// Fills an area with a gradient fill: two colors through the painter's own gradient,
    /// several stops along a line, or a radial gradient as copies of the outline shrinking
    /// towards its centre, each in the color of its distance from it.
    static void gradientFill(SlidePainter p, GeneralPath path, Fill f, float x, float y,
            float w, float h) {
        if (!f.hasStops()) {
            p.gradient(path, f.color, f.color2, f.angle, f.alpha, x, y, w, h);
            return;
        }
        if (!f.isRadial()) {
            p.gradient(path, f.getStopPositions(), f.getStopColors(), f.angle, f.alpha, x, y,
                    w, h);
            return;
        }
        float cx = x + w / 2;
        float cy = y + h / 2;
        int steps = 32;
        // the outermost ring opaque at the fill's alpha, the inner ones over it
        p.fill(path, f.colorAt(1), f.alpha);
        for (int i = steps - 1; i >= 1; i--) {
            float k = i / (float) steps;
            Transform t = Transform.makeTranslation(cx, cy);
            t.scale(k, k);
            t.translate(-cx, -cy);
            Shape ring = path.createTransformedShape(t);
            p.fill(ring instanceof GeneralPath ? (GeneralPath) ring : new GeneralPath(ring),
                    f.colorAt(k), f.alpha);
        }
    }

    static int mix(int from, int to, float t) {
        int r = Math.round(((from >> 16) & 0xff) * (1 - t) + ((to >> 16) & 0xff) * t);
        int g = Math.round(((from >> 8) & 0xff) * (1 - t) + ((to >> 8) & 0xff) * t);
        int b = Math.round((from & 0xff) * (1 - t) + (to & 0xff) * t);
        return (r << 16) | (g << 8) | b;
    }

    /// A key of two parts.
    static final class Key {
        private final Object a;
        private final Object b;

        Key(Object a, Object b) {
            this.a = a;
            this.b = b;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) {
                return false;
            }
            Key k = (Key) o;
            return a.equals(k.a) && b.equals(k.b);
        }

        @Override
        public int hashCode() {
            return a.hashCode() * 31 + b.hashCode();
        }
    }

    // --------------------------------------------------------------- the screen

    /// Paints in pixels: points times `scale` from (`ox`, `oy`).
    private final class ScreenPainter implements SlidePainter {
        private final Graphics g;
        private final float ox;
        private final float oy;
        private final float scale;
        private final List<Object[]> stack = new ArrayList<Object[]>();
        private float alpha = 1;

        ScreenPainter(Graphics g, int ox, int oy, float scale) {
            this.g = g;
            this.ox = ox;
            this.oy = oy;
            this.scale = scale;
            // paint under whatever alpha the caller set: a fading transition draws the new
            // slide this way, and an element's own alpha multiplies into it
            this.alpha = g.getAlpha() / 255f;
        }

        private int px(float x) {
            return Math.round(ox + x * scale);
        }

        private int py(float y) {
            return Math.round(oy + y * scale);
        }

        private Shape pixels(GeneralPath path) {
            Transform t = Transform.makeTranslation(ox, oy);
            t.scale(scale, scale);
            return path.createTransformedShape(t);
        }

        @Override
        public Measurer measurer() {
            return measurer;
        }

        @Override
        public void push(float cx, float cy, float rotation, float dx, float dy, float s,
                float a, float[] clip) {
            Transform before = null;
            boolean transformed = (rotation != 0 || dx != 0 || dy != 0 || s != 1)
                    && g.isTransformSupported();
            if (transformed) {
                before = g.getTransform();
                Transform t = before.copy();
                float pcx = ox + cx * scale;
                float pcy = oy + cy * scale;
                t.translate(pcx + dx * scale, pcy + dy * scale);
                if (rotation != 0) {
                    t.rotate((float) Math.toRadians(rotation), 0, 0);
                }
                if (s != 1) {
                    t.scale(s, s);
                }
                t.translate(-pcx, -pcy);
                g.setTransform(t);
            }
            if (clip != null) {
                g.pushClip();
                g.clipRect(px(clip[0]), py(clip[1]), Math.max(0, Math.round(clip[2] * scale)),
                        Math.round(clip[3] * scale));
            }
            stack.add(new Object[] {before, Float.valueOf(alpha), Boolean.valueOf(clip != null),
                    Boolean.valueOf(transformed)});
            alpha *= a;
        }

        @Override
        public void pop() {
            Object[] top = stack.remove(stack.size() - 1);
            if (Boolean.TRUE.equals(top[2])) {
                g.popClip();
            }
            if (Boolean.TRUE.equals(top[3])) {
                g.setTransform((Transform) top[0]);
            }
            alpha = ((Float) top[1]).floatValue();
        }

        private void alpha(float a) {
            g.setAlpha(Math.max(0, Math.min(255, Math.round(255 * a * alpha))));
        }

        @Override
        public void fill(GeneralPath path, int color, float a) {
            g.setColor(color);
            alpha(a);
            if (g.isShapeSupported()) {
                g.fillShape(pixels(path));
            } else {
                float[] b = path.getBounds2D();
                g.fillRect(px(b[0]), py(b[1]), Math.round(b[2] * scale),
                        Math.round(b[3] * scale));
            }
        }

        @Override
        public void gradient(GeneralPath path, int from, int to, float angle, float a, float x,
                float y, float w, float h) {
            if (!g.isShapeSupported()) {
                fill(path, mix(from, to, 0.5f), a);
                return;
            }
            float[] ends = gradientLine(x, y, w, h, angle);
            alpha(a);
            // core's own gradient paint, honoured by fillShape on every port that fills shapes
            g.setColor(new com.codename1.ui.LinearGradientPaint(ox + ends[0] * scale,
                    oy + ends[1] * scale, ox + ends[2] * scale, oy + ends[3] * scale,
                    new float[] {0, 1}, new int[] {0xff000000 | from, 0xff000000 | to},
                    com.codename1.ui.MultipleGradientPaint.CycleMethod.NO_CYCLE,
                    com.codename1.ui.MultipleGradientPaint.ColorSpaceType.SRGB, null));
            g.fillShape(pixels(path));
            g.setColor(from);
        }

        @Override
        public void gradient(GeneralPath path, float[] positions, int[] colors, float angle,
                float a, float x, float y, float w, float h) {
            if (!g.isShapeSupported()) {
                fill(path, colors[colors.length / 2], a);
                return;
            }
            float[] ends = gradientLine(x, y, w, h, angle);
            alpha(a);
            int[] argb = new int[colors.length];
            for (int i = 0; i < argb.length; i++) {
                argb[i] = 0xff000000 | colors[i];
            }
            g.setColor(new com.codename1.ui.LinearGradientPaint(ox + ends[0] * scale,
                    oy + ends[1] * scale, ox + ends[2] * scale, oy + ends[3] * scale,
                    positions, argb,
                    com.codename1.ui.MultipleGradientPaint.CycleMethod.NO_CYCLE,
                    com.codename1.ui.MultipleGradientPaint.ColorSpaceType.SRGB, null));
            g.fillShape(pixels(path));
            g.setColor(colors[0]);
        }

        @Override
        public void stroke(GeneralPath path, LineStyle line) {
            g.setColor(line.color);
            alpha(line.alpha);
            float wpx = Math.max(1, line.width * scale);
            if (!g.isShapeSupported()) {
                float[] b = path.getBounds2D();
                g.drawRect(px(b[0]), py(b[1]), Math.round(b[2] * scale),
                        Math.round(b[3] * scale));
                return;
            }
            Stroke st = new Stroke(wpx, Stroke.CAP_ROUND, LineStyle.JOIN_MITER.equals(line.getJoin())
                    ? Stroke.JOIN_MITER : LineStyle.JOIN_BEVEL.equals(line.getJoin())
                    ? Stroke.JOIN_BEVEL : Stroke.JOIN_ROUND,
                    line.getMiterLimit() > 0 ? line.getMiterLimit() : 4);
            if (LineStyle.SOLID.equals(line.dash)) {
                g.drawShape(pixels(path), st);
                return;
            }
            // the screen has no dash pattern: walk the straight segments of the path
            float on = LineStyle.DOT.equals(line.dash) ? line.width : line.width * 4;
            float off = line.width * (LineStyle.DOT.equals(line.dash) ? 2 : 3);
            g.drawShape(pixels(dashed(path, Math.max(1, on), Math.max(1, off))), st);
        }

        @Override
        public void picture(Picture p, float x, float y, float w, float h, float cl, float ct,
                float cr, float cb, boolean flipH, boolean flipV, float a) {
            Image img = painter.image(p);
            if (img == null) {
                g.setColor(0x9aa3ad);
                alpha(1);
                g.drawRect(px(x), py(y), Math.round(w * scale) - 1, Math.round(h * scale) - 1);
                return;
            }
            if (flipH || flipV) {
                img = flipH ? img.flipHorizontally(false) : img;
                img = flipV ? img.flipVertically(false) : img;
            }
            alpha(a);
            float fw = w / Math.max(0.01f, 1 - cl - cr);
            float fh = h / Math.max(0.01f, 1 - ct - cb);
            g.pushClip();
            g.clipRect(px(x), py(y), Math.round(w * scale), Math.round(h * scale));
            g.drawImage(img, px(x - cl * fw), py(y - ct * fh), Math.round(fw * scale),
                    Math.round(fh * scale));
            g.popClip();
        }

        @Override
        public void text(List<LayoutItem> items, Measurer m, float x, float y, float s) {
            alpha(1);
            LayoutPainter lp = m == measurer ? painter // NOPMD CompareObjectsWithEquals - the same measurer instance
                    : new LayoutPainter(m);
            lp.paint(g, items, px(x), py(y), scale * s);
        }

        @Override
        public void chart(ChartElement c, float x, float y, float w, float h) {
            int pw = Math.max(1, Math.round(w * scale));
            int ph = Math.max(1, Math.round(h * scale));
            Key k = new Key(c, new Key(Float.valueOf(w), Float.valueOf(h)));
            Object o = cache.get(k);
            Image img;
            if (o instanceof Image) {
                img = (Image) o;
            } else {
                img = chartImage(c, w, h);
                cache.put(k, img);
            }
            alpha(1);
            g.drawImage(img, px(x), py(y), pw, ph);
        }
    }

    /// A chart drawn by `com.codename1.ui.chart.Chart` into an image, settled at the end of
    /// its entrance animation. It is drawn at the size it has on a slide shown at its real
    /// size -- a point is 1/72 inch -- because the chart sizes its text for the device: drawn
    /// at the pixels a thumbnail covers, a legend in a 12 pixel font swamps a plot 60 pixels
    /// high. The caller scales the image into place, so text keeps its proportion at any zoom.
    static Image chartImage(ChartElement c, float widthPoints, float heightPoints) {
        float k = chartPixelsPerPoint();
        float big = Math.max(widthPoints, heightPoints) * k;
        if (big > MAX_CHART_PIXELS) {
            k *= MAX_CHART_PIXELS / big;
        }
        if (c.is3D()) {
            return c.to3DImage(Math.max(1, Math.round(widthPoints * k)),
                    Math.max(1, Math.round(heightPoints * k)));
        }
        com.codename1.ui.chart.Chart chart = slideChart(c, k);
        return chart.toImage(Math.max(1, Math.round(widthPoints * k)),
                Math.max(1, Math.round(heightPoints * k)));
    }

    /// The size of a chart's text, in slide points: what a presentation program gives a
    /// chart's axis labels and legend. The title is drawn larger by the chart itself.
    static final float CHART_TEXT_POINTS = 12;

    /// The chart of `c`, settled, with its text sized in slide points for a drawing at `k`
    /// pixels a point. Left at the device's own size the text is a few points high on a
    /// slide and vanishes when the slide is shown smaller than its real size (the canvas,
    /// a thumbnail): an inserted chart showed bars and nothing else.
    static com.codename1.ui.chart.Chart slideChart(ChartElement c, float k) {
        com.codename1.ui.chart.Chart chart = c.toChart();
        chart.setAnimationDuration(0);
        Font f = chart.getStyle().getFont();
        if ((f == null || !f.isTTFNativeFont()) && Font.isNativeFontSchemeSupported()) {
            f = Font.createTrueTypeFont("native:MainRegular", "native:MainRegular");
        }
        if (f != null && f.isTTFNativeFont()) {
            chart.getAllStyles().setFont(f.derive(Math.max(1f, CHART_TEXT_POINTS * k),
                    Font.STYLE_PLAIN));
        } else {
            // no scalable font on this platform: the system size whose height is nearest the
            // slide's text, so a chart drawn large is not labelled in a device-sized speck
            chart.getAllStyles().setFont(nearestSystemFont(CHART_TEXT_POINTS * k));
        }
        return chart;
    }

    /// The system font, small, medium or large, whose height is closest to `pixels`.
    static Font nearestSystemFont(float pixels) {
        int[] sizes = {Font.SIZE_SMALL, Font.SIZE_MEDIUM, Font.SIZE_LARGE};
        Font best = null;
        float gap = 0;
        for (int i = 0; i < sizes.length; i++) { // NOPMD ForLoopCanBeForeach - three fixed sizes
            Font f = Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, sizes[i]);
            float d = Math.abs(f.getHeight() - pixels);
            if (best == null || d < gap) {
                best = f;
                gap = d;
            }
        }
        return best;
    }

    /// Draws a chart onto a PDF page as vectors, laid out exactly as `chartImage` lays it
    /// out, so text stays text. A 3D chart has no vector form and is drawn as its image.
    static void chartPdf(ChartElement c, com.codename1.pdf.PdfCanvas canvas, float x, float y,
            float widthPoints, float heightPoints, float opacity) {
        chartPdf(c, canvas, x, y, widthPoints, heightPoints, opacity, null);
    }

    /// `chartPdf` with the fonts text a standard font cannot encode falls back to: the
    /// document's registered TrueType fonts, so a Hebrew or CJK label is embedded and
    /// extractable like the document's own text instead of losing its characters.
    static void chartPdf(ChartElement c, com.codename1.pdf.PdfCanvas canvas, float x, float y,
            float widthPoints, float heightPoints, float opacity,
            List<com.codename1.pdf.PdfFont> fallbacks) {
        float k = chartPixelsPerPoint();
        float big = Math.max(widthPoints, heightPoints) * k;
        if (big > MAX_CHART_PIXELS) {
            k *= MAX_CHART_PIXELS / big;
        }
        int pw = Math.max(1, Math.round(widthPoints * k));
        int ph = Math.max(1, Math.round(heightPoints * k));
        if (c.is3D()) {
            Image img = c.to3DImage(pw, ph);
            canvas.setFillAlpha(opacity);
            canvas.drawImage(com.codename1.pdf.PdfImage.create(img.getRGB(), img.getWidth(),
                    img.getHeight()), x, y, widthPoints, heightPoints);
            return;
        }
        com.codename1.ui.chart.Chart chart = slideChart(c, k);
        com.codename1.pdf.ui.PdfGraphicsTarget t = new com.codename1.pdf.ui.PdfGraphicsTarget(
                canvas, x, y, widthPoints, heightPoints, pw, ph);
        t.setOpacity(opacity);
        if (fallbacks != null) {
            for (com.codename1.pdf.PdfFont f : fallbacks) {
                t.addFallbackFont(f);
            }
        }
        try {
            chart.toVector(t, pw, ph);
        } finally {
            t.finish();
        }
    }

    /// The device pixels a slide point covers when a chart is drawn at its real size: what
    /// `chartImage` draws at, and what a live chart's text is measured against
    /// (`SlideShow.fitText`), so the two show text in the same proportion.
    static float chartPixelsPerPoint() {
        float perPoint = com.codename1.ui.CN.convertToPixels(25.4f / 72 * 100) / 100f;
        return Math.max(0.25f, perPoint);
    }

    /// The longest side of a chart image, in pixels.
    private static final float MAX_CHART_PIXELS = 2048;

    /// The straight segments of a path cut into dashes. Curves are flattened to their end
    /// points, which is close enough for the dashed outlines slides use.
    static GeneralPath dashed(GeneralPath path, float on, float off) {
        GeneralPath out = new GeneralPath();
        com.codename1.ui.geom.PathIterator it = path.getPathIterator();
        float[] c = new float[6];
        float sx = 0;
        float sy = 0;
        float lx = 0;
        float ly = 0;
        float phase = 0;
        while (!it.isDone()) {
            int type = it.currentSegment(c);
            float nx;
            float ny;
            if (type == com.codename1.ui.geom.PathIterator.SEG_MOVETO) {
                sx = c[0];
                sy = c[1];
                lx = sx;
                ly = sy;
                it.next();
                continue;
            } else if (type == com.codename1.ui.geom.PathIterator.SEG_CLOSE) {
                nx = sx;
                ny = sy;
            } else if (type == com.codename1.ui.geom.PathIterator.SEG_QUADTO) {
                nx = c[2];
                ny = c[3];
            } else if (type == com.codename1.ui.geom.PathIterator.SEG_CUBICTO) {
                nx = c[4];
                ny = c[5];
            } else {
                nx = c[0];
                ny = c[1];
            }
            float len = (float) Math.sqrt((nx - lx) * (nx - lx) + (ny - ly) * (ny - ly));
            float pos = 0;
            while (pos < len && len > 0) {
                float period = on + off;
                float inPeriod = (phase + pos) % period;
                float step;
                if (inPeriod < on) {
                    step = Math.min(on - inPeriod, len - pos);
                    float t0 = pos / len;
                    float t1 = (pos + step) / len;
                    out.moveTo(lx + (nx - lx) * t0, ly + (ny - ly) * t0);
                    out.lineTo(lx + (nx - lx) * t1, ly + (ny - ly) * t1);
                } else {
                    step = Math.min(period - inPeriod, len - pos);
                }
                pos += step;
            }
            phase += len;
            lx = nx;
            ly = ny;
            it.next();
        }
        return out;
    }
}
