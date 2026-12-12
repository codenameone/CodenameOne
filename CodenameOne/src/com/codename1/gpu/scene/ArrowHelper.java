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

/// An arrow, a line with a cone head, as three.js `ArrowHelper`.
public class ArrowHelper extends Group {
    private final Line line;
    private final MeshNode cone;
    private final LineBasicMaterial lineMaterial;
    private final MeshBasicMaterial coneMaterial;

    /// Creates a yellow arrow of length 1.
    ///
    /// #### Parameters
    ///
    /// - `dir`: the direction; normalized
    ///
    /// - `origin`: the start
    public ArrowHelper(Vector3 dir, Vector3 origin) {
        this(dir, origin, 1f, 0xffff00);
    }

    /// Creates an arrow with a head a fifth of its length.
    ///
    /// #### Parameters
    ///
    /// - `dir`: the direction; normalized
    ///
    /// - `origin`: the start
    ///
    /// - `length`: the length
    ///
    /// - `color`: the colour
    public ArrowHelper(Vector3 dir, Vector3 origin, float length, int color) {
        this(dir, origin, length, color, 0.2f * length, 0.2f * 0.2f * length);
    }

    /// Creates an arrow.
    ///
    /// #### Parameters
    ///
    /// - `dir`: the direction; normalized
    ///
    /// - `origin`: the start
    ///
    /// - `length`: the length
    ///
    /// - `color`: the colour
    ///
    /// - `headLength`: the cone's length
    ///
    /// - `headWidth`: the cone's width
    public ArrowHelper(Vector3 dir, Vector3 origin, float length, int color, float headLength, float headWidth) {
        position.copyFrom(origin);
        lineMaterial = new LineBasicMaterial(color);
        coneMaterial = new MeshBasicMaterial(color);
        line = new Line(new BufferGeometry().setPositions(new float[] {0, 0, 0, 0, 1, 0}), lineMaterial);
        cone = new MeshNode(new ConeGeometry(0.5f, 1f, 8), coneMaterial);
        add(line);
        add(cone);
        setDirection(dir);
        setLength(length, headLength, headWidth);
    }

    /// Points the arrow.
    ///
    /// #### Parameters
    ///
    /// - `dir`: the direction; normalized
    public void setDirection(Vector3 dir) {
        Vector3 d = dir.copy().normalize();
        // rotate +Y onto d
        if (d.y > 0.99999f) {
            setQuaternion(new float[] {0, 0, 0, 1});
        } else if (d.y < -0.99999f) {
            setQuaternion(new float[] {1, 0, 0, 0});
        } else {
            Vector3 axis = new Vector3(d.z, 0f, -d.x).normalize();
            float angle = (float) MathUtil.acos(d.y);
            float s = (float) Math.sin(angle / 2);
            setQuaternion(new float[] {axis.x * s, axis.y * s, axis.z * s, (float) Math.cos(angle / 2)});
        }
    }

    /// Sets the length and head size.
    ///
    /// #### Parameters
    ///
    /// - `length`: the length
    ///
    /// - `headLength`: the cone's length
    ///
    /// - `headWidth`: the cone's width
    public void setLength(float length, float headLength, float headWidth) {
        line.scale.set(1f, Math.max(0.0001f, length - headLength), 1f);
        cone.scale.set(headWidth, headLength, headWidth);
        cone.position.y = length - headLength / 2f;
    }

    /// Sets the colour.
    ///
    /// #### Parameters
    ///
    /// - `color`: 0xRRGGBB
    public void setColor(int color) {
        lineMaterial.color = color;
        coneMaterial.color = color;
    }
}
