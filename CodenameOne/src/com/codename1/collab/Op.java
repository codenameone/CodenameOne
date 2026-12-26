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

/// One change to a shared object, in the form every replica exchanges.
///
/// An operation is immutable and self-describing: it names the object it changes,
/// what kind of change it is, and everything needed to apply it on a replica that
/// has never seen the replica that made it. Applying the same operation twice is a
/// no-op, so a sync can resend freely.
@com.codename1.impl.SharedWithBackend
public final class Op {
    /// Inserts `value` into a sequence after the element `ref` (null for the start).
    public static final int INSERT = 1;
    /// Deletes the sequence element `ref`.
    public static final int DELETE = 2;
    /// Sets the map entry `key` to `value` (null removes it).
    public static final int SET = 3;
    /// Creates the object `target` of the kind named by `value`.
    public static final int CREATE = 4;

    private final OpId id;
    private final long seq;
    private final String target;
    private final int kind;
    private final OpId ref;
    private final String key;
    private final String value;

    /// Creates an operation. Applications receive operations from
    /// `CollabDocument` and the network rather than building them.
    ///
    /// #### Parameters
    ///
    /// - `id`: the operation's own id
    ///
    /// - `seq`: the operation's position among its replica's operations, 1 for
    ///   the first; consecutive with no gaps
    ///
    /// - `target`: the name of the shared object it changes
    ///
    /// - `kind`: `INSERT`, `DELETE`, `SET` or `CREATE`
    ///
    /// - `ref`: the element an insert follows or a delete removes, or null
    ///
    /// - `key`: the map key a set writes, or null
    ///
    /// - `value`: the inserted or written value, or null
    public Op(OpId id, long seq, String target, int kind, OpId ref, String key, String value) {
        if (id == null || target == null) {
            throw new IllegalArgumentException("id and target are required");
        }
        if (kind < INSERT || kind > CREATE) {
            throw new IllegalArgumentException("Unknown operation kind " + kind);
        }
        if (seq < 1) {
            throw new IllegalArgumentException("seq must be 1 or more");
        }
        this.id = id;
        this.seq = seq;
        this.target = target;
        this.kind = kind;
        this.ref = ref;
        this.key = key;
        this.value = value;
    }

    /// The operation's id.
    ///
    /// #### Returns
    ///
    /// the id
    public OpId getId() {
        return id;
    }

    /// The operation's position among the operations its replica made: 1, 2, 3
    /// and so on with no gaps. A replica applies another replica's operations in
    /// this order, which is what lets a version vector say exactly what it has.
    ///
    /// #### Returns
    ///
    /// the sequence number
    public long getSeq() {
        return seq;
    }

    /// The name of the shared object the operation changes.
    ///
    /// #### Returns
    ///
    /// the object name
    public String getTarget() {
        return target;
    }

    /// What kind of change this is.
    ///
    /// #### Returns
    ///
    /// one of `INSERT`, `DELETE`, `SET`, `CREATE`
    public int getKind() {
        return kind;
    }

    /// The element an insert follows or a delete removes.
    ///
    /// #### Returns
    ///
    /// the element id, or null
    public OpId getRef() {
        return ref;
    }

    /// The key a set writes.
    ///
    /// #### Returns
    ///
    /// the key, or null
    public String getKey() {
        return key;
    }

    /// The inserted or written value.
    ///
    /// #### Returns
    ///
    /// the value, or null
    public String getValue() {
        return value;
    }
}
