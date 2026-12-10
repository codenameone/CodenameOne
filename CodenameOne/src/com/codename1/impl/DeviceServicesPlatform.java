/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.impl;

import com.codename1.ui.Display;
import com.codename1.util.SuccessCallback;

/// Device services behind `com.codename1.ui.Haptics`, `SystemBars`,
/// `com.codename1.system.Battery`, `ScreenBrightness`, `Permissions`,
/// `com.codename1.media.MediaLibrary`, `PictureInPicture` and
/// `com.codename1.ui.plaf.DynamicColors`.
///
/// A port returns its own subclass from the matching `create...Platform()`
/// method of `CodenameOneImplementation`; every default here answers "not
/// supported" so a port that does not override them degrades gracefully.
public class DeviceServicesPlatform {
    // ---- Device services: com.codename1.ui.Haptics, SystemBars,
    // com.codename1.system.Battery, ScreenBrightness, Permissions and
    // com.codename1.ui.plaf.DynamicColors. Every default answers "not
    // supported" so a port that does not override them degrades gracefully.
    /// True when the port plays typed haptic feedback through
    /// `#hapticFeedback(int)`. The default answers false, and
    /// `com.codename1.ui.Haptics` then falls back to `#vibrate(int)`.
    ///
    /// #### Returns
    ///
    /// true when typed haptics are available
    public boolean isHapticsSupported() {
        return false;
    }

    /// Plays one typed haptic, one of the `com.codename1.ui.Haptics` type
    /// constants. Only called when `#isHapticsSupported()` answers true.
    ///
    /// #### Parameters
    ///
    /// - `type`: the haptic type constant
    public void hapticFeedback(int type) {
    }

    /// True when the port can style the system bars.
    ///
    /// #### Returns
    ///
    /// true when `com.codename1.ui.SystemBars` has an effect
    public boolean isSystemBarsSupported() {
        return false;
    }

    /// Sets the status bar icon style, one of the `com.codename1.ui.SystemBars`
    /// style constants.
    ///
    /// #### Parameters
    ///
    /// - `style`: the style constant
    public void setStatusBarStyle(int style) {
    }

    /// Sets the status bar background color where the platform allows it.
    ///
    /// #### Parameters
    ///
    /// - `argb`: the color with alpha
    public void setStatusBarColor(int argb) {
    }

    /// Sets the navigation bar background color where the platform has one.
    ///
    /// #### Parameters
    ///
    /// - `argb`: the color with alpha
    /// - `lightIcons`: true for light icons on a dark bar
    public void setNavigationBarColor(int argb, boolean lightIcons) {
    }

    /// Hides or shows the status bar.
    ///
    /// #### Parameters
    ///
    /// - `hidden`: true to hide it
    public void setStatusBarHidden(boolean hidden) {
    }

    /// Lets the application draw behind the system bars.
    ///
    /// #### Parameters
    ///
    /// - `edgeToEdge`: true to draw behind the bars
    public void setEdgeToEdge(boolean edgeToEdge) {
    }

    /// True when the port can set the application window brightness.
    ///
    /// #### Returns
    ///
    /// true when `#setScreenBrightness(float)` has an effect
    public boolean isScreenBrightnessSupported() {
        return false;
    }

    /// The application window brightness from 0 to 1, or a negative value
    /// when the window follows the system brightness or the port cannot tell.
    ///
    /// #### Returns
    ///
    /// the brightness or a negative value
    public float getScreenBrightness() {
        return -1f;
    }

    /// Sets the application window brightness. A negative value returns
    /// control to the system.
    ///
    /// #### Parameters
    ///
    /// - `level`: the brightness from 0 to 1, or negative to reset
    ///
    /// #### Returns
    ///
    /// true when the port applied it
    public boolean setScreenBrightness(float level) {
        return false;
    }

    /// The battery charge from 0 to 100, or -1 when unknown.
    ///
    /// #### Returns
    ///
    /// the charge percentage or -1
    public int getBatteryLevel() {
        return -1;
    }

    /// The battery state, one of the `com.codename1.system.Battery` state
    /// constants.
    ///
    /// #### Returns
    ///
    /// the state constant, 0 when unknown
    public int getBatteryState() {
        return 0;
    }

