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
package com.codenameone.office.server;

import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codename1.io.CharArrayReader;
import com.codename1.io.JSONParser;
import com.codename1.io.WebSocket;
import com.codename1.ui.CN;
import com.codenameone.office.sync.CollabSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Timer;

/// Carries one document's operations through the server's relay, `/ws/doc`.
///
/// The server answers a connection with `ready` and the person's role; this replica says
/// `hello` with its version; the server sends its whole stored log as one frame of
/// operation lines (nothing when it is empty) and then `synced`. Only at `synced` is the
/// session started, through [CollabSession#join], because only then is it known whether
/// the document was ever seeded: see there for why that decision cannot be made earlier.
/// When the server holds nothing and this person is not the owner there is no session
/// yet, and the first operations to arrive start it.
///
/// The socket's handlers run on its own thread, so each hands its frame to the EDT; all
/// the state here is the EDT's. A lost connection is retried after 1, 2, 4 ... 32 seconds,
/// and on its `synced` the operations the server is missing are sent again. Closes 4400,
/// 4401 and 4403 (bad request, no sign-in, no access) end the channel for good.
public final class RelayTransport implements CollabSession.Transport {
    /// The open connection, as far as this class needs one; a test seam.
    public interface Socket {
        void send(String text);

        void close();
    }

    /// Opens a connection for a generation and reports what happens on it through
    /// [#opened], [#frame], [#closed] and [#failed], on the EDT; a test seam.
    public interface Connector {
        void connect(RelayTransport relay, int generation);
    }

    /// Starts the session once the server has said what it holds.
    public interface Joiner {
        /// Called on the EDT.
        ///
        /// #### Parameters
        ///
        /// - `serverOps`: the operations the server holds
        /// - `owner`: whether this person owns the document
        ///
        /// #### Returns
        ///
        /// the session, or `null` to wait for more operations
        CollabSession join(List<Op> serverOps, boolean owner);
    }

    /// What the document's screen hears about the channel, on the EDT.
    public interface Listener {
        /// The session started.
        ///
        /// #### Parameters
        ///
        /// - `session`: the session
        /// - `role`: `owner`, `editor` or `reader`
        void joined(CollabSession session, String role);

        /// Another person's presence frame, as parsed.
        ///
        /// #### Parameters
        ///
        /// - `presence`: the frame
        void presence(Map<String, Object> presence);

        /// The server refused the channel for good.
        ///
        /// #### Parameters
        ///
        /// - `code`: the close code, 4400, 4401 or 4403
        void ended(int code);
    }

    private static final int PING_MILLIS = 25000;
    private static final int BAD_REQUEST = 4400;
    private static final int NOT_SIGNED_IN = 4401;
    private static final int NO_ACCESS = 4403;

    private final Connector connector;
    private final Joiner joiner;
    private final Listener listener;
    private Socket socket;
    private boolean wanted;
    private boolean synced;
    private int generation;
    private int attempts;
    private String role;
    private CollabSession session;
    private final List<Op> initial = new ArrayList<Op>();
    private final List<Op> outbox = new ArrayList<Op>();
    private Timer pinger;

    /// A channel for a document on the server [OfficeServer] is connected to.
    ///
    /// #### Parameters
    ///
    /// - `documentId`: the document
    /// - `joiner`: starts the session
    /// - `listener`: hears about it
    public RelayTransport(String documentId, Joiner joiner, Listener listener) {
        this(new WebSocketConnector(documentId), joiner, listener);
    }

    /// A channel over a given connector.
    ///
    /// #### Parameters
    ///
    /// - `connector`: opens connections
    /// - `joiner`: starts the session
    /// - `listener`: hears about it, or `null`
    public RelayTransport(Connector connector, Joiner joiner, Listener listener) {
        this.connector = connector;
        this.joiner = joiner;
        this.listener = listener;
    }

    /// Connects, and keeps connecting until [#stop].
    public void start() {
        if (wanted) {
            return;
        }
        wanted = true;
        attempts = 0;
        connect();
    }

    /// Closes the channel. The session, if any, is the caller's to close.
    public void stop() {
        wanted = false;
        generation++;
        drop();
    }

    /// The role the server gave, once it has.
    ///
    /// #### Returns
    ///
    /// `owner`, `editor`, `reader`, or `null`
    public String getRole() {
        return role;
    }

    /// The session, once started.
    ///
    /// #### Returns
    ///
    /// the session or `null`
    public CollabSession getSession() {
        return session;
    }

    @Override
    public void send(List<Op> ops) {
        if ("reader".equals(role) || ops.isEmpty()) {
            // a reader's edits stay local; the relay would refuse them
            return;
        }
        if (socket != null && synced) {
            socket.send(OpCodec.encodeAll(ops));
        } else {
            outbox.addAll(ops);
        }
    }

    private void connect() {
        if (wanted) {
            connector.connect(this, ++generation);
        }
    }

    /// A connection opened, on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `gen`: the generation it was opened for
    /// - `s`: the connection
    public void opened(int gen, Socket s) {
        if (gen != generation || !wanted) {
            s.close();
            return;
        }
        socket = s;
        attempts = 0;
        synced = false;
        initial.clear();
        if (pinger != null) {
            pinger.cancel();
        }
        // something has to cross an idle connection now and then, or a proxy on the
        // way decides it is dead
        pinger = CN.setInterval(PING_MILLIS, () -> {
            if (gen == generation && socket != null) {
                socket.send("{\"type\":\"ping\"}");
            }
        });
    }

