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
package com.codename1.ui.chart;

import com.codename1.ui.Graphics;
import com.codename1.ui.Image;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/// Paints the three dimensional charts office documents carry -- columns, bars, lines,
/// areas and pies -- from their data and a `View3D`. Columns and bars are extruded boxes,
/// lines and areas are ribbons, a pie is a tilted disc with side walls. Every face is lit
/// by one light from the upper left, and solids are painted back to front, so the faces
/// that turn away from the light come out darker than the ones that face it.
///
/// It is shared by the presentation and spreadsheet renderers: each turns its own chart
/// model into the arrays this class takes.
public final class Chart3DPainter {
    /// Vertical boxes, one row of categories along the horizontal axis.
    public static final String COLUMN = "column";

    /// Horizontal boxes.
    public static final String BAR = "bar";

    /// A ribbon per series.
    public static final String LINE = "line";

    /// A filled ribbon per series.
    public static final String AREA = "area";

    /// A tilted disc of the first series.
    public static final String PIE = "pie";

    private static final int[] PALETTE = {0x4472c4, 0xed7d31, 0xa5a5a5, 0xffc000, 0x5b9bd5,
        0x70ad47};
    private static final int WALL = 0xeeeeee;
    private static final int FLOOR = 0xe2e2e2;
    private static final int GRID = 0xbfbfbf;
    // the light, in view space: from the upper left, toward the scene
    private static final double LX = -0.42;
    private static final double LY = 0.72;
    private static final double LZ = -0.55;

    private Chart3DPainter() {
    }

    /// The chart painted on a white image of the given size.
    ///
    /// #### Parameters
    ///
    /// - `kind`: one of the kind constants; anything else paints columns
    /// - `view`: the rotation and depth; null for the Office default
    /// - `values`: one row per series
    /// - `colors`: per series (per slice for a pie) RGB colors, or null for the palette
    /// - `stacked`: true to stack the series of columns, bars and areas
    public static Image toImage(int width, int height, String kind, View3D view,
            double[][] values, int[] colors, boolean stacked) {
        Image img = Image.createImage(Math.max(1, width), Math.max(1, height), 0xffffffff);
        Graphics g = img.getGraphics();
        g.setAntiAliased(true);
        paint(g, 0, 0, width, height, kind, view, values, colors, stacked);
        return img;
    }

    /// Paints the chart into the rectangle; the arguments are as for `toImage`.
    public static void paint(Graphics g, int x, int y, int w, int h, String kind, View3D view,
            double[][] values, int[] colors, boolean stacked) {
        if (w <= 0 || h <= 0 || values == null || values.length == 0) {
            return;
        }
        View3D v = view == null ? new View3D() : view;
        int oldColor = g.getColor();
        int oldAlpha = g.getAlpha();
        g.setAlpha(255);
        if (PIE.equals(kind)) {
            pie(g, x, y, w, h, v, values[0], colors);
        } else {
            Scene s = new Scene(v);
            if (LINE.equals(kind) || AREA.equals(kind)) {
                ribbons(s, values, colors, stacked, AREA.equals(kind), v);
            } else {
                boxes(s, values, colors, stacked, BAR.equals(kind), v);
            }
            s.paint(g, x, y, w, h);
        }
        g.setColor(oldColor);
        g.setAlpha(oldAlpha);
    }

    private static int color(int[] colors, int i) {
        if (colors != null && i < colors.length && colors[i] >= 0) {
            return colors[i] & 0xffffff;
        }
        return PALETTE[i % PALETTE.length];
    }

    /// A color darkened (factor below 1) or lightened toward white (above 1).
    static int shade(int rgb, double f) {
        int r = (rgb >> 16) & 0xff;
        int gr = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        return (channel(r, f) << 16) | (channel(gr, f) << 8) | channel(b, f);
    }

    private static int channel(int c, double f) {
        double v = f <= 1 ? c * f : c + (255 - c) * (f - 1);
        int i = (int) Math.round(v);
        if (i < 0) {
            return 0;
        }
        return i > 255 ? 255 : i;
    }

    private static int maxLength(double[][] values) {
        int n = 0;
        for (double[] row : values) {
            if (row != null) {
                n = Math.max(n, row.length);
            }
        }
        return n;
    }

    private static double value(double[][] values, int i, int j) {
        double[] row = values[i];
        if (row == null || j >= row.length) {
            return 0;
        }
        double d = row[j];
        return Double.isNaN(d) || Double.isInfinite(d) ? 0 : d;
    }

