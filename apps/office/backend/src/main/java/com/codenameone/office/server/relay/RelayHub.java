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

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.WebSocketSession;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The open connections, by document, and the order edits are stored and
/// relayed in.
///
/// Joining (registering a connection and sending it the log) and appending
/// (storing new operations and relaying them) take the same lock. That is what
/// makes a late joiner whole: an operation is either in the log it is sent or
/// relayed to it afterwards, never neither, and every connection sees the
/// operations in the order the log has them. One lock for the whole server is
/// right for one server process; several behind a balancer would need the
/// relaying moved to something they share.
@Component
public class RelayHub {
    static final String SYNCED = "{\"type\":\"synced\"}";

    private final Documents documents;
    private final Map<String, List<WebSocketSession>> byDocument =
            new HashMap<String, List<WebSocketSession>>();

    public RelayHub(Documents documents) {
        this.documents = documents;
    }

    /// Registers the connection and sends it the whole log, then `synced`.
    ///
    /// The app's version vector is not consulted: the log goes whole, and the
    /// app's collaborative document ignores the operations it already has. That
    /// is the simplest answer that is always right; sending only what the
    /// vector lacks is an optimization the protocol leaves room for.
    synchronized void join(WebSocketSession session, Peer peer) throws IOException {
        if (peer.joined) {
            return;
        }
        // Access is read again under the lock: a share taken away after the
        // ticket was redeemed and before this point found nothing to close.
        try {
            documents.role(peer.username, peer.documentId);
        } catch (ResponseStatusException gone) {
            session.close(4403, "access");
            return;
        }
        List<WebSocketSession> open = byDocument.get(peer.documentId);
        if (open == null) {
            open = new ArrayList<WebSocketSession>();
            byDocument.put(peer.documentId, open);
        }
        open.add(session);
        peer.joined = true;
        String log = documents.log(peer.documentId);
        if (log.length() > 0) {
            session.sendText(log);
        }
        session.sendText(SYNCED);
    }

    /// Stores the operation lines the log lacks and relays those to every other
    /// connection on the document. Duplicates are neither stored nor relayed.
    synchronized void operations(WebSocketSession from, Peer peer, String text)
            throws IOException {
        String accepted = documents.appendOps(peer.documentId, text);
        if (accepted.length() > 0) {
            send(others(peer.documentId, from), accepted);
        }
    }

    /// Relays a presence frame, untouched and unstored.
    void presence(WebSocketSession from, Peer peer, String frame) {
        List<WebSocketSession> to;
        synchronized (this) {
            to = others(peer.documentId, from);
        }
        send(to, frame);
    }

    synchronized void leave(WebSocketSession session, Peer peer) {
        List<WebSocketSession> open = byDocument.get(peer.documentId);
        if (open != null) {
            open.remove(session);
            if (open.isEmpty()) {
                byDocument.remove(peer.documentId);
            }
        }
    }

    /// How many connections the document has open.
    public synchronized int connections(String documentId) {
        List<WebSocketSession> open = byDocument.get(documentId);
        return open == null ? 0 : open.size();
    }

    /// Closes every connection to a document that was deleted.
    public void dropDocument(String documentId) {
        List<WebSocketSession> open;
        synchronized (this) {
            open = byDocument.remove(documentId);
        }
        for (int iter = 0; open != null && iter < open.size(); iter++) {
            open.get(iter).close(4403, "deleted");
        }
    }

    /// Closes the user's connections to the document, whose access changed.
    public void dropUser(String documentId, String username) {
        String user = Accounts.email(username);
        List<WebSocketSession> closing = new ArrayList<WebSocketSession>();
        synchronized (this) {
            List<WebSocketSession> open = byDocument.get(documentId);
            for (int iter = 0; open != null && iter < open.size(); iter++) {
                Object peer = open.get(iter).getAttachment();
                if (peer instanceof Peer && ((Peer) peer).username.equals(user)) {
                    closing.add(open.get(iter));
                }
            }
            if (open != null) {
                open.removeAll(closing);
                if (open.isEmpty()) {
                    byDocument.remove(documentId);
                }
            }
        }
        for (WebSocketSession session : closing) {
            session.close(4403, "access");
        }
    }

    private List<WebSocketSession> others(String documentId, WebSocketSession from) {
        List<WebSocketSession> out = new ArrayList<WebSocketSession>();
        List<WebSocketSession> open = byDocument.get(documentId);
        if (open == null) {
            return out;
        }
        for (WebSocketSession session : open) {
            if (session != from) { // NOPMD CompareObjectsWithEquals - the sender's own connection
                out.add(session);
            }
        }
        return out;
    }

    /// Sends to each connection; one that has gone away does not stop the rest,
    /// and its close takes it out of the hub.
    private static void send(List<WebSocketSession> to, String text) {
        for (WebSocketSession session : to) {
            try {
                session.sendText(text);
            } catch (IOException gone) {
                session.abort();
            }
        }
    }
}
