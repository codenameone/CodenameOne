/*
 * Copyright (c) 2012-2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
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
import com.codename1.impl.android.AndroidNativeUtil;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/// Android implementation of [WebAuthnNative]. The ceremonies run through a
/// [PasskeyBackend] over androidx.credentials' CredentialManager, which the
/// builder keeps (with the dependency) and registers from the generated stub
/// when the app references `com.codename1.io.webauthn`. Without it every
/// ceremony reports `NOT_IMPLEMENTED` and [#isSupported()] answers false.
///
/// [#createPasskey(String)] and [#getPasskey(String)] run on a worker thread
/// (WebAuthnClient spawns one), start the ceremony on the UI thread and block
/// until the backend reports.
public class WebAuthnNativeImpl implements WebAuthnNative {
    private static PasskeyBackend backend;

    public static void init() {
        WebAuthnClient.setProvider(new WebAuthnNativeImpl());
    }

    /// Installs the androidx.credentials backend. Called by the generated stub.
    ///
    /// #### Parameters
    ///
    /// - `b`: the backend, or null for none
    public static void setBackend(PasskeyBackend b) {
        backend = b;
    }

    public boolean isSupported() {
        return AndroidNativeUtil.getActivity() != null && backend != null;
    }

    public String createPasskey(String optionsJson) throws WebAuthnException {
        return runCredentialFlow(optionsJson, true);
    }

    public String getPasskey(String optionsJson) throws WebAuthnException {
        return runCredentialFlow(optionsJson, false);
    }

    private static String runCredentialFlow(final String optionsJson, final boolean create)
            throws WebAuthnException {
        final Activity activity = AndroidNativeUtil.getActivity();
        if (activity == null) {
            throw new WebAuthnException(WebAuthnException.NOT_IMPLEMENTED,
                    "No Activity available");
        }
        final PasskeyBackend b = backend;
        if (b == null) {
            throw new WebAuthnException(WebAuthnException.NOT_IMPLEMENTED,
                    "androidx.credentials is not bundled with this build");
        }
        if (optionsJson == null) {
            throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS,
                    "optionsJson must not be null");
        }
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<String> resultRef = new AtomicReference<String>();
        final AtomicReference<WebAuthnException> errorRef = new AtomicReference<WebAuthnException>();
        final PasskeyBackend.Result result = new PasskeyBackend.Result() {
            public void success(String json) {
                resultRef.set(json);
                latch.countDown();
            }

            public void failure(WebAuthnException err) {
                errorRef.set(err);
                latch.countDown();
            }
        };
        // We are on a worker (WebAuthnClient.create/get spawns a Thread), so
        // blocking on the latch is safe; the ceremony starts on the UI thread.
        activity.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    if (create) {
                        b.create(activity, optionsJson, result);
                    } else {
                        b.get(activity, optionsJson, result);
                    }
                } catch (RuntimeException t) {
                    result.failure(new WebAuthnException(WebAuthnException.TRANSPORT_ERROR,
                            "Native passkey flow failed: " + t.getMessage(), t));
                }
            }
        });
        try {
            latch.await();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new WebAuthnException(WebAuthnException.ABORTED,
                    "Passkey ceremony interrupted", ie);
        }
        if (errorRef.get() != null) {
            throw errorRef.get();
        }
        return resultRef.get();
    }
}
