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
/// The scopes of an entity with a `@TenantId` are its tenant's own, so `catalog`
/// is another one in each tenant and names need not contain it. A synced entity
/// without one belongs to no tenant: its rows go to whoever reads the scope, in
/// every tenant.
///
/// Read from the session passed in; do not write to it, and do not lock rows
/// with it, since it may have no transaction of its own. It sees what the
/// transaction at hand has written, when there is one. For
/// [#scopesOf(Object, Session)] and [#dependentsOf(Object, Session)] it can see
/// the rows of every tenant when a write is recorded.
///
/// A user may by default write whatever is in a scope they read, so a scope that
/// everybody reads is one that everybody can change and delete. Override
/// [#refuse(SyncWrite, Session)] for rows that only some may write:
///
/// ```java
/// @Override
/// public String refuse(SyncWrite write, Session session) {
///     Object row = write.isDelete() ? write.getBefore() : write.getAfter();
///     return row instanceof Product ? "Only the office changes the catalog."
///             : super.refuse(write, session);
/// }
/// ```
public abstract class SyncRules {
    /// The scopes `user` reads. Asked on every sync, so taking a scope away
    /// removes its rows from the user's devices.
    public abstract Collection<String> scopesFor(String user, Session session);

    /// The scopes a row belongs to. An empty answer keeps the row on the server.
    /// Asked each time the row is written; when a scope is gone from the answer the
    /// row is removed from the devices that had it through that scope.
    ///
    /// It is also asked when a row is read for a device or referred to by one, and
    /// about a row as a device would like it to be, which may never be stored. That
    /// one has its to-one relationships, but no collections. So answer from the
    /// row and the session, and change nothing.
    ///
    /// Rows that are stored already stay in their scopes when a new release
    /// answers differently. Call [SyncServer#touchAll(com.codename1.backend.orm.EntityManager, Class)] once for those.
    public abstract Collection<String> scopesOf(Object row, Session session);

    /// The rows whose own scopes follow from `row`, asked each time `row` is
    /// written or deleted: the checklist of a job, when the job is given to
    /// somebody else. When it changed it is asked twice, for the row as it is and
    /// as it was, so that rows it no longer points to are looked at as well. The
    /// row as it was has its to-one relationships, null for one that is gone, and
    /// no collections.
    public Collection<?> dependentsOf(Object row, Session session) {
        return Collections.emptyList();
    }

    /// Why a write is not allowed, in words the user can read, or null to allow
    /// it. By default a user may write, and delete, what is in a scope they read,
    /// before and after the change.
    ///
    /// It is also asked for a write that turns out to change nothing. The reason
    /// reaches a user who reads the row, or did until it left their scopes. Anybody
    /// else is told that they have no access to it, whatever the answer here.
    ///
    /// An edit that makes a row refer to another `@Synced` one is refused before
    /// this is asked when the user does not read that one. Of one that is not
    /// `@Synced` nobody has said who may know it, so there it is for the rules to
    /// allow the reference, and a user can find out by trying whether an
    /// identifier exists. Give such an entity identifiers that say nothing.
    public String refuse(SyncWrite write, Session session) {
        return write.isInUserScope() ? null : "You no longer have access to this item.";
    }

    /// Called after each commit that changed something in `scopes`, on the thread
    /// that committed. Its transaction is over, and what is done here is not part
    /// of it. Devices ask by themselves from time to time; a push or
    /// WebSocket message sent from here makes them ask at once. Do nothing slow.
    /// `TenantContext.get()` is the tenant the transaction ran under, if any.
    public void changed(Collection<String> scopes) {
        // Nobody is told unless the application does.
    }

    /// Called when a device has sent the last part of a file, so that its content
    /// can be read with [SyncFiles#read(String)]. The rows that refer to it came
    /// before it, and `rows` are those, read just now and detached. It runs on
    /// the thread of the request: hand slow work to another.
    ///
    /// It can be called again for a file that was here already, when another row
    /// comes to refer to it or an answer was lost on its way. When it throws, that
    /// is logged, and it is not called again for this.
    public void fileArrived(String user, String reference, Collection<?> rows) {
        // Nothing to do unless the application wants to know.
    }

    /// Whether the device's value is stored when the server's value of `field`
    /// changed as well. `entityDefault` is what the entity's
    /// `@Synced(conflict)` says. The write is the one the device asked for, and
    /// [#refuse(SyncWrite, Session)] is asked afterwards about what is left of it.
    /// A reference to a row whose identifier has several columns is one value, and
    /// it is asked once for it, with the first of the columns that are sent as
    /// `field`. When the device's value refers to a row that is gone, or that the
    /// user does not read, the server's stays and this is not asked.
    ///
    /// For a delete [#refuse(SyncWrite, Session)] comes first. Then this is asked
    /// about each field that changed on the server, and the row is only deleted
    /// when the device wins them all.
    public boolean deviceWins(SyncWrite write, String field, boolean entityDefault, Session session) {
        return entityDefault;
    }
}
