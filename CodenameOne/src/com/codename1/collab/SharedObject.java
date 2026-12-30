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

/// A named value inside a `CollabDocument` that every replica edits concurrently.
///
/// Subclasses hold the replicated state and expose ordinary editing methods; each
/// edit becomes an `Op` that the document records, hands to its listeners for
/// sending, and that the other replicas apply.
@com.codename1.impl.SharedWithBackend
public abstract class SharedObject {
    private final CollabDocument document;
    private final String name;

    SharedObject(CollabDocument document, String name) {
        this.document = document;
        this.name = name;
    }

    /// The document this object belongs to.
    ///
    /// #### Returns
    ///
    /// the document
    public CollabDocument getDocument() {
        return document;
    }

    /// The object's name, unique within its document.
    ///
    /// #### Returns
    ///
    /// the name
    public String getName() {
        return name;
    }

    /// The kind written into the object's `CREATE` operation.
    abstract String kind();

    /// True when this kind of object takes `op`'s kind of change at all. An
    /// operation it does not take was written against an object of the same name
    /// and another kind that lost a concurrent `CREATE`; it is recorded and has
    /// no effect.
    abstract boolean accepts(Op op);

    /// True when `op` can be applied now; false while something it refers to has
    /// not arrived yet.
    abstract boolean canApply(Op op);

    /// The edit that undoes `op`, computed before it is applied, or null when
    /// `op` would change nothing.
    abstract Edit inverse(Op op);

    /// Applies an operation that `canApply` accepted. Applying one twice is a
    /// no-op.
    abstract void apply(Op op);

    /// Appends this object's state lines to a snapshot, tombstones included.
    abstract void writeState(StringBuilder sb);

    /// Merges the state of another object that held the same name, as if this
    /// object had applied every operation that one applied. An object of an
    /// incompatible shape contributes nothing here; the document keeps such an
    /// object aside, so a later winner of its shape can still absorb it.
    abstract void absorb(SharedObject other);
}
