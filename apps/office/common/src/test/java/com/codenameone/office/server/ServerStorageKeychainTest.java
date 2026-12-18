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

import com.codename1.io.rest.RestClients;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import com.codenameone.office.api.KeyApi;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.NeverAnsweringSecureStorage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

@CodenameOneTest
class ServerStorageKeychainTest {
    /// Signing in to a server creates the provider, which needs the device identity from
    /// secure storage; a keychain prompt nobody answers must not freeze the EDT, and the
    /// provider is end-to-end capable once the keychain answers.
    @Test
    void aKeychainThatNeverAnswersNeverBlocksTheEdt() throws Exception {
        final NeverAnsweringSecureStorage storage = new NeverAnsweringSecureStorage();
        final KeyApi keys = RestClients.create(KeyApi.class, "http://127.0.0.1:9");
        final ServerStorageProvider[] provider = new ServerStorageProvider[1];
        final boolean[] created = new boolean[1];
        Display.getInstance().callSeriallyAndWait(() -> DeviceIdentity.useStorage(storage));
        try {
            Display.getInstance().callSeriallyAndWait(() -> {
                provider[0] = new ServerStorageProvider(null, "server-keychain@example.com", keys);
                created[0] = true;
            }, 5000);
            assertTrue(created[0], "creating the provider waited on the keychain");
            assertTrue(NeverAnsweringSecureStorage.edtResponsive(), "the EDT is blocked on the keychain");
        } finally {
            storage.release();
        }
        final boolean[] e2ee = new boolean[1];
        Display.getInstance().callSerially(() -> e2ee[0] = provider[0].isEndToEndAvailable());
        assertTrue(NeverAnsweringSecureStorage.waitFor(e2ee), "the identity never arrived");
        Display.getInstance().callSeriallyAndWait(() -> DeviceIdentity.useStorage(null));
    }

    /// The sign-in tokens are kept in secure storage too: loading them on the EDT returns at
    /// once and completes when the keychain answers.
    @Test
    void tokenStoreNeverBlocksTheEdt() throws Exception {
        final NeverAnsweringSecureStorage storage = new NeverAnsweringSecureStorage();
        final boolean[] returned = new boolean[1];
        final boolean[] completed = new boolean[1];
        try {
            Display.getInstance().callSeriallyAndWait(() -> {
                OfficeServer.tokenStore(storage).load("keychain-test")
                        .ready(t -> completed[0] = true)
                        .except(e -> completed[0] = true);
                returned[0] = true;
            }, 5000);
            assertTrue(returned[0], "loading the tokens waited on the keychain");
            assertTrue(NeverAnsweringSecureStorage.edtResponsive(), "the EDT is blocked on the keychain");
        } finally {
            storage.release();
        }
        assertTrue(NeverAnsweringSecureStorage.waitFor(completed), "the load never completed");
    }

    /// On a device with no secure storage the sign-in lasts for the session: the tokens
    /// are held in memory and nothing is written to plain storage.
    @Test
    void aTokenAnEarlierBuildLeftInPlainStorageIsRemoved() throws Exception {
        java.util.Map<String, Object> json = new java.util.HashMap<String, Object>();
        json.put("access_token", "at-old");
        json.put("refresh_token", "rt-old");
        final com.codename1.io.oidc.OidcTokens tokens =
                com.codename1.io.oidc.OidcTokens.fromTokenResponse(json, null);
        final com.codename1.io.oidc.TokenStore plain = new com.codename1.io.oidc.TokenStore.DefaultStorageTokenStore();
        final com.codename1.io.oidc.TokenStore store = OfficeServer.tokenStore(
                new com.codename1.security.SecureStorage() {
                });
        final boolean[] done = new boolean[1];
        final Object[] got = new Object[2];
        Display.getInstance().callSerially(() -> plain.save("left-over", tokens)
                .ready(ok -> store.load("left-over").ready(t -> {
                    got[0] = t;
                    plain.load("left-over").ready(p -> {
                        got[1] = p;
                        done[0] = true;
                    });
                }).except(e -> {
                    got[0] = e;
                    done[0] = true;
                })));
        assertTrue(NeverAnsweringSecureStorage.waitFor(done), "the load never completed");
        assertTrue(got[0] == null, "the plain copy signed the person in: " + got[0]);
        assertTrue(got[1] == null, "the plain copy of the refresh token is still on disk");
    }

    @Test
    void withNoSecureStorageTheTokensAreNeverWrittenInThePlain() throws Exception {
        final com.codename1.security.SecureStorage none = new com.codename1.security.SecureStorage() {
        };
        java.util.Map<String, Object> json = new java.util.HashMap<String, Object>();
        json.put("access_token", "at-1");
        json.put("refresh_token", "rt-1");
        final com.codename1.io.oidc.OidcTokens tokens =
                com.codename1.io.oidc.OidcTokens.fromTokenResponse(json, null);
        final com.codename1.io.oidc.TokenStore store = OfficeServer.tokenStore(none);
        final boolean[] done = new boolean[1];
        final Object[] got = new Object[3];
        Display.getInstance().callSerially(() -> store.save("no-keychain", tokens)
                .ready(ok -> store.load("no-keychain").ready(t -> {
                    got[0] = t;
                    done[0] = true;
                }).except(e -> {
                    got[1] = e;
                    done[0] = true;
                })).except(e -> {
                    got[1] = e;
                    done[0] = true;
                }));
        assertTrue(NeverAnsweringSecureStorage.waitFor(done), "the save never completed");
        assertTrue(got[1] == null, "saving failed: " + got[1]);
        assertTrue(got[0] != null && "rt-1".equals(((com.codename1.io.oidc.OidcTokens) got[0]).getRefreshToken()),
                "the session does not hold the tokens");

        // nothing reached plain storage, and a restart is signed out
        final boolean[] read = new boolean[1];
        Display.getInstance().callSerially(() -> {
            new com.codename1.io.oidc.TokenStore.DefaultStorageTokenStore().load("no-keychain")
                    .ready(t -> {
                        got[2] = t;
                        read[0] = true;
                    });
        });
        assertTrue(NeverAnsweringSecureStorage.waitFor(read), "the plain read never completed");
        assertTrue(got[2] == null, "a refresh token was written to plain storage");
        final boolean[] again = new boolean[1];
        final Object[] after = new Object[1];
        Display.getInstance().callSerially(() -> OfficeServer.tokenStore(none).load("no-keychain")
                .ready(t -> {
                    after[0] = t;
                    again[0] = true;
                }).except(e -> {
                    after[0] = e;
                    again[0] = true;
                }));
        assertTrue(NeverAnsweringSecureStorage.waitFor(again), "the load never completed");
        assertTrue(after[0] == null, "a new session is signed out: " + after[0]);
    }
}
