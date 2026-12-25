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
import com.codenameone.office.storage.FileEntry;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Connect to Server, sign in and a save that reads back, against a running Office server: the
/// one [OfficeServer#DEFAULT_SERVER] names, or `-Doffice.liveServer=<origin>` from a container
/// that reaches it under another name. Skipped unless that property is set, since it needs a
/// server started with `CN1_PROFILE=dev backend/server.sh run` (its demo account signs in);
/// office.yml starts one and sets it, so in CI it always runs.
@CodenameOneTest
public class LiveServerTest {
    @Test
    public void connectsSignsInAndSyncs() throws Exception {
        String live = System.getProperty("office.liveServer");
        Assumptions.assumeTrue(live != null && live.length() > 0, "no live server named");
        final String origin = "default".equals(live) ? OfficeServer.DEFAULT_SERVER : live;
        final String[] failure = new String[1];
        final boolean[] done = new boolean[2];
        UserInput.onEdt(() -> OfficeServer.connect(origin, () -> done[0] = true,
                (status, message) -> failure[0] = "connect " + status + ": " + message));
        waitFor(done, 0, failure);
        assertNull(failure[0], failure[0]);
        UserInput.onEdt(() -> OfficeServer.signIn("alice@office.example", "office-demo", () -> done[1] = true,
                (status, message) -> failure[0] = "sign in " + status + ": " + message));
        waitFor(done, 1, failure);
        assertNull(failure[0], failure[0]);
        assertTrue(OfficeServer.isSignedIn(), "signed in");
        final String[] who = new String[1];
        UserInput.onEdt(() -> who[0] = OfficeServer.accountName());
        assertEquals("alice@office.example", who[0], "the app shows who the server says signed in");

        final byte[] content = ("live sync " + System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8);
        final Object[] out = new Object[3];
        UserInput.onEdt(() -> {
            try {
                ServerStorageProvider p = new ServerStorageProvider();
                String id = p.save(null, "Live sync check", content);
                out[0] = id;
                out[1] = p.load(id);
                out[2] = p.list();
                // A save made while this device's keys are still being made is kept on the
                // device and sent once they come, and from then on it is listed under the id
                // the server gave it: which of the two depends on how long the keys took.
                String sentAs = p.serverIdOf(id);
                out[0] = sentAs != null ? sentAs : id;
            } catch (java.io.IOException ex) {
                failure[0] = "sync: " + ex;
            }
        });
        assertNull(failure[0], failure[0]);
        assertArrayEquals(content, (byte[]) out[1], "what was saved reads back");
        boolean listed = false;
        for (Object o : (List<?>) out[2]) {
            listed |= o instanceof FileEntry && out[0].equals(((FileEntry) o).getId());
        }
        assertTrue(listed, "and is in the file list");
        UserInput.onEdt(OfficeServer::signOut);
    }

    /// An account opened in the app, rather than on a web page the person then has to come
    /// back from: it is signed in at once and named, and the server's reason for refusing a
    /// second one is what the person reads.
    @Test
    public void anAccountOpenedInTheAppIsSignedIn() throws Exception {
        String live = System.getProperty("office.liveServer");
        Assumptions.assumeTrue(live != null && live.length() > 0, "no live server named");
        final String origin = "default".equals(live) ? OfficeServer.DEFAULT_SERVER : live;
        final String[] failure = new String[1];
        final boolean[] done = new boolean[3];
        UserInput.onEdt(() -> OfficeServer.connect(origin, () -> done[0] = true,
                (status, message) -> failure[0] = "connect " + status + ": " + message));
        waitFor(done, 0, failure);
        assertNull(failure[0], failure[0]);
        final String email = "new-" + System.currentTimeMillis() + "@office.example";
        UserInput.onEdt(() -> OfficeServer.register(email, "a long enough password", () -> done[1] = true,
                (status, message) -> failure[0] = "register " + status + ": " + message));
        waitFor(done, 1, failure);
        assertNull(failure[0], failure[0]);
        final Object[] state = new Object[2];
        UserInput.onEdt(() -> {
            state[0] = Boolean.valueOf(OfficeServer.isSignedIn());
            state[1] = OfficeServer.accountName();
        });
        assertEquals(Boolean.TRUE, state[0], "the new account is signed in");
        assertEquals(email, state[1], "and named");

        UserInput.onEdt(OfficeServer::signOut);
        final String[] refused = new String[1];
        UserInput.onEdt(() -> OfficeServer.register(email, "a long enough password", () -> done[2] = true,
                (status, message) -> {
                    refused[0] = message;
                    done[2] = true;
                }));
        waitFor(done, 2, failure);
        assertEquals("That e-mail already has an account", refused[0]);
        UserInput.onEdt(() -> state[1] = OfficeServer.accountName());
        assertNull(state[1], "signed out, nobody is named");
    }

    @Test
    public void anAdministratorIsStillOneAfterARelaunch() throws Exception {
        String live = System.getProperty("office.liveServer");
        Assumptions.assumeTrue(live != null && live.length() > 0, "no live server named");
        final String origin = "default".equals(live) ? OfficeServer.DEFAULT_SERVER : live;
        final String[] failure = new String[1];
        final boolean[] done = new boolean[3];
        UserInput.onEdt(() -> OfficeServer.connect(origin, () -> done[0] = true,
                (status, message) -> failure[0] = "connect " + status + ": " + message));
        waitFor(done, 0, failure);
        assertNull(failure[0], failure[0]);
        try {
            UserInput.onEdt(() -> OfficeServer.signIn("alice@office.example", "office-demo", () -> done[1] = true,
                    (status, message) -> failure[0] = "sign in " + status + ": " + message));
            waitFor(done, 1, failure);
            assertNull(failure[0], failure[0]);
            waitUntil(OfficeServer::isAdmin);
            assertTrue(OfficeServer.isAdmin(), "alice administers the demo server");
            // what a launch does with the stored session
            final Boolean[] restored = new Boolean[1];
            UserInput.onEdt(() -> OfficeServer.restore(r -> {
                restored[0] = r;
                done[2] = true;
            }));
            waitFor(done, 2, failure);
            assertTrue(restored[0], "the stored session is restored");
            waitUntil(OfficeServer::isAdmin);
            assertTrue(OfficeServer.isAdmin(), "still an administrator after the relaunch");
        } finally {
            UserInput.onEdt(OfficeServer::signOut);
        }
    }

    private interface Condition {
        boolean holds();
    }

    private static void waitUntil(Condition c) throws InterruptedException {
        long until = System.currentTimeMillis() + 15000;
        while (!c.holds() && System.currentTimeMillis() < until) {
            Thread.sleep(100);
        }
    }

    private static void waitFor(boolean[] done, int i, String[] failure) throws InterruptedException {
        long until = System.currentTimeMillis() + 30000;
        while (!done[i] && failure[0] == null && System.currentTimeMillis() < until) {
            Thread.sleep(100);
        }
        assertTrue(done[i] || failure[0] != null, "answered within 30 seconds");
    }
}
