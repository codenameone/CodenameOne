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
package com.codenameone.examples.tells.table;

import com.codename1.backend.Json;
import com.codename1.backend.WebSocket;
import com.codename1.backend.WebSocketSession;
import com.codename1.backend.annotations.WebSocketMapping;
import com.codenameone.examples.tells.account.Accounts;
import com.codenameone.examples.tells.api.PlayerDto;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The table channel: one WebSocket per app that is in a lobby or at a
/// table. Everything at a table travels here, both ways.
///
/// From the app: `queue` (join the royale), `open` / `join` / `start` (a
/// private table), `act` (fold, check, call or raise), `chat`, `emote`,
/// `signal` (WebRTC offers, answers and ICE for table voice and video) and
/// `ping`. To the app: `lobby`, `room`, `start`, `state` (the table as that
/// player may see it, with the events since the last one), `moved`,
/// `finished`, `chat`, `emote`, `signal`, `error` and `pong`.
///
/// No filter chain covers this path: a WebSocket handshake cannot carry the
/// bearer token on every platform. The connection is let in by a single-use
/// ticket in its address instead ([TableTickets]).
@WebSocketMapping("/ws/table")
public class TableEndpoint implements WebSocket {
    /// The largest frame accepted: an SDP offer with every codec is a few
    /// kilobytes.
    static final int MAX_FRAME = 32 * 1024;
    /// The longest chat line.
    static final int MAX_CHAT = 200;

    private final TableTickets tickets;
    private final Accounts accounts;
    private final TableHub hub;
    private final RoyaleDirector director;

    public TableEndpoint(TableTickets tickets, Accounts accounts, TableHub hub, RoyaleDirector director) {
        this.tickets = tickets;
        this.accounts = accounts;
        this.hub = hub;
        this.director = director;
    }

    @Override
    public void onOpen(WebSocketSession session) throws Exception {
        String username = tickets.redeem(ticket(session.getQuery()));
        PlayerDto player = username == null ? null : accounts.describe(username);
        if (player == null || player.suspended()) {
            session.close(4401, "ticket");
            return;
        }
        session.setAttachment(username);
        hub.add(username, session);
        Map<String, Object> ready = new LinkedHashMap<String, Object>();
        ready.put("type", "ready");
        ready.put("name", player.displayName());
        session.sendText(Json.write(ready));
        director.back(username);
    }

    @Override
    public void onText(WebSocketSession session, String message) throws Exception {
        Object who = session.getAttachment();
        if (!(who instanceof String) || message == null || message.length() > MAX_FRAME) {
            return;
        }
        String username = (String) who;
        Map frame;
        try {
            frame = Json.parseObject(message);
        } catch (IOException malformed) {
            return;
        }
        if (frame == null) {
            return;
        }
        String type = text(frame.get("type"));
        String error = null;
        switch (type) {
            case "ping":
                session.sendText("{\"type\":\"pong\"}");
                return;
            case "queue":
                director.queue(username, name(username));
                return;
            case "open":
                director.openPrivate(username, name(username));
                return;
            case "join":
                error = director.joinPrivate(username, name(username), text(frame.get("code")));
                break;
            case "start":
                error = director.startPrivate(username);
                break;
            case "act":
                error = director.act(username, text(frame.get("action")), number(frame.get("amount")));
                break;
            case "chat":
            case "emote":
                relay(username, type, frame);
                return;
            case "signal":
                signal(username, frame);
                return;
            default:
                return;
        }
        if (error != null) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("type", "error");
            out.put("message", error);
            session.sendText(Json.write(out));
        }
    }

    /// Chat and emotes go to the people at the sender's table, from a seat
    /// rather than an account name.
    private void relay(String from, String type, Map frame) throws IOException {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("type", type);
        out.put("seat", Integer.valueOf(director.seatOf(from)));
        out.put("fromName", name(from));
        if ("chat".equals(type)) {
            String body = text(frame.get("text")).trim();
            if (body.length() == 0) {
                return;
            }
            out.put("text", body.length() > MAX_CHAT ? body.substring(0, MAX_CHAT) : body);
        } else {
            // An emote is a name from the app's own list, a throwable aimed at
            // a seat: nothing the server draws, so it only bounds the size.
            String id = text(frame.get("id"));
            if (id.length() == 0 || id.length() > 24) {
                return;
            }
            out.put("id", id);
            out.put("at", Integer.valueOf(number(frame.get("at"))));
        }
        String json = Json.write(out);
        hub.send(from, json);
        for (String to : director.tablemates(from)) {
            hub.send(to, json);
        }
    }

    /// Relays an offer, answer or ICE candidate to the person at one seat of
    /// the same table. The server reads none of it: voice and video flow
    /// between the phones, and this is how they find each other. Peers are
    /// named by seat, both ways, so no account name reaches another phone.
    private void signal(String from, Map frame) throws IOException {
        String to = director.mateAt(from, number(frame.get("seat")));
        if (to == null) {
            return;
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("type", "signal");
        out.put("seat", Integer.valueOf(director.seatOf(from)));
        out.put("fromName", name(from));
        String kind = text(frame.get("kind"));
        String data = text(frame.get("data"));
        // An SDP offer is a few kilobytes; anything far larger is not one,
        // and is not passed on to a tablemate.
        if (kind.length() > 16 || data.length() > 16384) {
            return;
        }
        out.put("kind", kind);
        out.put("data", data);
        hub.send(to, Json.write(out));
    }

    private String name(String username) throws IOException {
        PlayerDto p = accounts.describe(username);
        return p == null ? username : p.displayName();
    }

    @Override
    public void onBinary(WebSocketSession session, byte[] message, int offset, int length) throws Exception {
        session.close(1003, "text only");
    }

    @Override
    public void onClose(WebSocketSession session, int code, String reason) {
        Object username = session.getAttachment();
        if (username instanceof String && hub.remove((String) username, session)) {
            director.away((String) username);
        }
    }

    private static String text(Object value) {
        return value instanceof String ? (String) value : "";
    }

    private static int number(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    /// The `ticket` parameter of a query string, or null. A ticket is hex, so
    /// there is nothing in it to decode.
    static String ticket(String query) {
        if (query == null) {
            return null;
        }
        int at = 0;
        while (at < query.length()) {
            int end = query.indexOf('&', at);
            if (end < 0) {
                end = query.length();
            }
            if (query.startsWith("ticket=", at)) {
                return query.substring(at + 7, end);
            }
            at = end + 1;
        }
        return null;
    }
}
