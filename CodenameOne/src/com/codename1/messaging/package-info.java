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
/// Messaging: one API for mail, chat services and AI conversations, plus the
/// platform mail composer.
///
/// #### Accounts and conversations
///
/// A `MessagingAccount` is one signed-in account on a service. Every service
/// is driven through the same asynchronous calls -- `connect`,
/// `listConversations`, `loadMessages`, `send`, `markRead`, `react`, `edit`,
/// `delete` -- and reports what arrives as `MessagingEvent`s on the EDT.
/// `getCapabilities()` says which optional features the service has.
///
/// The model is service neutral: a `Conversation` (direct chat, group,
/// channel, mail thread or AI session) holds `Participant`s and
/// `ConversationMessage`s; outgoing content is a `Draft`; files are
/// `Attachment`s. `ChatEntry` is what `com.codename1.components.ChatView`
/// renders, and both `ConversationMessage` and `com.codename1.ai.ChatMessage`
/// implement it. `com.codename1.components.MessagingBinding` wires a chat view
/// to a conversation of any account, and `com.codename1.ai.LlmAccount` makes
/// an AI model one more account.
///
/// #### The platform mail composer
///
/// Send e-mail messages through underlying platforms e-mail clients or thru the Codename One cloud.
///
/// You can send messages and include attachments by using the platform native email client like this:
///
/// ```java
/// Message m = new Message("Body of message");
/// m.getAttachments().put(textAttachmentUri, "text/plain");
/// m.getAttachments().put(imageAttachmentUri, "image/png");
/// Display.getInstance().sendMessage(new String[] {"someone@gmail.com"}, "Subject of message", m);
/// ```
///
/// The following code demonstrates sending an email via the Codename One cloud, notice that this is a pro
/// specific feature:
///
/// ```java
/// Message m = new Message("Check out Codename One");
/// m.setMimeType(Message.MIME_HTML);
///
/// // notice that we provide a plain text alternative as well in the send method
/// boolean success = m.sendMessageViaCloudSync("Codename One", "destination@domain.com", "Name Of User", "Message Subject",
///                             "Check out Codename One at https://www.codenameone.com/");
/// ```
package com.codename1.messaging;
