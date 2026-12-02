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
package com.codename1.media;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.ui.Display;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.List;

/// Picture in picture: shrinks the app into a floating window while video
/// keeps playing, so the user can work in another app.
///
/// Supported on Android 8 and later, where the whole app window becomes the
/// floating window. Hide controls and other chrome while `#isActive()` is
/// true, leaving only the video. Referencing this class makes the Android
/// build declare `supportsPictureInPicture` on the main activity. iOS and the
/// simulator report `#isSupported()` as false.
///
/// ```java
/// if (PictureInPicture.isSupported()) {
///     PictureInPicture.addListener(new SuccessCallback<Boolean>() {
///         public void onSucess(Boolean active) {
///             Log.p("Picture in picture: " + active);
///         }
///     });
///     PictureInPicture.enter(16, 9);
/// }
/// ```
public final class PictureInPicture {
    private static CodenameOneImplementation implInstance;

    /// Invoked internally from Display, this method is for internal use only
    ///
    /// #### Parameters
    ///
    /// - `impl`: implementation instance
    public static void setImplementation(CodenameOneImplementation impl) {
        implInstance = impl;
    }

    private static final List<SuccessCallback<Boolean>> LISTENERS = new ArrayList<SuccessCallback<Boolean>>();
    private static final Relay RELAY = new Relay();

    private PictureInPicture() {
    }

    /// True when the app can enter picture in picture.
    ///
    /// #### Returns
    ///
    /// true when supported
    public static boolean isSupported() {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getDeviceServices().isPictureInPictureSupported();
    }

    /// Asks the system to enter picture in picture with the given aspect
    /// ratio, for example 16 by 9.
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
    public static boolean enter(int aspectWidth, int aspectHeight) {
        if (aspectWidth <= 0 || aspectHeight <= 0) {
            throw new IllegalArgumentException("Aspect ratio must be positive");
        }
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getDeviceServices().isPictureInPictureSupported()
                && impl.getFeaturePlatforms().getDeviceServices().enterPictureInPicture(aspectWidth, aspectHeight);
    }

    /// True while the app is shown as a picture in picture window.
    ///
    /// #### Returns
    ///
    /// true while active
    public static boolean isActive() {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getDeviceServices().isInPictureInPicture();
    }

    /// Adds a listener told, on the EDT, when the app enters or leaves
    /// picture in picture.
    ///
    /// #### Parameters
    ///
    /// - `listener`: receives true on entering and false on leaving
    public static void addListener(SuccessCallback<Boolean> listener) {
        if (listener == null || LISTENERS.contains(listener)) {
            return;
        }
        LISTENERS.add(listener);
        if (LISTENERS.size() == 1) {
            CodenameOneImplementation impl = implInstance;
            if (impl != null) {
                impl.getFeaturePlatforms().getDeviceServices().setPictureInPictureListener(RELAY);
            }
        }
    }

    /// Removes a listener added with `#addListener(SuccessCallback)`.
    ///
    /// #### Parameters
    ///
    /// - `listener`: the listener to remove
    public static void removeListener(SuccessCallback<Boolean> listener) {
        if (LISTENERS.remove(listener) && LISTENERS.isEmpty()) {
            CodenameOneImplementation impl = implInstance;
            if (impl != null) {
                impl.getFeaturePlatforms().getDeviceServices().setPictureInPictureListener(null);
            }
        }
    }

    /// The one listener the port holds; it fans out to every added listener.
    private static final class Relay implements SuccessCallback<Boolean> {
        @Override
        public void onSucess(Boolean active) {
            Object[] all = LISTENERS.toArray();
            for (Object l : all) {
                if (l instanceof SuccessCallback) {
                    ((SuccessCallback<Boolean>) l).onSucess(active);
                }
            }
        }
    }
}
