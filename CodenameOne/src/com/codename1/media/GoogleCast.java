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

import com.codename1.ui.CN;
import com.codename1.util.SuccessCallback;

/// A Google Cast (Chromecast) session.
///
/// On Android the build registers a Google Cast provider when the app
/// references this class, and adds the Cast framework dependency for it.
/// Elsewhere no provider is registered, so `#isSupported()` answers false
/// and the app should fall back to `Cast#getPlatform()`.
///
/// ```java
/// final Cast cast = GoogleCast.getInstance();
/// cast.addStateListener(new SuccessCallback<Integer>() {
///     public void onSucess(Integer state) {
///         if (state.intValue() == Cast.STATE_CONNECTED) {
///             cast.load("https://example.com/movie.mp4", "video/mp4", "Movie", null, null, 0);
///         }
///     }
/// });
/// cast.showRoutePicker();
/// ```
public final class GoogleCast extends Cast {
    private static final GoogleCast INSTANCE = new GoogleCast();
    private Provider provider;

    private GoogleCast() {
        super(KIND_GOOGLE_CAST);
    }

    /// The Google Cast session controller.
    ///
    /// #### Returns
    ///
    /// the shared instance
    public static GoogleCast getInstance() {
        return INSTANCE;
    }

    /// A platform Google Cast implementation. The Android build registers
    /// one; applications do not normally implement this.
    public interface Provider {
        /// Installs the listener the provider reports session states to,
        /// from any thread, as `Cast.STATE_*` values.
        ///
        /// #### Parameters
        ///
        /// - `listener`: receives state changes
        void setStateListener(SuccessCallback<Integer> listener);

        /// Shows a device chooser and connects to the chosen device.
        ///
        /// #### Returns
        ///
        /// true when the chooser was shown
        boolean showRoutePicker();

        /// #### Returns
        ///
        /// true while connected to a receiver
        boolean isSessionActive();

        /// Loads media on the receiver.
        ///
        /// #### Parameters
        ///
        /// - `url`: the media URL
        /// - `contentType`: the MIME type, or null
        /// - `title`: the title, or null
        /// - `subtitle`: the subtitle, or null
        /// - `imageUrl`: an artwork URL, or null
        /// - `startMillis`: the start position
        ///
        /// #### Returns
        ///
        /// true when the request was sent
        boolean load(String url, String contentType, String title, String subtitle,
                String imageUrl, long startMillis);

        /// #### Returns
        ///
        /// true when the request was sent
        boolean play();

        /// #### Returns
        ///
        /// true when the request was sent
        boolean pause();

        /// Seeks the receiver.
        ///
        /// #### Parameters
        ///
        /// - `millis`: the position
        ///
        /// #### Returns
        ///
        /// true when the request was sent
        boolean seek(long millis);

        /// Stops playback and ends the session.
        ///
        /// #### Returns
        ///
        /// true when the request was sent
        boolean stop();
    }

    /// Registers the platform provider. Internal: for ports and generated code,
    /// which inject the platform implementation here; applications do not call it.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the provider, or null to remove it
    public static void setProvider(Provider provider) {
        INSTANCE.provider = provider;
        if (provider != null) {
            provider.setStateListener(new EdtRelay(INSTANCE));
        }
    }

    @Override
    public boolean isSupported() {
        return provider != null || super.isSupported();
    }

    @Override
    public boolean showRoutePicker() {
        Provider p = provider;
        return p != null ? p.showRoutePicker() : super.showRoutePicker();
    }

    @Override
    public boolean isSessionActive() {
        Provider p = provider;
        return p != null ? p.isSessionActive() : super.isSessionActive();
    }

    @Override
    public boolean load(String url, String contentType, String title, String subtitle,
            String imageUrl, long startMillis) {
        Provider p = provider;
        if (p == null) {
            return super.load(url, contentType, title, subtitle, imageUrl, startMillis);
        }
        if (url == null) {
            throw new IllegalArgumentException("url is required");
        }
        return p.load(url, contentType, title, subtitle, imageUrl, startMillis);
    }

    @Override
    public boolean play() {
        Provider p = provider;
        return p != null ? p.play() : super.play();
    }

    @Override
    public boolean pause() {
        Provider p = provider;
        return p != null ? p.pause() : super.pause();
    }

    @Override
    public boolean seek(long millis) {
        Provider p = provider;
        return p != null ? p.seek(millis) : super.seek(millis);
    }

    @Override
    public boolean stop() {
        Provider p = provider;
        return p != null ? p.stop() : super.stop();
    }

    private static final class EdtRelay implements SuccessCallback<Integer> {
        private final GoogleCast cast;

        EdtRelay(GoogleCast cast) {
            this.cast = cast;
        }

        @Override
        public void onSucess(Integer value) {
            final int s = value == null ? STATE_NO_SESSION : value.intValue();
            CN.callSerially(new Fire(cast, s));
        }
    }

    private static final class Fire implements Runnable {
        private final GoogleCast cast;
        private final int state;

        Fire(GoogleCast cast, int state) {
            this.cast = cast;
            this.state = state;
        }

        @Override
        public void run() {
            cast.fireState(state);
        }
    }
}
