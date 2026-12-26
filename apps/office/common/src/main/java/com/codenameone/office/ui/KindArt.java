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
package com.codenameone.office.ui;

import com.codename1.ui.Component;
import com.codename1.ui.Graphics;
import com.codename1.ui.geom.Dimension;
import com.codenameone.office.model.PartKind;

/// A small drawn picture of a page of each kind, for template cards and for
/// files saved without a thumbnail. Drawn, not an image, so it is sharp at
/// every density and costs nothing to ship.
public class KindArt extends Component {
    private final PartKind kind;
    private final int prefW;
    private final int prefH;

    /// A picture of a kind's page.
    ///
    /// #### Parameters
    ///
    /// - `kind`: what to draw, or null for a file whose kind is not known here: a plain page
    ///
    /// - `widthMm`: preferred width in millimetres
    ///
    /// - `heightMm`: preferred height in millimetres
    public KindArt(PartKind kind, float widthMm, float heightMm) {
        this.kind = kind;
        this.prefW = Shell.mm(widthMm);
        this.prefH = Shell.mm(heightMm);
        setUIID("Container");
        setFocusable(false);
    }

    @Override
    protected Dimension calcPreferredSize() {
        return new Dimension(prefW, prefH);
    }

    /// The colour that identifies a kind across the suite.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind, or null when it is not known
    ///
    /// #### Returns
    ///
    /// an RGB colour
    public static int colorOf(PartKind kind) {
        if (kind == null) {
            return 0x8a909c;
        }
        switch (kind) {
            case SHEET:
                return 0x14a35a;
            case DECK:
                return 0xf08a24;
            case DRAWING:
                return 0xa052f0;
            default:
                return 0x2f6bff;
        }
    }

    @Override
    public void paint(Graphics g) {
        int x = getX();
        int y = getY();
        int w = getWidth();
        int h = getHeight();
        int accent = colorOf(kind);
        int r = Shell.mm(1.5f);
        g.setAntiAliased(true);
        // a tinted desk with the page on it
        g.setColor(blend(accent, 0xffffff, 0.90f));
        g.fillRoundRect(x, y, w, h, r * 2, r * 2);
        int u = Math.max(1, Math.min(w, h) / 24);
        if (kind == null) {
            int pw = h * 3 / 4;
            page(g, x + (w - pw) / 2, y + u * 3, pw, h - u * 3, u);
            return;
        }
        switch (kind) {
            case SHEET:
                paintSheet(g, x, y, w, h, u, accent);
                break;
            case DECK:
                paintDeck(g, x, y, w, h, u, accent);
                break;
            case DRAWING:
                paintDrawing(g, x, y, w, h, u, accent);
                break;
            default:
                paintDocument(g, x, y, w, h, u, accent);
                break;
        }
    }

    private static void page(Graphics g, int x, int y, int w, int h, int u) {
        g.setColor(0xd9dde4);
        g.fillRoundRect(x, y + u / 2 + 1, w, h, u * 2, u * 2);
        g.setColor(0xffffff);
        g.fillRoundRect(x, y, w, h, u * 2, u * 2);
    }

    private static void line(Graphics g, int x, int y, int w, int u, int color) {
        g.setColor(color);
        g.fillRoundRect(x, y, w, Math.max(2, u), u, u);
    }

    private void paintDocument(Graphics g, int x, int y, int w, int h, int u, int accent) {
        int pw = h * 3 / 4;
        int px = x + (w - pw) / 2;
        int py = y + u * 3;
        page(g, px, py, pw, h - u * 3, u);
        int lx = px + u * 3;
        int lw = pw - u * 6;
        int ly = py + u * 3;
        line(g, lx, ly, lw * 3 / 5, u * 2, accent);
        ly += u * 4;
        for (int i = 0; i < 6 && ly < y + h - u * 2; i++) {
            line(g, lx, ly, i % 3 == 2 ? lw * 2 / 3 : lw, u, 0xc8cdd6);
            ly += u * 2 + u / 2 + 1;
        }
    }

