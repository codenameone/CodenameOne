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

import com.codename1.backend.Json;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.office.api.AuditDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.apikeys.ApiKeyClock;
import com.codenameone.office.server.policy.Policies;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@BackendTest
class ApiKeysTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private Policies policies;
    @Autowired
    private ApiKeyClock clock;

    private String document(String owner, String title) throws Exception {
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"" + title + "\",\"data\":\"AAEC\"}"), owner)));
        return (String) made.get("id");
    }

    private Map key(String owner, String scopes, String documentId) throws Exception {
        String body = "{\"name\":\"ci\",\"scopes\":\"" + scopes + "\",\"documentId\":\""
                + documentId + "\"}";
        return Json.parseObject(Http.body(mvc, as(json(post("/api/apikeys"), body), owner)));
    }

    private static MockRequestBuilder bearer(MockRequestBuilder r, String key) {
        return r.header("Authorization", "Bearer " + key);
    }

    @Test
    void aKeyActsForItsOwnerWithinItsScopes() throws Exception {
        String alice = Http.account(accounts, "alice-keys");
        String doc = document(alice, "Keyed");
        Map made = key(alice, "documents:read", "");
        String secret = (String) made.get("secret");
        assertTrue(secret.startsWith("cn1o_"));
        assertEquals(200, status(mvc, bearer(get("/api/documents"), secret)));
        assertEquals(200, status(mvc, get("/api/documents/" + doc + "/content")
                .header("X-API-Key", secret)));
        // read only: saving, workflows and admin calls are refused
        assertEquals(403, status(mvc, bearer(json(put("/api/documents/" + doc + "/content"),
                "{\"data\":\"\"}"), secret)));
        assertEquals(403, status(mvc, bearer(get("/api/workflows"), secret)));
        // a key can never manage keys, so it cannot mint a wider one
        assertEquals(403, status(mvc, bearer(json(post("/api/apikeys"),
                "{\"scopes\":\"admin\"}"), secret)));
        assertEquals(403, status(mvc, bearer(get("/api/apikeys"), secret)));
        // the list never shows the secret again
        String listed = Http.body(mvc, as(get("/api/apikeys"), alice));
        assertTrue(listed.indexOf((String) made.get("id")) > 0);
        assertFalse(listed.indexOf(secret) >= 0);
        // a wrong secret for a real id, and nonsense, are refused alike
        String forged = secret.substring(0, secret.length() - 1)
                + (secret.endsWith("0") ? "1" : "0");
        assertEquals(401, status(mvc, bearer(get("/api/documents"), forged)));
        assertEquals(401, status(mvc, get("/api/documents").header("X-API-Key", "cn1o_x")));
        // revocation takes effect at once
        assertEquals(200, status(mvc, as(post("/api/apikeys/" + made.get("id") + "/revoke"),
                alice)));
        assertEquals(401, status(mvc, bearer(get("/api/documents"), secret)));
        boolean created = false;
        boolean revoked = false;
        for (AuditDto a : policies.audit()) {
            created |= "apikey.create".equals(a.action()) && alice.equals(a.actor());
            revoked |= "apikey.revoke".equals(a.action()) && alice.equals(a.actor());
        }
        assertTrue(created && revoked);
    }

    // The filter maps a path to a scope by its prefix, which holds only while the server hands
    // it one spelling per path. A doubled slash, a dot segment or an encoded letter that
    // reached it unrefused and unresolved would miss the key-management and account prefixes
    // and fall through to the admin scope.
    @Test
    void aPathSpelledAroundAPrefixIsRefused() throws Exception {
        String erin = Http.account(accounts, "erin-keys");
        String secret = (String) key(erin, "admin", "").get("secret");
        String[] paths = {"/api//apikeys", "/api/./apikeys", "/api/documents/../apikeys",
            "/api/%61pikeys", "/api/apikeys/.", "/api//account", "/api/%2e/account", "/api\\apikeys"};
        for (String p : paths) {
            // refused before any handler runs: the server's own 400 for a malformed target,
            // or the filter's 403
            int got = status(mvc, bearer(get(p), secret));
            assertTrue(got == 400 || got == 403, p + " answered " + got);
        }
        // the plain spellings are refused as before, and an admin call still works
        assertEquals(403, status(mvc, bearer(get("/api/apikeys"), secret)));
    }

    @Test
    void aWriteKeyCanSaveAndARestrictedKeySeesOneDocument() throws Exception {
        String bob = Http.account(accounts, "bob-keys");
        String mine = document(bob, "Mine");
        String other = document(bob, "Other");
        String writer = (String) key(bob, "documents:read documents:write", "").get("secret");
        assertEquals(200, status(mvc, bearer(json(put("/api/documents/" + mine + "/content"),
                "{\"data\":\"AAED\"}"), writer)));
        String only = (String) key(bob, "documents:read", mine).get("secret");
        assertEquals(200, status(mvc, bearer(get("/api/documents/" + mine + "/content"), only)));
        assertEquals(403, status(mvc, bearer(get("/api/documents/" + other + "/content"), only)));
        assertEquals(403, status(mvc, bearer(get("/api/documents"), only)));
        // somebody else's key cannot reach bob's document
        String carol = Http.account(accounts, "carol-keys");
        String hers = (String) key(carol, "documents:read", "").get("secret");
        assertEquals(404, status(mvc, bearer(get("/api/documents/" + mine + "/content"), hers)));
        assertEquals(400, status(mvc, as(json(post("/api/apikeys"), "{\"scopes\":\"nope\"}"),
                bob)));
    }

    @Test
    void eachKeyHasItsOwnRateLimit() throws Exception {
        String dan = Http.account(accounts, "dan-keys");
        String fast = (String) key(dan, "documents:read", "").get("secret");
        String calm = (String) key(dan, "documents:read", "").get("secret");
        // a frozen clock: the bucket cannot refill between requests however slow the run
        long frozen = System.currentTimeMillis();
        clock.use(() -> frozen);
        int ok = 0;
        int limited = 0;
        for (int i = 0; i < 40; i++) {
            int s = status(mvc, bearer(get("/api/documents"), fast));
            if (s == 200) {
                ok++;
            } else if (s == 429) {
                limited++;
            }
        }
        assertEquals(30, ok);
        assertEquals(10, limited);
        assertEquals(200, status(mvc, bearer(get("/api/documents"), calm)));
        clock.use(() -> frozen + 61_000L);
        assertEquals(200, status(mvc, bearer(get("/api/documents"), fast)), "the next window refills it");
        clock.use(null);
    }
}
