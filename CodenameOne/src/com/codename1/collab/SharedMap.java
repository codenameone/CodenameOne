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
import java.util.List;
import java.util.Map;

/// String keys to string values, concurrently edited: the last write wins.
///
/// "Last" is the larger operation id, so every replica picks the same winner
/// without a clock that the replicas agree on. Formatting, cell contents and
/// object properties live in maps.
@com.codename1.impl.SharedWithBackend
public final class SharedMap extends SharedObject {
    private static final class Entry {
        final OpId stamp;
        final String value;

        Entry(OpId stamp, String value) {
            this.stamp = stamp;
            this.value = value;
        }
    }

    private final Map<String, Entry> entries = new HashMap<String, Entry>();

    SharedMap(CollabDocument document, String name) {
        super(document, name);
    }

    @Override
    String kind() {
        return "map";
    }

    /// Writes an entry.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key; never null
    ///
    /// - `value`: the value, or null to remove the entry
    public void put(String key, String value) {
        if (key == null) {
            throw new IllegalArgumentException("key is null");
        }
        String current = get(key);
        if (current == null ? value == null : current.equals(value)) {
            return;
        }
        getDocument().issue(getName(), Op.SET, null, key, value);
    }

    /// Removes an entry.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key
    public void remove(String key) {
        put(key, null);
    }

    /// Reads an entry.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key
    ///
    /// #### Returns
    ///
    /// the value, or null when there is none
    public String get(String key) {
        Entry e = entries.get(key);
        return e == null ? null : e.value;
    }

    /// The keys that have a value, in no particular order.
    ///
    /// #### Returns
    ///
    /// a copy of the keys
    public List<String> keys() {
        List<String> out = new ArrayList<String>(entries.size());
        for (Map.Entry<String, Entry> e : entries.entrySet()) {
            if (e.getValue().value != null) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    /// The id of the operation that wrote the entry's current value, or null.
    OpId stampOf(String key) {
        Entry e = entries.get(key);
        return e == null ? null : e.stamp;
    }

    @Override
    boolean accepts(Op op) {
        return op.getKind() == Op.SET && op.getKey() != null;
    }

    @Override
    boolean canApply(Op op) {
        return op.getKind() == Op.SET && op.getKey() != null;
    }

    @Override
    Edit inverse(Op op) {
        return new Edit(getName(), Op.SET, null, op.getKey(), get(op.getKey()), op.getId(), stampOf(op.getKey()));
    }

    @Override
    void apply(Op op) {
        Entry current = entries.get(op.getKey());
        if (current != null && current.stamp.compareTo(op.getId()) >= 0) {
            return;
        }
        String old = current == null ? null : current.value;
        entries.put(op.getKey(), new Entry(op.getId(), op.getValue()));
        boolean same = old == null ? op.getValue() == null : old.equals(op.getValue());
        if (!same) {
            getDocument().fireEntryChanged(this, op.getKey(), old, op.getValue());
        }
    }

    @Override
    void writeState(StringBuilder sb) {
        List<String> names = new ArrayList<String>(entries.keySet());
        Collections.sort(names);
        for (String k : names) {
            Entry e = entries.get(k);
            sb.append("e\t");
            OpCodec.field(sb, k);
            sb.append('\t').append(e.stamp.toString()).append('\t');
            OpCodec.field(sb, e.value);
            sb.append('\n');
        }
    }

    @Override
    void absorb(SharedObject other) {
        if (!(other instanceof SharedMap)) {
            return;
        }
        for (Map.Entry<String, Entry> e : ((SharedMap) other).entries.entrySet()) {
            mergeEntry(e.getKey(), e.getValue().stamp, e.getValue().value);
        }
    }

    /// Merges one entry of a snapshot: the later stamp wins, as it does for a
    /// `SET` operation. A removed key keeps its stamp, so an older write that
    /// arrives afterwards still loses to the removal.
    void mergeEntry(String key, OpId stamp, String value) {
        apply(new Op(stamp, 1, getName(), Op.SET, null, key, value));
    }
}
