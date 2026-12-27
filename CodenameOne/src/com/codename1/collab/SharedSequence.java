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
import java.util.List;

/// The ordered, concurrently editable sequence shared by `SharedText` and
/// `SharedList`.
@com.codename1.impl.SharedWithBackend
public abstract class SharedSequence extends SharedObject {
    final Rga rga = new Rga();

    SharedSequence(CollabDocument document, String name) {
        super(document, name);
    }

    /// The number of visible elements.
    ///
    /// #### Returns
    ///
    /// the size
    public int size() {
        return rga.size();
    }

    /// The id of the visible element at `index`, which stays valid however the
    /// sequence changes around it. Editors use it as a stable anchor for a caret
    /// or a comment.
    ///
    /// #### Parameters
    ///
    /// - `index`: a visible index
    ///
    /// #### Returns
    ///
    /// the element's id
    public OpId idAt(int index) {
        return rga.at(index).id;
    }

    /// Where an anchor from `idAt` is now.
    ///
    /// #### Parameters
    ///
    /// - `id`: the anchor
    ///
    /// #### Returns
    ///
    /// its visible index; for a deleted element the index of the first visible
    /// element after it; -1 when the id is unknown
    public int indexOf(OpId id) {
        Rga.Node node = rga.node(id);
        return node == null ? -1 : rga.visibleIndexOf(node);
    }

    /// Inserts elements, one operation each, so that the first lands at `index`.
    final void insertValues(int index, List<String> values) {
        OpId origin = rga.originFor(index);
        CollabDocument doc = getDocument();
        doc.beginGroupInternal();
        try {
            for (String v : values) {
                origin = doc.issue(getName(), Op.INSERT, origin, null, v).getId();
            }
        } finally {
            doc.endGroupInternal();
        }
    }

    /// Removes `count` visible elements starting at `index`.
    ///
    /// #### Parameters
    ///
    /// - `index`: the first element to remove
    ///
    /// - `count`: how many to remove
    public void remove(int index, int count) {
        if (count <= 0) {
            return;
        }
        // count is compared with what is left after index rather than added to it, so a huge
        // count cannot overflow into a negative end that passes the check
        if (index < 0 || index > rga.size() || count > rga.size() - index) {
            throw new IndexOutOfBoundsException("Range " + index + "+" + count + ", size " + rga.size());
        }
        List<OpId> ids = new ArrayList<OpId>(count);
        for (int i = 0; i < count; i++) {
            ids.add(rga.at(index + i).id);
        }
        CollabDocument doc = getDocument();
        doc.beginGroupInternal();
        try {
            for (OpId id : ids) {
                doc.issue(getName(), Op.DELETE, id, null, null);
            }
        } finally {
            doc.endGroupInternal();
        }
    }

    /// True when an element with this value is kept in the sequence but never
    /// shown; see `SharedText`.
    boolean hides(String value) {
        return false;
    }

    @Override
    boolean accepts(Op op) {
        return op.getKind() == Op.INSERT || op.getKind() == Op.DELETE && op.getRef() != null;
    }

    @Override
    boolean canApply(Op op) {
        if (op.getKind() == Op.INSERT) {
            return rga.has(op.getRef());
        }
        if (op.getKind() == Op.DELETE) {
            return op.getRef() != null && rga.has(op.getRef());
        }
        return false;
    }

    @Override
    Edit inverse(Op op) {
        if (op.getKind() == Op.INSERT) {
            return new Edit(getName(), Op.DELETE, op.getId(), null, null);
        }
        Rga.Node node = rga.node(op.getRef());
        if (node == null || node.deleted) {
            return null;
        }
        return new Edit(getName(), Op.INSERT, node.id, null, node.value);
    }

    @Override
    void apply(Op op) {
        CollabDocument doc = getDocument();
        if (op.getKind() == Op.INSERT) {
            int at = rga.integrate(op.getId(), op.getRef(), op.getValue(), hides(op.getValue()));
            if (at >= 0) {
                doc.fireInserted(this, at, op.getValue());
            }
        } else if (op.getKind() == Op.DELETE) {
            Rga.Node node = rga.node(op.getRef());
            int at = rga.delete(op.getRef());
            if (at >= 0) {
                doc.fireDeleted(this, at, node.value);
            }
        }
    }

    @Override
    void writeState(StringBuilder sb) {
        for (Rga.Node n = rga.first(); n != null; n = n.next) {
            sb.append("n\t").append(n.id.toString()).append('\t');
            OpCodec.field(sb, n.origin == null ? null : n.origin.toString());
            sb.append('\t');
            OpCodec.field(sb, n.value);
            sb.append('\t').append(n.deleted ? '1' : '0').append('\n');
        }
    }

    @Override
    void absorb(SharedObject other) {
        if (!(other instanceof SharedSequence)) {
            return;
        }
        for (Rga.Node n = ((SharedSequence) other).rga.first(); n != null; n = n.next) {
            mergeNode(n.id, n.origin, n.value, n.deleted);
        }
    }

    /// Merges one node of a snapshot. Nodes arrive in integration order, so the
    /// origin is always known by then; integrating them in that order gives the
    /// same sequence as replaying their operations, whatever is already here.
    void mergeNode(OpId id, OpId origin, String value, boolean deleted) {
        Rga.Node n = rga.node(id);
        CollabDocument doc = getDocument();
        if (n == null) {
            if (!rga.has(origin)) {
                throw new IllegalArgumentException("Snapshot node " + id + " follows unknown node " + origin);
            }
            int at = rga.integrate(id, origin, value, hides(value));
            if (deleted) {
                rga.delete(id);
            } else if (at >= 0) {
                doc.fireInserted(this, at, value);
            }
        } else if (deleted && !n.deleted) {
            int at = rga.delete(id);
            if (at >= 0) {
                doc.fireDeleted(this, at, n.value);
            }
        }
    }
}