    private void paintSheet(Graphics g, int x, int y, int w, int h, int u, int accent) {
        int px = x + u * 3;
        int py = y + u * 3;
        int pw = w - u * 6;
        int ph = h - u * 3;
        page(g, px, py, pw, ph, u);
        int cols = 4;
        int rows = 6;
        int cw = (pw - u * 2) / cols;
        int rh = (ph - u * 2) / rows;
        int gx = px + u;
        int gy = py + u;
        g.setColor(blend(accent, 0xffffff, 0.80f));
        g.fillRect(gx, gy, cw * cols, rh);
        g.setColor(0xdfe3e9);
        for (int i = 0; i <= cols; i++) {
            g.drawLine(gx + i * cw, gy, gx + i * cw, gy + rh * rows);
        }
        for (int i = 0; i <= rows; i++) {
            g.drawLine(gx, gy + i * rh, gx + cw * cols, gy + i * rh);
        }
        g.setColor(accent);
        g.fillRect(gx + cw * 2 + 1, gy + rh * 2 + 1, cw - 1, rh - 1);
        int[] bars = {3, 5, 2, 4};
        for (int i = 0; i < bars.length; i++) {
            int bh = bars[i] * rh / 3;
            g.setColor(blend(accent, 0xffffff, i == 1 ? 0f : 0.45f));
            g.fillRect(gx + cw * 3 + u + i * (cw / 5), gy + rh * rows - bh, Math.max(1, cw / 7), bh);
        }
    }

    private void paintDeck(Graphics g, int x, int y, int w, int h, int u, int accent) {
        int pw = w - u * 6;
        int ph = pw * 9 / 16;
        int px = x + u * 3;
        int py = y + (h - ph) / 2;
        page(g, px, py, pw, ph, u);
        g.setColor(accent);
        g.fillRoundRect(px, py, pw / 3, ph, u * 2, u * 2);
        g.fillRect(px + pw / 3 - u * 2, py, u * 2, ph);
        line(g, px + pw / 3 + u * 3, py + ph / 3, pw / 2 - u * 2, u * 2, 0x3a3f4a);
        line(g, px + pw / 3 + u * 3, py + ph / 3 + u * 4, pw / 3, u, 0xc8cdd6);
        line(g, px + pw / 3 + u * 3, py + ph / 3 + u * 6 + 1, pw / 4, u, 0xc8cdd6);
        g.setColor(0xffffff);
        int c = Math.min(pw / 3, ph) / 3;
        g.fillArc(px + pw / 6 - c / 2, py + ph / 2 - c / 2, c, c, 0, 360);
    }

    private void paintDrawing(Graphics g, int x, int y, int w, int h, int u, int accent) {
        int px = x + u * 3;
        int py = y + u * 3;
        int pw = w - u * 6;
        int ph = h - u * 3;
        page(g, px, py, pw, ph, u);
        int c = Math.min(pw, ph) / 2;
        g.setColor(blend(accent, 0xffffff, 0.55f));
        g.fillRoundRect(px + pw / 2, py + ph / 2 - c / 2, c, c * 3 / 4, u * 3, u * 3);
        g.setColor(accent);
        g.fillArc(px + pw / 2 - c * 3 / 4, py + ph / 2 - c * 3 / 5, c, c, 0, 360);
        g.setColor(0xf0b429);
        int[] tx = {px + pw / 2 + c / 4, px + pw / 2 + c, px + pw / 2 + c * 5 / 8};
        int[] ty = {py + ph - u * 3, py + ph - u * 3, py + ph / 2 + c / 6};
        g.fillPolygon(tx, ty, 3);
    }

    /// Mixes two colours.
    ///
    /// #### Parameters
    ///
    /// - `a`: the first colour
    ///
    /// - `b`: the second colour
    ///
    /// - `t`: how much of `b`, from 0 to 1
    ///
    /// #### Returns
    ///
    /// the mix
    static int blend(int a, int b, float t) {
        int r = (int) (((a >> 16) & 0xff) * (1 - t) + ((b >> 16) & 0xff) * t);
        int gg = (int) (((a >> 8) & 0xff) * (1 - t) + ((b >> 8) & 0xff) * t);
        int bb = (int) ((a & 0xff) * (1 - t) + (b & 0xff) * t);
        return (r << 16) | (gg << 8) | bb;
    }
}
