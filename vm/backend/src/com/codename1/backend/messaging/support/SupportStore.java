/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.messaging.support;

import java.util.List;

/// Where a [SupportService] keeps conversations and messages.
///
/// [InMemorySupportStore] is built in. A store over the application's
/// database implements this interface; every method may be called from any
/// request thread, so an implementation is thread safe.
public interface SupportStore {
    /// Saves a new or changed conversation.
    void save(SupportConversation conversation);

    /// A conversation by id, or null.
    SupportConversation get(String id);

    /// Conversations, most recently updated first.
    ///
    /// #### Parameters
    ///
    /// - `status`: only this status, or null for all
    ///
    /// - `limit`: at most this many
    List<SupportConversation> list(SupportConversation.Status status, int limit);

    /// Appends a message, assigning its id. One appended to a conversation whose account was
    /// erased ([SupportService#forgetAccount]) is kept without its text, payload and visitor's
    /// name, and returned that way: whether it was is read in the same transaction that writes
    /// the message, holding the conversation's row, so an erasure sees the message or the
    /// message sees the erasure.
    ///
    /// #### Returns
    ///
    /// the stored message, with its id
    ///
    /// #### Parameters
    ///
    /// - `payload`: the message's structured content as JSON, or null; see
    ///   [SupportMessage#getPayload()]
    SupportMessage append(String conversationId, SupportMessage.Author author, String authorName,
            String text, String payload, long timestamp);

    /// Saves a change to a stored message, with the same regard for an erased conversation
    /// as [#append].
    void update(SupportMessage message);

    /// How many messages a conversation holds.
    int count(String conversationId);

    /// A conversation's messages with an id above `afterId`, oldest first.
    List<SupportMessage> messages(String conversationId, long afterId);

    /// A visitor's conversations, most recently updated first.
    List<SupportConversation> byVisitor(String visitorId, int limit);

    /// Keeps an attached file.
    void saveFile(SupportFile file);

    /// An attached file by id, or null.
    SupportFile file(String id);

    /// Removes an attached file, when the visitor or agent who sent it
    /// deletes the message; nothing happens for an unknown id.
    void deleteFile(String id);

    /// Removes every file attached to a conversation, when the account it belongs to is erased:
    /// also one no message names any more.
    void deleteFiles(String conversationId);

    /// The ids of conversations with a message whose text contains `query`,
    /// ignoring ASCII case, most recent message first; what the inbox search
    /// reads beyond names, addresses and tags.
    List<String> searchMessages(String query, int limit);

    /// Messages in any conversation with an id above `afterId`, oldest first;
    /// what the agents' live stream reads.
    List<SupportMessage> messagesAfter(long afterId, int limit);

    /// The id of the newest message of any conversation, 0 when there is none.
    long lastMessageId();

    /// Records when the visitor last looked at a conversation, touching
    /// nothing else: a stream holds its conversation for minutes, and saving
    /// that copy whole would undo what agents changed meanwhile.
    void setVisitorSeen(String conversationId, long timestamp);

    /// How many files a conversation holds.
    int fileCount(String conversationId);

    /// A team setting or a per-address flag (an unsubscribe), or null when
    /// none is stored. Keys are at most 200 characters.
    String setting(String key);

    /// Stores a setting; null removes it. Every instance behind a load
    /// balancer reads the same value, and it survives a restart.
    void setSetting(String key, String value);

    /// Changes a setting from what it is now to what `update` answers for it
    /// (null removes it), as one step: two instances updating the same
    /// setting at once each see the other's change. Answers the new value.
    String updateSetting(String key, SettingUpdate update);

    /// A change to one setting, given its current value (null when unset).
    interface SettingUpdate {
        /// The new value, or null to remove the setting.
        String apply(String current);
    }
}
