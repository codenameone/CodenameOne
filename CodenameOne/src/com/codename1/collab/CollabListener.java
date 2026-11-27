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

/// Hears what happens to a `CollabDocument`. Extend `CollabAdapter` to implement
/// only the callbacks you need.
///
/// Every callback runs on the thread that made or applied the change, which is
/// the EDT in a Codename One application.
@com.codename1.impl.SharedWithBackend
public interface CollabListener {
    /// A local edit produced an operation that the other replicas need. A sync
    /// transport sends it.
    ///
    /// #### Parameters
    ///
    /// - `op`: the operation
    void localOperation(Op op);

    /// Text was inserted into a `SharedText`, or one element into a
    /// `SharedList`. Characters inserted together arrive as one run.
    ///
    /// #### Parameters
    ///
    /// - `object`: the sequence
    ///
    /// - `index`: the index of the first inserted character or the element
    ///
    /// - `value`: the inserted text or element
    ///
    /// - `remote`: true when the edit came from another replica
    void inserted(SharedObject object, int index, String value, boolean remote);

    /// Text was removed from a `SharedText`, or one element from a `SharedList`.
    /// Characters removed together arrive as one run.
    ///
    /// #### Parameters
    ///
    /// - `object`: the sequence
    ///
    /// - `index`: the index the first removed character or the element had
    ///
    /// - `value`: the removed text or element
    ///
    /// - `remote`: true when the edit came from another replica
    void deleted(SharedObject object, int index, String value, boolean remote);

    /// A `SharedMap` entry changed.
    ///
    /// #### Parameters
    ///
    /// - `map`: the map
    ///
    /// - `key`: the entry
    ///
    /// - `oldValue`: the previous value, or null
    ///
    /// - `newValue`: the new value, or null when the entry was removed
    ///
    /// - `remote`: true when the edit came from another replica
    void entryChanged(SharedMap map, String key, String oldValue, String newValue, boolean remote);
}
