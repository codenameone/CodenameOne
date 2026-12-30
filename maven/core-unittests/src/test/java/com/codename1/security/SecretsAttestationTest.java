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
package com.codename1.security;

import com.codename1.io.NetworkGuardTestAccess;
import com.codename1.junit.UITestBase;
import com.codename1.security.shield.AppShield;
import com.codename1.security.shield.AppShieldTestAccess;
import com.codename1.security.shield.PinSet;
import com.codename1.security.shield.ShieldConfig;
import com.codename1.security.shield.ShieldSignal;
import com.codename1.security.shield.ShieldStatus;
import com.codename1.security.shield.ShieldToken;
import com.codename1.security.shield.spi.EngineContext;
import com.codename1.security.shield.spi.ShieldEngine;
import com.codename1.security.shield.spi.ShieldEngineRegistry;
import com.codename1.security.shield.spi.ShieldEngineTestAccess;
import com.codename1.testing.TestCodenameOneImplementation;
import com.codename1.ui.Display;
import com.codename1.ui.DisplayTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What {@link Secrets} sends the vault, with and without an App Shield engine. */
class SecretsAttestationTest extends UITestBase {

    private static final long TIMEOUT_MS = 20000L;
    private static final String SECURE = "https://vault.test/secrets";
    private static final String TOKEN_FIELD = "\"attestToken\":\"the-token\"";

    private FakeEngine engine;

    @BeforeEach
    void setUpVault() {
        resetShield();
        engine = new FakeEngine();
        Display.getInstance().setProperty("build_key", "the-build-key");
        Display.getInstance().setProperty("package_name", "com.example.app");
        useEndpoint(SECURE);
    }

    @AfterEach
    void tearDownVault() {
        engine.mayInitialize.countDown();
        TestCodenameOneImplementation.getInstance().clearNetworkMocks();
        Display.getInstance().setProperty("build_key", null);
        Display.getInstance().setProperty("package_name", null);
        Display.getInstance().setProperty("secrets.cloud.endpoint", null);
        resetShield();
    }

    @Test
    void aShieldedBuildSendsItsTokenBesideTheBuildKey() throws Exception {
        startShield();
        String body = fetchOnAThread(SECURE);
        assertTrue(body.contains(TOKEN_FIELD), body);
        assertTrue(body.contains("\"buildKey\":\"the-build-key\""), body);
        assertTrue(body.contains("\"name\":\"maps.key\""), body);
    }

    @Test
    void aBuildWithNoEngineSendsWhatItAlwaysSent() throws Exception {
        assertEquals("{\"buildKey\":\"the-build-key\",\"packageName\":\"com.example.app\","
                + "\"name\":\"maps.key\"}", fetchOnAThread(SECURE));
    }

    @Test
    void theTokenNeverTravelsInTheClear() throws Exception {
        startShield();
        String plain = "http://vault.test/secrets";
        useEndpoint(plain);
        assertNoToken(fetchOnAThread(plain));
        assertEquals(0, engine.fetches, "and none is asked for");
    }

    @Test
    void anEngineWithNoTokenDoesNotStopTheFetch() throws Exception {
        engine.status = ShieldStatus.REJECTED;
        startShield();
        assertNoToken(fetchOnAThread(SECURE));
    }

    @Test
    void anEngineThatThrowsDoesNotStopTheFetch() throws Exception {
        engine.failure = new IllegalStateException("engine is broken");
        startShield();
        assertNoToken(fetchOnAThread(SECURE));
    }

    /** All background tasks share one thread, so waiting there for another one never ends. */
    @Test
    void aFetchFromABackgroundTaskFinishes() throws Exception {
        startShield();
        final Fetch fetch = new Fetch();
        Display.getInstance().scheduleBackgroundTask(fetch);
        fetch.await();
        assertTrue(lastBody(SECURE).contains(TOKEN_FIELD));
    }

    /** The EDT must stay free while the engine works: attesting may dispatch to it. */
    @Test
    void aFetchFromTheEdtKeepsTheEdtRunning() throws Exception {
        engine.needsEdt = true;
        startShield();
        Fetch fetch = new Fetch();
        Display.getInstance().callSerially(fetch);
        fetch.await();
        assertTrue(engine.edtAnswered, "the EDT was blocked while the engine waited for it");
        assertTrue(lastBody(SECURE).contains(TOKEN_FIELD));
    }

