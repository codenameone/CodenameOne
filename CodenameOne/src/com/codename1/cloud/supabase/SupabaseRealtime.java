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
package com.codename1.cloud.supabase;

import com.codename1.cloud.CloudHttp;
import com.codename1.io.Util;
import com.codename1.io.WebSocket;
import com.codename1.mapping.JsonValues;
import com.codename1.ui.CN;
import com.codename1.util.StringUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Timer;

/// Supabase Realtime over `com.codename1.io.WebSocket`: Phoenix channels
/// with database change events (`postgres_changes`).
///
/// One socket serves every channel. It joins channels, sends a heartbeat
/// every 25 seconds and rejoins after a reconnect. Reconnects back off
/// exponentially, with jitter, up to a minute apart. When the signed-in
/// session changes, the new access token is pushed to every joined channel.
/// Listeners are called on the EDT. On a port without
/// WebSocket support, `isSupported()` is false and `subscribe()` does nothing.
///
/// ```java
/// Supabase supabase = new Supabase("https://xyzcompany.supabase.co", "public-anon-key");
/// supabase.realtime().channel("room1")
///         .onPostgresChanges("INSERT", "public", "messages", null, new SupabaseRealtime.ChangeListener() {
///             public void onChange(String type, Map<String, Object> record, Map<String, Object> oldRecord) {
///                 Log.p("New message " + record.get("text"));
///             }
///         })
///         .subscribe();
/// ```
public class SupabaseRealtime {
    static final int HEARTBEAT_MS = 25000;
    static final int MAX_BACKOFF_MS = 60000;
    static final int EVENT_CONNECTED = 0;
    static final int EVENT_TEXT = 1;
    static final int EVENT_LOST = 2;

    private final Supabase supabase;
    private final List<Channel> channels = new ArrayList<Channel>();
    private Connection connection;
    private Timer heartbeat;
    private boolean open;
    private int ref;
    private Timer pendingReconnect;
    private int attempts;
    private Random random = new Random();
    private Connector connector = new WsConnector();

    /// Receives database changes.
    public interface ChangeListener {
        /// Called on the EDT for each change.
        ///
        /// #### Parameters
        ///
        /// - `type`: `INSERT`, `UPDATE` or `DELETE`
        ///
        /// - `record`: the new row, empty for a delete
        ///
        /// - `oldRecord`: the old row's key columns (all columns with replica identity full), empty for an insert
        void onChange(String type, Map<String, Object> record, Map<String, Object> oldRecord);
    }

    /// The socket the client talks through, replaceable in tests.
    interface Connection {
        void send(String text);

        void close();
    }

    /// Opens a socket. Its events must reach `post`, which moves them to the
    /// EDT; tests install a fake.
    interface Connector {
        Connection open(SupabaseRealtime rt, String url);
    }

    SupabaseRealtime(Supabase supabase) {
        this.supabase = supabase;
    }

    /// True when this port has a WebSocket client.
    ///
    /// #### Returns
    ///
    /// whether realtime works here
    public static boolean isSupported() {
        return WebSocket.isSupported();
    }

    /// Creates a channel. Add listeners, then call `subscribe()`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the channel name
    ///
    /// #### Returns
    ///
    /// the channel
    public Channel channel(String name) {
        return new Channel(this, name);
    }

    /// Closes the socket and drops every channel.
    public void disconnect() {
        channels.clear();
        cancelReconnect();
        stopHeartbeat();
        attempts = 0;
        Connection c = connection;
        connection = null;
        open = false;
        if (c != null) {
            // Events the old socket still delivers name a connection that is
            // no longer current, so they are ignored.
            c.close();
        }
    }

    String socketUrl() {
        String u = supabase.getUrl();
        if (u.startsWith("https://")) {
            u = "wss://" + u.substring(8);
        } else if (u.startsWith("http://")) {
            u = "ws://" + u.substring(7);
        }
        return u + "/realtime/v1/websocket?apikey=" + Util.encodeUriComponent(supabase.getKey()) + "&vsn=1.0.0";
    }

    void setConnection(Connection c) {
        connection = c;
        open = c != null;
    }

    void setConnector(Connector c) {
        connector = c;
    }

    void setRandom(Random r) {
        random = r;
    }

    boolean hasPendingReconnect() {
        return pendingReconnect != null;
    }

