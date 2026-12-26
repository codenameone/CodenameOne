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
import com.codenameone.office.server.quota.QuotaExceededException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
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
        // a rename is a save, and the relay carries neither: without this the others kept
        // the old name, and the owner's next save wrote it back over the new one
        documents.onRetitled(this::retitled);
    }

    /// Tells everyone with the document open the title it is now stored under.
    ///
    /// #### Parameters
    ///
    /// - `documentId`: the document
    /// - `title`: its stored title; an end-to-end document's is sealed, and each app opens it
    final void retitled(String documentId, String title) {
        List<WebSocketSession> open;
        synchronized (this) {
            List<WebSocketSession> at = byDocument.get(documentId);
            open = at == null ? null : new ArrayList<WebSocketSession>(at);
        }
        if (open != null && title != null) {
            send(open, titleFrame(title));
        }
    }

    /// The frame that tells an app a document's stored title. A sealed title is an envelope
    /// of several lines, so it is escaped as JSON; [#escape], made for names, turned its line
    /// breaks into spaces, and the apps showed the broken envelope as the title.
    ///
    /// #### Parameters
    ///
    /// - `title`: the stored title
    ///
    /// #### Returns
    ///
    /// the frame
    public static String titleFrame(String title) {
        StringBuilder sb = new StringBuilder(title.length() + 32).append("{\"type\":\"title\",\"title\":\"");
        for (int i = 0; i < title.length(); i++) {
            char c = title.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\r') {
                sb.append("\\r");
            } else if (c == '\t') {
                sb.append("\\t");
            } else if (c < 0x20) {
                sb.append("\\u00").append(Character.forDigit(c >> 4, 16)).append(Character.forDigit(c & 0xf, 16));
            } else {
                sb.append(c);
            }
        }
        return sb.append("\"}").toString();
    }

    /// Registers the connection and sends it the whole log, then `synced`.
    ///
    /// The app's version vector is not consulted: the snapshot and the log go
    /// whole, and the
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
        // a compacted document starts from its snapshot; the client merges it, which
        // is the same as replaying every operation it stands for
        String snapshot = documents.snapshot(peer.documentId);
        if (snapshot.length() > 0) {
            session.sendText("{\"type\":\"snapshot\",\"data\":\"" + escape(snapshot) + "\"}");
        }
        String log = documents.log(peer.documentId);
        if (log.length() > 0) {
            session.sendText(log);
        }
        session.sendText(SYNCED);
        // who else is here, then the others hear of the newcomer
        StringBuilder peers = new StringBuilder("{\"type\":\"peers\",\"users\":[");
        boolean first = true;
        for (WebSocketSession other : others(peer.documentId, session)) {
            Object o = other.getAttachment();
            if (o instanceof Peer) {
                if (!first) {
                    peers.append(',');
                }
                first = false;
                peers.append('"').append(escape(((Peer) o).username)).append('"');
            }
        }
        session.sendText(peers.append("]}").toString());
        send(others(peer.documentId, session), "{\"type\":\"join\",\"user\":\"" + escape(peer.username) + "\"}");
    }

    /// The close code of a connection whose operations the document's storage
    /// account has no room for, even with the live-editing grace a full account
    /// keeps ([com.codenameone.office.server.quota.StoragePlans#checkLive]).
    ///
    /// Charging a frame reads only the database: the blobs' share of a document's
    /// charge is kept on its ledger row, so the lock in [#operations] is never held
    /// across an object-store round trip.
    public static final int QUOTA_CLOSE = 4413;

    /// The close code of a connection whose document changed under it -- the owner
    /// turned server processing on or off, or the person's role changed -- but which may
    /// still open it: the app reconnects and is told what it may do now. 4403 is only
    /// for access that is gone, which the app takes as the end of the session.
    public static final int CHANGED_CLOSE = 4409;

    /// How long a recipient's role is trusted before it is read again.
    private static final long ROLE_FRESH_MILLIS = 15000L;

    /// Stores the operation lines the log lacks and relays those to every other
    /// connection on the document. Duplicates are neither stored nor relayed.
    ///
    /// The role a connection opened with is not trusted for its lifetime. A share
    /// to a person closes that person's connections at once ([#dropUser]), but
    /// access also comes through groups, and membership changes in many places
    /// (an owner, an import, a roster sync, SCIM, a sign-in claim) that know
    /// nothing of open documents. So the sender's role is read again for every
    /// frame it writes, and a recipient's when it is older than
    /// [#ROLE_FRESH_MILLIS]; a connection whose role is gone or different is
    /// closed, and the app reconnects to be told what it may do now.
    void operations(WebSocketSession from, Peer peer, String text)
            throws IOException {
        List<WebSocketSession> revoked = new ArrayList<WebSocketSession>();
        boolean refused;
        boolean stale;
        boolean overQuota = false;
        synchronized (this) {
            stale = !holds(peer, 0L);
            refused = stale || !Documents.canWrite(peer.role);
            if (!refused) {
                List<WebSocketSession> to = new ArrayList<WebSocketSession>();
                for (WebSocketSession other : others(peer.documentId, from)) {
                    Object o = other.getAttachment();
                    if (o instanceof Peer && !holds((Peer) o, ROLE_FRESH_MILLIS)) {
                        revoked.add(other);
                    } else {
                        to.add(other);
                    }
                }
                String accepted;
                try {
                    accepted = documents.appendOps(peer.documentId, text, peer.username);
                } catch (QuotaExceededException full) {
                    // Nothing was stored, so nothing is acknowledged: the sender keeps the
                    // lines, and close code 4413 tells the app the document's account is
                    // full; it reads the details from GET /api/storage.
                    accepted = "";
                    overQuota = true;
                }
                if (accepted.length() > 0) {
                    send(to, accepted);
                }
                // appendOps has stored every well-formed line of the frame, or found it
                // stored already: the sender may now forget them. Sent after the write,
                // never before.
                String ack = overQuota ? null : ack(text);
                if (ack != null) {
                    from.sendText(ack);
                }
            }
        }
        // closed outside the lock, as dropUser does: a close comes back into the hub
        if (stale) {
            closeStale(from);
        } else if (refused) {
            from.close(4403, "access");
        }
        if (overQuota) {
            from.close(QUOTA_CLOSE, "quota");
        }
        for (WebSocketSession session : revoked) {
            closeStale(session);
        }
    }

    /// Whether the peer still has the role its connection was opened with. The
    /// store is asked when the last answer is older than `maxAge` milliseconds.
    /// A store that cannot answer counts as no: the app reconnects.
    private boolean holds(Peer peer, long maxAge) {
        long now = System.currentTimeMillis();
        if (now - peer.checkedAt < maxAge) {
            return true;
        }
        try {
            String role = documents.role(peer.username, peer.documentId);
            peer.checkedAt = now;
            peer.gone = false;
            return role.equals(peer.role);
        } catch (ResponseStatusException gone) {
            peer.gone = true;
            return false;
        } catch (IOException failed) {
            peer.gone = false;
            return false;
        }
    }

    // a connection whose role check failed: gone ends the session, anything else reconnects
    private static void closeStale(WebSocketSession session) {
        Object o = session.getAttachment();
        if (o instanceof Peer && !((Peer) o).gone) {
            session.close(CHANGED_CLOSE, "changed");
        } else {
            session.close(4403, "access");
        }
    }

    /// The ack for a frame: per replica, the highest counter among its operations.
    /// A client sends its own operations in counter order, so everything up to that
    /// counter is durable.
    static String ack(String text) {
        Map<String, Long> top = new java.util.TreeMap<String, Long>();
        int at = 0;
        while (at < text.length()) {
            int end = text.indexOf('\n', at);
            if (end < 0) {
                end = text.length();
            }
            String id = Documents.opId(text, at, end);
            int sep = id == null ? -1 : id.indexOf('@');
            if (sep > 0) {
                long counter = parseCounter(id, sep);
                String replica = id.substring(sep + 1);
                Long seen = top.get(replica);
                if (counter >= 0 && (seen == null || seen.longValue() < counter)) {
                    top.put(replica, Long.valueOf(counter));
                }
            }
            at = end + 1;
        }
        if (top.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder("{\"type\":\"ack\",\"version\":{");
        boolean first = true;
        for (Map.Entry<String, Long> e : top.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('"').append(escape(e.getKey())).append("\":").append(e.getValue().longValue());
        }
        return sb.append("}}").toString();
    }

    private static long parseCounter(String id, int sep) {
        long v = 0;
        for (int i = 0; i < sep; i++) {
            char c = id.charAt(i);
            if (c < '0' || c > '9' || v > Long.MAX_VALUE / 10 - 10) {
                return -1;
            }
            v = v * 10 + (c - '0');
        }
        return v;
    }

    static String escape(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20) {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /// Relays a presence frame, untouched and unstored.
    void presence(WebSocketSession from, Peer peer, String frame) {
        // the sender's identity is the server's to state: appended last, so it wins over
        // any "user" the client put in the frame
        int close = frame.lastIndexOf('}');
        if (close < 1) {
            return;
        }
        String body = frame.substring(0, close).trim();
        frame = body + (body.endsWith("{") ? "" : ",") + "\"user\":\"" + escape(peer.username) + "\"}";
        // presence says who is reading and where: a connection whose access went behind
        // it neither sends that nor is sent it
        if (!holds(peer, ROLE_FRESH_MILLIS)) {
            closeStale(from);
            return;
        }
        List<WebSocketSession> to;
        List<WebSocketSession> stale = new ArrayList<WebSocketSession>();
        synchronized (this) {
            to = others(peer.documentId, from);
            for (Iterator<WebSocketSession> it = to.iterator(); it.hasNext();) {
                WebSocketSession session = it.next();
                Object o = session.getAttachment();
                if (o instanceof Peer && !holds((Peer) o, ROLE_FRESH_MILLIS)) {
                    it.remove();
                    stale.add(session);
                }
            }
        }
        send(to, frame);
        for (WebSocketSession session : stale) {
            closeStale(session);
        }
    }

    synchronized void leave(WebSocketSession session, Peer peer) {
        List<WebSocketSession> open = byDocument.get(peer.documentId);
        if (open != null) {
            open.remove(session);
            if (open.isEmpty()) {
                byDocument.remove(peer.documentId);
                // the session is over: what it edited goes into the stored content now,
                // not at the next scheduled fold, for whoever opens it without joining
                try {
                    documents.fold(peer.documentId);
                } catch (IOException | RuntimeException e) { //NOPMD AvoidCatchingGenericException - a failed fold must not fail the close
                    // the scheduled fold and the next read fold it anyway
                    System.err.println("Could not fold " + peer.documentId + ": " + e); //NOPMD SystemPrintln - no logger in the backend
                }
            } else if (peer.joined && !stillHere(open, peer.username)) {
                // a person on two devices is one person to the others: they leave with the last
                send(new ArrayList<WebSocketSession>(open),
                        "{\"type\":\"leave\",\"user\":\"" + escape(peer.username) + "\"}");
            }
        }
    }

    /// How many live editing connections the server holds, over every document.
    public synchronized int connections() {
        int n = 0;
        for (List<WebSocketSession> open : byDocument.values()) {
            n += open.size();
        }
        return n;
    }

    /// How many connections the document has open.
    public synchronized int connections(String documentId) {
        List<WebSocketSession> open = byDocument.get(documentId);
        return open == null ? 0 : open.size();
    }

    /// Closes every connection to a document that was deleted.
    public void dropDocument(String documentId) {
        closeDocument(documentId, 4403, "deleted");
    }

    /// Closes every connection to a document that changed form (server processing turned
    /// on or off), with [#CHANGED_CLOSE]: the apps reconnect, under the new form.
    public void reconnectDocument(String documentId) {
        closeDocument(documentId, CHANGED_CLOSE, "changed");
    }

    private void closeDocument(String documentId, int code, String reason) {
        List<WebSocketSession> open;
        synchronized (this) {
            open = byDocument.remove(documentId);
        }
        for (int iter = 0; open != null && iter < open.size(); iter++) {
            open.get(iter).close(code, reason);
        }
    }

    /// Closes the user's connections to the document, whose access was taken away.
    public void dropUser(String documentId, String username) {
        closeUser(documentId, username, 4403, "access");
    }

    /// Closes the user's connections to the document, whose role changed, with
    /// [#CHANGED_CLOSE]: the app reconnects and is told the new role.
    public void reconnectUser(String documentId, String username) {
        closeUser(documentId, username, CHANGED_CLOSE, "changed");
    }

    private void closeUser(String documentId, String username, int code, String reason) {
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
            session.close(code, reason);
        }
    }

    private static boolean stillHere(List<WebSocketSession> open, String username) {
        for (WebSocketSession session : open) {
            Object o = session.getAttachment();
            if (o instanceof Peer && ((Peer) o).joined && ((Peer) o).username.equals(username)) {
                return true;
            }
        }
        return false;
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
