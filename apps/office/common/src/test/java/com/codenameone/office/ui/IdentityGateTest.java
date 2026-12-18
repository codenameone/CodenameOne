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
package com.codenameone.office.ui;

import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.server.AccountUiAccess;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A document in privacy mode opens only after the device confirmed who is there.
@CodenameOneTest
public class IdentityGateTest {
    private static final class Device implements IdentityGate.Prover {
        boolean has = true;
        boolean answer = true;
        int asked;

        @Override
        public boolean canAsk() {
            return has;
        }

        @Override
        public boolean ask(String reason) {
            asked++;
            return answer;
        }
    }

    private static final class Told implements Ask.Answers {
        String last;

        @Override
        public String value(String title) {
            return null;
        }

        @Override
        public int choice(String title, String[] labels) {
            return 0;
        }

        @Override
        public void told(String title, String text) {
            last = text;
        }
    }

    @Test
    void privacyModeTravelsInTheFileAndAsksOnEveryOpen() throws Exception {
        Device device = new Device();
        Told told = new Told();
        IdentityGate.Prover before = IdentityGate.setProver(device);
        Ask.Answers answers = Ask.getAnswers();
        Ask.setAnswers(told);
        try {
            OfficeFile file = new OfficeFile(PartKind.DOCUMENT, "Board minutes");
            assertTrue(IdentityGate.pass(file));
            assertEquals(0, device.asked, "a plain document asked for a fingerprint");

            assertNull(IdentityGate.set(file, true));
            assertEquals(1, device.asked);
            OfficeFile again = OfficeFile.read(file.toBytes(), null);
            assertTrue(again.isConfirmIdentity(), "the setting did not survive a save");

            assertTrue(IdentityGate.pass(again));
            assertEquals(2, device.asked);
            // somebody else at the unlocked device
            device.answer = false;
            assertFalse(IdentityGate.pass(again), "the document opened for a face the device refused");
            assertNotNull(told.last);
            // and they cannot switch it off either
            assertNotNull(IdentityGate.set(again, false));
            assertTrue(again.isConfirmIdentity());

            // a device that cannot ask does not open it, and cannot turn it on
            device.has = false;
            device.answer = true;
            assertFalse(IdentityGate.pass(again), "a device with no biometrics opened the document");
            OfficeFile plain = new OfficeFile(PartKind.DOCUMENT, "Plain");
            assertNotNull(IdentityGate.set(plain, true));
            assertFalse(plain.isConfirmIdentity());
        } finally {
            IdentityGate.setProver(before);
            Ask.setAnswers(answers);
        }
    }

    @Test
    void aRefusedAccountDeletionSaysTheAccountIsStillThere() {
        assertTrue(AccountUiAccess.refusal(403).contains("not deleted"));
        assertTrue(AccountUiAccess.refusal(0).contains("not deleted"));
        assertTrue(AccountUiAccess.refusal(409).contains("administrator"));
        assertTrue(AccountUiAccess.warning("a@b.c", "Acme").contains("cannot be undone"));
    }
}
