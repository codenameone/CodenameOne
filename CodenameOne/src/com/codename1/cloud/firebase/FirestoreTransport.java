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
package com.codename1.cloud.firebase;

import java.util.Map;

/// The HTTP seam under [Firestore] and the Firebase Remote Config provider.
///
/// [ConnectionRequestTransport] is the default. Tests and special network
/// stacks can supply their own.
public interface FirestoreTransport {

    /// Sends one request. The handler must be called exactly once, on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `method`: the HTTP method
    ///
    /// - `url`: the full URL
    ///
    /// - `headers`: request headers, may be empty
    ///
    /// - `body`: the request body, or null
    ///
    /// - `handler`: receives the result
    void send(String method, String url, Map<String, String> headers, String body, ResponseHandler handler);

    /// Receives the outcome of a request.
    interface ResponseHandler {
        /// Called once with the result.
        ///
        /// #### Parameters
        ///
        /// - `status`: the HTTP status, or 0 when the request never reached the server
        ///
        /// - `body`: the response body as text, never null
        ///
        /// - `headers`: the response headers this API reads (`X-HTTP-Session-Id`), may be empty
        void onResponse(int status, String body, Map<String, String> headers);
    }
}
