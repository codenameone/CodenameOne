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
/// A built-in support desk: live chat between an app's users or a website's
/// visitors, an AI assistant and the support team, in the spirit of Crisp or
/// Intercom.
///
/// [SupportService] holds the logic and [SupportHandler] serves it over HTTP to
/// the app's `com.codename1.messaging.support.SupportChat`, the agents'
/// `com.codename1.messaging.support.SupportInbox`, an embeddable web widget and a web
/// inbox. [SupportAi] answers first, grounded in a knowledge base and behind a
/// prompt-injection guard, and hands the conversation to people when it cannot
/// help or is asked to. [MailAndPushNotifier] tells visitors and agents when a
/// reply waits for them, and transcripts go out by email. Conversations live in
/// a [SupportStore]; [InMemorySupportStore] is built in.
///
/// Server code: this package is not available in the app.
package com.codename1.backend.messaging.support;
