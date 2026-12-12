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

/// A smooth curve through every point, as three.js `CatmullRomCurve3`: the
/// usual way to lay a camera rail or a `TubeGeometry` through hand placed
/// points.
public class CatmullRomCurve3 extends Curve {
    /// Uniform parameterization; may loop or overshoot at uneven spacing.
    public static final String CENTRIPETAL = "centripetal";
    /// Parameterized by the distance between points.
    public static final String CHORDAL = "chordal";
    /// Parameterized by index, shaped by `tension`.
    public static final String CATMULLROM = "catmullrom";

    /// The points the curve passes through.
    public final List<Vector3> points = new ArrayList<Vector3>();
    /// Whether the curve returns to its first point.
    public boolean closed;
    /// `CENTRIPETAL` (the default), `CHORDAL` or `CATMULLROM`.
    public String curveType = CENTRIPETAL;
    /// Tangent scale of the `CATMULLROM` type.
    public float tension = 0.5f;

    /// Creates an open curve.
    ///
    /// #### Parameters
    ///
    /// - `points`: the points to pass through; at least two
    public CatmullRomCurve3(List<Vector3> points) {
        this(points, false);
    }

    /// Creates a curve.
    ///
    /// #### Parameters
    ///
    /// - `points`: the points to pass through; at least two
    ///
    /// - `closed`: whether it loops back to the first point
    public CatmullRomCurve3(List<Vector3> points, boolean closed) {
        this.points.addAll(points);
        this.closed = closed;
    }

    /// Creates a curve.
    ///
    /// #### Parameters
    ///
    /// - `points`: the points to pass through; at least two
    ///
    /// - `closed`: whether it loops back to the first point
    ///
    /// - `curveType`: `CENTRIPETAL`, `CHORDAL` or `CATMULLROM`
    ///
    /// - `tension`: the tangent scale of `CATMULLROM`
    public CatmullRomCurve3(List<Vector3> points, boolean closed, String curveType, float tension) {
        this(points, closed);
        this.curveType = curveType;
        this.tension = tension;
    }

    @Override
    public Vector3 getPoint(float t, Vector3 target) {
        int l = points.size();
        if (l == 0) {
            return target.set(0f, 0f, 0f);
        }
        if (l == 1) {
            return target.copyFrom(points.get(0));
        }
        float p = (l - (closed ? 0 : 1)) * t;
        int i = (int) Math.floor(p);
        float weight = p - i;
        if (closed) {
            i = ((i % l) + l) % l;
        } else if (i >= l - 1) {
            i = l - 2;
            weight = 1f;
        } else if (i < 0) {
            i = 0;
            weight = 0f;
        }
        Vector3 p1 = points.get(i);
        Vector3 p2 = points.get((i + 1) % l);
        Vector3 p0 = closed || i > 0 ? points.get((i - 1 + l) % l)
                : new Vector3(2 * p1.x - p2.x, 2 * p1.y - p2.y, 2 * p1.z - p2.z);
        Vector3 p3 = closed || i + 2 < l ? points.get((i + 2) % l)
                : new Vector3(2 * p2.x - p1.x, 2 * p2.y - p1.y, 2 * p2.z - p1.z);
        if (CATMULLROM.equals(curveType)) {
            return target.set(uniform(p0.x, p1.x, p2.x, p3.x, weight),
                    uniform(p0.y, p1.y, p2.y, p3.y, weight),
                    uniform(p0.z, p1.z, p2.z, p3.z, weight));
        }
        boolean chordal = CHORDAL.equals(curveType);
        float dt0 = spacing(p0, p1, chordal);
        float dt1 = spacing(p1, p2, chordal);
        float dt2 = spacing(p2, p3, chordal);
        // repeated points would divide by zero
        if (dt1 < 1e-4f) {
            dt1 = 1f;
        }
        if (dt0 < 1e-4f) {
            dt0 = dt1;
        }
        if (dt2 < 1e-4f) {
            dt2 = dt1;
        }
        return target.set(nonUniform(p0.x, p1.x, p2.x, p3.x, dt0, dt1, dt2, weight),
                nonUniform(p0.y, p1.y, p2.y, p3.y, dt0, dt1, dt2, weight),
                nonUniform(p0.z, p1.z, p2.z, p3.z, dt0, dt1, dt2, weight));
    }

    private static float spacing(Vector3 a, Vector3 b, boolean chordal) {
        float dx = a.x - b.x;
        float dy = a.y - b.y;
        float dz = a.z - b.z;
        double d2 = dx * dx + dy * dy + dz * dz;
        return (float) (chordal ? Math.sqrt(d2) : Math.sqrt(Math.sqrt(d2)));
    }

    private float uniform(float x0, float x1, float x2, float x3, float w) {
        return hermite(x1, x2, tension * (x2 - x0), tension * (x3 - x1), w);
    }

    private static float nonUniform(float x0, float x1, float x2, float x3, float dt0, float dt1, float dt2,
            float w) {
        float t1 = ((x1 - x0) / dt0 - (x2 - x0) / (dt0 + dt1) + (x2 - x1) / dt1) * dt1;
        float t2 = ((x2 - x1) / dt1 - (x3 - x1) / (dt1 + dt2) + (x3 - x2) / dt2) * dt1;
        return hermite(x1, x2, t1, t2, w);
    }

    private static float hermite(float x1, float x2, float t1, float t2, float w) {
        float w2 = w * w;
        float w3 = w2 * w;
        return (2 * w3 - 3 * w2 + 1) * x1 + (w3 - 2 * w2 + w) * t1 + (-2 * w3 + 3 * w2) * x2 + (w3 - w2) * t2;
    }
}
