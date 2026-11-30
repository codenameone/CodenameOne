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

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/// HPACK, RFC 7541: the header compression of HTTP/2, for the Java SE runtime.
///
/// The packaged binary uses nghttp2 and libcurl, which bring their own. This is
/// the dev-loop and test twin, so it is written to refuse everything the RFC
/// says a decoder must refuse, the way those libraries do, rather than to be
/// lenient:
///
/// - An integer that overflows is a compression error, never a wrapped value.
/// - Huffman padding longer than seven bits, padding that is not all ones, or
///   an EOS symbol inside a string is a compression error (5.2).
/// - A dynamic table size update above the limit the decoder advertised is an
///   error, and one is only allowed at the start of a header block (4.2).
/// - The decoded header list is bounded (`SETTINGS_MAX_HEADER_LIST_SIZE`), counted
///   as the RFC counts it: name plus value plus 32 per field.
///
/// Header names and values are carried as one char per octet (ISO-8859-1),
/// as the native HTTP/2 layer does, so a value round-trips byte for byte.
///
/// The encoder never adds to its dynamic table. That is always valid and costs
/// some compression; for the dev loop correctness is what matters.
public final class Hpack {
    /// The cost the RFC adds to every entry, for table and list size accounting.
    static final int ENTRY_OVERHEAD = 32;

    static final String[][] STATIC_TABLE = {
        {":authority", ""}, {":method", "GET"}, {":method", "POST"}, {":path", "/"},
        {":path", "/index.html"}, {":scheme", "http"}, {":scheme", "https"},
        {":status", "200"}, {":status", "204"}, {":status", "206"}, {":status", "304"},
        {":status", "400"}, {":status", "404"}, {":status", "500"},
        {"accept-charset", ""}, {"accept-encoding", "gzip, deflate"},
        {"accept-language", ""}, {"accept-ranges", ""}, {"accept", ""},
        {"access-control-allow-origin", ""}, {"age", ""}, {"allow", ""},
        {"authorization", ""}, {"cache-control", ""}, {"content-disposition", ""},
        {"content-encoding", ""}, {"content-language", ""}, {"content-length", ""},
        {"content-location", ""}, {"content-range", ""}, {"content-type", ""},
        {"cookie", ""}, {"date", ""}, {"etag", ""}, {"expect", ""}, {"expires", ""},
        {"from", ""}, {"host", ""}, {"if-match", ""}, {"if-modified-since", ""},
        {"if-none-match", ""}, {"if-range", ""}, {"if-unmodified-since", ""},
        {"last-modified", ""}, {"link", ""}, {"location", ""}, {"max-forwards", ""},
        {"proxy-authenticate", ""}, {"proxy-authorization", ""}, {"range", ""},
        {"referer", ""}, {"refresh", ""}, {"retry-after", ""}, {"server", ""},
        {"set-cookie", ""}, {"strict-transport-security", ""},
        {"transfer-encoding", ""}, {"user-agent", ""}, {"vary", ""}, {"via", ""},
        {"www-authenticate", ""}
    };

