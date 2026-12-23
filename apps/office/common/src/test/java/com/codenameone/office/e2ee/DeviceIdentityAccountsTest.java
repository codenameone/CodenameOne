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
package com.codenameone.office.e2ee;

import com.codename1.security.SecureStorage;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.server.AccountUiAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A device signed in to one account and then another keeps both identities. It kept one:
/// signing in to the second account overwrote the first's keys, and back in the first the
/// device was a new, unapproved one that opened none of the documents sealed for it --
/// recoverable then only with the recovery key, when it had been the account's one device.
@CodenameOneTest
public class DeviceIdentityAccountsTest {
    private final Map<String, String> kept = new HashMap<String, String>();

    @BeforeEach
    public void keychain() {
        final SecureStorage memory = new SecureStorage() {
            @Override
            public boolean set(String account, String value) {
                kept.put(account, value);
                return true;
            }

            @Override
            public String get(String account) {
                return kept.get(account);
            }

            @Override
            public boolean remove(String account) {
                return kept.remove(account) != null;
            }
        };
        Display.getInstance().callSeriallyAndWait(() -> DeviceIdentity.useStorage(memory));
    }

    @AfterEach
    public void platformKeychain() {
        Display.getInstance().callSeriallyAndWait(() -> DeviceIdentity.useStorage(null));
    }

    @Test
    public void signingInToAnotherAccountKeepsTheFirstAccountsKeys() {
        String first = DeviceIdentity.loadOrCreate("ada@office.example").serialize();
        String second = DeviceIdentity.loadOrCreate("grace@office.example").serialize();
        assertFalse(first.equals(second), "two accounts got one identity");
        assertEquals(first, DeviceIdentity.loadOrCreate("ada@office.example").serialize(),
                "back in the first account, its keys were gone");
        assertEquals(second, DeviceIdentity.loadOrCreate("grace@office.example").serialize());
    }

    @Test
    public void theIdentityAnEarlierBuildKeptIsStillThisDevices() {
        // where every account's identity went before: one entry, the latest sign-in's
        String earlier = DeviceIdentity.generate("ada@office.example").serialize();
        kept.put("office.e2ee.identity", earlier);
        assertEquals(earlier, DeviceIdentity.loadOrCreate("ada@office.example").serialize(),
                "an update made a stranger of the device");
        assertNull(kept.get("office.e2ee.identity"),
                "the old entry still holds a private key once the identity moved out of it");
        DeviceIdentity.loadOrCreate("grace@office.example");
        assertEquals(earlier, DeviceIdentity.loadOrCreate("ada@office.example").serialize(),
                "a second account took the kept identity's place");
    }

    /// Deleting an account forgets the device's keys for it, and only for it; signing out
    /// does not get here.
    @Test
    public void aDeletedAccountsKeysAreForgottenAndNoOtherAccounts() throws Exception {
        String ada = DeviceIdentity.loadOrCreate("ada@office.example").serialize();
        String grace = DeviceIdentity.loadOrCreate("grace@office.example").serialize();
        final List<String> told = new ArrayList<String>();
        Ask.setAnswers(new Answering(told));
        try {
            Display.getInstance().callSeriallyAndWait(() -> {
                // a journey that ran the application earlier in this JVM left its hook, which
                // rebuilds that application's file list -- on forms its cleanup took the
                // toolbar from; this test is about the keys and the message
                com.codenameone.office.server.AccountUi.setAfterLeaving(null);
                AccountUiAccess.deleted("ada@office.example");
            });
        } finally {
            Ask.setAnswers(null);
        }
        assertTrue(told.contains("Account deleted"), "the person was not told: " + told);
        assertFalse(kept.containsKey("office.e2ee.identity.ada@office.example"),
                "the deleted account's private keys are still on the device");
        assertFalse(ada.equals(DeviceIdentity.loadOrCreate("ada@office.example").serialize()),
                "an account registered again under the address got the deleted one's keys");
        assertEquals(grace, DeviceIdentity.loadOrCreate("grace@office.example").serialize(),
                "deleting one account took another's keys");
    }

    /// A deleted account's private keys leave the device even when what follows the sign-out
    /// fails: they were forgotten after the screens were rebuilt, so a failure there kept them.
    @Test
    public void aDeletedAccountsKeysGoEvenWhenTheScreensFailToRebuild() throws Exception {
        DeviceIdentity.loadOrCreate("ada@office.example");
        Ask.setAnswers(new Answering(new ArrayList<String>()));
        try {
            Display.getInstance().callSeriallyAndWait(() -> {
                com.codenameone.office.server.AccountUi.setAfterLeaving(() -> {
                    throw new IllegalStateException("the file list could not be built");
                });
                try {
                    AccountUiAccess.deleted("ada@office.example");
                } catch (IllegalStateException expected) {
                    // the failure this test is about
                } finally {
                    com.codenameone.office.server.AccountUi.setAfterLeaving(null);
                }
            });
        } finally {
            Ask.setAnswers(null);
        }
        assertFalse(kept.containsKey("office.e2ee.identity.ada@office.example"),
                "the deleted account's private keys stayed on the device");
    }

    @Test
    public void forgettingAnAccountAlsoClearsTheEntryAnEarlierBuildKeptItIn() {
        kept.put("office.e2ee.identity", DeviceIdentity.generate("ada@office.example").serialize());
        DeviceIdentity.forget("ada@office.example");
        assertNull(kept.get("office.e2ee.identity"));
        String grace = DeviceIdentity.generate("grace@office.example").serialize();
        kept.put("office.e2ee.identity", grace);
        DeviceIdentity.forget("ada@office.example");
        assertEquals(grace, kept.get("office.e2ee.identity"), "another account's old entry was cleared");
    }

    private static final class Answering implements Ask.Answers {
        private final List<String> told;

        Answering(List<String> told) {
            this.told = told;
        }

        @Override
        public String value(String title) {
            return null;
        }

        @Override
        public int choice(String title, String[] labels) {
            return -1;
        }

        @Override
        public void told(String title, String text) {
            told.add(title);
        }
    }
}
