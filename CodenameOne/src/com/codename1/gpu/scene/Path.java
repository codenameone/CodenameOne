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

import java.util.ArrayList;
import java.util.List;

/// A 2D outline of lines and curves, as three.js `Path`: the holes of a
/// `Shape`, and the base of `Shape` itself.
public class Path {
    private static final int MOVE = 0;
    private static final int LINE = 1;
    private static final int QUAD = 2;
    private static final int CUBIC = 3;
    private static final int ELLIPSE = 4;

    private float[] cmd = new float[64];
    private int size;
    private float curX;
    private float curY;

    /// Creates an empty path.
    public Path() {
    }

    /// Creates a path through points with straight lines.
    ///
    /// #### Parameters
    ///
    /// - `points`: the points
    public Path(List<Vector2> points) {
        setFromPoints(points);
    }

    /// Replaces the path with straight lines through points.
    ///
    /// #### Parameters
    ///
    /// - `points`: the points
    ///
    /// #### Returns
    ///
    /// this path
    public Path setFromPoints(List<Vector2> points) {
        size = 0;
        for (int i = 0; i < points.size(); i++) {
            Vector2 p = points.get(i);
            if (i == 0) {
                moveTo(p.x, p.y);
            } else {
                lineTo(p.x, p.y);
            }
        }
        return this;
    }

    private void push(float... v) {
        if (size + v.length > cmd.length) {
            float[] n = new float[Math.max(cmd.length * 2, size + v.length)];
            System.arraycopy(cmd, 0, n, 0, size);
            cmd = n;
        }
        System.arraycopy(v, 0, cmd, size, v.length);
        size += v.length;
    }

    /// Moves the pen without drawing.
    ///
    /// #### Parameters
    ///
    /// - `x`: x
    ///
    /// - `y`: y
    ///
    /// #### Returns
    ///
    /// this path
    public Path moveTo(float x, float y) {
        push(MOVE, x, y);
        curX = x;
        curY = y;
        return this;
    }

    /// Draws a straight line.
    ///
    /// #### Parameters
    ///
    /// - `x`: x
    ///
    /// - `y`: y
    ///
    /// #### Returns
    ///
    /// this path
    public Path lineTo(float x, float y) {
        push(LINE, x, y);
        curX = x;
        curY = y;
        return this;
    }

    /// Draws a quadratic curve.
    ///
    /// #### Parameters
    ///
    /// - `cx`: control x
    ///
    /// - `cy`: control y
    ///
    /// - `x`: end x
    ///
    /// - `y`: end y
    ///
    /// #### Returns
    ///
    /// this path
    public Path quadraticCurveTo(float cx, float cy, float x, float y) {
        push(QUAD, cx, cy, x, y);
        curX = x;
        curY = y;
        return this;
    }

    /// Draws a cubic curve.
    ///
    /// #### Parameters
    ///
    /// - `c1x`: first control x
    ///
    /// - `c1y`: first control y
    ///
    /// - `c2x`: second control x
    ///
    /// - `c2y`: second control y
    ///
    /// - `x`: end x
    ///
    /// - `y`: end y
    ///
    /// #### Returns
    ///
    /// this path
    public Path bezierCurveTo(float c1x, float c1y, float c2x, float c2y, float x, float y) {
        push(CUBIC, c1x, c1y, c2x, c2y, x, y);
        curX = x;
        curY = y;
        return this;
    }

    /// Draws a circular arc around an absolute centre.
    ///
    /// #### Parameters
    ///
    /// - `x`: centre x
    ///
    /// - `y`: centre y
    ///
    /// - `radius`: the radius
    ///
    /// - `startAngle`: radians
    ///
    /// - `endAngle`: radians
    ///
    /// - `clockwise`: the direction
    ///
    /// #### Returns
    ///
    /// this path
    public Path absarc(float x, float y, float radius, float startAngle, float endAngle, boolean clockwise) {
        return absellipse(x, y, radius, radius, startAngle, endAngle, clockwise, 0f);
    }

    /// Draws a circular arc around a centre relative to the pen.
    ///
    /// #### Parameters
    ///
    /// - `dx`: centre x offset
    ///
    /// - `dy`: centre y offset
    ///
    /// - `radius`: the radius
    ///
    /// - `startAngle`: radians
    ///
    /// - `endAngle`: radians
    ///
    /// - `clockwise`: the direction
    ///
    /// #### Returns
    ///
    /// this path
    public Path arc(float dx, float dy, float radius, float startAngle, float endAngle, boolean clockwise) {
        return absarc(curX + dx, curY + dy, radius, startAngle, endAngle, clockwise);
    }