    private static final int[] CODES = {
        0x1ff8, 0x7fffd8, 0xfffffe2, 0xfffffe3, 0xfffffe4, 0xfffffe5,
        0xfffffe6, 0xfffffe7, 0xfffffe8, 0xffffea, 0x3ffffffc, 0xfffffe9,
        0xfffffea, 0x3ffffffd, 0xfffffeb, 0xfffffec, 0xfffffed, 0xfffffee,
        0xfffffef, 0xffffff0, 0xffffff1, 0xffffff2, 0x3ffffffe, 0xffffff3,
        0xffffff4, 0xffffff5, 0xffffff6, 0xffffff7, 0xffffff8, 0xffffff9,
        0xffffffa, 0xffffffb, 0x14, 0x3f8, 0x3f9, 0xffa,
        0x1ff9, 0x15, 0xf8, 0x7fa, 0x3fa, 0x3fb,
        0xf9, 0x7fb, 0xfa, 0x16, 0x17, 0x18,
        0x0, 0x1, 0x2, 0x19, 0x1a, 0x1b,
        0x1c, 0x1d, 0x1e, 0x1f, 0x5c, 0xfb,
        0x7ffc, 0x20, 0xffb, 0x3fc, 0x1ffa, 0x21,
        0x5d, 0x5e, 0x5f, 0x60, 0x61, 0x62,
        0x63, 0x64, 0x65, 0x66, 0x67, 0x68,
        0x69, 0x6a, 0x6b, 0x6c, 0x6d, 0x6e,
        0x6f, 0x70, 0x71, 0x72, 0xfc, 0x73,
        0xfd, 0x1ffb, 0x7fff0, 0x1ffc, 0x3ffc, 0x22,
        0x7ffd, 0x3, 0x23, 0x4, 0x24, 0x5,
        0x25, 0x26, 0x27, 0x6, 0x74, 0x75,
        0x28, 0x29, 0x2a, 0x7, 0x2b, 0x76,
        0x2c, 0x8, 0x9, 0x2d, 0x77, 0x78,
        0x79, 0x7a, 0x7b, 0x7ffe, 0x7fc, 0x3ffd,
        0x1ffd, 0xffffffc, 0xfffe6, 0x3fffd2, 0xfffe7, 0xfffe8,
        0x3fffd3, 0x3fffd4, 0x3fffd5, 0x7fffd9, 0x3fffd6, 0x7fffda,
        0x7fffdb, 0x7fffdc, 0x7fffdd, 0x7fffde, 0xffffeb, 0x7fffdf,
        0xffffec, 0xffffed, 0x3fffd7, 0x7fffe0, 0xffffee, 0x7fffe1,
        0x7fffe2, 0x7fffe3, 0x7fffe4, 0x1fffdc, 0x3fffd8, 0x7fffe5,
        0x3fffd9, 0x7fffe6, 0x7fffe7, 0xffffef, 0x3fffda, 0x1fffdd,
        0xfffe9, 0x3fffdb, 0x3fffdc, 0x7fffe8, 0x7fffe9, 0x1fffde,
        0x7fffea, 0x3fffdd, 0x3fffde, 0xfffff0, 0x1fffdf, 0x3fffdf,
        0x7fffeb, 0x7fffec, 0x1fffe0, 0x1fffe1, 0x3fffe0, 0x1fffe2,
        0x7fffed, 0x3fffe1, 0x7fffee, 0x7fffef, 0xfffea, 0x3fffe2,
        0x3fffe3, 0x3fffe4, 0x7ffff0, 0x3fffe5, 0x3fffe6, 0x7ffff1,
        0x3ffffe0, 0x3ffffe1, 0xfffeb, 0x7fff1, 0x3fffe7, 0x7ffff2,
        0x3fffe8, 0x1ffffec, 0x3ffffe2, 0x3ffffe3, 0x3ffffe4, 0x7ffffde,
        0x7ffffdf, 0x3ffffe5, 0xfffff1, 0x1ffffed, 0x7fff2, 0x1fffe3,
        0x3ffffe6, 0x7ffffe0, 0x7ffffe1, 0x3ffffe7, 0x7ffffe2, 0xfffff2,
        0x1fffe4, 0x1fffe5, 0x3ffffe8, 0x3ffffe9, 0xffffffd, 0x7ffffe3,
        0x7ffffe4, 0x7ffffe5, 0xfffec, 0xfffff3, 0xfffed, 0x1fffe6,
        0x3fffe9, 0x1fffe7, 0x1fffe8, 0x7ffff3, 0x3fffea, 0x3fffeb,
        0x1ffffee, 0x1ffffef, 0xfffff4, 0xfffff5, 0x3ffffea, 0x7ffff4,
        0x3ffffeb, 0x7ffffe6, 0x3ffffec, 0x3ffffed, 0x7ffffe7, 0x7ffffe8,
        0x7ffffe9, 0x7ffffea, 0x7ffffeb, 0xffffffe, 0x7ffffec, 0x7ffffed,
        0x7ffffee, 0x7ffffef, 0x7fffff0, 0x3ffffee, 0x3fffffff,
    };
    private static final byte[] LENGTHS = {
        13, 23, 28, 28, 28, 28, 28, 28, 28, 24, 30, 28, 28, 30, 28, 28,
        28, 28, 28, 28, 28, 28, 30, 28, 28, 28, 28, 28, 28, 28, 28, 28,
        6, 10, 10, 12, 13, 6, 8, 11, 10, 10, 8, 11, 8, 6, 6, 6,
        5, 5, 5, 6, 6, 6, 6, 6, 6, 6, 7, 8, 15, 6, 12, 10,
        13, 6, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7, 8, 7, 8, 13, 19, 13, 14, 6,
        15, 5, 6, 5, 6, 5, 6, 6, 6, 5, 7, 7, 6, 6, 6, 5,
        6, 7, 6, 5, 5, 6, 7, 7, 7, 7, 7, 15, 11, 14, 13, 28,
        20, 22, 20, 20, 22, 22, 22, 23, 22, 23, 23, 23, 23, 23, 24, 23,
        24, 24, 22, 23, 24, 23, 23, 23, 23, 21, 22, 23, 22, 23, 23, 24,
        22, 21, 20, 22, 22, 23, 23, 21, 23, 22, 22, 24, 21, 22, 23, 23,
        21, 21, 22, 21, 23, 22, 23, 23, 20, 22, 22, 22, 23, 22, 22, 23,
        26, 26, 20, 19, 22, 23, 22, 25, 26, 26, 26, 27, 27, 26, 24, 25,
        19, 21, 26, 27, 27, 26, 27, 24, 21, 21, 26, 26, 28, 27, 27, 27,
        20, 24, 20, 21, 22, 21, 21, 23, 22, 22, 25, 25, 24, 24, 26, 23,
        26, 27, 26, 26, 27, 27, 27, 27, 27, 28, 27, 27, 27, 27, 27, 26,
        30,
    };
    private static final int EOS = 256;

