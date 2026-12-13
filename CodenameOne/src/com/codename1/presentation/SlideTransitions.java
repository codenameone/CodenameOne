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

import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import java.util.Map;

/// The transitions beyond the slide-sized moves [SlideAnimation] paints itself: the ones
/// that squash, tile or split a slide. Each frame is a pure function of its progress, so a
/// live show and a movie paint the same picture for the same moment.
final class SlideTransitions {
    private static final int COLS = 8;
    private static final int ROWS = 6;

    private final Graphics g;
    private final SlideRenderer renderer;
    private final Presentation p;
    private final Slide from;
    private final Map<String, SlideRenderer.ElementState> fromStates;
    private final Slide to;
    private final Map<String, SlideRenderer.ElementState> toStates;
    private final int x;
    private final int y;
    private final float scale;
    private final int w;
    private final int h;
    private final int alpha;
    private Image fromImage;
    private Image toImage;

    private SlideTransitions(Graphics g, SlideRenderer renderer, Presentation p, Slide from,
            Map<String, SlideRenderer.ElementState> fromStates, Slide to,
            Map<String, SlideRenderer.ElementState> toStates, int x, int y, float scale, int w,
            int h) {
        this.g = g;
        this.renderer = renderer;
        this.p = p;
        this.from = from;
        this.fromStates = fromStates;
        this.to = to;
        this.toStates = toStates;
        this.x = x;
        this.y = y;
        this.scale = scale;
        this.w = w;
        this.h = h;
        this.alpha = g.getAlpha();
    }

    /// Paints one frame of `type`; false when the type is not one of these. `t` is the eased
    /// progress, `progress` the raw one, and `dx`/`dy` the offset the new slide comes from.
    static boolean paint(Graphics g, SlideRenderer renderer, Presentation p, Slide from,
            Map<String, SlideRenderer.ElementState> fromStates, Slide to,
            Map<String, SlideRenderer.ElementState> toStates, int x, int y, float scale, int w,
            int h, String type, float t, float progress, int dx, int dy) {
        SlideTransitions s = new SlideTransitions(g, renderer, p, from, fromStates, to, toStates,
                x, y, scale, w, h);
        return s.paint(type, t, progress, dx, dy);
    }

