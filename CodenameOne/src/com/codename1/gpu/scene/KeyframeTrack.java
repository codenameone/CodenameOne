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

import com.codename1.gpu.Quaternion;

/// Keyframes of one property of one object, as three.js `KeyframeTrack`.
/// The name binds it the three.js way: `"wheel.position"` animates the
/// position of the object named `wheel` under the mixer's root, and
/// `".scale"` the root itself. The properties are `position`, `scale`
/// (`VectorKeyframeTrack`) and `quaternion` (`QuaternionKeyframeTrack`).
public class KeyframeTrack {
    /// Linear interpolation, the default.
    public static final int INTERPOLATE_LINEAR = 2301;
    /// Hold each value until the next key (three.js `InterpolateDiscrete`).
    public static final int INTERPOLATE_DISCRETE = 2300;

    static final int POSITION = 0;
    static final int ROTATION = 1;
    static final int SCALE = 2;

    final String name;
    final String objectName;
    final int path;
    final float[] times;
    final float[] values;
    int interpolation = INTERPOLATE_LINEAR;
    // set when the loader already knows the object
    Object3D target;
    private final float[] qa = new float[4];
    private final float[] qb = new float[4];

    /// Creates a track.
    ///
    /// #### Parameters
    ///
    /// - `name`: `"object.property"`
    ///
    /// - `times`: key times in seconds, ascending
    ///
    /// - `values`: 3 floats per key, or 4 for `quaternion`
    public KeyframeTrack(String name, float[] times, float[] values) {
        this(name, times, values, INTERPOLATE_LINEAR);
    }

    /// Creates a track.
    ///
    /// #### Parameters
    ///
    /// - `name`: `"object.property"`
    ///
    /// - `times`: key times in seconds, ascending
    ///
    /// - `values`: 3 floats per key, or 4 for `quaternion`
    ///
    /// - `interpolation`: `INTERPOLATE_LINEAR` or `INTERPOLATE_DISCRETE`
    public KeyframeTrack(String name, float[] times, float[] values, int interpolation) {
        int dot = name.lastIndexOf('.');
        String prop = dot < 0 ? name : name.substring(dot + 1);
        if ("position".equals(prop)) {
            path = POSITION;
        } else if ("quaternion".equals(prop)) {
            path = ROTATION;
        } else if ("scale".equals(prop)) {
            path = SCALE;
        } else {
            throw new IllegalArgumentException("unsupported track property: " + prop);
        }
        int width = path == ROTATION ? 4 : 3;
        if (values.length != times.length * width) {
            throw new IllegalArgumentException("expected " + times.length * width + " values");
        }
        this.name = name;
        this.objectName = dot <= 0 ? "" : name.substring(0, dot);
        this.times = times;
        this.values = values;
        this.interpolation = interpolation;
    }

    KeyframeTrack(Object3D target, int path, float[] times, float[] values, boolean step) {
        this.name = (target.name == null ? "" : target.name) + "." + (path == POSITION ? "position"
                : path == ROTATION ? "quaternion" : "scale");
        this.objectName = target.name == null ? "" : target.name;
        this.path = path;
        this.times = times;
        this.values = values;
        this.interpolation = step ? INTERPOLATE_DISCRETE : INTERPOLATE_LINEAR;
        this.target = target;
    }

    /// The track's name.
    ///
    /// #### Returns
    ///
    /// the name
    public String getName() {
        return name;
    }

    /// The key times.
    ///
    /// #### Returns
    ///
    /// the times, not copied
    public float[] getTimes() {
        return times;
    }

    /// The key values.
    ///
    /// #### Returns
    ///
    /// the values, not copied
    public float[] getValues() {
        return values;
    }

    /// The time of the last key.
    ///
    /// #### Returns
    ///
    /// seconds
    public float getDuration() {
        return times.length == 0 ? 0f : times[times.length - 1];
    }

    /// Writes the value at a time into `dst`.
    ///
    /// #### Parameters
    ///
    /// - `time`: seconds
    ///
    /// - `dst`: at least 4 floats
    public void sample(float time, float[] dst) {
        int width = path == ROTATION ? 4 : 3;
        int n = times.length;
        if (n == 0) {
            return;
        }
        if (time <= times[0] || n == 1) {
            System.arraycopy(values, 0, dst, 0, width);
            return;
        }
        if (time >= times[n - 1]) {
            System.arraycopy(values, (n - 1) * width, dst, 0, width);
            return;
        }
        int lo = 0;
        int hi = n - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (times[mid] <= time) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        if (interpolation == INTERPOLATE_DISCRETE) {
            System.arraycopy(values, lo * width, dst, 0, width);
            return;
        }
        float span = times[hi] - times[lo];
        float t = span > 0f ? (time - times[lo]) / span : 0f;
        int a = lo * width;
        int b = hi * width;
        if (path == ROTATION) {
            System.arraycopy(values, a, qa, 0, 4);
            System.arraycopy(values, b, qb, 0, 4);
            Quaternion.slerp(qa, qb, t, dst);
            return;
        }
        for (int i = 0; i < width; i++) {
            dst[i] = values[a + i] + (values[b + i] - values[a + i]) * t;
        }
    }
}