    /// A text frame arrived, on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `gen`: the connection's generation
    /// - `text`: a JSON control frame or operation lines
    public void frame(int gen, String text) {
        if (gen != generation || socket == null) {
            return;
        }
        if (text.startsWith("{")) {
            control(text);
            return;
        }
        List<Op> ops = OpCodec.decodeAll(text);
        if (session != null) {
            session.receive(ops);
            if (!synced) {
                // a reconnect's log: kept until `synced` to learn what the server lacks
                initial.addAll(ops);
            }
            return;
        }
        initial.addAll(ops);
        if (synced) {
            // the owner seeded while this replica waited
            tryJoin();
        }
    }

    private void control(String text) {
        Map<String, Object> json;
        try {
            json = new JSONParser().parseJSON(new CharArrayReader(text.toCharArray()));
        } catch (IOException malformed) {
            return;
        }
        Object type = json.get("type");
        if ("ready".equals(type)) {
            Object r = json.get("role");
            role = r instanceof String ? (String) r : "reader";
            Map<String, Long> version = session == null ? new HashMap<String, Long>()
                    : session.getDocument().getVersion();
            socket.send("{\"type\":\"hello\",\"version\":\"" + jsonEscape(OpCodec.encodeVersion(version)) + "\"}");
        } else if ("synced".equals(type)) {
            synced = true;
            if (session == null) {
                tryJoin();
            } else {
                resend();
            }
        } else if ("presence".equals(type) && listener != null) {
            listener.presence(json);
        }
    }

    private void tryJoin() {
        CollabSession s = joiner.join(new ArrayList<Op>(initial), "owner".equals(role));
        if (s == null) {
            return;
        }
        initial.clear();
        session = s;
        List<Op> early = new ArrayList<Op>(outbox);
        outbox.clear();
        s.setTransport(this);
        send(early);
        if (listener != null) {
            listener.joined(s, role);
        }
    }

    // back after a loss: send whatever of ours the server's log does not have, which
    // covers both what was made offline and what was in flight when the line dropped
    private void resend() {
        CollabDocument theirs = new CollabDocument("relay-version");
        theirs.receiveAll(initial);
        initial.clear();
        outbox.clear();
        send(session.getDocument().opsSince(theirs.getVersion()));
    }

    /// The connection closed, on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `gen`: the connection's generation
    /// - `code`: the close code
    public void closed(int gen, int code) {
        if (gen != generation || !wanted) {
            return;
        }
        if (code == BAD_REQUEST || code == NOT_SIGNED_IN || code == NO_ACCESS) {
            wanted = false;
            generation++;
            drop();
            if (listener != null) {
                listener.ended(code);
            }
            return;
        }
        failed(gen);
    }

    /// The connection failed or could not open, on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `gen`: the connection's generation
    public void failed(int gen) {
        if (gen != generation || !wanted) {
            return;
        }
        final int waiting = ++generation;
        drop();
        int delay = 1000 << Math.min(attempts++, 5);
        // only if nothing happened to the channel meanwhile: stopped and started again,
        // it has a connection of its own, and connecting here would take its place
        CN.setTimeout(delay, () -> CN.callSerially(() -> {
            if (waiting == generation) {
                connect();
            }
        }));
    }

    private void drop() {
        synced = false;
        if (pinger != null) {
            pinger.cancel();
            pinger = null;
        }
        if (socket != null) {
            socket.close();
            socket = null;
        }
    }

    private static String jsonEscape(String s) {
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c < 0x20) {
                String hex = Integer.toHexString(c);
                b.append("\\u00").append(hex.length() < 2 ? "0" : "").append(hex);
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// The real connection: a ticket from the REST contract, then the socket.
    private static final class WebSocketConnector implements Connector {
        private final String documentId;

        WebSocketConnector(String documentId) {
            this.documentId = documentId;
        }

        @Override
        public void connect(final RelayTransport relay, final int gen) {
            if (OfficeServer.documents() == null || OfficeServer.socketUrl() == null
                    || !WebSocket.isSupported()) {
                relay.closed(gen, BAD_REQUEST);
                return;
            }
            OfficeServer.documents().ticket(documentId, resp -> CN.callSerially(() -> {
                int code = resp == null ? 0 : resp.getResponseCode();
                if (code == 401 || code == 403) {
                    relay.closed(gen, code == 401 ? NOT_SIGNED_IN : NO_ACCESS);
                } else if (code != 200 || resp.getResponseData() == null) {
                    relay.failed(gen);
                } else {
                    open(relay, gen, resp.getResponseData().ticket());
                }
            }));
        }

        private static void open(final RelayTransport relay, final int gen, String ticket) {
            final WebSocket ws = WebSocket.build(OfficeServer.socketUrl() + "?ticket=" + ticket);
            final Socket s = new Socket() {
                @Override
                public void send(String text) {
                    ws.send(text);
                }

                @Override
                public void close() {
                    ws.close();
                }
            };
            ws.onConnect(w -> CN.callSerially(() -> relay.opened(gen, s)))
                    .onTextMessage((w, text) -> CN.callSerially(() -> relay.frame(gen, text)))
                    .onClose((w, code, reason) -> CN.callSerially(() -> relay.closed(gen, code)))
                    .onError((w, err) -> CN.callSerially(() -> relay.failed(gen)))
                    .connect(10000);
        }
    }
}
