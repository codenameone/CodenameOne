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

import java.util.List;

/// Told what [EntitySync] does. Every method is called on the EDT.
public interface EntitySyncListener {
    /// Rows of these entity classes were written with what the server sent, or by
    /// settling a refused edit or a conflict.
    /// A session that already loaded such a row still holds its old values:
    /// read again with a new session, or after `Session.clear()`.
    void rowsChanged(List<Class<?>> entities);

    /// The number of pending, refused or conflicting edits changed, a sync began,
    /// finished or failed, or a file arrived, was sent or was refused. Ask the [EntitySync] for the details.
    void statusChanged(EntitySync sync);
}
