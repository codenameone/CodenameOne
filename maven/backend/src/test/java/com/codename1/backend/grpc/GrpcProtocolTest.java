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
package com.codename1.backend.grpc;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The gRPC framing and header encodings, driven byte by byte.
class GrpcProtocolTest {

    private static byte[] bytes(int n, int seed) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) (i * 31 + seed);
        }
        return b;
    }

    @Test
    void framesSplitAtEveryByteBoundaryReassemble() {
        byte[] a = bytes(300, 1);
        byte[] b = new byte[0];
        byte[] c = bytes(70000, 7);
        byte[] wire = concat(GrpcFrames.frame(a), GrpcFrames.frame(b), GrpcFrames.frame(c, true));
        for (int chunk = 1; chunk <= 13; chunk++) {
            GrpcFrames.Decoder d = new GrpcFrames.Decoder(GrpcFrames.DEFAULT_MAX_MESSAGE, true);
            List<byte[]> got = new ArrayList<byte[]>();
            for (int pos = 0; pos < wire.length; pos += chunk) {
                got.addAll(d.feed(wire, pos, Math.min(chunk, wire.length - pos)));
            }
            assertEquals(3, got.size(), "chunk " + chunk);
            assertArrayEquals(a, got.get(0));
            assertArrayEquals(b, got.get(1));
            assertArrayEquals(c, got.get(2));
            assertTrue(d.isIdle());
        }
    }

    @Test
    void wholeStreamInOneFeed() {
        byte[] wire = concat(GrpcFrames.frame(bytes(5, 2)), GrpcFrames.frame(bytes(9, 3)));
        assertEquals(2, new GrpcFrames.Decoder(100, false).feed(wire, 0, wire.length).size());
    }

    @Test
    void partialMessageIsNotIdle() {
        byte[] wire = GrpcFrames.frame(bytes(10, 0));
        GrpcFrames.Decoder d = new GrpcFrames.Decoder(100, false);
        assertTrue(d.feed(wire, 0, 7).isEmpty());
        assertFalse(d.isIdle());
    }

    @Test
    void oversizedLengthRefusedBeforeAllocating() {
        byte[] prefix = {0, (byte) 0x7f, (byte) 0xff, (byte) 0xff, (byte) 0xff};
        GrpcException e = assertThrows(GrpcException.class,
                () -> new GrpcFrames.Decoder(1024, false).feed(prefix, 0, 5));
        assertEquals(GrpcStatus.RESOURCE_EXHAUSTED, e.getStatus());
    }

    @Test
    void compressedWithoutNegotiationIsInternal() {
        byte[] wire = GrpcFrames.frame(bytes(10, 0), true);
        GrpcException e = assertThrows(GrpcException.class,
                () -> new GrpcFrames.Decoder(1024, false).feed(wire, 0, wire.length));
        assertEquals(GrpcStatus.INTERNAL, e.getStatus());
    }

    @Test
    void reservedFlagIsInternal() {
        byte[] wire = {2, 0, 0, 0, 0};
        assertEquals(GrpcStatus.INTERNAL, assertThrows(GrpcException.class,
                () -> new GrpcFrames.Decoder(1024, true).feed(wire, 0, 5)).getStatus());
    }

    @Test
    void gzipBombBoundedAfterInflation() {
        byte[] wire = GrpcFrames.frame(new byte[100000], true);
        assertTrue(wire.length < 2000);
        assertEquals(GrpcStatus.RESOURCE_EXHAUSTED, assertThrows(GrpcException.class,
                () -> new GrpcFrames.Decoder(50000, true).feed(wire, 0, wire.length)).getStatus());
    }

    @Test
    void timeouts() {
        assertEquals(1500000000L, GrpcMetadata.parseTimeoutNanos("1500m"));
        assertEquals(60000000000L, GrpcMetadata.parseTimeoutNanos("1M"));
        assertEquals(3600000000000L, GrpcMetadata.parseTimeoutNanos("1H"));
        assertEquals(2000L, GrpcMetadata.parseTimeoutNanos("2u"));
        assertEquals(7L, GrpcMetadata.parseTimeoutNanos("7n"));
        assertEquals(10000000000L, GrpcMetadata.parseTimeoutNanos("10S"));
        assertEquals(-1, GrpcMetadata.parseTimeoutNanos("123456789S"));
        assertEquals(-1, GrpcMetadata.parseTimeoutNanos("10s"));
        assertEquals(-1, GrpcMetadata.parseTimeoutNanos("S"));
        assertEquals(-1, GrpcMetadata.parseTimeoutNanos(null));
        assertEquals("250m", GrpcMetadata.formatTimeoutMillis(250));
        assertEquals("1m", GrpcMetadata.formatTimeoutMillis(0));
        assertEquals("100000S", GrpcMetadata.formatTimeoutMillis(100000000L));
        String max = GrpcMetadata.formatTimeoutMillis(Long.MAX_VALUE / 2);
        assertTrue(GrpcMetadata.parseTimeoutNanos(max) > 0, max);
    }

    @Test
    void statusMessageRoundTrip() {
        String m = "bad 100% \u00e9t\u00e9\n\u4e2d";
        String enc = GrpcMetadata.encodeMessage(m);
        for (int i = 0; i < enc.length(); i++) {
            char c = enc.charAt(i);
            assertTrue(c >= 0x20 && c <= 0x7e, enc);
        }
        assertEquals(m, GrpcMetadata.decodeMessage(enc));
        assertEquals("50%", GrpcMetadata.decodeMessage("50%"));
        assertEquals("a%zzb", GrpcMetadata.decodeMessage("a%zzb"));
        assertEquals("", GrpcMetadata.encodeMessage(null));
    }

    @Test
    void binaryMetadata() {
        assertTrue(GrpcMetadata.isBinary("trace-BIN"));
        assertFalse(GrpcMetadata.isBinary("-bin"));
        assertFalse(GrpcMetadata.isBinary("binary"));
        for (int n = 0; n < 8; n++) {
            byte[] b = bytes(n, n);
            String enc = GrpcMetadata.encodeBinary(b);
            assertFalse(enc.endsWith("="));
            assertArrayEquals(b, GrpcMetadata.decodeBinary(enc));
            assertArrayEquals(b, GrpcMetadata.decodeBinary(java.util.Base64.getEncoder().encodeToString(b)));
        }
        assertNull(GrpcMetadata.decodeBinary("abcde"));
    }

    @Test
    void statusCodes() {
        assertEquals("UNAVAILABLE", GrpcStatus.name(14));
        assertEquals("CODE_99", GrpcStatus.name(99));
        assertEquals(GrpcStatus.UNIMPLEMENTED, GrpcStatus.fromHttpStatus(404));
        assertEquals(GrpcStatus.UNKNOWN, GrpcStatus.parse("1x"));
        assertEquals(5, GrpcStatus.parse("5"));
    }

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) {
            n += p.length;
        }
        byte[] out = new byte[n];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }
}
