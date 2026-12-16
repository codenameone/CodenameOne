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
package com.codename1.mail;

/// A message a [MailReceiver] fetched: its uid, which [MailReceiver#markSeen]
/// and [MailReceiver#delete] take, and the parsed message.
///
/// A message the receiver would not read -- one larger than
/// `cn1.mail.store.maxMessageSize` -- is still listed, with a null
/// [#getMessage] and the reason in [#getSkipped], so that one oversized message
/// neither hides the rest of the folder nor goes unnoticed. Its uid works with
/// [MailReceiver#delete] like any other.
@com.codename1.impl.SharedWithBackend
public final class FetchedMail {
    private final String uid;
    private final ReceivedMessage message;
    private final String skipped;

    /// A message under the uid the server gave it.
    public FetchedMail(String uid, ReceivedMessage message) {
        this(uid, message, null);
    }

    /// A message under the uid the server gave it, or, when `skipped` is not
    /// null, one that was not read for that reason and has no message.
    public FetchedMail(String uid, ReceivedMessage message, String skipped) {
        this.uid = uid;
        this.message = message;
        this.skipped = skipped;
    }

    /// Why the message was not read, or null when [#getMessage] holds it.
    public String getSkipped() {
        return skipped;
    }

    /// True when the message was not read; see [#getSkipped].
    public boolean isSkipped() {
        return skipped != null;
    }

    /// The uid the server gave the message: the IMAP UID, or the POP3 UIDL.
    public String getUid() {
        return uid;
    }

    /// The message, parsed by [MimeParser], or null when it was skipped.
    public ReceivedMessage getMessage() {
        return message;
    }
}
