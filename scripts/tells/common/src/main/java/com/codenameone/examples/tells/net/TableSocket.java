/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.tells.net;

import com.codename1.io.JSONParser;
import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.io.WebSocket;
import com.codename1.ui.CN;
import com.codenameone.examples.tells.AppConfig;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The table socket, `/ws/table`. It is opened with a single-use ticket from
/// the REST API -- a browser cannot put a bearer token on a WebSocket -- and
/// carries small JSON frames both ways. Every frame and the close are
/// delivered on the EDT.
public final class TableSocket {
    /// Receives the server's frames.
    public interface Listener {
        void frame(Map<String, Object> frame);

        void closed(String why);
    }

    private final Listener listener;
    private WebSocket socket;
    private boolean closing;

    public TableSocket(Listener listener) {
        this.listener = listener;
    }

    /// Opens the socket with `ticket`.
    public void open(String ticket) {
        String base = AppConfig.serverUrl();
        String ws = base.startsWith("https") ? "wss" + base.substring(5) : "ws" + base.substring(4);
        socket = WebSocket.build(ws + "/ws/table?ticket=" + Util.encodeUrl(ticket))
                .onTextMessage((s, text) -> {
                    Map<String, Object> f;
                    try {
                        f = JSONParser.parseJSON(text);
                    } catch (Exception malformed) {
                        Log.p("Unreadable table frame: " + malformed.getMessage());
                        return;
                    }
                    CN.callSerially(() -> listener.frame(f));
                })
                .onClose((s, code, reason) -> CN.callSerially(() -> {
                    if (!closing) {
                        listener.closed(code == 4401 ? "The table did not accept the ticket" : "Lost the table");
                    }
                }))
                .onError((s, ex) -> Log.p("Table socket: " + ex.getMessage()));
        socket.connect(15000);
    }

    /// Sends `{"type": type, key: value, ...}`.
    public void send(String type, Object... pairs) {
        if (socket == null) {
            return;
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("type", type);
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            m.put((String) pairs[i], pairs[i + 1]);
        }
        try {
            socket.send(JSONParser.mapToJson(m));
        } catch (Exception notOpen) {
            Log.p("Table socket send: " + notOpen.getMessage());
        }
    }

    public void close() {
        closing = true;
        if (socket != null) {
            socket.close();
        }
    }

    // ---- reading frames: the parser answers doubles and, on some ports,
    // strings for booleans ----------------------------------------------------

    public static int num(Object o) {
        if (o instanceof Number) {
            return ((Number) o).intValue();
        }
        if (o instanceof String) {
            try {
                return (int) Double.parseDouble((String) o);
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return 0;
    }

    public static boolean bool(Object o) {
        return o instanceof Boolean ? ((Boolean) o).booleanValue() : "true".equals(o);
    }

    public static String str(Object o) {
        return o instanceof String ? (String) o : o == null ? null : String.valueOf(o);
    }

    @SuppressWarnings("unchecked")
    public static List<Object> list(Object o) {
        return o instanceof List ? (List<Object>) o : new java.util.ArrayList<Object>();
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }
}
