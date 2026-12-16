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

/// Something a [MessagingAccount] reports as it happens. Delivered on the EDT.
public final class MessagingEvent {
    /// What happened.
    public enum Type {
        /// A new message: [#getMessage()] and [#getConversation()].
        MESSAGE_RECEIVED,

        /// A message changed (delivered, read, edited, reacted to): [#getMessage()].
        MESSAGE_UPDATED,

        /// A message was removed: [#getMessage()].
        MESSAGE_DELETED,

        /// A conversation appeared or changed (title, unread count, members): [#getConversation()].
        CONVERSATION_UPDATED,

        /// Someone started or stopped typing: [#getConversation()], [#getParticipant()], [#isTyping()].
        TYPING,

        /// A participant's presence changed: [#getParticipant()].
        PRESENCE,

        /// The account connected, disconnected or failed: [#getState()], and
        /// [#getError()] on failure.
        CONNECTION
    }

    /// The account's connection state.
    public enum State {
        /// Not connected.
        DISCONNECTED,

        /// Connecting or signing in.
        CONNECTING,

        /// Connected and receiving.
        CONNECTED,

        /// The connection failed; [MessagingEvent#getError()] says why.
        FAILED
    }

    private final Type type;
    private final MessagingAccount account;
    private final Conversation conversation;
    private final ConversationMessage message;
    private final Participant participant;
    private final boolean typing;
    private final State state;
    private final Throwable error;

    MessagingEvent(Type type, MessagingAccount account, Conversation conversation,
            ConversationMessage message, Participant participant, boolean typing,
            State state, Throwable error) {
        this.type = type;
        this.account = account;
        this.conversation = conversation;
        this.message = message;
        this.participant = participant;
        this.typing = typing;
        this.state = state;
        this.error = error;
    }

    /// What happened.
    ///
    /// #### Returns
    ///
    /// the type
    public Type getType() {
        return type;
    }

    /// The account that reported it.
    ///
    /// #### Returns
    ///
    /// the account
    public MessagingAccount getAccount() {
        return account;
    }

    /// The conversation concerned.
    ///
    /// #### Returns
    ///
    /// the conversation, or null
    public Conversation getConversation() {
        return conversation;
    }

    /// The message concerned.
    ///
    /// #### Returns
    ///
    /// the message, or null
    public ConversationMessage getMessage() {
        return message;
    }

    /// The participant concerned.
    ///
    /// #### Returns
    ///
    /// the participant, or null
    public Participant getParticipant() {
        return participant;
    }

    /// For [Type#TYPING]: whether the participant is typing now.
    ///
    /// #### Returns
    ///
    /// true while typing
    public boolean isTyping() {
        return typing;
    }

    /// For [Type#CONNECTION]: the new state.
    ///
    /// #### Returns
    ///
    /// the state, or null
    public State getState() {
        return state;
    }

    /// For a failed connection: the cause.
    ///
    /// #### Returns
    ///
    /// the error, or null
    public Throwable getError() {
        return error;
    }
}
