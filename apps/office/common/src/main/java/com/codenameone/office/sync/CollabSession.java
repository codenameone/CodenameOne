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
package com.codenameone.office.sync;

import com.codename1.collab.CollabAdapter;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codename1.collab.SharedMap;
import com.codename1.util.Base64;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/// One open collaborative file: its `CollabDocument`, the sync for the part being
/// edited, and the offline log.
///
/// The operation log is what every replica agrees on, so a file that already has one is
/// built from it and its stored part bytes are only a snapshot for readers that do not
/// collaborate. A file without one is seeded from its content exactly once, by
/// `start`, and the seed is saved with the file; seeding twice would make two replicas
/// issue the same content under different operation ids and show it twice.
///
/// Embedded parts travel as snapshots in the `parts` map (kind and content per id),
/// last writer wins; the part being edited is the one that merges keystroke by keystroke.
public final class CollabSession {
    /// Sends this replica's operations somewhere: a server, a peer. Called on the EDT.
    public interface Transport {
        /// Sends operations.
        ///
        /// #### Parameters
        ///
        /// - `ops`: the operations, oldest first
        void send(List<Op> ops);
    }

    private final CollabDocument doc;
    private final OfficeFile file;
    private final PartSync sync;
    private ClipBlobs clipBlobs;
    private final OpLog pending;
    private Transport transport;
    private final List<Op> unsent = new ArrayList<Op>();
    private boolean applyingParts;
    /// Whether the document began from a snapshot, whose operations its log lacks.
    private boolean startedFromSnapshot;

    private CollabSession(OfficeFile file, CollabDocument doc, PartSync sync, OpLog pending) {
        this.file = file;
        this.doc = doc;
        this.sync = sync;
        this.pending = pending;
    }

    /// Opens a file for collaboration, seeding it when it has no log yet.
    ///
    /// #### Parameters
    ///
    /// - `file`: the file
    ///
    /// - `editor`: the editor of its root part, with the root's content loaded
    ///
    /// - `replica`: an id no other replica of this file uses, fresh for each session
    ///
    /// - `pending`: operations an earlier session made and did not save, or null
    ///
    /// #### Returns
    ///
    /// the session, or null when the editor does not support collaboration
    public static CollabSession start(OfficeFile file, PartEditor editor, String replica, OpLog pending) {
        return start(file, editor, replica, pending, null);
    }

    /// As [#start(OfficeFile, PartEditor, String, OpLog)], keeping a deck's streamed clips
    /// as blobs in `blobs` rather than inline.
    ///
    /// #### Parameters
    ///
    /// - `blobs`: where a deck's clips go, or null to send them inline
    public static CollabSession start(OfficeFile file, PartEditor editor, String replica, OpLog pending,
            ClipBlobs blobs) {
        String log = file.getCollabLog();
        // a file an Office server folded a live session into carries the session's
        // snapshot; the log (if any) is merged after it, and what it covers is dropped
        String snapshot = file.getCollabSnapshot();
        if (snapshot != null && snapshot.length() > 0) {
            return begin(file, editor, replica, pending, snapshot,
                    log == null ? new ArrayList<Op>() : OpCodec.decodeAll(log), blobs);
        }
        return begin(file, editor, replica, pending, null, log == null ? null : OpCodec.decodeAll(log), blobs);
    }

    /// Starts a session on a document a server relays, once the server has said what it
    /// holds: called after its `synced`, never before, since only then is it known whether
    /// anyone has made the document collaborative yet.
    ///
    /// The server's log decides, not the file's own. When it holds operations the session
    /// loads them, whoever this is. When it holds none only the owner seeds -- from the
    /// file's own log if it has one, so a file made collaborative locally keeps its history
    /// -- and everything the session then holds is queued for the server. Anybody else gets
    /// `null` and asks again when operations arrive: two people opening a document nobody
    /// has shared would otherwise both seed it, and every paragraph would appear twice.
    ///
    /// #### Parameters
    ///
    /// - `file`: the file as the server stored it
    /// - `editor`: the editor showing it
    /// - `replica`: this replica's name
    /// - `pending`: operations made offline in earlier sessions, or `null`
    /// - `snapshot`: the snapshot the server's log continues from, or `null`
    /// - `serverOps`: every operation the server sent before `synced`
    /// - `owner`: whether the server named this person the document's owner
    ///
    /// #### Returns
    ///
    /// the session, or `null` when this replica must wait for the owner to seed
    public static CollabSession join(OfficeFile file, PartEditor editor, String replica, OpLog pending,
            String snapshot, List<Op> serverOps, boolean owner) {
        return join(file, editor, replica, pending, snapshot, serverOps, owner, null);
    }

