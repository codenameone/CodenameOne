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
package com.codename1.backend.sync;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

/// One row a device asks the server to write, as [SyncRules] see it.
public final class SyncWrite {
    private final String user;
    private final Object before;
    private final Object after;
    private final List<String> changed;
    private final Collection<String> userScopes;
    private final Collection<String> scopesBefore;
    private final Collection<String> scopesAfter;

    SyncWrite(String user, Object before, Object after, List<String> changed, Collection<String> userScopes,
              Collection<String> scopesBefore, Collection<String> scopesAfter) {
        this.user = user;
        this.before = before;
        this.after = after;
        this.changed = changed;
        this.userScopes = userScopes;
        this.scopesBefore = scopesBefore;
        this.scopesAfter = scopesAfter;
    }

    /// The signed-in user the device sent the write for.
    public String getUser() {
        return user;
    }

    /// A copy of the row as the server has it, without its relationships; null
    /// when the device creates it.
    public Object getBefore() {
        return before;
    }

    /// The row as it will be stored, or null when the device deletes it.
    public Object getAfter() {
        return after;
    }

    /// Whether the device creates the row.
    public boolean isInsert() {
        return before == null;
    }

    /// Whether the device deletes the row.
    public boolean isDelete() {
        return after == null;
    }

    /// The Java names of the fields that change. Empty for a delete.
    public List<String> getChangedFields() {
        return Collections.unmodifiableList(changed);
    }

    /// Whether every field that changes is one of `fields`. False for a delete,
    /// which takes the whole row, so rules that allow edits to some fields do
    /// not allow deleting as well.
    public boolean changesOnly(String... fields) {
        if (after == null) {
            return false;
        }
        for (String field : changed) {
            boolean found = false;
            for (String allowed : fields) {
                found |= allowed.equals(field);
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    /// Whether the user reads a scope the row is in, both as it was and as it
    /// will be.
    public boolean isInUserScope() {
        return (before == null || shares(scopesBefore)) && (after == null || shares(scopesAfter));
    }

    private boolean shares(Collection<String> scopes) {
        for (String scope : scopes) {
            if (userScopes.contains(scope)) {
                return true;
            }
        }
        return false;
    }
}