    /// The decode trie: node `n` has children `TRIE[2n]` (bit 0) and
    /// `TRIE[2n+1]` (bit 1). A child below zero is a leaf holding `~symbol`;
    /// zero means no such code.
    private static final int[] TRIE;

    static {
        int[] trie = new int[2 * 512];
        int next = 1;
        for (int sym = 0; sym <= EOS; sym++) {
            int code = CODES[sym];
            int len = LENGTHS[sym];
            int node = 0;
            for (int bit = len - 1; bit > 0; bit--) {
                int slot = 2 * node + ((code >>> bit) & 1);
                if (trie[slot] == 0) {
                    trie[slot] = next++;
                }
                node = trie[slot];
            }
            trie[2 * node + (code & 1)] = ~sym;
        }
        TRIE = trie;
    }

    private Hpack() {
    }

    /// A malformed header block. HTTP/2 answers it with a connection error of
    /// type COMPRESSION_ERROR: the dynamic table can no longer be trusted.
    public static final class CompressionException extends Exception {
        private static final long serialVersionUID = 1L;

        CompressionException(String message) {
            super(message);
        }
    }

    /// A header list too large for the advertised limit. Unlike a compression
    /// error the table is intact, so this ends a stream, not the connection.
    public static final class HeaderListTooLargeException extends Exception {
        private static final long serialVersionUID = 1L;

        HeaderListTooLargeException(String message) {
            super(message);
        }
    }

    // ---------------------------------------------------------------- integers

    static void writeInt(ByteArrayOutputStream out, int prefixBits, int flags, int value) {
        int max = (1 << prefixBits) - 1;
        if (value < max) {
            out.write(flags | value);
            return;
        }
        out.write(flags | max);
        int rest = value - max;
        while (rest >= 0x80) {
            out.write((rest & 0x7f) | 0x80);
            rest >>>= 7;
        }
        out.write(rest);
    }

    /// Reads a prefixed integer at `pos[0]`, advancing it.
    static int readInt(byte[] in, int[] pos, int end, int prefixBits)
            throws CompressionException {
        int max = (1 << prefixBits) - 1;
        int value = in[pos[0]++] & max;
        if (value < max) {
            return value;
        }
        int shift = 0;
        while (true) {
            if (pos[0] >= end) {
                throw new CompressionException("truncated integer");
            }
            int b = in[pos[0]++] & 0xff;
            if (shift > 28 || (shift == 28 && (b & 0x7f) > 7)) {
                throw new CompressionException("integer overflow");
            }
            value += (b & 0x7f) << shift;
            if (value < 0) {
                throw new CompressionException("integer overflow");
            }
            if ((b & 0x80) == 0) {
                return value;
            }
            shift += 7;
        }
    }

    // ----------------------------------------------------------------- huffman

    static int huffmanLength(String s) {
        long bits = 0;
        for (int i = 0; i < s.length(); i++) {
            bits += LENGTHS[s.charAt(i) & 0xff];
        }
        return (int) ((bits + 7) / 8);
    }

