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

/// Which of 32 layers an object is on, as three.js `Layers`. A camera draws
/// an object only when they share a layer; everything starts on layer 0.
public class Layers {
    /// The bit mask, one bit per layer.
    public int mask = 1;

    /// Puts the owner on this layer alone.
    ///
    /// #### Parameters
    ///
    /// - `layer`: 0 to 31
    public void set(int layer) {
        mask = 1 << layer;
    }

    /// Adds a layer.
    ///
    /// #### Parameters
    ///
    /// - `layer`: 0 to 31
    public void enable(int layer) {
        mask |= 1 << layer;
    }

    /// Adds every layer.
    public void enableAll() {
        mask = 0xffffffff;
    }

    /// Removes a layer.
    ///
    /// #### Parameters
    ///
    /// - `layer`: 0 to 31
    public void disable(int layer) {
        mask &= ~(1 << layer);
    }

    /// Removes every layer.
    public void disableAll() {
        mask = 0;
    }

    /// Flips a layer.
    ///
    /// #### Parameters
    ///
    /// - `layer`: 0 to 31
    public void toggle(int layer) {
        mask ^= 1 << layer;
    }

    /// Returns whether two sets of layers share one.
    ///
    /// #### Parameters
    ///
    /// - `other`: the other layers
    ///
    /// #### Returns
    ///
    /// true if any layer is in both
    public boolean test(Layers other) {
        return (mask & other.mask) != 0;
    }

    /// Returns whether a layer is enabled.
    ///
    /// #### Parameters
    ///
    /// - `layer`: 0 to 31
    ///
    /// #### Returns
    ///
    /// true if enabled
    public boolean isEnabled(int layer) {
        return (mask & (1 << layer)) != 0;
    }
}
