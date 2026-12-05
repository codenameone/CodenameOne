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
package com.codename1.ui;

/// Styles the system bars: the status bar's icon style, color and
/// visibility, the Android navigation bar's color, and drawing behind both
/// bars (edge to edge).
///
/// Each call is a request. A platform that cannot honor one ignores it:
/// iOS has no status bar color of its own (the form's title area shows
/// through) and no navigation bar, and the simulator ignores all of them.
/// `#isSupported()` tells whether the port styles the bars at all.
///
/// ```java
/// SystemBars.setStatusBarStyle(SystemBars.STYLE_LIGHT_CONTENT);
/// SystemBars.setStatusBarColor(0xff1a237e);
/// SystemBars.setNavigationBarColor(0xff1a237e, true);
/// ```
public final class SystemBars {
    /// Let the platform choose the icon style from the theme.
    public static final int STYLE_DEFAULT = 0;
    /// Light icons, for a dark bar background.
    public static final int STYLE_LIGHT_CONTENT = 1;
    /// Dark icons, for a light bar background.
    public static final int STYLE_DARK_CONTENT = 2;

    private SystemBars() {
    }

    /// True when the port styles the system bars.
    ///
    /// #### Returns
    ///
    /// true when the calls in this class have an effect
    public static boolean isSupported() {
        return Display.impl != null && Display.impl.getFeaturePlatforms().getDeviceServices().isSystemBarsSupported();
    }

    /// Sets the status bar icon style.
    ///
    /// #### Parameters
    ///
    /// - `style`: `STYLE_DEFAULT`, `STYLE_LIGHT_CONTENT` or `STYLE_DARK_CONTENT`
    public static void setStatusBarStyle(int style) {
        if (style < STYLE_DEFAULT || style > STYLE_DARK_CONTENT) {
            throw new IllegalArgumentException("Not a status bar style: " + style);
        }
        if (Display.impl != null) {
            Display.impl.getFeaturePlatforms().getDeviceServices().setStatusBarStyle(style);
        }
    }

    /// Sets the status bar background color. Android only.
    ///
    /// #### Parameters
    ///
    /// - `argb`: the color, with alpha in the high byte
    public static void setStatusBarColor(int argb) {
        if (Display.impl != null) {
            Display.impl.getFeaturePlatforms().getDeviceServices().setStatusBarColor(argb);
        }
    }

    /// Sets the navigation bar background color and icon style. Android only.
    ///
    /// #### Parameters
    ///
    /// - `argb`: the color, with alpha in the high byte
    /// - `lightIcons`: true for light icons on a dark bar
    public static void setNavigationBarColor(int argb, boolean lightIcons) {
        if (Display.impl != null) {
            Display.impl.getFeaturePlatforms().getDeviceServices().setNavigationBarColor(argb, lightIcons);
        }
    }

    /// Hides or shows the status bar.
    ///
    /// #### Parameters
    ///
    /// - `hidden`: true to hide it
    public static void setStatusBarHidden(boolean hidden) {
        if (Display.impl != null) {
            Display.impl.getFeaturePlatforms().getDeviceServices().setStatusBarHidden(hidden);
        }
    }

    /// Lets the application draw behind the status and navigation bars.
    /// Use the safe area insets to keep content clear of them.
    ///
    /// #### Parameters
    ///
    /// - `edgeToEdge`: true to draw behind the bars
    public static void setEdgeToEdge(boolean edgeToEdge) {
        if (Display.impl != null) {
            Display.impl.getFeaturePlatforms().getDeviceServices().setEdgeToEdge(edgeToEdge);
        }
    }
}