    static void huffmanEncode(ByteArrayOutputStream out, String s) {
        long acc = 0;
        int bits = 0;
        for (int i = 0; i < s.length(); i++) {
            int sym = s.charAt(i) & 0xff;
            acc = (acc << LENGTHS[sym]) | (CODES[sym] & 0xffffffffL);
            bits += LENGTHS[sym];
            while (bits >= 8) {
                bits -= 8;
                out.write((int) (acc >>> bits));
            }
        }
        if (bits > 0) {
            out.write((int) ((acc << (8 - bits)) | (0xff >>> bits)));
        }
    }

    static String huffmanDecode(byte[] in, int offset, int length) throws CompressionException {
        StringBuilder out = new StringBuilder(length + length / 2);
        int node = 0;
        int depth = 0;
        boolean allOnes = true;
        for (int i = offset; i < offset + length; i++) {
            int b = in[i] & 0xff;
            for (int bit = 7; bit >= 0; bit--) {
                int one = (b >>> bit) & 1;
                int child = TRIE[2 * node + one];
                depth++;
                allOnes &= one == 1;
                if (child < 0) {
                    int sym = ~child;
                    if (sym == EOS) {
                        throw new CompressionException("EOS in huffman string");
                    }
                    out.append((char) sym);
                    node = 0;
                    depth = 0;
                    allOnes = true;
                } else if (child == 0) {
                    throw new CompressionException("invalid huffman code");
                } else {
                    node = child;
                }
            }
        }
        if (depth > 7 || !allOnes) {
            throw new CompressionException("invalid huffman padding");
        }
        return out.toString();
    }

    // ----------------------------------------------------------------- strings

    static void writeString(ByteArrayOutputStream out, String s) {
        int h = huffmanLength(s);
        if (h < s.length()) {
            writeInt(out, 7, 0x80, h);
            huffmanEncode(out, s);
        } else {
            writeInt(out, 7, 0, s.length());
            for (int i = 0; i < s.length(); i++) {
                out.write(s.charAt(i) & 0xff);
            }
        }
    }

    static String readString(byte[] in, int[] pos, int end) throws CompressionException {
        if (pos[0] >= end) {
            throw new CompressionException("truncated string");
        }
        boolean huffman = (in[pos[0]] & 0x80) != 0;
        int len = readInt(in, pos, end, 7);
        if (len > end - pos[0]) {
            throw new CompressionException("string past end of block");
        }
        int start = pos[0];
        pos[0] += len;
        if (huffman) {
            return huffmanDecode(in, start, len);
        }
        StringBuilder s = new StringBuilder(len);
        for (int i = start; i < start + len; i++) {
            s.append((char) (in[i] & 0xff));
        }
        return s.toString();
    }

    // ----------------------------------------------------------------- encoder

    /// Encodes header blocks. Stateless apart from a pending table size update,
    /// because it never indexes; one per connection direction all the same.
    public static final class Encoder {
        private int pendingTableSize = -1;

        /// Called when the peer's SETTINGS_HEADER_TABLE_SIZE changes. Whatever the
        /// new limit, the next block starts by setting our (always empty) table
        /// to zero, which no limit the peer can advertise is below.
        public void peerTableSizeChanged() {
            pendingTableSize = 0;
        }

