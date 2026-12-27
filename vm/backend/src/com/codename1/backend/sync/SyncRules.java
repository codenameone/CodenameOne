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

import com.codename1.orm.session.Session;

import java.util.Collection;
import java.util.Collections;

/// Who gets which rows, and who may change them.
///
/// A scope is a name the application makes up for a set of rows that travel
/// together: `tech/42` for one technician's work, `catalog` for what everybody
/// reads. A row can be in several. Declare one bean that extends this class.
///
/// The session passed in is the one of the transaction at hand. Read from it;
/// do not write to it.
public abstract class SyncRules {
    /// The scopes `user` reads. Asked on every sync, so taking a scope away
    /// removes its rows from the user's devices.
    public abstract Collection<String> scopesFor(String user, Session session);

    /// The scopes a stored row belongs to. An empty answer keeps the row on the
    /// server. Asked each time the row is written; when a scope is gone from the
    /// answer the row is removed from the devices that had it through that scope.
    public abstract Collection<String> scopesOf(Object row, Session session);

    /// The rows whose own scopes follow from `row`, asked each time `row` is
    /// written: the checklist of a job, when the job is given to somebody else.
    public Collection<?> dependentsOf(Object row, Session session) {
        return Collections.emptyList();
    }

    /// Why a write is not allowed, in words the user can read, or null to allow
    /// it. By default a user may write what is in a scope they read, before and
    /// after the change.
    public String refuse(SyncWrite write, Session session) {
        return write.isInUserScope() ? null : "You no longer have access to this item.";
    }

    /// Called after each commit that changed something in `scopes`, on the thread
    /// that committed. Devices ask by themselves from time to time; a push or
    /// WebSocket message sent from here makes them ask at once. Do nothing slow.
    public void changed(Collection<String> scopes) {
        // Nobody is told unless the application does.
    }

    /// Called when a device has sent the last part of a file, so that its content
    /// can be read with [SyncFiles#read(String)]. The rows that refer to it came
    /// before it. It runs on the thread of the request: hand slow work to another.
    ///
    /// It can be called again for a file that was here already, when another row
    /// comes to refer to it or an answer was lost on its way.
    public void fileArrived(String user, String reference) {
        // Nothing to do unless the application wants to know.
    }

    /// Whether the device's value is stored when the server's value of `field`
    /// changed as well. `entityDefault` is what the entity's
    /// `@Synced(conflict)` says.
    public boolean deviceWins(SyncWrite write, String field, boolean entityDefault) {
        return entityDefault;
    }
}
