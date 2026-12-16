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

import com.codename1.mail.ReceivedMessage;

import java.util.List;

/// A message as a mailbox list shows it: uid, flags, size and the headers, with
/// no body. [ImapStore#fetchMessage(String)] reads the whole message.
@com.codename1.impl.SharedWithBackend
public final class MessageSummary {
    private final String uid;
    private final List<String> flags;
    private final long size;
    private final String internalDate;
    private final ReceivedMessage headers;

    MessageSummary(String uid, List<String> flags, long size, String internalDate,
            ReceivedMessage headers) {
        this.uid = uid;
        this.flags = flags;
        this.size = size;
        this.internalDate = internalDate;
        this.headers = headers;
    }

    /// The uid, unique in the mailbox for its UIDVALIDITY.
    ///
    /// #### Returns
    ///
    /// the uid
    public String getUid() {
        return uid;
    }

    /// The flags, such as `\Seen`, `\Flagged` or `\Answered`.
    ///
    /// #### Returns
    ///
    /// the flags, unmodifiable
    public List<String> getFlags() {
        return flags;
    }

    /// Whether the message carries `flag`, compared without case.
    ///
    /// #### Parameters
    ///
    /// - `flag`: such as `\Seen`
    ///
    /// #### Returns
    ///
    /// true when set
    public boolean hasFlag(String flag) {
        for (String f : flags) {
            if (f.equalsIgnoreCase(flag)) {
                return true;
            }
        }
        return false;
    }

    /// Whether the message was read.
    ///
    /// #### Returns
    ///
    /// true for `\Seen`
    public boolean isSeen() {
        return hasFlag("\\Seen");
    }

    /// The size of the whole message in bytes.
    ///
    /// #### Returns
    ///
    /// the size, or -1 when the server sent none
    public long getSize() {
        return size;
    }

    /// When the server received the message, as the server wrote it
    /// (`17-Jul-1996 02:44:25 -0700`).
    ///
    /// #### Returns
    ///
    /// the date, or null
    public String getInternalDate() {
        return internalDate;
    }

    /// The headers: sender, recipients, subject, date, message id, and the
    /// `In-Reply-To` and `References` that threads are built from. The message
    /// has no text, HTML or attachments.
    ///
    /// #### Returns
    ///
    /// the headers
    public ReceivedMessage getHeaders() {
        return headers;
    }
}
