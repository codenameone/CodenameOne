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
package com.codename1.impl.javase;

import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The simulator authenticator's encodings, checked against the WebAuthn layouts a relying-party
/// library parses: a wrong byte here is a sign-in every server rejects.
class JavaSESimulatorPasskeysTest {

    @Test
    void authenticatorDataLayout() throws Exception {
        byte[] attested = {1, 2, 3};
        byte[] ad = JavaSESimulatorPasskeys.authenticatorData("example.com", 0x45, 0x01020304, attested);
        byte[] hash = MessageDigest.getInstance("SHA-256").digest("example.com".getBytes(StandardCharsets.UTF_8));
        assertArrayEquals(hash, Arrays.copyOfRange(ad, 0, 32));
        assertEquals(0x45, ad[32] & 0xff);
        assertArrayEquals(new byte[]{1, 2, 3, 4}, Arrays.copyOfRange(ad, 33, 37));
        assertArrayEquals(attested, Arrays.copyOfRange(ad, 37, 40));
        assertEquals(37, JavaSESimulatorPasskeys.authenticatorData("example.com", 5, 1, null).length);
    }

    @Test
    void coseKeyIsCanonicalEs256() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp = g.generateKeyPair();
        byte[] cose = JavaSESimulatorPasskeys.coseKey((ECPublicKey) kp.getPublic());
        // map(5), 1:2, 3:-7 (0x26), -1(0x20):1, -2(0x21): bytes(32), -3(0x22): bytes(32)
        assertEquals(0xa5, cose[0] & 0xff);
        assertArrayEquals(new byte[]{0x01, 0x02, 0x03, 0x26, 0x20, 0x01, 0x21, 0x58, 0x20},
                Arrays.copyOfRange(cose, 1, 10));
        assertEquals(0x22, cose[42] & 0xff);
        assertEquals(0x58, cose[43] & 0xff);
        assertEquals(0x20, cose[44] & 0xff);
        assertEquals(77, cose.length);
    }

    @Test
    void clientDataNamesTheRelyingPartyOrigin() {
        String cd = new String(JavaSESimulatorPasskeys.clientData("webauthn.get", "abc", "example.com"),
                StandardCharsets.UTF_8);
        assertTrue(cd.contains("\"type\":\"webauthn.get\""), cd);
        assertTrue(cd.contains("\"challenge\":\"abc\""), cd);
        assertTrue(cd.contains("\"origin\":\"https://example.com\""), cd);
    }

    @Test
    void cborHeadsUseShortestForm() {
        JavaSESimulatorPasskeys.Cbor c = new JavaSESimulatorPasskeys.Cbor();
        c.integer(23);
        c.integer(24);
        c.integer(-25);
        c.text("fmt");
        assertArrayEquals(new byte[]{0x17, 0x18, 0x18, 0x38, 0x18, 0x63, 'f', 'm', 't'}, c.toByteArray());
    }
}
