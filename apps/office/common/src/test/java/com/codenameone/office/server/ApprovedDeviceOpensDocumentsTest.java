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

import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.UserInput;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// What the approve page promises -- "An approved device can open your encrypted
/// documents" -- across the provider and the key server: each device of an account holds
/// keys of its own, and a document key is wrapped for each device apart.
@CodenameOneTest
public class ApprovedDeviceOpensDocumentsTest {
    private static String user(String who) {
        return who + "-" + System.nanoTime() + "@office.example";
    }

    private static String read(ServerStorageProvider p, String id) {
        try {
            return new String(p.load(id), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "refused: " + e.getMessage();
        }
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private interface Steps {
        void run() throws IOException;
    }

    private static void onEdt(final Steps steps) {
        UserInput.onEdt(() -> {
            try {
                steps.run();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    // the account's first device, and a second it approved
    private static ServerStorageProvider[] twoDevices(OfficeTestServer server, String user, final String[] before) {
        final ServerStorageProvider phone = server.withKeys(user);
        final ServerStorageProvider ipad = server.withKeys(user);
        onEdt(() -> {
            assertEquals(ServerStorageProvider.DEVICE_FIRST, phone.deviceSetup());
            phone.createRecoveryKey();
            if (before != null) {
                before[0] = phone.save(null, "Budget", utf8("the numbers"));
            }
            assertEquals(ServerStorageProvider.DEVICE_WAITING, ipad.deviceSetup());
            assertEquals(Boolean.TRUE, Boolean.valueOf(phone.approvePendingDevice(phone.pendingDeviceCode())));
            assertEquals(ServerStorageProvider.DEVICE_TRUSTED, ipad.deviceSetup());
        });
        return new ServerStorageProvider[] {phone, ipad};
    }

    /// A document written before the second device was approved: the approving device
    /// hands its key over, and what is saved after reaches the new device too.
    @Test
    public void aDocumentWrittenBeforeTheApprovalOpensOnTheNewDevice() {
        OfficeTestServer server = new OfficeTestServer();
        final String[] id = new String[1];
        final ServerStorageProvider[] d = twoDevices(server, user("before"), id);
        final String[] got = new String[3];
        onEdt(() -> {
            got[0] = read(d[1], id[0]);
            got[1] = String.valueOf(d[0].handOverDocuments());
            d[1].list();
            got[2] = read(d[1], id[0]);
        });
        assertEquals("handed over: 0, then: the numbers", "handed over: " + got[1] + ", then: " + got[2],
                "before the hand-over it read: " + got[0]);
        onEdt(() -> {
            d[0].save(id[0], "Budget", utf8("the numbers, revised"));
            got[0] = read(d[1], id[0]);
        });
        assertEquals("the numbers, revised", got[0]);
    }

    /// A document either device creates after the approval opens on the other at once.
    @Test
    public void aDocumentWrittenAfterTheApprovalOpensOnBothDevices() {
        OfficeTestServer server = new OfficeTestServer();
        final ServerStorageProvider[] d = twoDevices(server, user("after"), null);
        final String[] got = new String[2];
        onEdt(() -> {
            String fromPhone = d[0].save(null, "Notes", utf8("from the phone"));
            String fromIpad = d[1].save(null, "Sketch", utf8("from the tablet"));
            d[0].list();
            d[1].list();
            got[0] = read(d[1], fromPhone);
            got[1] = read(d[0], fromIpad);
        });
        assertEquals("from the phone / from the tablet", got[0] + " / " + got[1]);
    }

    /// A document someone else shares with the account opens on each of its devices, one
    /// approved before the share and one after it.
    @Test
    public void aDocumentSharedWithTheAccountOpensOnEveryDevice() {
        OfficeTestServer server = new OfficeTestServer();
        final String bob = user("bob");
        final ServerStorageProvider[] b = twoDevices(server, bob, null);
        final ServerStorageProvider alice = server.withKeys(user("alice"));
        final String[] id = new String[1];
        final String[] got = new String[4];
        onEdt(() -> {
            alice.deviceSetup();
            id[0] = alice.save(null, "Plan", utf8("shared plan"));
            assertEquals(ServerStorageProvider.SHARED, alice.shareWith(id[0], bob, "editor"));
            b[0].list();
            b[1].list();
            got[0] = read(b[0], id[0]);
            got[1] = read(b[1], id[0]);
        });
        assertEquals("shared plan / shared plan", got[0] + " / " + got[1]);

        // bob's third device, approved after the share: the phone hands the key over
        final ServerStorageProvider laptop = server.withKeys(bob);
        onEdt(() -> {
            assertEquals(ServerStorageProvider.DEVICE_WAITING, laptop.deviceSetup());
            assertEquals(Boolean.TRUE, Boolean.valueOf(b[0].approvePendingDevice(b[0].pendingDeviceCode())));
            got[2] = String.valueOf(b[0].handOverDocuments());
            assertEquals(ServerStorageProvider.DEVICE_TRUSTED, laptop.deviceSetup());
            laptop.list();
            got[3] = read(laptop, id[0]);
        });
        assertEquals("0: shared plan", got[2] + ": " + got[3]);
    }
}
