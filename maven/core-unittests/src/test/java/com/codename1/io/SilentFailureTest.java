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
package com.codename1.io;

import com.codename1.impl.HandlesSilentFailure;
import com.codename1.junit.EdtTest;
import com.codename1.junit.UITestBase;
import com.codename1.system.AppUpdates;
import com.codename1.ui.Display;
import com.codename1.payment.terminal.HttpTerminalTransport;
import com.codename1.payment.terminal.TerminalTransport;
import com.codename1.testing.TestUtils;
import org.junit.jupiter.api.AfterEach;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Failing silently is about the user. Whoever waits for the request hears of it.
class SilentFailureTest extends UITestBase {
    private static final String URL = "https://silent.example.com/x";

    private static final class Handler extends ConnectionRequest implements HandlesSilentFailure {
        private final List<String> heard = new ArrayList<String>();

        Handler() {
            super(URL, false);
            setFailSilently(true);
        }

        @Override
        protected void handleException(Exception err) {
            heard.add(err.getMessage());
        }
    }

    @AfterEach
    void answerAgain() {
        implementation.setConnectionResponseProvider(null);
        implementation.clearNetworkMocks();
    }

    /// What the network manager does before it kills a request.
    private static void end(ConnectionRequest request, String why) {
        if (request.claimEnd()) {
            request.tellEnd(why, request.getId());
        }
    }

    private void refuseConnections() {
        implementation.setConnectionResponseProvider(url -> {
            throw SilentFailureTest.<RuntimeException>unchecked(new IOException("refused"));
        });
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T unchecked(Throwable any) throws T {
        throw (T) any;
    }

    @EdtTest
    void aRequestThatHandlesItIsTold() {
        refuseConnections();
        Handler request = new Handler();
        NetworkManager.getInstance().addToQueueAndWait(request);
        assertEquals(Arrays.asList("refused"), request.heard);
    }

    /// An error whose content is not read is the last word: whoever ends the
    /// request after that adds nothing. The other way round it is the same.
    @EdtTest
    void anErrorStatusIsTheEndOfIt() {
        final List<String> heard = new ArrayList<String>();
        for (final boolean endedFirst : new boolean[] {false, true}) {
            implementation.setNetworkMockHandler(connection -> connection.respond(500, "no", new byte[0]));
            class Request extends ConnectionRequest implements HandlesSilentFailure {
                Request() {
                    super(URL, false);
                    setFailSilently(true);
                    setReadResponseForErrors(false);
                }

                @Override
                protected void initConnection(Object connection) {
                    super.initConnection(connection);
                    if (endedFirst) {
                        end(this, "urgent");
                    }
                }

                @Override
                protected void handleErrorResponseCode(int code, String message) {
                    heard.add("status " + code);
                }

                @Override
                protected void handleException(Exception err) {
                    heard.add(err.getMessage());
                }
            }
            Request request = new Request();
            NetworkManager.getInstance().addToQueueAndWait(request);
            end(request, "too late");
        }
        flushSerialCalls();
        assertEquals(Arrays.asList("status 500", "urgent"), heard);
    }

    /// Without a network both requests of an update check, the policy's and the
    /// store's, answer at once and not when the timers for a stuck one go off.
    @EdtTest
    void anUpdateCheckAnswersWithoutANetwork() {
        String[] names = {"build_key", "package_name", "AppVersion"};
        String[] old = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            old[i] = Display.getInstance().getProperty(names[i], null);
            Display.getInstance().setProperty(names[i], "1.0");
        }
        try {
            refuseConnections();
            List<AppUpdates.UpdateInfo> told = new ArrayList<AppUpdates.UpdateInfo>();
            AppUpdates.check(told::add);
            assertTrue(waitUntil(() -> !told.isEmpty()));
            assertEquals(AppUpdates.LEVEL_NONE, told.get(0).getLevel());
        } finally {
            for (int i = 0; i < names.length; i++) {
                Display.getInstance().setProperty(names[i], old[i]);
            }
        }
    }

    /// The thread that watches the time ends the request, and what its own thread
    /// then stumbles over is not a second failure. One that was killed by whoever
    /// made it is none at all.
    @EdtTest
    void aTimeoutIsToldOnce() {
        Handler request = new Handler();
        final List<String> listener = new ArrayList<String>();
        request.addExceptionListener(event -> listener.add(event.getError().getMessage()));
        end(request, "The request timed out");
        request.kill();
        request.failedSilently(new IOException("closed"));
        flushSerialCalls();
        assertEquals(Arrays.asList("The request timed out"), request.heard);
        assertEquals(request.heard, listener);

        Handler killed = new Handler();
        killed.kill();
        killed.failedSilently(new IOException("closed"));
        assertTrue(killed.heard.isEmpty());
    }

