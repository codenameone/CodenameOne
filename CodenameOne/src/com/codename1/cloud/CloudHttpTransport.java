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
package com.codename1.cloud;

import java.util.Map;

/// A binary HTTP transport for the REST clients in `com.codename1.cloud`:
/// Firebase Storage, Supabase and the Places providers.
///
/// The default is `ConnectionRequestHttpTransport`. Tests install a fake
/// that answers requests synchronously from a queue.
public interface CloudHttpTransport {

    /// Sends one request.
    ///
    /// #### Parameters
    ///
    /// - `method`: the HTTP method, `GET`, `POST`, `PATCH` or `DELETE`
    ///
    /// - `url`: the full URL, query string included
    ///
    /// - `headers`: request headers, may be null
    ///
    /// - `body`: the request body, or null for none
    ///
    /// - `handler`: receives the response on the EDT. Status 0 means a network failure.
    void send(String method, String url, Map<String, String> headers, byte[] body, Handler handler);

    /// Receives the response of a request.
    interface Handler {
        /// Called once per request on the EDT.
        ///
        /// #### Parameters
        ///
        /// - `status`: the HTTP status, or 0 when the request failed before a response
        ///
        /// - `body`: the response body, never null
        ///
        /// - `headers`: the response headers, keyed by lower case name
        void onResponse(int status, byte[] body, Map<String, String> headers);
    }
}
