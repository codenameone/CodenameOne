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
import com.codename1.mail.MailReceiver;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class Pop3StoreTest {
    @Test
    void loginUidlRetrWithDotStuffingAndDele() throws Throwable {
        String[] script = {
            "S: +OK ready",
            "C: USER bob", "S: +OK",
            "C: PASS s3cret", "S: +OK logged in",
            "C: STAT", "S: +OK 1 120",
            "C: UIDL", "S: +OK", "S: 1 abc-1", "S: .",
            "C: RETR 1", "S: +OK 120 octets",
            "S: From: a@example.com",
            "S: Subject: Hi",
            "S: ",
            "S: first line",
            "S: ..starts with a dot",
            "S: .",
            "C: DELE 1", "S: +OK deleted",
            "C: QUIT", "S: +OK bye",
        };
        try (ScriptedMailServer server = new ScriptedMailServer(script)) {
            MailReceiver r = MailReceivers.fromConfig(server.config("pop3", true));
            List<FetchedMail> mail = r.fetch("INBOX", true);
            assertEquals(1, mail.size());
            assertEquals("abc-1", mail.get(0).getUid());
            assertEquals("Hi", mail.get(0).getMessage().getSubject());
            assertEquals("first line\r\n.starts with a dot\r\n",
                    mail.get(0).getMessage().getText());
            r.markSeen("abc-1");
            r.delete("abc-1");
            r.close();
            r.close();
            server.verify(script.length);
        }
    }

    @Test
    void refusesPlaintextLoginByDefault() throws Throwable {
        String[] script = {"S: +OK ready"};
        try (ScriptedMailServer server = new ScriptedMailServer(script)) {
            assertThrows(MailAuthenticationException.class,
                    () -> MailReceivers.fromConfig(server.config("pop3", false)));
            server.verify(script.length);
        }
    }

    @Test
    void oversizedMessageIsReadThroughAndSkipped() throws Throwable {
        String[] script = {
            "S: +OK ready",
            "C: USER bob", "S: +OK",
            "C: PASS s3cret", "S: +OK logged in",
            "C: STAT", "S: +OK 2 999",
            "C: UIDL", "S: +OK", "S: 1 big", "S: 2 small", "S: .",
            "C: RETR 1", "S: +OK",
            "S: From: a@example.com", "S: ", "S: " + repeat('x', 150), "S: " + repeat('y', 150),
            "S: .",
            "C: RETR 2", "S: +OK",
            "S: Subject: Small", "S: ", "S: ok", "S: .",
            "C: DELE 1", "S: +OK",
        };
        try (ScriptedMailServer server = new ScriptedMailServer(script)) {
            MailReceiver r = MailReceivers.fromConfig(server.config("pop3", true, 200));
            List<FetchedMail> mail = r.fetch("INBOX", true);
            assertEquals(2, mail.size());
            assertTrue(mail.get(0).isSkipped());
            assertNull(mail.get(0).getMessage());
            assertEquals("Small", mail.get(1).getMessage().getSubject());
            r.delete("big");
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
