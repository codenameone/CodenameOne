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
package com.codename1.collab;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// A set of named shared objects that several replicas edit at the same time and
/// that converge without a server deciding anything.
///
/// Every replica holds its own `CollabDocument`. A local edit through one of its
/// objects applies at once and produces an `Op`, delivered to
/// `CollabListener.localOperation`; whatever transport the application uses
/// carries it to the other replicas, which pass it to `receive`. Operations may
/// arrive late, twice, or before the operations they depend on: a duplicate is
/// ignored and an early one waits until it can apply. Once two replicas have
/// received the same operations they hold the same content, whatever order the
/// operations came in.
///
/// That is what makes editing offline work: a replica with no connection keeps
/// editing, and its operations are exchanged when it reconnects (`opsSince`).
///
/// ```java
/// String deviceId = "phone-1";
/// CollabDocument doc = new CollabDocument(deviceId);
/// SharedText body = doc.getText("body");
/// doc.addListener(new CollabAdapter() {
///     public void localOperation(Op op) {
///         String wire = OpCodec.encode(op); // send this to the other replicas
///     }
/// });
/// body.insert(0, "Hello");
/// ```
///
/// The class is not thread safe. Use it on the EDT and marshal network callbacks
/// there.
///
/// #### Delivery
///
/// Each operation carries its replica's sequence number (`Op.getSeq`), and a
/// replica applies another replica's operations in that order, holding back any
/// that arrive early. The version vector (`getVersion`) is therefore exact: it
/// never claims an operation that is only waiting. Transports may reorder,
/// duplicate and batch freely.
@com.codename1.impl.SharedWithBackend
public final class CollabDocument {
    private final String replica;
    private long clock;
    private final Map<String, SharedObject> objects = new HashMap<String, SharedObject>();
    private final Map<String, OpId> creators = new HashMap<String, OpId>();
    private final List<Op> log = new ArrayList<Op>();
    private final Set<OpId> seen = new HashSet<OpId>();
    private final Map<String, Long> version = new HashMap<String, Long>();
    // Operations waiting for ones they depend on, by replica and then by sequence number: the
    // only one of a replica's that can be next is the one after what was applied from it, so
    // draining looks that up rather than rescanning everything that waits.
    private final Map<String, Map<Long, Op>> pending = new HashMap<String, Map<Long, Op>>();
    private int pendingCount;
    private final List<CollabListener> listeners = new ArrayList<CollabListener>();
    private final List<List<Edit>> undoStack = new ArrayList<List<Edit>>();
    private final List<List<Edit>> redoStack = new ArrayList<List<Edit>>();
    private List<Edit> group;
    private int groupDepth;
    private boolean remote;
    private boolean undoing;
    private boolean redoing;
    private int undoLimit = 200;
    private SharedText runObject;
    private boolean runInsert;
    private int runIndex;
    private final StringBuilder run = new StringBuilder(); //NOPMD AvoidStringBufferField - reused for every text run, cleared on flush
    private boolean runRemote;
    private boolean batch;

    /// Creates an empty document for one replica.
    ///
    /// #### Parameters
    ///
    /// - `replica`: an id no other replica of this document uses, such as a
    ///   random id generated on first launch plus a session counter; see
    ///   `OpId.isValidReplica` for the characters it may not contain
    public CollabDocument(String replica) {
        if (!OpId.isValidReplica(replica)) {
            throw new IllegalArgumentException("Bad replica id: " + replica);
        }
        this.replica = replica;
    }

    /// This replica's id.
    ///
    /// #### Returns
    ///
    /// the id
    public String getReplica() {
        return replica;
    }

