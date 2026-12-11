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
package com.codename1.messaging;

/// A mail folder (an IMAP mailbox) or a section of a chat service.
public final class Folder {
    private final String id;
    private final String name;
    private final FolderRole role;
    private int unreadCount;

    /// Creates a folder.
    ///
    /// #### Parameters
    ///
    /// - `id`: the service's name for it (the full IMAP mailbox name)
    ///
    /// - `name`: the name to show
    ///
    /// - `role`: its special purpose, or null for [FolderRole#OTHER]
    public Folder(String id, String name, FolderRole role) {
        if (id == null) {
            throw new IllegalArgumentException("id is required");
        }
        this.id = id;
        this.name = name == null ? id : name;
        this.role = role == null ? FolderRole.OTHER : role;
    }

    /// The service's name for the folder.
    ///
    /// #### Returns
    ///
    /// the id, never null
    public String getId() {
        return id;
    }

    /// The name to show.
    ///
    /// #### Returns
    ///
    /// the name, never null
    public String getName() {
        return name;
    }

    /// The folder's special purpose.
    ///
    /// #### Returns
    ///
    /// the role, never null
    public FolderRole getRole() {
        return role;
    }

    /// How many unread messages the folder holds, where known.
    ///
    /// #### Returns
    ///
    /// the count
    public int getUnreadCount() {
        return unreadCount;
    }

    /// Sets the unread count.
    ///
    /// #### Parameters
    ///
    /// - `unreadCount`: the count
    public void setUnreadCount(int unreadCount) {
        this.unreadCount = unreadCount;
    }

    @Override
    public String toString() {
        return name;
    }
}