    /// As [#join(OfficeFile, PartEditor, String, OpLog, String, List, boolean)], keeping a
    /// deck's streamed clips as blobs in `blobs`; a joiner's clips are fetched from there.
    ///
    /// #### Parameters
    ///
    /// - `blobs`: where a deck's clips are kept, or null to send them inline
    public static CollabSession join(OfficeFile file, PartEditor editor, String replica, OpLog pending,
            String snapshot, List<Op> serverOps, boolean owner, ClipBlobs blobs) {
        if (snapshot != null || serverOps != null && !serverOps.isEmpty()) {
            return begin(file, editor, replica, pending, snapshot,
                    serverOps == null ? new ArrayList<Op>() : serverOps, blobs);
        }
        if (!owner) {
            return null;
        }
        String folded = file.getCollabSnapshot();
        if (folded != null && folded.length() > 0) {
            // the file carries a snapshot (a server folded an earlier session into it) but
            // this server holds nothing: a snapshot is not operations, so it cannot be sent.
            // The editor takes the snapshot's content and the session is seeded afresh
            // from it, the way a file that was never collaborative is
            CollabSession from = start(file, editor, replica + "-snapshot", null, blobs);
            if (from != null) {
                from.close();
                try {
                    file.setPartData(file.getRoot().getId(), editor.save());
                } catch (java.io.IOException e) {
                    com.codename1.io.Log.e(e);
                }
            }
            file.setCollabSnapshot(null);
            file.setCollabLog(null);
        }
        CollabSession s = start(file, editor, replica, pending, blobs);
        if (s != null) {
            // the server has nothing: what this replica seeded, or loaded from the file,
            // is the whole document as far as anyone else will ever know
            s.unsent.clear();
            s.unsent.addAll(s.doc.getLog());
        }
        return s;
    }

    private static CollabSession begin(OfficeFile file, PartEditor editor, String replica, OpLog pending,
            String snapshot, List<Op> initial, ClipBlobs blobs) {
        // a compacted server document: its snapshot is the same as every operation it folded
        CollabDocument doc = snapshot == null ? new CollabDocument(replica)
                : CollabDocument.fromSnapshot(replica, snapshot);
        if (initial != null) {
            doc.receiveAll(initial);
        }
        CollabSession s = bind(file, editor, doc, pending, initial != null, blobs);
        if (s != null) {
            s.startedFromSnapshot = snapshot != null;
        }
        return s;
    }

    /// Opens an editor over a document another channel already filled: an encrypted
    /// drive session's snapshot and the edits after it. The editor loads what the
    /// document holds and never seeds it, so nothing of its own empty content is
    /// published into the session; edits keep going into `doc`, where the channel
    /// that filled it reads them.
    ///
    /// #### Parameters
    ///
    /// - `file`: the file the editor shows, normally a new empty one of the right kind
    /// - `editor`: its editor
    /// - `doc`: the filled document
    ///
    /// #### Returns
    ///
    /// the session, or `null` when the editor cannot collaborate
    public static CollabSession attach(OfficeFile file, PartEditor editor, CollabDocument doc) {
        return bind(file, editor, doc, null, true, null);
    }

    /// As [#attach(OfficeFile, PartEditor, CollabDocument)], resolving a deck's clip
    /// references through `blobs`: each is fetched when it is first played.
    ///
    /// #### Parameters
    ///
    /// - `blobs`: where the session keeps a deck's clips, or null
    public static CollabSession attach(OfficeFile file, PartEditor editor, CollabDocument doc, ClipBlobs blobs) {
        return bind(file, editor, doc, null, true, blobs);
    }

