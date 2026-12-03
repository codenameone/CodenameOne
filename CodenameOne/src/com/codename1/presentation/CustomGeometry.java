/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import com.codename1.ui.geom.GeneralPath;

import java.util.ArrayList;
import java.util.List;

/// A freeform outline: the paths of a DrawingML `a:custGeom` or an OpenDocument enhanced
/// path, each in its own coordinate space that is stretched over the shape's box. Arcs are
/// held as the cubic curves that draw them, so every path is moves, lines, quadratic and cubic
/// curves and closes. Immutable once built.
public final class CustomGeometry {
    /// A move; one point.
    public static final byte MOVE = 0;
    /// A line; one point.
    public static final byte LINE = 1;
    /// A quadratic curve; a control point and an end point.
    public static final byte QUAD = 2;
    /// A cubic curve; two control points and an end point.
    public static final byte CUBIC = 3;
    /// A close of the current figure; no points.
    public static final byte CLOSE = 4;

    private final List<Sub> subs = new ArrayList<Sub>();

    static final class Sub {
        final double w;
        final double h;
        final boolean fill;
        final boolean stroke;
        byte[] ops = new byte[8];
        int opCount;
        double[] pts = new double[16];
        int ptCount;

        Sub(double w, double h, boolean fill, boolean stroke) {
            this.w = w <= 0 ? 1 : w;
            this.h = h <= 0 ? 1 : h;
            this.fill = fill;
            this.stroke = stroke;
        }

        void op(byte o, double... xy) {
            if (opCount == ops.length) {
                byte[] n = new byte[ops.length * 2];
                System.arraycopy(ops, 0, n, 0, opCount);
                ops = n;
            }
            ops[opCount++] = o;
            for (int i = 0; i < xy.length; i++) {
                if (ptCount == pts.length) {
                    double[] n = new double[pts.length * 2];
                    System.arraycopy(pts, 0, n, 0, ptCount);
                    pts = n;
                }
                pts[ptCount++] = xy[i];
            }
        }
    }

    CustomGeometry() {
    }

    Sub add(double w, double h, boolean fill, boolean stroke) {
        Sub s = new Sub(w, h, fill, stroke);
        subs.add(s);
        return s;
    }

    /// The number of paths.
    ///
    /// #### Returns
    ///
    /// the count
    public int pathCount() {
        return subs.size();
    }

    /// Whether a path is filled.
    ///
    /// #### Parameters
    ///
    /// - `i`: the path
    ///
    /// #### Returns
    ///
    /// true unless the file said `fill="none"`
    public boolean isFilled(int i) {
        return subs.get(i).fill;
    }

    /// Whether a path is stroked.
    ///
    /// #### Parameters
    ///
    /// - `i`: the path
    ///
    /// #### Returns
    ///
    /// true unless the file said `stroke="0"`
    public boolean isStroked(int i) {
        return subs.get(i).stroke;
    }

    private static int arity(byte o) {
        return o == CUBIC ? 6 : o == QUAD ? 4 : o == CLOSE ? 0 : 2;
    }

    /// The outline of the paths stretched over a box.
    ///
    /// #### Parameters
    ///
    /// - `w`: the box width
    ///
    /// - `h`: the box height
    ///
    /// - `filled`: true for the filled paths, false for the stroked ones
    ///
    /// #### Returns
    ///
    /// the path
    public GeneralPath toPath(float w, float h, boolean filled) {
        GeneralPath p = new GeneralPath();
        for (int k = 0; k < subs.size(); k++) {
            Sub s = subs.get(k);
            if (filled ? !s.fill : !s.stroke) {
                continue;
            }
            double sx = w / s.w;
            double sy = h / s.h;
            int at = 0;
            boolean open = false;
            for (int i = 0; i < s.opCount; i++) {
                byte o = s.ops[i];
                double[] q = s.pts;
                if (o != MOVE && o != CLOSE && !open) {
                    p.moveTo(0f, 0f);
                }
                if (o == MOVE) {
                    p.moveTo(q[at] * sx, q[at + 1] * sy);
                    open = true;
                } else if (o == LINE) {
                    p.lineTo(q[at] * sx, q[at + 1] * sy);
                } else if (o == QUAD) {
                    p.quadTo(q[at] * sx, q[at + 1] * sy, q[at + 2] * sx, q[at + 3] * sy);
                } else if (o == CUBIC) {
                    p.curveTo(q[at] * sx, q[at + 1] * sy, q[at + 2] * sx, q[at + 3] * sy,
                            q[at + 4] * sx, q[at + 5] * sy);
                } else if (open) {
                    p.closePath();
                    open = false;
                }
                open = open || o != CLOSE;
                at += arity(o);
            }
        }
        return p;
    }

