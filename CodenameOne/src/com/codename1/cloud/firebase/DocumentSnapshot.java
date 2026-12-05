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

import java.util.Map;

/// An immutable copy of one Firestore document as the server returned it.
public final class DocumentSnapshot {
    private final String name;
    private final Map<String, Object> data;
    private final String updateTime;
    private final String createTime;

    /// Creates a snapshot.
    ///
    /// #### Parameters
    ///
    /// - `name`: the full resource name
    ///
    /// - `data`: the decoded fields, or null when the document does not exist
    ///
    /// - `createTime`: the server create time, may be null
    ///
    /// - `updateTime`: the server update time, may be null
    public DocumentSnapshot(String name, Map<String, Object> data, String createTime, String updateTime) {
        this.name = name;
        this.data = data;
        this.createTime = createTime;
        this.updateTime = updateTime;
    }

    /// Builds a snapshot from a REST `Document` object.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the parsed JSON document
    ///
    /// #### Returns
    ///
    /// the snapshot
    public static DocumentSnapshot fromJson(Map doc) {
        Object n = doc.get("name");
        Object c = doc.get("createTime");
        Object u = doc.get("updateTime");
        return new DocumentSnapshot(n == null ? null : String.valueOf(n),
                FirestoreValues.decodeFields(doc.get("fields")),
                c == null ? null : String.valueOf(c), u == null ? null : String.valueOf(u));
    }

    /// #### Returns
    ///
    /// true when the document exists
    public boolean exists() {
        return data != null;
    }

    /// #### Returns
    ///
    /// the full resource name
    public String getName() {
        return name;
    }

    /// #### Returns
    ///
    /// the last path segment, the document ID
    public String getId() {
        if (name == null) {
            return null;
        }
        return name.substring(name.lastIndexOf('/') + 1);
    }

    /// #### Returns
    ///
    /// the path relative to the database root, such as `cities/SF`
    public String getPath() {
        return name == null ? null : new DocumentReference(name).getPath();
    }

    /// #### Returns
    ///
    /// the decoded fields, or null when the document does not exist
    public Map<String, Object> getData() {
        return data;
    }

    /// Reads one top-level field.
    ///
    /// #### Parameters
    ///
    /// - `field`: the field name
    ///
    /// #### Returns
    ///
    /// the value, or null
    public Object get(String field) {
        return data == null ? null : data.get(field);
    }

    /// #### Returns
    ///
    /// the RFC 3339 update time, or null
    public String getUpdateTime() {
        return updateTime;
    }

    /// #### Returns
    ///
    /// the RFC 3339 create time, or null
    public String getCreateTime() {
        return createTime;
    }

    @Override
    public String toString() {
        return name + " " + data;
    }
}
