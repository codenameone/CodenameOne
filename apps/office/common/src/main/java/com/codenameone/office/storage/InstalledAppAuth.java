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
package com.codenameone.office.storage;


import com.codename1.io.JSONParser;
import com.codename1.io.Util;
import com.codename1.io.oidc.PkceChallenge;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/// OAuth 2.0 for installed applications (RFC 8252) with PKCE (RFC 7636), run entirely
/// on the user's machine. Nothing here talks to an Office server: the authorization
/// page opens in the system browser, the redirect comes back to the device (a loopback
/// port on a desktop, the app's own scheme on a phone), and the code is exchanged at
/// the provider's token endpoint straight from the device. There is no confidential
/// client secret anywhere.
///
/// Every network call goes through [Http], so the whole round trip can be tested
/// without a network.
public final class InstalledAppAuth {
    private final String authEndpoint;
    private final String tokenEndpoint;
    private final String clientId;
    private final String clientSecret;
    private final String scope;
    private final String[] extraAuthParams;

    /// An authorization flow against one provider.
    ///
    /// #### Parameters
    ///
    /// - `authEndpoint`: the authorization page
    /// - `tokenEndpoint`: the token endpoint
    /// - `clientId`: the installed-app client id
    /// - `clientSecret`: Google's Desktop client type sends one with every token
    ///   request; Google documents it as not confidential for an installed app
    ///   (RFC 8252 section 8.5). Null for every other client type.
    /// - `scope`: the space separated scopes
    /// - `extraAuthParams`: further `name, value` pairs for the authorization URL
    public InstalledAppAuth(String authEndpoint, String tokenEndpoint, String clientId,
            String clientSecret, String scope, String... extraAuthParams) {
        this.authEndpoint = authEndpoint;
        this.tokenEndpoint = tokenEndpoint;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.scope = scope;
        this.extraAuthParams = extraAuthParams == null ? new String[0] : extraAuthParams;
    }

    /// One authorization in progress: the URL to open and what the answer must match.
    public static final class Pending {
        private final String url;
        private final String state;
        private final String verifier;
        private final String redirectUri;

        Pending(String url, String state, String verifier, String redirectUri) {
            this.url = url;
            this.state = state;
            this.verifier = verifier;
            this.redirectUri = redirectUri;
        }

        /// The authorization URL to open in the browser.
        ///
        /// #### Returns
        ///
        /// the URL
        public String getUrl() {
            return url;
        }

        /// The state the redirect must carry back.
        ///
        /// #### Returns
        ///
        /// the state
        public String getState() {
            return state;
        }
    }

    /// The tokens a sign-in or a refresh granted.
    public static final class Tokens {
        private final String access;
        private final String refresh;
        private final long expiresAt;

        /// Tokens.
        ///
        /// #### Parameters
        ///
        /// - `access`: the access token
        /// - `refresh`: the refresh token, or null
        /// - `expiresAt`: when the access token expires, in epoch milliseconds, or 0
        public Tokens(String access, String refresh, long expiresAt) {
            this.access = access;
            this.refresh = refresh;
            this.expiresAt = expiresAt;
        }

        /// The access token.
        ///
        /// #### Returns
        ///
        /// the token
        public String getAccess() {
            return access;
        }

        /// The refresh token.
        ///
        /// #### Returns
        ///
        /// the token, or null when the provider granted none
        public String getRefresh() {
            return refresh;
        }

        /// When the access token expires.
        ///
        /// #### Returns
        ///
        /// epoch milliseconds, or 0 when unknown
        public long getExpiresAt() {
            return expiresAt;
        }
    }

    /// Starts an authorization: a fresh PKCE verifier and state, and the URL to open.
    ///
    /// #### Parameters
    ///
    /// - `redirectUri`: where the browser is sent back to
    ///
    /// #### Returns
    ///
    /// the pending authorization
    public Pending begin(String redirectUri) {
        PkceChallenge pkce = PkceChallenge.generate();
        String state = Util.randomToken(16);
        StringBuilder u = new StringBuilder(authEndpoint);
        u.append(authEndpoint.indexOf('?') < 0 ? '?' : '&');
        u.append("response_type=code");
        param(u, "client_id", clientId);
        param(u, "redirect_uri", redirectUri);
        param(u, "scope", scope);
        param(u, "state", state);
        param(u, "code_challenge", pkce.getChallenge());
        param(u, "code_challenge_method", PkceChallenge.METHOD_S256);
        for (int i = 0; i + 1 < extraAuthParams.length; i += 2) {
            param(u, extraAuthParams[i], extraAuthParams[i + 1]);
        }
        return new Pending(u.toString(), state, pkce.getVerifier(), redirectUri);
    }

