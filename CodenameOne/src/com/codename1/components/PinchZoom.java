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
package com.codename1.components;

/// The pinch-zoom arithmetic shared by `ImageViewer` (and its crop mode,
/// `CropOverlay`) and `ZoomContainer`: clamping a zoom, zooming about a focal
/// point that stays under the fingers, and clamping a pan so content stays in
/// view. Each component keeps its own state; only the math is here, once.
final class PinchZoom {
    private PinchZoom() {
    }

    /// `value` limited to `min..max`.
    ///
    /// #### Parameters
    ///
    /// - `value`: the value
    /// - `min`: the lower bound
    /// - `max`: the upper bound
    ///
    /// #### Returns
    ///
    /// the clamped value
    static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    /// The offset of content after its scale changes from `oldScale` to
    /// `newScale`, keeping the content point under `focal` where it is.
    ///
    /// #### Parameters
    ///
    /// - `offset`: where the content starts now, on this axis
    /// - `focal`: the fixed point, on this axis, in the same coordinates
    /// - `oldScale`: the scale before
    /// - `newScale`: the scale after
    ///
    /// #### Returns
    ///
    /// the new offset
    static float zoomAround(float offset, float focal, float oldScale, float newScale) {
        return focal - (focal - offset) / oldScale * newScale;
    }

    /// Clamps the offset of content `size` long against a window `view` long
    /// that starts at `start`: content smaller than the window is centred in
    /// it, larger content always covers it.
    ///
    /// #### Parameters
    ///
    /// - `offset`: where the content starts
    /// - `start`: where the window starts
    /// - `view`: the length of the window
    /// - `size`: the length of the content
    ///
    /// #### Returns
    ///
    /// the clamped offset
    static float clampPan(float offset, float start, float view, float size) {
        if (size <= view) {
            return start + (view - size) / 2f;
        }
        return Math.max(start + view - size, Math.min(start, offset));
    }
}
