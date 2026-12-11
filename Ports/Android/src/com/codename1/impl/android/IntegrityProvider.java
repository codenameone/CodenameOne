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
package com.codename1.impl.android;

import android.content.Context;

/// The Play Integrity calls the port needs, implemented by
/// `com.codename1.impl.android.integrity.PlayIntegrityProvider`. That package
/// compiles only against the Play Integrity SDK, which the builder adds with the
/// `android.playIntegrity` hint; it deletes the package otherwise and the
/// generated stub registers the provider when it is kept
/// ([GoogleServices#setIntegrityProvider(IntegrityProvider)]). The port itself
/// never names a Play Integrity type, so it builds and runs the same for every
/// store.
///
/// Callbacks arrive on the thread the Play SDK completes its task on, the main
/// thread.
public interface IntegrityProvider {

    /// The outcome of one asynchronous call.
    interface Callback<T> {
        /// The call succeeded.
        ///
        /// #### Parameters
        ///
        /// - `value`: its result
        void success(T value);

        /// The call failed.
        ///
        /// #### Parameters
        ///
        /// - `err`: why
        void failure(Throwable err);
    }

    /// Requests a classic integrity token.
    ///
    /// #### Parameters
    ///
    /// - `context`: any context of the application
    /// - `nonce`: the request nonce
    /// - `cb`: receives the token
    void requestToken(Context context, String nonce, Callback<String> cb);

    /// Prepares a Standard request token provider.
    ///
    /// #### Parameters
    ///
    /// - `context`: any context of the application
    /// - `cloudProjectNumber`: the linked Google Cloud project
    /// - `cb`: receives the opaque provider later handed to
    ///   [#requestStandardToken(Object, String, Callback)]
    void prepareStandard(Context context, long cloudProjectNumber, Callback<Object> cb);

    /// Requests a Standard integrity token from a prepared provider.
    ///
    /// #### Parameters
    ///
    /// - `provider`: what [#prepareStandard(Context, long, Callback)] produced
    /// - `requestHash`: the request hash
    /// - `cb`: receives the token
    void requestStandardToken(Object provider, String requestHash, Callback<String> cb);

    /// Whether a failure says the prepared provider expired and must be prepared
    /// again.
    ///
    /// #### Parameters
    ///
    /// - `err`: a failure a Standard request reported
    ///
    /// #### Returns
    ///
    /// true when preparing again and retrying can succeed
    boolean isProviderInvalid(Throwable err);
}
