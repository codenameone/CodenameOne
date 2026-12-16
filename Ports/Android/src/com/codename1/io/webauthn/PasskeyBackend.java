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
package com.codename1.io.webauthn;

import android.app.Activity;
import android.view.View;

/// The passkey ceremonies over androidx.credentials, implemented by
/// `com.codename1.impl.android.credentials.CredentialManagerPasskeys`. The builder
/// keeps that package, with androidx.credentials, only for an app that uses
/// `com.codename1.io.webauthn`, and registers it from the generated stub
/// ([WebAuthnNativeImpl#setBackend(PasskeyBackend)]); the port itself never
/// names an androidx.credentials type.
public interface PasskeyBackend {

    /// The outcome of one ceremony.
    interface Result {
        /// The ceremony produced a response.
        ///
        /// #### Parameters
        ///
        /// - `json`: the WebAuthn response JSON, or null
        void success(String json);

        /// The ceremony failed.
        ///
        /// #### Parameters
        ///
        /// - `err`: why, with a WebAuthn error code
        void failure(WebAuthnException err);
    }

    /// Runs a registration ceremony. Called on the UI thread.
    ///
    /// #### Parameters
    ///
    /// - `activity`: the activity the system sheet is shown over
    /// - `optionsJson`: the WebAuthn creation options
    /// - `result`: receives the outcome, on any thread
    void create(Activity activity, String optionsJson, Result result);

    /// Runs an authentication ceremony. Called on the UI thread.
    ///
    /// #### Parameters
    ///
    /// - `activity`: the activity the system sheet is shown over
    /// - `optionsJson`: the WebAuthn request options
    /// - `result`: receives the outcome, on any thread
    void get(Activity activity, String optionsJson, Result result);

    /// Creates the restore key (Restore Credentials). Called on the UI thread.
    /// A device whose backup is not end-to-end encrypted gets a key that
    /// travels by device-to-device transfer only.
    ///
    /// #### Parameters
    ///
    /// - `activity`: the current activity
    /// - `optionsJson`: the WebAuthn creation options
    /// - `cloudBackup`: whether the key may travel through cloud backup
    /// - `result`: receives the registration response, on any thread
    void createRestore(Activity activity, String optionsJson, boolean cloudBackup, Result result);

    /// Signs the challenge with the restore key, without UI. Called on the UI
    /// thread.
    ///
    /// #### Parameters
    ///
    /// - `activity`: the current activity
    /// - `optionsJson`: the WebAuthn request options
    /// - `result`: receives the authentication response, or null when the
    ///   device has no restore key
    void getRestore(Activity activity, String optionsJson, Result result);

    /// Deletes the restore key, and nothing else of the app's Credential
    /// Manager state.
    /// Called on the UI thread.
    ///
    /// #### Parameters
    ///
    /// - `activity`: the current activity
    /// - `result`: receives null once cleared
    void clearRestore(Activity activity, Result result);

    /// Attaches a conditional (autofill) passkey request to `view`, so the
    /// keyboard's suggestions and the autofill dropdown offer the app's
    /// passkeys while it is focused (Android 15, API 35, and later; the
    /// androidx call does nothing below that). `result` receives the
    /// AuthenticationResponseJSON when the user picks one. Main thread only.
    void attachPending(View view, String optionsJson, Result result);

    /// Removes whatever request [#attachPending] put on `view`. Main thread only.
    void detachPending(View view);
}
