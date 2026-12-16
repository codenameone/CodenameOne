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
package com.codename1.payment.terminal.zvt;

import com.codename1.io.link.ByteLink;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/// APDUs, the serial frame around them, BCD and the bitmap fields, as the
/// ZVT specification (PA00P015, with the transport in PA00P016) defines them.
final class ZvtCodec {
    static final int DLE = 0x10;
    static final int STX = 0x02;
    static final int ETX = 0x03;
    static final int ACK = 0x06;
    static final int NAK = 0x15;

    private ZvtCodec() {
    }

    /// One APDU: two control bytes and the data.
    static final class Apdu {
        final int cls;
        final int instr;
        final byte[] data;

        Apdu(int cls, int instr, byte[] data) {
            this.cls = cls;
            this.instr = instr;
            this.data = data == null ? new byte[0] : data;
        }

        boolean is(int c, int i) {
            return cls == c && instr == i;
        }

        @Override
        public String toString() {
            return hex(cls) + " " + hex(instr) + " (" + data.length + " bytes)";
        }
    }

    /// The bytes of an APDU; a data block over 254 bytes takes the FF form
    /// with a two-byte little-endian length.
    static byte[] encode(Apdu a) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(a.cls);
        out.write(a.instr);
        int len = a.data.length;
        if (len < 0xff) {
            out.write(len);
        } else {
            out.write(0xff);
            out.write(len & 0xff);
            out.write((len >> 8) & 0xff);
        }
        out.write(a.data, 0, len);
        return out.toByteArray();
    }

    /// CRC-CCITT as ZVT's transport uses it: reflected polynomial 0x8408,
    /// start 0, over the APDU and the closing ETX; sent low byte first.
    static int crc(byte[] apdu) {
        int crc = 0;
        for (int i = 0; i <= apdu.length; i++) {
            int b = i < apdu.length ? apdu[i] & 0xff : ETX;
            crc ^= b;
            for (int k = 0; k < 8; k++) {
                crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0x8408 : crc >>> 1;
            }
        }
        return crc & 0xffff;
    }

    /// DLE STX, the APDU with every DLE doubled, DLE ETX, CRC low, CRC high.
    static byte[] frame(byte[] apdu) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(DLE);
        out.write(STX);
        for (byte raw : apdu) {
            int b = raw & 0xff;
            out.write(b);
            if (b == DLE) {
                out.write(DLE);
            }
        }
        out.write(DLE);
        out.write(ETX);
        int c = crc(apdu);
        out.write(c & 0xff);
        out.write((c >> 8) & 0xff);
        return out.toByteArray();
    }

    /// Reads one APDU sent without a frame (TCP).
    /// How long the bytes of a message that has started may take to arrive.
    static final int BYTE_TIMEOUT = 5000;

    static Apdu readApdu(ByteLink link, int timeout) throws IOException {
        // Only the wait for a message honours the caller's timeout; once one
        // starts, the rest arrives within BYTE_TIMEOUT or the link is broken.
        int first = link.readByte(timeout);
        if (first < 0) {
            return null;
        }
        byte[] head = new byte[3];
        head[0] = (byte) first;
        if (!link.readFully(head, 1, 2, BYTE_TIMEOUT)) {
            throw new IOException("Truncated APDU header");
        }
        int len = head[2] & 0xff;
        if (len == 0xff) {
            byte[] ext = new byte[2];
            if (!link.readFully(ext, 0, 2, BYTE_TIMEOUT)) {
                throw new IOException("Truncated APDU length");
            }
            len = (ext[0] & 0xff) | ((ext[1] & 0xff) << 8);
        }
        byte[] data = new byte[len];
        if (!link.readFully(data, 0, len, BYTE_TIMEOUT)) {
            throw new IOException("Truncated APDU");
        }
        return new Apdu(head[0] & 0xff, head[1] & 0xff, data);
    }

    /// Reads one serial frame and returns its APDU bytes, or null when no
    /// frame started in time. Throws [BadFrame] on a CRC or framing error,
    /// which the caller answers with NAK.
    static byte[] readFrame(ByteLink link, int timeout) throws IOException {
        int b;
        do {
            b = link.readByte(timeout);
            if (b < 0) {
                return null;
            }
            while (b == DLE) {
                b = link.readByte(BYTE_TIMEOUT);
                if (b == STX) {
                    return readFrameBody(link, BYTE_TIMEOUT);
                }
            }
        } while (true);
    }

    private static byte[] readFrameBody(ByteLink link, int timeout) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        while (true) {
            int b = next(link, timeout);
            if (b == DLE) {
                int n = next(link, timeout);
                if (n == ETX) {
                    break;
                }
                if (n != DLE) {
                    throw new BadFrame();
                }
            }
            body.write(b);
        }
        int lo = next(link, timeout);
        int hi = next(link, timeout);
        byte[] apdu = body.toByteArray();
        if (crc(apdu) != (lo | (hi << 8))) {
            throw new BadFrame();
        }
        return apdu;
    }

    private static int next(ByteLink link, int timeout) throws IOException {
        int b = link.readByte(timeout);
        if (b < 0) {
            throw new BadFrame();
        }
        return b;
    }

    /// Parses APDU bytes read from a frame.
    static Apdu parse(byte[] bytes) throws IOException {
        if (bytes.length < 3) {
            throw new IOException("Short APDU");
        }
        int len = bytes[2] & 0xff;
        int start = 3;
        if (len == 0xff) {
            if (bytes.length < 5) {
                throw new IOException("Short APDU");
            }
            len = (bytes[3] & 0xff) | ((bytes[4] & 0xff) << 8);
            start = 5;
        }
        if (start + len > bytes.length) {
            throw new IOException("Truncated APDU");
        }
        byte[] data = new byte[len];
        System.arraycopy(bytes, start, data, 0, len);
        return new Apdu(bytes[0] & 0xff, bytes[1] & 0xff, data);
    }

    /// A CRC or framing error.
    static final class BadFrame extends IOException {
        BadFrame() {
            super("Bad ZVT frame");
        }
    }

    /// Packs digits two to a byte, left padded with zeros to `bytes` bytes.
    static byte[] bcd(long value, int bytes) {
        byte[] out = new byte[bytes];
        long v = value;
        for (int i = bytes - 1; i >= 0; i--) {
            int lo = (int) (v % 10);
            v /= 10;
            int hi = (int) (v % 10);
            v /= 10;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    /// The digits of packed BCD; a nibble above 9 (padding F, masking E)
    /// ends or replaces the digit as written.
    static String digits(byte[] data, int offset, int length) {
        StringBuilder sb = new StringBuilder();
        for (int i = offset; i < offset + length; i++) {
            nibble(sb, (data[i] >> 4) & 0xf);
            nibble(sb, data[i] & 0xf);
        }
        return sb.toString();
    }

    private static void nibble(StringBuilder sb, int n) {
        if (n <= 9) {
            sb.append((char) ('0' + n));
        } else if (n == 0xe) {
            sb.append('*');
        } else if (n == 0xd) {
            sb.append('=');
        }
    }

    static long number(byte[] data, int offset, int length) {
        long v = 0;
        for (int i = offset; i < offset + length; i++) {
            v = v * 100L + ((data[i] >> 4) & 0xf) * 10L + (data[i] & 0xf);
        }
        return v;
    }

    static String hex(int b) {
        String s = Integer.toHexString(b & 0xff);
        return s.length() == 1 ? "0" + s : s;
    }

    static String hex(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (byte b : data) {
            sb.append(hex(b));
        }
        return sb.toString();
    }

    static byte[] unhex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    /// The size of a fixed-length bitmap, or -2 for LLVAR, -3 for LLLVAR,
    /// -6 for the TLV container, -1 when unknown.
    static int bmpLength(int bmp) {
        switch (bmp) {
            case 0x01: case 0x02: case 0x03: case 0x05: case 0x19: case 0x27:
            case 0x8A: case 0x8C: case 0xA0: case 0xD0: case 0xD2: case 0xD3:
            case 0xE0: case 0xE9: case 0xEA: case 0xF0: case 0xF9: case 0xFA:
            case 0xFB: case 0xFC: case 0x72: case 0x73: case 0x74: case 0x75:
                return 1;
            case 0x0D: case 0x0E: case 0x17: case 0x3A: case 0x49: case 0x87:
                return 2;
            case 0x0B: case 0x0C: case 0x37: case 0x3D: case 0x88: case 0xAA:
                return 3;
            case 0x29: case 0x70: case 0x71:
                return 4;
            case 0xBA:
                return 5;
            case 0x04:
                return 6;
            case 0x3B: case 0xEB:
                return 8;
            case 0x2A:
                return 15;
            case 0x22: case 0x23: case 0x2D: case 0x8B: case 0xA7: case 0xD1:
                return -2;
            case 0x24: case 0x2E: case 0x3C: case 0x60: case 0x9A: case 0xAF:
                return -3;
            case 0x06:
                return -6;
            default:
                if ((bmp >= 0xE1 && bmp <= 0xE8) || (bmp >= 0xF1 && bmp <= 0xF8)) {
                    return -2;
                }
                return -1;
        }
    }

    /// The bitmaps of a data block, by number; a TLV container is kept
    /// whole under 0x06. Parsing stops at a bitmap it does not know, since
    /// its length cannot be told.
    static byte[][] bitmaps(byte[] data, int from) {
        byte[][] out = new byte[256][];
        int i = from;
        while (i < data.length) {
            int bmp = data[i++] & 0xff;
            int len = bmpLength(bmp);
            if (len == -2 || len == -3) {
                int digits = -len;
                if (i + digits > data.length) {
                    break;
                }
                int n = 0;
                for (int k = 0; k < digits; k++) {
                    n = n * 10 + (data[i + k] & 0x0f);
                }
                i += digits;
                len = n;
            } else if (len == -6) {
                int[] tl = tlvLength(data, i);
                if (tl == null) {
                    break;
                }
                i = tl[0];
                len = tl[1];
            } else if (len < 0) {
                break;
            }
            if (i + len > data.length) {
                break;
            }
            byte[] v = new byte[len];
            System.arraycopy(data, i, v, 0, len);
            out[bmp] = v;
            i += len;
        }
        return out;
    }

    /// The BER length at `i`: {index after it, length}, or null.
    static int[] tlvLength(byte[] data, int i) {
        if (i >= data.length) {
            return null;
        }
        int b = data[i] & 0xff;
        if (b < 0x80) {
            return new int[] {i + 1, b};
        }
        if (b == 0x81 && i + 1 < data.length) {
            return new int[] {i + 2, data[i + 1] & 0xff};
        }
        if (b == 0x82 && i + 2 < data.length) {
            return new int[] {i + 3, ((data[i + 1] & 0xff) << 8) | (data[i + 2] & 0xff)};
        }
        return null;
    }

    /// A BER length, as written before a TLV value.
    static void writeTlvLength(ByteArrayOutputStream out, int len) {
        if (len < 0x80) {
            out.write(len);
        } else if (len <= 0xff) {
            out.write(0x81);
            out.write(len);
        } else {
            out.write(0x82);
            out.write(len >> 8);
            out.write(len & 0xff);
        }
    }

    /// The ISO 4217 number of a currency ZVT terminals handle, or -1.
    static int currencyNumber(String code) {
        if (code == null) {
            return -1;
        }
        String[] table = {"EUR", "978", "CHF", "756", "GBP", "826", "USD", "840", "DKK", "208",
            "SEK", "752", "NOK", "578", "PLN", "985", "CZK", "203", "HUF", "348"};
        for (int i = 0; i < table.length; i += 2) {
            if (table[i].equalsIgnoreCase(code)) {
                return Integer.parseInt(table[i + 1]);
            }
        }
        return -1;
    }

    static String currencyCode(int number) {
        String[] table = {"EUR", "978", "CHF", "756", "GBP", "826", "USD", "840", "DKK", "208",
            "SEK", "752", "NOK", "578", "PLN", "985", "CZK", "203", "HUF", "348"};
        for (int i = 0; i < table.length; i += 2) {
            if (Integer.parseInt(table[i + 1]) == number) {
                return table[i];
            }
        }
        return null;
    }
}
