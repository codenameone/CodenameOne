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

import com.codename1.backend.Base64Url;
import com.codename1.backend.Config;
import com.codename1.backend.Json;
import com.codenameone.office.server.account.Accounts;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.office.server.account.DemoAccounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.policy.Policies;
import com.codenameone.office.server.settings.ServerSettingRepository;
import com.codenameone.office.server.settings.ServerSettings;
import com.codenameone.office.server.workflow.LtiJwksEndpoint;
import com.codenameone.office.server.workflow.LtiLaunchRecord;
import com.codenameone.office.server.workflow.LtiLaunchRecordRepository;
import com.codenameone.office.server.workflow.LtiSubmissions;
import com.codename1.appkit.server.security.AccountSecurity;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClient;
import com.codename1.backend.security.oauth2.server.authorization.RegisteredClientRepository;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The database-backed server settings: a generated LTI file-link secret survives a
/// restart, only an administrator reaches `/api/settings`, a custom secret set there
/// invalidates the links signed before it, and a platform added there is the one a launch
/// resolves.
@BackendTest
class ServerSettingsTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private LtiSubmissions lti;
    @Autowired
    private LtiLaunchRecordRepository launches;

    @Autowired
    private com.codenameone.office.server.workflow.LtiUsedNonceRepository usedNonces;
    @Autowired
    private ServerSettingRepository store;
    @Autowired
    private Config config;
    @Autowired
    private Policies policies;
    @Autowired
    private Documents documents;
    @Autowired
    private LtiJwksEndpoint keys;
    @Autowired
    private Accounts accounts;
    @Autowired
    private ServerSettings settings;
    @Autowired
    private RegisteredClientRepository clients;

    private static String issuerOf(String token) throws Exception {
        int a = token.indexOf('.');
        int b = token.indexOf('.', a + 1);
        Object iss = Json.parseObject(new String(Base64Url.decode(token.substring(a + 1, b)), "UTF-8"))
                .get("iss");
        return iss instanceof String ? (String) iss : null;
    }

    private static MockRequestBuilder bearer(String token) {
        return get("/api/documents").header("Host", Http.HOST).header("Authorization", "Bearer " + token);
    }

    @Test
    void changingThePublicAddressAppliesWithoutARestart() throws Exception {
        String user = Http.account(accounts, "issuer-change");
        String before = Http.token(mvc, user, Http.PASSWORD);
        assertEquals(200, Http.status(mvc, bearer(before)));
        try {
            assertEquals(400, Http.status(mvc, admin(json(put("/api/settings"),
                    "{\"publicAddress\":\"https://x.test/path\"}"))));
            String body = Http.body(mvc, admin(json(put("/api/settings"),
                    "{\"publicAddress\":\"https://moved.office.test\"}")));
            assertTrue(body.indexOf("https://moved.office.test") >= 0, body);
            String after = Http.token(mvc, user, Http.PASSWORD);
            assertEquals("https://moved.office.test", issuerOf(after));
            assertEquals(200, Http.status(mvc, bearer(after)));
            assertEquals(401, Http.status(mvc, bearer(before)),
                    "a token naming the old issuer still validates");
            String log = policies.audit().toString();
            assertTrue(log.indexOf("https://moved.office.test") >= 0, log);
            // discovery and the browser app's code redirect follow it too
            String found = Http.body(mvc, get(WellKnown.PATH).header("Host", Http.HOST));
            assertTrue(found.indexOf("\"api\":\"https://moved.office.test\"") >= 0, found);
            assertTrue(found.indexOf("wss://moved.office.test/ws/doc") >= 0, found);
            RegisteredClient app = clients.findByClientId(SecurityConfig.CLIENT_ID);
            assertTrue(app.getRedirectUris().contains("https://moved.office.test"
                    + AccountSecurity.WEB_REDIRECT_PATH), app.getRedirectUris().toString());
        } finally {
            settings.set(ServerSettings.SERVER, ServerSettings.PUBLIC_ADDRESS, "", false);
        }
    }

    @Test
    void aLoopbackFirstAddressIsNotKept() throws Exception {
        try {
            settings.set(ServerSettings.SERVER, ServerSettings.PUBLIC_ADDRESS, "", false);
            String[] here = {"localhost:8080", "LOCALHOST", "127.0.0.1:8080", "127.1.2.3", "[::1]:8080",
                "office.localhost:8080", "localhost.", "0.0.0.0:8080"};
            for (String host : here) {
                settings.prefillAddress(ServerSettings.SERVER, "http", host, null, null);
                assertEquals("", settings.stored(ServerSettings.PUBLIC_ADDRESS), host);
                // nor when a proxy on the same machine names it
                settings.prefillAddress(ServerSettings.SERVER, "http", "office.example.com", "http", host);
                assertEquals("", settings.stored(ServerSettings.PUBLIC_ADDRESS), "forwarded " + host);
            }
            String found = Http.body(mvc, get(WellKnown.PATH).header("Host", "localhost:8080"));
            assertTrue(found.indexOf("\"api\":\"/\"") >= 0, found);

            // a name other devices can use is kept, as before
            settings.prefillAddress(ServerSettings.SERVER, "http", "office.example.com:8080", null, null);
            assertEquals("http://office.example.com:8080", settings.stored(ServerSettings.PUBLIC_ADDRESS));
        } finally {
            settings.set(ServerSettings.SERVER, ServerSettings.PUBLIC_ADDRESS, "", false);
        }
    }

    private static MockRequestBuilder admin(MockRequestBuilder r) {
        return r.with(jwt().subject(DemoAccounts.ALICE).authorities("ROLE_USER", "ROLE_ADMIN"));
    }

    private LtiLaunchRecord launch() throws Exception {
        LtiLaunchRecord r = new LtiLaunchRecord();
        r.setId(Ids.next());
        r.setUsername(DemoAccounts.BOB);
        r.setTargetId(Ids.next());
        r.setFileData("ZmlsZQ==");
        launches.insert(r);
        return r;
    }

    private long later() {
        return System.currentTimeMillis() / 1000L + 3600L;
    }

    @Test
    void restartKeepsTheLtiFileLinkValid() throws Exception {
        LtiLaunchRecord r = launch();
        String token = lti.token(r, later());
        assertNotNull(lti.file(token, System.currentTimeMillis() / 1000L));
        // a restart: fresh beans over the same database
        LtiSubmissions restarted = new LtiSubmissions(new ServerSettings(store, config, policies), launches,
                keys, documents, usedNonces, "");
        assertNotNull(restarted.file(token, System.currentTimeMillis() / 1000L), "link died on restart");
    }

    /// A launch token posted once is refused when it is posted again after a restart,
    /// or to another server instance over the same database: the used nonce is a row.
    @Test
    void aUsedLaunchNonceIsRefusedAfterARestart() {
        long now = System.currentTimeMillis() / 1000L;
        Long expires = Long.valueOf(now + 600L);
        String nonce = "n-" + System.nanoTime();
        assertTrue(new com.codenameone.office.server.workflow.LtiNonces(usedNonces)
                .firstUse("https://lms.example", nonce, expires, now));
        com.codenameone.office.server.workflow.LtiNonces restarted =
                new com.codenameone.office.server.workflow.LtiNonces(usedNonces);
        assertFalse(restarted.firstUse("https://lms.example", nonce, expires, now + 5L),
                "replayed after a restart");
        assertTrue(restarted.firstUse("https://other.example", nonce, expires, now + 5L),
                "another platform's nonce is its own");
    }

    @Test
    void onlyAnAdministratorReachesSettings() throws Exception {
        assertEquals(403, Http.status(mvc, as(get("/api/settings"), DemoAccounts.BOB)));
        assertEquals(403, Http.status(mvc, as(json(post("/api/settings/secrets/lti-file"), "{}"),
                DemoAccounts.BOB)));
        assertEquals(200, Http.status(mvc, admin(get("/api/settings"))));
    }

    @Test
    void customSecretInvalidatesOldLinks() throws Exception {
        LtiLaunchRecord r = launch();
        String old = lti.token(r, later());
        assertNotNull(lti.file(old, System.currentTimeMillis() / 1000L));
        String body = Http.body(mvc, admin(json(post("/api/settings/secrets/lti-file"),
                "{\"value\":\"a-custom-secret-of-length\"}")));
        assertTrue(body.indexOf("a-custom-secret-of-length") >= 0, body);
        assertNull(lti.file(old, System.currentTimeMillis() / 1000L), "old link still valid");
        assertNotNull(lti.file(lti.token(r, later()), System.currentTimeMillis() / 1000L));
        String log = policies.audit().toString();
        assertTrue(log.indexOf(ServerSettings.LTI_FILE_SECRET) >= 0, log);
        assertTrue(log.indexOf("a-custom-secret-of-length") < 0, "the audit log never carries a secret");
    }

    @Test
    void platformAddedThroughTheApiIsUsed() throws Exception {
        assertNull(lti.platform("https://lms2.test"));
        assertEquals(200, Http.status(mvc, admin(json(put("/api/settings/lti"),
                "{\"issuer\":\"https://lms2.test\",\"clientId\":\"c2\",\"tokenUrl\":\"https://lms2.test/token\","
                        + "\"jwksUrl\":\"https://lms2.test/jwks\"}"))));
        assertEquals("c2", lti.platform("https://lms2.test").getClientId());
        // the configured platform is still there
        assertNotNull(lti.platform("https://lms.test"));
    }
}