    /** Asked before it is initialized, the engine has no token and the fetch goes without. */
    @Test
    void aFetchDuringStartupWaitsForTheShield() throws Exception {
        engine.mayInitialize = new CountDownLatch(1);
        ShieldEngineRegistry.setEngine(engine);
        Thread init = new Thread(new Runnable() {
            public void run() {
                AppShield.init(new ShieldConfig());
            }
        }, "secrets-test-init");
        init.setDaemon(true);
        init.start();
        assertTrue(engine.initializing.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

        Fetch fetch = new Fetch();
        Thread caller = new Thread(fetch, "secrets-test-fetch");
        caller.setDaemon(true);
        caller.start();
        assertFalse(fetch.done.await(300L, TimeUnit.MILLISECONDS), "it has to wait");

        engine.mayInitialize.countDown();
        fetch.await();
        assertTrue(lastBody(SECURE).contains(TOKEN_FIELD));
    }

    private void startShield() {
        ShieldEngineRegistry.setEngine(engine);
        AppShield.init(new ShieldConfig());
    }

    private static void resetShield() {
        NetworkGuardTestAccess.reset();
        ShieldEngineTestAccess.reset();
        AppShieldTestAccess.reset();
    }

    private static void useEndpoint(String url) {
        Display.getInstance().setProperty("secrets.cloud.endpoint", url);
        TestCodenameOneImplementation.getInstance().addNetworkMockResponse(url + "/fetch",
                200, "OK", "{\"value\":\"the-secret\"}".getBytes(StandardCharsets.UTF_8));
    }

    private static void assertNoToken(String body) {
        assertFalse(body.contains("attestToken"), body);
        assertTrue(body.contains("\"buildKey\":\"the-build-key\""), body);
    }

    private static String fetchOnAThread(String endpoint) throws Exception {
        Fetch fetch = new Fetch();
        Thread t = new Thread(fetch, "secrets-test-fetch");
        t.setDaemon(true);
        t.start();
        fetch.await();
        return lastBody(endpoint);
    }

    private static String lastBody(String endpoint) {
        String body = null;
        for (TestCodenameOneImplementation.TestConnection c
                : TestCodenameOneImplementation.getInstance().getConnections()) {
            if (c.getUrl().equals(endpoint + "/fetch")) {
                body = new String(c.getOutputData(), StandardCharsets.UTF_8);
            }
        }
        return body;
    }

    private static final class Fetch implements Runnable {
        private final CountDownLatch done = new CountDownLatch(1);
        private final AtomicReference<String> value = new AtomicReference<String>();

        public void run() {
            try {
                value.set(Secrets.refresh("maps.key"));
            } finally {
                done.countDown();
            }
        }

        void await() throws Exception {
            long deadline = System.currentTimeMillis() + TIMEOUT_MS;
            while (!done.await(10L, TimeUnit.MILLISECONDS)
                    && System.currentTimeMillis() < deadline) {
                DisplayTest.flushEdt();
            }
            assertEquals(0L, done.getCount(), "the fetch never finished");
            assertEquals("the-secret", value.get());
        }
    }

    private static final class FakeEngine implements ShieldEngine {
        private final CountDownLatch initializing = new CountDownLatch(1);
        private volatile CountDownLatch mayInitialize = new CountDownLatch(0);
        private volatile boolean initialized;
        private volatile ShieldStatus status = ShieldStatus.OK;
        private volatile RuntimeException failure;
        private volatile int fetches;
        private volatile boolean needsEdt;
        private volatile boolean edtAnswered;

        public String getName() {
            return "secrets-test-engine";
        }

        public boolean isAvailable() {
            return true;
        }

        public void initialize(EngineContext ctx, ShieldConfig config) {
            initializing.countDown();
            try {
                mayInitialize.await(TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            initialized = true;
        }

        public ShieldToken fetchToken(String bindingData) {
            fetches++;
            if (needsEdt) {
                final CountDownLatch onEdt = new CountDownLatch(1);
                Display.getInstance().callSerially(new Runnable() {
                    public void run() {
                        onEdt.countDown();
                    }
                });
                try {
                    edtAnswered = onEdt.await(5L, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (failure != null) {
                throw failure;
            }
            return new ShieldToken("the-token",
                    initialized ? status : ShieldStatus.NOT_INITIALIZED,
                    System.currentTimeMillis(), 300000L, bindingData);
        }

        public ShieldToken getCachedToken() {
            return null;
        }

        public boolean verifyPins(String host, String[] spkiDigests, String[] certDigests) {
            return true;
        }

        public PinSet getPinSet() {
            return PinSet.EMPTY;
        }

        public ShieldSignal[] collectSignals() {
            return new ShieldSignal[0];
        }

        public void invalidate() {
        }

        public void shutdown() {
        }
    }
}
