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
package com.codename1.impl.office;

import com.codename1.io.EncryptedFileException;
import com.codename1.security.Aes;
import com.codename1.security.Hash;
import com.codename1.security.Hmac;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.CRC32;

/// AES-CBC over a stream, a chunk at a time, as an OpenDocument package encrypts one entry:
/// the deflated entry, padded with 1 to 16 bytes of the pad length, chained from the entry's
/// IV, and the SHA-256 of its first KiB of deflated bytes as the manifest checksum.
final class OdfCbcStreams { //NOPMD MissingStaticMethodInNonInstantiatableClass - a holder of the two nested streams, which OdfCrypto and ClipSource construct
    private static final int CHUNK = 65536;

    private OdfCbcStreams() {
    }

    /// Encrypts what is written into it; [#finish()] pads the last block. The cipher text
    /// goes to `out` when one is given, and is counted and CRC'd either way, which is what a
    /// stored ZIP entry needs before its header.
    static final class Encrypting extends OutputStream {
        private final byte[] key;
        private final byte[] iv = new byte[16];
        private final OutputStream out;
        private final CRC32 crc = new CRC32();
        private final byte[] buf = new byte[CHUNK];
        private final byte[] first = new byte[1024];
        private int firstLength;
        private int fill;
        private long count;

        Encrypting(byte[] key, byte[] iv, OutputStream out) {
            this.key = key;
            System.arraycopy(iv, 0, this.iv, 0, 16);
            this.out = out;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (firstLength < first.length) {
                int n = Math.min(len, first.length - firstLength);
                System.arraycopy(b, off, first, firstLength, n);
                firstLength += n;
            }
            while (len > 0) {
                int n = Math.min(len, buf.length - fill);
                System.arraycopy(b, off, buf, fill, n);
                fill += n;
                off += n;
                len -= n;
                if (fill == buf.length) {
                    emit();
                }
            }
        }

        private void emit() throws IOException {
            byte[] plain = new byte[fill];
            System.arraycopy(buf, 0, plain, 0, fill);
            byte[] enc = Aes.cbcEncrypt(key, iv, plain);
            System.arraycopy(enc, enc.length - 16, iv, 0, 16);
            crc.update(enc, 0, enc.length);
            count += enc.length;
            if (out != null) {
                out.write(enc, 0, enc.length);
            }
            fill = 0;
        }

        /// Pads and encrypts the last block. `fill` is below a whole chunk here, and a chunk
        /// is a whole number of blocks, so the padding always fits.
        void finish() throws IOException {
            int pad = 16 - fill % 16;
            for (int i = 0; i < pad; i++) {
                buf[fill++] = (byte) pad;
            }
            emit();
        }

        @Override
        public void close() {
            // the ZIP it writes into stays open; finish() ends the entry's cipher text
        }

        long count() {
            return count;
        }

        long crc() {
            return crc.getValue();
        }

        byte[] checksum() {
            byte[] f = new byte[firstLength];
            System.arraycopy(first, 0, f, 0, firstLength);
            return Hash.sha256(f);
        }
    }

    /// Decrypts an entry's cipher text, strips its padding and checks the first KiB against
    /// the manifest checksum, yielding the deflated entry.
    static final class Decrypting extends InputStream {
        private final InputStream in;
        private final byte[] key;
        private final byte[] iv = new byte[16];
        private final byte[] expected;
        private final byte[] first = new byte[1024];
        private int firstLength;
        private boolean checked;
        private byte[] held;
        private byte[] ready = new byte[0];
        private int pos;
        private boolean eof;

        Decrypting(InputStream in, byte[] key, byte[] iv, byte[] expected) {
            this.in = in;
            this.key = key;
            System.arraycopy(iv, 0, this.iv, 0, 16);
            this.expected = expected;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            while (pos >= ready.length) {
                if (eof) {
                    return -1;
                }
                fill();
            }
            int n = Math.min(len, ready.length - pos);
            System.arraycopy(ready, pos, b, off, n);
            pos += n;
            return n;
        }

        private void fill() throws IOException {
            byte[] chunk = new byte[CHUNK];
            int n = 0;
            while (n < chunk.length) {
                int r = in.read(chunk, n, chunk.length - n);
                if (r < 0) {
                    break;
                }
                n += r;
            }
            if (n % 16 != 0) {
                throw new IOException("The encrypted media is damaged");
            }
            byte[] out;
            if (n == 0) {
                eof = true;
                if (held == null) {
                    throw new IOException("The encrypted media is damaged");
                }
                int pad = held[15] & 0xff;
                if (pad < 1 || pad > 16) {
                    throw new EncryptedFileException("The password is incorrect", true);
                }
                out = new byte[16 - pad];
                System.arraycopy(held, 0, out, 0, out.length);
                held = null;
            } else {
                byte[] enc = chunk;
                if (n < chunk.length) {
                    enc = new byte[n];
                    System.arraycopy(chunk, 0, enc, 0, n);
                }
                byte[] dec = Aes.cbcDecrypt(key, iv, enc);
                System.arraycopy(enc, n - 16, iv, 0, 16);
                int lead = held == null ? 0 : 16;
                out = new byte[lead + n - 16];
                if (held != null) {
                    System.arraycopy(held, 0, out, 0, 16);
                }
                System.arraycopy(dec, 0, out, lead, n - 16);
                held = new byte[16];
                System.arraycopy(dec, n - 16, held, 0, 16);
                if (n < chunk.length) {
                    // the source ended inside this chunk: finish here, so that an entry
                    // shorter than the checked KiB is compared with its checksum before any
                    // of it is handed out, rather than on the read after
                    out = withLastBlock(out);
                }
            }
            check(out);
            ready = out;
            pos = 0;
        }

        // appends the held last block without its padding and marks the end of the entry
        private byte[] withLastBlock(byte[] out) throws IOException {
            int pad = held[15] & 0xff;
            if (pad < 1 || pad > 16) {
                throw new EncryptedFileException("The password is incorrect", true);
            }
            byte[] all = new byte[out.length + 16 - pad];
            System.arraycopy(out, 0, all, 0, out.length);
            System.arraycopy(held, 0, all, out.length, 16 - pad);
            held = null;
            eof = true;
            return all;
        }

        private void check(byte[] out) throws IOException {
            if (checked) {
                return;
            }
            int n = Math.min(out.length, first.length - firstLength);
            System.arraycopy(out, 0, first, firstLength, n);
            firstLength += n;
            if (firstLength == first.length || eof) {
                checked = true;
                byte[] f = new byte[firstLength];
                System.arraycopy(first, 0, f, 0, firstLength);
                if (!Hmac.constantTimeEquals(Hash.sha256(f), expected)) {
                    throw new EncryptedFileException("The password is incorrect", true);
                }
            }
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}
