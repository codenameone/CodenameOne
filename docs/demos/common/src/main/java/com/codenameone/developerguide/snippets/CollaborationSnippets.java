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
import com.codename1.io.Log;
import com.codename1.ui.CN;

import java.util.List;

/** The collaboration chapter's examples, compiled so they cannot drift. */
public final class CollaborationSnippets {
    private CollaborationSnippets() {
    }

    public static CollabDocument edit() {
        // tag::collab-edit[]
        CollabDocument doc = new CollabDocument("device-1");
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

    public static void connect() {
        // tag::collab-send[]
        final CollabDocument mine = new CollabDocument("device-1");
        final CollabDocument theirs = new CollabDocument("device-2");
        mine.addListener(new CollabAdapter() {
            @Override
            public void localOperation(Op op) {
                String line = OpCodec.encode(op);        // what goes over the network
                theirs.receive(OpCodec.decode(line));
            }
        });
        theirs.addListener(new CollabAdapter() {
            @Override
            public void inserted(SharedObject object, int index, String value, boolean remote) {
                if (remote) {
                    Log.p("Somebody typed " + value + " at " + index);
                }
            }
        });
        mine.getText("notes").insert(0, "Hello");
        // end::collab-send[]
    }

    public static void received() {
        // tag::collab-receive[]
        CollabDocument sender = new CollabDocument("device-1");
        sender.getText("notes").insert(0, "Hello");
        final String message = OpCodec.encodeAll(sender.getLog());   // came over the network

        final CollabDocument doc = new CollabDocument("device-2");
        CN.callSerially(() -> {
            doc.receiveAll(OpCodec.decodeAll(message));
            Log.p(doc.getText("notes").toString());
        });
        // end::collab-receive[]
    }

    public static CollabDocument catchUp() {
        // tag::collab-catch-up[]
        CollabDocument mine = new CollabDocument("device-1");
        CollabDocument theirs = new CollabDocument("device-2");
        mine.getText("notes").insert(0, "Written on the train");

        String version = OpCodec.encodeVersion(theirs.getVersion());        // they send this
        List<Op> missing = mine.opsSince(OpCodec.decodeVersion(version));
        String reply = OpCodec.encodeAll(missing);                          // this goes back
        theirs.receiveAll(OpCodec.decodeAll(reply));
        // end::collab-catch-up[]
        return theirs;
    }

    public static CollabDocument reopen() {
        // tag::collab-snapshot[]
        CollabDocument doc = new CollabDocument("device-1");
        doc.getText("notes").insert(0, "Hello");
        String saved = doc.snapshot();

        CollabDocument later = CollabDocument.fromSnapshot("device-1", saved);
        Log.p(later.getText("notes").toString());
        // end::collab-snapshot[]
        return later;
    }

    public static CollabDocument undo() {
        // tag::collab-undo[]
        CollabDocument doc = new CollabDocument("device-1");
        doc.beginGroup();
        try {
            doc.getText("notes").insert(0, "Title\n");
            doc.getMap("style").put("heading", "0-5");
        } finally {
            doc.endGroup();
        }
        doc.undo();                          // takes back both, and nobody else's work
        // end::collab-undo[]
        return doc;
    }
}
