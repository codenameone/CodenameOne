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
package com.codename1.cloud.firebase;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The state of a listened document or query, with the changes since the
/// previous delivery.
public final class QuerySnapshot {
    private final List<DocumentSnapshot> documents;
    private final List<DocumentSnapshot> added;
    private final List<DocumentSnapshot> modified;
    private final List<DocumentSnapshot> removed;
    private final boolean fromPolling;

    QuerySnapshot(List<DocumentSnapshot> documents, List<DocumentSnapshot> added,
                  List<DocumentSnapshot> modified, List<DocumentSnapshot> removed, boolean fromPolling) {
        this.documents = documents;
        this.added = added;
        this.modified = modified;
        this.removed = removed;
        this.fromPolling = fromPolling;
    }

    /// Compares two states. Documents are matched by name and a document
    /// counts as modified when its update time differs.
    ///
    /// #### Parameters
    ///
    /// - `previous`: the last delivered documents by name, may be empty
    ///
    /// - `current`: the new documents in result order
    ///
    /// - `fromPolling`: true when the state came from polling
    ///
    /// #### Returns
    ///
    /// the snapshot with its changes
    public static QuerySnapshot diff(Map<String, DocumentSnapshot> previous, List<DocumentSnapshot> current,
                                     boolean fromPolling) {
        List<DocumentSnapshot> added = new ArrayList<DocumentSnapshot>();
        List<DocumentSnapshot> modified = new ArrayList<DocumentSnapshot>();
        List<DocumentSnapshot> removed = new ArrayList<DocumentSnapshot>();
        Map<String, DocumentSnapshot> seen = new LinkedHashMap<String, DocumentSnapshot>();
        for (int i = 0; i < current.size(); i++) {
            DocumentSnapshot d = current.get(i);
            seen.put(d.getName(), d);
            DocumentSnapshot old = previous.get(d.getName());
            if (old == null) {
                added.add(d);
            } else if (!same(old.getUpdateTime(), d.getUpdateTime())) {
                modified.add(d);
            }
        }
        Iterator<Map.Entry<String, DocumentSnapshot>> it = previous.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, DocumentSnapshot> e = it.next();
            if (!seen.containsKey(e.getKey())) {
                removed.add(e.getValue());
            }
        }
        return new QuerySnapshot(new ArrayList<DocumentSnapshot>(current), added, modified, removed, fromPolling);
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /// #### Returns
    ///
    /// true when nothing was added, modified or removed
    public boolean hasNoChanges() {
        return added.isEmpty() && modified.isEmpty() && removed.isEmpty();
    }

    /// #### Returns
    ///
    /// every document in the current state
    public List<DocumentSnapshot> getDocuments() {
        return documents;
    }

    /// #### Returns
    ///
    /// documents new since the previous delivery
    public List<DocumentSnapshot> getAdded() {
        return added;
    }

    /// #### Returns
    ///
    /// documents whose update time changed
    public List<DocumentSnapshot> getModified() {
        return modified;
    }

    /// #### Returns
    ///
    /// documents that left the result
    public List<DocumentSnapshot> getRemoved() {
        return removed;
    }

    /// #### Returns
    ///
    /// true when this state came from the polling fallback, not the live channel
    public boolean isFromPolling() {
        return fromPolling;
    }
}
