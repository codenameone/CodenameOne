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
package com.codename1.impl.office;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The streaming Agile encryption writes the same streams as the in-memory one, for
/// packages around the segment and mini-stream sizes and one large enough to need a
/// DIFAT, and the result opens with its password and passes the integrity check.
class StreamingCryptoTest extends UITestBase {
    private static final byte[] KEY_SALT = fixed(16, 1);
    private static final byte[] PW_SALT = fixed(16, 2);
    private static final byte[] SECRET = fixed(32, 3);
    private static final byte[] VERIFIER = fixed(16, 4);
    private static final byte[] HMAC_KEY = fixed(64, 5);

    private static byte[] fixed(int n, int seed) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) (seed * 37 + i * 11);
        }
        return b;
    }

    private static byte[] pkg(int n) {
        byte[] b = new byte[n];
        long s = n;
        for (int i = 0; i < n; i++) {
            s = s * 6364136223846793005L + 1442695040888963407L;
            b[i] = (byte) (s >>> 56);
        }
        return b;
    }

    private static void same(int size) throws IOException {
        byte[] plain = pkg(size);
        byte[] whole = OoxmlCrypto.encrypt(plain, "pw", KEY_SALT, PW_SALT, SECRET, VERIFIER, HMAC_KEY, 50);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        OoxmlCrypto.encrypt(new ByteArrayInputStream(plain), size, out, "pw", KEY_SALT, PW_SALT, SECRET, VERIFIER,
                HMAC_KEY, 50);
        byte[] streamed = out.toByteArray();
        assertEquals(0, streamed.length % 512, "size " + size);
        Map<String, byte[]> a = CompoundFile.read(whole);
        Map<String, byte[]> b = CompoundFile.read(streamed);
        assertEquals(a.keySet(), b.keySet(), "size " + size);
        for (String k : a.keySet()) {
            assertArrayEquals(a.get(k), b.get(k), k + " at size " + size);
        }
        assertArrayEquals(plain, OoxmlCrypto.decrypt(streamed, "pw"), "size " + size);
    }

    @Test
    void streamingMatchesInMemoryAroundTheSegmentSize() throws IOException {
        int[] sizes = {0, 1, 4095, 4096, 4097, 8191, 8192, 70000};
        for (int s : sizes) {
            same(s);
        }
    }

    @Test
    void streamingPastOneHundredNineFatSectorsUsesTheDifat() throws IOException {
        // 109 FAT sectors map 109 * 128 sectors of 512 bytes, about 7.1 MB
        same(7 * 1024 * 1024 + 600 * 1024 + 3);
    }

    @Test
    void wrongPasswordIsRefused() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] plain = pkg(9000);
        OoxmlCrypto.encrypt(new ByteArrayInputStream(plain), plain.length, out, "right");
        boolean refused = false;
        try {
            OoxmlCrypto.decrypt(out.toByteArray(), "wrong");
        } catch (IOException e) {
            refused = true;
        }
        assertTrue(refused);
    }
}
