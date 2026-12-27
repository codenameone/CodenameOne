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

import java.util.HashMap;
import java.util.Map;

/// A replicated growable array: the sequence under `SharedText` and `SharedList`.
///
/// Every element remembers the element it was inserted after (its origin).
/// Concurrent inserts after the same origin are ordered by id, larger first, and
/// an insert skips past every element with a larger id than its own. Because an
/// element is always created with an id larger than everything its replica had
/// seen, that one rule places it identically on every replica. Deleted elements
/// stay as tombstones so later inserts can still name them as an origin.
///
/// The elements form one linked list, cut into blocks of at most `MAX_BLOCK`
/// that know how many visible elements they hold. Finding the element at an
/// index, or the index of an element, walks blocks and then one block, not the
/// whole sequence.
@com.codename1.impl.SharedWithBackend
final class Rga {
    static final int MAX_BLOCK = 128;

    static final class Node {
        final OpId id;
        /// The node this one was inserted after when it was created, or null
        /// for the start of the sequence. Snapshots carry it so a merge can
        /// integrate the node exactly as replaying its operation would.
        final OpId origin;
        final String value;
        /// Never visible in this sequence, whether deleted or not: a list element
        /// that a winning text cannot show as one character. It stays in place so
        /// operations naming it still apply, and `deleted` keeps its real state
        /// for snapshots and for a list that may take the name over later.
        final boolean hidden;
        boolean deleted;
        Node next;
        Block block;

        Node(OpId id, OpId origin, String value, boolean hidden, Block block) {
            this.id = id;
            this.origin = origin;
            this.value = value;
            this.hidden = hidden;
            this.block = block;
        }

        boolean shown() {
            return !deleted && !hidden;
        }
    }

    static final class Block {
        Node first;
        int count;
        int visible;
        Block next;
    }

    private final Node head = new Node(null, null, null, false, null);
    private final Map<OpId, Node> index = new HashMap<OpId, Node>();
    private Block firstBlock;
    private int visible;

    boolean has(OpId id) {
        return id == null || index.containsKey(id);
    }

    Node node(OpId id) {
        return index.get(id);
    }

    int size() {
        return visible;
    }

    /// Inserts an element and answers its visible index, or -1 when it was
    /// already there or is hidden.
    int integrate(OpId id, OpId origin, String value, boolean hidden) {
        if (index.containsKey(id)) {
            return -1;
        }
        Node left = origin == null ? head : index.get(origin);
        Node n = left.next;
        while (n != null && n.id.compareTo(id) > 0) {
            left = n;
            n = n.next;
        }
        Block b;
        if (left == head) { //NOPMD CompareObjectsWithEquals - the sentinel, by identity
            if (firstBlock == null) {
                firstBlock = new Block();
            }
            b = firstBlock;
        } else {
            b = left.block;
        }
        Node node = new Node(id, origin, value, hidden, b);
        if (left == head) { //NOPMD CompareObjectsWithEquals - the sentinel, by identity
            b.first = node;
        }
        node.next = n;
        left.next = node;
        index.put(id, node);
        b.count++;
        int at = -1;
        if (!hidden) {
            b.visible++;
            visible++;
            at = visibleIndexOf(node);
        }
        if (b.count > MAX_BLOCK) {
            split(b);
        }
        return at;
    }

    private static void split(Block b) {
        int keep = b.count / 2;
        Node n = b.first;
        int vis = 0;
        for (int i = 0; i < keep; i++) {
            if (n.shown()) {
                vis++;
            }
            n = n.next;
        }
        Block tail = new Block();
        tail.first = n;
        tail.count = b.count - keep;
        tail.visible = b.visible - vis;
        tail.next = b.next;
        for (int i = 0; i < tail.count; i++) {
            n.block = tail;
            n = n.next;
        }
        b.next = tail;
        b.count = keep;
        b.visible = vis;
    }

    /// Tombstones an element and answers the visible index it had, or -1 when
    /// it was already deleted or is hidden.
    int delete(OpId id) {
        Node node = index.get(id);
        if (node == null || node.deleted) {
            return -1;
        }
        if (node.hidden) {
            node.deleted = true;
            return -1;
        }
        int at = visibleIndexOf(node);
        node.deleted = true;
        node.block.visible--;
        visible--;
        return at;
    }

    /// The visible index of `target`; for a tombstone, the index of the first
    /// visible element after it.
    int visibleIndexOf(Node target) {
        int i = 0;
        for (Block b = firstBlock; b != target.block; b = b.next) { //NOPMD CompareObjectsWithEquals - list walk by identity
            i += b.visible;
        }
        for (Node n = target.block.first; n != target; n = n.next) { //NOPMD CompareObjectsWithEquals - list walk by identity
            if (n.shown()) {
                i++;
            }
        }
        return i;
    }

    /// The visible element at `i`.
    Node at(int i) {
        if (i < 0 || i >= visible) {
            throw new IndexOutOfBoundsException("Index " + i + ", size " + visible);
        }
        Block b = firstBlock;
        int k = i;
        while (k >= b.visible) {
            k -= b.visible;
            b = b.next;
        }
        Node n = b.first;
        while (true) {
            if (n.shown()) {
                if (k == 0) {
                    return n;
                }
                k--;
            }
            n = n.next;
        }
    }

    /// The id a new element at visible index `i` must name as its origin.
    OpId originFor(int i) {
        if (i < 0 || i > visible) {
            throw new IndexOutOfBoundsException("Index " + i + ", size " + visible);
        }
        return i == 0 ? null : at(i - 1).id;
    }

    Node first() {
        return head.next;
    }
}