    // the lowest and highest value a bar or ribbon reaches, always including zero
    private static double[] range(double[][] values, boolean stacked) {
        int n = maxLength(values);
        double lo = 0;
        double hi = 0;
        for (int j = 0; j < n; j++) {
            double pos = 0;
            double neg = 0;
            for (int i = 0; i < values.length; i++) {
                double d = value(values, i, j);
                if (stacked) {
                    if (d >= 0) {
                        pos += d;
                    } else {
                        neg += d;
                    }
                } else {
                    pos = Math.max(pos, d);
                    neg = Math.min(neg, d);
                }
            }
            hi = Math.max(hi, pos);
            lo = Math.min(lo, neg);
        }
        if (hi - lo <= 0) {
            hi = lo + 1;
        }
        return new double[] {lo, hi};
    }

    private static void boxes(Scene s, double[][] values, int[] colors, boolean stacked,
            boolean horizontal, View3D v) {
        int n = Math.max(1, maxLength(values));
        int m = values.length;
        double length = Math.max(2, n * 0.75);
        double[] r = range(values, stacked);
        double unit = length / (r[1] - r[0]);
        double barDepth = 0.6 * v.depthPercent / 100.0;
        double depth = barDepth * (1 + v.gapDepth / 100.0);
        double z0 = (depth - barDepth) / 2;
        s.size(horizontal ? length : n, horizontal ? n : length, depth, horizontal);
        s.walls(5);
        double width = stacked ? 0.6 : 0.6 / m;
        for (int j = 0; j < n; j++) {
            double pos = 0;
            double neg = 0;
            for (int i = 0; i < m; i++) {
                double d = value(values, i, j);
                double a0 = j + 0.2 + (stacked ? 0 : i * width);
                double base;
                if (stacked) {
                    base = d >= 0 ? pos : neg;
                    if (d >= 0) {
                        pos += d;
                    } else {
                        neg += d;
                    }
                } else {
                    base = 0;
                }
                double v0 = (base - r[0]) * unit;
                double v1 = (base + d - r[0]) * unit;
                if (horizontal) {
                    // categories run top to bottom
                    s.box(Math.min(v0, v1), Math.max(v0, v1), n - a0 - width, n - a0,
                            z0, z0 + barDepth, color(colors, i));
                } else {
                    s.box(a0, a0 + width, Math.min(v0, v1), Math.max(v0, v1), z0,
                            z0 + barDepth, color(colors, i));
                }
            }
        }
    }

    private static void ribbons(Scene s, double[][] values, int[] colors, boolean stacked,
            boolean area, View3D v) {
        int n = Math.max(2, maxLength(values));
        int m = values.length;
        double length = Math.max(2, n * 0.75);
        double[] r = range(values, stacked && area);
        double unit = length / (r[1] - r[0]);
        double rowDepth = 0.6 * v.depthPercent / 100.0 * (1 + v.gapDepth / 100.0);
        s.size(n, length, rowDepth * m, false);
        s.walls(5);
        double[] base = new double[n];
        // the last series is the farthest row: paint order comes from the depth sort
        for (int i = 0; i < m; i++) {
            double z0 = i * rowDepth + rowDepth * 0.2;
            double z1 = z0 + rowDepth * 0.6;
            int c = color(colors, i);
            double[] top = new double[n];
            double[] bottom = new double[n];
            for (int j = 0; j < n; j++) {
                double d = value(values, i, j);
                double b = stacked && area ? base[j] : 0;
                bottom[j] = (b - r[0]) * unit;
                top[j] = (b + d - r[0]) * unit;
                base[j] = b + d;
            }
            for (int j = 0; j + 1 < n; j++) {
                s.ribbon(j + 0.5, j + 1.5, top[j], top[j + 1], bottom[j], bottom[j + 1], z0, z1,
                        c, area, j == 0, j + 2 == n);
            }
        }
    }

