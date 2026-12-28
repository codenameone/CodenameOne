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
                        ended("urgent");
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
            request.ended("too late");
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
        request.ended("The request timed out");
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
            network.addToQueue(request);
            assertTrue(waitUntil(() -> request.complete), "whoever waits for it waits for good");
            assertEquals(Arrays.asList("The request timed out"), request.heard);
            final List<Object> next = new ArrayList<Object>();
            ConnectionRequest other = new ConnectionRequest("https://other.example.com/", false);
            other.addResponseListener(next::add);
            network.addToQueue(other);
            assertTrue(waitUntil(() -> !next.isEmpty()), "nobody is left to make a request");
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
        request.ended("The request timed out");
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
            waitUntil(() -> !heard.isEmpty());
            assertEquals(Arrays.asList("refused"), heard);
            implementation.setConnectionResponseProvider(null);
            implementation.setNetworkMockHandler(connection -> {
                connection.respond(404, "No", "a page".getBytes());
                connection.failReading(new IOException("lost"));
            });
            com.codename1.io.services.ImageDownloadService.createImageToStorage(URL, images::add, "silentImage");
            waitUntil(() -> heard.size() >= 2);
            TestUtils.waitFor(50);
            assertEquals(Arrays.asList("refused", "404"), heard);
            assertTrue(images.isEmpty());
            assertTrue(!Storage.getInstance().exists("silentImage"));
        } finally {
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
        waitUntil(() -> heard.size() == 1);
        assertTrue(heard.get(0).startsWith("0 ") && heard.get(0).endsWith("refused"), heard.get(0));
        // Credentials are renewed for this one.
        refuseAndBreak(401);
        transport.send("GET", URL, null, null, handler);
        waitUntil(() -> heard.size() == 2);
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
        waitUntil(() -> async[0].isDone());
        assertTrue(async[0].isReady());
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
        waitUntil(() -> !heard.isEmpty());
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
        waitUntil(() -> heard.size() >= 3);
        assertEquals(3, heard.size(), heard.toString());
        assertTrue(heard.contains("upload false -1"), heard.toString());
        assertTrue(heard.contains("transfer false -1"), heard.toString());
        assertTrue(heard.contains("payment refused"), heard.toString());
    }

    @EdtTest
    void anEmptyErrorIsNoEmptyAnswer() {
        implementation.addNetworkMockResponse(URL, 500, "Broken", new byte[0]);
        IOException error = assertThrows(IOException.class, () -> ConnectionRequest.fetchJSON(URL));
        assertTrue(error.getMessage().contains("500"), error.getMessage());
    }
}
