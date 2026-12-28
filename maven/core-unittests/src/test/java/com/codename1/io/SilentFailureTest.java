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
import com.codename1.payment.terminal.HttpTerminalTransport;
import com.codename1.payment.terminal.TerminalTransport;
import com.codename1.testing.TestUtils;
import org.junit.jupiter.api.AfterEach;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

    /// The thread that watches the time kills the request, and what its own
    /// thread then stumbles over is not a second failure.
    @EdtTest
    void aTimeoutIsToldOnce() {
        Handler request = new Handler();
        final List<String> listener = new ArrayList<String>();
        request.addExceptionListener(event -> listener.add(event.getError().getMessage()));
        request.kill();
        request.failedSilently(new IOException("closed"));
        assertTrue(request.heard.isEmpty());
        request.ended("The request timed out");
        request.failedSilently(new IOException("closed"));
        flushSerialCalls();
        assertEquals(Arrays.asList("The request timed out"), request.heard);
        assertEquals(request.heard, listener);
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
            for (int i = 0; i < 400 && heard.isEmpty(); i++) {
                TestUtils.waitFor(5);
            }
            assertEquals(Arrays.asList("refused"), heard);
            implementation.setConnectionResponseProvider(null);
            implementation.setNetworkMockHandler(connection -> {
                connection.respond(404, "No", "a page".getBytes());
                connection.failReading(new IOException("lost"));
            });
            com.codename1.io.services.ImageDownloadService.createImageToStorage(URL, images::add, "silentImage");
            for (int i = 0; i < 400 && heard.size() < 2; i++) {
                TestUtils.waitFor(5);
            }
            TestUtils.waitFor(50);
            assertEquals(Arrays.asList("refused", "404"), heard);
            assertTrue(images.isEmpty());
            assertTrue(!Storage.getInstance().exists("silentImage"));
        } finally {
            com.codename1.io.services.ImageDownloadService.removeErrorListener(listener);
        }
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
        for (int i = 0; i < 400 && heard.isEmpty(); i++) {
            TestUtils.waitFor(5);
        }
        assertEquals(Arrays.asList("transfer false"), heard);
    }

    @EdtTest
    void transfersAndPaymentsHearOfALostConnection() {
        refuseConnections();
        final List<String> heard = new ArrayList<String>();
        BackgroundTransfer.download(URL, "file://silent.bin", new BackgroundTransfer.Listener() {
            @Override
            public void onProgress(BackgroundTransfer.Transfer transfer, long done, long total) {
            }

            @Override
            public void onComplete(BackgroundTransfer.Transfer transfer, boolean success, int status) {
                heard.add("transfer " + success + " " + status);
            }
        });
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
        for (int i = 0; i < 400 && heard.size() < 2; i++) {
            TestUtils.waitFor(5);
        }
        assertEquals(2, heard.size(), heard.toString());
        assertTrue(heard.contains("transfer false -1"), heard.toString());
        assertTrue(heard.contains("payment refused"), heard.toString());
    }

    @EdtTest
    void anEmptyErrorIsNoEmptyAnswer() {
        implementation.addNetworkMockResponse(URL, 500, "Broken", new byte[0]);
        IOException error = assertThrows(IOException.class, () -> ConnectionRequest.fetchJSON(URL));
        assertTrue(error.getMessage().contains("500"), error.getMessage());
    }

    /// Two screens may ask for the same at the same time.
    @EdtTest
    void bothWhoAskForTheSameGetAnAnswer() {
        implementation.addNetworkMockResponse(URL, 200, "OK", "{\"a\":\"b\"}".getBytes());
        final List<Map<String, Object>> heard = new ArrayList<Map<String, Object>>();
        ConnectionRequest.fetchJSONAsync(URL).ready(heard::add);
        ConnectionRequest.fetchJSONAsync(URL).ready(heard::add);
        for (int i = 0; i < 400 && heard.size() < 2; i++) {
            TestUtils.waitFor(5);
        }
        assertEquals("[{a=b}, {a=b}]", heard.toString());
    }
}
