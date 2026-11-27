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
package com.codenameone.office.ui;

import com.codename1.io.Preferences;
import com.codename1.ui.CN;
import com.codename1.ui.Component;

/// The look: light, dark or the system's, and inverted editing, which shows the page,
/// sheet, slide or canvas being edited with its colours inverted and hues kept, so a
/// white page reads as dark without changing a single colour in the file.
public final class Appearance {
    /// Follow the operating system.
    public static final int SYSTEM = 0;
    /// Always light.
    public static final int LIGHT = 1;
    /// Always dark.
    public static final int DARK = 2;

    private static final String MODE_KEY = "office.appearance";
    private static final String INVERT_KEY = "office.invertEditing";

    /// invert(1) followed by hue-rotate(180deg), as a CSS filter matrix: each row is
    /// the negated hue rotation with an offset of 1. Hue rotation by 180 degrees maps
    /// the inverted colour back to its original hue, so red text stays red while a
    /// white page turns black.
    private static final float[] INVERT = {
        0.574f, -1.430f, -0.144f, 0, 1,
        -0.426f, -0.430f, -0.144f, 0, 1,
        -0.426f, -1.430f, 0.856f, 0, 1,
        0, 0, 0, 1, 0
    };

    private Appearance() {
    }

    /// The chosen mode.
    ///
    /// #### Returns
    ///
    /// `SYSTEM`, `LIGHT` or `DARK`
    public static int getMode() {
        return Preferences.get(MODE_KEY, SYSTEM);
    }

    /// Chooses and applies a mode.
    ///
    /// #### Parameters
    ///
    /// - `mode`: `SYSTEM`, `LIGHT` or `DARK`
    public static void setMode(int mode) {
        Preferences.set(MODE_KEY, mode);
        apply();
    }

    /// Applies the stored mode to the display.
    public static void apply() {
        int mode = getMode();
        CN.setDarkMode(mode == SYSTEM ? null : Boolean.valueOf(mode == DARK));
    }

    /// Whether editing surfaces are shown inverted.
    ///
    /// #### Returns
    ///
    /// true when inverted
    public static boolean isInvertEditing() {
        return Preferences.get(INVERT_KEY, false);
    }

    /// Turns inverted editing on or off; call `decorate` on open editors afterwards.
    ///
    /// #### Parameters
    ///
    /// - `invert`: true to invert
    public static void setInvertEditing(boolean invert) {
        Preferences.set(INVERT_KEY, invert);
    }

    /// The matrix inverted editing paints with.
    ///
    /// #### Returns
    ///
    /// a copy of the 4x5 row-major matrix
    public static float[] invertMatrix() {
        float[] m = new float[INVERT.length];
        System.arraycopy(INVERT, 0, m, 0, m.length);
        return m;
    }

    /// Applies or removes the inversion on an editing surface.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the surface
    public static void decorate(Component editor) {
        float[] m = isInvertEditing() ? invertMatrix() : null;
        editor.getUnselectedStyle().setFilterColorMatrix(m);
        editor.getSelectedStyle().setFilterColorMatrix(m);
        editor.getPressedStyle().setFilterColorMatrix(m);
        editor.repaint();
    }
}
