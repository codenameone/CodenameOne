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
package com.codename1.backend.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.security.crypto.Argon2PasswordEncoder;
import com.codename1.backend.security.crypto.DelegatingPasswordEncoder;
import com.codename1.backend.security.crypto.PasswordEncoder;
import com.codename1.backend.security.crypto.PasswordEncoderFactories;
import com.codename1.backend.security.crypto.SCryptPasswordEncoder;
import org.junit.jupiter.api.Test;

/// argon2 and scrypt are written by hand in this runtime. This class holds the
/// encoders to the argon2 reference implementation's encoded hash, to scrypt
/// rows CPython's OpenSSL scrypt wrote in Werkzeug's and Django's layouts, and
/// to round trips in every layout, Spring's included; the RFC 9106 and RFC 7914
/// known-answer vectors for the derivation cores are in
/// `crypto.MemoryHardKnownAnswerTest`.
class MemoryHardPasswordEncoderTest {
    @Test
    void argon2ReadsTheReferenceImplementationsVector() {
        // argon2 reference CLI: echo -n password | argon2 somesalt -i -t 2 -m 16 -p 1
        String phc = "$argon2i$v=19$m=65536,t=2,p=1$c29tZXNhbHQ$"
                + "wWKIMhR9lyDFvRz9YTZweHKfbftvj+qf+YFY4NeBbtA";
        Argon2PasswordEncoder encoder = new Argon2PasswordEncoder();
        assertTrue(encoder.matches("password", phc));
        assertFalse(encoder.matches("passwore", phc));
        assertTrue(encoder.upgradeEncoding(phc), "argon2i moves to argon2id");
    }

    @Test
    void argon2RoundTripsInBothLayouts() {
        Argon2PasswordEncoder phc = new Argon2PasswordEncoder(16, 32, 2, 1024, 2);
        String hash = phc.encode("s3cret");
        assertTrue(hash.startsWith("$argon2id$v=19$m=1024,t=2,p=2$"));
        assertTrue(phc.matches("s3cret", hash));
        assertFalse(phc.matches("s3cres", hash));
        assertFalse(phc.upgradeEncoding(hash));

        Argon2PasswordEncoder django = new Argon2PasswordEncoder(
                Argon2PasswordEncoder.Format.DJANGO, 16, 32, 2, 1024, 2);
        String row = django.encode("s3cret");
        assertTrue(row.startsWith("argon2$argon2id$"));
        assertTrue(django.matches("s3cret", row));
        assertFalse(phc.isReadable(row));
    }

    @Test
    void argon2RefusesCostBeyondTheLimit() {
        Argon2PasswordEncoder encoder = new Argon2PasswordEncoder();
        encoder.setMaxMemory(1024);
        String big = "$argon2id$v=19$m=4096,t=1,p=1$c29tZXNhbHQ$"
                + "wWKIMhR9lyDFvRz9YTZweHKfbftvj+qf+YFY4NeBbtA";
        assertFalse(encoder.isReadable(big));
        assertFalse(encoder.matches("password", big));
    }

    @Test
    void scryptReadsWerkzeugAndDjangoRows() {
        String werkzeug = "scrypt:16384:8:1$Xr9tq2LmPz$8b2d06626b03097c56a70357ae240358f5a62f97"
                + "73a98a074a6f195e4c37d86ae87830fdac3757452f74b0d947951f023d52dbf64bd210c7cc146c"
                + "9715c7f4ee";
        String django = "scrypt$16384$Xr9tq2LmPz$8$1$iy0GYmsDCXxWpwNXriQDWPWmL5dzqYoHSm8ZXkw32G"
                + "roeDD9rDdXRS90sNlHlR8CPVLb9kvSEMfMFGyXFcf07g==";
        SCryptPasswordEncoder w = new SCryptPasswordEncoder(SCryptPasswordEncoder.Format.WERKZEUG);
        SCryptPasswordEncoder d = new SCryptPasswordEncoder(SCryptPasswordEncoder.Format.DJANGO);
        assertTrue(w.matches("correct horse", werkzeug));
        assertFalse(w.matches("correct horsf", werkzeug));
        assertTrue(d.matches("correct horse", django));
        assertFalse(w.isReadable(django));
    }

    @Test
    void scryptRoundTripsInEveryLayout() {
        for (SCryptPasswordEncoder.Format format : SCryptPasswordEncoder.Format.values()) {
            SCryptPasswordEncoder encoder = new SCryptPasswordEncoder(format, 1024, 8, 1, 32, 16);
            String hash = encoder.encode("pw");
            assertTrue(encoder.matches("pw", hash), format + ": " + hash);
            assertFalse(encoder.matches("px", hash), format.toString());
        }
    }

    @Test
    void scryptRefusesMemoryBeyondTheLimit() {
        SCryptPasswordEncoder encoder = new SCryptPasswordEncoder(SCryptPasswordEncoder.Format.WERKZEUG);
        encoder.setMaxMemory(1024 * 1024);
        assertFalse(encoder.isReadable("scrypt:1048576:8:1$salt$" + repeat("ab", 64)));
    }

    @Test
    void theDefaultDelegatingEncoderVerifiesSpringsArgon2AndScrypt() {
        PasswordEncoder delegating = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        String argon = "{argon2}" + new Argon2PasswordEncoder(16, 32, 1, 256, 1).encode("pw");
        String scrypt = "{scrypt}" + new SCryptPasswordEncoder(1024, 8, 1, 32, 16).encode("pw");
        assertTrue(delegating.matches("pw", argon));
        assertTrue(delegating.matches("pw", scrypt));
        assertTrue(delegating.upgradeEncoding(argon));
        assertTrue(((DelegatingPasswordEncoder) delegating).isSupported(scrypt));
        assertEquals(false, delegating.matches("px", scrypt));
    }

    private static String repeat(String text, int count) {
        StringBuilder sb = new StringBuilder();
        for (int iter = 0 ; iter < count ; iter++) {
            sb.append(text);
        }
        return sb.toString();
    }

    @Test
    void argon2VerifiesHashesOfManyLanes() {
        Argon2PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 256, 2048, 1);
        encoder.setMaxParallelism(300);
        // written by the encoder before it shared the client's implementation
        assertTrue(encoder.matches("wide lanes", "$argon2id$v=19$m=2048,t=1,p=256$LPDSGf4Cids70G1j/Ph4Mg"
                + "$+KIl0kiZ9rZ9vGqUDft/rQ/e5WtYhoptSR5AOdlGEEE"));
        assertTrue(encoder.matches("wide lanes", encoder.encode("wide lanes")));
    }
}
