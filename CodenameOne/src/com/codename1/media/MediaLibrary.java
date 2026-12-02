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
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.util.SuccessCallback;

/// Saves images and videos to the device photo gallery: Photos on iOS and the
/// shared media collection on Android.
///
/// Referencing this class makes the build declare what saving needs: the
/// `NSPhotoLibraryAddUsageDescription` Info.plist string on iOS, and on
/// Android `WRITE_EXTERNAL_STORAGE` for Android 9 and older only. Later
/// Android versions need no permission. The iOS prompt text can be replaced
/// with the `ios.NSPhotoLibraryAddUsageDescription` build hint.
///
/// The callback is called on the EDT with true when the system accepted the
/// file. In the simulator the file is copied into a `gallery` folder in the
/// app home directory.
///
/// ```java
/// String path = FileSystemStorage.getInstance().getAppHomePath() + "photo.jpg";
/// MediaLibrary.saveImage(path, "My App", new SuccessCallback<Boolean>() {
///     public void onSucess(Boolean saved) {
///         Log.p("Saved to the gallery: " + saved);
///     }
/// });
/// ```
public final class MediaLibrary {
    private static CodenameOneImplementation implInstance;

    /// Invoked internally from Display, this method is for internal use only
    ///
    /// #### Parameters
    ///
    /// - `impl`: implementation instance
    public static void setImplementation(CodenameOneImplementation impl) {
        implInstance = impl;
    }

    private MediaLibrary() {
    }

    /// True when this platform can save to a gallery.
    ///
    /// #### Returns
    ///
    /// true when saving is supported
    public static boolean isSupported() {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getDeviceServices().isMediaLibrarySupported();
    }

    /// Saves an image file to the gallery.
    ///
    /// #### Parameters
    ///
    /// - `path`: the `FileSystemStorage` path of a JPEG or PNG file
    ///
    /// - `album`: an album name, or null for the default location. Android
    ///   uses it as a folder under Pictures; iOS ignores it.
    ///
    /// - `callback`: receives true on success; may be null
    public static void saveImage(String path, String album, SuccessCallback<Boolean> callback) {
        save(path, album, false, callback);
    }

    /// Saves a video file to the gallery.
    ///
    /// #### Parameters
    ///
    /// - `path`: the `FileSystemStorage` path of an MP4 or MOV file
    ///
    /// - `album`: an album name, or null for the default location. Android
    ///   uses it as a folder under Movies; iOS ignores it.
    ///
    /// - `callback`: receives true on success; may be null
    public static void saveVideo(String path, String album, SuccessCallback<Boolean> callback) {
        save(path, album, true, callback);
    }

    private static void save(String path, String album, boolean video, SuccessCallback<Boolean> callback) {
        if (path == null) {
            throw new IllegalArgumentException("path is required");
        }
        SuccessCallback<Boolean> cb = callback == null ? new Ignore() : callback;
        CodenameOneImplementation impl = implInstance;
        if (impl == null || !impl.getFeaturePlatforms().getDeviceServices().isMediaLibrarySupported()) {
            CN.callSerially(new Deliver(cb, false));
            return;
        }
        impl.getFeaturePlatforms().getDeviceServices().saveToMediaLibrary(path, album, video, new EdtCallback(cb));
    }

    private static final class Ignore implements SuccessCallback<Boolean> {
        @Override
        public void onSucess(Boolean value) {
        }
    }

    private static final class EdtCallback implements SuccessCallback<Boolean> {
        private final SuccessCallback<Boolean> target;

        EdtCallback(SuccessCallback<Boolean> target) {
            this.target = target;
        }

        @Override
        public void onSucess(Boolean value) {
            CN.callSerially(new Deliver(target, value != null && value.booleanValue()));
        }
    }

    private static final class Deliver implements Runnable {
        private final SuccessCallback<Boolean> target;
        private final boolean value;

        Deliver(SuccessCallback<Boolean> target, boolean value) {
            this.target = target;
            this.value = value;
        }

        @Override
        public void run() {
            target.onSucess(Boolean.valueOf(value));
        }
    }
}
