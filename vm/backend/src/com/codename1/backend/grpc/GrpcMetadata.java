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

import com.codename1.backend.Base64;

import java.io.ByteArrayOutputStream;
import java.io.UnsupportedEncodingException;

/// The encodings gRPC layers on top of HTTP/2 headers: the `grpc-timeout`
/// deadline, the percent-encoded `grpc-message`, and binary metadata in
/// headers whose name ends in `-bin`.
///
/// Each is small and each has been gotten wrong by somebody: a timeout whose
/// unit letter is case sensitive (`M` minutes, `m` milliseconds), a status
/// message that must survive any UTF-8 a handler puts in it, and base64 that a
/// sender may or may not pad.
public final class GrpcMetadata {
    /// The suffix that marks a header as binary metadata.
    public static final String BINARY_SUFFIX = "-bin";

    private static final String HEX = "0123456789ABCDEF";

    private GrpcMetadata() {
    }

    /// Parses `grpc-timeout`: at most eight ASCII digits and a unit, one of
    /// `H M S m u n`. The unit is case sensitive.
    ///
    /// @param value the header value, may be null
    /// @return the timeout in nanoseconds, or -1 when the header is absent or
    ///         malformed (a malformed timeout is ignored, as grpc-java does)
    public static long parseTimeoutNanos(String value) {
        if (value == null || value.length() < 2 || value.length() > 9) {
            return -1;
        }
        long n = 0;
        int last = value.length() - 1;
        for (int i = 0; i < last; i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            n = n * 10 + (c - '0');
        }
        switch (value.charAt(last)) {
            case 'H':
                return saturatingMultiply(n, 3600L * 1000000000L);
            case 'M':
                return saturatingMultiply(n, 60L * 1000000000L);
            case 'S':
                return saturatingMultiply(n, 1000000000L);
            case 'm':
                return n * 1000000L;
            case 'u':
                return n * 1000L;
            case 'n':
                return n;
            default:
                return -1;
        }
    }

    private static long saturatingMultiply(long n, long unit) {
        if (n > Long.MAX_VALUE / unit) {
            return Long.MAX_VALUE;
        }
        return n * unit;
    }

    /// Formats a timeout for `grpc-timeout`, choosing the finest unit that keeps
    /// the value within eight digits. A coarser unit rounds up, so the
    /// advertised deadline is never earlier than the real one.
    ///
    /// @param millis the remaining time in milliseconds, at least 1
    /// @return the header value
    public static String formatTimeoutMillis(long millis) {
        if (millis < 1) {
            millis = 1;
        }
        if (millis < 100000000L) {
            return millis + "m";
        }
        long seconds = (millis + 999) / 1000;
        if (seconds < 100000000L) {
            return seconds + "S";
        }
        long minutes = (seconds + 59) / 60;
        if (minutes < 100000000L) {
            return minutes + "M";
        }
        long hours = (minutes + 59) / 60;
        return Math.min(hours, 99999999L) + "H";
    }

    /// Percent-encodes a status message for `grpc-message`: every byte of its
    /// UTF-8 form outside printable ASCII, and `%` itself, becomes `%XX`.
    ///
    /// @param message the message, may be null
    /// @return the encoded form, empty for null
    public static String encodeMessage(String message) {
        if (message == null) {
            return "";
        }
        byte[] bytes = utf8(message);
        StringBuilder out = new StringBuilder(bytes.length + 8);
        for (int i = 0; i < bytes.length; i++) {
            int b = bytes[i] & 0xff;
            if (b < 0x20 || b > 0x7e || b == '%') {
                out.append('%').append(HEX.charAt(b >> 4)).append(HEX.charAt(b & 0xf));
            } else {
                out.append((char) b);
            }
        }
        return out.toString();
    }

    /// Decodes a `grpc-message`. A malformed escape is kept as it is rather
    /// than failing: the message is for people, and losing it helps nobody.
    ///
    /// @param value the header value, may be null
    /// @return the message, or null for null
    public static String decodeMessage(String value) {
        if (value == null) {
            return null;
        }
        if (value.indexOf('%') < 0) {
            return value;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(value.length());
        int i = 0;
        while (i < value.length()) {
            char c = value.charAt(i);
            if (c == '%' && i + 2 < value.length()) {
                int hi = hex(value.charAt(i + 1));
                int lo = hex(value.charAt(i + 2));
                if (hi >= 0 && lo >= 0) {
                    out.write((hi << 4) | lo);
                    i += 3;
                    continue;
                }
            }
            out.write(c > 0xff ? '?' : c);
            i++;
        }
        try {
            return new String(out.toByteArray(), "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return value;
        }
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    /// Whether a header name carries binary metadata.
    ///
    /// @param name a header name
    /// @return true for a name ending in `-bin`, compared without case
    public static boolean isBinary(String name) {
        int n = name.length();
        return n > BINARY_SUFFIX.length()
                && name.regionMatches(true, n - BINARY_SUFFIX.length(), BINARY_SUFFIX, 0,
                        BINARY_SUFFIX.length());
    }

    /// Encodes binary metadata. gRPC senders omit the padding; receivers accept
    /// either.
    ///
    /// @param value the bytes
    /// @return unpadded base64
    public static String encodeBinary(byte[] value) {
        String s = Base64.encode(value);
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == '=') {
            end--;
        }
        return s.substring(0, end);
    }

    /// Decodes binary metadata, padded or not.
    ///
    /// @param value the header value
    /// @return the bytes, or null when the value is not base64
    public static byte[] decodeBinary(String value) {
        String s = value.trim();
        int rem = s.length() % 4;
        if (rem == 1) {
            return null;
        }
        if (rem == 2) {
            s = s + "==";
        } else if (rem == 3) {
            s = s + "=";
        }
        return Base64.decode(s);
    }

    static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new GrpcException(GrpcStatus.INTERNAL, "no UTF-8", e);
        }
    }
}