    private void ensureConnected() {
        if (connection != null) {
            return;
        }
        connection = connector.open(this, socketUrl());
    }

    /// Moves a socket event onto the EDT. WebSocket handlers run on a
    /// background thread; everything here, and every listener, runs on the
    /// EDT.
    void post(Connection c, int kind, String text) {
        CN.callSerially(new Event(this, c, kind, text));
    }

    void onConnected(Connection c) {
        if (c != connection) { //NOPMD CompareObjectsWithEquals
            return;
        }
        open = true;
        for (int i = 0; i < channels.size(); i++) {
            sendJoin(channels.get(i));
        }
        startHeartbeat();
    }

    void onText(Connection c, String text) {
        if (c != connection) { //NOPMD CompareObjectsWithEquals
            return;
        }
        onMessage(text);
    }

    /// The socket closed or failed. A socket usually reports both, and an
    /// old socket may report late; only the current one counts, and at most
    /// one reconnect is pending.
    void onLost(Connection c) {
        if (c == null || c != connection) { //NOPMD CompareObjectsWithEquals
            return;
        }
        connection = null;
        open = false;
        stopHeartbeat();
        if (!channels.isEmpty() && pendingReconnect == null) {
            pendingReconnect = CN.setTimeout(nextDelay(), new Reconnect(this));
        }
    }

    /// The delay before the next reconnect: exponential from one second,
    /// capped at a minute, with the upper half randomized so clients that
    /// lost the server together do not return together.
    int nextDelay() {
        int base = MAX_BACKOFF_MS;
        if (attempts < 6) {
            base = Math.min(MAX_BACKOFF_MS, 1000 << attempts);
            attempts++;
        }
        int half = base / 2;
        return half + random.nextInt(half + 1);
    }

    private void cancelReconnect() {
        if (pendingReconnect != null) {
            pendingReconnect.cancel();
            pendingReconnect = null;
        }
    }

    void reconnect() {
        pendingReconnect = null;
        if (connection == null && !channels.isEmpty()) {
            ensureConnected();
        }
    }

    /// Called when the auth session changes: joined channels get the new
    /// access token, and a later rejoin reads it too.
    void accessTokenChanged() {
        if (connection == null || !open) {
            return;
        }
        for (int i = 0; i < channels.size(); i++) {
            Map<String, Object> payload = new HashMap<String, Object>();
            payload.put("access_token", supabase.bearer());
            connection.send(message(channels.get(i).topic(), "access_token", payload));
        }
    }

    private void startHeartbeat() {
        stopHeartbeat();
        heartbeat = CN.setInterval(HEARTBEAT_MS, new Heartbeat(this));
    }

    private void stopHeartbeat() {
        if (heartbeat != null) {
            heartbeat.cancel();
            heartbeat = null;
        }
    }

    void sendHeartbeat() {
        if (connection != null && open) {
            connection.send(message("phoenix", "heartbeat", new HashMap<String, Object>()));
        }
    }

    String message(String topic, String event, Map<String, Object> payload) {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("topic", topic);
        m.put("event", event);
        m.put("payload", payload);
        ref++;
        m.put("ref", String.valueOf(ref));
        return StringUtil.newString(CloudHttp.toJson(m));
    }

    void subscribe(Channel c) {
        if (!channels.contains(c)) {
            channels.add(c);
        }
        if (connection == null) {
            if (connector instanceof WsConnector && !isSupported()) {
                return;
            }
            ensureConnected();
            return;
        }
        if (open) {
            sendJoin(c);
        }
    }

    void unsubscribe(Channel c) {
        channels.remove(c);
        if (connection != null && open) {
            connection.send(message(c.topic(), "phx_leave", new HashMap<String, Object>()));
        }
    }

    void sendJoin(Channel c) {
        List<Object> changes = new ArrayList<Object>();
        for (int i = 0; i < c.bindings.size(); i++) {
            Binding b = c.bindings.get(i);
            Map<String, Object> m = new HashMap<String, Object>();
            m.put("event", b.event);
            m.put("schema", b.schema);
            if (b.table != null) {
                m.put("table", b.table);
            }
            if (b.filter != null) {
                m.put("filter", b.filter);
            }
            changes.add(m);
        }
        Map<String, Object> config = new HashMap<String, Object>();
        config.put("postgres_changes", changes);
        Map<String, Object> payload = new HashMap<String, Object>();
        payload.put("config", config);
        payload.put("access_token", supabase.bearer());
        // The server answers the join with one id per binding, in this
        // order; until then no binding has an id.
        for (int i = 0; i < c.bindings.size(); i++) {
            c.bindings.get(i).id = null;
        }
        connection.send(message(c.topic(), "phx_join", payload));
        c.joinRef = String.valueOf(ref);
    }