    /// Starts keeping a deck's streamed clips as blobs in a session that is already running,
    /// writing every clip held inline again as a reference. Nothing for another kind of part.
    ///
    /// #### Parameters
    ///
    /// - `blobs`: where the clips go
    public void shareClips(ClipBlobs blobs) {
        if (sync instanceof DeckSync) {
            clipBlobs = blobs;
            ((DeckSync) sync).shareClips(blobs);
        }
    }

    private static CollabSession bind(OfficeFile file, PartEditor editor, CollabDocument doc, OpLog pending,
            boolean load, ClipBlobs blobs) {
        String replica = doc.getReplica();
        if (pending != null) {
            doc.receiveAll(pending.getOps());
        }
        // listen before anything can issue an operation: loading creates the shared
        // objects this replica has not seen yet, and an operation that never leaves the
        // replica stalls every later one at every peer, since a replica's operations
        // apply in order
        Holder h = new Holder();
        doc.addListener(h);
        PartSync sync = editor.collaborate(doc, "root/");
        if (sync == null) {
            doc.removeListener(h);
            return null;
        }
        if (blobs != null && sync instanceof DeckSync) {
            ((DeckSync) sync).setClipBlobs(blobs);
        }
        file.setIdSuffix("~" + replica);
        CollabSession s = new CollabSession(file, doc, sync, pending);
        if (blobs != null && sync instanceof DeckSync) {
            s.clipBlobs = blobs;
        }
        h.attach(s);
        if (!load) {
            sync.seed();
            s.publishParts();
            file.setCollabLog(OpCodec.encodeAll(doc.getLog()));
        } else {
            sync.load();
            s.applyParts();
        }
        doc.clearHistory();
        return s;
    }

    /// The collaborative document.
    ///
    /// #### Returns
    ///
    /// the document
    public CollabDocument getDocument() {
        return doc;
    }

    /// Where local operations go; null keeps them local and in the offline log.
    ///
    /// #### Parameters
    ///
    /// - `t`: the transport
    public void setTransport(Transport t) {
        transport = t;
        if (t == null) {
            return;
        }
        List<Op> out = new ArrayList<Op>();
        if (pending != null) {
            // what earlier sessions made offline, then what this one made before connecting;
            // a peer ignores an operation it already has
            out.addAll(pending.getOps());
        }
        out.addAll(unsent);
        unsent.clear();
        if (!out.isEmpty()) {
            t.send(out);
        }
    }

    /// Applies operations from a collaborator.
    ///
    /// #### Parameters
    ///
    /// - `ops`: the operations, in any order
    /// The server confirmed it stored these operations; they leave the local log.
    ///
    /// #### Parameters
    ///
    /// - `version`: per replica, the highest counter it holds
    public void acknowledged(java.util.Map<String, Long> version) {
        if (pending != null) {
            pending.acknowledge(version);
        }
    }

    private boolean viewOnly;
    private boolean strayed;

    /// Keeps this person's edits out of the session while they may only view it: an edit
    /// made anyway stays on the screen and goes nowhere, not even into the offline log.
    ///
    /// #### Parameters
    ///
    /// - `value`: true while the person may only view
    public void setViewOnly(boolean value) {
        viewOnly = value;
    }

    /// Whether an edit was made here while the person could only view, so the document on
    /// this device holds something the server never will.
    ///
    /// #### Returns
    ///
    /// true once such an edit was made
    public boolean isStrayed() {
        return strayed;
    }

    /// How many of this person's operations are not confirmed by the server: they
    /// are kept on the device, and sent again on every connection, until they are.
    ///
    /// #### Returns
    ///
    /// the count
    public int unacknowledged() {
        // every local operation goes to the pending log first, unsent ones included
        return pending == null ? unsent.size() : pending.size();
    }

