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
package com.codename1.backend.h2;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/// HPACK against the RFC 7541 Appendix C examples, plus the refusals the RFC
/// requires and a randomized encoder/decoder round trip.
class HpackTest {

    private static byte[] hex(String s) {
        String h = s.replace(" ", "");
        byte[] out = new byte[h.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        }
        return out;
    }

    private static List<String> decode(Hpack.Decoder d, String hex) throws Exception {
        byte[] b = hex(hex);
        return d.decode(b, 0, b.length);
    }

    @Test
    void rfcC4RequestsWithHuffman() throws Exception {
        Hpack.Decoder d = new Hpack.Decoder(4096, 1 << 20);
        assertEquals(Arrays.asList(":method", "GET", ":scheme", "http", ":path", "/",
                ":authority", "www.example.com"),
                decode(d, "8286 8441 8cf1 e3c2 e5f2 3a6b a0ab 90f4 ff"));
        assertEquals(57, d.tableSize());
        assertEquals(Arrays.asList(":method", "GET", ":scheme", "http", ":path", "/",
                ":authority", "www.example.com", "cache-control", "no-cache"),
                decode(d, "8286 84be 5886 a8eb 1064 9cbf"));
        assertEquals(110, d.tableSize());
        assertEquals(Arrays.asList(":method", "GET", ":scheme", "https", ":path", "/index.html",
                ":authority", "www.example.com", "custom-key", "custom-value"),
                decode(d, "8287 85bf 4088 25a8 49e9 5ba9 7d7f 8925 a849 e95b b8e8 b4bf"));
        assertEquals(164, d.tableSize());
    }

    @Test
    void rfcC2LiteralForms() throws Exception {
        // C.2.1 literal with indexing, C.2.2 without, C.2.3 never indexed, C.2.4 indexed.
        Hpack.Decoder d = new Hpack.Decoder(4096, 1 << 20);
        assertEquals(Arrays.asList("custom-key", "custom-header"),
                decode(d, "400a 6375 7374 6f6d 2d6b 6579 0d63 7573 746f 6d2d 6865 6164 6572"));
        assertEquals(55, d.tableSize());
        Hpack.Decoder d2 = new Hpack.Decoder(4096, 1 << 20);
        assertEquals(Arrays.asList(":path", "/sample/path"),
                decode(d2, "040c 2f73 616d 706c 652f 7061 7468"));
        assertEquals(0, d2.tableSize());
        assertEquals(Arrays.asList("password", "secret"),
                decode(d2, "1008 7061 7373 776f 7264 0673 6563 7265 74"));
        assertEquals(Arrays.asList(":method", "GET"), decode(d2, "82"));
    }

    @Test
    void evictionUnderSmallTable() throws Exception {
        Hpack.Decoder d = new Hpack.Decoder(60, 1 << 20);
        decode(d, "400a 6375 7374 6f6d 2d6b 6579 0d63 7573 746f 6d2d 6865 6164 6572");
        assertEquals(55, d.tableSize());
        // Same entry again evicts the first: still 55.
        decode(d, "400a 6375 7374 6f6d 2d6b 6579 0d63 7573 746f 6d2d 6865 6164 6572");
        assertEquals(55, d.tableSize());
        assertEquals(Arrays.asList("custom-key", "custom-header"), decode(d, "be"));
        assertThrows(Hpack.CompressionException.class, () -> decode(d, "bf"));
    }

    @Test
    void refusals() {
        Hpack.Decoder d = new Hpack.Decoder(4096, 1 << 20);
        assertThrows(Hpack.CompressionException.class, () -> decode(d, "80"));
        assertThrows(Hpack.CompressionException.class, () -> decode(d, "ff ff ff ff ff 0f"));
        assertThrows(Hpack.CompressionException.class, () -> decode(d, "3fe2 1f"));
        assertThrows(Hpack.CompressionException.class, () -> decode(d, "82 20"));
        // Huffman string "a" padded with zeros instead of ones.
        assertThrows(Hpack.CompressionException.class, () -> decode(d, "0001 0081 00"));
        // Eight bits of padding.
        assertThrows(Hpack.CompressionException.class, () -> decode(d, "0001 6182 1fff"));
        // EOS inside a string.
        assertThrows(Hpack.CompressionException.class, () -> decode(d, "0001 6184 ffff ffff"));
        assertThrows(Hpack.CompressionException.class, () -> decode(d, "0001 6105 61"));
        Hpack.Decoder small = new Hpack.Decoder(4096, 40);
        assertThrows(Hpack.HeaderListTooLargeException.class,
                () -> decode(small, "8286"));
    }

    @Test
    void randomRoundTrip() throws Exception {
        Random r = new Random(5);
        Hpack.Encoder e = new Hpack.Encoder();
        Hpack.Decoder d = new Hpack.Decoder(4096, 1 << 24);
        for (int iter = 0; iter < 500; iter++) {
            List<String> h = new ArrayList<String>();
            int n = r.nextInt(8);
            for (int i = 0; i < n; i++) {
                String[] s = Hpack.STATIC_TABLE[r.nextInt(Hpack.STATIC_TABLE.length)];
                h.add(r.nextBoolean() ? s[0] : "x-" + iter + "-" + i);
                StringBuilder v = new StringBuilder();
                int len = r.nextInt(40);
                for (int k = 0; k < len; k++) {
                    v.append((char) r.nextInt(256));
                }
                h.add(r.nextInt(4) == 0 ? s[1] : v.toString());
            }
            if (iter % 50 == 0) {
                e.peerTableSizeChanged();
            }
            byte[] block = e.encode(h);
            assertEquals(h, d.decode(block, 0, block.length));
        }
    }
}