    /// Draws an elliptic arc around an absolute centre. A line joins the pen
    /// to the arc's start.
    ///
    /// #### Parameters
    ///
    /// - `x`: centre x
    ///
    /// - `y`: centre y
    ///
    /// - `rx`: x radius
    ///
    /// - `ry`: y radius
    ///
    /// - `startAngle`: radians
    ///
    /// - `endAngle`: radians
    ///
    /// - `clockwise`: the direction
    ///
    /// - `rotation`: rotation of the ellipse, radians
    ///
    /// #### Returns
    ///
    /// this path
    public Path absellipse(float x, float y, float rx, float ry, float startAngle, float endAngle,
            boolean clockwise, float rotation) {
        push(ELLIPSE, x, y, rx, ry, startAngle, endAngle, clockwise ? 1f : 0f, rotation);
        float[] end = new float[2];
        ellipsePoint(x, y, rx, ry, startAngle, endAngle, clockwise, rotation, 1f, end);
        curX = end[0];
        curY = end[1];
        return this;
    }

    /// Joins the pen back to the start; outlines are closed anyway.
    ///
    /// #### Returns
    ///
    /// this path
    public Path closePath() {
        return this;
    }

    /// Returns the outline as points, each curve split in `divisions` steps.
    /// A closing point equal to the first is dropped.
    ///
    /// #### Parameters
    ///
    /// - `divisions`: steps per curve
    ///
    /// #### Returns
    ///
    /// the points
    public List<Vector2> getPoints(int divisions) {
        List<Vector2> out = new ArrayList<Vector2>();
        float px = 0f;
        float py = 0f;
        float[] e = new float[2];
        int i = 0;
        while (i < size) {
            int type = (int) cmd[i];
            if (type == MOVE || type == LINE) {
                px = cmd[i + 1];
                py = cmd[i + 2];
                add(out, px, py);
                i += 3;
            } else if (type == QUAD) {
                for (int s = 1; s <= divisions; s++) {
                    float t = (float) s / divisions;
                    float k = 1f - t;
                    add(out, k * k * px + 2 * k * t * cmd[i + 1] + t * t * cmd[i + 3],
                            k * k * py + 2 * k * t * cmd[i + 2] + t * t * cmd[i + 4]);
                }
                px = cmd[i + 3];
                py = cmd[i + 4];
                i += 5;
            } else if (type == CUBIC) {
                for (int s = 1; s <= divisions; s++) {
                    float t = (float) s / divisions;
                    float k = 1f - t;
                    float a = k * k * k;
                    float b = 3 * k * k * t;
                    float c = 3 * k * t * t;
                    float d = t * t * t;
                    add(out, a * px + b * cmd[i + 1] + c * cmd[i + 3] + d * cmd[i + 5],
                            a * py + b * cmd[i + 2] + c * cmd[i + 4] + d * cmd[i + 6]);
                }
                px = cmd[i + 5];
                py = cmd[i + 6];
                i += 7;
            } else {
                int steps = Math.max(divisions * 2, 2);
                for (int s = 0; s <= steps; s++) {
                    ellipsePoint(cmd[i + 1], cmd[i + 2], cmd[i + 3], cmd[i + 4], cmd[i + 5], cmd[i + 6],
                            cmd[i + 7] != 0f, cmd[i + 8], (float) s / steps, e);
                    add(out, e[0], e[1]);
                }
                px = e[0];
                py = e[1];
                i += 9;
            }
        }
        if (out.size() > 2) {
            Vector2 a = out.get(0);
            Vector2 b = out.get(out.size() - 1);
            if (Math.abs(a.x - b.x) < 1e-6f && Math.abs(a.y - b.y) < 1e-6f) {
                out.remove(out.size() - 1);
            }
        }
        return out;
    }

    private static void add(List<Vector2> out, float x, float y) {
        if (!out.isEmpty()) {
            Vector2 last = out.get(out.size() - 1);
            if (Math.abs(last.x - x) < 1e-7f && Math.abs(last.y - y) < 1e-7f) {
                return;
            }
        }
        out.add(new Vector2(x, y));
    }

    private static void ellipsePoint(float x, float y, float rx, float ry, float a0, float a1, boolean clockwise,
            float rotation, float t, float[] out) {
        double twoPi = Math.PI * 2;
        double delta = a1 - a0;
        boolean full = Math.abs(delta) < 1e-6;
        while (delta < 0) {
            delta += twoPi;
        }
        while (delta > twoPi) {
            delta -= twoPi;
        }
        if (delta < 1e-6) {
            delta = full ? 0 : twoPi;
        }
        if (clockwise && !full) {
            delta = delta == twoPi ? -twoPi : delta - twoPi;
        }
        double angle = a0 + t * delta;
        double ex = x + rx * Math.cos(angle);
        double ey = y + ry * Math.sin(angle);
        if (rotation != 0f) {
            double c = Math.cos(rotation);
            double s = Math.sin(rotation);
            double tx = ex - x;
            double ty = ey - y;
            ex = tx * c - ty * s + x;
            ey = tx * s + ty * c + y;
        }
        out[0] = (float) ex;
        out[1] = (float) ey;
    }
}
