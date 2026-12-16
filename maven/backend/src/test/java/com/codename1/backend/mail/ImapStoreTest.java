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
package com.codename1.backend.mail;

import com.codename1.mail.FetchedMail;
import com.codename1.mail.MailAuthenticationException;
import com.codename1.mail.MailException;
import com.codename1.mail.MailReceiver;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ImapStoreTest {
    private static final String BODY = "From: a@example.com\r\nSubject: Report\r\n\r\n"
            + "line one\r\nline two\r\n";

    @Test
    void loginSearchFetchLiteralStoreExpunge() throws Throwable {
        String[] script = {
            "S: * OK IMAP ready",
            "C: A1 LOGIN \"bob\" \"s3cret\"", "S: A1 OK logged in",
            "C: A2 SELECT \"INBOX\"", "S: * 3 EXISTS", "S: A2 OK [READ-WRITE] done",
            "C: A3 UID SEARCH UNSEEN NOT DELETED", "S: * SEARCH 42", "S: A3 OK done",
            "C: A4 UID FETCH 42 BODY.PEEK[]",
            "S: * 1 FETCH (UID 42 BODY[] {" + BODY.length() + "}\r\n" + BODY + ")",
            "S: A4 OK done",
            "C: A5 UID STORE 42 +FLAGS (\\Seen)", "S: A5 OK done",
            "C: A6 UID STORE 42 +FLAGS (\\Deleted)", "S: A6 OK done",
            "C: A7 CAPABILITY", "S: * CAPABILITY IMAP4rev1 UIDPLUS IDLE", "S: A7 OK done",
            "C: A8 UID EXPUNGE 42", "S: * 1 EXPUNGE", "S: A8 OK done",
            "C: A9 LOGOUT", "S: * BYE", "S: A9 OK bye",
        };
        try (ScriptedMailServer server = new ScriptedMailServer(script)) {
            MailReceiver r = MailReceivers.fromConfig(server.config("imap", true));
            List<FetchedMail> mail = r.fetch("INBOX", true);
            assertEquals(1, mail.size());
            assertEquals("42", mail.get(0).getUid());
            assertEquals("Report", mail.get(0).getMessage().getSubject());
            assertEquals("line one\r\nline two\r\n", mail.get(0).getMessage().getText());
            r.markSeen("42");
            r.delete("42");
            r.close();
            server.verify(script.length);
        }
    }

    @Test
    void noResponseCarriesServerText() throws Throwable {
        String[] script = {
            "S: * OK IMAP ready",
            "C: A1 LOGIN \"bob\" \"s3cret\"", "S: A1 OK logged in",
            "C: A2 SELECT \"Archive\"", "S: A2 NO [NONEXISTENT] Mailbox does not exist",
        };
        try (ScriptedMailServer server = new ScriptedMailServer(script)) {
            MailReceiver r = MailReceivers.fromConfig(server.config("imap", true));
            MailException e = assertThrows(MailException.class, () -> r.fetch("Archive", false));
            assertTrue(e.getMessage().contains("Mailbox does not exist"), e.getMessage());
            assertFalse(e instanceof MailAuthenticationException);
            server.verify(script.length);
        }
    }

    @Test
    void refusesPlaintextLoginByDefault() throws Throwable {
        String[] script = {"S: * OK IMAP ready"};
        try (ScriptedMailServer server = new ScriptedMailServer(script)) {
            assertThrows(MailAuthenticationException.class,
                    () -> MailReceivers.fromConfig(server.config("imap", false)));
            server.verify(script.length);
        }
    }

    @Test
    void deleteWithoutUidPlusLeavesExpungeToClose() throws Throwable {
        String[] script = {
            "S: * OK IMAP ready",
            "C: A1 LOGIN \"bob\" \"s3cret\"", "S: A1 OK logged in",
            "C: A2 SELECT \"INBOX\"", "S: A2 OK done",
            "C: A3 UID SEARCH NOT DELETED", "S: A3 OK done",
            "C: A4 UID STORE 7 +FLAGS (\\Deleted)", "S: A4 OK done",
            "C: A5 CAPABILITY", "S: * CAPABILITY IMAP4rev1", "S: A5 OK done",
            "C: A6 UID STORE 8 +FLAGS (\\Deleted)", "S: A6 OK done",
            "C: A7 CLOSE", "S: A7 OK closed",
            "C: A8 LOGOUT", "S: * BYE", "S: A8 OK bye",
        };
        try (ScriptedMailServer server = new ScriptedMailServer(script)) {
            MailReceiver r = MailReceivers.fromConfig(server.config("imap", true));
            assertTrue(r.fetch("INBOX", false).isEmpty());
            r.delete("7");
            r.delete("8");
            r.close();
            server.verify(script.length);
        }
    }

    @Test
    void aPendingDeleteIsClosedBeforeAnotherFolderIsSelected() throws Throwable {
        String[] script = {
            "S: * OK IMAP ready",
            "C: A1 LOGIN \"bob\" \"s3cret\"", "S: A1 OK logged in",
            "C: A2 SELECT \"A\"", "S: A2 OK done",
            "C: A3 UID SEARCH NOT DELETED", "S: A3 OK done",
            "C: A4 UID STORE 7 +FLAGS (\\Deleted)", "S: A4 OK done",
            "C: A5 CAPABILITY", "S: * CAPABILITY IMAP4rev1", "S: A5 OK done",
            "C: A6 CLOSE", "S: A6 OK closed",
            "C: A7 SELECT \"B\"", "S: A7 OK done",
            "C: A8 UID SEARCH NOT DELETED", "S: A8 OK done",
            "C: A9 LOGOUT", "S: * BYE", "S: A9 OK bye",
        };
        try (ScriptedMailServer server = new ScriptedMailServer(script)) {
            MailReceiver r = MailReceivers.fromConfig(server.config("imap", true));
            assertTrue(r.fetch("A", false).isEmpty());
            r.delete("7");
            assertTrue(r.fetch("B", false).isEmpty());
            r.close();
            server.verify(script.length);
        }
    }

    @Test
    void oversizedMessageIsSkippedAndTheRestFetched() throws Throwable {
        String big = "From: a@example.com\r\n\r\n" + repeat('x', 300) + "\r\n";
        String[] script = {
            "S: * OK IMAP ready",
            "C: A1 LOGIN \"bob\" \"s3cret\"", "S: A1 OK logged in",
            "C: A2 SELECT \"INBOX\"", "S: A2 OK done",
            "C: A3 UID SEARCH NOT DELETED", "S: * SEARCH 5 6", "S: A3 OK done",
            "C: A4 UID FETCH 5 BODY.PEEK[]",
            "S: * 1 FETCH (UID 5 BODY[] {" + big.length() + "}\r\n" + big + ")",
            "S: A4 OK done",
            "C: A5 UID FETCH 6 BODY.PEEK[]",
            "S: * 2 FETCH (UID 6 BODY[] {" + BODY.length() + "}\r\n" + BODY + ")",
            "S: A5 OK done",
        };
        try (ScriptedMailServer server = new ScriptedMailServer(script)) {
            MailReceiver r = MailReceivers.fromConfig(server.config("imap", true, 200));
            List<FetchedMail> mail = r.fetch("INBOX", false);
            assertEquals(2, mail.size());
            assertEquals("5", mail.get(0).getUid());
            assertTrue(mail.get(0).isSkipped());
            assertNull(mail.get(0).getMessage());
            assertEquals("Report", mail.get(1).getMessage().getSubject());
            assertFalse(mail.get(1).isSkipped());
            server.verify(script.length);
        }
    }

    @Test
    void fetchTakesTheBodyOfTheRequestedUidOnly() throws Throwable {
        String other = "From: b@example.com\r\nSubject: Other\r\n\r\nno\r\n";
        String[] script = {
            "S: * OK IMAP ready",
            "C: A1 LOGIN \"bob\" \"s3cret\"", "S: A1 OK logged in",
            "C: A2 SELECT \"INBOX\"", "S: A2 OK done",
            "C: A3 UID SEARCH NOT DELETED", "S: * SEARCH 42", "S: A3 OK done",
            "C: A4 UID FETCH 42 BODY.PEEK[]",
            "S: * 3 FETCH (FLAGS (\\Seen) UID 99)",
            "S: * 2 FETCH (UID 99 BODY[] {" + other.length() + "}\r\n" + other + ")",
            "S: * 1 FETCH (BODY[] {" + BODY.length() + "}\r\n" + BODY + " UID 42)",
            "S: A4 OK done",
        };
        try (ScriptedMailServer server = new ScriptedMailServer(script)) {
            MailReceiver r = MailReceivers.fromConfig(server.config("imap", true));
            List<FetchedMail> mail = r.fetch("INBOX", false);
            assertEquals(1, mail.size());
            assertEquals("Report", mail.get(0).getMessage().getSubject());
            server.verify(script.length);
        }
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }
}
