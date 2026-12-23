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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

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
        DeviceIdentity.loadOrCreate("grace@office.example");
        assertEquals(earlier, DeviceIdentity.loadOrCreate("ada@office.example").serialize(),
                "a second account took the kept identity's place");
    }
}