    private static void pie(Graphics g, int x, int y, int w, int h, View3D v, double[] values,
            int[] colors) {
        if (values == null) {
            return;
        }
        double total = 0;
        for (double d : values) {
            if (d > 0 && !Double.isInfinite(d)) {
                total += d;
            }
        }
        if (total <= 0) {
            return;
        }
        int tiltDeg = v.rotX <= 0 ? 30 : Math.max(10, v.rotX);
        double tilt = Math.toRadians(tiltDeg);
        double t = Math.sin(tilt);
        double thickRatio = 0.22 * Math.cos(tilt);
        double rx = Math.min(w * 0.45, h * 0.9 / (2 * t + thickRatio));
        double ry = rx * t;
        double thick = rx * thickRatio;
        double cx = x + w / 2.0;
        double cy = y + h / 2.0 - thick / 2;
        int n = values.length;
        double[] a0 = new double[n];
        double[] a1 = new double[n];
        double at = Math.toRadians(v.rotY);
        for (int j = 0; j < n; j++) {
            double d = values[j] > 0 && !Double.isInfinite(values[j]) ? values[j] : 0;
            a0[j] = at;
            at += d / total * Math.PI * 2;
            a1[j] = at;
        }
        // side walls: only the near half of the rim shows; farther walls first
        List<double[]> walls = new ArrayList<double[]>();
        for (int j = 0; j < n; j++) {
            for (int k = -1; k <= 2; k++) {
                double lo = Math.max(a0[j], Math.PI / 2 + Math.PI * 2 * k);
                double hi = Math.min(a1[j], Math.PI * 3 / 2 + Math.PI * 2 * k);
                if (hi > lo) {
                    double mid = (lo + hi) / 2;
                    walls.add(new double[] {-Math.cos(mid), lo, hi, j});
                }
            }
        }
        Collections.sort(walls, new Comparator<double[]>() {
            @Override
            public int compare(double[] p, double[] q) {
                return Double.compare(p[0], q[0]);
            }
        });
        for (double[] wall : walls) {
            double lo = wall[1];
            double hi = wall[2];
            int steps = Math.max(2, (int) ((hi - lo) / 0.08) + 1);
            int[] xs = new int[steps * 2];
            int[] ys = new int[steps * 2];
            for (int i = 0; i < steps; i++) {
                double a = lo + (hi - lo) * i / (steps - 1);
                int px = (int) Math.round(cx + rx * Math.sin(a));
                int py = (int) Math.round(cy - ry * Math.cos(a));
                xs[i] = px;
                ys[i] = py;
                xs[steps * 2 - 1 - i] = px;
                ys[steps * 2 - 1 - i] = (int) Math.round(py + thick);
            }
            double mid = (lo + hi) / 2;
            // the rim faces the light on the left
            g.setColor(shade(color(colors, (int) wall[3]), 0.62 - 0.14 * Math.sin(mid)));
            g.fillPolygon(xs, ys, xs.length);
        }
        for (int j = 0; j < n; j++) {
            if (a1[j] <= a0[j]) {
                continue;
            }
            int steps = Math.max(2, (int) ((a1[j] - a0[j]) / 0.06) + 1);
            int[] xs = new int[steps + 1];
            int[] ys = new int[steps + 1];
            xs[0] = (int) Math.round(cx);
            ys[0] = (int) Math.round(cy);
            for (int i = 0; i < steps; i++) {
                double a = a0[j] + (a1[j] - a0[j]) * i / (steps - 1);
                xs[i + 1] = (int) Math.round(cx + rx * Math.sin(a));
                ys[i + 1] = (int) Math.round(cy - ry * Math.cos(a));
            }
            g.setColor(shade(color(colors, j), 1.08));
            g.fillPolygon(xs, ys, xs.length);
        }
    }

    /// Orders solids from the farthest to the nearest.
    private static final class FarthestFirst implements Comparator<Solid> {
        @Override
        public int compare(Solid p, Solid q) {
            return Double.compare(q.depth, p.depth);
        }
    }

    /// A projected, lit polygon.
    private static final class Face {
        final int[] xs;
        final int[] ys;
        final int color;

        Face(int[] xs, int[] ys, int color) {
            this.xs = xs;
            this.ys = ys;
            this.color = color;
        }
    }

    /// The convex faces of one solid, painted together at the solid's depth.
    private static final class Solid {
        final double depth;
        final List<double[][]> polys = new ArrayList<double[][]>();
        final List<double[]> normals = new ArrayList<double[]>();
        final List<Integer> colors = new ArrayList<Integer>();
        final List<Boolean> cull = new ArrayList<Boolean>();

        Solid(double depth) {
            this.depth = depth;
        }
    }

    /// The world of a column, bar or ribbon chart: x along the categories (or the values of
    /// a bar chart), y up, z into the screen. The world is rotated by the view, projected,
    /// and fitted into the rectangle it is painted in.
    private static final class Scene {
        private final double cosY;
        private final double sinY;
        private final double cosX;
        private final double sinX;
        private final View3D view;
        private double width;
        private double height;
        private double depth;
        private boolean horizontal;
        private double dist;
        private double scale;
        private double ox;
        private double oy;
        private final List<Solid> solids = new ArrayList<Solid>();
        private final List<double[]> gridLines = new ArrayList<double[]>();
        private final List<double[][]> wallPolys = new ArrayList<double[][]>();
        private final List<Integer> wallColors = new ArrayList<Integer>();
        private final double[] tmp = new double[3];

