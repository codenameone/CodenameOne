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
package com.codename1.system;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.ui.Display;

/// The application window's screen brightness, and keeping the screen on.
///
/// The brightness applies to this application's window only and needs no
/// permission. Call `#reset()` to hand control back to the system setting.
///
/// ```java
/// if (ScreenBrightness.isSupported()) {
///     ScreenBrightness.set(1f);
/// }
/// ScreenBrightness.setKeepScreenOn(true);
/// ```
public final class ScreenBrightness {
    private static CodenameOneImplementation implInstance;

    /// Invoked internally from Display, this method is for internal use only
    ///
    /// #### Parameters
    ///
    /// - `impl`: implementation instance
    public static void setImplementation(CodenameOneImplementation impl) {
        implInstance = impl;
    }

    private ScreenBrightness() {
    }

    /// True when the port can change the window brightness.
    ///
    /// #### Returns
    ///
    /// true when `#set(float)` has an effect
    public static boolean isSupported() {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getDeviceServices().isScreenBrightnessSupported();
    }

    /// The window brightness from 0 to 1, or a negative value when the window
    /// follows the system brightness or the platform cannot tell.
    ///
    /// #### Returns
    ///
    /// the brightness or a negative value
    public static float get() {
        CodenameOneImplementation impl = implInstance;
        return impl == null ? -1f : impl.getFeaturePlatforms().getDeviceServices().getScreenBrightness();
    }

    /// Sets the window brightness.
    ///
    /// #### Parameters
    ///
    /// - `level`: the brightness from 0 to 1; it is clamped to that range
    ///
    /// #### Returns
    ///
    /// true when the platform applied it
    public static boolean set(float level) {
        CodenameOneImplementation impl = implInstance;
        if (impl == null) {
            return false;
        }
        float l = level < 0f ? 0f : (level > 1f ? 1f : level);
        return impl.getFeaturePlatforms().getDeviceServices().setScreenBrightness(l);
    }

    /// Returns the window to the system brightness.
    public static void reset() {
        CodenameOneImplementation impl = implInstance;
        if (impl != null) {
            impl.getFeaturePlatforms().getDeviceServices().setScreenBrightness(-1f);
        }
    }

    /// Keeps the screen on while the application is in the foreground. This
    /// is `Display#setScreenSaverEnabled(boolean)` under a clearer name.
    ///
    /// #### Parameters
    ///
    /// - `on`: true to keep the screen on
    public static void setKeepScreenOn(boolean on) {
        Display.getInstance().setScreenSaverEnabled(!on);
    }
}