    /// True when the device runs in a low power or battery saver mode.
    ///
    /// #### Returns
    ///
    /// true in low power mode
    public boolean isLowPowerMode() {
        return false;
    }

    /// True when files can be saved to the device gallery
    /// (`com.codename1.media.MediaLibrary`).
    ///
    /// #### Returns
    ///
    /// false by default
    public boolean isMediaLibrarySupported() {
        return false;
    }

    /// Saves a file to the device gallery. Called only when
    /// `#isMediaLibrarySupported()` answers true. The callback may be called
    /// on any thread.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file system storage path of the file
    ///
    /// - `album`: an album or folder name, or null
    ///
    /// - `video`: true for a video, false for an image
    ///
    /// - `callback`: receives true on success
    public void saveToMediaLibrary(String path, String album, boolean video, SuccessCallback<Boolean> callback) {
        callback.onSucess(Boolean.FALSE);
    }

    private SuccessCallback<Boolean> pictureInPictureListener;

    /// True when the app can enter picture in picture.
    ///
    /// #### Returns
    ///
    /// false by default
    public boolean isPictureInPictureSupported() {
        return false;
    }

    /// Enters picture in picture with the given aspect ratio.
    ///
    /// #### Parameters
    ///
    /// - `aspectWidth`: the width part of the aspect ratio
    ///
    /// - `aspectHeight`: the height part of the aspect ratio
    ///
    /// #### Returns
    ///
    /// true when the request was accepted
    public boolean enterPictureInPicture(int aspectWidth, int aspectHeight) {
        return false;
    }

    /// True while the app is shown in picture in picture.
    ///
    /// #### Returns
    ///
    /// false by default
    public boolean isInPictureInPicture() {
        return false;
    }

    /// Sets the listener told about picture in picture changes.
    ///
    /// #### Parameters
    ///
    /// - `listener`: the listener, or null
    public void setPictureInPictureListener(SuccessCallback<Boolean> listener) {
        pictureInPictureListener = listener;
    }

    /// Ports call this when the app enters or leaves picture in picture. The
    /// listener is called on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `active`: true when entering
    public void firePictureInPictureChanged(final boolean active) {
        final SuccessCallback<Boolean> l = pictureInPictureListener;
        if (l != null) {
            Display.getInstance().callSerially(new PipNotify(l, active));
        }
    }

    private static final class PipNotify implements Runnable {
        private final SuccessCallback<Boolean> listener;
        private final boolean active;

        PipNotify(SuccessCallback<Boolean> listener, boolean active) {
            this.listener = listener;
            this.active = active;
        }
        @Override
        public void run() {
            listener.onSucess(Boolean.valueOf(active));
        }
    }
    /// The system's dynamic palette as RGB values, in the order of the
    /// `com.codename1.ui.plaf.DynamicColors` index constants, or null when the
    /// platform has none.
    ///
    /// #### Returns
    ///
    /// the palette or null
    public int[] getDynamicColors() {
        return null;
    }

    /// The status of a runtime permission, one of the
    /// `com.codename1.system.Permissions` status constants.
    ///
    /// #### Parameters
    ///
    /// - `permission`: a `com.codename1.system.Permissions` permission name
    ///
    /// #### Returns
    ///
    /// the status constant
    public int checkPermission(String permission) {
        return 0;
    }

    /// Asks the user for a runtime permission and blocks until they answer.
    /// It never declares the permission: a permission no feature declared
    /// answers denied.
    ///
    /// #### Parameters
    ///
    /// - `permission`: a `com.codename1.system.Permissions` permission name
    /// - `reason`: the explanation shown when the platform asks for one
    ///
    /// #### Returns
    ///
    /// the status constant after the request
    public int requestPermission(String permission, String reason) {
        return checkPermission(permission);
    }

    /// Plays a vibration pattern for `com.codename1.ui.Haptics#pattern(long[])`.
    ///
    /// #### Parameters
    ///
    /// - `timings`: alternating off and on durations in milliseconds,
    ///   starting with an off duration
    public void hapticPattern(long[] timings) {
        for (int i = 1; i < timings.length; i += 2) {
            if (timings[i] > 0) {
                Display.getInstance().vibrate((int) timings[i]);
                return;
            }
        }
    }
}
