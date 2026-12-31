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
import com.codename1.ai.ToolCall;
import com.codename1.ai.ToolLoop;
import com.codename1.impl.HandlesSilentFailure;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.NetworkManager;
import com.codename1.ui.Display;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A client for an MCP server reached over Streamable HTTP: it lists the server's tools and
/// calls them. With `ToolLoop` this lets any tool-capable `LlmClient` drive a remote MCP
/// server, such as a hosted design or editing service.
///
/// ```java
/// String token = "YOUR_SERVER_TOKEN";
/// String key = "YOUR_API_KEY";
/// MCPHttpClient mcp = new MCPHttpClient("https://example.com/mcp").setBearerToken(token);
/// mcp.listTools().ready(tools -> {
///     ChatRequest req = ChatRequest.builder()
///             .addMessage(ChatMessage.user("Make a poster for Friday's concert"))
///             .tools(tools).build();
///     ToolLoop.run(LlmClient.anthropic(key), req, 10, mcp.executor());
/// });
/// ```
///
/// The session id the server assigns on `initialize` is kept and sent with every later
/// request. Replies may be plain JSON or a `text/event-stream`; both are read.
public final class MCPHttpClient {
    /// The protocol version this client asks for.
    public static final String PROTOCOL_VERSION = "2025-06-18";

    private final String url;
    private final Map<String, String> headers = new LinkedHashMap<String, String>();
    private String sessionId;
    private String protocol = PROTOCOL_VERSION;
    private AsyncResource<Map<String, Object>> initialized;
    private long nextId = 1;

    /// A client for the server at `url`.
    ///
    /// #### Parameters
    ///
    /// - `url`: the server's MCP endpoint
    public MCPHttpClient(String url) {
        if (url == null || url.length() == 0) {
            throw new IllegalArgumentException("url is required");
        }
        this.url = url;
    }

    /// Sends `Authorization: Bearer <token>` with every request.
    ///
    /// #### Parameters
    ///
    /// - `token`: the token
    public MCPHttpClient setBearerToken(String token) {
        return setHeader("Authorization", "Bearer " + token);
    }

    /// Sends a header with every request.
    ///
    /// #### Parameters
    ///
    /// - `name`: header name
    /// - `value`: its value; null removes it
    public MCPHttpClient setHeader(String name, String value) {
        if (value == null) {
            headers.remove(name);
        } else {
            headers.put(name, value);
        }
        return this;
    }

    /// The endpoint.
    public String getUrl() {
        return url;
    }

    /// Connects, if not yet connected, and answers the server's `initialize` result.
    public AsyncResource<Map<String, Object>> initialize() {
        if (initialized != null) {
            return initialized;
        }
        final AsyncResource<Map<String, Object>> out = new AsyncResource<Map<String, Object>>();
        initialized = out;
        Map<String, Object> clientInfo = new LinkedHashMap<String, Object>();
        clientInfo.put("name", "codenameone");
        clientInfo.put("version", "1");
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("protocolVersion", PROTOCOL_VERSION);
        params.put("capabilities", new LinkedHashMap<String, Object>());
        params.put("clientInfo", clientInfo);
        rpc("initialize", params, true).ready(new SuccessCallback<Map<String, Object>>() {
            @Override
            public void onSucess(final Map<String, Object> result) {
                Object v = result.get("protocolVersion");
                if (v instanceof String) {
                    protocol = (String) v;
                }
                // The protocol has the client send this before any other request.
                // Completing at once let the next call race it on another network
                // thread, so a server could see tools/list before it.
                // A server answers this with an empty 202 at once; one that never
                // does must not hold initialize for the default five minutes.
                Request note = post(envelope("notifications/initialized", null, null), false, 10000);
                note.result.ready(new SuccessCallback<String>() {
                    @Override
                    public void onSucess(String ignored) {
                        out.complete(result);
                    }
                }).except(new SuccessCallback<Throwable>() {
                    @Override
                    public void onSucess(Throwable t) {
                        // A notification has no reply to check; the session is
                        // usable whether or not the server acknowledged it.
                        out.complete(result);
                    }
                });
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                initialized = null; // NOPMD LateCallback - no second one starts while this is set
                out.error(t);
            }
        });
        return out;
    }

