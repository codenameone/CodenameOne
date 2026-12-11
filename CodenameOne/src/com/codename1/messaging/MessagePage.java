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

import java.util.Collections;
import java.util.List;

/// One page of a conversation's history, oldest first, with the cursor that
/// fetches the page before it.
public final class MessagePage {
    private final List<ConversationMessage> messages;
    private final String olderCursor;

    /// Creates a page.
    ///
    /// #### Parameters
    ///
    /// - `messages`: the messages, oldest first
    ///
    /// - `olderCursor`: pass to [MessagingAccount#loadMessages(Conversation, String, int)]
    /// for the page before this one; null when this is the start of the history
    public MessagePage(List<ConversationMessage> messages, String olderCursor) {
        this.messages = messages == null ? Collections.<ConversationMessage>emptyList()
                : Collections.unmodifiableList(messages);
        this.olderCursor = olderCursor;
    }

    /// The messages, oldest first.
    ///
    /// #### Returns
    ///
    /// the messages, never null
    public List<ConversationMessage> getMessages() {
        return messages;
    }

    /// The cursor for the previous page.
    ///
    /// #### Returns
    ///
    /// a cursor, or null at the start of the history
    public String getOlderCursor() {
        return olderCursor;
    }

    /// True if there is older history to load.
    ///
    /// #### Returns
    ///
    /// whether [#getOlderCursor()] is set
    public boolean hasOlder() {
        return olderCursor != null;
    }
}
