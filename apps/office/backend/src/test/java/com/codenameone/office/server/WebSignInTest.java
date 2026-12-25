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
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockResponse;
import com.codenameone.office.server.account.Accounts;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The app in a browser signs in without reading a cookie or a redirect, neither of which
/// a page is ever shown: the password is answered with a status, and the code comes back
/// as JSON from a page on this server.
@BackendTest
class WebSignInTest {
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
    private static final String HERE = "http://" + Http.HOST + AccountSecurity.WEB_REDIRECT_PATH;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    @Test
    void theCodeComesBackThroughThisServer() throws Exception {
        String user = Http.account(accounts, "web-sign-in");
        // what the page's fetch sends: the browser keeps the cookie, the app reads the JSON
        MockResponse login = mvc.perform(
                Http.form("/login", "username", user, "password", Http.PASSWORD)
                        .header("Host", Http.HOST).header("Sec-Fetch-Mode", "cors"))
                .andReturn().getResponse();
        assertEquals(200, login.getStatus());
        assertEquals(Boolean.TRUE, Json.parseObject(login.getContentAsString()).get("signedIn"));
        String session = login.getCookie("CN1SESSION");
        assertNotNull(session);

        String location = mvc.perform(get("/oauth2/authorize?response_type=code&client_id="
                        + SecurityConfig.CLIENT_ID + "&redirect_uri=" + OAuth2Parameters.encode(HERE)
                        + "&scope=openid%20profile&state=s-web&code_challenge=" + CHALLENGE
                        + "&code_challenge_method=S256")
                        .header("Host", Http.HOST).header("Accept", "application/json")
                        .cookie("CN1SESSION", session))
                .andReturn().getResponse().getRedirectedUrl();
        assertNotNull(location);
        assertTrue(location.startsWith(HERE + "?"), location);

        // what the browser does next, and what the app reads
        String answer = Http.body(mvc, get(location.substring(("http://" + Http.HOST).length()))
                .header("Host", Http.HOST));
        Map json = Json.parseObject(answer);
        assertEquals("s-web", json.get("state"), answer);
        Object code = json.get("code");
        assertTrue(code instanceof String, answer);

        Map tokens = Json.parseObject(Http.body(mvc, Http.form("/oauth2/token",
                "grant_type", "authorization_code", "code", (String) code, "redirect_uri", HERE,
                "code_verifier", VERIFIER, "client_id", SecurityConfig.CLIENT_ID)
                .header("Host", Http.HOST)));
        Object token = tokens.get("access_token");
        assertTrue(token instanceof String, tokens.toString());
        assertEquals(200, Http.status(mvc, get("/api/me").header("Host", Http.HOST)
                .header("Authorization", "Bearer " + token)));
    }

    @Test
    void theOrganizationSignInComesBackToTheAppsOwnPage() throws Exception {
        String user = Http.account(accounts, "web-popup");
        String session = mvc.perform(Http.form("/login", "username", user, "password", Http.PASSWORD)
                .header("Host", Http.HOST)).andReturn().getResponse().getCookie("CN1SESSION");
        assertNotNull(session);
        // the popup ends on the JavaScript port's redirect page beside the app (cn1.webapp.path)
        String page = "http://" + Http.HOST + "/app/oauth-redirect.html";
        assertTrue(authorize(session, page).startsWith(page + "?"));
        // and on no other page of this server
        String elsewhere = "http://" + Http.HOST + "/oauth-redirect.html";
        String refused = authorize(session, elsewhere);
        assertTrue(refused == null || !refused.startsWith(elsewhere), refused);
    }

    @Test
    void theWebAppsRedirectFollowsWhereItIsMounted() {
        assertEquals("/app/oauth-redirect.html", SecurityConfig.webAppRedirect("/app"));
        assertEquals("/app/oauth-redirect.html", SecurityConfig.webAppRedirect("/app/"));
        assertEquals("/oauth-redirect.html", SecurityConfig.webAppRedirect("/"));
        assertEquals("/office/oauth-redirect.html", SecurityConfig.webAppRedirect("office"));
    }

    private String authorize(String session, String redirect) throws Exception {
        return mvc.perform(get("/oauth2/authorize?response_type=code&client_id="
                        + SecurityConfig.CLIENT_ID + "&redirect_uri=" + OAuth2Parameters.encode(redirect)
                        + "&scope=openid%20profile&state=s-pop&code_challenge=" + CHALLENGE
                        + "&code_challenge_method=S256")
                        .header("Host", Http.HOST).cookie("CN1SESSION", session))
                .andReturn().getResponse().getRedirectedUrl();
    }

    @Test
    void theCodePageSaysWhenThereIsNoCode() throws Exception {
        assertEquals(400, Http.status(mvc, get(AccountSecurity.WEB_REDIRECT_PATH + "?error=access_denied")
                .header("Host", Http.HOST)));
    }
}
