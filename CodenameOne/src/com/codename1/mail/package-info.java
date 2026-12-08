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
/// Email, shared by the device and the server: [MimeWriter] and [MimeParser]
/// for the message format, [Address] for RFC 5322 addresses, [HtmlText] for the
/// plain text alternative of an HTML body, and [MailServerSettings] for the
/// server a [com.codename1.mail.store.ImapStore],
/// [com.codename1.mail.store.Pop3Store] or
/// [com.codename1.mail.smtp.SmtpConnection] talks to.
///
/// The protocol classes read and write through a [StreamConnector]. On a
/// device that is [SocketConnector], a [com.codename1.io.Socket] that can
/// switch to TLS; on the server it is a TCP connection. The same code runs on
/// both, so a fix to the IMAP client reaches both.
///
/// This package is not the operating system mail composer; that is
/// `com.codename1.messaging.Message`.
package com.codename1.mail;
