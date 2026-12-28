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
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;

/// An edit of this device that met another change to the same thing.
///
/// It is settled already: one side was stored. The record is there so that
/// nobody's work disappears unseen. [EntitySync#dismiss(EditConflict)] agrees,
/// and [EntitySync#keepDevice(EditConflict)] stores this device's side after all.
///
/// Values have the types [EditedRow#getOldValue(String)] describes.
public final class EditConflict {
    /// What met.
    public enum Kind {
        /// Both sides changed one field.
        FIELD,
        /// The device changed a row the server had deleted. The row stayed deleted.
        ROW_DELETED,
        /// The device deleted a row the server had changed. The row stayed.
        ROW_CHANGED
    }

    private final SyncStore.Conflict conflict;

    EditConflict(SyncStore.Conflict conflict) {
        this.conflict = conflict;
    }

    SyncStore.Conflict conflict() {
        return conflict;
    }

    /// What met.
    public Kind getKind() {
        return "deleted".equals(conflict.kind) ? Kind.ROW_DELETED
                : "changed".equals(conflict.kind) ? Kind.ROW_CHANGED : Kind.FIELD;
    }

    /// The class of the row's entity.
    public Class<?> getEntity() {
        return conflict.model.type();
    }

    /// The identifier, as `Session.find` takes it.
    public Object getIdentifier() throws IOException {
        return SyncCodec.id(conflict.model, conflict.key);
    }

    /// The Java name of the field both sides changed, or null when a whole row
    /// was deleted.
    public String getField() {
        return conflict.field;
    }

    /// The value both sides started from.
    public Object getBaseValue() throws IOException {
        return value(conflict.field, conflict.base);
    }

    /// The value this device stored.
    public Object getDeviceValue() throws IOException {
        return value(conflict.field, conflict.device);
    }

    /// The value the server had when the device's arrived. Also null when the
    /// server did not send it: the user no longer reads the row, or the values of
    /// many conflicts at once were too long.
    public Object getServerValue() throws IOException {
        return value(conflict.field, conflict.server);
    }

    /// Whether the device's value is the one that was stored.
    public boolean isDeviceKept() {
        return conflict.deviceWon;
    }

    /// The fields of the deleted row this device had changed, or an empty list.
    public List<String> getRowFields() {
        return Collections.unmodifiableList(conflict.fields());
    }

    /// The value of any field of the deleted row, as this device had it.
    public Object getRowValue(String field) throws IOException {
        Map<String, String> row = conflict.row;
        return row == null ? null : value(field, row.get(field));
    }

    /// When the device learned of it.
    public Date getTime() {
        return new Date(conflict.found);
    }

    private Object value(String field, String text) throws IOException {
        return field == null || text == null ? null
                : SyncCodec.decode(conflict.model.attributes()[conflict.model.index(field)], text);
    }
}
