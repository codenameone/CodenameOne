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
package com.codename1.mcp;

import com.codename1.ai.Tool;
import com.codename1.junit.UITestBase;
import com.codename1.testing.TestCodenameOneImplementation;
import com.codename1.ui.DisplayTest;
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The Streamable HTTP MCP client against a scripted server.
class MCPHttpClientTest extends UITestBase {
    private static final String URL = "https://mcp.example.com/mcp";

    @AfterEach
    void clear() {
        TestCodenameOneImplementation.getInstance().clearNetworkMocks();
    }

    private static <T> T await(AsyncResource<T> r) {
        int budget = 20000;
        while (!r.isDone() && budget > 0) {
            DisplayTest.flushEdt();
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            budget -= 10;
        }
        DisplayTest.flushEdt();
        assertTrue(r.isDone(), "request did not settle");
        return r.get();
    }

    @Test
    void initializesListsToolsFromAnEventStreamAndCallsThem() throws Exception {
        final List<String> methods = new ArrayList<String>();
        final List<String> sessions = new ArrayList<String>();
        final List<String> auth = new ArrayList<String>();
        TestCodenameOneImplementation.getInstance().setNetworkMockHandler(
                new TestCodenameOneImplementation.NetworkMockHandler() {
                    @Override
                    public void handle(TestCodenameOneImplementation.TestConnection c) {
                        String body = new String(c.getOutputData(), StandardCharsets.UTF_8);
                        Map<String, Object> req;
                        try {
                            req = MCPJson.parse(body);
                        } catch (java.io.IOException e) {
                            throw new IllegalStateException(e);
                        }
                        String method = (String) req.get("method");
                        methods.add(method);
                        sessions.add(c.getHeaders().get("Mcp-Session-Id"));
                        auth.add(c.getHeaders().get("Authorization"));
                        Object id = req.get("id");
                        String reply;
                        if ("initialize".equals(method)) {
                            c.setHeader("Mcp-Session-Id", "s-42");
                            reply = "{\"jsonrpc\":\"2.0\",\"id\":" + id
                                    + ",\"result\":{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{}}}";
                        } else if ("tools/list".equals(method)) {
                            reply = "event: message\ndata: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\"}\n\n"
                                    + "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":{\"tools\":"
                                    + "[{\"name\":\"edit\",\"description\":\"Runs code\",\"inputSchema\":{\"type\":"
                                    + "\"object\",\"properties\":{\"code\":{\"type\":\"string\"}}}}]}}\n\n";
                        } else if ("tools/call".equals(method)) {
                            reply = "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":{\"content\":[{\"type\":"
                                    + "\"text\",\"text\":\"{\\\"design\\\":\\\"d42\\\"}\"}],\"isError\":false}}";
                        } else {
                            c.setResponseCode(202);
                            reply = "";
                        }
                        c.setInputData(reply.getBytes(StandardCharsets.UTF_8));
                    }
                });
        MCPHttpClient mcp = new MCPHttpClient(URL).setBearerToken("tok");
        List<Tool> tools = await(mcp.listTools());
        assertEquals(1, tools.size());
        assertEquals("edit", tools.get(0).getName());
        assertTrue(tools.get(0).getParametersJsonSchema().contains("code"));
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        args.put("code", "engine.block.findAll()");
        Map<String, Object> r = await(mcp.callTool("edit", args));
        assertEquals("{\"design\":\"d42\"}", MCPHttpClient.textOf(r));
        // Both wait at once, and to the network queue they look the same.
        AsyncResource<Map<String, Object>> one = mcp.callTool("edit", args);
        AsyncResource<Map<String, Object>> two = mcp.callTool("edit", args);
        assertEquals("{\"design\":\"d42\"}", MCPHttpClient.textOf(await(one)));
        assertEquals("{\"design\":\"d42\"}", MCPHttpClient.textOf(await(two)));
        assertEquals("initialize", methods.get(0));
        assertTrue(methods.contains("notifications/initialized"));
        assertEquals("s-42", sessions.get(sessions.size() - 1), "the session id is sent after initialize");
        assertEquals("Bearer tok", auth.get(0));
    }

    /// Whoever asked hears that nobody answered.
    @Test
    void aLostConnectionIsAnError() {
        TestCodenameOneImplementation.getInstance().setConnectionResponseProvider(url -> {
            throw MCPHttpClientTest.<RuntimeException>unchecked(new java.io.IOException("refused"));
        });
        try {
            AsyncResource<List<Tool>> tools = new MCPHttpClient(URL).listTools();
            final List<String> heard = new ArrayList<String>();
            tools.except(error -> heard.add(String.valueOf(error.getMessage())));
            for (int i = 0; i < 300 && heard.isEmpty(); i++) {
                DisplayTest.flushEdt();
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            assertEquals(1, heard.size(), "nobody was told");
            assertTrue(heard.get(0).contains("refused"), heard.get(0));
        } finally {
            TestCodenameOneImplementation.getInstance().setConnectionResponseProvider(null);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T unchecked(Throwable any) throws T {
        throw (T) any;
    }

    @Test
    void findResponsePicksTheMatchingIdFromAStream() throws Exception {
        String sse = "data: {\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"a\":1}}\r\n\r\n"
                + "data: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"b\":2}}";
        Map<String, Object> m = MCPHttpClient.findResponse(sse, 2);
        assertTrue(((Map<?, ?>) m.get("result")).containsKey("b"));
    }
}