        /// Encodes one header block.
        ///
        /// @param headers alternating names and values; names must be lower case
        /// @return the block
        public byte[] encode(List<String> headers) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(64 + headers.size() * 16);
            if (pendingTableSize >= 0) {
                writeInt(out, 5, 0x20, pendingTableSize);
                pendingTableSize = -1;
            }
            for (int i = 0; i + 1 < headers.size(); i += 2) {
                String name = headers.get(i);
                String value = headers.get(i + 1);
                int nameIndex = 0;
                int fullIndex = 0;
                for (int s = 0; s < STATIC_TABLE.length; s++) {
                    if (STATIC_TABLE[s][0].equals(name)) {
                        if (nameIndex == 0) {
                            nameIndex = s + 1;
                        }
                        if (STATIC_TABLE[s][1].equals(value)) {
                            fullIndex = s + 1;
                            break;
                        }
                    }
                }
                if (fullIndex > 0) {
                    writeInt(out, 7, 0x80, fullIndex);
                    continue;
                }
                // Credentials are "never indexed" (6.2.3), so an intermediary
                // that re-encodes the block does not put them in its table either.
                boolean sensitive = "authorization".equals(name) || "cookie".equals(name)
                        || "proxy-authorization".equals(name);
                int flags = sensitive ? 0x10 : 0x00;
                writeInt(out, 4, flags, nameIndex);
                if (nameIndex == 0) {
                    writeString(out, name);
                }
                writeString(out, value);
            }
            return out.toByteArray();
        }
    }

    // ----------------------------------------------------------------- decoder

    /// Decodes header blocks and keeps the dynamic table between them. One per
    /// connection direction; never shared.
    public static final class Decoder {
        private final int maxListSize;
        private final int maxTableSize;
        private int tableSize;
        // The size the encoder last chose with a table size update; -1 until it does.
        private int maxTableSizeInUse = -1;
        // Newest entry first, as the RFC indexes it.
        private final ArrayList<String[]> table = new ArrayList<String[]>();

        /// @param maxTableSize the SETTINGS_HEADER_TABLE_SIZE we advertised
        /// @param maxListSize the SETTINGS_MAX_HEADER_LIST_SIZE we advertised
        public Decoder(int maxTableSize, int maxListSize) {
            this.maxTableSize = maxTableSize;
            this.maxListSize = maxListSize;
        }

        int tableSize() {
            return tableSize;
        }

        /// Decodes one complete header block (HEADERS plus its CONTINUATIONs).
        ///
        /// The whole block is always decoded, even past the list limit, so the
        /// dynamic table stays in step with the encoder's; only then is the
        /// limit reported.
        ///
        /// @param block the bytes
        /// @param offset where they start
        /// @param length how many
        /// @return alternating names and values
        /// @throws CompressionException when the block is malformed
        /// @throws HeaderListTooLargeException when it decodes past the limit
        public List<String> decode(byte[] block, int offset, int length)
                throws CompressionException, HeaderListTooLargeException {
            List<String> out = new ArrayList<String>();
            int[] pos = {offset};
            int end = offset + length;
            long listSize = 0;
            boolean fieldSeen = false;
            while (pos[0] < end) {
                int b = block[pos[0]] & 0xff;
                if ((b & 0x80) != 0) {
                    int index = readInt(block, pos, end, 7);
                    String[] e = entry(index);
                    out.add(e[0]);
                    out.add(e[1]);
                    listSize += e[0].length() + e[1].length() + ENTRY_OVERHEAD;
                    fieldSeen = true;
                } else if ((b & 0xe0) == 0x20) {
                    if (fieldSeen) {
                        throw new CompressionException("table size update after a field");
                    }
                    int size = readInt(block, pos, end, 5);
                    if (size > maxTableSize) {
                        throw new CompressionException("table size update above the limit");
                    }
                    evictTo(size);
                    maxTableSizeInUse = size;
                } else {
                    boolean index = (b & 0xc0) == 0x40;
                    int nameIndex = readInt(block, pos, end, index ? 6 : 4);
                    String name = nameIndex == 0 ? readString(block, pos, end) : entry(nameIndex)[0];
                    String value = readString(block, pos, end);
                    out.add(name);
                    out.add(value);
                    listSize += name.length() + value.length() + ENTRY_OVERHEAD;
                    fieldSeen = true;
                    if (index) {
                        add(name, value);
                    }
                }
            }
            if (listSize > maxListSize) {
                throw new HeaderListTooLargeException("header list of " + listSize
                        + " octets exceeds " + maxListSize);
            }
            return out;
        }

        private int limit() {
            return maxTableSizeInUse < 0 ? maxTableSize : maxTableSizeInUse;
        }

        private String[] entry(int index) throws CompressionException {
            if (index <= 0) {
                throw new CompressionException("index 0");
            }
            if (index <= STATIC_TABLE.length) {
                return STATIC_TABLE[index - 1];
            }
            int d = index - STATIC_TABLE.length - 1;
            if (d >= table.size()) {
                throw new CompressionException("index " + index + " past the table");
            }
            return table.get(d);
        }

        private void add(String name, String value) {
            int size = name.length() + value.length() + ENTRY_OVERHEAD;
            if (size > limit()) {
                // Larger than the whole table: it empties the table and is not added (4.4).
                table.clear();
                tableSize = 0;
                return;
            }
            evictTo(limit() - size);
            table.add(0, new String[] {name, value});
            tableSize += size;
        }

        private void evictTo(int size) {
            while (tableSize > size && !table.isEmpty()) {
                String[] e = table.remove(table.size() - 1);
                tableSize -= e[0].length() + e[1].length() + ENTRY_OVERHEAD;
            }
        }
    }
}
