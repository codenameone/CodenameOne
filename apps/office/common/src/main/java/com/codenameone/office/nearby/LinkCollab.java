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
package com.codenameone.office.nearby;

import com.codename1.collab.CollabAdapter;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codenameone.office.sync.CollabSession;

import java.util.ArrayList;
import java.util.List;

/// Live co-editing over a nearby link, with no server. The CRDT is the same one the
/// relay uses; only the wire differs: operations travel as `OPS` frames, and a peer that
/// joins late, or comes back in range, sends its version vector in a `VERSION` frame and
/// is answered with every operation it is missing. Operations are idempotent, so a
/// repeat does no harm and peers converge whatever order frames arrive in.
///
/// Attach either a bare `CollabDocument` or an editor's `CollabSession`, which then uses
/// this as its `CollabSession.Transport` in place of the relay.
public final class LinkCollab implements NearbyLink.Receiver, CollabSession.Transport {
    private final NearbyLink link;
    private final String name;
    private final List<String> peers = new ArrayList<String>();
    private CollabDocument doc;
    private CollabSession session;

    /// Co-edits over a link.
    ///
    /// #### Parameters
    ///
    /// - `link`: the link
    /// - `name`: this person's name
    public LinkCollab(NearbyLink link, String name) {
        this.link = link;
        this.name = name;
        link.addReceiver(this);
    }

    /// Shares a document directly: its local operations go to every peer.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    public void attach(CollabDocument d) {
        doc = d;
        d.addListener(new CollabAdapter() {
            @Override
            public void localOperation(Op op) {
                List<Op> one = new ArrayList<Op>(1);
                one.add(op);
                send(one);
            }
        });
    }

    /// Shares an editor's session: the session sends through this link.
    ///
    /// #### Parameters
    ///
    /// - `s`: the session
    public void attach(CollabSession s) {
        session = s;
        doc = s.getDocument();
        s.setTransport(this);
    }

    /// Adds a peer to edit with, and asks it for what this replica is missing.
    ///
    /// #### Parameters
    ///
    /// - `peer`: the peer's id
    public void addPeer(String peer) {
        if (!peers.contains(peer)) {
            peers.add(peer);
        }
        if (doc != null) {
            link.send(peer, frame(NearbyMessage.VERSION, OpCodec.encodeVersion(doc.getVersion())));
        }
    }

    /// Stops editing with a peer.
    ///
    /// #### Parameters
    ///
    /// - `peer`: the peer's id
    public void removePeer(String peer) {
        peers.remove(peer);
    }

    /// Stops co-editing.
    public void close() {
        link.removeReceiver(this);
        peers.clear();
    }

    @Override
    public void send(List<Op> ops) {
        if (ops.isEmpty()) {
            return;
        }
        byte[] data = frame(NearbyMessage.OPS, OpCodec.encodeAll(ops));
        for (String peer : peers) {
            link.send(peer, data);
        }
    }

    @Override
    public void received(String peer, byte[] data) {
        NearbyMessage m = NearbyMessage.decode(data);
        if (m == null || doc == null || !peers.contains(peer)) {
            return;
        }
        if (m.getType() == NearbyMessage.OPS) {
            List<Op> ops = OpCodec.decodeAll(m.getText());
            if (session != null) {
                session.receive(ops);
            } else {
                doc.receiveAll(ops);
            }
        } else if (m.getType() == NearbyMessage.VERSION) {
            List<Op> missing = doc.opsSince(OpCodec.decodeVersion(m.getText()));
            if (!missing.isEmpty()) {
                link.send(peer, frame(NearbyMessage.OPS, OpCodec.encodeAll(missing)));
            }
        }
    }

    private byte[] frame(int type, String text) {
        return new NearbyMessage(type, name, null, null, 0L, NearbyMessage.utf8(text)).encode();
    }
}
