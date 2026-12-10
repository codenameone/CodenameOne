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
}