    /// Adds a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addListener(CollabListener l) {
        listeners.add(l);
    }

    /// Removes a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeListener(CollabListener l) {
        listeners.remove(l);
    }

    /// The text called `name`, created when there is none yet.
    ///
    /// #### Parameters
    ///
    /// - `name`: the object's name
    ///
    /// #### Returns
    ///
    /// the text
    ///
    /// #### Throws
    ///
    /// - `IllegalStateException`: when `name` is an object of another kind
    public SharedText getText(String name) {
        SharedObject o = objects.get(name);
        if (o == null) {
            o = create(name, "text");
        }
        if (!(o instanceof SharedText)) {
            throw new IllegalStateException(name + " is a " + o.kind());
        }
        return (SharedText) o;
    }

    /// The list called `name`, created when there is none yet.
    ///
    /// #### Parameters
    ///
    /// - `name`: the object's name
    ///
    /// #### Returns
    ///
    /// the list
    ///
    /// #### Throws
    ///
    /// - `IllegalStateException`: when `name` is an object of another kind
    public SharedList getList(String name) {
        SharedObject o = objects.get(name);
        if (o == null) {
            o = create(name, "list");
        }
        if (!(o instanceof SharedList)) {
            throw new IllegalStateException(name + " is a " + o.kind());
        }
        return (SharedList) o;
    }

    /// The map called `name`, created when there is none yet.
    ///
    /// #### Parameters
    ///
    /// - `name`: the object's name
    ///
    /// #### Returns
    ///
    /// the map
    ///
    /// #### Throws
    ///
    /// - `IllegalStateException`: when `name` is an object of another kind
    public SharedMap getMap(String name) {
        SharedObject o = objects.get(name);
        if (o == null) {
            o = create(name, "map");
        }
        if (!(o instanceof SharedMap)) {
            throw new IllegalStateException(name + " is a " + o.kind());
        }
        return (SharedMap) o;
    }

    /// True when an object of this name exists.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name
    ///
    /// #### Returns
    ///
    /// whether it exists
    public boolean has(String name) {
        return objects.containsKey(name);
    }

    /// The names of every object, in no particular order.
    ///
    /// #### Returns
    ///
    /// a copy of the names
    public List<String> getNames() {
        return new ArrayList<String>(objects.keySet());
    }

    private SharedObject create(String name, String kind) {
        issue(name, Op.CREATE, null, null, kind);
        return objects.get(name);
    }

    private static SharedObject instantiate(CollabDocument doc, String name, String kind) {
        if ("text".equals(kind)) {
            return new SharedText(doc, name);
        }
        if ("list".equals(kind)) {
            return new SharedList(doc, name);
        }
        if ("map".equals(kind)) {
            return new SharedMap(doc, name);
        }
        return null;
    }

    // ---- local edits

    Op issue(String target, int kind, OpId ref, String key, String value) {
        Op op = new Op(new OpId(replica, ++clock), seqOf(replica) + 1, target, kind, ref, key, value);
        Edit inverse = null;
        if (kind != Op.CREATE) {
            inverse = objects.get(target).inverse(op);
        }
        integrate(op);
        if (inverse != null) {
            recordUndo(inverse);
        }
        for (CollabListener l : listeners) {
            l.localOperation(op);
        }
        if (groupDepth == 0) {
            flushRun();
        }
        return op;
    }

    private void recordUndo(Edit inverse) {
        if (group != null) {
            group.add(inverse);
            return;
        }
        List<Edit> single = new ArrayList<Edit>(1);
        single.add(inverse);
        pushHistory(single);
    }

    private void pushHistory(List<Edit> edits) {
        if (edits.isEmpty()) {
            return;
        }
        if (undoing) {
            redoStack.add(edits);
            return;
        }
        undoStack.add(edits);
        if (undoStack.size() > undoLimit) {
            undoStack.remove(0);
        }
        if (!redoing) {
            redoStack.clear();
        }
    }

    /// Starts a group of local edits that undo and redo as one step. Groups nest;
    /// only the outermost `endGroup` closes the step.
    public void beginGroup() {
        beginGroupInternal();
    }

    /// Ends a group started by `beginGroup`.
    public void endGroup() {
        endGroupInternal();
    }

    void beginGroupInternal() {
        if (groupDepth == 0) {
            group = new ArrayList<Edit>();
        }
        groupDepth++;
    }

    void endGroupInternal() {
        if (groupDepth == 0) {
            throw new IllegalStateException("endGroup without beginGroup");
        }
        groupDepth--;
        if (groupDepth == 0) {
            List<Edit> done = group;
            group = null;
            pushHistory(done);
            flushRun();
        }
    }

    /// True when there is a local step to undo.
    ///
    /// #### Returns
    ///
    /// whether `undo` would do something
    public boolean canUndo() {
        return !undoStack.isEmpty();
    }

    /// True when there is an undone step to redo.
    ///
    /// #### Returns
    ///
    /// whether `redo` would do something
    public boolean canRedo() {
        return !redoStack.isEmpty();
    }

    /// Undoes this replica's most recent step. Only local edits are undone; what
    /// other replicas did since stays. The undo is itself a set of new
    /// operations, sent to the other replicas like any edit.
    public void undo() {
        if (undoStack.isEmpty()) {
            return;
        }
        List<Edit> step = undoStack.remove(undoStack.size() - 1);
        undoing = true;
        try {
            replay(step);
        } finally {
            undoing = false;
        }
    }

    /// Redoes the step most recently undone.
    public void redo() {
        if (redoStack.isEmpty()) {
            return;
        }
        List<Edit> step = redoStack.remove(redoStack.size() - 1);
        redoing = true;
        try {
            replay(step);
        } finally {
            redoing = false;
        }
    }

    private void replay(List<Edit> step) {
        beginGroupInternal();
        try {
            for (int i = step.size() - 1; i >= 0; i--) {
                Edit e = step.get(i);
                if (e.kind == Op.DELETE) {
                    SharedObject o = objects.get(e.target);
                    if (o instanceof SharedSequence) {
                        Rga.Node n = ((SharedSequence) o).rga.node(e.ref);
                        if (n == null || n.deleted) {
                            continue;
                        }
                    }
                }
                if (e.expect != null) {
                    SharedObject o = objects.get(e.target);
                    if (!(o instanceof SharedMap) || !e.expect.equals(((SharedMap) o).stampOf(e.key))) {
                        continue;
                    }
                }
                issue(e.target, e.kind, e.ref, e.key, e.value);
            }
        } finally {
            endGroupInternal();
        }
    }

    /// The largest number of steps `undo` remembers; 200 by default.
    ///
    /// #### Parameters
    ///
    /// - `limit`: the new limit, 1 or more
    public void setUndoLimit(int limit) {
        undoLimit = Math.max(1, limit);
    }

    /// Forgets every undo and redo step, for example after loading a document.
    public void clearHistory() {
        undoStack.clear();
        redoStack.clear();
    }

    // ---- remote edits

    /// Applies an operation from another replica (or a stored one). Duplicates
    /// are ignored; an operation whose dependencies have not arrived waits.
    ///
    /// #### Parameters
    ///
    /// - `op`: the operation
    public void receive(Op op) {
        if (seen.contains(op.getId()) || op.getSeq() <= seqOf(op.getId().getReplica())) {
            return;
        }
        if (!ready(op)) {
            String r = op.getId().getReplica();
            Map<Long, Op> waiting = pending.get(r);
            if (waiting == null) {
                waiting = new HashMap<Long, Op>();
                pending.put(r, waiting);
            }
            Long seq = Long.valueOf(op.getSeq());
            if (!waiting.containsKey(seq)) {
                waiting.put(seq, op);
                pendingCount++;
            }
            return;
        }
        remote = true;
        try {
            integrate(op);
            drainPending();
        } finally {
            remote = false;
            if (!batch) {
                flushRun();
            }
        }
    }

    /// Applies several operations, in any order.
    ///
    /// #### Parameters
    ///
    /// - `ops`: the operations
    public void receiveAll(List<Op> ops) {
        boolean outer = !batch;
        batch = true;
        try {
            for (Op op : ops) {
                receive(op);
            }
        } finally {
            if (outer) {
                batch = false;
                flushRun();
            }
        }
    }

    private long seqOf(String r) {
        Long v = version.get(r);
        return v == null ? 0 : v.longValue();
    }

    private boolean ready(Op op) {
        if (op.getSeq() != seqOf(op.getId().getReplica()) + 1) {
            return false;
        }
        if (op.getKind() == Op.CREATE) {
            return true;
        }
        SharedObject o = objects.get(op.getTarget());
        return o != null && (!o.accepts(op) || o.canApply(op));
    }

    private void drainPending() {
        boolean progress = true;
        while (progress && pendingCount > 0) {
            progress = false;
            List<String> replicas = new ArrayList<String>(pending.keySet());
            for (int i = 0; i < replicas.size(); i++) {
                String r = replicas.get(i);
                Map<Long, Op> waiting = pending.get(r);
                Op op = waiting.get(Long.valueOf(seqOf(r) + 1));
                while (op != null && !seen.contains(op.getId()) && ready(op)) {
                    waiting.remove(Long.valueOf(op.getSeq()));
                    pendingCount--;
                    integrate(op);
                    progress = true;
                    op = waiting.get(Long.valueOf(seqOf(r) + 1));
                }
                if (op != null && seen.contains(op.getId())) {
                    // the same id under another sequence number: a duplicate, never applicable
                    waiting.remove(Long.valueOf(op.getSeq()));
                    pendingCount--;
                    progress = true;
                }
                if (waiting.isEmpty()) {
                    pending.remove(r);
                }
            }
        }
    }

    // A snapshot moved what was applied from replica `r` past operations still waiting: the
    // snapshot holds their effect, so they are dropped. The only place a replica's sequence
    // number advances without applying the operation that waited for it.
    private void dropCovered(String r) {
        Map<Long, Op> waiting = pending.get(r);
        if (waiting == null) {
            return;
        }
        long applied = seqOf(r);
        List<Long> covered = new ArrayList<Long>();
        for (Long seq : waiting.keySet()) {
            if (seq.longValue() <= applied) {
                covered.add(seq);
            }
        }
        for (int i = 0; i < covered.size(); i++) {
            waiting.remove(covered.get(i));
            pendingCount--;
        }
        if (waiting.isEmpty()) {
            pending.remove(r);
        }
    }

    /// How many received operations are waiting for operations they depend on.
    ///
    /// #### Returns
    ///
    /// the count
    public int getPendingCount() {
        return pendingCount;
    }

    private void integrate(Op op) {
        seen.add(op.getId());
        log.add(op);
        long c = op.getId().getCounter();
        if (c > clock) {
            clock = c;
        }
        version.put(op.getId().getReplica(), Long.valueOf(op.getSeq()));
        if (op.getKind() == Op.CREATE) {
            create(op);
            return;
        }
        SharedObject o = objects.get(op.getTarget());
        if (o.accepts(op)) {
            o.apply(op);
        }
    }

    /// Two replicas may create one name as different kinds at the same time.
    /// The `CREATE` with the smaller id wins on every replica; when it arrives
    /// after the loser, the object is rebuilt from the log as the winning kind,
    /// and the loser's operations, which that kind does not take, have no effect.
    private void create(Op op) {
        String name = op.getTarget();
        OpId current = creators.get(name);
        if (current != null && current.compareTo(op.getId()) <= 0) {
            return;
        }
        SharedObject o = instantiate(this, name, op.getValue());
        if (o == null) {
            return;
        }
        SharedObject old = objects.get(name);
        creators.put(name, op.getId());
        objects.put(name, o);
        if (old != null && !old.kind().equals(o.kind())) {
            // Absorbing the loser's state equals replaying its operations here,
            // and also covers state that arrived in a snapshot with no log.
            o.absorb(old);
        } else if (old != null) {
            objects.put(name, old);
        }
    }

    // ---- sync

    /// The first line of every snapshot; the number is the format version.
    private static final String SNAPSHOT_HEADER = "collab-snapshot 1";

    /// The whole state of this document as text, tombstones included.
    ///
    /// The first line is `collab-snapshot 1`. Then a `v` line carries the
    /// version vector, and every object an `o` line (name, kind, the id of the
    /// operation that created it) followed by its state: an `n` line per
    /// sequence node in integration order (id, origin, value, `1` when
    /// deleted), or an `e` line per map entry (key, stamp, value, `~` when
    /// removed). Fields are tab separated and escaped as in `OpCodec`, so the
    /// text fits a WebSocket text frame or a database column. Output is
    /// deterministic: objects and keys are sorted.
    ///
    /// Undo history is local and is not part of a snapshot. Tombstones are
    /// never dropped, because an offline replica's operation may still name one.
    ///
    /// #### Returns
    ///
    /// the snapshot, for `mergeSnapshot` or `fromSnapshot`
    public String snapshot() {
        flushRun();
        StringBuilder sb = new StringBuilder(256);
        sb.append(SNAPSHOT_HEADER).append('\n');
        List<String> replicas = new ArrayList<String>(version.keySet());
        Collections.sort(replicas);
        StringBuilder v = new StringBuilder();
        for (String r : replicas) {
            if (v.length() > 0) {
                v.append(',');
            }
            v.append(r).append('=').append(version.get(r).longValue());
        }
        sb.append("v\t");
        OpCodec.field(sb, v.toString());
        sb.append('\n');
        List<String> names = new ArrayList<String>(objects.keySet());
        Collections.sort(names);
        for (String name : names) {
            SharedObject o = objects.get(name);
            sb.append("o\t");
            OpCodec.field(sb, name);
            sb.append('\t').append(o.kind()).append('\t').append(creators.get(name).toString()).append('\n');
            o.writeState(sb);
        }
        return sb.toString();
    }

    /// Creates a replica whose state is a snapshot.
    ///
    /// #### Parameters
    ///
    /// - `replica`: the new replica's id
    /// - `snapshot`: text from `snapshot()`
    ///
    /// #### Returns
    ///
    /// the document
    public static CollabDocument fromSnapshot(String replica, String snapshot) {
        CollabDocument doc = new CollabDocument(replica);
        doc.mergeSnapshot(snapshot);
        return doc;
    }

    /// Merges a snapshot into this replica, which may already hold state and
    /// operations waiting for others.
    ///
    /// Missing nodes are integrated as their operations would have been,
    /// deletions applied, map entries settled by stamp, and the version vector
    /// becomes the per-replica maximum. Merging is idempotent and commutes
    /// with operations: a replica that merges a snapshot and then receives the
    /// remaining operations ends identical to one that received them all.
    /// Listeners hear the visible changes as remote edits, and operations that
    /// were waiting for something the snapshot supplied are applied.
    ///
    /// Operations the snapshot covers are not added to the log, so `opsSince`
    /// cannot serve them from here; a peer that needs them takes a snapshot.
    ///
    /// #### Parameters
    ///
    /// - `snapshot`: text from `snapshot()`
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: if the text is not a snapshot
    public void mergeSnapshot(String snapshot) {
        if (snapshot == null || !snapshot.startsWith(SNAPSHOT_HEADER + "\n")) {
            throw new IllegalArgumentException("Not a collab snapshot");
        }
        boolean wasRemote = remote;
        remote = true;
        try {
            Map<String, Long> merged = null;
            SharedObject target = null;
            int start = SNAPSHOT_HEADER.length() + 1;
            int n = snapshot.length();
            while (start < n) {
                int end = snapshot.indexOf('\n', start);
                if (end < 0) {
                    end = n;
                }
                if (end > start) {
                    List<String> f = OpCodec.split(snapshot.substring(start, end));
                    String tag = f.get(0);
                    if ("v".equals(tag) && f.size() == 2) {
                        merged = OpCodec.decodeVersion(f.get(1));
                    } else if ("o".equals(tag) && f.size() == 4) {
                        target = adopt(f.get(1), f.get(2), observe(OpId.parse(f.get(3))));
                    } else if ("n".equals(tag) && f.size() == 5) {
                        OpId id = observe(OpId.parse(f.get(1)));
                        OpId origin = f.get(2) == null ? null : OpId.parse(f.get(2));
                        if (target instanceof SharedSequence) {
                            ((SharedSequence) target).mergeNode(id, origin, f.get(3), "1".equals(f.get(4)));
                        }
                    } else if ("e".equals(tag) && f.size() == 4) {
                        OpId stamp = observe(OpId.parse(f.get(2)));
                        if (target instanceof SharedMap && f.get(1) != null) {
                            ((SharedMap) target).mergeEntry(f.get(1), stamp, f.get(3));
                        }
                    } else {
                        throw new IllegalArgumentException("Bad snapshot line: " + snapshot.substring(start, end));
                    }
                }
                start = end + 1;
            }
            if (merged != null) {
                for (Map.Entry<String, Long> e : merged.entrySet()) {
                    if (e.getValue().longValue() > seqOf(e.getKey())) {
                        version.put(e.getKey(), e.getValue());
                        dropCovered(e.getKey());
                    }
                }
            }
            drainPending();
        } finally {
            remote = wasRemote;
            if (!batch) {
                flushRun();
            }
        }
    }

    /// Keeps the Lamport clock ahead of every id a snapshot brings in, so a
    /// later local insert sorts after the node it follows.
    private OpId observe(OpId id) {
        if (id != null && id.getCounter() > clock) {
            clock = id.getCounter();
        }
        return id;
    }

    /// Settles which object holds a name after a snapshot's `o` line, with the
    /// same rule as concurrent `CREATE` operations: the lowest creator wins.
    private SharedObject adopt(String name, String kind, OpId creator) {
        SharedObject local = objects.get(name);
        OpId current = creators.get(name);
        if (current != null && current.compareTo(creator) <= 0) {
            return local;
        }
        SharedObject o = instantiate(this, name, kind);
        if (o == null) {
            return local;
        }
        creators.put(name, creator);
        if (local != null && local.kind().equals(o.kind())) {
            return local;
        }
        if (local != null) {
            o.absorb(local);
        }
        objects.put(name, o);
        return o;
    }


    /// What this replica has: for each replica, how many of its operations have
    /// been applied here.
    /// Send it to a peer, which answers with `opsSince`.
    ///
    /// #### Returns
    ///
    /// a copy of the version vector
    public Map<String, Long> getVersion() {
        return new HashMap<String, Long>(version);
    }

    /// The operations a replica at `peerVersion` has not seen, in the order this
    /// replica applied them.
    ///
    /// #### Parameters
    ///
    /// - `peerVersion`: the peer's `getVersion()`, or null or empty for everything
    ///
    /// #### Returns
    ///
    /// the operations to send
    public List<Op> opsSince(Map<String, Long> peerVersion) {
        List<Op> out = new ArrayList<Op>();
        for (Op op : log) {
            Long v = peerVersion == null ? null : peerVersion.get(op.getId().getReplica());
            if (v == null || v.longValue() < op.getSeq()) {
                out.add(op);
            }
        }
        return out;
    }

    /// Every operation applied so far, in order: the document's full state.
    ///
    /// #### Returns
    ///
    /// a copy of the log
    public List<Op> getLog() {
        return new ArrayList<Op>(log);
    }

    // ---- events

    void fireInserted(SharedObject o, int index, String value) {
        if (o instanceof SharedText) {
            SharedText t = (SharedText) o;
            if (runObject == t && runInsert //NOPMD CompareObjectsWithEquals - the run belongs to this very object
                    && runRemote == remote && index == runIndex + run.length()) {
                run.append(value);
                return;
            }
            flushRun();
            startRun(t, true, index, value);
            return;
        }
        flushRun();
        for (CollabListener l : listeners) {
            l.inserted(o, index, value, remote);
        }
    }

    void fireDeleted(SharedObject o, int index, String value) {
        if (o instanceof SharedText) {
            SharedText t = (SharedText) o;
            if (runObject == t && !runInsert //NOPMD CompareObjectsWithEquals - the run belongs to this very object
                    && runRemote == remote) {
                if (index == runIndex) {
                    run.append(value);
                    return;
                }
                if (index == runIndex - 1) {
                    run.insert(0, value);
                    runIndex = index;
                    return;
                }
            }
            flushRun();
            startRun(t, false, index, value);
            return;
        }
        flushRun();
        for (CollabListener l : listeners) {
            l.deleted(o, index, value, remote);
        }
    }

    void fireEntryChanged(SharedMap m, String key, String oldValue, String newValue) {
        flushRun();
        for (CollabListener l : listeners) {
            l.entryChanged(m, key, oldValue, newValue, remote);
        }
    }

    private void startRun(SharedText t, boolean insert, int index, String value) {
        runObject = t;
        runInsert = insert;
        runIndex = index;
        runRemote = remote;
        run.setLength(0);
        run.append(value);
    }

    /// Delivers the text change being gathered, if any. Consecutive characters
    /// typed, pasted, deleted or received together reach listeners as one run.
    private void flushRun() {
        if (runObject == null) {
            return;
        }
        SharedText t = runObject;
        String text = run.toString();
        boolean insert = runInsert;
        boolean r = runRemote;
        int at = runIndex;
        runObject = null;
        run.setLength(0);
        for (CollabListener l : listeners) {
            if (insert) {
                l.inserted(t, at, text, r);
            } else {
                l.deleted(t, at, text, r);
            }
        }
    }
}
