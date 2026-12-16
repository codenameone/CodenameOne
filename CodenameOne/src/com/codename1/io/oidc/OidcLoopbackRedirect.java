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
package com.codename1.io.oidc;

import java.io.IOException;

/// Service-provider interface that [SystemBrowser] uses to sign in through the
/// user's own browser on a desktop, as command-line tools do: the app listens
/// on the loopback interface, opens the default browser at the authorization
/// URL, and the identity provider redirects the browser to
/// `http://127.0.0.1:<port>/<path>` (RFC 8252 section 7.3).
///
/// The JavaSE port (the simulator and desktop apps) registers one through
/// [SystemBrowser#setLoopbackProvider(OidcLoopbackRedirect)]. [OidcClient]
/// uses it when the application has set
/// [OidcClient#setLoopbackRedirectUri(String)].
public interface OidcLoopbackRedirect {

    /// `true` if this implementation can listen on the loopback interface
    /// and open a browser on the current machine.
    boolean isSupported();

    /// Starts listening on `127.0.0.1` for one request to `path`.
    ///
    /// #### Parameters
    ///
    /// - `host`: The host written in the redirect URI, `127.0.0.1` or
    ///   `localhost`. The listener binds `127.0.0.1` either way.
    ///
    /// - `port`: The port to listen on, or 0 for any free port.
    ///
    /// - `path`: The redirect URI's path, starting with `/`.
    ///
    /// #### Returns
    ///
    /// A listener whose [Listener#getRedirectUri()] names the port it bound.
    Listener listen(String host, int port, String path) throws IOException;

    /// One sign-in's listener.
    interface Listener {

        /// The redirect URI this listener answers, with the port it bound,
        /// for example `http://127.0.0.1:53817/oauth2redirect`.
        String getRedirectUri();

        /// Opens the default browser at `authUrl` and blocks until the
        /// browser is redirected to [#getRedirectUri()]. Answers that request
        /// with a page telling the user to return to the app.
        ///
        /// #### Returns
        ///
        /// The full redirect URL, including its query, or `null` if
        /// [#close()] was called or `timeoutMillis` passed first.
        String await(String authUrl, long timeoutMillis) throws IOException;

        /// Stops listening. Safe to call more than once, from any thread.
        void close();
    }
}
