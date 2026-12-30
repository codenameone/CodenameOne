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
import java.util.LinkedList;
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
    // Per name, the object of the other shape (sequence or map) than the one exposed: the
    // state of a kind that lost the name, and the operations the exposed kind cannot take.
    // A later winner of that shape absorbs it, so no operation is lost while kinds change.
    private final Map<String, SharedObject> aside = new HashMap<String, SharedObject>();
    private final List<Op> log = new ArrayList<Op>();
    private final Set<OpId> seen = new HashSet<OpId>();
    private final Map<String, Long> version = new HashMap<String, Long>();
    // Operations waiting for ones they depend on, by replica and then by sequence number: the
    // only one of a replica's that can be next is the one after what was applied from it, so
    // draining looks that up rather than rescanning everything that waits.
    private final Map<String, Map<Long, Op>> pending = new HashMap<String, Map<Long, Op>>();
    private int pendingCount;
    private final List<CollabListener> listeners = new ArrayList<CollabListener>();
    // Changes listeners have not heard of yet. They are told once an operation or a snapshot
    // is wholly applied, never in the middle: a listener may edit the document, and an edit
    // made before a snapshot's version is in place would reuse a sequence number. What it
    // changes joins the end, so every listener hears every change in the order it happened.
    private final LinkedList<Change> changes = new LinkedList<Change>();
    private boolean delivering;
    private final List<List<Edit>> undoStack = new ArrayList<List<Edit>>();
    private final List<List<Edit>> redoStack = new ArrayList<List<Edit>>();
    // Map stamps an undo or redo replaced: the entry got the value it had under the key's
    // stamp back, under the value's new stamp, so a step that expects the key stands for it.
    private final Map<OpId, OpId> superseded = new HashMap<OpId, OpId>();
    private List<Edit> group;
    private int groupDepth;
    private boolean remote;
    /// The step an undo or redo under way records, once it has one.
    private List<Edit> replayed;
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
        // a local edit, even one a listener makes while it handles a remote change: its events
        // report it as local, and the remote change resumes as remote afterwards
        boolean wasRemote = remote;
        remote = false;
        try {
            Edit inverse = null;
            if (kind != Op.CREATE) {
                SharedObject o = holderFor(op, true);
                if (o != null && o.accepts(op)) {
                    inverse = o.inverse(op);
                }
            }
            integrate(op);
            if (inverse != null) {
                recordUndo(inverse);
            }
            for (CollabListener l : new ArrayList<CollabListener>(listeners)) {
                l.localOperation(op);
            }
            if (groupDepth == 0) {
                flushRun();
            }
            if (pendingCount > 0) {
                // the object this edit created may be what a waiting operation needs
                remote = true;
                drainPending();
                if (groupDepth == 0) {
                    flushRun();
                }
            }
        } finally {
            remote = wasRemote;
        }
        deliver();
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
        if (undoing || redoing) {
            // what a listener edits in answer to an undo or redo is part of that step: as a
            // step of its own it would be the one that the next redo or undo takes back
            if (replayed != null) {
                replayed.addAll(edits);
                return;
            }
            replayed = edits;
        }
        if (undoing) {
            redoStack.add(edits);
            return;
        }
        undoStack.add(edits);
        while (undoStack.size() > undoLimit) {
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
            deliver();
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
    ///
    /// Undoing a deletion puts the text back even when another replica deleted the same text
    /// at the same time. Whether that other deletion has arrived yet must not decide what an
    /// undo does, and the user asked for the text.
    public void undo() {
        if (undoStack.isEmpty()) {
            return;
        }
        replay(undoStack.remove(undoStack.size() - 1), true);
    }

    /// Redoes the step most recently undone.
    public void redo() {
        if (redoStack.isEmpty()) {
            return;
        }
        replay(redoStack.remove(redoStack.size() - 1), false);
    }

    /// Takes `step` back. The flags and the step being recorded are put back afterwards, as a
    /// listener may undo or redo too while it hears of this one.
    private void replay(List<Edit> step, boolean undo) {
        boolean wasUndoing = undoing;
        boolean wasRedoing = redoing;
        List<Edit> outer = replayed;
        undoing = undo;
        redoing = !undo;
        replayed = null;
        try {
            replay(step);
        } finally {
            undoing = wasUndoing;
            redoing = wasRedoing;
            // when this replay took the outer one's step back, what a listener goes on to edit
            // belongs to the step that did: the other is in neither history any more
            if (outer == null || holds(undoStack, outer) || holds(redoStack, outer)) {
                replayed = outer;
            }
        }
    }

    /// Whether `step` itself, not one with equal edits, is in a history.
    private static boolean holds(List<List<Edit>> history, List<Edit> step) {
        for (List<Edit> s : history) {
            if (s == step) { //NOPMD CompareObjectsWithEquals - this step, not an equal one
                return true;
            }
        }
        return false;
    }

    /// The id under which what `id` named is in the document now, after undo and redo.
    private OpId latest(OpId id) {
        OpId now = id;
        while (superseded.containsKey(now)) {
            now = superseded.get(now);
        }
        return now;
    }

    private void replay(List<Edit> step) {
        beginGroupInternal();
        try {
            for (int i = step.size() - 1; i >= 0; i--) {
                Edit e = step.get(i);
                OpId ref = e.ref;
                if (e.kind == Op.DELETE) {
                    // an element whose deletion was undone is back under a new id
                    ref = latest(ref);
                    SharedObject o = holder(e.target, true);
                    if (o instanceof SharedSequence) {
                        Rga.Node n = ((SharedSequence) o).rga.node(ref);
                        if (n == null || n.deleted) {
                            continue;
                        }
                    }
                }
                if (e.expect != null) {
                    SharedObject o = holder(e.target, false);
                    OpId want = latest(e.expect);
                    if (!(o instanceof SharedMap) || !want.equals(((SharedMap) o).stampOf(e.key))) {
                        continue;
                    }
                }
                Op done = issue(e.target, e.kind, ref, e.key, e.value);
                if (e.kind == Op.INSERT) {
                    // puts back the element `ref` names, which older steps know by that id
                    superseded.put(e.ref, done.getId());
                } else if (e.restores != null) {
                    // a remote write in between gets a stamp nobody maps, so it still blocks
                    superseded.put(e.restores, done.getId());
                }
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
        // the oldest steps go now, so a lowered limit bounds what is already remembered
        while (undoStack.size() > undoLimit) {
            undoStack.remove(0);
        }
    }

    /// Forgets every undo and redo step, for example after loading a document.
    public void clearHistory() {
        undoStack.clear();
        redoStack.clear();
        superseded.clear();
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
        Map<Long, Op> held = pending.get(op.getId().getReplica());
        if (held != null && held.remove(Long.valueOf(op.getSeq())) != null) {
            // sent again, and applied from here: the copy that waited is no longer pending
            pendingCount--;
            if (held.isEmpty()) {
                pending.remove(op.getId().getReplica());
            }
        }
        // restored rather than cleared: a listener may call receive while it handles a remote
        // change, and the outer change is still remote when that returns
        boolean wasRemote = remote;
        remote = true;
        try {
            integrate(op);
            drainPending();
        } finally {
            remote = wasRemote;
            if (!batch) {
                flushRun();
            }
            deliver();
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
                deliver();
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
        if (objects.get(op.getTarget()) == null) {
            return false;
        }
        SharedObject o = holderFor(op, false);
        if (o == null) {
            // nothing of this shape yet: a sequence operation that names an element waits for it
            return !sequenceOp(op) || op.getRef() == null;
        }
        return !o.accepts(op) || o.canApply(op);
    }

    private static boolean sequenceOp(Op op) {
        return op.getKind() == Op.INSERT || op.getKind() == Op.DELETE && op.getRef() != null;
    }

    private static boolean mapOp(Op op) {
        return op.getKind() == Op.SET && op.getKey() != null;
    }

    /// The object holding `name`'s state of one shape: the exposed object when it
    /// has that shape, otherwise the one kept aside, or null.
    private SharedObject holder(String name, boolean sequence) {
        SharedObject o = objects.get(name);
        if (o == null || (o instanceof SharedSequence) == sequence) {
            return o;
        }
        return aside.get(name);
    }

    /// The object an operation applies to: the exposed object when it takes the
    /// operation, otherwise the one kept aside for its shape, made on demand when
    /// `make` is true. Null when the name has no object or nothing takes it.
    private SharedObject holderFor(Op op, boolean make) {
        String name = op.getTarget();
        SharedObject o = objects.get(name);
        if (o == null || o.accepts(op)) {
            return o;
        }
        boolean sequence = sequenceOp(op);
        if (!sequence && !mapOp(op)) {
            return null;
        }
        SharedObject h = holder(name, sequence);
        if (h == null && make) {
            h = sequence ? (SharedObject) new SharedList(this, name) : new SharedMap(this, name);
            aside.put(name, h);
        }
        return h;
    }

    /// Makes `o` the exposed object for `name` in place of `old`. Listeners hear
    /// what becomes visible, so `o` is published first: a listener that looks the
    /// name up finds the object it was handed. An old object of the other shape
    /// is kept aside, and whatever was aside of `o`'s shape is absorbed.
    private void replace(String name, SharedObject old, SharedObject o) {
        objects.put(name, o);
        if (old == null) {
            return;
        }
        if ((old instanceof SharedSequence) == (o instanceof SharedSequence)) {
            o.absorb(old);
            return;
        }
        SharedObject kept = aside.put(name, old);
        if (kept != null) {
            o.absorb(kept);
        }
    }

    private void drainPending() {
        boolean progress = true;
        while (progress && pendingCount > 0) {
            progress = false;
            // a copy: a replica's map is removed once it is empty
            for (String r : new ArrayList<String>(pending.keySet())) {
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
        for (Long seq : covered) {
            waiting.remove(seq);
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
        SharedObject o = holderFor(op, true);
        if (o != null && o.accepts(op)) {
            o.apply(op);
        }
    }

    /// Two replicas may create one name as different kinds at the same time.
    /// The `CREATE` with the smaller id wins on every replica; when it arrives
    /// after the loser, the winning kind absorbs the loser's state. Text and list
    /// absorb each other; state of the other shape (sequence or map) is kept
    /// aside rather than dropped, because a third, still smaller `CREATE` of
    /// that shape may arrive later and must end with every operation of it.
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
        if (old != null && old.kind().equals(o.kind())) {
            // the same kind: the object the application holds stays, only its creator changes
            return;
        }
        // Absorbing the loser's state equals replaying its operations here,
        // and also covers state that arrived in a snapshot with no log.
        replace(name, old, o);
    }

    // ---- sync

    /// The first line of every snapshot; the number is the format version.
    private static final String SNAPSHOT_HEADER = "collab-snapshot 1";

    /// The whole state of this document as text, tombstones included.
    ///
    /// The first line is `collab-snapshot 1`. Then a `v` line carries the
    /// version vector, a `c` line the Lamport clock, and every object an `o`
    /// line (name, kind, the id of the operation that created it) followed by
    /// its state: an `n` line per sequence node in integration order (id,
    /// origin, value, `1` when deleted), or an `e` line per map entry (key,
    /// stamp, value, `~` when removed). State of the other shape that a losing
    /// kind left under the same name follows as lines of its own tag. Fields are tab separated and escaped as in `OpCodec`, so the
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
        deliver();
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
        // the clock is not implied by the retained ids: a DELETE's id is kept nowhere else,
        // and a replica reloaded under its own id must not issue that id again
        sb.append("c\t").append(clock).append('\n');
        List<String> names = new ArrayList<String>(objects.keySet());
        Collections.sort(names);
        for (String name : names) {
            SharedObject o = objects.get(name);
            sb.append("o\t");
            OpCodec.field(sb, name);
            sb.append('\t').append(o.kind()).append('\t').append(creators.get(name).toString()).append('\n');
            o.writeState(sb);
            SharedObject h = aside.get(name);
            if (h != null) {
                h.writeState(sb);
            }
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
            String target = null;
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
                    } else if ("c".equals(tag) && f.size() == 2) {
                        long c = Long.parseLong(f.get(1));
                        // held to the bound every id is held to: a clock past it would make each
                        // later local edit issue an id that peers refuse
                        if (c < 0 || c > OpId.MAX_COUNTER) {
                            throw new IllegalArgumentException("Clock out of range: " + c);
                        }
                        if (c > clock) {
                            clock = c;
                        }
                    } else if ("o".equals(tag) && f.size() == 4) {
                        target = f.get(1);
                        adopt(target, f.get(2), observe(OpId.parse(f.get(3))));
                    } else if ("n".equals(tag) && f.size() == 5) {
                        OpId id = observe(OpId.parse(f.get(1)));
                        OpId origin = f.get(2) == null ? null : OpId.parse(f.get(2));
                        // by tag, not by the exposed kind: a node of a kind that lost here goes aside
                        SharedObject h = target == null ? null : holderFor(new Op(id, 1, target, Op.INSERT, origin, null, f.get(3)), true);
                        if (h instanceof SharedSequence) {
                            ((SharedSequence) h).mergeNode(id, origin, f.get(3), "1".equals(f.get(4)));
                        }
                    } else if ("e".equals(tag) && f.size() == 4) {
                        OpId stamp = observe(OpId.parse(f.get(2)));
                        SharedObject h = target == null || f.get(1) == null ? null : holderFor(new Op(stamp, 1, target, Op.SET, null, f.get(1), f.get(3)), true);
                        if (h instanceof SharedMap) {
                            ((SharedMap) h).mergeEntry(f.get(1), stamp, f.get(3));
                        }
                    } else if (tag == null || tag.length() == 1 && "vcone".indexOf(tag.charAt(0)) >= 0) {
                        // a known tag with the wrong shape is a corrupt snapshot
                        throw new IllegalArgumentException("Bad snapshot line: " + snapshot.substring(start, end));
                    }
                    // any other tag is skipped, not refused: a line a later version adds
                    // must not stop an older reader from loading the rest of the snapshot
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
            deliver();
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
        replace(name, local, o);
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
        if (!isExposed(o)) {
            return;
        }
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
        changes.add(new Change(Op.INSERT, o, index, null, null, value, remote));
    }

    void fireDeleted(SharedObject o, int index, String value) {
        if (!isExposed(o)) {
            return;
        }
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
        changes.add(new Change(Op.DELETE, o, index, null, null, value, remote));
    }

    void fireEntryChanged(SharedMap m, String key, String oldValue, String newValue) {
        if (!isExposed(m)) {
            return;
        }
        flushRun();
        changes.add(new Change(Op.SET, m, 0, key, oldValue, newValue, remote));
    }

    // State kept aside is invisible, so its changes are not reported.
    private boolean isExposed(SharedObject o) {
        return objects.get(o.getName()) == o; //NOPMD CompareObjectsWithEquals - the exposed object itself, not an equal one
    }

    private void startRun(SharedText t, boolean insert, int index, String value) {
        runObject = t;
        runInsert = insert;
        runIndex = index;
        runRemote = remote;
        run.setLength(0);
        run.append(value);
    }

    /// Ends the text change being gathered, if any. Consecutive characters typed, pasted,
    /// deleted or received together reach listeners as one run.
    private void flushRun() {
        if (runObject == null) {
            return;
        }
        changes.add(new Change(runInsert ? Op.INSERT : Op.DELETE, runObject, runIndex, null, null,
                run.toString(), runRemote));
        runObject = null;
        run.setLength(0);
    }

    /// Tells the listeners what changed. A call from inside a listener returns at once: the
    /// one already running goes on until nothing is left, so a listener that edits the
    /// document does not have its own change overtake the one the next listener is due.
    ///
    /// Nothing is told while a group is open, an undo or redo included: a listener that edits
    /// would be answering a text that the rest of the group goes on to change.
    private void deliver() {
        if (delivering || groupDepth > 0) {
            return;
        }
        delivering = true;
        try {
            while (!changes.isEmpty()) {
                Change c = changes.removeFirst();
                if (objects.get(c.object.getName()) != c.object) { //NOPMD CompareObjectsWithEquals - the same object
                    // replaced by one of another kind since: a listener that looks the name up
                    // would find that one, which reports its own content
                    continue;
                }
                for (CollabListener l : new ArrayList<CollabListener>(listeners)) {
                    if (c.kind == Op.INSERT) {
                        l.inserted(c.object, c.index, c.value, c.remote);
                    } else if (c.kind == Op.DELETE) {
                        l.deleted(c.object, c.index, c.value, c.remote);
                    } else {
                        l.entryChanged((SharedMap) c.object, c.key, c.oldValue, c.value, c.remote);
                    }
                }
            }
        } finally {
            delivering = false;
        }
    }

    /// One change waiting to be reported: an `Op` kind and what the listener's method takes.
    private static final class Change {
        final int kind;
        final SharedObject object;
        final int index;
        final String key;
        final String oldValue;
        final String value;
        final boolean remote;

        Change(int kind, SharedObject object, int index, String key, String oldValue, String value,
                boolean remote) {
            this.kind = kind;
            this.object = object;
            this.index = index;
            this.key = key;
            this.oldValue = oldValue;
            this.value = value;
            this.remote = remote;
        }
    }
}
