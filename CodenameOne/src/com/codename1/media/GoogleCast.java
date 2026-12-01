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

/// A Google Cast (Chromecast) session.
///
/// The API is in place for ports to implement. No port provides a Google
/// Cast session yet, so `#isSupported()` answers false everywhere and the
/// app should fall back to `Cast#getPlatform()`.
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
}
