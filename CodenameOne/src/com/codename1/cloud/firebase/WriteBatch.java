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

/// A group of writes applied atomically by [Firestore#commit(WriteBatch)].
///
/// Paths are relative to the database root, such as `cities/SF`.
public final class WriteBatch {
    private final List<Object[]> ops = new ArrayList<Object[]>();

    /// Replaces or creates a document.
    ///
    /// #### Parameters
    ///
    /// - `path`: the document path
    ///
    /// - `data`: the full contents
    ///
    /// #### Returns
    ///
    /// this batch
    public WriteBatch set(String path, Map<String, Object> data) {
        ops.add(new Object[]{"set", path, data});
        return this;
    }

    /// Updates only the given fields of an existing document.
    ///
    /// #### Parameters
    ///
    /// - `path`: the document path
    ///
    /// - `data`: the fields to change
    ///
    /// #### Returns
    ///
    /// this batch
    public WriteBatch update(String path, Map<String, Object> data) {
        ops.add(new Object[]{"update", path, data});
        return this;
    }

    /// Deletes a document.
    ///
    /// #### Parameters
    ///
    /// - `path`: the document path
    ///
    /// #### Returns
    ///
    /// this batch
    public WriteBatch delete(String path) {
        ops.add(new Object[]{"delete", path, null});
        return this;
    }

    /// #### Returns
    ///
    /// the number of queued writes
    public int size() {
        return ops.size();
    }

    List<Object> toWrites(String documentsRoot) {
        List<Object> writes = new ArrayList<Object>();
        for (int i = 0; i < ops.size(); i++) {
            Object[] op = ops.get(i);
            String name = documentsRoot + "/" + op[1];
            Map<String, Object> w = new LinkedHashMap<String, Object>();
            if ("delete".equals(op[0])) {
                w.put("delete", name);
            } else {
                Map data = (Map) op[2];
                Map<String, Object> doc = new LinkedHashMap<String, Object>();
                doc.put("name", name);
                doc.put("fields", FirestoreValues.encodeFields(data));
                w.put("update", doc);
                if ("update".equals(op[0])) {
                    List<Object> paths = new ArrayList<Object>();
                    Iterator it = data.keySet().iterator();
                    while (it.hasNext()) {
                        paths.add(Firestore.quoteFieldPath(String.valueOf(it.next())));
                    }
                    Map<String, Object> mask = new LinkedHashMap<String, Object>();
                    mask.put("fieldPaths", paths);
                    w.put("updateMask", mask);
                    Map<String, Object> pre = new LinkedHashMap<String, Object>();
                    pre.put("exists", Boolean.TRUE);
                    w.put("currentDocument", pre);
                }
            }
            writes.add(w);
        }
        return writes;
    }
}
