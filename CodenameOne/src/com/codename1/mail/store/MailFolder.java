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
package com.codename1.mail.store;

import java.util.List;

/// A mailbox an IMAP server listed: its name, the hierarchy delimiter and the
/// attributes the server gave it.
@com.codename1.impl.SharedWithBackend
public final class MailFolder {
    private final String name;
    private final String delimiter;
    private final List<String> attributes;

    MailFolder(String name, String delimiter, List<String> attributes) {
        this.name = name;
        this.delimiter = delimiter;
        this.attributes = attributes;
    }

    /// The full name, decoded, as [ImapStore#openFolder(String)] takes it.
    ///
    /// #### Returns
    ///
    /// the name, such as `INBOX` or `[Gmail]/Sent Mail`
    public String getName() {
        return name;
    }

    /// The character that separates levels of the name.
    ///
    /// #### Returns
    ///
    /// the delimiter, or null for a flat namespace
    public String getDelimiter() {
        return delimiter;
    }

    /// The attributes the server listed, such as `\HasNoChildren` or `\Sent`.
    ///
    /// #### Returns
    ///
    /// the attributes, unmodifiable
    public List<String> getAttributes() {
        return attributes;
    }

    /// Whether the server listed `attribute`, compared without case.
    ///
    /// #### Parameters
    ///
    /// - `attribute`: such as `\Noselect`
    ///
    /// #### Returns
    ///
    /// true when present
    public boolean hasAttribute(String attribute) {
        for (String a : attributes) {
            if (a.equalsIgnoreCase(attribute)) {
                return true;
            }
        }
        return false;
    }

    /// The RFC 6154 special use of this mailbox, or `\Inbox` for the inbox.
    ///
    /// #### Returns
    ///
    /// one of `\Inbox`, `\Sent`, `\Drafts`, `\Trash`, `\Junk`, `\Archive`,
    /// `\All`, `\Flagged`, or null
    public String getSpecialUse() {
        if ("INBOX".equalsIgnoreCase(name)) {
            return "\\Inbox";
        }
        String[] uses = {"\\Sent", "\\Drafts", "\\Trash", "\\Junk", "\\Archive", "\\All",
            "\\Flagged"};
        for (String u : uses) {
            if (hasAttribute(u)) {
                return u;
            }
        }
        return null;
    }

    /// Whether the mailbox can be opened; some only hold others.
    ///
    /// #### Returns
    ///
    /// false for `\Noselect` and `\NonExistent`
    public boolean isSelectable() {
        return !hasAttribute("\\Noselect") && !hasAttribute("\\NonExistent");
    }
}