    private static void num(StringBuilder b, double v) {
        b.append(Math.round(v));
    }

    /// The paths as a DrawingML `a:custGeom` element.
    ///
    /// #### Returns
    ///
    /// the element
    String toDrawingML() {
        StringBuilder b = new StringBuilder("<a:custGeom><a:avLst/><a:gdLst/><a:ahLst/><a:cxnLst/>"
                + "<a:rect l=\"0\" t=\"0\" r=\"r\" b=\"b\"/><a:pathLst>");
        for (int k = 0; k < subs.size(); k++) {
            Sub s = subs.get(k);
            b.append("<a:path w=\"");
            num(b, s.w);
            b.append("\" h=\"");
            num(b, s.h);
            b.append('"');
            if (!s.fill) {
                b.append(" fill=\"none\"");
            }
            if (!s.stroke) {
                b.append(" stroke=\"0\"");
            }
            b.append('>');
            int at = 0;
            for (int i = 0; i < s.opCount; i++) {
                byte o = s.ops[i];
                String tag = o == MOVE ? "moveTo" : o == LINE ? "lnTo" : o == QUAD ? "quadBezTo"
                        : o == CUBIC ? "cubicBezTo" : null;
                if (tag == null) {
                    b.append("<a:close/>");
                    continue;
                }
                b.append("<a:").append(tag).append('>');
                for (int j = 0; j < arity(o); j += 2) {
                    b.append("<a:pt x=\"");
                    num(b, s.pts[at + j]);
                    b.append("\" y=\"");
                    num(b, s.pts[at + j + 1]);
                    b.append("\"/>");
                }
                b.append("</a:").append(tag).append('>');
                at += arity(o);
            }
            b.append("</a:path>");
        }
        return b.append("</a:pathLst></a:custGeom>").toString();
    }

    /// The paths as an OpenDocument `draw:enhanced-path` in a 21600 square view box.
    ///
    /// #### Returns
    ///
    /// the path value
    String toEnhancedPath() {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < subs.size(); k++) {
            Sub s = subs.get(k);
            double sx = 21600 / s.w;
            double sy = 21600 / s.h;
            int at = 0;
            for (int i = 0; i < s.opCount; i++) {
                byte o = s.ops[i];
                b.append(o == MOVE ? "M" : o == LINE ? "L" : o == QUAD ? "Q" : o == CUBIC ? "C" : "Z");
                for (int j = 0; j < arity(o); j += 2) {
                    b.append(' ');
                    num(b, s.pts[at + j] * sx);
                    b.append(' ');
                    num(b, s.pts[at + j + 1] * sy);
                }
                b.append(' ');
                at += arity(o);
            }
            if (!s.fill) {
                b.append("F ");
            }
            if (!s.stroke) {
                b.append("S ");
            }
            b.append("N ");
        }
        return b.toString().trim();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof CustomGeometry)) {
            return false;
        }
        CustomGeometry c = (CustomGeometry) o;
        if (c.subs.size() != subs.size()) {
            return false;
        }
        for (int k = 0; k < subs.size(); k++) {
            Sub a = subs.get(k);
            Sub b = c.subs.get(k);
            if (a.w != b.w || a.h != b.h || a.fill != b.fill || a.stroke != b.stroke
                    || a.opCount != b.opCount || a.ptCount != b.ptCount) {
                return false;
            }
            for (int i = 0; i < a.opCount; i++) {
                if (a.ops[i] != b.ops[i]) {
                    return false;
                }
            }
            for (int i = 0; i < a.ptCount; i++) {
                if (a.pts[i] != b.pts[i]) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int h = subs.size();
        for (int k = 0; k < subs.size(); k++) {
            h = h * 31 + subs.get(k).opCount;
        }
        return h;
    }
}
