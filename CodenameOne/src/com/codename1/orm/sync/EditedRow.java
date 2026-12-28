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
package com.codename1.orm.sync;

import com.codename1.impl.orm.sync.SyncCodec;
import com.codename1.impl.orm.sync.SyncStore;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/// What one transaction did to one row.
public final class EditedRow {
    private final SyncStore.Edit edit;

    EditedRow(SyncStore.Edit edit) {
        this.edit = edit;
    }

    /// The class of the row's entity.
    public Class<?> getEntity() {
        return edit.model.type();
    }

    /// The identifier, as `Session.find` takes it.
    public Object getIdentifier() throws IOException {
        return SyncCodec.id(edit.model, edit.key);
    }

    /// Whether the transaction created the row.
    public boolean isInsert() {
        return edit.was == null;
    }

    /// Whether the transaction deleted the row.
    public boolean isDelete() {
        return edit.now == null;
    }

    /// The Java names of the fields that were changed; for a row that was
    /// created or deleted, of all its fields.
    public List<String> getFields() {
        return edit.fields();
    }

    /// The value of a field before the change; null for a created row, and for a
    /// field that is not one of [#getFields()], whatever the row has there. Numbers
    /// come as `Long` or `Double`, a boolean as 0 or 1, a `Date` as milliseconds,
    /// an enum as its name, bytes as `byte[]`, and anything else as the database
    /// has it: a `LocalDate` as the days since 1970, a `@Temporal` field as text in
    /// the ISO format, and a field with a converter as what that makes of it.
    public Object getOldValue(String field) throws IOException {
        return value(edit.was, field);
    }

    /// The value the change gave a field; null for a deleted row, and for a field
    /// that is not one of [#getFields()]. See [#getOldValue(String)] for the types.
    public Object getNewValue(String field) throws IOException {
        return value(edit.now, field);
    }

    private Object value(Map<String, String> row, String field) throws IOException {
        // The edit can have the rest of the row with it, see [#getOldValue(String)].
        return row == null || row.get(field) == null || !edit.fields().contains(field) ? null
                : SyncCodec.decode(edit.model.attributes()[edit.model.index(field)], row.get(field));
    }
}
