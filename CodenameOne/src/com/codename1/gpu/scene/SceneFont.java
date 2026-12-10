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
package com.codename1.gpu.scene;

import com.codename1.impl.pdf.GlyphSink;
import com.codename1.impl.pdf.TrueTypeOutlines;

import java.util.ArrayList;
import java.util.List;

/// Glyph outlines of a font, as three.js `Font`; made by `FontLoader` and
/// read by `TextGeometry`. Named apart from `com.codename1.ui.Font`, which
/// draws text on the screen.
public final class SceneFont {
    private final TrueTypeOutlines outlines;

    SceneFont(TrueTypeOutlines outlines) {
        this.outlines = outlines;
    }

    /// Returns the outlines of a line of text as shapes, the baseline on
    /// y = 0 starting at x = 0, as three.js `generateShapes`. A `\n` starts a
    /// new line below.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// - `size`: the em size in world units
    ///
    /// #### Returns
    ///
    /// the shapes, holes assigned
    public List<Shape> generateShapes(String text, float size) {
        List<Shape> out = new ArrayList<Shape>();
        double x = 0;
        double y = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\n') {
                x = 0;
                y -= size * 1.2;
                continue;
            }
            int g = outlines.glyphForUnicode(ch);
            if (g <= 0 && !outlines.hasUnicodeCmap()) {
                g = outlines.glyphForMac(ch);
            }
            Collector c = new Collector(x, y, size);
            outlines.outline(g, c);
            c.closePath();
            out.addAll(nest(c.contours));
            x += outlines.advance(g) * size;
        }
        return out;
    }

    /// Returns the width of a line of text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// - `size`: the em size
    ///
    /// #### Returns
    ///
    /// the advance width
    public float measure(String text, float size) {
        double x = 0;
        for (int i = 0; i < text.length(); i++) {
            x += outlines.advance(outlines.glyphForUnicode(text.charAt(i))) * size;
        }
        return (float) x;
    }

    // An even nesting depth is an outline, odd a hole of the innermost
    // outline around it; winding conventions differ between fonts.
    private static List<Shape> nest(List<Path> contours) {
        int n = contours.size();
        List<List<Vector2>> pts = new ArrayList<List<Vector2>>(n);
        float[] area = new float[n];
        for (int i = 0; i < n; i++) {
            pts.add(contours.get(i).getPoints(6));
            area[i] = Math.abs(ShapeUtils.area(pts.get(i)));
        }
        int[] depth = new int[n];
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = -1;
            if (pts.get(i).isEmpty()) {
                continue;
            }
            Vector2 probe = pts.get(i).get(0);
            for (int j = 0; j < n; j++) {
                if (i != j && area[j] > area[i] && inside(pts.get(j), probe.x, probe.y)) {
                    depth[i]++;
                    if (parent[i] < 0 || area[j] < area[parent[i]]) {
                        parent[i] = j;
                    }
                }
            }
        }
        List<Shape> shapes = new ArrayList<Shape>();
        Shape[] byIndex = new Shape[n];
        for (int i = 0; i < n; i++) {
            if (depth[i] % 2 == 0 && pts.get(i).size() >= 3) {
                byIndex[i] = new Shape(pts.get(i));
                shapes.add(byIndex[i]);
            }
        }
        for (int i = 0; i < n; i++) {
            if (depth[i] % 2 == 1 && parent[i] >= 0 && byIndex[parent[i]] != null && pts.get(i).size() >= 3) {
                byIndex[parent[i]].holes.add(new Path(pts.get(i)));
            }
        }
        return shapes;
    }

    private static boolean inside(List<Vector2> poly, float x, float y) {
        boolean in = false;
        for (int i = 0, j = poly.size() - 1; i < poly.size(); j = i++) {
            Vector2 a = poly.get(i);
            Vector2 b = poly.get(j);
            if (a.y > y != b.y > y && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) {
                in = !in;
            }
        }
        return in;
    }

    /// Turns sink calls into one `Path` per contour.
    private static final class Collector implements GlyphSink {
        final List<Path> contours = new ArrayList<Path>();
        private final double ox;
        private final double oy;
        private final double s;
        private Path current;

        Collector(double ox, double oy, double s) {
            this.ox = ox;
            this.oy = oy;
            this.s = s;
        }

        private float fx(double x) {
            return (float) (ox + x * s);
        }

        private float fy(double y) {
            return (float) (oy + y * s);
        }

        @Override
        public void moveTo(double x, double y) {
            closePath();
            current = new Path();
            current.moveTo(fx(x), fy(y));
        }

        @Override
        public void lineTo(double x, double y) {
            if (current != null) {
                current.lineTo(fx(x), fy(y));
            }
        }

        @Override
        public void quadTo(double cx, double cy, double x, double y) {
            if (current != null) {
                current.quadraticCurveTo(fx(cx), fy(cy), fx(x), fy(y));
            }
        }

        @Override
        public void curveTo(double c1x, double c1y, double c2x, double c2y, double x, double y) {
            if (current != null) {
                current.bezierCurveTo(fx(c1x), fy(c1y), fx(c2x), fy(c2y), fx(x), fy(y));
            }
        }

        @Override
        public void closePath() {
            if (current != null) {
                contours.add(current);
                current = null;
            }
        }
    }
}