    public void receive(List<Op> ops) {
        doc.receiveAll(ops);
    }

    /// Reverts this replica's own last step, leaving what others did since.
    ///
    /// #### Returns
    ///
    /// false when there was nothing to undo
    public boolean undo() {
        if (!doc.canUndo()) {
            return false;
        }
        doc.undo();
        return true;
    }

    /// Redoes this replica's last undone step.
    ///
    /// #### Returns
    ///
    /// false when there was nothing to redo
    public boolean redo() {
        if (!doc.canRedo()) {
            return false;
        }
        doc.redo();
        return true;
    }

    /// Writes the log and the embedded parts into the file before it is saved. Call
    /// `saved` once the bytes are stored.
    public void prepareSave() {
        publishParts();
        file.setCollabLog(OpCodec.encodeAll(doc.getLog()));
        if (startedFromSnapshot || file.getCollabSnapshot() != null) {
            // a session that began from a snapshot holds operations its log does not
            // list: without the snapshot the saved file would lose them
            file.setCollabSnapshot(doc.snapshot());
        }
    }

    /// Forgets the offline log, after a successful save.
    public void saved() {
        if (pending != null) {
            pending.clear();
        }
    }

    /// Stops mirroring.
    public void close() {
        sync.detach();
        if (clipBlobs != null) {
            // the clips fetched for this session leave the device with it
            clipBlobs.close();
        }
    }

    private SharedMap parts() {
        return doc.getMap("parts");
    }

    private void publishParts() {
        SharedMap map = parts();
        List<OfficeFile.Part> all = file.getParts();
        for (OfficeFile.Part p : all) {
            if (p == file.getRoot()) { //NOPMD CompareObjectsWithEquals - the root part is an identity
                continue;
            }
            String v = p.getKind().getId() + ":" + Base64.encodeNoNewline(p.getData());
            if (!v.equals(map.get(p.getId()))) {
                map.put(p.getId(), v);
            }
        }
    }

    private void applyParts() {
        SharedMap map = parts();
        for (String id : new ArrayList<String>(map.keys())) {
            applyPart(id, map.get(id));
        }
    }

    private void applyPart(String id, String v) {
        if (v == null) {
            file.removePart(id);
            return;
        }
        int colon = v.indexOf(':');
        PartKind kind = colon < 0 ? null : PartKind.forId(v.substring(0, colon));
        if (kind != null) {
            file.putPart(id, kind, Base64.decode(v.substring(colon + 1).getBytes(StandardCharsets.UTF_8)));
        }
    }

    void local(Op op) {
        if (viewOnly) {
            // nobody takes a viewer's edit: it is never logged, counted or sent. Kept on the
            // device it went out the moment they were made an editor, or on their next visit
            strayed = true;
            return;
        }
        if (pending != null) {
            pending.append(op);
        }
        if (transport == null) {
            unsent.add(op);
        } else {
            List<Op> one = new ArrayList<Op>(1);
            one.add(op);
            transport.send(one);
        }
    }

    /// Records local operations offline and hands them to the transport; applies
    /// collaborators' parts to the file. Operations issued before the session object
    /// exists (while the sync seeds or loads) are queued and handed over once it does.
    private static final class Holder extends CollabAdapter {
        CollabSession session;
        private final List<Op> early = new ArrayList<Op>();

        void attach(CollabSession s) {
            session = s;
            for (Op e : early) {
                s.local(e);
            }
            early.clear();
        }

        @Override
        public void localOperation(Op op) {
            if (session == null) {
                early.add(op);
            } else {
                session.local(op);
            }
        }

        @Override
        public void entryChanged(SharedMap map, String key, String oldValue, String newValue, boolean remote) {
            if (session != null) {
                session.partChanged(map, key, newValue, remote);
            }
        }
    }

    void partChanged(SharedMap map, String key, String newValue, boolean remote) {
        if (remote && !applyingParts && "parts".equals(map.getName())) {
            applyingParts = true;
            try {
                applyPart(key, newValue);
            } finally {
                applyingParts = false;
            }
        }
    }
}