        Scene(View3D v) {
            view = v;
            double ry = Math.toRadians(v.rotY);
            double rx = Math.toRadians(v.rotX);
            cosY = Math.cos(ry);
            sinY = Math.sin(ry);
            cosX = Math.cos(rx);
            sinX = Math.sin(rx);
        }

        void size(double w, double h, double d, boolean horiz) {
            width = w;
            height = h;
            depth = d;
            horizontal = horiz;
            if (!view.rightAngleAxes && view.perspective > 0) {
                double radius = Math.sqrt(w * w + h * h + d * d) / 2;
                double fov = Math.toRadians(view.perspective / 2.0);
                dist = Math.max(radius * 1.5, radius / Math.tan(fov / 2));
            }
        }

        // rotates a world point, centred on the scene, into tmp: x right, y up, z away
        private void rotate(double x, double y, double z) {
            double px = x - width / 2;
            double py = y - height / 2;
            double pz = z - depth / 2;
            double rx = px * cosY + pz * sinY;
            double rz = -px * sinY + pz * cosY;
            tmp[0] = rx;
            tmp[1] = py * cosX + rz * sinX;
            tmp[2] = -py * sinX + rz * cosX;
        }

        private double factor(double z) {
            return dist > 0 ? dist / (dist + z) : 1;
        }

        // the back wall, the far side wall and the floor, with grid lines across them
        void walls(int lines) {
            boolean leftIsFar = view.rotY < 180;
            double sideX = leftIsFar ? 0 : width;
            double backZ = view.rotY > 90 && view.rotY < 270 ? 0 : depth;
            double floorY = view.rotX >= 0 ? 0 : height;
            wall(new double[][] {{0, floorY, 0}, {width, floorY, 0}, {width, floorY, depth},
                {0, floorY, depth}}, FLOOR);
            wall(new double[][] {{0, 0, backZ}, {width, 0, backZ}, {width, height, backZ},
                {0, height, backZ}}, WALL);
            wall(new double[][] {{sideX, 0, 0}, {sideX, 0, depth}, {sideX, height, depth},
                {sideX, height, 0}}, shade(WALL, 0.96));
            for (int k = 0; k <= lines; k++) {
                double f = (double) k / lines;
                if (horizontal) {
                    double gx = width * f;
                    gridLines.add(new double[] {gx, 0, backZ, gx, height, backZ});
                    gridLines.add(new double[] {gx, floorY, 0, gx, floorY, depth});
                } else {
                    double gy = height * f;
                    gridLines.add(new double[] {0, gy, backZ, width, gy, backZ});
                    gridLines.add(new double[] {sideX, gy, 0, sideX, gy, depth});
                }
            }
        }

        private void wall(double[][] p, int c) {
            wallPolys.add(p);
            wallColors.add(Integer.valueOf(c));
        }

        private double centreDepth(double x, double y, double z) {
            rotate(x, y, z);
            return tmp[2];
        }

        void box(double x0, double x1, double y0, double y1, double z0, double z1, int c) {
            Solid s = new Solid(centreDepth((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2));
            face(s, new double[][] {{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}},
                    0, 0, -1, c, true);
            face(s, new double[][] {{x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}},
                    0, 0, 1, c, true);
            face(s, new double[][] {{x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}},
                    0, 1, 0, c, true);
            face(s, new double[][] {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}},
                    0, -1, 0, c, true);
            face(s, new double[][] {{x0, y0, z0}, {x0, y1, z0}, {x0, y1, z1}, {x0, y0, z1}},
                    -1, 0, 0, c, true);
            face(s, new double[][] {{x1, y0, z0}, {x1, y1, z0}, {x1, y1, z1}, {x1, y0, z1}},
                    1, 0, 0, c, true);
            solids.add(s);
        }

        void ribbon(double xa, double xb, double ta, double tb, double ba, double bb, double z0,
                double z1, int c, boolean area, boolean first, boolean last) {
            Solid s = new Solid(centreDepth((xa + xb) / 2, (ta + tb) / 2, (z0 + z1) / 2));
            double dx = xb - xa;
            double dy = tb - ta;
            double len = Math.sqrt(dx * dx + dy * dy);
            // the strip along the line: its normal points up out of the ribbon
            face(s, new double[][] {{xa, ta, z0}, {xb, tb, z0}, {xb, tb, z1}, {xa, ta, z1}},
                    -dy / len, dx / len, 0, c, false);
            if (area) {
                face(s, new double[][] {{xa, ba, z0}, {xa, ta, z0}, {xb, tb, z0}, {xb, bb, z0}},
                        0, 0, -1, c, true);
                face(s, new double[][] {{xa, ba, z1}, {xa, ta, z1}, {xb, tb, z1}, {xb, bb, z1}},
                        0, 0, 1, c, true);
                if (first) {
                    face(s, new double[][] {{xa, ba, z0}, {xa, ta, z0}, {xa, ta, z1},
                        {xa, ba, z1}}, -1, 0, 0, c, true);
                }
                if (last) {
                    face(s, new double[][] {{xb, bb, z0}, {xb, tb, z0}, {xb, tb, z1},
                        {xb, bb, z1}}, 1, 0, 0, c, true);
                }
            }
            solids.add(s);
        }