    /// Completes an authorization from the URL the browser was redirected to.
    ///
    /// #### Parameters
    ///
    /// - `p`: the authorization [#begin(String)] started
    /// - `redirectUrl`: the full redirect URL, query included
    /// - `http`: the network
    ///
    /// #### Returns
    ///
    /// the granted tokens
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the provider refused, the state does not match, or the
    ///   exchange failed; the message says which in words a person can act on
    public Tokens finish(Pending p, String redirectUrl, Http http) throws IOException {
        if (redirectUrl == null) {
            throw new SignInException(SignInException.Kind.CANCELLED, "Sign-in was cancelled.");
        }
        Map<String, String> q = query(redirectUrl);
        if (q.get("error") != null) {
            String d = q.get("error_description");
            SignInException.Kind k = "access_denied".equals(q.get("error")) ? SignInException.Kind.DENIED
                    : SignInException.Kind.BAD_CLIENT;
            throw new SignInException(k, "The provider refused the sign-in: " + q.get("error")
                    + (d == null ? "" : " (" + d + ")"));
        }
        if (!p.state.equals(q.get("state"))) {
            throw new IOException("The sign-in answer did not match the request (state mismatch); "
                    + "try again.");
        }
        String code = q.get("code");
        if (code == null || code.length() == 0) {
            throw new IOException("The sign-in answer carried no authorization code.");
        }
        Map<String, String> form = new LinkedHashMap<String, String>();
        form.put("grant_type", "authorization_code");
        form.put("code", code);
        form.put("redirect_uri", p.redirectUri);
        form.put("code_verifier", p.verifier);
        return post(form, null, http);
    }

    /// Exchanges a refresh token for a new access token.
    ///
    /// #### Parameters
    ///
    /// - `refreshToken`: the stored refresh token
    /// - `http`: the network
    ///
    /// #### Returns
    ///
    /// the new tokens; the refresh token is the old one when the provider did not rotate it
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the provider refused it
    public Tokens refresh(String refreshToken, Http http) throws IOException {
        Map<String, String> form = new LinkedHashMap<String, String>();
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", refreshToken);
        return post(form, refreshToken, http);
    }

    private Tokens post(Map<String, String> form, String oldRefresh, Http http) throws IOException {
        form.put("client_id", clientId);
        if (clientSecret != null && clientSecret.length() > 0) {
            form.put("client_secret", clientSecret);
        }
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : form.entrySet()) {
            if (b.length() > 0) {
                b.append('&');
            }
            b.append(Util.encodeUrl(e.getKey())).append('=').append(Util.encodeUrl(e.getValue()));
        }
        Map<String, String> h = new HashMap<String, String>();
        h.put("Content-Type", "application/x-www-form-urlencoded");
        h.put("Accept", "application/json");
        Http.Reply r = http.send("POST", tokenEndpoint, h, b.toString().getBytes("UTF-8"));
        Map<String, Object> m = parse(r.getBody());
        if (!r.ok()) {
            Object err = m.get("error");
            Object d = m.get("error_description");
            boolean client = "invalid_client".equals(err) || "unauthorized_client".equals(err)
                    || r.getStatus() == 401;
            throw new SignInException(client ? SignInException.Kind.BAD_CLIENT : SignInException.Kind.FAILED,
                    "The token endpoint refused the request (HTTP " + r.getStatus()
                    + (err == null ? "" : ", " + err) + (d == null ? "" : ": " + d) + ").");
        }
        Object access = m.get("access_token");
        if (!(access instanceof String)) {
            throw new IOException("The token endpoint answered without an access token.");
        }
        Object refresh = m.get("refresh_token");
        Object expires = m.get("expires_in");
        long at = 0;
        if (expires instanceof Number) {
            at = System.currentTimeMillis() + ((Number) expires).longValue() * 1000L;
        } else if (expires instanceof String) {
            try {
                at = System.currentTimeMillis() + Long.parseLong((String) expires) * 1000L;
            } catch (NumberFormatException ignore) {
                at = 0;
            }
        }
        return new Tokens((String) access, refresh instanceof String ? (String) refresh : oldRefresh, at);
    }

    private static Map<String, Object> parse(byte[] body) throws IOException {
        if (body == null || body.length == 0) {
            return new HashMap<String, Object>();
        }
        Map<String, Object> m = new JSONParser().parseJSON(
                new InputStreamReader(new ByteArrayInputStream(body), "UTF-8"));
        return m == null ? new HashMap<String, Object>() : m;
    }

    private static void param(StringBuilder u, String name, String value) {
        u.append('&').append(Util.encodeUrl(name)).append('=').append(Util.encodeUrl(value));
    }

    /// The query (or fragment) parameters of a redirect URL, decoded.
    ///
    /// #### Parameters
    ///
    /// - `url`: the URL, or just a request target such as `/?code=x&state=y`
    ///
    /// #### Returns
    ///
    /// the parameters
    static Map<String, String> query(String url) {
        Map<String, String> out = new HashMap<String, String>();
        int q = url.indexOf('?');
        int h = url.indexOf('#');
        int start = q >= 0 ? q + 1 : h >= 0 ? h + 1 : -1;
        if (start < 0) {
            return out;
        }
        int end = q >= 0 && h > q ? h : url.length();
        String s = url.substring(start, end);
        int pos = 0;
        while (pos <= s.length()) {
            int amp = s.indexOf('&', pos);
            if (amp < 0) {
                amp = s.length();
            }
            String pair = s.substring(pos, amp);
            int eq = pair.indexOf('=');
            if (pair.length() > 0) {
                String k = eq < 0 ? pair : pair.substring(0, eq);
                String v = eq < 0 ? "" : pair.substring(eq + 1);
                out.put(Util.decode(k, "UTF-8", true), Util.decode(v, "UTF-8", true));
            }
            pos = amp + 1;
        }
        return out;
    }
}
