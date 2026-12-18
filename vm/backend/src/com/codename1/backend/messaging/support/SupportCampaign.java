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

/// A message to many conversations at once: an announcement, a follow-up
/// after an outage, a "we've shipped what you asked for".
///
/// ```java
/// SupportCampaign.Result r = support.sendCampaign(
///         new SupportCampaign("Version 3 is out: exports are ten times faster.")
///                 .channel("app").activeWithinDays(90).email("What's new in Notes"));
/// ```
///
/// The segment is what a conversation already records: its status, channel,
/// whether the visitor signed in, a tag and when it was last active. Each
/// matching conversation gets the text as a message from the team, where the
/// visitor sees it the next time the chat is open.
///
/// With [#email(String)] it is also mailed, and only to addresses a sign-in
/// proved (`SupportConversation.isEmailVerified()`): an address someone typed
/// is anyone's, and mailing it would let a visitor aim the campaign at a
/// stranger. Every mail carries a signed unsubscribe link and a
/// `List-Unsubscribe` header, and an address that unsubscribed is never mailed
/// again. Mail needs `SupportService.setMailer` and
/// `SupportHandler.setPublicUrl`, which the link is made from.
public final class SupportCampaign {
    private final String text;
    private SupportConversation.Status status;
    private String channel;
    private boolean signedInOnly;
    private String tag;
    private int activeWithinDays;
    private String subject;

    /// A campaign that sends this text.
    public SupportCampaign(String text) {
        if (text == null || text.trim().length() == 0) {
            throw new IllegalArgumentException("a campaign needs text");
        }
        this.text = text.trim();
    }

    /// Only conversations in this status; any when unset.
    public SupportCampaign status(SupportConversation.Status s) {
        status = s;
        return this;
    }

    /// Only `web` or `app` conversations; both when unset.
    public SupportCampaign channel(String c) {
        channel = c;
        return this;
    }

    /// Only visitors who signed in.
    public SupportCampaign signedInOnly() {
        signedInOnly = true;
        return this;
    }

    /// Only conversations with this tag.
    public SupportCampaign tag(String t) {
        tag = t;
        return this;
    }

    /// Only conversations active in the last `days` days; 0, the default,
    /// for all.
    public SupportCampaign activeWithinDays(int days) {
        activeWithinDays = Math.max(0, days);
        return this;
    }

    /// Also mails it, with this subject, to verified addresses that have not
    /// unsubscribed.
    public SupportCampaign email(String mailSubject) {
        subject = mailSubject;
        return this;
    }

    public String getText() {
        return text;
    }

    public String getSubject() {
        return subject;
    }

    boolean matches(SupportConversation c, long now) {
        if (status != null && c.getStatus() != status) {
            return false;
        }
        if (channel != null && !channel.equals(c.getChannel())) {
            return false;
        }
        if (signedInOnly && c.getAccount() == null) {
            return false;
        }
        if (tag != null && !c.getTags().contains(tag)) {
            return false;
        }
        return activeWithinDays <= 0 || now - c.getUpdatedAt() <= activeWithinDays * 86400000L;
    }

    /// What a campaign reached.
    public static final class Result {
        private final int chats;
        private final int emails;
        private final int unverified;
        private final int unsubscribed;

        Result(int chats, int emails, int unverified, int unsubscribed) {
            this.chats = chats;
            this.emails = emails;
            this.unverified = unverified;
            this.unsubscribed = unsubscribed;
        }

        /// Conversations that got the message.
        public int getChats() {
            return chats;
        }

        /// Addresses mailed.
        public int getEmails() {
            return emails;
        }

        /// Addresses not mailed because no sign-in proved them.
        public int getUnverified() {
            return unverified;
        }

        /// Addresses not mailed because they unsubscribed.
        public int getUnsubscribed() {
            return unsubscribed;
        }
    }
}