    /// The server's tools as `Tool`s carrying each one's name, description and input
    /// schema. They have no handlers; run them with `executor()` or `callTool`.
    public AsyncResource<List<Tool>> listTools() {
        final AsyncResource<List<Tool>> out = new AsyncResource<List<Tool>>();
        call("tools/list", new LinkedHashMap<String, Object>()).ready(new SuccessCallback<Map<String, Object>>() {
            @Override
            public void onSucess(Map<String, Object> result) {
                List<Tool> tools = new ArrayList<Tool>();
                Object list = result.get("tools");
                if (list instanceof List) {
                    for (Object o : (List<?>) list) {
                        if (!(o instanceof Map)) {
                            continue;
                        }
                        Map<?, ?> t = (Map<?, ?>) o;
                        Object name = t.get("name");
                        if (!(name instanceof String)) {
                            continue;
                        }
                        Object desc = t.get("description");
                        Object schema = t.get("inputSchema");
                        tools.add(new Tool((String) name, desc instanceof String ? (String) desc : "",
                                schema == null ? null : MCPJson.toJson(schema)));
                    }
                }
                out.complete(tools);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                out.error(t);
            }
        });
        return out;
    }

    /// Calls a tool.
    ///
    /// #### Parameters
    ///
    /// - `name`: the tool
    /// - `arguments`: its arguments; null for none
    ///
    /// #### Returns
    ///
    /// the result: its `content` list of `text` and `image` parts and `isError`
    public AsyncResource<Map<String, Object>> callTool(String name, Map<String, Object> arguments) {
        Map<String, Object> params = new LinkedHashMap<String, Object>();
        params.put("name", name);
        params.put("arguments", arguments == null ? new LinkedHashMap<String, Object>() : arguments);
        return call("tools/call", params);
    }

    /// Runs `ToolLoop` calls against this server. A tool that reports `isError` is
    /// answered to the model as an error so it can recover.
    public ToolLoop.Executor executor() {
        return new ToolLoop.Executor() {
            @Override
            public AsyncResource<String> execute(ToolCall call) {
                final AsyncResource<String> out = new AsyncResource<String>();
                Map<String, Object> args;
                try {
                    String json = call.getArgumentsJson();
                    args = json == null || json.trim().length() == 0
                            ? new LinkedHashMap<String, Object>() : MCPJson.parse(json);
                } catch (IOException e) {
                    out.complete(ToolLoop.errorJson(e));
                    return out;
                }
                callTool(call.getName(), args).ready(new SuccessCallback<Map<String, Object>>() {
                    @Override
                    public void onSucess(Map<String, Object> r) {
                        out.complete(MCPJson.toJson(r));
                    }
                }).except(new SuccessCallback<Throwable>() {
                    @Override
                    public void onSucess(Throwable t) {
                        out.complete(ToolLoop.errorJson(t));
                    }
                });
                return out;
            }
        };
    }

    /// The text parts of a tool result joined by newlines.
    ///
    /// #### Parameters
    ///
    /// - `result`: a `callTool` result
    public static String textOf(Map<String, Object> result) {
        StringBuilder b = new StringBuilder();
        for (Map<?, ?> part : parts(result, "text")) {
            Object t = part.get("text");
            if (t != null) {
                if (b.length() > 0) {
                    b.append('\n');
                }
                b.append(t);
            }
        }
        return b.toString();
    }

    /// The parts of a tool result with the given `type`, such as `image`, whose `data` is
    /// base64 and `mimeType` names the format.
    ///
    /// #### Parameters
    ///
    /// - `result`: a `callTool` result
    /// - `type`: the part type
    public static List<Map<?, ?>> parts(Map<String, Object> result, String type) {
        List<Map<?, ?>> out = new ArrayList<Map<?, ?>>();
        Object content = result == null ? null : result.get("content");
        if (content instanceof List) {
            for (Object o : (List<?>) content) {
                if (o instanceof Map && type.equals(((Map<?, ?>) o).get("type"))) {
                    out.add((Map<?, ?>) o);
                }
            }
        }
        return out;
    }

    private AsyncResource<Map<String, Object>> call(final String method, final Map<String, Object> params) {
        final AsyncResource<Map<String, Object>> out = new AsyncResource<Map<String, Object>>();
        initialize().ready(new SuccessCallback<Map<String, Object>>() {
            @Override
            public void onSucess(Map<String, Object> ignored) {
                rpc(method, params, false).ready(new SuccessCallback<Map<String, Object>>() {
                    @Override
                    public void onSucess(Map<String, Object> r) {
                        out.complete(r);
                    }
                }).except(new SuccessCallback<Throwable>() {
                    @Override
                    public void onSucess(Throwable t) {
                        out.error(t);
                    }
                });
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                out.error(t);
            }
        });
        return out;
    }

