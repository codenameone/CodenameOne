/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Codename One in the LICENSE file that accompanied this code.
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
package com.codename1.impl.android;

import android.app.Activity;
import com.codename1.util.SuccessCallback;

/// Native in-app review on Android. The Play flow itself lives in an optional
/// package the builder keeps only for an app that uses the app-review API, which
/// registers it here from the generated stub; without it, or without the Play
/// Store that serves the flow, the API reports no native support and the caller
/// falls back.
public final class AppReviewSupport {
    private static InAppReviewProvider provider;

    private AppReviewSupport() {
    }

    /// Installs the Play review flow. Called by the generated stub.
    ///
    /// #### Parameters
    ///
    /// - `p`: the provider, or null for none
    public static void setProvider(InAppReviewProvider p) {
        provider = p;
    }

    static boolean isSupported() {
        // The review flow is served by the Play Store app, which a de-Googled
        // device does not have; reporting support there only set up a request
        // that was certain to fail.
        return provider != null && GoogleServices.isPlayStoreInstalled(AndroidNativeUtil.getContext());
    }

    /// Requests the native review flow. Must be called on the Android UI thread.
    /// Any failure completes `done` with false so the caller can fall back.
    static void requestReview(Activity activity, SuccessCallback<Boolean> done) {
        InAppReviewProvider p = provider;
        if (p == null) {
            if (done != null) {
                done.onSucess(Boolean.FALSE);
            }
            return;
        }
        p.requestReview(activity, done);
    }
}
