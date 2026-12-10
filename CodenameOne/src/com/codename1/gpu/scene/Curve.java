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

import com.codename1.util.MathUtil;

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

    /// Computes rotation minimizing frames at `segments + 1` even steps along
    /// the length, as three.js `computeFrenetFrames`; what `TubeGeometry` and
    /// `ExtrudeGeometry` sweep along.
    ///
    /// #### Parameters
    ///
    /// - `segments`: the number of steps
    ///
    /// - `closed`: whether the frames should meet without a twist at the end
    ///
    /// #### Returns
    ///
    /// the frames
    public FrenetFrames computeFrenetFrames(int segments, boolean closed) {
        FrenetFrames f = new FrenetFrames(segments + 1);
        for (int i = 0; i <= segments; i++) {
            getTangentAt((float) i / segments, f.tangents[i]);
        }
        // the first normal: perpendicular to the tangent, off its smallest axis
        Vector3 t0 = f.tangents[0];
        float ax = Math.abs(t0.x);
        float ay = Math.abs(t0.y);
        float az = Math.abs(t0.z);
        Vector3 axis = ax <= ay && ax <= az ? new Vector3(1f, 0f, 0f)
                : ay <= az ? new Vector3(0f, 1f, 0f) : new Vector3(0f, 0f, 1f);
        Vector3 v = t0.copy().cross(axis).normalize();
        f.normals[0].copyFrom(t0).cross(v);
        f.binormals[0].copyFrom(t0).cross(f.normals[0]);
        for (int i = 1; i <= segments; i++) {
            f.normals[i].copyFrom(f.normals[i - 1]);
            Vector3 c = f.tangents[i - 1].copy().cross(f.tangents[i]);
            if (c.length() > 1e-6f) {
                c.normalize();
                float d = Math.max(-1f, Math.min(1f, f.tangents[i - 1].dot(f.tangents[i])));
                rotate(f.normals[i], c, (float) MathUtil.acos(d));
            }
            f.binormals[i].copyFrom(f.tangents[i]).cross(f.normals[i]);
        }
        if (closed) {
            float d = Math.max(-1f, Math.min(1f, f.normals[0].dot(f.normals[segments])));
            float theta = (float) MathUtil.acos(d) / segments;
            if (f.tangents[0].dot(f.normals[0].copy().cross(f.normals[segments])) > 0f) {
                theta = -theta;
            }
            for (int i = 1; i <= segments; i++) {
                rotate(f.normals[i], f.tangents[i], theta * i);
                f.binormals[i].copyFrom(f.tangents[i]).cross(f.normals[i]);
            }
        }
        return f;
    }

    // Rodrigues: v rotated by angle around the unit axis k
    private static void rotate(Vector3 v, Vector3 k, float angle) {
        float c = (float) Math.cos(angle);
        float s = (float) Math.sin(angle);
        float d = k.dot(v) * (1f - c);
        float cx = k.y * v.z - k.z * v.y;
        float cy = k.z * v.x - k.x * v.z;
        float cz = k.x * v.y - k.y * v.x;
        v.set(v.x * c + cx * s + k.x * d, v.y * c + cy * s + k.y * d, v.z * c + cz * s + k.z * d);
    }

    /// The frames `computeFrenetFrames` returns.
    public static final class FrenetFrames {
        /// The unit tangent at each step.
        public final Vector3[] tangents;
        /// The unit normal at each step.
        public final Vector3[] normals;
        /// The unit binormal at each step.
        public final Vector3[] binormals;

        FrenetFrames(int n) {
            tangents = new Vector3[n];
            normals = new Vector3[n];
            binormals = new Vector3[n];
            for (int i = 0; i < n; i++) {
                tangents[i] = new Vector3();
                normals[i] = new Vector3();
                binormals[i] = new Vector3();
            }
        }
    }
}
