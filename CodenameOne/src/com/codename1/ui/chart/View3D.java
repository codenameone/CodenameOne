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

/// How a three dimensional chart is viewed: the rotation, depth and perspective an Office
/// chart records in `c:view3D`, plus the gap between rows of depth and the shape of a bar.
/// Immutable. Values are clamped to the ranges the Office chart schema allows.
public final class View3D {
    /// A bar drawn as a box.
    public static final String BOX = "box";

    /// The rotation around the horizontal axis in degrees, -90 to 90; positive looks down.
    public final int rotX;

    /// The rotation around the vertical axis in degrees, 0 to 359.
    public final int rotY;

    /// The depth of the chart as a percentage of its width, 20 to 2000.
    public final int depthPercent;

    /// True when the axes are kept at right angles, which turns perspective off.
    public final boolean rightAngleAxes;

    /// The field of view in degrees, 0 to 240 (Office stores twice the angle).
    public final int perspective;

    /// The gap between rows of depth, as a percentage of a bar's depth, 0 to 500.
    public final int gapDepth;

    /// The shape of a bar: `box`, `cylinder`, `cone`, `pyramid` and so on. Every shape is
    /// drawn as a box; the name is kept so a file is written back as it was read.
    public final String shape;

    /// The view Office gives a new 3D column chart.
    public View3D() {
        this(15, 20, 100, true, 30, 150, BOX);
    }

    /// A view from every value.
    public View3D(int rotX, int rotY, int depthPercent, boolean rightAngleAxes,
            int perspective, int gapDepth, String shape) {
        this.rotX = clamp(rotX, -90, 90);
        this.rotY = ((rotY % 360) + 360) % 360;
        this.depthPercent = clamp(depthPercent, 20, 2000);
        this.rightAngleAxes = rightAngleAxes;
        this.perspective = clamp(perspective, 0, 240);
        this.gapDepth = clamp(gapDepth, 0, 500);
        this.shape = shape == null || shape.length() == 0 ? BOX : shape;
    }

    private static int clamp(int v, int lo, int hi) {
        if (v < lo) {
            return lo;
        }
        return v > hi ? hi : v;
    }

    /// A copy with a different rotation.
    public View3D withRotation(int x, int y) {
        return new View3D(x, y, depthPercent, rightAngleAxes, perspective, gapDepth, shape);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof View3D)) {
            return false;
        }
        View3D v = (View3D) o;
        return rotX == v.rotX && rotY == v.rotY && depthPercent == v.depthPercent
                && rightAngleAxes == v.rightAngleAxes && perspective == v.perspective
                && gapDepth == v.gapDepth && shape.equals(v.shape);
    }

    @Override
    public int hashCode() {
        int h = rotX;
        h = h * 31 + rotY;
        h = h * 31 + depthPercent;
        h = h * 31 + (rightAngleAxes ? 1 : 0);
        h = h * 31 + perspective;
        h = h * 31 + gapDepth;
        return h * 31 + shape.hashCode();
    }

    @Override
    public String toString() {
        return "View3D[" + rotX + "," + rotY + "," + depthPercent + "," + rightAngleAxes + ","
                + perspective + "," + gapDepth + "," + shape + "]";
    }
}