    /// Records the binding ids the server assigned in its reply to a join.
    private void recordBindingIds(Map<String, Object> m) {
        String topic = JsonValues.getString(m, "topic");
        String r = JsonValues.getString(m, "ref");
        Map<String, Object> response = JsonValues.getMap(JsonValues.getMap(m, "payload"), "response");
        Object list = response == null ? null : response.get("postgres_changes");
        if (topic == null || r == null || !(list instanceof List)) {
            return;
        }
        List<?> ids = (List<?>) list;
        for (int i = 0; i < channels.size(); i++) {
            Channel c = channels.get(i);
            if (!c.topic().equals(topic) || !r.equals(c.joinRef)) {
                continue;
            }
            int n = Math.min(ids.size(), c.bindings.size());
            for (int j = 0; j < n; j++) {
                Object e = ids.get(j);
                if (e instanceof Map) {
                    c.bindings.get(j).id = idString(((Map<?, ?>) e).get("id"));
                }
            }
        }
    }

    /// A binding id as text, so a number parsed as a long or a double compares
    /// equal to the same number elsewhere.
    static String idString(Object o) {
        if (o instanceof Number) {
            double d = ((Number) o).doubleValue();
            long l = ((Number) o).longValue();
            if (Double.doubleToLongBits(d) == Double.doubleToLongBits((double) l)) {
                return String.valueOf(l);
            }
            return String.valueOf(d);
        }
        return o == null ? null : o.toString();
    }

    private static boolean matches(Binding b, String type, String schema, String table, List<?> ids) {
        if (ids != null) {
            // The server already applied schema, table and filter; it names
            // the bindings the row satisfies.
            if (b.id == null) {
                return false;
            }
            for (int k = 0; k < ids.size(); k++) {
                if (b.id.equals(idString(ids.get(k)))) {
                    return true;
                }
            }
            return false;
        }
        // No ids: only a binding with no filter can be judged here, since a
        // filter is evaluated by the server alone.
        if (b.filter != null) {
            return false;
        }
        boolean typeOk = "*".equals(b.event) || b.event.equalsIgnoreCase(type);
        boolean schemaOk = b.schema != null && b.schema.equals(schema);
        boolean tableOk = b.table == null || b.table.equals(table);
        return typeOk && schemaOk && tableOk;
    }

    /// Dispatches one incoming socket message to the channel listeners.
    void onMessage(String text) {
        Map<String, Object> m = CloudHttp.parseJson(StringUtil.getBytes(text));
        String event = JsonValues.getString(m, "event");
        if ("phx_reply".equals(event)) {
            // A join the server accepted: the connection works, so the next
            // failure starts the backoff from the beginning again.
            if ("ok".equals(JsonValues.getString(JsonValues.getMap(m, "payload"), "status"))) {
                attempts = 0;
                recordBindingIds(m);
            }
            return;
        }
        if (!"postgres_changes".equals(event)) {
            return;
        }
        String topic = JsonValues.getString(m, "topic");
        Map<String, Object> data = JsonValues.getMap(JsonValues.getMap(m, "payload"), "data");
        if (data == null) {
            return;
        }
        String type = JsonValues.getString(data, "type");
        String table = JsonValues.getString(data, "table");
        String schema = JsonValues.getString(data, "schema");
        Object idsValue = data.get("ids");
        List<?> ids = idsValue instanceof List ? (List<?>) idsValue : null;
        Map<String, Object> record = JsonValues.getMap(data, "record");
        Map<String, Object> old = JsonValues.getMap(data, "old_record");
        if (record == null) {
            record = new HashMap<String, Object>();
        }
        if (old == null) {
            old = new HashMap<String, Object>();
        }
        for (int i = 0; i < channels.size(); i++) {
            Channel c = channels.get(i);
            if (!c.topic().equals(topic)) {
                continue;
            }
            for (int j = 0; j < c.bindings.size(); j++) {
                Binding b = c.bindings.get(j);
                if (matches(b, type, schema, table, ids)) {
                    b.listener.onChange(type, record, old);
                }
            }
        }
    }

