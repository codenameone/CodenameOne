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

/// A 3D curve from t = 0 to 1, as three.js `Curve`: subclasses define
/// `getPoint`, and paths, tubes and camera rails build on it. See
/// `CatmullRomCurve3`, `LineCurve3`, `QuadraticBezierCurve3` and
/// `CubicBezierCurve3`.
public abstract class Curve {
    private static final int LENGTH_DIVISIONS = 200;
    private float[] lengths;

    /// Writes the point at a parameter into `target`.
    ///
    /// #### Parameters
    ///
    /// - `t`: 0 to 1
    ///
    /// - `target`: receives the point
    ///
    /// #### Returns
    ///
    /// `target`
    public abstract Vector3 getPoint(float t, Vector3 target);

    /// Returns `divisions + 1` points at even steps of `t`.
    ///
    /// #### Parameters
    ///
    /// - `divisions`: the number of steps
    ///
    /// #### Returns
    ///
    /// the points
    public List<Vector3> getPoints(int divisions) {
        List<Vector3> out = new ArrayList<Vector3>();
        for (int i = 0; i <= divisions; i++) {
            out.add(getPoint((float) i / divisions, new Vector3()));
        }
        return out;
    }

    /// Returns `divisions + 1` points at even distances along the curve.
    ///
    /// #### Parameters
    ///
    /// - `divisions`: the number of steps
    ///
    /// #### Returns
    ///
    /// the points
    public List<Vector3> getSpacedPoints(int divisions) {
        List<Vector3> out = new ArrayList<Vector3>();
        for (int i = 0; i <= divisions; i++) {
            out.add(getPointAt((float) i / divisions, new Vector3()));
        }
        return out;
    }

    /// Writes the point at a fraction of the curve's length into `target`.
    ///
    /// #### Parameters
    ///
    /// - `u`: 0 to 1 of the length
    ///
    /// - `target`: receives the point
    ///
    /// #### Returns
    ///
    /// `target`
    public Vector3 getPointAt(float u, Vector3 target) {
        return getPoint(getUtoTmapping(u), target);
    }

    /// Returns the approximate length.
    ///
    /// #### Returns
    ///
    /// the length
    public float getLength() {
        float[] l = getLengths();
        return l[l.length - 1];
    }

    /// Forgets the cached lengths; call after moving control points.
    public void updateArcLengths() {
        lengths = null;
    }

    /// Writes the unit tangent at a parameter into `target`.
    ///
    /// #### Parameters
    ///
    /// - `t`: 0 to 1
    ///
    /// - `target`: receives the tangent
    ///
    /// #### Returns
    ///
    /// `target`
    public Vector3 getTangent(float t, Vector3 target) {
        float d = 0.0001f;
        float t1 = Math.max(0f, t - d);
        float t2 = Math.min(1f, t + d);
        Vector3 a = getPoint(t1, new Vector3());
        getPoint(t2, target);
        return target.sub(a).normalize();
    }

    /// Writes the unit tangent at a fraction of the length into `target`.
    ///
    /// #### Parameters
    ///
    /// - `u`: 0 to 1 of the length
    ///
    /// - `target`: receives the tangent
    ///
    /// #### Returns
    ///
    /// `target`
    public Vector3 getTangentAt(float u, Vector3 target) {
        return getTangent(getUtoTmapping(u), target);
    }

    private float[] getLengths() {
        if (lengths == null) {
            float[] l = new float[LENGTH_DIVISIONS + 1];
            Vector3 last = getPoint(0f, new Vector3());
            Vector3 p = new Vector3();
            for (int i = 1; i <= LENGTH_DIVISIONS; i++) {
                getPoint((float) i / LENGTH_DIVISIONS, p);
                l[i] = l[i - 1] + p.distanceTo(last);
                last.copyFrom(p);
            }
            lengths = l;
        }
        return lengths;
    }

    /// Maps a fraction of the length to the parameter `t` that reaches it.
    ///
    /// #### Parameters
    ///
    /// - `u`: 0 to 1 of the length
    ///
    /// #### Returns
    ///
    /// the parameter
    public float getUtoTmapping(float u) {
        float[] l = getLengths();
        float target = Math.max(0f, Math.min(1f, u)) * l[l.length - 1];
        int lo = 0;
        int hi = l.length - 1;
        while (lo < hi - 1) {
            int mid = (lo + hi) >>> 1;
            if (l[mid] < target) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        float seg = l[hi] - l[lo];
        float f = seg > 0f ? (target - l[lo]) / seg : 0f;
        return (lo + f) / (l.length - 1);
    }
}