    private String envelope(String method, Map<String, Object> params, Long id) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("jsonrpc", "2.0");
        if (id != null) {
            m.put("id", id);
        }
        m.put("method", method);
        if (params != null) {
            m.put("params", params);
        }
        return MCPJson.toJson(m);
    }

    private AsyncResource<Map<String, Object>> rpc(String method, Map<String, Object> params, boolean init) {
        final long id = nextId++;
        final AsyncResource<Map<String, Object>> out = new AsyncResource<Map<String, Object>>();
        final Request r = post(envelope(method, params, Long.valueOf(id)), init);
        r.result.ready(new SuccessCallback<String>() {
            @Override
            public void onSucess(String body) {
                try {
                    Map<String, Object> msg = findResponse(body, id);
                    Object err = msg.get("error");
                    if (err instanceof Map) {
                        Object m = ((Map<?, ?>) err).get("message");
                        out.error(new IOException("MCP error: " + (m == null ? MCPJson.toJson(err) : m)));
                        return;
                    }
                    Object res = msg.get("result");
                    if (res instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> rm = (Map<String, Object>) res;
                        out.complete(rm);
                    } else {
                        out.complete(new LinkedHashMap<String, Object>());
                    }
                } catch (IOException e) {
                    out.error(e);
                }
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                out.error(t);
            }
        });
        return out;
    }

    /// Finds the JSON-RPC response with `id` in a reply that is either one JSON object or a
    /// server-sent event stream.
    static Map<String, Object> findResponse(String body, long id) throws IOException {
        String trimmed = body == null ? "" : body.trim();
        if (trimmed.startsWith("{")) {
            return MCPJson.parse(trimmed);
        }
        StringBuilder data = new StringBuilder();
        int start = 0;
        int len = trimmed.length();
        while (start <= len) {
            int end = trimmed.indexOf('\n', start);
            if (end < 0) {
                end = len;
            }
            String line = trimmed.substring(start, end);
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            if (line.startsWith("data:")) {
                if (data.length() > 0) {
                    data.append('\n');
                }
                data.append(line.substring(5).trim());
            }
            if (line.length() == 0 || end == len) {
                if (data.length() > 0) {
                    Map<String, Object> m = MCPJson.parse(data.toString());
                    Object mid = m.get("id");
                    if (mid instanceof Number && ((Number) mid).longValue() == id) {
                        return m;
                    }
                    data.setLength(0);
                }
            }
            start = end + 1;
        }
        throw new IOException("No response with id " + id + " in the server's reply");
    }

    private Request post(String json, boolean init) {
        return post(json, init, 0);
    }

    /// `timeout` in milliseconds, or 0 for the network manager's default. Set
    /// here because it must be in place before the request is queued.
    private Request post(String json, boolean init, int timeout) {
        Request r = new Request(json, init);
        if (timeout > 0) {
            r.setTimeout(timeout);
        }
        r.setUrl(url);
        r.setPost(true);
        r.setHttpMethod("POST");
        r.setContentType("application/json");
        r.addRequestHeader("Accept", "application/json, text/event-stream");
        if (!init) {
            r.addRequestHeader("MCP-Protocol-Version", protocol);
        }
        if (sessionId != null) {
            r.addRequestHeader("Mcp-Session-Id", sessionId);
        }
        for (Map.Entry<String, String> h : headers.entrySet()) {
            r.addRequestHeader(h.getKey(), h.getValue());
        }
        r.setFailSilently(true);
        r.setReadResponseForErrors(true);
        // All calls go to one address and differ only in the body, which is not
        // compared: a second one would be taken for a duplicate and never answered.
        r.setDuplicateSupported(true);
        NetworkManager.getInstance().addToQueue(r);
        return r;
    }

    private final class Request extends ConnectionRequest implements HandlesSilentFailure {
        private final byte[] body;
        private final boolean init;
        final AsyncResource<String> result = new AsyncResource<String>();

        Request(String json, boolean init) {
            this.init = init;
            try {
                this.body = json.getBytes("UTF-8");
            } catch (java.io.UnsupportedEncodingException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }

        @Override
        protected void buildRequestBody(OutputStream os) throws IOException {
            os.write(body);
        }

        @Override
        protected void readHeaders(Object connection) throws IOException {
            super.readHeaders(connection);
            if (init) {
                final String sid = getHeader(connection, "Mcp-Session-Id");
                if (sid != null && sid.length() > 0) {
                    Display.getInstance().callSerially(new Runnable() {
                        @Override
                        public void run() {
                            sessionId = sid;
                        }
                    });
                }
            }
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            // Delivered through the result rather than the framework's error dialog.
        }

        @Override
        protected void handleException(final Exception err) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    result.error(err);
                }
            });
        }

        @Override
        protected void postResponse() {
            int code = getResponseCode();
            byte[] data = getResponseData();
            String text;
            try {
                text = data == null ? "" : new String(data, "UTF-8");
            } catch (java.io.UnsupportedEncodingException e) {
                text = "";
            }
            if (code >= 400) {
                result.error(new IOException("MCP server answered HTTP " + code + ": " + text));
            } else {
                result.complete(text);
            }
        }
    }
}
