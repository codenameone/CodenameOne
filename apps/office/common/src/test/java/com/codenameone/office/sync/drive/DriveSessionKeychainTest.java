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
package com.codenameone.office.sync.drive;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.NeverAnsweringSecureStorage;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@CodenameOneTest
class DriveSessionKeychainTest {
    /// Starting or joining a session reads this device's identity from secure storage; a
    /// keychain prompt nobody answers must leave the EDT serving events meanwhile.
    @Test
    void aKeychainThatNeverAnswersNeverBlocksTheEdt() throws Exception {
        final NeverAnsweringSecureStorage storage = new NeverAnsweringSecureStorage();
        final DeviceIdentity[] got = new DeviceIdentity[1];
        final boolean[] done = new boolean[1];
        Display.getInstance().callSeriallyAndWait(() -> DeviceIdentity.useStorage(storage));
        try {
            Display.getInstance().callSerially(() -> {
                try {
                    got[0] = DriveSession.identity("drive-keychain@example.com");
                } catch (IOException ex) {
                    got[0] = null;
                }
                done[0] = true;
            });
            assertTrue(NeverAnsweringSecureStorage.edtResponsive(), "the EDT is blocked on the keychain");
        } finally {
            storage.release();
        }
        assertTrue(NeverAnsweringSecureStorage.waitFor(done), "the identity never arrived");
        assertNotNull(got[0]);
        Display.getInstance().callSeriallyAndWait(() -> DeviceIdentity.useStorage(null));
    }
}
