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

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.office.server.account.Accounts;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A server with a provider configured and registration by invitation: it
/// starts, offers the provider, and holds password sign-ups to the policy.
@BackendTest(properties = {
    "cn1.security.oauth2.client.registration.google.client-id=office-test-client",
    "cn1.security.oauth2.client.registration.google.client-secret=office-test-secret",
    "office.registration=invite",
    "office.registration.domains=office.test"})
class CorporateSignInTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    private static MockRequestBuilder admin(MockRequestBuilder request) {
        return request.with(jwt().subject("alice@office.example")
                .authorities("ROLE_" + Accounts.ROLE, "ROLE_" + Accounts.ADMIN));
    }

    private static String register(String email) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + Http.PASSWORD + "\"}";
    }

    @Test
    void theLoginPageOffersTheProviderAndTheProviderIsAskedWithPkce() throws Exception {
        String page = Http.body(mvc, get("/login").header("Host", Http.HOST));
        assertTrue(page.indexOf("/oauth2/authorization/google") > 0, page);
        String location = mvc.perform(get("/oauth2/authorization/google")
                .header("Host", Http.HOST)).andReturn().getResponse().getRedirectedUrl();
        assertNotNull(location);
        assertTrue(location.startsWith("https://accounts.google.com/"), location);
        assertTrue(location.indexOf("code_challenge=") > 0, location);
        assertTrue(location.indexOf("state=") > 0, location);
        assertTrue(location.indexOf("login%2Foauth2%2Fcode%2Fgoogle") > 0
                || location.indexOf("login/oauth2/code/google") > 0, location);
    }

    @Test
    void theAppsAuthorizationRequestStillSendsAStrangerToSignIn() throws Exception {
        String location = mvc.perform(get("/oauth2/authorize?response_type=code&client_id="
                + SecurityConfig.CLIENT_ID + "&redirect_uri=http%3A%2F%2F127.0.0.1%2Fcallback"
                + "&scope=openid&state=s&code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
                + "&code_challenge_method=S256").header("Host", Http.HOST)
                .header("Accept", "text/html"))
                .andReturn().getResponse().getRedirectedUrl();
        assertNotNull(location);
        assertTrue(location.indexOf("/login") >= 0 || location.indexOf("/oauth2/authorization/")
                >= 0, location);
    }

    @Test
    void passwordSignUpsNeedAnInvitationAtAnAllowedDomain() throws Exception {
        assertEquals(403, Http.status(mvc, Http.json(post("/api/account/register"),
                register("newcomer@office.test"))));
        // Only an admin invites.
        assertEquals(403, Http.status(mvc, Http.as(Http.json(post("/api/account/invites"),
                "{\"email\":\"newcomer@office.test\"}"), "bob@office.example")));
        assertEquals(200, Http.status(mvc, admin(Http.json(post("/api/account/invites"),
                "{\"email\":\"Newcomer@Office.test\"}"))));
        assertEquals(200, Http.status(mvc, Http.json(post("/api/account/register"),
                register("newcomer@office.test"))));
        assertTrue(accounts.exists("newcomer@office.test"));
        // An invitation elsewhere does not get round the domains.
        assertEquals(200, Http.status(mvc, admin(Http.json(post("/api/account/invites"),
                "{\"email\":\"x@elsewhere.test\"}"))));
        assertEquals(403, Http.status(mvc, Http.json(post("/api/account/register"),
                register("x@elsewhere.test"))));
    }

    @Test
    void theRegisterPageIsServed() throws Exception {
        String page = Http.body(mvc, get("/register").header("Host", Http.HOST));
        assertTrue(page.indexOf("/api/account/register") > 0, page);
        assertTrue(page.indexOf("by invitation") > 0, page);
    }

    @Test
    void theDemoAdminsTokenCarriesTheAdminRole() throws Exception {
        // The test profile is a development one, so Alice is seeded as an admin.
        String token = Http.token(mvc, "alice@office.example", "office-demo");
        assertEquals(200, Http.status(mvc, Http.json(post("/api/account/invites"),
                "{\"email\":\"by-token@office.test\"}").header("Authorization", "Bearer " + token).header("Host", Http.HOST)));
    }
}
