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

import java.io.IOException;
import java.util.List;

/// A mailbox read over POP3 or IMAP: `MailReceivers#fromConfig` opens one.
///
/// A receiver is one session with the mail server, signed in. It is not
/// thread safe; open one per thread that reads mail, and close it when done.
///
/// A uid names a message within the folder it was fetched from, and stays
/// valid for as long as the session that fetched it is open.
@com.codename1.impl.SharedWithBackend
public interface MailReceiver {
    /// The messages of `folder` (`INBOX` for POP3, which has no other), in the
    /// server's order. With `unseenOnly`, only those not yet marked seen; POP3
    /// keeps no such mark and answers every message.
    List<FetchedMail> fetch(String folder, boolean unseenOnly) throws IOException;

    /// Marks a fetched message read. POP3 has no read mark, so there this
    /// does nothing.
    void markSeen(String uid) throws IOException;

    /// Deletes a fetched message. POP3 removes it when the session closes
    /// cleanly; IMAP removes it at once.
    void delete(String uid) throws IOException;

    /// Signs out and closes the connection. Calling it again does nothing.
    void close() throws IOException;
}
