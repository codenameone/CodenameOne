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
package com.codename1.ui.plaf;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.ui.Display;

/// The system's dynamic color palette: Material You on Android 12 and newer,
/// the accent color on platforms that have one. On every other platform the
/// methods answer null or the fallback, so an application can keep its own
/// brand colors there.
///
/// The palette is a list of RGB values without alpha, indexed by the
/// constants of this class.
///
/// ```java
/// int accent = DynamicColors.getColor(DynamicColors.ACCENT, 0x3f51b5);
/// Label title = new Label("Hello");
/// title.getAllStyles().setFgColor(accent);
/// ```
public final class DynamicColors {
    private static CodenameOneImplementation implInstance;

    /// Invoked internally from Display, this method is for internal use only
    ///
    /// #### Parameters
    ///
    /// - `impl`: implementation instance
    public static void setImplementation(CodenameOneImplementation impl) {
        implInstance = impl;
    }

    /// The primary accent color.
    public static final int ACCENT = 0;
    /// A light tone of the accent, for containers.
    public static final int ACCENT_CONTAINER = 1;
    /// A dark tone of the accent, for text on `ACCENT_CONTAINER`.
    public static final int ON_ACCENT_CONTAINER = 2;
    /// The secondary accent color.
    public static final int SECONDARY = 3;
    /// The tertiary accent color.
    public static final int TERTIARY = 4;
    /// A light neutral, for backgrounds.
    public static final int NEUTRAL_LIGHT = 5;
    /// A dark neutral, for dark mode backgrounds.
    public static final int NEUTRAL_DARK = 6;
    /// The number of palette entries.
    public static final int COUNT = 7;

    private DynamicColors() {
    }

    /// True when the platform supplies a dynamic palette.
    ///
    /// #### Returns
    ///
    /// true when `#getPalette()` answers non-null
    public static boolean isSupported() {
        return getPalette() != null;
    }

    /// The palette, indexed by the constants of this class, or null when the
    /// platform has none. Entries a platform lacks repeat the accent.
    ///
    /// #### Returns
    ///
    /// a new array of `COUNT` RGB values, or null
    public static int[] getPalette() {
        CodenameOneImplementation impl = implInstance;
        if (impl == null) {
            return null;
        }
        int[] p = impl.getFeaturePlatforms().getDeviceServices().getDynamicColors();
        if (p == null || p.length == 0) {
            return null;
        }
        int[] out = new int[COUNT];
        for (int i = 0; i < COUNT; i++) {
            out[i] = (i < p.length ? p[i] : p[0]) & 0xffffff;
        }
        return out;
    }

    /// One palette entry, or the fallback when the platform has no palette.
    ///
    /// #### Parameters
    ///
    /// - `index`: one of the constants of this class
    /// - `fallback`: the RGB value to answer without a palette
    ///
    /// #### Returns
    ///
    /// the RGB value
    public static int getColor(int index, int fallback) {
        if (index < 0 || index >= COUNT) {
            throw new IllegalArgumentException("Not a palette index: " + index);
        }
        int[] p = getPalette();
        return p == null ? fallback : p[index];
    }
}
