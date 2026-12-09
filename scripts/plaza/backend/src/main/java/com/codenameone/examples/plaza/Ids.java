/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza;

import com.codename1.backend.Crypto;

import java.io.IOException;

/// Identifiers, and secrets made of random bytes.
public final class Ids {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private Ids() {
    }

    private static long lastMillis;
    private static int sequence;

    /// A new identifier, 32 hex digits that sort in the order they were made:
    /// 12 of milliseconds since the epoch, 4 of a sequence within that
    /// millisecond, and 16 random. Sorting by id is therefore sorting by time,
    /// with a stable answer for two made in the same millisecond -- which is
    /// what lets a feed page by `before=<id>` with no OFFSET, and what keeps
    /// two events of one request in the order they happened. The random half
    /// keeps ids unguessable, and no table needs a generated key, which every
    /// database spells its own way.
    ///
    /// The sequence is per process: ids two servers make in the same
    /// millisecond sort by their random half, which is as good an order as
    /// two clocks can give.
    public static String next() throws IOException {
        long now = System.currentTimeMillis();
        int seq;
        synchronized (Ids.class) {
            if (now <= lastMillis) {
                // The same millisecond, or a clock stepped back: stay on the
                // last one and count, so ids never go backwards here.
                now = lastMillis;
                sequence++;
                if (sequence > 0xffff) {
                    now++;
                    sequence = 0;
                }
            } else {
                sequence = 0;
            }
            lastMillis = now;
            seq = sequence;
        }
        StringBuilder out = new StringBuilder(32);
        String time = Long.toHexString(now);
        for (int iter = time.length(); iter < 12; iter++) {
            out.append('0');
        }
        out.append(time);
        String count = Integer.toHexString(seq);
        for (int iter = count.length(); iter < 4; iter++) {
            out.append('0');
        }
        out.append(count).append(hex(Crypto.randomBytes(8)));
        return out.toString();
    }

    public static String hex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int iter = 0; iter < bytes.length; iter++) {
            out[iter * 2] = HEX[(bytes[iter] >> 4) & 0xf];
            out[iter * 2 + 1] = HEX[bytes[iter] & 0xf];
        }
        return new String(out);
    }

    /// The SHA-256 of `text`, in hex. What is stored in place of a secret that
    /// only ever needs to be compared.
    public static String sha256(String text) throws IOException {
        return hex(Crypto.sha256(text.getBytes("UTF-8")));
    }
}
