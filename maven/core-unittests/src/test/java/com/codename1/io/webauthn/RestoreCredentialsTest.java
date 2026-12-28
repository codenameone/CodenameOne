/*
 * Copyright (c) 2012-2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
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
package com.codename1.io.webauthn;

import com.codename1.junit.UITestBase;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// [RestoreCredentials] against a fake device and a fake server: the order of
/// the calls each flow makes, the marker that keeps sign-in cheap, and the
/// answer everywhere restore keys do not exist.
public class RestoreCredentialsTest extends UITestBase {

    /// A device with restore keys, recording every call.
    static final class FakeDevice implements WebAuthnNative, RestoreCredentialsNative {
        final List<String> calls = new ArrayList<String>();
        boolean supported = true;
        boolean recorded;
        boolean clearFails;
        String key;
        String registration = "registration";

        public boolean isSupported() {
            return supported;
        }

        public String createPasskey(String json) {
            throw new UnsupportedOperationException();
        }

        public String getPasskey(String json) {
            throw new UnsupportedOperationException();
        }

        public boolean isRestoreSupported() {
            return supported;
        }

        public synchronized String createRestoreKey(String json, boolean cloudBackup) {
            calls.add("create " + json + " backup=" + cloudBackup);
            key = "key";
            return registration;
        }

        public synchronized String getRestoreKey(String json) {
            calls.add("get " + json);
            return key == null ? null : "assertion";
        }

        public synchronized void clearRestoreKey() throws WebAuthnException {
            calls.add("clear");
            if (clearFails) {
                throw new WebAuthnException(WebAuthnException.TRANSPORT_ERROR, "clear failed");
            }
            key = null;
        }

        public synchronized boolean isRestoreKeyRecorded() {
            return recorded;
        }

        public synchronized void setRestoreKeyRecorded(boolean r) {
            recorded = r;
        }
    }

    /// A server recording every call; `accepts` decides the sign-in.
    static final class FakeServer implements RestoreCredentials.Server {
        final List<String> calls = new ArrayList<String>();
        boolean accepts = true;
        boolean offline;

        public synchronized String creationOptions() {
            calls.add("creationOptions");
            return "create-options";
        }

        public synchronized void register(String json) {
            calls.add("register " + json);
        }

        public synchronized String requestOptions() throws IOException {
            calls.add("requestOptions");
            if (offline) {
                throw new IOException("no network");
            }
            return "request-options";
        }

        public synchronized void revoke(String credentialId) {
            calls.add("revoke " + credentialId);
        }

        public synchronized boolean signIn(String json) throws IOException {
            calls.add("signIn " + json);
            return accepts;
        }
    }

    private FakeDevice device;
    private FakeServer server;

    @BeforeEach
    public void install() {
        device = new FakeDevice();
        server = new FakeServer();
        com.codename1.io.Preferences.delete("cn1.restoreKey.user");
        com.codename1.io.Preferences.delete("cn1.restoreKey.id");
        WebAuthnClient.setProvider(device);
        RestoreCredentials.setServer(server);
        RestoreCredentials.setCloudBackup(true);
    }

    @AfterEach
    public void uninstall() {
        WebAuthnClient.setProvider(null);
        RestoreCredentials.setServer(null);
        RestoreCredentials.setCloudBackup(true);
    }

    @Test
    public void signedInCreatesTheKeyOnce() throws Exception {
        assertTrue(await(RestoreCredentials.signedIn()));
        assertEquals("[creationOptions, register registration]", server.calls.toString());
        assertEquals("[create create-options backup=true]", device.calls.toString());
        assertTrue(device.recorded);
        // Every later sign-in -- and every token refresh that reports one -- is free.
        assertFalse(await(RestoreCredentials.signedIn()));
        assertEquals(2, server.calls.size());
    }

    @Test
    public void cloudBackupCanBeTurnedOff() throws Exception {
        RestoreCredentials.setCloudBackup(false);
        await(RestoreCredentials.signedIn());
        assertEquals("[create create-options backup=false]", device.calls.toString());
    }

    @Test
    public void restoreSignsInAndMakesThisDevicesOwnKey() throws Exception {
        // The new device: the old one's key came over in the backup, and this
        // installation has not recorded a key of its own.
        device.key = "old";
        assertTrue(await(RestoreCredentials.restore()));
        assertEquals("[requestOptions, signIn assertion, creationOptions, register registration]",
                server.calls.toString());
        assertTrue(device.recorded);
    }

    @Test
    public void restoreWithoutAKeyIsAnOrdinaryFirstLaunch() throws Exception {
        assertFalse(await(RestoreCredentials.restore()));
        assertEquals("[requestOptions]", server.calls.toString());
        assertEquals("[get request-options]", device.calls.toString());
    }

    @Test
    public void aKeyTheServerRefusesIsDeleted() throws Exception {
        device.key = "revoked";
        server.accepts = false;
        assertFalse(await(RestoreCredentials.restore()));
        assertEquals("[get request-options, clear]", device.calls.toString());
    }

    @Test
    public void signedOutClearsTheKeyAndTheMarker() throws Exception {
        await(RestoreCredentials.signedIn());
        assertTrue(await(RestoreCredentials.signedOut()));
        assertFalse(device.recorded);
        assertTrue(device.calls.contains("clear"));
        // So the next sign-in makes a key again.
        assertTrue(await(RestoreCredentials.signedIn()));
    }

    @Test
    public void noNetworkIsASignedOutLaunchAndKeepsTheKey() throws Exception {
        device.key = "old";
        server.offline = true;
        assertFalse(await(RestoreCredentials.restore()));
        assertFalse(device.calls.contains("clear"));
    }

    @Test
    public void anotherUserGetsAKeyOfTheirOwn() throws Exception {
        assertTrue(await(RestoreCredentials.signedIn("alice")));
        assertFalse(await(RestoreCredentials.signedIn("alice")));
        // Bob signs in without Alice signing out: Alice's key must go.
        assertTrue(await(RestoreCredentials.signedIn("bob")));
        assertEquals(2, java.util.Collections.frequency(server.calls, "creationOptions"));
        assertTrue(device.calls.contains("clear"));
        assertFalse(await(RestoreCredentials.signedIn("bob")));
    }

    @Test
    public void aFailedClearKeepsTheMarkerSoSignOutTriesAgain() throws Exception {
        await(RestoreCredentials.signedIn());
        device.clearFails = true;
        awaitError(RestoreCredentials.signedOut());
        assertTrue(device.recorded);
    }

    @Test
    public void signOutRevokesTheKeyOnTheServer() throws Exception {
        device.registration = "{\"id\":\"k1\"}";
        await(RestoreCredentials.signedIn());
        await(RestoreCredentials.signedOut());
        assertTrue(server.calls.contains("revoke k1"));
        assertTrue(device.calls.contains("clear"));
    }

    @Test
    public void aRefusedKeyThatCannotBeDeletedStillAnswersFalse() throws Exception {
        device.key = "revoked";
        device.clearFails = true;
        server.accepts = false;
        assertFalse(await(RestoreCredentials.restore()));
    }

    @Test
    public void nothingHappensWithoutAServer() throws Exception {
        RestoreCredentials.setServer(null);
        assertFalse(await(RestoreCredentials.restore()));
        assertFalse(await(RestoreCredentials.signedIn()));
        assertTrue(device.calls.isEmpty());
    }

    @Test
    public void everyCallAnswersFalseWhereRestoreKeysDoNotExist() throws Exception {
        device.supported = false;
        assertFalse(RestoreCredentials.isSupported());
        assertFalse(await(RestoreCredentials.restore()));
        assertFalse(await(RestoreCredentials.signedIn()));
        assertFalse(await(RestoreCredentials.signedOut()));
        WebAuthnClient.setProvider(null);
        assertFalse(await(RestoreCredentials.restore()));
        assertEquals(WebAuthnException.NOT_IMPLEMENTED,
                awaitError(RestoreCredentials.createKey("{}")).getError());
        assertTrue(device.calls.isEmpty());
        assertTrue(server.calls.isEmpty());
    }

    private static <V> V await(AsyncResource<V> r) throws InterruptedException {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<V> ok = new AtomicReference<V>();
        final AtomicReference<Throwable> bad = new AtomicReference<Throwable>();
        r.ready(new SuccessCallback<V>() {
            public void onSucess(V value) {
                ok.set(value);
                latch.countDown();
            }
        }).except(new SuccessCallback<Throwable>() {
            public void onSucess(Throwable t) {
                bad.set(t);
                latch.countDown();
            }
        });
        if (!latch.await(15, TimeUnit.SECONDS)) {
            fail("AsyncResource never completed within 15 s");
        }
        if (bad.get() != null) {
            throw new AssertionError("Expected success but got " + bad.get(), bad.get());
        }
        return ok.get();
    }

    private static WebAuthnException awaitError(AsyncResource<?> r) throws InterruptedException {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<Throwable> bad = new AtomicReference<Throwable>();
        r.except(new SuccessCallback<Throwable>() {
            public void onSucess(Throwable t) {
                bad.set(t);
                latch.countDown();
            }
        });
        if (!latch.await(15, TimeUnit.SECONDS)) {
            fail("AsyncResource never errored within 15 s");
        }
        Throwable t = bad.get();
        if (!(t instanceof WebAuthnException)) {
            throw new AssertionError("Expected a WebAuthnException, got " + t, t);
        }
        return (WebAuthnException) t;
    }

    /// Only a refusal is a reason to give up the key.
    @Test
    void anAnswerThatSaysNothingIsNoRefusal() throws Exception {
        String url = "https://restore.example.com";
        RestoreCredentials.BackendServer server = new RestoreCredentials.BackendServer(url);
        com.codename1.testing.TestCodenameOneImplementation mocks =
                com.codename1.testing.TestCodenameOneImplementation.getInstance();
        final AtomicReference<String> body = new AtomicReference<String>();
        mocks.setNetworkMockHandler(c -> c.respond(200, "OK", body.get().getBytes()));
        try {
            for (String nothing : new String[] {"", "{\"authenticated\":", "<html></html>"}) {
                body.set(nothing);
                org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> server.signIn("x"), nothing);
            }
            body.set("{\"authenticated\":false}");
            assertFalse(server.signIn("x"));
            body.set("{\"authenticated\":true}");
            assertTrue(server.signIn("x"));
        } finally {
            mocks.clearNetworkMocks();
        }
    }

    /// The cause is what a log of it needs.
    @Test
    void aLostConnectionSaysWhy() {
        RestoreCredentials.BackendServer server = new RestoreCredentials.BackendServer("https://restore.example.com");
        com.codename1.testing.TestCodenameOneImplementation mocks =
                com.codename1.testing.TestCodenameOneImplementation.getInstance();
        mocks.setConnectionResponseProvider(url -> {
            throw RestoreCredentialsTest.<RuntimeException>unchecked(new IOException("cable cut"));
        });
        try {
            IOException error = org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                    () -> server.signIn("x"));
            assertTrue(error.getMessage().contains("cable cut"), error.getMessage());
            assertTrue(error.getCause() instanceof IOException);
        } finally {
            mocks.setConnectionResponseProvider(null);
        }
    }

    /// The connection broke in the middle of what the server said.
    @Test
    void aRefusalStandsAlsoWithoutItsText() throws Exception {
        RestoreCredentials.BackendServer server = new RestoreCredentials.BackendServer("https://restore.example.com");
        com.codename1.testing.TestCodenameOneImplementation mocks =
                com.codename1.testing.TestCodenameOneImplementation.getInstance();
        int[] status = {503};
        mocks.setNetworkMockHandler(c -> {
            c.respond(status[0], "no", "a page".getBytes());
            c.failReading(new IOException());
        });
        try {
            IOException error = org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                    () -> server.signIn("x"));
            assertTrue(error.getMessage().contains("503"), error.getMessage());
            status[0] = 401;
            assertFalse(server.signIn("x"));
            status[0] = 200;
            error = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> server.signIn("x"));
            assertTrue(error.getMessage().contains("java.io.IOException"), error.getMessage());
        } finally {
            mocks.clearNetworkMocks();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T unchecked(Throwable any) throws T {
        throw (T) any;
    }
}
