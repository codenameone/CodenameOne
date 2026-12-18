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

/// Tells people that a support conversation needs them.
///
/// [SupportService] calls it when the visitor is not looking at the
/// conversation and someone replied, and when a conversation is waiting for an
/// agent. [MailAndPushNotifier] sends email and push notifications; implement
/// this interface for another channel (Slack, SMS).
public interface SupportNotifier {
    /// A reply reached a visitor who is not looking.
    void notifyVisitor(SupportConversation conversation, SupportMessage message);

    /// A conversation is waiting for an agent.
    void notifyAgents(SupportConversation conversation, SupportMessage message);
}
