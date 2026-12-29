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
package com.codenameone.developerguide.snippets;

import com.codename1.collab.CollabAdapter;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codename1.collab.SharedList;
import com.codename1.collab.SharedMap;
import com.codename1.collab.SharedObject;
import com.codename1.collab.SharedText;
import com.codename1.io.WebSocket;
import com.codename1.ui.CN;

import java.util.List;
import java.util.Map;

/** The collaboration chapter's examples, compiled so they cannot drift. */
public final class CollaborationSnippets {
    private CollaborationSnippets() {
    }

    public static CollabDocument edit(String replicaId) {
        // tag::collab-edit[]
        CollabDocument doc = new CollabDocument(replicaId);
        SharedText notes = doc.getText("notes");
        SharedList slides = doc.getList("slides");
        SharedMap style = doc.getMap("style");

        notes.insert(0, "Hello world");
        notes.replace(6, 5, "team");         // "Hello team"
        slides.add("intro");
        slides.add("pricing");
        slides.move(1, 0);
        style.put("font", "Inter");
        // end::collab-edit[]
        return doc;
    }

    public static void connect(final CollabDocument doc, final WebSocket socket) {
        // tag::collab-send[]
        doc.addListener(new CollabAdapter() {
            @Override
            public void localOperation(Op op) {
                socket.send(OpCodec.encode(op));
            }

            @Override
            public void inserted(SharedObject object, int index, String value, boolean remote) {
                if (remote) {
                    // somebody else typed: show value at index
                }
            }
        });
        // end::collab-send[]
    }

    public static void received(final CollabDocument doc, final String frame) {
        // tag::collab-receive[]
        CN.callSerially(() -> doc.receiveAll(OpCodec.decodeAll(frame)));
        // end::collab-receive[]
    }

    public static String catchUp(CollabDocument doc, String peerVersionText) {
        // tag::collab-catch-up[]
        // The peer sent OpCodec.encodeVersion(itsDocument.getVersion())
        Map<String, Long> peerVersion = OpCodec.decodeVersion(peerVersionText);
        List<Op> missing = doc.opsSince(peerVersion);
        String reply = OpCodec.encodeAll(missing);
        // end::collab-catch-up[]
        return reply;
    }

    public static CollabDocument reopen(CollabDocument doc, String replicaId, List<Op> newer) {
        // tag::collab-snapshot[]
        String saved = doc.snapshot();

        CollabDocument later = CollabDocument.fromSnapshot(replicaId, saved);
        later.receiveAll(newer);             // what arrived after the snapshot
        // end::collab-snapshot[]
        return later;
    }

    public static void undo(CollabDocument doc) {
        // tag::collab-undo[]
        doc.beginGroup();
        try {
            doc.getText("notes").insert(0, "Title\n");
            doc.getMap("style").put("heading", "0-5");
        } finally {
            doc.endGroup();
        }
        doc.undo();                          // takes back both, and nobody else's work
        // end::collab-undo[]
    }
}
