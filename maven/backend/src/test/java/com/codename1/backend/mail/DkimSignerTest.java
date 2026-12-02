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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class DkimSignerTest {

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static String bh(String body) throws Exception {
        byte[] m = b(body);
        return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256")
                .digest(DkimSigner.relaxedBody(m, 0, m.length)));
    }

    @Test
    void emptyBodyHashUnderRelaxed() throws Exception {
        assertEquals("47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=", bh(""));
        assertEquals("47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=", bh("\r\n\r\n"));
    }

    @Test
    void relaxedBodyCollapsesWhitespace() {
        byte[] m = b(" C \r\nD \t E\r\n\r\n\r\n");
        assertEquals(" C\r\nD E\r\n", new String(DkimSigner.relaxedBody(m, 0, m.length),
                StandardCharsets.UTF_8));
    }

    @Test
    void relaxedHeaderCanonicalization() {
        assertEquals("a:X", DkimSigner.relaxedHeader("A: X"));
        assertEquals("b:Y Z", DkimSigner.relaxedHeader("B : Y\t\r\n\tZ  "));
        assertEquals("subject:hello world", DkimSigner.relaxedHeader("SubJect:  hello   world "));
    }

    @Test
    void signThenVerify() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[] {'\n'})
                        .encodeToString(kp.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        DkimSigner signer = new DkimSigner("example.com", "sel", pem);
        String msg = "From: a@example.com\r\nTo: b@example.org\r\nSubject:  Hi\r\n there\r\n"
                + "X-Other: no\r\n\r\nHello  world \r\n\r\n";
        byte[] signed = signer.sign(b(msg));
        String s = new String(signed, StandardCharsets.ISO_8859_1);
        assertTrue(s.startsWith("DKIM-Signature: v=1; a=rsa-sha256; c=relaxed/relaxed; d=example.com; s=sel;"));
        assertTrue(s.endsWith(msg));

        List<String> fields = DkimSigner.fields(signed, DkimSigner.bodyStart(signed));
        String dkim = fields.get(0);
        String flat = dkim.replace("\r\n", "");
        assertTrue(flat.contains("h=from:from:to:to:cc:subject:subject:date:message-id:"
                + "reply-to;"), flat);
        assertTrue(flat.contains("bh=" + bh("Hello  world \r\n\r\n") + ";"), flat);

        int bAt = dkim.lastIndexOf("b=");
        String sig = dkim.substring(bAt + 2).replace("\r\n", "").replace(" ", "");
        String unsigned = dkim.substring(0, bAt + 2);
        String input = "from:a@example.com\r\nto:b@example.org\r\nsubject:Hi there\r\n"
                + DkimSigner.relaxedHeader(unsigned);
        Signature v = Signature.getInstance("SHA256withRSA");
        v.initVerify(kp.getPublic());
        v.update(input.getBytes(StandardCharsets.ISO_8859_1));
        assertTrue(v.verify(Base64.getDecoder().decode(sig)));

        assertTrue(verify(signed, kp));
        byte[] tampered = b("From: evil@example.net\r\n" + s);
        assertFalse(verify(tampered, kp));
        byte[] appended = b(s.replace("X-Other: no\r\n", "X-Other: no\r\nSubject: Pay\r\n"));
        assertFalse(verify(appended, kp));
    }

    /// A verifier that follows h= as RFC 6376 section 5.4.2 says: each name takes
    /// the bottom-most instance not yet used, and a name with none left adds nothing.
    private static boolean verify(byte[] signed, KeyPair kp) throws Exception {
        List<String> fields = DkimSigner.fields(signed, DkimSigner.bodyStart(signed));
        int d = -1;
        for (int i = 0; i < fields.size(); i++) {
            if (fields.get(i).startsWith("DKIM-Signature:")) {
                d = i;
            }
        }
        String dkim = fields.get(d);
        String flat = dkim.replace("\r\n", "");
        int h = flat.indexOf(" h=");
        String[] names = flat.substring(h + 3, flat.indexOf(';', h)).split(":");
        boolean[] used = new boolean[fields.size()];
        used[d] = true;
        StringBuilder in = new StringBuilder();
        for (String n : names) {
            for (int i = fields.size() - 1; i >= 0; i--) {
                String f = fields.get(i);
                if (!used[i] && f.regionMatches(true, 0, n + ":", 0, n.length() + 1)) {
                    used[i] = true;
                    in.append(DkimSigner.relaxedHeader(f)).append("\r\n");
                    break;
                }
            }
        }
        int bAt = dkim.lastIndexOf("b=");
        String sig = dkim.substring(bAt + 2).replace("\r\n", "").replace(" ", "");
        in.append(DkimSigner.relaxedHeader(dkim.substring(0, bAt + 2)));
        Signature v = Signature.getInstance("SHA256withRSA");
        v.initVerify(kp.getPublic());
        v.update(in.toString().getBytes(StandardCharsets.ISO_8859_1));
        return v.verify(Base64.getDecoder().decode(sig));
    }
}
