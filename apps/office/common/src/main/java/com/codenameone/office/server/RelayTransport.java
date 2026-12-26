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
import com.codenameone.office.e2ee.DocumentCrypto;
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
        /// - `snapshot`: the server's snapshot the operations continue from, or null
        /// - `serverOps`: the operations the server holds after it
        /// - `owner`: whether this person owns the document
        ///
        /// #### Returns
        ///
        /// the session, or `null` to wait for more operations
        CollabSession join(String snapshot, List<Op> serverOps, boolean owner);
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

        /// Where the channel is: `connecting`, `syncing` (connected, catching up with
        /// the server), `waiting` (the owner has not opened the document yet), `live`
        /// or `offline`.
        ///
        /// #### Parameters
        ///
        /// - `state`: the state
        default void state(String state) {
        }

        /// How many of this person's edits the server has not yet confirmed as stored.
        /// Zero means every edit made so far is safe on the server.
        ///
        /// #### Parameters
        ///
        /// - `unsaved`: the count
        default void unsaved(int unsaved) {
        }

        /// The server gave this person a different role on a later connection: the owner
        /// changed their access while the document was open. The first role comes with
        /// [#joined].
        ///
        /// #### Parameters
        ///
        /// - `role`: `owner`, `editor` or `reader`
        default void roleChanged(String role) {
        }
    }

    private static final int PING_MILLIS = 25000;
    private static final int BAD_REQUEST = 4400;
    private static final int NOT_SIGNED_IN = 4401;
    private static final int NO_ACCESS = 4403;
    /// The close code of a document that changed under the connection -- server
    /// processing turned on or off, or this person's role changed -- which this person
    /// may still open: the channel reconnects, through [#setOnChanged] when it is set.
    public static final int CHANGED = 4409;
    private static final String READER = "reader";
    /// The state of a channel whose document has to be opened again: the person was made an
    /// editor after editing while they could only view, and those edits must never be sent.
    public static final String REOPEN = "reopen";
    /// The close code the relay sends when the document's paying account is full.
    public static final int STORAGE_FULL = 4413;
    /// The state of a channel paused because the account is full.
    public static final String STORAGE_FULL_STATE = "storage-full";

    /// Runs work later; a test seam for the reconnect timer.
    public interface Scheduler {
        /// Runs `r` on the EDT after `millis`.
        ///
        /// #### Parameters
        ///
        /// - `millis`: the delay
        /// - `r`: the work
        void later(int millis, Runnable r);
    }

    private Scheduler scheduler = (millis, r) -> CN.setTimeout(millis, () -> CN.callSerially(r));
    // set while paused for a full account: retried when there may be room, never on a timer
    private Runnable spaceRetry;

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
    private String snapshot;
    private final List<Op> outbox = new ArrayList<Op>();
    private Timer pinger;
    private int refused;
    private String state = "";
    private DocumentCrypto crypto;
    private String cryptoReplica;
    // asked for when a sealed frame does not open: the members changed somewhere else (a
    // share from another device or by another member) and the key state is out of date
    private Runnable staleKeys;
    // a fresh key state was asked for and no sealed frame has opened since: a frame that
    // still does not open is not from a member, and asking again would reconnect forever
    private boolean staleAsked;
    // asked for on CHANGED: finds the document's form again and calls rekey
    private Runnable changed;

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
        refused = 0;
        connect();
    }

    /// Replaces the reconnect timer; for tests.
    ///
    /// #### Parameters
    ///
    /// - `s`: runs the reconnects
    public void setScheduler(Scheduler s) {
        scheduler = s;
    }

    /// Whether the channel is paused because the document's account is full.
    ///
    /// #### Returns
    ///
    /// true until [#retry], or until there is room again
    public boolean isPausedForStorage() {
        return spaceRetry != null;
    }

    /// Connects again a channel paused because the account was full: the person freed
    /// space, got more, or asked to try again. Does nothing otherwise.
    public void retry() {
        if (spaceRetry == null || !wanted) {
            return;
        }
        StorageSpace.forget(spaceRetry);
        spaceRetry = null;
        attempts = 0;
        connect();
    }

    /// Closes the channel. The session, if any, is the caller's to close.
    public void stop() {
        if (spaceRetry != null) {
            StorageSpace.forget(spaceRetry);
            spaceRetry = null;
        }
        wanted = false;
        generation++;
        drop();
    }

    /// Closes the channel and says it is offline: the document stays open, its edits wait
    /// in the local log for the next time it is opened.
    public void goOffline() {
        stop();
        state("offline");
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
        if (READER.equals(role) || ops.isEmpty()) {
            // a reader's edits stay local; the relay would refuse them
            return;
        }
        if (socket != null && synced) {
            socket.send(crypto == null ? OpCodec.encodeAll(ops) : crypto.sealOps(ops));
        } else {
            outbox.addAll(ops);
        }
    }

    private void connect() {
        if (wanted) {
            state("connecting");
            connector.connect(this, ++generation);
        }
    }

    private void state(String s) {
        if (!s.equals(state)) {
            state = s;
            if (listener != null) {
                listener.state(s);
            }
        }
    }

    /// The channel's state, as last reported to the listener.
    ///
    /// #### Returns
    ///
    /// the state
    public String getState() {
        return state;
    }

    /// Sends this person's presence (caret, selection) to the others. The server adds
    /// who it is from. Dropped while not live: presence is ephemeral.
    ///
    /// #### Parameters
    ///
    /// - `fields`: the frame's fields after `type`, as JSON members (`"part":"x",...`),
    ///   or an empty string
    public void sendPresence(String fields) {
        if (socket != null && synced) {
            if (crypto != null) {
                // the server relays the sealed frame and adds only who sent it
                String sealed = crypto.seal(DocumentCrypto.PRESENCE, cryptoReplica, utf8("{" + fields + "}"));
                socket.send("{\"type\":\"presence\",\"e\":\"" + jsonEscape(sealed) + "\"}");
                return;
            }
            socket.send("{\"type\":\"presence\"" + (fields.length() > 0 ? "," + fields : "") + "}");
        }
    }

    private void reportUnsaved() {
        if (listener != null && session != null) {
            listener.unsaved(session.unacknowledged());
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
        state("syncing");
        initial.clear();
        snapshot = null;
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
        List<Op> ops = crypto == null ? OpCodec.decodeAll(text) : crypto.openOps(text);
        if (crypto != null) {
            if (!ops.isEmpty()) {
                staleAsked = false;
            } else if (text.trim().length() > 0 && staleKeys != null && !staleAsked) {
                staleAsked = true;
                staleKeys.run();
                return;
            }
        }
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
        if ("snapshot".equals(type)) {
            Object data = json.get("data");
            if (data instanceof String) {
                snapshot = (String) data;
                if (session != null) {
                    // after a reconnect: whatever of it this replica lacks, it now has
                    session.getDocument().mergeSnapshot(snapshot);
                }
            }
        } else if ("ready".equals(type)) {
            Object r = json.get("role");
            String was = role;
            role = r instanceof String ? (String) r : READER;
            if (session != null) {
                // a reconnect after the owner changed this person's access
                session.setViewOnly(READER.equals(role));
                if (listener != null && !role.equals(was)) {
                    listener.roleChanged(role);
                }
            }
            Map<String, Long> version = session == null ? new HashMap<String, Long>()
                    : session.getDocument().getVersion();
            socket.send("{\"type\":\"hello\",\"version\":\"" + jsonEscape(OpCodec.encodeVersion(version)) + "\"}");
        } else if ("synced".equals(type)) {
            synced = true;
            refused = 0;
            if (session == null) {
                tryJoin();
                if (session == null) {
                    state("waiting");
                }
            } else if (!READER.equals(role) && session.isStrayed()) {
                // made an editor after editing while they could only view: what is on this
                // device holds edits nobody took, and sending what the server lacks would
                // send those too. The document is opened again from the server instead.
                stop();
                state(REOPEN);
            } else {
                resend();
                state("live");
            }
        } else if ("ack".equals(type)) {
            Object v = json.get("version");
            if (v instanceof Map && session != null) {
                Map<String, Long> version = new HashMap<String, Long>();
                for (Object e : ((Map<?, ?>) v).entrySet()) {
                    Map.Entry<?, ?> me = (Map.Entry<?, ?>) e;
                    if (me.getKey() instanceof String && me.getValue() instanceof Number) {
                        version.put((String) me.getKey(), Long.valueOf(((Number) me.getValue()).longValue()));
                    }
                }
                session.acknowledged(version);
                reportUnsaved();
            }
        } else if (crypto != null && "presence".equals(type)) {
            Map<String, Object> inner = openPresence(json);
            if (inner != null && listener != null) {
                listener.presence(inner);
            }
        } else if (("presence".equals(type) || "peers".equals(type) || "join".equals(type)
                || "leave".equals(type) || "title".equals(type)) && listener != null) {
            listener.presence(json);
        }
    }

    private void tryJoin() {
        CollabSession s = joiner.join(snapshot, new ArrayList<Op>(initial), "owner".equals(role));
        if (s == null) {
            return;
        }
        initial.clear();
        session = s;
        s.setViewOnly(READER.equals(role));
        List<Op> early = new ArrayList<Op>(outbox);
        outbox.clear();
        s.setTransport(this);
        send(early);
        state("live");
        if (listener != null) {
            listener.joined(s, role);
        }
        reportUnsaved();
    }

    // back after a loss: send whatever of ours the server's log does not have, which
    // covers both what was made offline and what was in flight when the line dropped
    private void resend() {
        // what the server has: its snapshot, then its log
        CollabDocument theirs = snapshot == null ? new CollabDocument("relay-version")
                : CollabDocument.fromSnapshot("relay-version", snapshot);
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
        // 4401 is most often a ticket or a token that expired while the line was down:
        // a new connection asks for a fresh ticket, which refreshes the token. Only a
        // refusal repeated without ever getting through means the person is signed out.
        // Either way nothing is discarded: unconfirmed edits stay in the local log and
        // go out on the next connection, from this session or the next one.
        if (code == NOT_SIGNED_IN) {
            refused++;
        }
        if (code == NOT_SIGNED_IN && refused < 3) {
            failed(gen);
            return;
        }
        if (code == CHANGED) {
            // nothing was taken from this person: reconnect, under the document's new
            // form when someone can find it. The edits wait in the log meanwhile
            attempts = 0;
            generation++;
            drop();
            if (changed != null) {
                changed.run();
            } else {
                connect();
            }
            return;
        }
        if (code == STORAGE_FULL) {
            // the account is full: reconnecting every few seconds would only be refused
            // again. The edits stay in the local log; the channel waits for room.
            generation++;
            drop();
            spaceRetry = this::retry;
            StorageSpace.whenFreed(spaceRetry);
            state(STORAGE_FULL_STATE);
            return;
        }
        if (code == BAD_REQUEST || code == NOT_SIGNED_IN || code == NO_ACCESS) {
            wanted = false;
            generation++;
            drop();
            state("offline");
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
        state("offline");
        int delay = 1000 << Math.min(attempts++, 5);
        // only if nothing happened to the channel meanwhile: stopped and started again,
        // it has a connection of its own, and connecting here would take its place
        scheduler.later(delay, () -> {
            if (waiting == generation) {
                connect();
            }
        });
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

    /// Makes this transport end-to-end encrypted: operations and presence are sealed
    /// before they leave and opened on arrival, and anything that does not verify is
    /// dropped. Null returns to plain frames, for documents the server may process.
    ///
    /// #### Parameters
    ///
    /// - `c`: the document's crypto state, holding a key for the current epoch
    ///
    /// - `replica`: this session's replica id, which numbers sealed presence frames
    public void setCrypto(DocumentCrypto c, String replica) {
        crypto = c;
        cryptoReplica = replica;
    }

    /// Takes a new key state for an encrypted document whose members changed while it was
    /// open, and connects again: what the server holds that the old state could not open --
    /// a new member's edits, refused as from a stranger -- arrives once more and opens now.
    ///
    /// #### Parameters
    ///
    /// - `c`: the document's crypto state, opened afresh
    public void rekey(DocumentCrypto c) {
        crypto = c;
        if (wanted && spaceRetry == null) {
            generation++;
            drop();
            connect();
        }
    }

    /// Whether operations and presence are sealed now.
    ///
    /// #### Returns
    ///
    /// true while the transport holds a key state
    public boolean isSealed() {
        return crypto != null;
    }

    /// What to run when a sealed frame does not open, once until one does: it should find
    /// the document's current members and call [#rekey].
    ///
    /// #### Parameters
    ///
    /// - `r`: the refresh, or null
    public void setOnStaleKeys(Runnable r) {
        staleKeys = r;
    }

    /// What to run when the server says the document changed form ([#CHANGED]): it
    /// should find whether the document is encrypted now and call [#rekey], which
    /// connects again. Unset, the channel just reconnects.
    ///
    /// #### Parameters
    ///
    /// - `r`: the refresh, or null
    public void setOnChanged(Runnable r) {
        changed = r;
    }

    private Map<String, Object> openPresence(Map<String, Object> outer) {
        Object e = outer.get("e");
        if (!(e instanceof String)) {
            return null;
        }
        byte[] plain = crypto.open((String) e, DocumentCrypto.PRESENCE);
        if (plain == null) {
            return null;
        }
        Map<String, Object> inner;
        try {
            String text = new String(plain, "UTF-8");
            inner = new JSONParser().parseJSON(new CharArrayReader(text.toCharArray()));
        } catch (IOException malformed) {
            return null;
        }
        inner.put("type", "presence");
        Object user = outer.get("user");
        if (user != null) {
            inner.put("user", user);
        }
        return inner;
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e.toString()); //NOPMD PreserveStackTrace - every platform has UTF-8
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
                    if (code == 401) {
                        // the ticket request itself was refused: the sign-in is gone
                        OfficeServer.refused();
                    }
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
