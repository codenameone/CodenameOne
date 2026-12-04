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

import com.codename1.io.oidc.OidcTokens;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.util.Base64;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/// A browser sign-in records the account from the id token, so end-to-end
/// encryption has a member name to work with.
@CodenameOneTest
class BrowserSignInUserTest {
    private static OidcTokens tokens(String claims) throws Exception {
        Map<String, Object> json = new HashMap<String, Object>();
        json.put("access_token", "a");
        json.put("token_type", "Bearer");
        if (claims != null) {
            json.put("id_token", "e30." + Base64.encodeUrlSafe(claims.getBytes("UTF-8")) + ".sig");
        }
        return OidcTokens.fromTokenResponse(json, null);
    }

    @Test
    void theIdTokenNamesTheAccount() throws Exception {
        assertEquals("alice@example.com", OfficeServer.userOf(tokens("{\"sub\":\"Alice@Example.com\"}")));
        assertEquals("bob@example.com", OfficeServer.userOf(tokens("{\"email\":\"bob@example.com\"}")));
        assertNull(OfficeServer.userOf(tokens(null)));
        assertNull(OfficeServer.userOf(null));
    }
}
