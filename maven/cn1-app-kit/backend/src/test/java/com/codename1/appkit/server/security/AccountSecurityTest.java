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
package com.codename1.appkit.server.security;

import com.codename1.backend.security.oauth2.core.AuthorizationGrantType;
import com.codename1.backend.security.oauth2.core.ClientAuthenticationMethod;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Where a sign-in may send its code, and whose requests may change anything.
class AccountSecurityTest {
    private static RegisteredClient app() {
        return RegisteredClient.withId("1").clientId("app").clientName("App")
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(AccountSecurity.LOOPBACK_REDIRECT).scope("openid").build();
    }

    @Test
    void eachWebPathIsAddedOnThisServerAndNowhereElse() {
        RegisteredClient c = AccountSecurity.withWebRedirects(app(), "app", "https://id.example.com/",
                "/signin/code", "/app/oauth-redirect.html");
        assertEquals(3, c.getRedirectUris().size(), c.getRedirectUris().toString());
        assertTrue(c.getRedirectUris().contains(AccountSecurity.LOOPBACK_REDIRECT));
        assertTrue(c.getRedirectUris().contains("https://id.example.com/signin/code"));
        assertTrue(c.getRedirectUris().contains("https://id.example.com/app/oauth-redirect.html"));
        assertTrue(c.getScopes().contains("openid"), "the rest of the registration is kept");
    }

    @Test
    void anotherClientAndAServerWithNoAddressAreLeftAlone() {
        RegisteredClient app = app();
        assertSame(app, AccountSecurity.withWebRedirects(app, "other", "https://id.example.com", "/x"));
        // no issuer and no request in hand: there is no address to add
        assertSame(app, AccountSecurity.withWebRedirects(app, "app", null, "/x"));
    }

    @Test
    void anOriginIsComparedWhole() {
        String here = "https://id.example.com/auth";
        assertTrue(AccountSecurity.sameOrigin("https://ID.example.com", here));
        assertFalse(AccountSecurity.sameOrigin("http://id.example.com", here));
        assertFalse(AccountSecurity.sameOrigin("https://id.example.com.evil.example", here));
        assertFalse(AccountSecurity.sameOrigin("https://id.example.com:8443", here));
        assertFalse(AccountSecurity.sameOrigin("null", here));
    }
}
