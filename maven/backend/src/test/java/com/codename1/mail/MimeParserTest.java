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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class MimeParserTest {

    @Test
    void roundTripsMimeWriterOutput() {
        byte[] png = new byte[300];
        for (int i = 0; i < png.length; i++) {
            png[i] = (byte) (i * 7);
        }
        MimeMessage mail = new MimeMessage(Address.parse("Shop <shop@example.com>"), null,
                new Address[] {Address.parse("bob@example.org")},
                new Address[] {Address.parse("carol@example.org")}, "Caf\u00e9 order",
                "Thanks \u00e9 for your order, it is a long line that will need to be wrapped by the quoted printable encoder ok",
                "<p>Thanks</p>", new MimePart[] {new MimePart("logo.png", "image/png", png, null)},
                null, null);
        byte[] raw = MimeWriter.write(mail, "abc@example.com", "=_cn1_boundary", 0L);
        ReceivedMessage m = MimeParser.parse(raw);
        assertEquals("Caf\u00e9 order", m.getSubject());
        assertEquals("<abc@example.com>", m.getMessageId());
        assertEquals("bob@example.org", m.getTo());
        assertEquals("carol@example.org", m.getCc());
        assertEquals("Thanks \u00e9 for your order, it is a long line that will need to be wrapped by the quoted printable encoder ok",
                m.getText().trim());
        assertEquals("<p>Thanks</p>", m.getHtml().trim());
        assertEquals(1, m.getAttachments().size());
        ReceivedMessage.Attachment a = m.getAttachments().get(0);
        assertEquals("logo.png", a.getFilename());
        assertEquals("image/png", a.getContentType());
        assertArrayEquals(png, a.getData());
        assertArrayEquals(raw, m.getRaw());
    }

    @Test
    void handWrittenEncodedWordsAndQuotedPrintable() {
        String msg = "From: =?ISO-8859-1?Q?Andr=E9?= <andre@example.com>\r\n"
                + "To: x@example.com\r\n"
                + "Subject: =?UTF-8?B?SMOpbGxv?=\r\n =?utf-8?q?_w=C3=B6rld?=\r\n"
                + "Date: Mon, 1 Jan 2024 00:00:00 +0000\r\n"
                + "Content-Type: text/plain; charset=\"utf-8\"\r\n"
                + "Content-Transfer-Encoding: quoted-printable\r\n\r\n"
                + "Caf=C3=A9 soft=\r\nbreak =3D done\r\n";
        ReceivedMessage m = MimeParser.parse(msg.getBytes(StandardCharsets.ISO_8859_1));
        assertEquals("H\u00e9llo w\u00f6rld", m.getSubject());
        assertEquals("Andr\u00e9 <andre@example.com>", m.getFrom());
        assertEquals("Mon, 1 Jan 2024 00:00:00 +0000", m.getDate());
        assertEquals("Caf\u00e9 softbreak = done\r\n", m.getText());
        assertNull(m.getHtml());
        assertEquals(0, m.getAttachments().size());
    }

    @Test
    void rfc2231FilenameAndBareLf() {
        String msg = "Subject: x\nContent-Type: multipart/mixed; boundary=b1\n\n"
                + "--b1\nContent-Type: text/html; charset=iso-8859-1\n\n<b>\u00e9</b>\n"
                + "--b1\nContent-Type: application/pdf\nContent-Transfer-Encoding: base64\n"
                + "Content-Disposition: attachment; filename*=UTF-8''r%C3%A9sum%C3%A9.pdf\n\n"
                + "AQID\n--b1--\n";
        ReceivedMessage m = MimeParser.parse(msg.getBytes(StandardCharsets.ISO_8859_1));
        assertEquals("<b>\u00e9</b>", m.getHtml());
        assertEquals("r\u00e9sum\u00e9.pdf", m.getAttachments().get(0).getFilename());
        assertArrayEquals(new byte[] {1, 2, 3}, m.getAttachments().get(0).getData());
    }

    @Test
    void splitEncodedWordsJoinTheirBytes() {
        assertEquals("\u00e4", MimeParser.decodeWords("=?UTF-8?B?w4==?= =?UTF-8?B?pA==?="));
        assertEquals("\u00e4b", MimeParser.decodeWords("=?utf-8?q?=C3?=\r\n =?UTF-8?Q?=A4b?="));
        assertEquals("a \u00e9", MimeParser.decodeWords("a =?ISO-8859-1?Q?=E9?="));
        assertEquals("\u00e9\u00e4", MimeParser.decodeWords(
                "=?ISO-8859-1?Q?=E9?= =?UTF-8?B?w6Q=?="));
        assertEquals("x =?bad", MimeParser.decodeWords("x =?bad"));
    }
}
