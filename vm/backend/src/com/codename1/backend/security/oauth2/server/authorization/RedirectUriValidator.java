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
package com.codename1.backend.security.oauth2.server.authorization;

/// Decides whether an authorization request's `redirect_uri` may be used for a
/// client, in place of the built-in check -- what Spring Authorization Server's
/// authentication validator on the authorization code request is for.
///
/// The built-in check, [#DEFAULT], takes one of the client's registered
/// addresses as it is, or the same `http://127.0.0.1` or `http://[::1]` one on
/// any port (RFC 8252 section 7.3). It does not take `localhost`, as OAuth 2.1
/// advises and Spring's default does not either. A server whose native clients
/// register `http://localhost:PORT/...` -- several MCP clients do -- widens it:
///
/// ```java
/// as.redirectUriValidator((client, uri) -> RedirectUriValidator.DEFAULT.isAllowed(client, uri)
///         || sameExceptPort(client, uri, "http://localhost"));
/// ```
///
/// An address with a fragment is refused before a validator is asked, whatever
/// it says. The address the code is then sent to is the one the request named,
/// and the token request must name it again.
public interface RedirectUriValidator {
    /// The built-in check; see the interface description.
    RedirectUriValidator DEFAULT = new RedirectUriValidator() {
        @Override
        public boolean isAllowed(RegisteredClient client, String redirectUri) {
            return OAuth2AuthorizationServer.registered(client, redirectUri);
        }
    };

    /// Whether `redirectUri` may receive `client`'s authorization response.
    /// @param client the client the request names
    /// @param redirectUri the address the request names, without a fragment
    /// @return true to send the response there
    boolean isAllowed(RegisteredClient client, String redirectUri);
}
