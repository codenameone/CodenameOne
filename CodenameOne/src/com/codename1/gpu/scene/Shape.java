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

/// A filled 2D outline with optional holes, as three.js `Shape`: the input
/// of `ShapeGeometry` and `ExtrudeGeometry`.
///
/// ```java
/// import com.codename1.gpu.scene.*;
///
/// Shape heart = new Shape();
/// heart.moveTo(0, 0.5f);
/// heart.bezierCurveTo(0, 1, -1, 1, -1, 0.3f);
/// heart.bezierCurveTo(-1, -0.3f, 0, -0.6f, 0, -1);
/// heart.bezierCurveTo(0, -0.6f, 1, -0.3f, 1, 0.3f);
/// heart.bezierCurveTo(1, 1, 0, 1, 0, 0.5f);
/// MeshNode mesh = new MeshNode(new ExtrudeGeometry(heart, 0.3f), new MeshStandardMaterial(0xcc2244));
/// ```
public class Shape extends Path {
    /// The holes cut out of the shape.
    public final List<Path> holes = new ArrayList<Path>();

    /// Creates an empty shape.
    public Shape() {
    }

    /// Creates a shape through points with straight lines.
    ///
    /// #### Parameters
    ///
    /// - `points`: the outline
    public Shape(List<Vector2> points) {
        super(points);
    }

    /// Returns the holes as points.
    ///
    /// #### Parameters
    ///
    /// - `divisions`: steps per curve
    ///
    /// #### Returns
    ///
    /// one point list per hole
    public List<List<Vector2>> getPointsHoles(int divisions) {
        List<List<Vector2>> out = new ArrayList<List<Vector2>>();
        for (Path h : holes) {
            out.add(h.getPoints(divisions));
        }
        return out;
    }
}
