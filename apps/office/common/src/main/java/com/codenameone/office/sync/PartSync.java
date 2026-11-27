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
package com.codenameone.office.sync;

/// Mirrors one part's editing model into a `CollabDocument` and back.
///
/// Every shared object a part uses is named under the part's id, so a file's parts never
/// collide. A sync applies to its model whatever the collaborative document changes that
/// it did not issue itself: a collaborator's edit, and also this replica's own undo,
/// which `CollabDocument.undo` performs as new operations.
public interface PartSync {
    /// Writes the model's current content into the shared objects. Called once, when the
    /// file first becomes collaborative; the operations it issues are the file's seed.
    void seed();

    /// Replaces the model's content with the shared objects', after a collaborative file
    /// is opened: the operation log, not the part's stored snapshot, is what everyone
    /// agrees on.
    void load();

    /// Stops mirroring.
    void detach();
}
