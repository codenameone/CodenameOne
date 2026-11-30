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
package com.codenameone.examples.lingo.live;

import com.codename1.backend.WebSocket;
import com.codename1.backend.WebSocketSession;
import com.codename1.backend.annotations.WebSocketMapping;
import com.codenameone.examples.lingo.account.Accounts;
import com.codenameone.examples.lingo.api.UserDto;
import com.codenameone.examples.lingo.community.Community;
import com.codenameone.examples.lingo.domain.LiveSession;
import com.codename1.backend.Json;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The live channel: one WebSocket per signed-in app, down which the server
/// says what changed ([LiveHub]).
///
/// No filter chain covers this path, deliberately: the handshake cannot carry
/// the bearer token on every platform. The connection is let in by the ticket
/// in its address instead ([LiveTickets]), and one that presents none, or one
/// already used, is closed before it is told anything.
@WebSocketMapping("/ws/live")
public class LiveEndpoint implements WebSocket {
    private final LiveTickets tickets;
    private final Accounts accounts;
    private final LiveHub hub;
    private final Community community;

    public LiveEndpoint(LiveTickets tickets, Accounts accounts, LiveHub hub,
            Community community) {
        this.tickets = tickets;
        this.accounts = accounts;
        this.hub = hub;
        this.community = community;
    }

    @Override
    public void onOpen(WebSocketSession session) throws Exception {
        String username = tickets.redeem(ticket(session.getQuery()));
        UserDto user = username == null ? null : accounts.describe(username);
        if (user == null || user.suspended()) {
            session.close(4401, "ticket");
            return;
        }
        // Who this connection is, kept on the connection: the one piece of
        // state a WebSocket has that a request does not.
        session.setAttachment(username);
        hub.add(username, user.creator() || user.admin(), session);
        // Read again now that the connection is in the hub. A block or a
        // withdrawn admin role commits and then drops the account's
        // connections; one that committed after the read above and dropped
        // before the add found nothing to drop, and this connection would
        // carry what was read before -- for an admin, every learner's position.
        // Either the change is seen here, or its drop comes after the add and
        // closes this connection.
        UserDto now = accounts.describe(username);
        if (now == null || now.suspended() || (now.creator() || now.admin()) != (user.creator() || user.admin())) {
            hub.remove(username, session);
            session.close(4403, "changed");
            return;
        }
        session.sendText("{\"type\":\"ready\"}");
    }

    @Override
    public void onText(WebSocketSession session, String message) throws Exception {
        Object who = session.getAttachment();
        if (!(who instanceof String) || message == null) {
            return;
        }
        // The app says one thing to learn the connection is still alive on a
        // network that drops idle ones without telling either end, and the
        // other is WebRTC signaling for a live session.
        if (message.indexOf("\"ping\"") >= 0 && message.length() < 32) {
            session.sendText("{\"type\":\"pong\"}");
            return;
        }
        if (message.length() <= MAX_SIGNAL) {
            signal((String) who, message);
        }
    }

    /// The largest signaling frame relayed: an SDP offer with every codec is
    /// a few kilobytes.
    static final int MAX_SIGNAL = 32 * 1024;

    /// Relays an offer, answer, ICE candidate, hello or goodbye between two
    /// people in the same live session -- host and learner -- and only while
    /// it is live. The server reads none of it: the media flows between the
    /// phones, and this is how they find each other.
    void signal(String from, String message) throws IOException {
        Map frame;
        try {
            frame = Json.parseObject(message);
        } catch (IOException malformed) {
            return;
        }
        if (frame == null || !"signal".equals(frame.get("type"))) {
            return;
        }
        String room = text(frame.get("room"));
        String to = text(frame.get("to"));
        LiveSession live;
        try {
            live = community.session(room);
        } catch (RuntimeException gone) {
            return;
        }
        List<String> members = community.members(room);
        if (!"live".equals(live.getState()) || !members.contains(from)
                || (to.length() > 0 && !members.contains(to))) {
            return;
        }
        UserDto sender = accounts.describe(from);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("type", "signal");
        out.put("room", room);
        out.put("from", from);
        out.put("fromName", sender == null ? "" : sender.displayName());
        out.put("host", Boolean.valueOf(live.getHost().equals(from)));
        out.put("kind", text(frame.get("kind")));
        out.put("data", text(frame.get("data")));
        List<String> recipients = new ArrayList<String>();
        if (to.length() > 0) {
            recipients.add(to);
        } else {
            for (String member : members) {
                if (!member.equals(from)) {
                    recipients.add(member);
                }
            }
        }
        hub.sendTo(recipients, Json.write(out));
    }

    private static String text(Object value) {
        return value instanceof String ? (String) value : "";
    }

    @Override
    public void onBinary(WebSocketSession session, byte[] message, int offset, int length)
            throws Exception {
        session.close(1003, "text only");
    }

    @Override
    public void onClose(WebSocketSession session, int code, String reason) {
        Object username = session.getAttachment();
        if (username instanceof String) {
            hub.remove((String) username, session);
        }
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
