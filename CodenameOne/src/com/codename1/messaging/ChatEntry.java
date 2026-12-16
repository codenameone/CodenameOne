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

import java.util.List;

/// One item of a conversation as a chat view shows it: a chat message, an
/// email, a channel post, an AI turn.
///
/// `com.codename1.components.ChatView` renders anything that implements it.
/// [ConversationMessage] is the implementation messaging accounts produce, and
/// `com.codename1.ai.ChatMessage` implements it too, so an AI conversation and
/// a human one go through the same view.
public interface ChatEntry {
    /// The service's id for this entry, used to update or remove it later.
    ///
    /// #### Returns
    ///
    /// the id, or null for an entry the service never named (an AI turn)
    String getId();

    /// Who wrote it.
    ///
    /// #### Returns
    ///
    /// the sender, or null when there is none to show
    Participant getSender();

    /// Which way it travelled.
    ///
    /// #### Returns
    ///
    /// the direction, never null
    Direction getDirection();

    /// The plain text of the entry: the chat message, or the readable body of
    /// an email.
    ///
    /// #### Returns
    ///
    /// the text, never null
    String getText();

    /// The files the entry carries.
    ///
    /// #### Returns
    ///
    /// the attachments, never null
    List<Attachment> getAttachments();

    /// When it was sent, in milliseconds since the epoch.
    ///
    /// #### Returns
    ///
    /// the time, or 0 when unknown
    long getTimestamp();

    /// How far an outgoing entry has got. Incoming entries answer [DeliveryStatus#SENT].
    ///
    /// #### Returns
    ///
    /// the status, never null
    DeliveryStatus getStatus();

    /// The id of the entry this one answers, for a quoted reply.
    ///
    /// #### Returns
    ///
    /// an entry id, or null
    String getReplyToId();

    /// The emoji reactions on this entry.
    ///
    /// #### Returns
    ///
    /// the reactions, never null
    List<Reaction> getReactions();

    /// True if the entry was changed after it was sent.
    ///
    /// #### Returns
    ///
    /// whether it was edited
    boolean isEdited();
}