    private boolean paint(String type, float t, float progress, int dx, int dy) {
        boolean across = dx != 0;
        boolean forward = dx > 0 || dy > 0;
        if (Transition.DISSOLVE.equals(type)) {
            paintFrom(0, 0, scale);
            int cell = Math.max(2, w / 48);
            for (int cy = 0; cy * cell < h; cy++) {
                for (int cx = 0; cx * cell < w; cx++) {
                    if (hash(cx, cy) < t) {
                        tile(toImage(), x + cx * cell, y + cy * cell, cell, cell, 1, 1);
                    }
                }
            }
        } else if (Transition.CUBE.equals(type) || Transition.OBJECT_CUBE.equals(type)) {
            black();
            float shrink = Transition.OBJECT_CUBE.equals(type)
                    ? 1 - 0.2f * (float) Math.sin(Math.PI * t) : 1;
            int bx = x + Math.round(w * (1 - shrink) / 2);
            int by = y + Math.round(h * (1 - shrink) / 2);
            int bw = Math.round(w * shrink);
            int bh = Math.round(h * shrink);
            int total = across ? bw : bh;
            int newPart = Math.round(total * t);
            int oldPart = total - newPart;
            if (across) {
                if (forward) {
                    squash(fromImage(), bx, by, oldPart, bh);
                    squash(toImage(), bx + oldPart, by, newPart, bh);
                } else {
                    squash(toImage(), bx, by, newPart, bh);
                    squash(fromImage(), bx + newPart, by, oldPart, bh);
                }
            } else if (forward) {
                squash(fromImage(), bx, by, bw, oldPart);
                squash(toImage(), bx, by + oldPart, bw, newPart);
            } else {
                squash(toImage(), bx, by, bw, newPart);
                squash(fromImage(), bx, by + newPart, bw, oldPart);
            }
        } else if (Transition.FLIP.equals(type)) {
            black();
            float f = t < 0.5f ? 1 - 2 * t : 2 * t - 1;
            Image img = t < 0.5f ? fromImage() : toImage();
            if (across) {
                int fw = Math.round(w * f);
                squash(img, x + (w - fw) / 2, y, fw, h);
            } else {
                int fh = Math.round(h * f);
                squash(img, x, y + (h - fh) / 2, w, fh);
            }
        } else if (Transition.PAGE_FLIP.equals(type)) {
            paintTo(0, 0, scale);
            int left = across ? Math.round(w * (1 - t)) : w;
            int top = across ? h : Math.round(h * (1 - t));
            int ox = across && !forward ? w - left : 0;
            int oy = !across && !forward ? h - top : 0;
            g.pushClip();
            g.clipRect(x + ox, y + oy, left, top);
            g.drawImage(fromImage(), x, y, w, h);
            g.popClip();
            // the back of the curling page, folded over the edge
            int fold = Math.round((across ? Math.min(w - left, left) : Math.min(h - top, top)) / 2f);
            if (fold > 0) {
                g.setColor(0xe8e8e8);
                g.setAlpha(alpha * 230 / 255);
                if (across) {
                    g.fillRect(forward ? x + left - fold : x + ox, y, fold, h);
                } else {
                    g.fillRect(x, forward ? y + top - fold : y + oy, w, fold);
                }
                g.setAlpha(alpha);
            }
        } else if (Transition.DOORWAY.equals(type)) {
            black();
            g.setAlpha(Math.round(alpha * t));
            paintTo(0, 0, -(0.7f + 0.3f * t));
            g.setAlpha(alpha);
            int half = w / 2;
            int open = Math.round(half * t);
            g.pushClip();
            g.clipRect(x, y, half - open, h);
            g.drawImage(fromImage(), x - open, y, w, h);
            g.popClip();
            g.pushClip();
            g.clipRect(x + half + open, y, w - half - open, h);
            g.drawImage(fromImage(), x + open, y, w, h);
            g.popClip();
        } else if (Transition.SWAP.equals(type)) {
            black();
            float arc = (float) Math.sin(Math.PI * t);
            int sx = Math.round((dx == 0 ? 0 : (dx > 0 ? 1 : -1)) * w * 0.35f * arc);
            int sy = Math.round((dy == 0 ? 0 : (dy > 0 ? 1 : -1)) * h * 0.35f * arc);
            float back = 1 - 0.3f * arc;
            if (t < 0.5f) {
                centred(toImage(), sx, sy, back);
                centred(fromImage(), -sx, -sy, 1 - 0.1f * arc);
            } else {
                centred(fromImage(), -sx, -sy, back);
                centred(toImage(), sx, sy, 1 - 0.1f * arc);
            }
        } else if (Transition.SWING.equals(type)) {
            paintFrom(0, 0, scale);
            if (across) {
                int sw = Math.round(w * t);
                squash(toImage(), forward ? x : x + w - sw, y, sw, h);
            } else {
                int sh = Math.round(h * t);
                squash(toImage(), x, forward ? y : y + h - sh, w, sh);
            }
        } else if (Transition.TWIST.equals(type)) {
            black();
            int n = 10;
            for (int k = 0; k < n; k++) {
                int i = forward ? k : n - 1 - k;
                float lt = clamp(t * 2 - k / (float) n);
                float f = lt < 0.5f ? 1 - 2 * lt : 2 * lt - 1;
                Image img = lt < 0.5f ? fromImage() : toImage();
                g.pushClip();
                if (across) {
                    int sx = x + w * i / n;
                    g.clipRect(sx, y, x + w * (i + 1) / n - sx, h);
                    int fh = Math.round(h * f);
                    g.drawImage(img, x, y + (h - fh) / 2, w, fh);
                } else {
                    int sy = y + h * i / n;
                    g.clipRect(x, sy, w, y + h * (i + 1) / n - sy);
                    int fw = Math.round(w * f);
                    g.drawImage(img, x + (w - fw) / 2, y, fw, h);
                }
                g.popClip();
            }
        } else if (Transition.SCALE.equals(type)) {
            paintTo(0, 0, -(0.8f + 0.2f * t));
            g.setAlpha(Math.round(alpha * (1 - t)));
            paintFrom(0, 0, -(1 + 0.5f * t));
        } else if (Transition.IRIS.equals(type)) {
            paintFrom(0, 0, scale);
            int iw = Math.round(w * t);
            int ih = Math.round(h * t);
            g.pushClip();
            g.clipRect(x + (w - iw) / 2, y + (h - ih) / 2, iw, ih);
            paintTo(0, 0, scale);
            g.popClip();
        } else if (Transition.CLOTHESLINE.equals(type)) {
            black();
            int sag = Math.round(h * 0.08f * (float) Math.sin(Math.PI * t));
            int ox = Math.round(-dx * t);
            int oy = Math.round(-dy * t);
            paintFrom(ox, oy + sag, scale);
            paintTo(ox + dx, oy + dy + sag, scale);
        } else if (Transition.CONFETTI.equals(type)) {
            paintTo(0, 0, scale);
            g.setAlpha(Math.round(alpha * (1 - t)));
            for (int r = 0; r < ROWS; r++) {
                for (int c = 0; c < COLS; c++) {
                    float a = hash(c, r);
                    float b = hash(r + 17, c + 5);
                    int mx = Math.round((a - 0.5f) * 2 * w * t);
                    int my = Math.round(-(0.2f + b) * h * t);
                    int cx = x + w * c / COLS;
                    int cy = y + h * r / ROWS;
                    g.pushClip();
                    g.clipRect(cx + mx, cy + my, x + w * (c + 1) / COLS - cx,
                            y + h * (r + 1) / ROWS - cy);
                    g.drawImage(fromImage(), x + mx, y + my, w, h);
                    g.popClip();
                }
            }
        } else if (Transition.DROP.equals(type)) {
            paintFrom(0, 0, scale);
            float b;
            if (progress < 0.7f) {
                float q = progress / 0.7f;
                b = q * q;
            } else {
                b = 1 - 0.06f * (float) Math.sin(Math.PI * (progress - 0.7f) / 0.3f);
            }
            paintTo(0, -Math.round(h * (1 - b)), scale);
        } else if (Transition.GRID.equals(type)) {
            paintTo(0, 0, scale);
            for (int r = 0; r < ROWS; r++) {
                for (int c = 0; c < COLS; c++) {
                    float lt = clamp(t * 1.6f - (c + r) / (float) (COLS + ROWS) * 0.6f);
                    tile(fromImage(), x + w * c / COLS, y + h * r / ROWS,
                            x + w * (c + 1) / COLS - (x + w * c / COLS),
                            y + h * (r + 1) / ROWS - (y + h * r / ROWS), 1 - lt, 1 - lt);
                }
            }
        } else if (Transition.SHIMMER.equals(type) || Transition.SPARKLE.equals(type)) {
            boolean out = Transition.SHIMMER.equals(type);
            if (out) {
                paintTo(0, 0, scale);
            } else {
                paintFrom(0, 0, scale);
            }
            int cols = COLS * 3;
            int rows = ROWS * 3;
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    // shimmer's pieces shrink as they fade out; sparkle's grow as they appear
                    float a = clamp((t * 2 - (out ? hash(c, r) : hash(c + 31, r + 7))) * 3);
                    float shown = out ? 1 - a : a;
                    if (shown <= 0) {
                        continue;
                    }
                    g.setAlpha(Math.round(alpha * shown));
                    int cx = x + w * c / cols;
                    int cy = y + h * r / rows;
                    float f = out ? 1 - 0.5f * a : 0.3f + 0.7f * a;
                    tile(out ? fromImage() : toImage(), cx, cy, x + w * (c + 1) / cols - cx,
                            y + h * (r + 1) / rows - cy, f, f);
                }
            }
        } else if (Transition.MOSAIC.equals(type)) {
            black();
            for (int r = 0; r < ROWS; r++) {
                for (int c = 0; c < COLS; c++) {
                    int k = across ? (forward ? c : COLS - 1 - c) : (forward ? r : ROWS - 1 - r);
                    int n = across ? COLS : ROWS;
                    float lt = clamp(t * 2 - k / (float) n);
                    float f = lt < 0.5f ? 1 - 2 * lt : 2 * lt - 1;
                    int cx = x + w * c / COLS;
                    int cy = y + h * r / ROWS;
                    tile(lt < 0.5f ? fromImage() : toImage(), cx, cy, x + w * (c + 1) / COLS - cx,
                            y + h * (r + 1) / ROWS - cy, f, 1);
                }
            }
        } else if (Transition.OBJECT_PUSH.equals(type)) {
            float lag = SlideAnimation.ease(clamp(progress * 1.25f - 0.25f));
            paintFrom(Math.round(-dx * t), Math.round(-dy * t), scale);
            paintTo(Math.round(dx * (1 - lag)), Math.round(dy * (1 - lag)), scale);
        } else if (Transition.OBJECT_ZOOM.equals(type)) {
            g.setAlpha(Math.round(alpha * (1 - t)));
            paintFrom(0, 0, -(1 - 0.2f * t));
            g.setAlpha(Math.round(alpha * t));
            paintTo(0, 0, -(1.6f - 0.6f * t));
        } else {
            return false;
        }
        g.setAlpha(alpha);
        return true;
    }

    private static float clamp(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    /// A fixed pseudo random number in [0, 1) for a cell, the same in every frame.
    static float hash(int a, int b) {
        int v = a * 73856093 ^ b * 19349663;
        v ^= v >>> 13;
        v *= 0x5bd1e995;
        v ^= v >>> 15;
        return (v & 0xffff) / 65536f;
    }

    private void black() {
        g.setColor(0);
        g.fillRect(x, y, w, h);
    }

    // a negative scale is a factor of the slide's own, about the centre
    private void paintFrom(int ox, int oy, float s) {
        paintAt(from, fromStates, ox, oy, s);
    }

    private void paintTo(int ox, int oy, float s) {
        paintAt(to, toStates, ox, oy, s);
    }

    private void paintAt(Slide slide, Map<String, SlideRenderer.ElementState> states, int ox,
            int oy, float s) {
        if (s < 0) {
            float k = scale * -s;
            int zx = x + ox + Math.round((w - p.width * k) / 2);
            int zy = y + oy + Math.round((h - p.height * k) / 2);
            renderer.paint(g, p, slide, zx, zy, k, states);
        } else {
            renderer.paint(g, p, slide, x + ox, y + oy, s, states);
        }
    }

    private Image fromImage() {
        if (fromImage == null) {
            fromImage = snapshot(from, fromStates);
        }
        return fromImage;
    }

    private Image toImage() {
        if (toImage == null) {
            toImage = snapshot(to, toStates);
        }
        return toImage;
    }

    private Image snapshot(Slide slide, Map<String, SlideRenderer.ElementState> states) {
        Image img = Image.createImage(Math.max(1, w), Math.max(1, h), 0xff000000);
        renderer.paint(img.getGraphics(), p, slide, 0, 0, scale, states);
        return img;
    }

    private void squash(Image img, int sx, int sy, int sw, int sh) {
        if (sw > 0 && sh > 0) {
            g.drawImage(img, sx, sy, sw, sh);
        }
    }

    private void centred(Image img, int ox, int oy, float f) {
        int sw = Math.round(w * f);
        int sh = Math.round(h * f);
        squash(img, x + ox + (w - sw) / 2, y + oy + (h - sh) / 2, sw, sh);
    }

    /// Draws the part of `img` under one cell, scaled by `fx`/`fy` about the cell's centre.
    private void tile(Image img, int cx, int cy, int cw, int ch, float fx, float fy) {
        int tw = Math.round(cw * fx);
        int th = Math.round(ch * fy);
        if (tw <= 0 || th <= 0) {
            return;
        }
        float mx = cx + cw / 2f;
        float my = cy + ch / 2f;
        g.pushClip();
        g.clipRect(Math.round(mx - tw / 2f), Math.round(my - th / 2f), tw, th);
        int iw = Math.round(w * fx);
        int ih = Math.round(h * fy);
        g.drawImage(img, Math.round(mx - (mx - x) * fx), Math.round(my - (my - y) * fy), iw, ih);
        g.popClip();
    }
}
