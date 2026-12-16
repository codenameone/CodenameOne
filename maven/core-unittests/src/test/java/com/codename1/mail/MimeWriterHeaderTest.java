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
package com.codename1.mail;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MimeWriterHeaderTest {
    private static byte[] write(MimePart part) {
        MimeMessage mail = new MimeMessage(Address.parse("a@example.com"), null,
                new Address[] {Address.parse("b@example.org")}, null, "Hi", "Body", null,
                new MimePart[] {part}, null, null);
        return MimeWriter.write(mail, "id@example.com", "=_b", 0L);
    }

    @Test
    void aContentIdCannotInjectHeaders() {
        assertThrows(IllegalArgumentException.class, () -> write(
                new MimePart("x.png", "image/png", new byte[3], "a>\r\nBcc: evil@example.com")));
    }

    @Test
    void aTypeCannotInjectHeaders() {
        assertThrows(IllegalArgumentException.class, () -> write(
                new MimePart("x.png", "image/png\r\nX-Evil: 1", new byte[3], null)));
    }

    @Test
    void ordinaryPartsStillWrite() {
        byte[] raw = write(new MimePart("x.png", "image/png; foo=bar", new byte[3], "logo@x"));
        assertTrue(new String(raw).contains("Content-ID: <logo@x>"));
    }
}