        private static void face(Solid s, double[][] p, double nx, double ny, double nz, int c,
                boolean cull) {
            s.polys.add(p);
            s.normals.add(new double[] {nx, ny, nz});
            s.colors.add(Integer.valueOf(c));
            s.cull.add(Boolean.valueOf(cull));
        }

        void paint(Graphics g, int x, int y, int w, int h) {
            fit(x, y, w, h);
            for (int i = 0; i < wallPolys.size(); i++) {
                fill(g, project(wallPolys.get(i)), wallColors.get(i).intValue());
            }
            g.setColor(GRID);
            for (double[] l : gridLines) {
                int[] a = point(l[0], l[1], l[2]);
                int[] b = point(l[3], l[4], l[5]);
                g.drawLine(a[0], a[1], b[0], b[1]);
            }
            List<Solid> order = new ArrayList<Solid>(solids);
            Collections.sort(order, new FarthestFirst());
            for (Solid s : order) {
                for (Face f : faces(s)) {
                    fill(g, f, f.color);
                }
            }
        }

        private List<Face> faces(Solid s) {
            List<Face> out = new ArrayList<Face>();
            for (int i = 0; i < s.polys.size(); i++) {
                double[] n = s.normals.get(i);
                // the normal turned like the world, without the translation
                double rx = n[0] * cosY + n[2] * sinY;
                double rz = -n[0] * sinY + n[2] * cosY;
                double ny = n[1] * cosX + rz * sinX;
                double nz = -n[1] * sinX + rz * cosX;
                if (s.cull.get(i).booleanValue()) {
                    if (nz >= -1e-6) {
                        continue;
                    }
                } else if (nz > 0) {
                    // a strip seen from its underside is lit from that side
                    rx = -rx;
                    ny = -ny;
                    nz = -nz;
                }
                double lit = rx * LX + ny * LY + nz * LZ;
                double f = 0.5 + 0.6 * Math.max(0, lit);
                Face p = project(s.polys.get(i));
                out.add(new Face(p.xs, p.ys, shade(s.colors.get(i).intValue(), f)));
            }
            return out;
        }

        private void fill(Graphics g, Face f, int c) {
            g.setColor(c);
            g.fillPolygon(f.xs, f.ys, f.xs.length);
        }

        private Face project(double[][] p) {
            int[] xs = new int[p.length];
            int[] ys = new int[p.length];
            for (int i = 0; i < p.length; i++) {
                int[] q = point(p[i][0], p[i][1], p[i][2]);
                xs[i] = q[0];
                ys[i] = q[1];
            }
            return new Face(xs, ys, 0);
        }

        private int[] point(double x, double y, double z) {
            rotate(x, y, z);
            double f = factor(tmp[2]);
            return new int[] {(int) Math.round(ox + tmp[0] * f * scale),
                (int) Math.round(oy - tmp[1] * f * scale)};
        }

        // scales and centres the projected scene box into the rectangle
        private void fit(int x, int y, int w, int h) {
            double minX = Double.MAX_VALUE;
            double minY = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE;
            double maxY = -Double.MAX_VALUE;
            for (int i = 0; i < 8; i++) {
                rotate((i & 1) == 0 ? 0 : width, (i & 2) == 0 ? 0 : height,
                        (i & 4) == 0 ? 0 : depth);
                double f = factor(tmp[2]);
                minX = Math.min(minX, tmp[0] * f);
                maxX = Math.max(maxX, tmp[0] * f);
                minY = Math.min(minY, tmp[1] * f);
                maxY = Math.max(maxY, tmp[1] * f);
            }
            double bw = Math.max(1e-6, maxX - minX);
            double bh = Math.max(1e-6, maxY - minY);
            scale = Math.min(w / bw, h / bh) * 0.9;
            ox = x + w / 2.0 - (minX + maxX) / 2 * scale;
            oy = y + h / 2.0 + (minY + maxY) / 2 * scale;
        }
    }
}
