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

/// An ordered list of string values that several replicas edit at once: the
/// slides of a deck, the rows of a sheet, the layers of a drawing.
///
/// Elements are inserted and removed, never changed in place. A value that has
/// properties of its own is usually the name of a `SharedMap` that holds them,
/// so two people editing the same slide change different entries rather than
/// racing to replace one element.
@com.codename1.impl.SharedWithBackend
public final class SharedList extends SharedSequence {
    SharedList(CollabDocument document, String name) {
        super(document, name);
    }

    @Override
    String kind() {
        return "list";
    }

    /// Inserts one value.
    ///
    /// #### Parameters
    ///
    /// - `index`: the index to insert at, 0 to `size()`
    ///
    /// - `value`: the value; never null
    public void insert(int index, String value) {
        if (value == null) {
            throw new IllegalArgumentException("value is null");
        }
        List<String> values = new ArrayList<String>(1);
        values.add(value);
        insertValues(index, values);
    }

    /// Appends one value.
    ///
    /// #### Parameters
    ///
    /// - `value`: the value; never null
    public void add(String value) {
        insert(size(), value);
    }

    /// Moves an element, as one undoable step. Concurrent moves of the same
    /// element can leave a copy at each destination; callers that care
    /// deduplicate by value.
    ///
    /// #### Parameters
    ///
    /// - `from`: the element's index
    ///
    /// - `to`: its index once moved
    public void move(int from, int to) {
        if (from == to) {
            return;
        }
        String value = get(from);
        // checked before anything is removed: once the element is gone the move cannot be
        // refused without leaving the list one element short
        if (to < 0 || to >= size()) {
            throw new IndexOutOfBoundsException("Index " + to + ", size " + size());
        }
        CollabDocument doc = getDocument();
        doc.beginGroupInternal();
        try {
            // cn1-rule: RemovesThenRefuses - both places were checked above, before anything is taken out
            remove(from, 1);
            insert(to, value);
        } finally {
            doc.endGroupInternal();
        }
    }

    /// The value at an index.
    ///
    /// #### Parameters
    ///
    /// - `index`: the index
    ///
    /// #### Returns
    ///
    /// the value
    public String get(int index) {
        return rga.at(index).value;
    }

    /// A copy of the visible values in order.
    ///
    /// #### Returns
    ///
    /// the values
    public List<String> toList() {
        List<String> out = new ArrayList<String>(size());
        for (Rga.Node n = rga.first(); n != null; n = n.next) {
            if (n.shown()) {
                out.add(n.value);
            }
        }
        return out;
    }
}
