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
package com.codename1.backend.security.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/// Known-answer vectors for the hand-written derivation cores, called at
/// package level: RFC 9106 section 5 (argon2d, argon2i and argon2id, version
/// 19, four lanes, 32 KiB, three passes, with a secret and associated data)
/// and RFC 7914 section 12 (scrypt).
class MemoryHardKnownAnswerTest {

    private static byte[] fill(int length, int value) {
        byte[] out = new byte[length];
        for (int i = 0; i < length; i++) {
            out[i] = (byte) value;
        }
        return out;
    }

    private static String hex(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (byte b : data) {
            sb.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
        }
        return sb.toString();
    }

    /// Hashes stored before RFC 9106 carry version 1.0, which overwrites memory where the
    /// later one combines with it. The values are those of the reference implementation.
    @Test
    void argon2ReadsTheOlderVersion() {
        byte[] password = HashText.utf8("password");
        byte[] salt = HashText.utf8("somesalt");
        assertEquals("fd4dd83d762c49bdeaf57c47bdcd0c2f1babf863fdeb490df63ede9975fccf06",
                hex(com.codename1.security.Argon2.hash(1, 0x10, password, salt, null, null, 2, 256, 1, 32)));
        assertEquals("89e9029f4637b295beb027056a7336c414fadd43f6b208645281cb214a56452f",
                hex(com.codename1.security.Argon2.hash(1, 0x13, password, salt, null, null, 2, 256, 1, 32)));
    }

    private static String rfc9106(int type) {
        return hex(com.codename1.security.Argon2.hash(type, 0x13, fill(32, 1), fill(16, 2), fill(8, 3),
                fill(12, 4), 3, 32, 4, 32));
    }

    @Test
    void argon2dRfc9106() {
        assertEquals("512b391b6f1162975371d30919734294f868e3be3984f3c1a13a4db9fabe4acb",
                rfc9106(Argon2PasswordEncoder.ARGON2_D));
    }

    @Test
    void argon2iRfc9106() {
        assertEquals("c814d9d1dc7f37aa13f0d77f2494bda1c8de6b016dd388d29952a4c4672b6ce8",
                rfc9106(Argon2PasswordEncoder.ARGON2_I));
    }

    @Test
    void argon2idRfc9106() {
        assertEquals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659",
                rfc9106(Argon2PasswordEncoder.ARGON2_ID));
    }

    private static String scrypt(String password, String salt, long n, int r, int p) {
        return hex(SCryptPasswordEncoder.scrypt(HashText.utf8(password), HashText.utf8(salt), n, r, p, 64));
    }

    @Test
    void scryptRfc7914Empty() {
        assertEquals("77d6576238657b203b19ca42c18a0497f16b4844e3074ae8dfdffa3fede2144"
                + "2fcd0069ded0948f8326a753a0fc81f17e8d3e0fb2e0d3628cf35e20c38d18906",
                scrypt("", "", 16, 1, 1));
    }

    @Test
    void scryptRfc7914NaCl() {
        assertEquals("fdbabe1c9d3472007856e7190d01e9fe7c6ad7cbc8237830e77376634b373162"
                + "2eaf30d92e22a3886ff109279d9830dac727afb94a83ee6d8360cbdfa2cc0640",
                scrypt("password", "NaCl", 1024, 8, 16));
    }

    @Test
    void scryptRfc7914SodiumChloride() {
        assertEquals("7023bdcb3afd7348461c06cd81fd38ebfda8fbba904f8e3ea9b543f6545da1f2"
                + "d5432955613f0fcf62d49705242a9af9e61e85dc0d651e40dfcf017b45575887",
                scrypt("pleaseletmein", "SodiumChloride", 16384, 8, 1));
    }
}
