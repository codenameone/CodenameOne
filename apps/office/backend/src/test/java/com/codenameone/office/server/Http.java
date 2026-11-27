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
import com.codename1.backend.Json;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.office.api.RegisterDto;
import com.codenameone.office.server.account.Accounts;

import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;

/// Requests as somebody, and signing in the way the app does.
final class Http {
    static final String PASSWORD = "a-long-password";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
    static final String HOST = "office.test:8080";

    private Http() {
    }

    /// A new account, named after the test so tests do not share one.
    static String account(Accounts accounts, String name) throws Exception {
        return accounts.register(new RegisterDto(name + "@office.test", PASSWORD)).username();
    }

    /// The request as the user, with a token the test layer vouches for.
    static MockRequestBuilder as(MockRequestBuilder request, String username) {
        return request.with(jwt().subject(username).authorities("ROLE_" + Accounts.ROLE));
    }

    static MockRequestBuilder json(MockRequestBuilder request, String body) {
        return request.contentType("application/json").content(body);
    }

    static int status(MockMvc mvc, MockRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    static String body(MockMvc mvc, MockRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getContentAsString();
    }

    private static MockRequestBuilder form(String path, String... pairs) {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            if (body.length() > 0) {
                body.append('&');
            }
            body.append(OAuth2Parameters.encode(pairs[i])).append('=')
                    .append(OAuth2Parameters.encode(pairs[i + 1]));
        }
        return post(path).contentType("application/x-www-form-urlencoded").content(body.toString());
    }

    /// Signs in with the password and the authorization-code flow, and answers
    /// the access token.
    static String token(MockMvc mvc, String username, String password) throws Exception {
        String session = mvc.perform(form("/login", "username", username, "password", password)
                .header("Host", HOST)).andReturn().getResponse().getCookie("CN1SESSION");
        if (session == null) {
            throw new IllegalStateException("could not sign in as " + username);
        }
        String location = mvc.perform(get("/oauth2/authorize?response_type=code&client_id="
                        + SecurityConfig.CLIENT_ID + "&redirect_uri="
                        + OAuth2Parameters.encode(AccountSecurity.LOOPBACK_REDIRECT)
                        + "&scope=openid%20profile&state=s-1&nonce=n-1&code_challenge=" + CHALLENGE
                        + "&code_challenge_method=S256")
                        .header("Host", HOST).cookie("CN1SESSION", session))
                .andReturn().getResponse().getRedirectedUrl();
        if (location == null || location.indexOf("code=") < 0) {
            throw new IllegalStateException("no authorization code: " + location);
        }
        int at = location.indexOf("code=") + 5;
        int end = location.indexOf('&', at);
        String code = location.substring(at, end < 0 ? location.length() : end);
        Map tokens = Json.parseObject(mvc.perform(form("/oauth2/token",
                        "grant_type", "authorization_code", "code", code,
                        "redirect_uri", AccountSecurity.LOOPBACK_REDIRECT,
                        "code_verifier", VERIFIER, "client_id", SecurityConfig.CLIENT_ID)
                        .header("Host", HOST))
                .andReturn().getResponse().getContentAsString());
        Object token = tokens.get("access_token");
        if (!(token instanceof String)) {
            throw new IllegalStateException("no access token for " + username + ": " + tokens);
        }
        return (String) token;
    }
}
