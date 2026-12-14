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

/// A support chat for apps: users talk to an AI assistant and to people on
/// the provider's team, in the style of an in-app help desk.
///
/// [SupportChat] shows it. With a server URL in its [SupportConfig] the
/// conversation lives on a Codename One backend running
/// `com.codename1.backend.messaging.support.SupportHandler`, so agents answer it from
/// an admin app using [SupportInbox], and the backend
/// can run its own assistant over its own knowledge base. Without a server the
/// chat is AI only and runs on the device: [SupportBot] answers from a
/// [com.codename1.ai.rag.KnowledgeBase] with the operating system's model when there is
/// one, or with any `com.codename1.ai.LlmClient`, and can call the app's own
/// [SupportTool]s.
package com.codename1.messaging.support;
