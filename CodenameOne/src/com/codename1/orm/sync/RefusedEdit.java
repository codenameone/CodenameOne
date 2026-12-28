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

import com.codename1.impl.orm.sync.SyncStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/// A transaction of this device the server did not accept.
///
/// Its changes are still shown on the device. Until it is settled with
/// [EntitySync#retry(RefusedEdit)] or [EntitySync#discard(RefusedEdit)], every later
/// transaction waits behind it that changes one of its rows or refers to a row it
/// creates, and so does what builds on those in the same way. All the rest goes on.
public final class RefusedEdit {
    private final SyncStore.Tx tx;

    RefusedEdit(SyncStore.Tx tx) {
        this.tx = tx;
    }

    long id() {
        return tx.id;
    }

    /// Why, in the words of the server's rules; or in English when the edit never
    /// got to them: it is too large to be sent, or the server failed at it.
    public String getReason() {
        return tx.reason;
    }

    /// When the change was made on the device.
    public Date getTime() {
        return new Date(tx.created);
    }

    /// The rows it changed. Those of an entity this version of the app no longer
    /// has are left out, so the list can be empty after an update.
    public List<EditedRow> getRows() {
        List<EditedRow> rows = new ArrayList<EditedRow>();
        for (SyncStore.Edit edit : tx.edits) {
            if (edit.model != null) {
                rows.add(new EditedRow(edit));
            }
        }
        return Collections.unmodifiableList(rows);
    }
}
