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
package com.codename1.backend.security.pki;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/// BER to DER, as far as reading a PKCS#12 file needs: indefinite lengths become
/// definite and a constructed OCTET STRING becomes the primitive one holding its
/// chunks. Windows, older JDKs and some keychain tools write PKCS#12 this way, and
/// OpenSSL and the JDK read it; [Asn1.Reader] reads DER only, so a store was
/// refused that every other reader opens.
///
/// Only for PKCS#12. Nothing here is signed over its encoding -- the MAC covers
/// the content octets, which this leaves as they were -- while an X.509
/// certificate's signature covers its exact bytes, so certificates are not
/// normalised: one that is not DER stays refused.
final class Ber {
    /// Nesting deeper than any real PKCS#12 file: a guard against a hostile one.
    private static final int MAX_DEPTH = 64;

    private Ber() {
    }

    /// `data` itself when it is already DER-shaped, else its DER form.
    static byte[] toDer(byte[] data) throws IOException {
        if (!needs(data)) {
            return data;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        int[] pos = {0};
        element(data, pos, data.length, out, 0);
        // Trailing bytes after the one top-level element are left to the DER
        // reader, which reports them, rather than silently dropped here.
        out.write(data, pos[0], data.length - pos[0]);
        return out.toByteArray();
    }

    /// Whether anything here is BER: an indefinite length or a constructed
    /// OCTET STRING anywhere. A cheap scan that never decides wrongly in the
    /// "no" direction for these two forms, which are all [#toDer] changes.
    private static boolean needs(byte[] data) {
        try {
            return scan(data, 0, data.length, 0);
        } catch (IOException malformed) {
            return false;               // the DER reader reports it properly
        }
    }

    private static boolean scan(byte[] d, int pos, int end, int depth) throws IOException {
        while (pos < end) {
            int tag = d[pos] & 0xff;
            if ((tag & 0x1f) == 0x1f) {
                return false;           // high tag numbers: not in PKCS#12
            }
            if (pos + 1 >= end) {
                throw new IOException("truncated");
            }
            if ((d[pos + 1] & 0xff) == 0x80 || tag == 0x24) {
                return true;
            }
            int[] h = header(d, pos, end);
            if ((tag & 0x20) != 0 && depth < MAX_DEPTH && scan(d, h[0], h[1], depth + 1)) {
                return true;
            }
            pos = h[1];
        }
        return false;
    }

    /// Content start and end of a definite-length element at `pos`.
    private static int[] header(byte[] d, int pos, int end) throws IOException {
        int p = pos + 1;
        int first = d[p++] & 0xff;
        int length;
        if (first < 0x80) {
            length = first;
        } else {
            int count = first & 0x7f;
            if (count == 0 || count > 4 || p + count > end) {
                throw new IOException("A BER length that cannot be read");
            }
            length = 0;
            for (int i = 0; i < count; i++) {
                length = (length << 8) | (d[p++] & 0xff);
            }
            if (length < 0) {
                throw new IOException("A BER length too large to be real");
            }
        }
        if (length > end - p) {
            throw new IOException("A BER element runs past the end of its parent");
        }
        return new int[] {p, p + length};
    }

    /// Writes the element at `pos[0]` in DER form and advances past it.
    private static void element(byte[] d, int[] pos, int end, ByteArrayOutputStream out,
                                int depth) throws IOException {
        if (depth > MAX_DEPTH) {
            throw new IOException("BER nested too deeply");
        }
        if (pos[0] + 1 >= end) {
            throw new IOException("BER ended inside a header");
        }
        int tag = d[pos[0]] & 0xff;
        if ((tag & 0x1f) == 0x1f) {
            throw new IOException("A high-numbered BER tag");
        }
        boolean constructed = (tag & 0x20) != 0;
        boolean indefinite = (d[pos[0] + 1] & 0xff) == 0x80;
        int contentStart;
        int contentEnd;
        if (indefinite) {
            if (!constructed) {
                throw new IOException("An indefinite length on a primitive BER element");
            }
            contentStart = pos[0] + 2;
            contentEnd = -1;
        } else {
            int[] h = header(d, pos[0], end);
            contentStart = h[0];
            contentEnd = h[1];
        }
        if (!constructed) {
            out.write(d, pos[0], contentEnd - pos[0]);
            pos[0] = contentEnd;
            return;
        }
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        int[] at = {contentStart};
        int limit = indefinite ? end : contentEnd;
        while (true) {
            if (indefinite) {
                if (at[0] + 1 >= limit) {
                    throw new IOException("BER ended before an end-of-contents marker");
                }
                if (d[at[0]] == 0 && d[at[0] + 1] == 0) {
                    at[0] += 2;
                    break;
                }
            } else if (at[0] >= limit) {
                break;
            }
            if (tag == 0x24) {
                // A constructed OCTET STRING: its value is its chunks' values.
                ByteArrayOutputStream chunk = new ByteArrayOutputStream();
                element(d, at, limit, chunk, depth + 1);
                byte[] c = chunk.toByteArray();
                if (c.length < 2 || c[0] != 0x04) {
                    throw new IOException("A constructed OCTET STRING holding something else");
                }
                int[] h = header(c, 0, c.length);
                content.write(c, h[0], h[1] - h[0]);
            } else {
                element(d, at, limit, content, depth + 1);
            }
        }
        pos[0] = at[0];
        out.write(tag == 0x24 ? 0x04 : tag);
        writeLength(out, content.size());
        content.writeTo(out);
    }

    private static void writeLength(ByteArrayOutputStream out, int length) {
        if (length < 0x80) {
            out.write(length);
            return;
        }
        int bytes = length < 0x100 ? 1 : length < 0x10000 ? 2 : length < 0x1000000 ? 3 : 4;
        out.write(0x80 | bytes);
        for (int i = bytes - 1; i >= 0; i--) {
            out.write(length >>> (8 * i));
        }
    }
}
