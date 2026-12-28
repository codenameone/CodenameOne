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
package com.codename1.io.rest;

import com.codename1.io.ConnectionRequest;
import com.codename1.io.NetworkEvent;
import com.codename1.io.NetworkManager;
import com.codename1.junit.EdtTest;
import com.codename1.junit.UITestBase;
import com.codename1.testing.TestCodenameOneImplementation.TestConnection;
import com.codename1.util.Base64;
import com.codename1.io.rest.Response;
import com.codename1.ui.CN;
import com.codename1.ui.events.ActionListener;
import org.junit.jupiter.api.BeforeEach;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RequestBuilderTest extends UITestBase {
    private static final String BASE_URL = "https://example.com";

    @BeforeEach
    void clearConnections() {
        implementation.clearConnections();
        implementation.clearQueuedRequests();
    }

    @EdtTest
    void createRequestPopulatesConnection() throws Exception {
        RequestBuilder builder = createConfiguredBuilder();
        preparePermutations("https://example.com/items/42", Arrays.asList(
                "search=hello%20world&filter=one&filter=two",
                "filter=one&filter=two&search=hello%20world"
        ));

        builder.getAsString();

        ConnectionRequest executed = findRequest(BASE_URL + "/items/42");
        assertNotNull(executed);
        assertFalse(executed.isFailSilently());
        assertEquals(ConnectionRequest.CachingMode.MANUAL, executed.getCacheMode());
        assertEquals(1500, executed.getTimeout());
        assertEquals(3000, executed.getReadTimeout());
        assertFalse(executed.isCookiesEnabled());
        assertEquals(ConnectionRequest.PRIORITY_HIGH, executed.getPriority());
        assertTrue(executed.isInsecure());

        TestConnection connection = findSingleConnection(BASE_URL + "/items/42");
        waitForConnection(connection);
        assertNotNull(connection);
        assertTrue(connection.getUrl().startsWith("https://example.com/items/42"));
        assertFalse(connection.isPostRequest());

        Map<String, List<String>> query = parseQuery(connection.getUrl());
        assertEquals("hello%20world", query.get("search").get(0));
        List<String> filterValues = query.get("filter");
        assertNotNull(filterValues);
        assertEquals(Arrays.asList("one", "two"), filterValues);

        Map<String, String> headers = connection.getHeaders();
        assertEquals("value", headers.get("X-Test"));
        assertTrue(headers.containsKey("Authorization"));
        assertTrue(headers.get("Authorization").startsWith("Basic "));
        String expectedBasic = Base64.encodeNoNewline("user:pass".getBytes(StandardCharsets.UTF_8));
        assertEquals("Basic " + expectedBasic, headers.get("Authorization"));

        String body = new String(connection.getOutputData(), StandardCharsets.UTF_8);
        assertEquals("{\"name\":\"demo\"}", body);
    }

    /// A generated REST client sets both handlers. The one for error codes
    /// makes the request silent, which is about dialogs: the other still has
    /// to hear that there was no connection, or its caller waits for good.
    @EdtTest
    void aLostConnectionReachesOnErrorBesideAnErrorCodeHandler() {
        refuseConnections(new IOException("Connection refused"));
        final List<Throwable> heard = new ArrayList<Throwable>();
        RequestBuilder builder = new RequestBuilder("GET", BASE_URL);
        builder.onErrorCodeString(response -> fail("there was no response"));
        builder.onError(evt -> {
            evt.consume();
            heard.add(evt.getError());
        }, false);
        builder.getAsString();
        flushSerialCalls();
        assertEquals(1, heard.size());
        assertTrue(heard.get(0) instanceof IOException);
    }

    @EdtTest
    void aSilentRequestTellsItsOwnListenersAndNobodyElse() {
        refuseConnections(new IOException("Connection refused"));
        silentRequestTellsItsOwnListeners(IOException.class);
        refuseConnections(new IllegalStateException("Connection refused"));
        silentRequestTellsItsOwnListeners(IllegalStateException.class);
    }

    private void silentRequestTellsItsOwnListeners(Class<? extends Exception> kind) {
        final List<Throwable> own = new ArrayList<Throwable>();
        final List<Exception> handled = java.util.Collections.synchronizedList(new ArrayList<Exception>());
        final List<NetworkEvent> everybody = new ArrayList<NetworkEvent>();
        ActionListener<NetworkEvent> global = everybody::add;
        NetworkManager.getInstance().addErrorListener(global);
        try {
            ConnectionRequest request = new ConnectionRequest(BASE_URL, false) {
                @Override
                protected void handleException(Exception err) {
                    // On the network's thread, where an assertion would only end it.
                    handled.add(err);
                }
            };
            request.addExceptionListener(evt -> own.add(evt.getError()));
            request.setFailSilently(true);
            NetworkManager.getInstance().addToQueueAndWait(request);
        } finally {
            NetworkManager.getInstance().removeErrorListener(global);
        }
        flushSerialCalls();
        assertTrue(handled.isEmpty(), "a silent request leaves this to its listeners");
        assertEquals(1, own.size());
        assertTrue(kind.isInstance(own.get(0)));
        assertTrue(everybody.isEmpty());
    }

    @EdtTest
    void fetchJsonSaysWhatWentWrong() {
        refuseConnections(new IOException("Connection refused"));
        IOException thrown = assertThrows(IOException.class, () -> ConnectionRequest.fetchJSON(BASE_URL));
        assertTrue(thrown.getMessage().contains("refused"), thrown.getMessage());
    }

    /// Each of these answers a callback, which without a connection is the only
    /// thing its caller will ever hear.
    @EdtTest
    void aLostConnectionReachesTheCallbacks() throws Exception {
        refuseConnections(new IOException("Connection refused"));
        final List<String> heard = new ArrayList<String>();
        com.codename1.io.graphql.GraphQL.execute(BASE_URL, null, "Op", "query { x }", null, Object.class,
                value -> heard.add("graphql " + value.getResponseCode() + " " + value.getResponseErrorMessage()));
        com.codename1.io.grpc.GrpcWeb.invokeUnary(BASE_URL, "Service", "Method", null, "x", new NoCodec(), new NoCodec(),
                value -> heard.add("grpc " + value.getHttpCode() + " " + value.getResponseErrorMessage()));
        ConnectionRequest.fetchJSONAsync(BASE_URL).ready(value -> heard.add("json"))
                .except(error -> heard.add("json " + error.getMessage()));
        assertTrue(waitUntil(() -> heard.size() >= 3));
        com.codename1.testing.TestUtils.waitFor(50);
        assertEquals(3, heard.size(), heard.toString());
        assertTrue(heard.contains("graphql 0 Connection refused"), heard.toString());
        assertTrue(heard.contains("grpc 0 Connection refused"), heard.toString());
        boolean told = false;
        for (String one : heard) {
            told |= one.startsWith("json ") && one.contains("Connection refused");
        }
        assertTrue(told, heard.toString());
    }

    /// The server may have done what it was asked, which 0 would deny.
    @EdtTest
    void aConnectionLostAfterTheStatusHasThatStatus() throws Exception {
        for (int status : new int[] {200, 500}) {
            implementation.setNetworkMockHandler(connection -> {
                connection.respond(status, "x", new byte[] {'{'});
                connection.failReading(new IOException("reset"));
            });
            final List<String> heard = new ArrayList<String>();
            com.codename1.io.graphql.GraphQL.execute(BASE_URL, null, "Op", "query { x }", null, Object.class,
                    value -> heard.add("graphql " + value.getResponseCode() + " " + value.getResponseErrorMessage()));
            com.codename1.io.grpc.GrpcWeb.invokeUnary(BASE_URL, "Service", "Method", null, "x", new NoCodec(),
                    new NoCodec(),
                    value -> heard.add("grpc " + value.getHttpCode() + " " + value.getResponseErrorMessage()));
            assertTrue(waitUntil(() -> heard.size() >= 2));
            com.codename1.testing.TestUtils.waitFor(20);
            java.util.Collections.sort(heard);
            assertEquals("[graphql " + status + " reset, grpc " + status + " reset]", heard.toString());
        }
        implementation.clearNetworkMocks();
    }

    @EdtTest
    void anErrorCodeReachesTheCallerOfFetchJsonAsync() throws Exception {
        implementation.addNetworkMockResponse(BASE_URL, 404, "Not found", new byte[0]);
        boolean before = ConnectionRequest.isReadResponseForErrorsDefault();
        ConnectionRequest.setReadResponseForErrorsDefault(false);
        final List<String> heard = new ArrayList<String>();
        try {
            ConnectionRequest.fetchJSONAsync(BASE_URL).ready(value -> heard.add("json"))
                    .except(error -> heard.add(error.getMessage()));
            assertTrue(waitUntil(() -> !heard.isEmpty()));
        } finally {
            ConnectionRequest.setReadResponseForErrorsDefault(before);
            implementation.clearNetworkMocks();
        }
        assertEquals(1, heard.size());
        assertTrue(heard.get(0).contains("404"), heard.toString());
    }

    private static final class NoCodec implements com.codename1.io.grpc.ProtoCodec<String> {
        @Override
        public void write(com.codename1.io.grpc.ProtoWriter writer, String value) {
        }

        @Override
        public String read(com.codename1.io.grpc.ProtoReader reader) {
            return "";
        }
    }

    private void refuseConnections(Exception why) {
        implementation.setConnectionResponseProvider(url -> {
            throw RequestBuilderTest.<RuntimeException>unchecked(why);
        });
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T unchecked(Throwable any) throws T {
        throw (T) any;
    }

    @EdtTest
    void stringErrorHandlerReceivesResponse() throws Exception {
        TestConnection connection = implementation.createConnection(BASE_URL);
        connection.setResponseCode(500);
        connection.setResponseMessage("Server Error");
        byte[] data = "failure".getBytes(StandardCharsets.UTF_8);
        connection.setInputData(data);
        connection.setContentLength(data.length);

        final Response<String>[] holder = new Response[1];
        RequestBuilder builder = new RequestBuilder("GET", BASE_URL);
        builder.onErrorCodeString(response -> {
            holder[0] = response;
        });

        builder.getAsString();
        ConnectionRequest executed = findRequest(BASE_URL);
        assertNotNull(executed);
        assertTrue(executed.isFailSilently());
        Response<String> response = holder[0];
        assertNotNull(response);
        assertEquals(500, response.getResponseCode());
        assertEquals("failure", response.getResponseData());
        assertEquals("Server Error", response.getResponseErrorMessage());
    }

    @EdtTest
    void jsonErrorHandlerRespectsParserConfiguration() throws Exception {
        TestConnection connection = implementation.createConnection(BASE_URL);
        connection.setResponseCode(400);
        connection.setResponseMessage("Bad Request");
        byte[] payload = "{\"flag\":true,\"count\":1}".getBytes(StandardCharsets.UTF_8);
        connection.setInputData(payload);
        connection.setContentLength(payload.length);

        final Response<Map>[] holder = new Response[1];
        RequestBuilder builder = new RequestBuilder("GET", BASE_URL);
        builder.useBoolean(true)
                .useLongs(true)
                .onErrorCodeJSON(response -> {
                    holder[0] = response;
                });

        builder.getAsJsonMap();
        ConnectionRequest executed = findRequest(BASE_URL);
        assertNotNull(executed);
        assertTrue(executed.isFailSilently());
        Response<Map> response = holder[0];
        assertNotNull(response);
        Map data = response.getResponseData();
        assertTrue(data.get("flag") instanceof Boolean);
        assertTrue((Boolean) data.get("flag"));
        assertTrue(data.get("count") instanceof Long);
        assertEquals(1L, ((Long) data.get("count")).longValue());
    }

    private void waitForConnection(final TestConnection connection) {
        CN.invokeAndBlock(new Runnable() {
            public void run() {
                long deadline = System.currentTimeMillis() + 2000L;
                while (System.currentTimeMillis() < deadline) {
                    if (connection.isWriteRequested() && connection.getOutputData().length > 0) {
                        return;
                    }
                    try {
                        Thread.sleep(10L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException(e);
                    }
                }
                throw new AssertionError("Timed out waiting for connection to write: " + connection.getUrl());
            }
        });
    }

    private RequestBuilder createConfiguredBuilder() {
        return new RequestBuilder("POST", "https://example.com/items/{id}")
                .contentType("application/json")
                .pathParam("id", "42")
                .queryParam("search", "hello world")
                .queryParam("filter", new String[]{"one", "two"})
                .header("X-Test", "value")
                .basicAuth("user", "pass")
                .body("{\"name\":\"demo\"}")
                .cacheMode(ConnectionRequest.CachingMode.MANUAL)
                .timeout(1500)
                .readTimeout(3000)
                .cookiesEnabled(false)
                .priority(ConnectionRequest.PRIORITY_HIGH)
                .insecure(true)
                .postParameters(Boolean.FALSE);
    }

    private void preparePermutations(String base, List<String> permutations) {
        for (String suffix : permutations) {
            TestConnection conn = implementation.createConnection(base + "?" + suffix);
            conn.setInputData(new byte[0]);
            conn.setResponseCode(200);
            conn.setResponseMessage("OK");
        }
    }

    private TestConnection findSingleConnection(String baseUrl) {
        Collection<TestConnection> connections = implementation.getConnections();
        TestConnection executed = null;
        for (TestConnection connection : connections) {
            if (!connection.getUrl().startsWith(baseUrl)) {
                continue;
            }
            if (!connection.isReadRequested() && !connection.isWriteRequested()) {
                continue;
            }
            if (executed != null) {
                fail("Multiple executed connections found for " + baseUrl);
            }
            executed = connection;
        }
        assertNotNull(executed, "No executed connection found for " + baseUrl);
        return executed;
    }

    private ConnectionRequest findRequest(String baseUrl) {
        List<ConnectionRequest> requests = implementation.getQueuedRequests();
        ConnectionRequest match = null;
        for (ConnectionRequest request : requests) {
            if (request.getUrl() == null) {
                continue;
            }
            if (!request.getUrl().startsWith(baseUrl)) {
                continue;
            }
            if (match != null) {
                fail("Multiple requests found for " + baseUrl);
            }
            match = request;
        }
        return match;
    }

    private Map<String, List<String>> parseQuery(String url) {
        int idx = url.indexOf('?');
        Map<String, List<String>> out = new HashMap<String, List<String>>();
        if (idx < 0) {
            return out;
        }
        String query = url.substring(idx + 1);
        String[] pairs = query.split("&");
        for (String pair : pairs) {
            String[] parts = pair.split("=", 2);
            String key = parts[0];
            String value = parts.length > 1 ? parts[1] : "";
            List<String> values = out.get(key);
            if (values == null) {
                values = new ArrayList<String>();
                out.put(key, values);
            }
            values.add(value);
        }
        return out;
    }
}