    static final class Binding {
        final String event;
        final String schema;
        final String table;
        final String filter;
        final ChangeListener listener;
        String id;

        Binding(String event, String schema, String table, String filter, ChangeListener listener) {
            this.event = event;
            this.schema = schema;
            this.table = table;
            this.filter = filter;
            this.listener = listener;
        }
    }

    /// A Realtime channel: a set of change listeners joined together.
    public static final class Channel {
        private final SupabaseRealtime rt;
        private final String name;
        final List<Binding> bindings = new ArrayList<Binding>();
        String joinRef;

        Channel(SupabaseRealtime rt, String name) {
            this.rt = rt;
            this.name = name;
        }

        String topic() {
            return "realtime:" + name;
        }

        /// Listens to database changes.
        ///
        /// #### Parameters
        ///
        /// - `event`: `INSERT`, `UPDATE`, `DELETE` or `*`
        ///
        /// - `schema`: the schema, usually `public`
        ///
        /// - `table`: the table, or null for every table in the schema
        ///
        /// - `filter`: a row filter such as `id=eq.42`, or null
        ///
        /// - `listener`: receives the changes
        ///
        /// #### Returns
        ///
        /// this channel
        public Channel onPostgresChanges(String event, String schema, String table, String filter,
                                         ChangeListener listener) {
            bindings.add(new Binding(event, schema, table, filter, listener));
            return this;
        }

        /// Joins the channel, opening the socket when needed.
        ///
        /// #### Returns
        ///
        /// this channel
        public Channel subscribe() {
            rt.subscribe(this);
            return this;
        }

        /// Leaves the channel.
        public void unsubscribe() {
            rt.unsubscribe(this);
        }
    }

    private static final class WsConnection implements Connection {
        private final WebSocket ws;

        WsConnection(WebSocket ws) {
            this.ws = ws;
        }

        @Override
        public void send(String text) {
            ws.send(text);
        }

        @Override
        public void close() {
            ws.close();
        }
    }

    private static final class WsConnector implements Connector {
        @Override
        public Connection open(SupabaseRealtime rt, String url) {
            WebSocket ws = WebSocket.build(url);
            WsConnection c = new WsConnection(ws);
            WsEvents events = new WsEvents(rt, c);
            ws.onConnect(events).onTextMessage(events).onClose(events).onError(events);
            ws.connect();
            return c;
        }
    }

    private static final class WsEvents implements WebSocket.ConnectHandler, WebSocket.TextHandler,
            WebSocket.CloseHandler, WebSocket.ErrorHandler {
        private final SupabaseRealtime rt;
        private final Connection c;

        WsEvents(SupabaseRealtime rt, Connection c) {
            this.rt = rt;
            this.c = c;
        }

        @Override
        public void onConnect(WebSocket s) {
            rt.post(c, EVENT_CONNECTED, null);
        }

        @Override
        public void onText(WebSocket s, String message) {
            rt.post(c, EVENT_TEXT, message);
        }

        @Override
        public void onClose(WebSocket s, int statusCode, String reason) {
            rt.post(c, EVENT_LOST, null);
        }

        @Override
        public void onError(WebSocket s, Exception ex) {
            rt.post(c, EVENT_LOST, null);
        }
    }

    private static final class Event implements Runnable {
        private final SupabaseRealtime rt;
        private final Connection c;
        private final int kind;
        private final String text;

        Event(SupabaseRealtime rt, Connection c, int kind, String text) {
            this.rt = rt;
            this.c = c;
            this.kind = kind;
            this.text = text;
        }

        @Override
        public void run() {
            if (kind == EVENT_CONNECTED) {
                rt.onConnected(c);
            } else if (kind == EVENT_TEXT) {
                rt.onText(c, text);
            } else {
                rt.onLost(c);
            }
        }
    }

    private static final class Heartbeat implements Runnable {
        private final SupabaseRealtime rt;

        Heartbeat(SupabaseRealtime rt) {
            this.rt = rt;
        }

        @Override
        public void run() {
            rt.sendHeartbeat();
        }
    }

    private static final class Reconnect implements Runnable {
        private final SupabaseRealtime rt;

        Reconnect(SupabaseRealtime rt) {
            this.rt = rt;
        }

        @Override
        public void run() {
            rt.reconnect();
        }
    }
}
