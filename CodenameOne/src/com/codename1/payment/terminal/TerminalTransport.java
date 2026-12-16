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
package com.codename1.payment.terminal;

import java.util.Map;

/// How a network terminal reaches its provider: one HTTP exchange.
///
/// [HttpTerminalTransport] is the default and goes through Codename One's
/// network stack. Supply another to route requests through your own server
/// (so the credential never ships in the app), to add tracing, or to script
/// a test.
public interface TerminalTransport {
    /// Receives the outcome of one [#send].
    /// A callback that ignores the answer: for a request whose outcome some
    /// other request reports, such as a cancel.
    Callback IGNORE = new Callback() {
        @Override
        public void onResponse(int status, String body) {
        }

        @Override
        public void onError(Throwable error) {
        }
    };

    interface Callback {
        /// The server answered, with any status.
        ///
        /// #### Parameters
        ///
        /// - `status`: the HTTP status code
        ///
        /// - `body`: the response body as UTF-8, empty when there was none
        void onResponse(int status, String body);

        /// No answer: the connection failed or timed out.
        ///
        /// #### Parameters
        ///
        /// - `error`: what went wrong
        void onError(Throwable error);
    }

    /// Performs one request. Exactly one of the callback's methods must be
    /// called, on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `method`: `GET` or `POST`
    ///
    /// - `url`: the absolute URL
    ///
    /// - `headers`: request headers; may be empty, never null
    ///
    /// - `contentType`: the body's content type, or null for a bodiless request
    ///
    /// - `body`: the request body, or null
    ///
    /// - `callback`: receives the outcome
    void send(String method, String url, Map<String, String> headers,
            String contentType, String body, Callback callback);
}
