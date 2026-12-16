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
package com.codename1.messaging.providers.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.mail.MailServerSettings;
import com.codename1.mail.ReceivedMessage;
import com.codename1.mail.MimeParser;
import com.codename1.mail.store.ScriptedImapConnection;
import com.codename1.messaging.Conversation;
import com.codename1.messaging.FolderRole;
import com.codename1.messaging.Participant;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class MailAccountTest extends UITestBase {
    private static ReceivedMessage headers(String text) {
        return MimeParser.parse((text + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    @FormTest
    void threadsFollowReferencesThenInReplyTo() {
        Map<String, String> known = new HashMap<String, String>();
        ReceivedMessage root = headers("Message-ID: <a@x>\r\nSubject: Plan\r\n");
        assertEquals("<a@x>", MailAccount.threadKey(root, known, "1"));
        known.put("<a@x>", "<a@x>");
        ReceivedMessage reply = headers("Message-ID: <b@x>\r\nIn-Reply-To: <a@x>\r\n");
        assertEquals("<a@x>", MailAccount.threadKey(reply, known, "2"));
        known.put("<b@x>", "<a@x>");
        // A reply to the reply that names only its parent joins the same thread.
        ReceivedMessage deeper = headers("Message-ID: <c@x>\r\nIn-Reply-To: <b@x>\r\n");
        assertEquals("<a@x>", MailAccount.threadKey(deeper, known, "3"));
        ReceivedMessage refs = headers("Message-ID: <d@x>\r\nReferences: <a@x> <c@x>\r\n");
        assertEquals("<a@x>", MailAccount.threadKey(refs, known, "4"));
        assertEquals("uid:9", MailAccount.threadKey(headers("Subject: none\r\n"), known, "9"));
    }

    @FormTest
    void subjectsAndRolesNormalise() {
        assertEquals("Plan", MailAccount.baseSubject("Re: FWD: re:  Plan"));
        assertEquals("", MailAccount.baseSubject(null));
        assertSame(FolderRole.SENT, MailAccount.role("\\Sent"));
        assertSame(FolderRole.SPAM, MailAccount.role("\\Junk"));
        assertSame(FolderRole.ARCHIVE, MailAccount.role("\\All"));
        assertNull(MailAccount.role(null));
        Participant p = MailAccount.participant("\"Ann Lee\" <ann@example.com>");
        assertEquals("ann@example.com", p.getId());
        assertEquals("Ann Lee", p.getDisplayName());
    }

    @FormTest
    void listsAFolderAsThreadsNewestFirst() throws Exception {
        String h1 = "From: Ann <ann@example.com>\r\nSubject: Plan\r\nMessage-ID: <a@x>\r\n\r\n";
        String h2 = "From: me@example.com\r\nSubject: Re: Plan\r\nMessage-ID: <b@x>\r\n"
                + "In-Reply-To: <a@x>\r\n\r\n";
        String h3 = "From: Bob <bob@example.com>\r\nSubject: Lunch\r\nMessage-ID: <c@x>\r\n\r\n";
        String items = "(UID FLAGS RFC822.SIZE INTERNALDATE BODY.PEEK[HEADER.FIELDS (FROM TO CC "
                + "REPLY-TO SUBJECT DATE MESSAGE-ID IN-REPLY-TO REFERENCES CONTENT-TYPE)])";
        ScriptedImapConnection server = new ScriptedImapConnection("* OK ready",
                "A1 LOGIN \"u\" \"p\"", "A1 OK",
                "A2 SELECT \"INBOX\"", "* 3 EXISTS\r\nA2 OK done",
                "A3 FETCH 1:3 " + items,
                "* 1 FETCH (UID 1 FLAGS (\\Seen) BODY[HEADER] {" + h1.length() + "}\r\n" + h1
                        + ")\r\n* 2 FETCH (UID 2 FLAGS (\\Seen) BODY[HEADER] {" + h2.length()
                        + "}\r\n" + h2 + ")\r\n* 3 FETCH (UID 3 FLAGS () BODY[HEADER] {"
                        + h3.length() + "}\r\n" + h3 + ")\r\nA3 OK");
        MailServerSettings smtp = new MailServerSettings("smtp.example.com", server);
        MailAccount account = new MailAccount("mail", server.settings(), smtp,
                "me@example.com", "Me");
        account.connect().get();
        List<Conversation> list = account.listConversations(null).get();
        assertEquals(Collections.emptyList(), server.mismatches());
        assertEquals(2, list.size());
        assertEquals("Lunch", list.get(0).getTitle());
        assertEquals(1, list.get(0).getUnreadCount());
        Conversation plan = list.get(1);
        assertEquals("Plan", plan.getTitle());
        assertEquals(0, plan.getUnreadCount());
        assertTrue(plan.getLastMessage().getSender().isSelf());
        assertEquals("<b@x>", plan.getLastMessage().getId());
    }
}
