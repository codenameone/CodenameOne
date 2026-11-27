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
package com.codenameone.office.server;

import com.codename1.appkit.server.security.AccountSecurity;
import com.codename1.backend.HttpServer;
import com.codename1.backend.security.Authentication;
import com.codename1.backend.security.HttpSessionRequestCache;
import com.codename1.backend.security.SecurityFilter;

import java.io.IOException;
import java.util.Base64;

/// Brings a SAML sign-in back to the request it was started for.
///
/// The app signs in by sending the browser to `/oauth2/authorize`, which
/// sends a stranger to `/login` and keeps the request in the session. A
/// password or an OpenID Connect provider returns to the same site in a way
/// that carries the session cookie, so the session still has it. A SAML
/// identity provider answers with a POST from its own site, and the
/// `SameSite=Lax` session cookie does not travel with that: the sign-in
/// succeeds in a fresh session that knows of no request, and ended on `/`.
///
/// So the request goes in a cookie of its own while the session can still be
/// read -- when the browser asks to start the SAML sign-in -- one that is
/// `SameSite=None` like the runtime's own SAML cookie, and is read back when
/// the provider's answer is accepted. It is not signed: only a path to
/// `/oauth2/authorize` is ever followed, and that endpoint checks the client,
/// its redirect address and PKCE itself, so a planted value could only start
/// another sign-in of the same person. The `__Host-` prefix keeps any
/// other host from setting it.
final class SamlReturn {
    static final String COOKIE = "__Host-office_saml_return";
    private static final String AUTHORIZE = "/oauth2/authorize?";
    private static final int SECONDS = 600;

    private SamlReturn() {
    }

    /// Whether `target` is a request this server may send a browser back to.
    static boolean followable(String target) {
        if (target == null || !target.startsWith(AUTHORIZE) || target.indexOf("//") >= 0) {
            return false;
        }
        for (int iter = 0; iter < target.length(); iter++) {
            char c = target.charAt(iter);
            if (c < 0x21 || c > 0x7e || c == '\\') {
                return false;
            }
        }
        return true;
    }

    static String encode(String target) throws IOException {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(target.getBytes("UTF-8"));
    }

    /// The followable request the cookie names, or null.
    static String read(HttpServer.Request request) {
        String value = request.getCookie(COOKIE);
        if (value == null || value.length() == 0) {
            return null;
        }
        try {
            String target = new String(Base64.getUrlDecoder().decode(value), "UTF-8");
            return followable(target) ? target : null;
        } catch (IllegalArgumentException | IOException err) {
            return null;
        }
    }

    /// Ahead of `{authenticate}/{registrationId}`: when the session holds an
    /// authorization request the cookie does not name yet, the browser is
    /// sent to the same address again with the cookie set. The runtime's own
    /// answer there sets a cookie of its own, and a response carries one
    /// value per header name, so the two cannot share a response.
    static SecurityFilter remember(final String authenticatePrefix) {
        return (request, chain) -> {
            String path = request.getTarget();
            if (!"GET".equals(request.getMethod()) || path == null
                    || !path.startsWith(authenticatePrefix + "/")) {
                return chain.doFilter(request);
            }
            String saved = new HttpSessionRequestCache().getRequest(request);
            if (!followable(saved) || saved.equals(read(request))) {
                return chain.doFilter(request);
            }
            return new HttpServer.Response(302, "text/plain", new byte[0])
                    .header("Location", path)
                    .header("Cache-Control", "no-store")
                    .header("Set-Cookie", COOKIE + "=" + encode(saved) + "; Path=/; Max-Age="
                            + SECONDS + "; Secure; HttpOnly; SameSite=None");
        };
    }

    /// The browser goes back to the request the cookie names, and the cookie
    /// is cleared; without one, as the kit's sign-in form answers.
    static HttpServer.Response resume(HttpServer.Request request, Authentication authentication)
            throws IOException {
        String target = read(request);
        if (target == null) {
            return AccountSecurity.passwordSignedIn(request, authentication);
        }
        return new HttpServer.Response(302, "text/plain", new byte[0])
                .header("Location", target)
                .header("Cache-Control", "no-store")
                .header("Set-Cookie", COOKIE + "=; Path=/; Max-Age=0; Secure; HttpOnly; "
                        + "SameSite=None");
    }
}
