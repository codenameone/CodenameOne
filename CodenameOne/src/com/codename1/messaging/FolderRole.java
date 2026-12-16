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

/// The special purpose of a [Folder], so an app can find the inbox or the
/// sent folder whatever the server calls it.
public enum FolderRole {
    /// Where new mail arrives.
    INBOX,

    /// Copies of mail the user sent.
    SENT,

    /// Unsent drafts.
    DRAFTS,

    /// Deleted mail.
    TRASH,

    /// Mail the server classed as junk.
    SPAM,

    /// Mail filed away.
    ARCHIVE,

    /// A folder the user made, or a section of a chat service.
    OTHER
}
