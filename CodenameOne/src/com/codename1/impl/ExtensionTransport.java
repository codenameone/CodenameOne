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
package com.codename1.impl;

/// The channel between `com.codename1.extension` and the browser extension host. A port that can
/// run inside, or next to, a browser extension installs one; without it the whole extension API
/// is an inert no-op. Internal: application code uses `com.codename1.extension` instead.
///
/// Everything is one call, an operation name and a JSON body, answered with a JSON string or
/// null. The host defines the operations:
///
/// - `context` answers where this code runs: `background`, `popup`, `options`, `sidepanel`,
///   `app` (a web application tab paired with the extension), or null outside any extension.
/// - `api` runs one browser API call, `{"method": ..., ...}`, and answers its JSON result.
/// - `next` waits for the next browser event and answers it.
/// - `probe`, `post` are the web application's operations: the extension version, and a message
///   to the extension.
///
/// Calls block the calling thread until the host answers. On the JavaScript port that suspends
/// only the calling Java thread, never the browser.
public abstract class ExtensionTransport {
    private static ExtensionTransport current;

    /// Installs the transport. Called by the port before application code runs.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport, or null to remove it
    public static synchronized void install(ExtensionTransport transport) {
        current = transport;
    }

    /// Returns the installed transport.
    ///
    /// #### Returns
    ///
    /// the transport, or null when the platform has none
    public static synchronized ExtensionTransport get() {
        return current;
    }

    /// Performs one host operation.
    ///
    /// #### Parameters
    ///
    /// - `op`: the operation name
    /// - `body`: its JSON argument, or null
    ///
    /// #### Returns
    ///
    /// the host's answer, or null
    public abstract String call(String op, String body);
}