    /// Where the platform has no timeout, a thread of ours watches. It gives up on
    /// a request whose own thread does not even react to that, and on that thread.
    @EdtTest
    void aRequestWithoutAnEndIsGivenUp() {
        final NetworkManager network = NetworkManager.getInstance();
        final int before = network.getTimeout();
        final AtomicBoolean over = new AtomicBoolean();
        final java.util.concurrent.atomic.AtomicInteger ends = new java.util.concurrent.atomic.AtomicInteger();
        final AtomicBoolean disposed = new AtomicBoolean();
        network.shutdownSync();
        implementation.setTimeoutSupported(false);
        network.setTimeout(200);
        try {
            network.start();
            implementation.setNetworkMockHandler(connection -> {
                while (URL.equals(connection.getUrl()) && !over.get()) {
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException deaf) {
                        continue;
                    }
                }
                connection.respond(200, "OK", new byte[] {1});
            });
            Handler request = new Handler();
            request.setDisposeOnCompletion(new com.codename1.ui.Dialog() {
                @Override
                public void dispose() {
                    disposed.set(true);
                }
            });
            com.codename1.ui.events.ActionListener<NetworkEvent> counter = event -> {
                if (event.getConnectionRequest() == request
                        && event.getProgressType() == NetworkEvent.PROGRESS_TYPE_COMPLETED) {
                    ends.incrementAndGet();
                }
            };
            network.addProgressListener(counter);
            try {
                network.addToQueue(request);
                assertTrue(waitUntil(() -> request.complete), "whoever waits for it waits for good");
                assertTrue(waitUntil(() -> disposed.get()), "its dialog stays");
                assertEquals(Arrays.asList("The request timed out"), request.heard);
                final List<Object> next = new ArrayList<Object>();
                ConnectionRequest other = new ConnectionRequest("https://other.example.com/", false);
                other.addResponseListener(next::add);
                network.addToQueue(other);
                assertTrue(waitUntil(() -> !next.isEmpty()), "nobody is left to make a request");
                // Its thread comes back after all.
                over.set(true);
                TestUtils.waitFor(100);
            } finally {
                network.removeProgressListener(counter);
            }
            assertEquals(1, ends.get());
        } finally {
            over.set(true);
            network.shutdownSync();
            // The thread that watches looks this often, and ends then.
            TestUtils.waitFor(100);
            network.setTimeout(before);
            implementation.setTimeoutSupported(true);
            network.start();
        }
    }

    /// The thread that watches the time can look just when the answer is there.
    @EdtTest
    void whatWasAnsweredDoesNotTimeOut() {
        implementation.addNetworkMockResponse(URL, 200, "OK", new byte[] {1});
        Handler request = new Handler();
        NetworkManager.getInstance().addToQueueAndWait(request);
        assertEquals(0, request.getTimeSinceLastActivity());
        end(request, "The request timed out");
        assertTrue(request.heard.isEmpty());
    }

    /// Nobody asked for the end of the request that makes way.
    @EdtTest
    void aRequestEndedByAnUrgentOneIsTold() {
        NetworkManager.getInstance().updateThreadCount(1);
        final ConnectionRequest urgent = new ConnectionRequest("https://urgent.example.com/", false);
        urgent.setPriority(ConnectionRequest.PRIORITY_CRITICAL);
        implementation.setNetworkMockHandler(connection -> {
            if (URL.equals(connection.getUrl())) {
                NetworkManager.getInstance().addToQueue(urgent);
            }
            connection.respond(200, "OK", new byte[] {1});
        });
        Handler request = new Handler();
        NetworkManager.getInstance().addToQueueAndWait(request);
        assertEquals(Arrays.asList("The request was ended by an urgent one"), request.heard);
    }

    private static ConnectionRequest urgent() {
        ConnectionRequest urgent = new ConnectionRequest("https://urgent.example.com/", false);
        urgent.setPriority(ConnectionRequest.PRIORITY_CRITICAL);
        return urgent;
    }

    /// The listeners have the answer, and the streams are still being closed.
    @EdtTest
    void aRequestThatWasAnsweredIsNotEnded() {
        NetworkManager.getInstance().updateThreadCount(1);
        implementation.setNetworkMockHandler(connection -> connection.respond(200, "OK", new byte[] {1}));
        final List<String> heard = java.util.Collections.synchronizedList(new ArrayList<String>());
        ConnectionRequest request = new ConnectionRequest(URL, false) {
            @Override
            protected boolean shouldAutoCloseResponse() {
                NetworkManager.getInstance().addToQueue(urgent(), false);
                return true;
            }
        };
        request.setFailSilently(true);
        request.addResponseListener(event -> heard.add("answer"));
        request.addExceptionListener(event -> heard.add(event.getError().getMessage()));
        NetworkManager.getInstance().addToQueueAndWait(request);
        TestUtils.waitFor(50);
        assertEquals(Arrays.asList("answer"), heard);
    }

    /// So is one that reads and fires by itself, as those of Rest do.
    @EdtTest
    void anAnswerThatASubclassFiresIsNotEndedEither() {
        for (final boolean endedFirst : new boolean[] {false, true}) {
            implementation.setNetworkMockHandler(connection -> connection.respond(200, "OK", new byte[] {1}));
            final List<String> heard = java.util.Collections.synchronizedList(new ArrayList<String>());
            ConnectionRequest request = new ConnectionRequest(URL, false) {
                @Override
                protected void readResponse(java.io.InputStream input) {
                    if (endedFirst) {
                        end(this, "The request timed out");
                    }
                    fireResponseListener(new NetworkEvent(this, new byte[] {2}));
                }

                @Override
                protected boolean shouldAutoCloseResponse() {
                    end(this, "The request timed out");
                    return true;
                }
            };
            request.setFailSilently(true);
            request.addResponseListener(event -> heard.add("answer"));
            request.addExceptionListener(event -> heard.add(event.getError().getMessage()));
            NetworkManager.getInstance().addToQueueAndWait(request);
            TestUtils.waitFor(50);
            assertEquals(Arrays.asList(endedFirst ? "The request timed out" : "answer"), heard);
        }
    }

    /// The server says that the file is still good, and it is not here any more.
    @EdtTest
    void anUnmodifiedFileThatIsGoneIsAFailure() {
        implementation.setNetworkMockHandler(connection -> connection.respond(304, "Same", new byte[0]));
        final List<String> heard = java.util.Collections.synchronizedList(new ArrayList<String>());
        ConnectionRequest request = new ConnectionRequest(URL, false);
        request.setCacheMode(ConnectionRequest.CachingMode.SMART);
        request.setDestinationStorage("silentGone");
        request.setFailSilently(true);
        request.addResponseListener(event -> heard.add("answer"));
        request.addExceptionListener(event -> heard.add("failure"));
        NetworkManager.getInstance().addToQueueAndWait(request);
        TestUtils.waitFor(50);
        assertEquals(Arrays.asList("failure"), heard);
    }

    /// A handler of the status with a bug, and one that reports by itself.
    @EdtTest
    void whatAHandlerReportsIsHeard() {
        final List<String> heard = java.util.Collections.synchronizedList(new ArrayList<String>());
        implementation.setNetworkMockHandler(connection -> connection.respond(500, "No", new byte[] {1}));
        ConnectionRequest status = new ConnectionRequest(URL, false) {
            @Override
            protected void handleErrorResponseCode(int code, String message) {
                throw new IllegalStateException("bug");
            }

            @Override
            protected void handleException(Exception err) {
                heard.add(err.getMessage());
            }
        };
        status.setReadResponseForErrors(false);
        NetworkManager.getInstance().addToQueueAndWait(status);
        assertEquals(Arrays.asList("bug"), heard);

        heard.clear();
        implementation.setNetworkMockHandler(connection -> connection.respond(200, "OK", new byte[] {1}));
        ConnectionRequest own = new ConnectionRequest(URL, false) {
            @Override
            protected void readResponse(java.io.InputStream input) {
                handleException(new IOException("not a picture"));
            }
        };
        own.setFailSilently(true);
        own.addExceptionListener(event -> heard.add(event.getError().getMessage()));
        NetworkManager.getInstance().addToQueueAndWait(own);
        TestUtils.waitFor(50);
        assertEquals(Arrays.asList("not a picture"), heard);
    }

    @EdtTest
    void aKilledJsonRequestIsAnswered() {
        implementation.setNetworkMockHandler(connection -> {
            pause(1000);
            connection.respond(200, "OK", "{}".getBytes());
        });
        final com.codename1.ui.events.ActionListener<NetworkEvent> killer =
                event -> event.getConnectionRequest().kill();
        final List<String> heard = new ArrayList<String>();
        NetworkManager.getInstance().addProgressListener(killer);
        try {
            final com.codename1.util.AsyncResource<java.util.Map<String, Object>> answer =
                    ConnectionRequest.fetchJSONAsync(URL);
            answer.except(error -> heard.add(error.getMessage()));
            assertTrue(waitUntil(() -> answer.isDone()));
        } finally {
            NetworkManager.getInstance().removeProgressListener(killer);
        }
        flushSerialCalls();
        assertEquals(Arrays.asList("The request was killed"), heard);
    }

    /// A listener may ask for another attempt. There is none, and nobody waits for it.
    /// This one does not fail silently: its own listener is told all the same.
    @EdtTest
    void aRetryOfAnEndedRequestLeavesNobodyWaiting() {
        for (final boolean silent : new boolean[] {true, false}) {
            NetworkManager.getInstance().updateThreadCount(1);
            final java.util.concurrent.atomic.AtomicInteger attempts = new java.util.concurrent.atomic.AtomicInteger();
            implementation.setNetworkMockHandler(connection -> {
                if (URL.equals(connection.getUrl()) && attempts.incrementAndGet() == 1) {
                    NetworkManager.getInstance().addToQueue(urgent());
                }
                connection.respond(200, "OK", new byte[] {1});
            });
            final List<String> heard = java.util.Collections.synchronizedList(new ArrayList<String>());
            ConnectionRequest request = new ConnectionRequest(URL, false);
            request.setFailSilently(silent);
            request.addExceptionListener(event -> {
                heard.add(event.getError().getMessage());
                event.getConnectionRequest().retry();
            });
            final com.codename1.util.AsyncResource<ConnectionRequest> done =
                    NetworkManager.getInstance().addToQueueAsync(request);
            assertTrue(waitUntil(() -> done.isDone()), "silent " + silent);
            TestUtils.waitFor(50);
            assertEquals(Arrays.asList("The request was ended by an urgent one"), heard);
            assertEquals(1, attempts.get());
        }
    }

    /// What a handler throws is not the problem of the request that made it run.
    @EdtTest
    void aHandlerThatThrowsHarmsNobodyElse() {
        NetworkManager.getInstance().updateThreadCount(1);
        final List<Throwable> thrown = new ArrayList<Throwable>();
        implementation.setNetworkMockHandler(connection -> {
            if (URL.equals(connection.getUrl())) {
                try {
                    NetworkManager.getInstance().addToQueue(urgent());
                } catch (RuntimeException error) {
                    thrown.add(error);
                }
            }
            connection.respond(200, "OK", new byte[] {1});
        });
        class Request extends ConnectionRequest implements HandlesSilentFailure {
            Request() {
                super(URL, false);
                setFailSilently(true);
            }

            @Override
            protected void handleException(Exception err) {
                throw new IllegalStateException("a handler with a bug");
            }
        }
        Request request = new Request();
        NetworkManager.getInstance().addToQueueAndWait(request);
        assertTrue(thrown.isEmpty());
        assertTrue(request.isKilled());
        // On the network thread, which goes on.
        refuseConnections();
        NetworkManager.getInstance().addToQueueAndWait(new Request());
        answerAgain();
        implementation.addNetworkMockResponse(URL, 200, "OK", new byte[] {1});
        ConnectionRequest next = new ConnectionRequest(URL, false);
        NetworkManager.getInstance().addToQueueAndWait(next);
        assertEquals(200, next.getResponseCode());
        // Nor does what a listener throws keep it from anybody else.
        Handler heard = new Handler();
        heard.addExceptionListener(event -> {
            throw new IllegalStateException("a listener with a bug");
        });
        end(heard, "The request timed out");
        assertEquals(Arrays.asList("The request timed out"), heard.heard);
    }

    /// A handler that is the usual one tells the listeners, who know already.
    @EdtTest
    void aListenerHearsOnceOfARequestWithTheUsualHandler() {
        class Request extends ConnectionRequest implements HandlesSilentFailure {
        }
        Request request = new Request();
        request.setFailSilently(true);
        final List<String> heard = new ArrayList<String>();
        request.addExceptionListener(event -> heard.add(event.getError().getMessage()));
        request.failedSilently(new IOException("closed"));
        assertEquals(Arrays.asList("closed"), heard);
    }

    /// The status of the last attempt is not that of one without an answer.
    @EdtTest
    void aRequestThatIsUsedAgainHasNoOldStatus() {
        implementation.addNetworkMockResponse(URL, 200, "OK", new byte[] {1});
        Handler request = new Handler();
        NetworkManager.getInstance().addToQueueAndWait(request);
        assertEquals(200, request.getResponseCode());
        refuseConnections();
        NetworkManager.getInstance().addToQueueAndWait(request);
        assertEquals(Arrays.asList("refused"), request.heard);
        assertEquals(0, request.getResponseCode());
    }

    /// What was kept is an answer as well, which nobody ends any more.
    @EdtTest
    void aKeptAnswerIsNotEnded() {
        final List<String> heard = new ArrayList<String>();
        class Kept extends ConnectionRequest implements HandlesSilentFailure {
            private int read;

            @Override
            protected java.io.InputStream getCachedData() {
                return new java.io.ByteArrayInputStream(new byte[] {1});
            }

            @Override
            protected void readResponse(java.io.InputStream input) {
                read++;
            }

            @Override
            protected void handleException(Exception err) {
                heard.add(err.getMessage());
            }
        }
        for (ConnectionRequest.CachingMode mode : new ConnectionRequest.CachingMode[] {
                ConnectionRequest.CachingMode.OFFLINE, ConnectionRequest.CachingMode.OFFLINE_FIRST}) {
            Kept request = new Kept();
            request.setUrl(URL);
            request.setFailSilently(true);
            request.setCacheMode(mode);
            NetworkManager.getInstance().addToQueueAndWait(request);
            assertEquals(1, request.read);
            end(request, "The request timed out");
            assertTrue(heard.isEmpty(), mode + " " + heard);
        }
    }

    /// It was queued again after somebody decided to end it: that was another attempt.
    @EdtTest
    void anotherAttemptIsNotKilled() throws Exception {
        NetworkManager manager = NetworkManager.getInstance();
        manager.updateThreadCount(1);
        final AtomicBoolean go = new AtomicBoolean();
        final AtomicBoolean sent = new AtomicBoolean();
        implementation.setNetworkMockHandler(connection -> {
            sent.set(true);
            while (!go.get()) {
                pause(5);
            }
            connection.respond(200, "OK", new byte[] {1});
        });
        Handler request = new Handler();
        try {
            manager.addToQueue(request);
            assertTrue(waitUntil(() -> sent.get()));
            Object thread = threads(manager)[0];
            java.lang.reflect.Method end = NetworkManager.class.getDeclaredMethod("end", thread.getClass(),
                    ConnectionRequest.class, int.class, boolean.class, String.class);
            end.setAccessible(true);
            end.invoke(manager, thread, request, Integer.valueOf(request.getId() - 1), Boolean.FALSE, "");
            assertTrue(!request.isKilled());
            end.invoke(manager, thread, request, Integer.valueOf(request.getId()), Boolean.FALSE, "");
            assertTrue(request.isKilled());
        } finally {
            go.set(true);
        }
    }

    private static Object[] threads(NetworkManager manager) throws Exception {
        java.lang.reflect.Field field = NetworkManager.class.getDeclaredField("networkThreads");
        field.setAccessible(true);
        return (Object[]) field.get(manager);
    }

    /// The beginning of an answer parses, and is not the answer.
    @EdtTest
    void aJsonAnswerThatWasCutOffIsNone() throws Exception {
        java.lang.reflect.Method parse = ConnectionRequest.class.getDeclaredMethod("parsedJSON");
        parse.setAccessible(true);
        java.lang.reflect.Field data = ConnectionRequest.class.getDeclaredField("data");
        data.setAccessible(true);
        for (final boolean ended : new boolean[] {true, false}) {
            ConnectionRequest request = new ConnectionRequest(URL, false);
            request.setFailSilently(true);
            data.set(request, "{\"items\":[1,2".getBytes());
            if (ended) {
                end(request, "The request timed out");
            }
            request.setKilled(true);
            request.failedSilently(new IOException("Socket closed"));
            java.lang.reflect.InvocationTargetException failed = assertThrows(
                    java.lang.reflect.InvocationTargetException.class, () -> parse.invoke(request));
            assertTrue(failed.getCause().getMessage().contains(ended ? "The request timed out" : "Socket closed"),
                    failed.getCause().getMessage());
        }
        // The application ended it, and nothing failed.
        ConnectionRequest killed = new ConnectionRequest(URL, false);
        data.set(killed, "{\"items\":[1,2".getBytes());
        killed.setKilled(true);
        assertEquals("The request was killed", assertThrows(java.lang.reflect.InvocationTargetException.class,
                () -> parse.invoke(killed)).getCause().getMessage());
    }

    /// The number of threads was changed, and those that run are as many as before.
    @EdtTest
    void aRequestIsKilledWhateverTheThreadCountIs() {
        try {
            for (int count : new int[] {1, 3}) {
                NetworkManager.getInstance().updateThreadCount(2);
                final java.util.concurrent.CountDownLatch both = new java.util.concurrent.CountDownLatch(2);
                final java.util.concurrent.atomic.AtomicInteger interrupted = new java.util.concurrent.atomic.AtomicInteger();
                implementation.setNetworkMockHandler(connection -> {
                    both.countDown();
                    try {
                        Thread.sleep(5000);
                    } catch (InterruptedException expected) {
                        interrupted.incrementAndGet();
                    }
                    connection.respond(200, "OK", new byte[] {1});
                });
                Handler one = new Handler();
                Handler two = new Handler();
                two.setUrl(URL + "/two");
                NetworkManager.getInstance().addToQueue(one);
                NetworkManager.getInstance().addToQueue(two);
                assertTrue(waitUntil(() -> both.getCount() == 0));
                NetworkManager.getInstance().setThreadCount(count);
                try {
                    one.kill();
                    two.kill();
                } finally {
                    NetworkManager.getInstance().setThreadCount(2);
                }
                assertTrue(waitUntil(() -> interrupted.get() == 2));
                assertEquals(2, interrupted.get());
            }
        } finally {
            NetworkManager.getInstance().updateThreadCount(1);
        }
    }

    /// Once each, and what came with an error is no image.
    @EdtTest
    void aFailedImageIsReportedAndNotKept() {
        final List<String> heard = new ArrayList<String>();
        com.codename1.ui.events.ActionListener listener = event -> {
            NetworkEvent failure = (NetworkEvent) event;
            heard.add(failure.getError() == null ? String.valueOf(failure.getResponseCode())
                    : failure.getError().getMessage());
        };
        final List<Object> images = new ArrayList<Object>();
        com.codename1.io.services.ImageDownloadService.addErrorListener(listener);
        try {
            refuseConnections();
            com.codename1.io.services.ImageDownloadService.createImageToStorage(URL, images::add, "silentImage");
            assertTrue(waitUntil(() -> !heard.isEmpty()));
            assertEquals(Arrays.asList("refused"), heard);
            implementation.setConnectionResponseProvider(null);
            implementation.setNetworkMockHandler(connection -> {
                connection.respond(404, "No", "a page".getBytes());
                connection.failReading(new IOException("lost"));
            });
            com.codename1.io.services.ImageDownloadService.createImageToStorage(URL, images::add, "silentImage");
            assertTrue(waitUntil(() -> heard.size() >= 2));
            TestUtils.waitFor(50);
            assertEquals(Arrays.asList("refused", "404"), heard);
            assertTrue(images.isEmpty());
            assertTrue(!Storage.getInstance().exists("silentImage"));
        } finally {
            com.codename1.io.services.ImageDownloadService.removeErrorListener(listener);
        }
    }

    /// The page of a network that wants a sign-in first is told as a failure.
    @EdtTest
    void aPageIsNotKeptAsAnImage() throws Exception {
        final List<String> heard = new ArrayList<String>();
        com.codename1.ui.events.ActionListener listener = event ->
                heard.add(((NetworkEvent) event).getError().getMessage());
        final List<Object> images = new ArrayList<Object>();
        com.codename1.io.services.ImageDownloadService.addErrorListener(listener);
        implementation.setNetworkMockHandler(connection -> connection.respond(200, "OK", new byte[] {30, 20}));
        String file = com.codename1.io.FileSystemStorage.getInstance().getAppHomePath() + "page.png";
        try {
            implementation.setRefusingImages(true);
            com.codename1.io.services.ImageDownloadService.createImageToStorage(URL, images::add, "pageImage");
            assertTrue(waitUntil(() -> heard.size() == 1));
            com.codename1.io.services.ImageDownloadService.createImageToFileSystem(URL, images::add, file);
            assertTrue(waitUntil(() -> heard.size() == 2));
            assertEquals("The server did not send an image", heard.get(1));
            assertTrue(images.isEmpty());
            assertTrue(!Storage.getInstance().exists("pageImage"));
            assertTrue(!com.codename1.io.FileSystemStorage.getInstance().exists(file));
            implementation.setRefusingImages(false);
            com.codename1.io.services.ImageDownloadService.createImageToStorage(URL, images::add, "pageImage", true);
            assertTrue(waitUntil(() -> images.size() == 1));
            assertTrue(Storage.getInstance().exists("pageImage"));
            // As it was asked to be, in memory.
            java.lang.reflect.Field keep = com.codename1.components.StorageImage.class.getDeclaredField("keep");
            keep.setAccessible(true);
            assertEquals(Boolean.TRUE, keep.get(((NetworkEvent) images.get(0)).getMetaData()));
        } finally {
            implementation.setRefusingImages(false);
            com.codename1.io.services.ImageDownloadService.removeErrorListener(listener);
        }
    }

    /// The server refused, and the connection broke before the end of what it said.
    private void refuseAndBreak(int status) {
        implementation.setConnectionResponseProvider(null);
        implementation.setNetworkMockHandler(connection -> {
            connection.respond(status, "No", "a page".getBytes());
            connection.failReading(new IOException("lost"));
        });
    }

    /// Each failure makes room for a tile that waits, so a second one lets too many go.
    @EdtTest
    void aTileFailsOnce() {
        refuseAndBreak(500);
        final List<String> failed = java.util.Collections.synchronizedList(new ArrayList<String>());
        com.codename1.maps.vector.TileCallback callback = new com.codename1.maps.vector.TileCallback() {
            @Override
            public void tileLoaded(int z, int x, int y, byte[] data) {
                failed.add("loaded");
            }

            @Override
            public void tileFailed(int z, int x, int y) {
                failed.add(z + "/" + x + "/" + y);
            }
        };
        new com.codename1.maps.vector.HttpTileSource("https://tiles.example.com/{z}/{x}/{y}.png", false, 0, 9)
                .fetchTile(3, 2, 1, callback);
        assertTrue(waitUntil(() -> !failed.isEmpty()));
        TestUtils.waitFor(150);
        assertEquals(Arrays.asList("3/2/1"), failed);
    }

    @EdtTest
    void aFigmaRequestSaysWhyItFailed() {
        com.codename1.art.FigmaClient client = new com.codename1.art.FigmaClient("token");
        refuseConnections();
        assertEquals("Figma request failed: refused",
                assertThrows(IOException.class, () -> client.get("files/a")).getMessage());
        refuseAndBreak(403);
        assertEquals("Figma refused the token (403)",
                assertThrows(IOException.class, () -> client.get("files/a")).getMessage());
        refuseAndBreak(200);
        assertEquals("Figma request failed: lost",
                assertThrows(IOException.class, () -> client.get("files/a")).getMessage());
    }

    @EdtTest
    void anRpcCallSaysWhyItFailed() {
        com.codename1.crypto.rpc.NetworkTransport transport = new com.codename1.crypto.rpc.NetworkTransport();
        refuseConnections();
        assertEquals("refused", assertThrows(IOException.class,
                () -> transport.send("POST", URL, "application/json", "{}")).getMessage());
        implementation.setConnectionResponseProvider(url -> {
            throw new IllegalStateException();
        });
        IOException wrapped = assertThrows(IOException.class,
                () -> transport.send("POST", URL, "application/json", "{}"));
        assertEquals("java.lang.IllegalStateException", wrapped.getMessage());
        assertTrue(wrapped.getCause() instanceof IllegalStateException);
        refuseAndBreak(429);
        assertThrows(com.codename1.crypto.rpc.RpcException.class,
                () -> transport.send("POST", URL, "application/json", "{}"));
    }

    @EdtTest
    void aCloudCallIsAnswered() {
        final List<String> heard = new ArrayList<String>();
        com.codename1.cloud.ConnectionRequestHttpTransport transport =
                new com.codename1.cloud.ConnectionRequestHttpTransport();
        com.codename1.cloud.CloudHttpTransport.Handler handler = (status, body, headers) ->
                heard.add(status + " " + new String(body));
        refuseConnections();
        transport.send("GET", URL, null, null, handler);
        assertTrue(waitUntil(() -> heard.size() == 1));
        assertTrue(heard.get(0).startsWith("0 ") && heard.get(0).endsWith("refused"), heard.get(0));
        // Credentials are renewed for this one.
        refuseAndBreak(401);
        transport.send("GET", URL, null, null, handler);
        assertTrue(waitUntil(() -> heard.size() == 2));
        assertTrue(heard.get(1).startsWith("401 "), heard.get(1));
    }

    /// Whoever waits is not done because something else failed.
    @EdtTest
    void aWaitIsNotEndedByAnotherRequest() {
        final ConnectionRequest other = new ConnectionRequest(URL + "/other", false);
        other.setFailSilently(true);
        final com.codename1.util.AsyncResource<?>[] async = new com.codename1.util.AsyncResource<?>[1];
        implementation.setNetworkMockHandler(connection -> {
            try {
                java.lang.reflect.Method fire = NetworkManager.class.getDeclaredMethod("handleException",
                        ConnectionRequest.class, Exception.class);
                fire.setAccessible(true);
                fire.invoke(NetworkManager.getInstance(), other, new IOException("other"));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
            TestUtils.waitFor(100);
            connection.respond(200, "OK", "whole".getBytes());
        });
        ConnectionRequest request = new ConnectionRequest(URL, false);
        NetworkManager.getInstance().addToQueueAndWait(request);
        assertEquals(200, request.getResponseCode());
        assertEquals("whole", new String(request.getResponseData()));
        async[0] = NetworkManager.getInstance().addToQueueAsync(new ConnectionRequest(URL + "/async", false));
        assertTrue(waitUntil(() -> async[0].isDone()));
        assertTrue(async[0].isReady());
    }

    /// The default is for what is shown, and a kept answer tells nobody.
    @EdtTest
    void aTransferIsNotCached() {
        ConnectionRequest.CachingMode before = ConnectionRequest.getDefaultCacheMode();
        ConnectionRequest.setDefaultCacheMode(ConnectionRequest.CachingMode.SMART);
        final List<Integer> heard = new ArrayList<Integer>();
        try {
            implementation.setNetworkMockHandler(connection -> connection.respond(304, "Same", new byte[0]));
            BackgroundTransfer.download(URL, "file://silent.bin", new BackgroundTransfer.Listener() {
                @Override
                public void onProgress(BackgroundTransfer.Transfer transfer, long done, long total) {
                }

                @Override
                public void onComplete(BackgroundTransfer.Transfer transfer, boolean success, int status) {
                    heard.add(Integer.valueOf(status));
                }
            });
            assertTrue(waitUntil(() -> !heard.isEmpty()));
        } finally {
            ConnectionRequest.setDefaultCacheMode(before);
        }
        assertEquals(Arrays.asList(Integer.valueOf(304)), heard);
    }

    /// A transfer has a handler of its own for what is no connection problem.
    @EdtTest
    void aTransferHearsOfAnUnexpectedFailure() {
        implementation.setConnectionResponseProvider(url -> {
            throw new IllegalStateException("unexpected");
        });
        final List<String> heard = new ArrayList<String>();
        BackgroundTransfer.download(URL, "file://silent.bin", new BackgroundTransfer.Listener() {
            @Override
            public void onProgress(BackgroundTransfer.Transfer transfer, long done, long total) {
            }

            @Override
            public void onComplete(BackgroundTransfer.Transfer transfer, boolean success, int status) {
                heard.add("transfer " + success);
            }
        });
        assertTrue(waitUntil(() -> !heard.isEmpty()));
        assertEquals(Arrays.asList("transfer false"), heard);
    }

    @EdtTest
    void transfersAndPaymentsHearOfALostConnection() throws IOException {
        refuseConnections();
        final List<String> heard = new ArrayList<String>();
        BackgroundTransfer.Listener listener = new BackgroundTransfer.Listener() {
            @Override
            public void onProgress(BackgroundTransfer.Transfer transfer, long done, long total) {
            }

            @Override
            public void onComplete(BackgroundTransfer.Transfer transfer, boolean success, int status) {
                heard.add((transfer.isUpload() ? "upload " : "transfer ") + success + " " + status);
            }
        };
        BackgroundTransfer.download(URL, "file://silent.bin", listener);
        java.io.OutputStream file = FileSystemStorage.getInstance().openOutputStream("file://silent-up.bin");
        file.write(1);
        file.close();
        BackgroundTransfer.upload(URL, "file://silent-up.bin", "file", "application/octet-stream", listener);
        new HttpTerminalTransport().send("GET", URL, new HashMap<String, String>(), null, null,
                new TerminalTransport.Callback() {
                    @Override
                    public void onResponse(int status, String body) {
                        heard.add("payment " + status);
                    }

                    @Override
                    public void onError(Throwable error) {
                        heard.add("payment " + error.getMessage());
                    }
                });
        assertTrue(waitUntil(() -> heard.size() >= 3));
        assertEquals(3, heard.size(), heard.toString());
        assertTrue(heard.contains("upload false -1"), heard.toString());
        assertTrue(heard.contains("transfer false -1"), heard.toString());
        assertTrue(heard.contains("payment refused"), heard.toString());
    }

    @EdtTest
    void anEmptyErrorIsNoEmptyAnswer() throws IOException {
        implementation.addNetworkMockResponse(URL, 500, "Broken", new byte[0]);
        IOException error = assertThrows(IOException.class, () -> ConnectionRequest.fetchJSON(URL));
        assertTrue(error.getMessage().contains("500"), error.getMessage());
        for (int code : new int[] {500, 308, 304}) {
            for (String body : new String[] {" \n", "<html><body>Bad Gateway</body></html>", "Bad Gateway"}) {
                implementation.addNetworkMockResponse(URL, code, "No", body.getBytes());
                IOException blank = assertThrows(IOException.class, () -> ConnectionRequest.fetchJSON(URL));
                assertTrue(blank.getMessage().contains(String.valueOf(code)), blank.getMessage());
            }
        }
        // Many a service says in JSON what is wrong.
        implementation.addNetworkMockResponse(URL, 400, "No", " {\"error\":\"name\"}".getBytes());
        assertEquals("name", ConnectionRequest.fetchJSON(URL).get("error"));
    }

    private static void pause(int time) {
        try {
            Thread.sleep(time);
        } catch (InterruptedException ended) {
            // It was killed.
        }
    }

    /// As the documentation of retry() has it.
    @EdtTest
    void aNewRequestInThePlaceOfAnEndedOneIsNoDuplicate() {
        final java.util.concurrent.atomic.AtomicInteger attempts = new java.util.concurrent.atomic.AtomicInteger();
        implementation.setNetworkMockHandler(connection -> {
            if (URL.equals(connection.getUrl()) && attempts.incrementAndGet() == 1) {
                pause(1000);
            }
            connection.respond(200, "OK", new byte[] {1});
        });
        final List<String> heard = new ArrayList<String>();
        ConnectionRequest first = new ConnectionRequest(URL, false);
        first.setFailSilently(true);
        first.addExceptionListener(event -> {
            heard.add("ended");
            ConnectionRequest second = new ConnectionRequest(URL, false);
            second.setDuplicateSupported(false);
            second.addResponseListener(answer -> heard.add("answer"));
            NetworkManager.getInstance().addToQueue(second);
        });
        NetworkManager.getInstance().addToQueue(first);
        assertTrue(waitUntil(() -> attempts.get() == 1));
        ConnectionRequest urgent = new ConnectionRequest(URL + "/urgent", false);
        urgent.setPriority(ConnectionRequest.PRIORITY_CRITICAL);
        NetworkManager.getInstance().addToQueue(urgent);
        assertTrue(waitUntil(() -> heard.size() == 2));
        assertEquals(Arrays.asList("ended", "answer"), heard);
    }

    @EdtTest
    void aRefusedDuplicateIsComplete() {
        final AtomicBoolean go = new AtomicBoolean();
        implementation.setNetworkMockHandler(connection -> {
            while (!go.get()) {
                pause(5);
            }
            connection.respond(200, "OK", new byte[0]);
        });
        NetworkManager manager = NetworkManager.getInstance();
        com.codename1.util.AsyncResource<ConnectionRequest> first =
                manager.addToQueueAsync(new ConnectionRequest(URL, false));
        try {
            TestUtils.waitFor(50);
            ConnectionRequest second = new ConnectionRequest(URL, false);
            second.setDuplicateSupported(false);
            com.codename1.util.AsyncResource<ConnectionRequest> refused = manager.addToQueueAsync(second);
            assertTrue(waitUntil(() -> refused.isDone()));
            ConnectionRequest third = new ConnectionRequest(URL, false);
            third.setDuplicateSupported(false);
            manager.addToQueueAndWait(third);
            // The very one that waits is not over because it was queued twice.
            ConnectionRequest other = new ConnectionRequest(URL + "/other", false);
            other.setDuplicateSupported(false);
            com.codename1.util.AsyncResource<ConnectionRequest> waits = manager.addToQueueAsync(other);
            manager.addToQueue(other);
            TestUtils.waitFor(50);
            assertEquals(false, waits.isDone() || first.isDone());
            go.set(true);
            assertTrue(waitUntil(() -> first.isDone() && waits.isDone()));
        } finally {
            go.set(true);
        }
    }

    /// Whichever of the threads has the first one.
    @EdtTest
    void aDuplicateIsRefusedOnEveryThread() {
        final AtomicBoolean go = new AtomicBoolean();
        final java.util.concurrent.atomic.AtomicInteger running = new java.util.concurrent.atomic.AtomicInteger();
        implementation.setNetworkMockHandler(connection -> {
            running.incrementAndGet();
            while (!go.get()) {
                pause(5);
            }
            connection.respond(200, "OK", new byte[0]);
        });
        NetworkManager manager = NetworkManager.getInstance();
        manager.updateThreadCount(3);
        try {
            for (int i = 0; i < 3; i++) {
                manager.addToQueue(new ConnectionRequest(URL + "/" + i, false));
            }
            assertTrue(waitUntil(() -> running.get() == 3));
            for (int i = 0; i < 3; i++) {
                ConnectionRequest equal = new ConnectionRequest(URL + "/" + i, false);
                equal.setDuplicateSupported(false);
                com.codename1.util.AsyncResource<ConnectionRequest> refused = manager.addToQueueAsync(equal);
                assertTrue(waitUntil(() -> refused.isDone()), "thread " + i);
            }
        } finally {
            go.set(true);
            manager.updateThreadCount(1);
        }
    }

    /// An equal one waits behind it when the one under way is queued once more.
    @EdtTest
    void theVeryRequestThatIsUnderWayIsNotComplete() {
        final AtomicBoolean go = new AtomicBoolean();
        implementation.setNetworkMockHandler(connection -> {
            while (!go.get()) {
                pause(5);
            }
            connection.respond(200, "OK", new byte[0]);
        });
        NetworkManager manager = NetworkManager.getInstance();
        manager.updateThreadCount(1);
        ConnectionRequest running = new ConnectionRequest(URL, false);
        running.setDuplicateSupported(false);
        com.codename1.util.AsyncResource<ConnectionRequest> waits = manager.addToQueueAsync(running);
        try {
            TestUtils.waitFor(50);
            ConnectionRequest equal = new ConnectionRequest(URL, false);
            equal.setDuplicateSupported(true);
            com.codename1.util.AsyncResource<ConnectionRequest> behind = manager.addToQueueAsync(equal);
            manager.addToQueue(running);
            TestUtils.waitFor(50);
            assertEquals(false, waits.isDone());
            go.set(true);
            assertTrue(waitUntil(() -> waits.isDone() && behind.isDone()));
        } finally {
            go.set(true);
        }
    }

    /// Queued again it would hear of the end of the attempt before. The answer that
    /// comes meanwhile is not told either.
    @EdtTest
    void aRequestIsNotOverBeforeItsListenersHeard() {
        final AtomicBoolean ended = new AtomicBoolean();
        final AtomicBoolean early = new AtomicBoolean();
        final List<String> heard = java.util.Collections.synchronizedList(new ArrayList<String>());
        final Handler request = new Handler();
        request.addResponseListener(event -> heard.add("answer"));
        implementation.setNetworkMockHandler(connection -> {
            request.claimEnd();
            new Thread(() -> {
                pause(150);
                early.set(request.complete);
                ended.set(true);
                request.tellEnd("The request timed out", request.getId());
            }).start();
            connection.respond(200, "OK", new byte[] {1});
        });
        NetworkManager.getInstance().addToQueueAndWait(request);
        assertTrue(ended.get());
        assertEquals(false, early.get());
        assertEquals(Arrays.asList("The request timed out"), request.heard);
        assertTrue(heard.isEmpty());
    }

    /// The first of its listeners took longer than its thread waited.
    @EdtTest
    void theEndOfAnAttemptIsNotToldToTheNext() {
        final Handler request = new Handler();
        final List<String> late = new ArrayList<String>();
        request.addExceptionListener(event -> {
            request.prepare();
            request.setId(request.getId() + 1);
            assertTrue(request.claimEnd());
        });
        request.addExceptionListener(event -> late.add("listener"));
        end(request, "The request timed out");
        assertTrue(late.isEmpty());
        assertTrue(request.heard.isEmpty());
        assertTrue(request.isEnding(), "the next attempt is still being ended");
    }

    /// It was killed and given up before its thread came to send it.
    @EdtTest
    void aRequestThatWasGivenUpIsNotCompletedAgain() throws Exception {
        final NetworkManager manager = NetworkManager.getInstance();
        manager.shutdownSync();
        implementation.setTimeoutSupported(false);
        java.lang.reflect.Field headers = NetworkManager.class.getDeclaredField("userHeaders");
        headers.setAccessible(true);
        Object before = headers.get(manager);
        final AtomicBoolean reached = new AtomicBoolean();
        final AtomicBoolean go = new AtomicBoolean();
        final AtomicBoolean left = new AtomicBoolean();
        final java.util.concurrent.atomic.AtomicInteger completed = new java.util.concurrent.atomic.AtomicInteger();
        final ConnectionRequest request = new ConnectionRequest(URL, false) {
            @Override
            protected boolean shouldApplyDefaultHeaders() {
                reached.set(true);
                while (!go.get()) {
                    SilentFailureTest.pause(5);
                }
                left.set(true);
                return true;
            }
        };
        com.codename1.ui.events.ActionListener<NetworkEvent> listener = event -> {
            if (event.getConnectionRequest() == request
                    && event.getProgressType() == NetworkEvent.PROGRESS_TYPE_COMPLETED) {
                completed.incrementAndGet();
            }
        };
        manager.addDefaultHeader("X-Test", "1");
        manager.addProgressListener(listener);
        manager.start();
        try {
            manager.addToQueue(request);
            assertTrue(waitUntil(() -> reached.get()));
            request.kill();
            assertTrue(waitUntil(() -> completed.get() == 1));
            go.set(true);
            assertTrue(waitUntil(() -> left.get()));
            TestUtils.waitFor(200);
            assertEquals(1, completed.get());
        } finally {
            go.set(true);
            manager.removeProgressListener(listener);
            headers.set(manager, before);
            manager.shutdownSync();
            implementation.setTimeoutSupported(true);
            manager.start();
        }
    }

    private static int errorListeners(NetworkManager manager) throws Exception {
        java.lang.reflect.Field field = NetworkManager.class.getDeclaredField("errorListeners");
        field.setAccessible(true);
        com.codename1.ui.util.EventDispatcher all = (com.codename1.ui.util.EventDispatcher) field.get(manager);
        return all == null || all.getListenerCollection() == null ? 0 : all.getListenerCollection().size();
    }

    @EdtTest
    void aRequestThatIsNotValidLeavesNoListener() throws Exception {
        NetworkManager manager = NetworkManager.getInstance();
        int errors = errorListeners(manager);
        boolean before = manager.hasProgressListeners();
        assertThrows(IllegalStateException.class, () -> manager.addToQueueAndWait(new ConnectionRequest()));
        assertThrows(IllegalStateException.class, () -> manager.addToQueueAsync(new ConnectionRequest()));
        assertEquals(before, manager.hasProgressListeners());
        assertEquals(errors, errorListeners(manager));
        final AtomicBoolean refused = new AtomicBoolean();
        manager.setAuthorizer("https://silent.example.com", new RequestAuthorizer() {
            @Override
            public String getAuthorization(ConnectionRequest request) {
                return null;
            }

            @Override
            public com.codename1.util.AsyncResource<Boolean> refreshAuthorization(ConnectionRequest request,
                String rejectedAuthorization) {
                return null;
            }
        });
        try {
            Thread other = new Thread(() -> {
                try {
                    manager.addToQueueAndWait(new ConnectionRequest());
                } catch (IllegalStateException error) {
                    refused.set(true);
                }
            });
            other.setDaemon(true);
            other.start();
            assertTrue(waitUntil(() -> refused.get()));
        } finally {
            manager.setAuthorizer("https://silent.example.com", null);
        }
    }

    @EdtTest
    void killAndWaitGoesByTheThreadsThereAre() {
        NetworkManager manager = NetworkManager.getInstance();
        manager.updateThreadCount(1);
        manager.setThreadCount(3);
        try {
            manager.killAndWait(new ConnectionRequest(URL, false));
        } finally {
            manager.setThreadCount(1);
        }
    }

    private static final class Assigned extends ConnectionRequest {
        Assigned() {
            super(URL, false);
        }
    }

    @EdtTest
    void anAssignedRequestIsSentOnceByItsThread() throws Exception {
        NetworkManager manager = NetworkManager.getInstance();
        manager.updateThreadCount(2);
        manager.assignToThread(Assigned.class, 1);
        final List<Thread> sent = java.util.Collections.synchronizedList(new ArrayList<Thread>());
        implementation.setNetworkMockHandler(connection -> {
            sent.add(Thread.currentThread());
            connection.respond(200, "OK", new byte[0]);
        });
        try {
            for (int i = 0; i < 10; i++) {
                manager.addToQueueAndWait(new Assigned());
            }
            TestUtils.waitFor(100);
            assertEquals(10, sent.size());
            assertEquals(1, new java.util.HashSet<Thread>(sent).size());
            Object second = threads(manager)[1];
            java.lang.reflect.Field its = second.getClass().getDeclaredField("threadInstance");
            its.setAccessible(true);
            org.junit.jupiter.api.Assertions.assertSame(its.get(second), sent.get(0));
        } finally {
            java.lang.reflect.Field field = NetworkManager.class.getDeclaredField("threadAssignements");
            field.setAccessible(true);
            ((java.util.Hashtable<?, ?>) field.get(manager)).clear();
            manager.updateThreadCount(1);
        }
    }

    /// Its thread does not react to being interrupted, and nothing else times out. By
    /// the usual timeout the next look at the threads would be half a minute later.
    @EdtTest
    void aStuckRequestThatMadeWayIsGivenUp() {
        NetworkManager manager = NetworkManager.getInstance();
        manager.shutdownSync();
        implementation.setTimeoutSupported(false);
        int before = manager.getTimeout();
        manager.setTimeout(300000);
        manager.start();
        final AtomicBoolean go = new AtomicBoolean();
        implementation.setNetworkMockHandler(connection -> {
            while (URL.equals(connection.getUrl()) && !go.get()) {
                pause(20);
            }
            connection.respond(200, "OK", new byte[] {1});
        });
        try {
            ConnectionRequest stuck = new ConnectionRequest(URL, false);
            com.codename1.util.AsyncResource<ConnectionRequest> over = manager.addToQueueAsync(stuck);
            TestUtils.waitFor(60);
            ConnectionRequest urgent = new ConnectionRequest(URL + "/urgent", false);
            urgent.setPriority(ConnectionRequest.PRIORITY_CRITICAL);
            manager.addToQueue(urgent);
            assertTrue(waitUntil(() -> over.isDone()));
            assertTrue(stuck.isKilled());
        } finally {
            go.set(true);
            TestUtils.waitFor(100);
            manager.shutdownSync();
            manager.setTimeout(before);
            implementation.setTimeoutSupported(true);
            manager.start();
        }
    }
}
