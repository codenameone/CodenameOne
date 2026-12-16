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
package com.codename1.backend.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.Config;
import com.codename1.backend.mail.smtp.SmtpTransport;
import com.codename1.mail.FetchedMail;
import com.codename1.mail.MailReceiver;
import com.codename1.mail.ReceivedMessage;
import com.codename1.mail.store.InMemoryMailServer;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/// The server mails itself: it sends through its configured SMTP transport,
/// reads the mail back with [MailReceivers], replies in the thread and reads
/// the reply -- over real loopback sockets, against a mail server that stores
/// what it is sent.
class MailPingPongTest {
    private static Config config(int smtp, int imap, String user) {
        Properties p = new Properties();
        p.setProperty("cn1.mail.url", "smtp://127.0.0.1:" + smtp);
        p.setProperty("cn1.mail.smtp.starttls", "false");
        p.setProperty("cn1.mail.from", user);
        p.setProperty("cn1.mail.store.protocol", "imap");
        p.setProperty("cn1.mail.store.host", "127.0.0.1");
        p.setProperty("cn1.mail.store.port", Integer.toString(imap));
        p.setProperty("cn1.mail.store.security", "none");
        p.setProperty("cn1.mail.store.allowInsecureAuth", "true");
        p.setProperty("cn1.mail.store.username", user);
        p.setProperty("cn1.mail.store.password", "secret");
        return Config.of(p, null);
    }

    private static FetchedMail only(Config c) throws Exception {
        MailReceiver r = MailReceivers.fromConfig(c);
        try {
            List<FetchedMail> mail = r.fetch("INBOX", true);
            assertEquals(1, mail.size());
            r.markSeen(mail.get(0).getUid());
            assertTrue(r.fetch("INBOX", true).isEmpty(), "marked seen");
            return mail.get(0);
        } finally {
            r.close();
        }
    }

    @Test
    void pingAndPong() throws Exception {
        // The generated wiring registers the transports an application names;
        // a test registers the one it uses, as the mailcheck demo does.
        Mailers.register("smtp", new SmtpTransport.Factory());
        try (InMemoryMailServer server = new InMemoryMailServer()) {
            int smtp = server.listen(true);
            int imap = server.listen(false);
            Config alice = config(smtp, imap, "alice@example.com");
            Config bob = config(smtp, imap, "bob@example.com");

            Mailers.open(alice, null).sendNow(Mail.to("bob@example.com")
                    .subject("Ping").text("Ping?").build());
            ReceivedMessage ping = only(bob).getMessage();
            assertEquals("Ping", ping.getSubject());
            assertEquals("Ping?", ping.getText().trim());
            assertNotNull(ping.getMessageId());

            Mailers.open(bob, null).sendNow(Mail.to("alice@example.com")
                    .subject("Re: Ping").text("Pong!")
                    .header("In-Reply-To", ping.getMessageId())
                    .header("References", ping.getMessageId()).build());
            ReceivedMessage pong = only(alice).getMessage();
            assertEquals("Pong!", pong.getText().trim());
            assertEquals(ping.getMessageId(), pong.header("In-Reply-To").trim());
            assertEquals(Collections.emptyList(), server.errors());
        }
    }
}
