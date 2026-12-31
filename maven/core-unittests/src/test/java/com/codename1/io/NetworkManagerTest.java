/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.io;

import com.codename1.junit.EdtTest;
import com.codename1.junit.FormTest;
import com.codename1.testing.TestCodenameOneImplementation;
import com.codename1.ui.Display;
import com.codename1.ui.events.ActionListener;
import com.codename1.io.Storage;
import com.codename1.io.Util;
import com.codename1.util.AsyncResource;
import java.io.InputStream;
import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Vector;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NetworkManagerTest extends com.codename1.junit.UITestBase {
    private NetworkManager manager;

    @BeforeEach
    void setUp() throws Exception {
        super.setUpDisplay();
        Storage.setStorageInstance(null);
        manager = NetworkManager.getInstance();
        resetManagerState();
    }

    @AfterEach
    void tearDown() throws Exception {
        resetManagerState();
        Storage.setStorageInstance(null);
        implementation.clearNetworkMocks();
        super.tearDownDisplay();
    }

    @Test
    void autoDetectUrlMutators() {
        NetworkManager.setAutoDetectURL("https://example.com/ping");
        assertEquals("https://example.com/ping", NetworkManager.getAutoDetectURL());
    }

    @Test
    void addDefaultHeaderStoresValue() throws Exception {
        manager.addDefaultHeader("X-Test", "value");
        Field headersField = NetworkManager.class.getDeclaredField("userHeaders");
        headersField.setAccessible(true);
        Object headers = headersField.get(manager);
        assertNotNull(headers);
        assertEquals("value", ((java.util.Hashtable) headers).get("X-Test"));
    }

    @FormTest
    void errorListenersReceiveEvents() {
        Util.setImplementation(implementation);
        AtomicInteger invocations = new AtomicInteger();
        ActionListener<NetworkEvent> listener = evt -> {
            invocations.incrementAndGet();
            evt.consume();
        };
        manager.addErrorListener(listener);
        boolean consumed = manager.handleErrorCode(new ConnectionRequest(), 404, "Not Found");
        assertTrue(consumed);
        assertEquals(1, invocations.get());
    }

    @FormTest
    void progressListenersTrackUpdates() {
        AtomicInteger lengths = new AtomicInteger();
        ActionListener<NetworkEvent> listener = evt -> lengths.addAndGet(evt.getLength());
        manager.addProgressListener(listener);
        manager.fireProgressEvent(new ConnectionRequest(), NetworkEvent.PROGRESS_TYPE_OUTPUT, 50, 10);
        assertEquals(50, lengths.get());
        assertTrue(manager.hasProgressListeners());
        manager.removeProgressListener(listener);
        assertFalse(manager.hasProgressListeners());
    }

    @Test
    void removeProgressListenerClearsDispatcher() {
        ActionListener<NetworkEvent> listener = evt -> {};
        manager.addProgressListener(listener);
        assertTrue(manager.hasProgressListeners());
        manager.removeProgressListener(listener);
        assertFalse(manager.hasProgressListeners());
    }

    @Test
    void setTimeoutDelegatesWhenSupported() {
        manager.setTimeout(1234);
        assertTrue(implementation.wasTimeoutInvoked());
        assertEquals(1234, implementation.getTimeoutValue());
    }

    @Test
    void setTimeoutStoresValueWhenUnsupported() throws Exception {
        implementation = new TestCodenameOneImplementation(false);
        Util.setImplementation(implementation);
        manager = NetworkManager.getInstance();
        resetManagerState();

        manager.setTimeout(4321);
        Field timeoutField = NetworkManager.class.getDeclaredField("timeout");
        timeoutField.setAccessible(true);
        assertEquals(4321, timeoutField.getInt(manager));
    }

    @Test
    void assignToThreadRecordsMapping() throws Exception {
        manager.assignToThread(MockConnectionRequest.class, 2);
        Field assignField = NetworkManager.class.getDeclaredField("threadAssignements");
        assignField.setAccessible(true);
        java.util.Hashtable table = (java.util.Hashtable) assignField.get(manager);
        assertEquals(2, table.get(MockConnectionRequest.class.getName()));
    }

    @Test
    void enumerateQueueReturnsSnapshot() throws Exception {
        Vector pending = getPendingQueue();
        ConnectionRequest first = new ConnectionRequest();
        ConnectionRequest second = new ConnectionRequest();
        pending.addElement(first);
        pending.addElement(second);

        Enumeration enumeration = manager.enumurateQueue();
        assertTrue(enumeration.hasMoreElements());
        assertSame(first, enumeration.nextElement());
        assertSame(second, enumeration.nextElement());
        assertFalse(enumeration.hasMoreElements());
    }

    @Test
    void isQueueIdleReflectsCurrentRequest() throws Exception {
        Vector pending = getPendingQueue();
        pending.clear();
        assertTrue(manager.isQueueIdle());

        NetworkManager.NetworkThread thread = manager.new NetworkThread();
        Object array = Array.newInstance(thread.getClass(), 1);
        Array.set(array, 0, thread);
        Field threadsField = NetworkManager.class.getDeclaredField("networkThreads");
        threadsField.setAccessible(true);
        threadsField.set(manager, array);
        assertTrue(manager.isQueueIdle());

        Field currentRequestField = thread.getClass().getDeclaredField("currentRequest");
        currentRequestField.setAccessible(true);
        currentRequestField.set(thread, new ConnectionRequest());
        assertFalse(manager.isQueueIdle());
    }

    @Test
    void vpnDelegatesToImplementation() {
        implementation.setVPNState(true, true);
        assertTrue(manager.isVPNDetectionSupported());
        assertTrue(manager.isVPNActive());

        implementation.setVPNState(false, false);
        assertFalse(manager.isVPNDetectionSupported());
        assertFalse(manager.isVPNActive());
    }

    @Test
    void apDelegatesToImplementation() {
        implementation.setAccessPoints(new String[]{"wifi"},
                Collections.singletonMap("wifi", NetworkManager.ACCESS_POINT_TYPE_WLAN),
                Collections.singletonMap("wifi", "WiFi"));
        manager.setCurrentAccessPoint("wifi");
        assertTrue(manager.isAPSupported());
        assertArrayEquals(new String[]{"wifi"}, manager.getAPIds());
        assertEquals(NetworkManager.ACCESS_POINT_TYPE_WLAN, manager.getAPType("wifi"));
        assertEquals("WiFi", manager.getAPName("wifi"));
    }

    @FormTest
    void testAddToQueueAsync() throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<ConnectionRequest> result = new AtomicReference<>();
        final AtomicReference<Throwable> error = new AtomicReference<>();

        ConnectionRequest req = new ConnectionRequest() {
            @Override
            protected void readResponse(InputStream input) throws IOException {
                // do nothing
            }
        };
        req.setUrl("http://example.com/async");
        req.setPost(false);

        TestCodenameOneImplementation.getInstance().addNetworkMockResponse("http://example.com/async", 200, "OK", new byte[0]);

        AsyncResource<ConnectionRequest> res = manager.addToQueueAsync(req);
        res.ready(r -> {
            result.set(r);
            latch.countDown();
        });
        res.except(e -> {
            error.set(e);
            latch.countDown();
        });

        try {
            waitFor(latch, 2000);
        } catch (AssertionError e) {
            // Retry with explicit loop just in case waitFor is not behaving as expected with threads
            long start = System.currentTimeMillis();
            while (latch.getCount() > 0) {
                if (System.currentTimeMillis() - start > 2000) {
                    throw new AssertionError("Timed out waiting for async request");
                }
                com.codename1.ui.DisplayTest.flushEdt();
                try {
                    Thread.sleep(10);
                } catch (InterruptedException ex) {}
            }
        }

        assertNull(error.get());
        assertSame(req, result.get());
        assertTrue(req.complete);
    }

    @FormTest
    void pingReturnsTrueWhenServerResponds() {
        TestCodenameOneImplementation.getInstance().addNetworkMockResponse(
                "http://example.com/health", 200, "OK", new byte[0]);
        assertTrue(manager.ping("http://example.com/health", 5000));
    }

    @FormTest
    void pingReturnsTrueOn404() {
        TestCodenameOneImplementation.getInstance().addNetworkMockResponse(
                "http://example.com/missing", 404, "Not Found", new byte[0]);
        assertTrue(manager.ping("http://example.com/missing", 5000));
    }

    @Test
    void pingNullUrlThrows() {
        assertThrows(IllegalArgumentException.class, () -> manager.ping(null, 1000));
    }

    @FormTest
    void testAddToQueueAndWait() throws Exception {
        final ConnectionRequest req = new ConnectionRequest() {
            @Override
            protected void readResponse(InputStream input) throws IOException {
                // do nothing
            }
        };
        req.setUrl("http://example.com/wait");
        req.setPost(false);

        TestCodenameOneImplementation.getInstance().addNetworkMockResponse("http://example.com/wait", 200, "OK", new byte[0]);

        manager.addToQueueAndWait(req);

        assertTrue(req.complete);
    }

    // A request's failure ends only its own wait. Both waiters took ANY request's error event
    // for the end of theirs, so a request failing beside a slower one failed the slower one's
    // AsyncResource with the other's error, and returned addToQueueAndWait() before the slower
    // request had finished.
    @FormTest
    void anotherRequestsFailureLeavesAnAsyncRequestRunning() throws Exception {
        manager.updateThreadCount(2);
        final CountDownLatch reading = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final ConnectionRequest slow = slowRequest("http://example.com/slow-async", reading, release);
        final AsyncResource<ConnectionRequest> res = manager.addToQueueAsync(slow);
        final AtomicReference<ConnectionRequest> failed = consumeNetworkErrors();
        try {
            pumpUntil(() -> reading.getCount() == 0, "the slow request never started reading");

            final ConnectionRequest failing = failingRequest("http://example.com/fails-async");
            manager.addToQueue(failing);
            pumpUntil(() -> failed.get() == failing, "the failing request never reported");
            assertFalse(res.isDone(), "another request's failure ended this one: " + describe(res));
        } finally {
            // also when it failed: a request still running reports to the next test's listeners
            release.countDown();
            pumpUntil(() -> slow.complete, "the slow request never finished");
        }
        pumpUntil(res::isDone, "the slow request was never reported");
        assertSame(slow, res.get());
    }

    @FormTest
    void anotherRequestsFailureDoesNotEndAWait() throws Exception {
        manager.updateThreadCount(2);
        final CountDownLatch reading = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final ConnectionRequest slow = slowRequest("http://example.com/slow-wait", reading, release);
        final AtomicReference<AtomicReference<ConnectionRequest>> reported =
                new AtomicReference<AtomicReference<ConnectionRequest>>(new AtomicReference<ConnectionRequest>());
        final ConnectionRequest failing = failingRequest("http://example.com/fails-wait");
        final AtomicBoolean returned = new AtomicBoolean();
        Thread driver = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (reading.await(10, TimeUnit.SECONDS)) {
                        // the waiter is registered once its request runs, so this comes after it
                        AtomicReference<ConnectionRequest> failed = consumeNetworkErrors();
                        reported.set(failed);
                        manager.addToQueue(failing);
                        long until = System.currentTimeMillis() + 10000;
                        while (failed.get() != failing && System.currentTimeMillis() < until) {
                            Thread.sleep(10);
                        }
                        // the old waiter returned within one 30 ms poll of the other's error
                        until = System.currentTimeMillis() + 500;
                        while (!returned.get() && System.currentTimeMillis() < until) {
                            Thread.sleep(10);
                        }
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } finally {
                    release.countDown();
                }
            }
        });
        driver.start();
        manager.addToQueueAndWait(slow);
        // before the driver is told, which then releases it
        boolean releasedFirst = release.getCount() == 0;
        returned.set(true);
        driver.join(15000);
        assertSame(failing, reported.get().get(), "the failing request never reported");
        assertTrue(releasedFirst, "addToQueueAndWait() returned on another request's failure");
        assertTrue(slow.complete);
    }

    private static ConnectionRequest slowRequest(String url, final CountDownLatch reading,
            final CountDownLatch release) {
        ConnectionRequest slow = new ConnectionRequest() {
            @Override
            protected void readResponse(InputStream input) throws IOException {
                reading.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    throw new IOException(ex.toString());
                }
            }
        };
        slow.setUrl(url);
        slow.setPost(false);
        TestCodenameOneImplementation.getInstance().addNetworkMockResponse(url, 200, "OK", new byte[]{'x'});
        return slow;
    }

    // a request whose connection throws, reported to the global error listeners
    private static ConnectionRequest failingRequest(String url) {
        ConnectionRequest failing = new ConnectionRequest();
        failing.setUrl(url);
        failing.setPost(false);
        failing.setHttpMethod("GET");
        TestCodenameOneImplementation.getInstance().createConnection(url)
                .failOnNextHttpMethod(new IOException("connection refused"));
        return failing;
    }

    // an application's global error handler, which keeps the retry dialog away; registered
    // after the waiter, which a consumed event no longer reaches
    private AtomicReference<ConnectionRequest> consumeNetworkErrors() {
        final AtomicReference<ConnectionRequest> failed = new AtomicReference<ConnectionRequest>();
        manager.addErrorListener(new ActionListener<NetworkEvent>() {
            @Override
            public void actionPerformed(NetworkEvent e) {
                e.consume();
                failed.set(e.getConnectionRequest());
            }
        });
        return failed;
    }

    private static String describe(AsyncResource<ConnectionRequest> res) {
        final String[] why = new String[1];
        res.except(new com.codename1.util.SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                why[0] = String.valueOf(t);
            }
        });
        return why[0] == null ? "done" : why[0];
    }

    private static void pumpUntil(java.util.function.BooleanSupplier condition, String failure) {
        long until = System.currentTimeMillis() + 10000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > until) {
                fail(failure);
            }
            com.codename1.ui.DisplayTest.flushEdt();
            try {
                Thread.sleep(10);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                fail(failure);
            }
        }
    }

    private Vector getPendingQueue() throws Exception {
        Field pendingField = NetworkManager.class.getDeclaredField("pending");
        pendingField.setAccessible(true);
        return (Vector) pendingField.get(manager);
    }

    private void resetManagerState() throws Exception {
        // Stop the workers before forgetting them. Clearing the fields alone left
        // them alive and draining the shared queue beside the next start()'s, so
        // every later test class ran with several network threads -- which made
        // TelemetryTest's retry race fail on CI.
        manager.shutdown();
        Field runningField = NetworkManager.class.getDeclaredField("running");
        runningField.setAccessible(true);
        runningField.setBoolean(manager, false);

        Field networkThreadsField = NetworkManager.class.getDeclaredField("networkThreads");
        networkThreadsField.setAccessible(true);
        networkThreadsField.set(manager, null);

        Field errorField = NetworkManager.class.getDeclaredField("errorListeners");
        errorField.setAccessible(true);
        errorField.set(manager, null);

        Field progressField = NetworkManager.class.getDeclaredField("progressListeners");
        progressField.setAccessible(true);
        progressField.set(manager, null);

        Field autoDetectedField = NetworkManager.class.getDeclaredField("autoDetected");
        autoDetectedField.setAccessible(true);
        autoDetectedField.setBoolean(manager, false);

        Field threadAssignments = NetworkManager.class.getDeclaredField("threadAssignements");
        threadAssignments.setAccessible(true);
        ((java.util.Hashtable) threadAssignments.get(manager)).clear();

        Field timeoutField = NetworkManager.class.getDeclaredField("timeout");
        timeoutField.setAccessible(true);
        timeoutField.setInt(manager, 300000);

        // two tests run two network threads; NetworkManager is a singleton, so without
        // this every later test class in the fork would start two as well
        Field threadCountField = NetworkManager.class.getDeclaredField("threadCount");
        threadCountField.setAccessible(true);
        threadCountField.setInt(manager, 1);

        getPendingQueue().clear();
    }

    private static class MockConnectionRequest extends ConnectionRequest {
    }

    @FormTest
    public void testKillAndWait() {
        manager.start();
        ConnectionRequest req = new ConnectionRequest();
        req.setUrl("http://example.com/kill");

        // This will invoke KillWaitingClass logic
        manager.killAndWait(req);

        assertTrue(req.isKilled());
    }
}
