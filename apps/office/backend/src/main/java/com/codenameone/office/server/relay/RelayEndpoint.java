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
package com.codenameone.office.server.relay;

import com.codename1.backend.Json;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.WebSocket;
import com.codename1.backend.WebSocketSession;
import com.codename1.backend.annotations.WebSocketMapping;
import com.codenameone.office.server.documents.Documents;

import java.io.IOException;
import java.util.Map;

/// `/ws/doc?ticket=<ticket>`: the live channel of one document.
///
/// The ticket (`POST /api/documents/{id}/ticket`) names the user and the
/// document. Every frame is text. A frame that starts with `{` is a JSON
/// message; any other frame is operation lines, `OpCodec.encodeAll`'s output.
///
/// 1. On open the server sends `{"type":"ready","role":"owner|editor|reader"}`.
/// 2. The app sends `{"type":"hello","version":"<OpCodec.encodeVersion>"}`.
/// 3. The server answers with the stored log as one frame of operation lines
///    (no frame when the log is empty), then `{"type":"synced"}`.
/// 4. From then on the app sends operation lines; the server stores those it
///    has not seen (by operation id) and sends them to every other connection
///    on the document, never back to the sender.
/// 5. `{"type":"presence",...}` is relayed to the others as it is, and not
///    stored. `{"type":"ping"}` is answered with `{"type":"pong"}`.
///
/// Close codes: 4401 for a ticket that is missing, used or expired; 4403 for
/// access that is gone (or taken away while connected) and for a reader that
/// sends operations; 4409 ([RelayHub#CHANGED_CLOSE]) for a document that changed
/// form or a role that changed while connected, after which the app reconnects;
/// 4413 for a full storage account; 4400 for operations sent before hello; 1003
/// for a binary frame.
@WebSocketMapping("/ws/doc")
public class RelayEndpoint implements WebSocket {
    private final DocTickets tickets;
    private final Documents documents;
    private final RelayHub hub;

    public RelayEndpoint(DocTickets tickets, Documents documents, RelayHub hub) {
        this.tickets = tickets;
        this.documents = documents;
        this.hub = hub;
    }

    @Override
    public void onOpen(WebSocketSession session) throws Exception {
        DocTicket ticket = tickets.redeem(parameter(session.getQuery(), "ticket"));
        if (ticket == null) {
            session.close(4401, "ticket");
            return;
        }
        String role;
        try {
            role = documents.role(ticket.getUsername(), ticket.getDocumentId());
        } catch (ResponseStatusException gone) {
            session.close(4403, "access");
            return;
        }
        session.setAttachment(new Peer(ticket.getUsername(), ticket.getDocumentId(), role));
        session.sendText("{\"type\":\"ready\",\"role\":\"" + role + "\"}");
    }

    @Override
    public void onText(WebSocketSession session, String message) throws Exception {
        Object attached = session.getAttachment();
        if (!(attached instanceof Peer) || message == null || message.length() == 0) {
            return;
        }
        Peer peer = (Peer) attached;
        if (message.charAt(0) == '{') {
            message(session, peer, message);
            return;
        }
        if (!joined(peer)) {
            session.close(4400, "hello first");
            return;
        }
        if (!Documents.canWrite(peer.role)) {
            session.close(4403, "read only");
            return;
        }
        hub.operations(session, peer, message);
    }

    private void message(WebSocketSession session, Peer peer, String message) throws IOException {
        Map frame;
        try {
            frame = Json.parseObject(message);
        } catch (IOException notJson) {
            return;
        }
        Object type = frame.get("type");
        if ("hello".equals(type)) {
            hub.join(session, peer);
        } else if ("ping".equals(type)) {
            session.sendText("{\"type\":\"pong\"}");
        } else if ("presence".equals(type) && joined(peer)) {
            hub.presence(session, peer, message);
        }
    }

    private boolean joined(Peer peer) {
        synchronized (hub) {
            return peer.joined;
        }
    }

    @Override
    public void onBinary(WebSocketSession session, byte[] message, int offset, int length)
            throws Exception {
        session.close(1003, "text only");
    }

    @Override
    public void onClose(WebSocketSession session, int code, String reason) {
        Object peer = session.getAttachment();
        if (peer instanceof Peer) {
            hub.leave(session, (Peer) peer);
        }
    }

    static String parameter(String query, String name) {
        if (query == null) {
            return null;
        }
        String prefix = name + "=";
        int at = 0;
        while (at < query.length()) {
            int end = query.indexOf('&', at);
            if (end < 0) {
                end = query.length();
            }
            if (query.startsWith(prefix, at)) {
                return query.substring(at + prefix.length(), end);
            }
            at = end + 1;
        }
        return null;
    }
}
