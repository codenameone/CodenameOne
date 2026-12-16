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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.mail.FetchedMail;
import com.codename1.mail.MailException;
import com.codename1.mail.MailServerSettings;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class ImapClientTest {
    private static final String LOGIN = "A1 LOGIN \"u\" \"p\"";

    @Test
    void modifiedUtf7RoundTrips() {
        assertEquals("Entw&APw-rfe", ModifiedUtf7.encode("Entwürfe"));
        assertEquals("Entwürfe", ModifiedUtf7.decode("Entw&APw-rfe"));
        assertEquals("A&-B", ModifiedUtf7.encode("A&B"));
        assertEquals("A&B", ModifiedUtf7.decode("A&-B"));
        String jp = "台北日本語";
        assertEquals(jp, ModifiedUtf7.decode(ModifiedUtf7.encode(jp)));
        assertEquals("&U,BTFw-", ModifiedUtf7.encode("台北"));
    }

    @Test
    void preauthGreetingCannotSkipRequiredStartTls() {
        ScriptedImapConnection c = new ScriptedImapConnection("* PREAUTH welcome");
        MailServerSettings settings = c.settings()
                .setSecurity(MailServerSettings.Security.STARTTLS);
        MailException err = assertThrows(MailException.class, () -> ImapStore.open(settings));
        assertTrue(err.getMessage().contains("PREAUTH"), err.getMessage());
    }

    @Test
    void aDeeplyNestedReplyFailsInsteadOfOverflowingTheStack() throws Exception {
        StringBuilder deep = new StringBuilder("* LIST ");
        for (int i = 0; i < 2000; i++) {
            deep.append('(');
        }
        ScriptedImapConnection c = new ScriptedImapConnection("* OK ready",
                LOGIN, "A1 OK",
                "A2 LIST \"\" \"*\"", deep + "\r\nA2 OK done");
        ImapStore s = ImapStore.open(c.settings());
        MailException err = assertThrows(MailException.class, s::listFolders);
        assertTrue(err.getMessage().contains("nested"), err.getMessage());
    }

    @Test
    void emptyLiteralsCannotGrowAReplyWithoutLimit() throws Exception {
        StringBuilder flood = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            flood.append("* LIST () \"/\" {0}\r\n");
        }
        ScriptedImapConnection c = new ScriptedImapConnection("* OK ready",
                LOGIN, "A1 OK",
                "A2 LIST \"\" \"*\"", flood + "x\r\nA2 OK done");
        ImapStore s = ImapStore.open(c.settings().setMaxMessageSize(1000));
        MailException err = assertThrows(MailException.class, s::listFolders);
        assertTrue(err.getMessage().contains("maximum message size"), err.getMessage());
    }

    @Test
    void listsFoldersWithSpecialUseAndEncodedNames() throws Exception {
        ScriptedImapConnection c = new ScriptedImapConnection("* OK ready",
                LOGIN, "A1 OK",
                "A2 LIST \"\" \"*\"", "* LIST (\\HasNoChildren) \"/\" INBOX\r\n"
                        + "* LIST (\\HasNoChildren \\Drafts) \"/\" \"Entw&APw-rfe\"\r\n"
                        + "* LIST (\\Noselect \\HasChildren) \"/\" {8}\r\n[Gmail] \r\n"
                        + "A2 OK done",
                "A3 LOGOUT", "* BYE\r\nA3 OK");
        ImapStore s = ImapStore.open(c.settings());
        List<MailFolder> f = s.listFolders();
        s.close();
        assertEquals(Collections.emptyList(), c.mismatches());
        assertEquals(3, f.size());
        assertEquals("\\Inbox", f.get(0).getSpecialUse());
        assertEquals("Entwürfe", f.get(1).getName());
        assertEquals("\\Drafts", f.get(1).getSpecialUse());
        assertEquals("/", f.get(1).getDelimiter());
        assertEquals("[Gmail] ", f.get(2).getName());
        assertFalse(f.get(2).isSelectable());
    }

    @Test
    void pagesHeadersNewestFirst() throws Exception {
        String h1 = "From: Ann <ann@example.com>\r\nSubject: First\r\n\r\n";
        String h2 = "From: bob@example.com\r\nSubject: =?UTF-8?Q?Caf=C3=A9?=\r\n"
                + "In-Reply-To: <a@x>\r\nReferences: <a@x>\r\n\r\n";
        ScriptedImapConnection c = new ScriptedImapConnection("* OK ready",
                LOGIN, "A1 OK",
                "A2 SELECT \"INBOX\"", "* 7 EXISTS\r\n* OK [UIDVALIDITY 42] ok\r\n"
                        + "* OK [UIDNEXT 120] ok\r\nA2 OK [READ-WRITE] done",
                "A3 FETCH 4:5 " + "(UID FLAGS RFC822.SIZE INTERNALDATE BODY.PEEK[HEADER.FIELDS "
                        + "(FROM TO CC REPLY-TO SUBJECT DATE MESSAGE-ID IN-REPLY-TO REFERENCES "
                        + "CONTENT-TYPE)])",
                "* 4 FETCH (UID 100 FLAGS (\\Seen) RFC822.SIZE 900 INTERNALDATE "
                        + "\"17-Jul-2026 02:44:25 -0700\" BODY[HEADER.FIELDS (FROM SUBJECT)] {"
                        + h1.length() + "}\r\n" + h1 + ")\r\n"
                        + "* 5 FETCH (UID 101 FLAGS () RFC822.SIZE 1200 BODY[HEADER.FIELDS "
                        + "(FROM SUBJECT)] {" + h2.getBytes(java.nio.charset.StandardCharsets
                        .ISO_8859_1).length + "}\r\n" + h2 + ")\r\n"
                        + "* 3 FETCH (FLAGS (\\Seen))\r\nA3 OK done");
        ImapStore s = ImapStore.open(c.settings());
        MailboxStatus st = s.openFolder(null);
        assertEquals(7, st.getExists());
        assertEquals(42, st.getUidValidity());
        assertEquals(120, st.getUidNext());
        List<MessageSummary> m = s.listMessages(2, 2);
        assertEquals(Collections.emptyList(), c.mismatches());
        assertEquals(2, m.size());
        assertEquals("101", m.get(0).getUid());
        assertEquals("Café", m.get(0).getHeaders().getSubject());
        assertEquals("<a@x>", m.get(0).getHeaders().headers("In-Reply-To").get(0));
        assertFalse(m.get(0).isSeen());
        assertEquals("100", m.get(1).getUid());
        assertTrue(m.get(1).isSeen());
        assertEquals(900, m.get(1).getSize());
        assertEquals("17-Jul-2026 02:44:25 -0700", m.get(1).getInternalDate());
        assertTrue(s.listMessages(7, 10).isEmpty());
    }

    @Test
    void moveUsesMoveAndReportsTheNewUid() throws Exception {
        ScriptedImapConnection c = new ScriptedImapConnection("* OK ready",
                LOGIN, "A1 OK",
                "A2 SELECT \"INBOX\"", "* 1 EXISTS\r\nA2 OK done",
                "A3 UID STORE 9 +FLAGS.SILENT (\\Flagged $Work)", "A3 OK",
                "A4 CAPABILITY", "* CAPABILITY IMAP4rev1 MOVE UIDPLUS\r\nA4 OK",
                "A5 UID MOVE 9 \"Entw&APw-rfe\"", "* OK [COPYUID 7 9 33] moved\r\n"
                        + "* 1 EXPUNGE\r\nA5 OK done");
        ImapStore s = ImapStore.open(c.settings());
        s.openFolder("INBOX");
        s.setFlags("9", true, new String[] {"\\Flagged", "$Work"});
        assertEquals("33", s.move("9", "Entwürfe"));
        assertEquals(Collections.emptyList(), c.mismatches());
    }

    @Test
    void moveWithoutMoveCopiesThenDeletes() throws Exception {
        ScriptedImapConnection c = new ScriptedImapConnection("* OK ready",
                LOGIN, "A1 OK",
                "A2 SELECT \"INBOX\"", "* 1 EXISTS\r\nA2 OK done",
                "A3 CAPABILITY", "* CAPABILITY IMAP4rev1 UIDPLUS\r\nA3 OK",
                "A4 UID COPY 9 \"Trash\"", "A4 OK [COPYUID 7 9 12] copied",
                "A5 UID STORE 9 +FLAGS (\\Deleted)", "A5 OK",
                "A6 UID EXPUNGE 9", "A6 OK");
        ImapStore s = ImapStore.open(c.settings());
        s.openFolder("INBOX");
        assertEquals("12", s.move("9", "Trash"));
        assertEquals(Collections.emptyList(), c.mismatches());
    }

    @Test
    void appendSendsTheLiteralAfterTheContinuation() throws Exception {
        String msg = "Subject: hi\r\n\r\nbody\r\n";
        ScriptedImapConnection c = new ScriptedImapConnection("* OK ready",
                LOGIN, "A1 OK",
                "A2 APPEND \"Sent\" (\\Seen) {" + msg.length() + "}", "+ go",
                "Subject: hi", "",
                "", "",
                "body", "",
                "", "A2 OK [APPENDUID 7 55] stored");
        ImapStore s = ImapStore.open(c.settings());
        assertEquals("55", s.append("Sent", new String[] {"\\Seen"}, msg.getBytes("UTF-8")));
        assertEquals(Collections.emptyList(), c.mismatches());
    }

    @Test
    void idleReturnsWhenMailArrives() throws Exception {
        ScriptedImapConnection c = new ScriptedImapConnection("* OK ready",
                LOGIN, "A1 OK",
                "A2 SELECT \"INBOX\"", "* 1 EXISTS\r\nA2 OK done",
                "A3 CAPABILITY", "* CAPABILITY IMAP4rev1 IDLE\r\nA3 OK",
                "A4 IDLE", "+ idling\r\n* 2 EXISTS",
                "DONE", "A4 OK done");
        ImapStore s = ImapStore.open(c.settings());
        s.openFolder(null);
        assertTrue(s.idle());
        assertEquals(Collections.emptyList(), c.mismatches());
    }

    @Test
    void stopIdleFromAnotherThreadEndsTheWait() throws Exception {
        final ScriptedImapConnection c = new ScriptedImapConnection("* OK ready",
                LOGIN, "A1 OK",
                "A2 SELECT \"INBOX\"", "* 1 EXISTS\r\nA2 OK done",
                "A3 CAPABILITY", "* CAPABILITY IMAP4rev1 IDLE\r\nA3 OK",
                "A4 IDLE", "+ idling",
                "DONE", "A4 OK done",
                "A5 NOOP", "* 3 EXISTS\r\nA5 OK");
        final ImapStore s = ImapStore.open(c.settings());
        s.openFolder(null);
        Thread stopper = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(200);
                    s.stopIdle();
                } catch (Exception err) {
                    throw new RuntimeException(err);
                }
            }
        });
        stopper.start();
        assertFalse(s.idle());
        stopper.join();
        assertTrue(s.noop());
        assertEquals(Collections.emptyList(), c.mismatches());
    }

    @Test
    void fetchMessageReadsTheWholeBody() throws Exception {
        String raw = "Subject: Full\r\n\r\nHello\r\n";
        ScriptedImapConnection c = new ScriptedImapConnection("* OK ready",
                LOGIN, "A1 OK",
                "A2 SELECT \"INBOX\"", "* 1 EXISTS\r\nA2 OK done",
                "A3 UID FETCH 5 BODY.PEEK[]", "* 1 FETCH (UID 5 BODY[] {" + raw.length()
                        + "}\r\n" + raw + ")\r\nA3 OK",
                "A4 UID FETCH 6 BODY.PEEK[]", "A4 OK");
        ImapStore s = ImapStore.open(c.settings());
        s.openFolder(null);
        FetchedMail m = s.fetchMessage("5");
        assertEquals("Full", m.getMessage().getSubject());
        assertNull(s.fetchMessage("6"));
        assertEquals(Collections.emptyList(), c.mismatches());
    }
}
