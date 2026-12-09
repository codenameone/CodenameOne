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
package com.codename1.payment.terminal.tap;

import com.codename1.util.AsyncResource;

/// Supplies Stripe Terminal connection tokens, which the Tap to Pay SDK asks
/// for whenever it needs to talk to Stripe.
///
/// A connection token is created by **your server** with its secret key
/// (`POST /v1/terminal/connection_tokens`) and handed to the app; the secret
/// key itself never reaches the device. Fetch a fresh token on every call --
/// the SDK caches what it needs and asks again when that expires.
///
/// ```java
/// ConnectionTokenProvider tokens = () -> {
///     AsyncResource<String> out = new AsyncResource<>();
///     Rest.post("https://example.com/terminal/token").fetchAsJsonMap(r -> {
///         if (r.getResponseCode() == 200) {
///             out.complete((String) r.getResponseData().get("secret"));
///         } else {
///             out.error(new IOException("token: HTTP " + r.getResponseCode()));
///         }
///     });
///     return out;
/// };
/// ```
public interface ConnectionTokenProvider {
    /// Fetches one connection token. Called on the EDT.
    ///
    /// #### Returns
    ///
    /// a resource completed with the token's `secret`, or with an error
    AsyncResource<String> fetchConnectionToken();
}
