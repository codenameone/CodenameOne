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
package com.codename1.impl.orm;

import java.io.IOException;
import java.util.List;

/// Told what a session wrote to `@Synced` entities while the transaction is
/// still open, so that what it records commits or rolls back with the rows.
/// A [CommitObserver] is told of entities instead, and only afterwards.
///
/// Internal ORM runtime; not an application API.
/// @hidden
@com.codename1.impl.SharedWithBackend
public interface RowObserver {
    /// The session flushed everything and commits next. After a
    /// failure here the transaction can only be rolled back, which is up to whoever
    /// began it. Statements go through the session's own
    /// connection; the session itself must not be written to. What it answers is
    /// handed to [#committed(Object)].
    ///
    /// @param session the session about to commit
    /// @param changes the writes in the order they were made; a row written
    ///        twice is there twice
    /// @return a note for [#committed(Object)], or null
    /// @throws IOException when the changes cannot be recorded
    Object beforeCommit(SessionImpl session, List<RowChange> changes) throws IOException;

    /// Called once the session has committed, with what [#beforeCommit]
    /// answered. It must not throw: the rows are stored whatever it does.
    ///
    /// A session that joined a transaction commits nothing by itself: this is then
    /// called while that transaction is open and can still be rolled back. An
    /// observer that announces what was stored has to ask the connection for the
    /// end of the transaction, and answer null to have nothing to do here.
    void committed(Object note);
}
