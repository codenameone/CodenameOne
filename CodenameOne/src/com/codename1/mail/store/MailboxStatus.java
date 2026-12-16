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
package com.codename1.mail.store;

/// What opening a mailbox reported: how many messages it holds and the values
/// a local cache keys on.
///
/// A cache must be dropped when [#getUidValidity()] changes: the server has
/// renumbered the mailbox, and the uids it holds name other messages.
@com.codename1.impl.SharedWithBackend
public final class MailboxStatus {
    private final String name;
    private final int exists;
    private final long uidValidity;
    private final long uidNext;

    MailboxStatus(String name, int exists, long uidValidity, long uidNext) {
        this.name = name;
        this.exists = exists;
        this.uidValidity = uidValidity;
        this.uidNext = uidNext;
    }

    /// The mailbox name.
    ///
    /// #### Returns
    ///
    /// the name
    public String getName() {
        return name;
    }

    /// The number of messages.
    ///
    /// #### Returns
    ///
    /// the count
    public int getExists() {
        return exists;
    }

    /// The UIDVALIDITY value.
    ///
    /// #### Returns
    ///
    /// the value, or 0 when the server sent none
    public long getUidValidity() {
        return uidValidity;
    }

    /// The uid the next message will get.
    ///
    /// #### Returns
    ///
    /// the value, or 0 when the server sent none
    public long getUidNext() {
        return uidNext;
    }
}
