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
package com.codename1.mail;

import com.codename1.io.ByteSink;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;

/// Reads a received mail: an RFC 5322 message with MIME parts.
///
/// Headers are unfolded and their RFC 2047 encoded words decoded. Bodies in
/// quoted-printable or base64 are decoded, nested multiparts (mixed,
/// alternative, related) are walked, and the first `text/plain` and
/// `text/html` parts that are not attachments become the text and HTML
/// bodies. Every other leaf part is an attachment.
///
/// Only UTF-8 and ISO-8859-1 (and US-ASCII) are decoded as such; text in any
/// other charset is read as UTF-8.
///
/// ```java
/// String subjectOf(byte[] bytes) {
///     ReceivedMessage m = MimeParser.parse(bytes);
///     return m.getSubject();
/// }
/// ```
@com.codename1.impl.SharedWithBackend
public final class MimeParser {
    /// Deeper nesting than this is read as an attachment, not walked.
    private static final int MAX_DEPTH = 16;
    private static final String HEX = "0123456789ABCDEF";

    private String text;
    private String html;
    private final List<ReceivedMessage.Attachment> attachments =
            new ArrayList<ReceivedMessage.Attachment>();

    private MimeParser() {
    }

    /// Parses `raw`. A malformed message is read as far as it makes sense;
    /// this never throws for bad input.
    ///
    /// @param raw the message, CRLF or bare LF line ends
    /// @return the parsed message
    public static ReceivedMessage parse(byte[] raw) {
        MimeParser p = new MimeParser();
        List<String[]> headers = new ArrayList<String[]>();
        int body = readHeaders(raw, 0, raw.length, headers);
        p.entity(raw, headers, body, raw.length, 0);
        return new ReceivedMessage(raw, headers, p.text, p.html, p.attachments);
    }

    private void entity(byte[] m, List<String[]> headers, int start, int end, int depth) {
        String[] ct = parameters(find(headers, "Content-Type"));
        String type = ct[0].length() == 0 ? "text/plain" : asciiLower(ct[0]);
        String boundary = param(ct, "boundary");
        if (type.startsWith("multipart/") && boundary != null && depth < MAX_DEPTH) {
            List<int[]> parts = split(m, start, end, boundary);
            for (int[] part : parts) {
                List<String[]> h = new ArrayList<String[]>();
                int body = readHeaders(m, part[0], part[1], h);
                entity(m, h, body, part[1], depth + 1);
            }
            return;
        }
        byte[] data = decodeBody(m, start, end, find(headers, "Content-Transfer-Encoding"));
        String[] cd = parameters(find(headers, "Content-Disposition"));
        String filename = param(cd, "filename");
        if (filename == null) {
            filename = param(ct, "name");
        }
        boolean attached = "attachment".equals(asciiLower(cd[0])) || filename != null;
        if (!attached && "text/plain".equals(type) && text == null) {
            text = decodeText(data, 0, data.length, param(ct, "charset"));
        } else if (!attached && "text/html".equals(type) && html == null) {
            html = decodeText(data, 0, data.length, param(ct, "charset"));
        } else {
            String id = find(headers, "Content-ID");
            if (id != null) {
                id = id.trim();
                if (id.startsWith("<") && id.endsWith(">") && id.length() >= 2) {
                    id = id.substring(1, id.length() - 1);
                }
            }
            attachments.add(new ReceivedMessage.Attachment(filename, type, id, data));
        }
    }

    /// Reads the header block at `start` into `out` and returns where the
    /// body starts.
    private static int readHeaders(byte[] m, int start, int end, List<String[]> out) {
        int i = start;
        ByteSink cur = null;
        while (i < end) {
            int lineEnd = i;
            while (lineEnd < end && m[lineEnd] != '\n') {
                lineEnd++;
            }
            int contentEnd = lineEnd > i && m[lineEnd - 1] == '\r' ? lineEnd - 1 : lineEnd;
            if (contentEnd == i) {
                i = lineEnd + 1;
                break;
            }
            boolean continuation = m[i] == ' ' || m[i] == '\t';
            if (!continuation || cur == null) {
                addHeader(cur, out);
                cur = new ByteSink(Math.max(16, contentEnd - i));
            }
            cur.put(m, i, contentEnd - i);
            i = lineEnd + 1;
        }
        addHeader(cur, out);
        return Math.min(i, end);
    }

    private static void addHeader(ByteSink field, List<String[]> out) {
        if (field == null) {
            return;
        }
        // Raw bytes outside ASCII in a header are read as UTF-8 (RFC 6532).
        String s = utf8(field.bytes(), 0, field.length());
        int colon = s.indexOf(':');
        if (colon <= 0) {
            return;
        }
        out.add(new String[] {s.substring(0, colon).trim(),
                decodeWords(s.substring(colon + 1).trim())});
    }

    private static String find(List<String[]> headers, String name) {
        for (String[] h : headers) {
            if (h[0].equalsIgnoreCase(name)) {
                return h[1];
            }
        }
        return null;
    }

    /// The ranges of the parts between `--boundary` lines.
    private static List<int[]> split(byte[] m, int start, int end, String boundary) {
        List<int[]> parts = new ArrayList<int[]>();
        byte[] delim = ascii("--" + boundary);
        int partStart = -1;
        int pos = start;
        while (pos < end) {
            int lineEnd = pos;
            while (lineEnd < end && m[lineEnd] != '\n') {
                lineEnd++;
            }
            if (startsWith(m, pos, lineEnd, delim)) {
                int after = pos + delim.length;
                boolean closing = after + 1 < lineEnd && m[after] == '-' && m[after + 1] == '-';
                if (closing || blankFrom(m, after, lineEnd)) {
                    if (partStart >= 0) {
                        int partEnd = pos;
                        if (partEnd > partStart && m[partEnd - 1] == '\n') {
                            partEnd--;
                            if (partEnd > partStart && m[partEnd - 1] == '\r') {
                                partEnd--;
                            }
                        }
                        parts.add(new int[] {partStart, Math.max(partStart, partEnd)});
                    }
                    if (closing) {
                        return parts;
                    }
                    partStart = Math.min(lineEnd + 1, end);
                }
            }
            pos = lineEnd + 1;
        }
        if (partStart >= 0 && partStart < end) {
            parts.add(new int[] {partStart, end});
        }
        return parts;
    }

    private static boolean startsWith(byte[] m, int pos, int limit, byte[] prefix) {
        if (limit - pos < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (m[pos + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean blankFrom(byte[] m, int from, int to) {
        for (int i = from; i < to; i++) {
            if (m[i] != ' ' && m[i] != '\t' && m[i] != '\r') {
                return false;
            }
        }
        return true;
    }

    private static byte[] decodeBody(byte[] m, int start, int end, String encoding) {
        String e = encoding == null ? "" : asciiLower(encoding.trim());
        if ("base64".equals(e)) {
            return base64(m, start, end);
        }
        if ("quoted-printable".equals(e)) {
            return quotedPrintable(m, start, end, false);
        }
        byte[] out = new byte[end - start];
        System.arraycopy(m, start, out, 0, out.length);
        return out;
    }

    static byte[] base64(byte[] m, int start, int end) {
        // Decoded by hand and leniently: anything outside the alphabet is skipped,
        // and the unused low bits of a final group are ignored rather than making
        // the whole text invalid. Senders that split a character across RFC 2047
        // words often leave them set (=?UTF-8?B?w4==?= for the first byte of U+00E4).
        ByteSink out = new ByteSink(Math.max(16, (end - start) * 3 / 4));
        int acc = 0;
        int bits = 0;
        for (int i = start; i < end; i++) {
            int v = base64Value(m[i] & 0xff);
            if (v < 0) {
                if (m[i] == '=') {
                    // Padding ends a group; its leftover bits are not data.
                    acc = 0;
                    bits = 0;
                }
                continue;
            }
            acc = (acc << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.put((acc >> bits) & 0xff);
                acc &= (1 << bits) - 1;
            }
        }
        byte[] result = new byte[out.length()];
        System.arraycopy(out.bytes(), 0, result, 0, result.length);
        return result;
    }

    private static int base64Value(int c) {
        if (c >= 'A' && c <= 'Z') {
            return c - 'A';
        }
        if (c >= 'a' && c <= 'z') {
            return c - 'a' + 26;
        }
        if (c >= '0' && c <= '9') {
            return c - '0' + 52;
        }
        if (c == '+') {
            return 62;
        }
        return c == '/' ? 63 : -1;
    }

    /// Quoted-printable (RFC 2045), or with `underscores` the Q encoding of an
    /// encoded word (RFC 2047), where `_` is a space.
    static byte[] quotedPrintable(byte[] m, int start, int end, boolean underscores) {
        ByteSink out = new ByteSink(Math.max(16, end - start));
        int i = start;
        while (i < end) {
            byte b = m[i];
            if (b == '=') {
                if (i + 1 < end && m[i + 1] == '\n') {
                    i += 2;
                    continue;
                }
                if (i + 2 < end && m[i + 1] == '\r' && m[i + 2] == '\n') {
                    i += 3;
                    continue;
                }
                int hi = i + 2 < end ? hex(m[i + 1]) : -1;
                int lo = i + 2 < end ? hex(m[i + 2]) : -1;
                if (hi >= 0 && lo >= 0) {
                    out.put(hi << 4 | lo);
                    i += 3;
                    continue;
                }
            }
            out.put(underscores && b == '_' ? ' ' : b);
            i++;
        }
        byte[] exact = new byte[out.length()];
        System.arraycopy(out.bytes(), 0, exact, 0, exact.length);
        return exact;
    }

    private static int hex(byte b) {
        int c = b >= 'a' && b <= 'f' ? b - 32 : b;
        return HEX.indexOf(c);
    }

    /// Decodes RFC 2047 encoded words; white space between two of them is
    /// dropped, as the RFC says.
    static String decodeWords(String value) {
        if (value.indexOf("=?") < 0) {
            return value;
        }
        StringBuilder out = new StringBuilder(value.length());
        // RFC 2047 section 5: adjacent words of one charset and encoding are one
        // byte run, so a multi-byte character split across two words is decoded
        // only once both halves are in hand.
        ByteSink run = new ByteSink(64);
        String runCharset = null;
        char runEncoding = 0;
        int i = 0;
        boolean lastWasWord = false;
        while (true) {
            int startWord = value.indexOf("=?", i);
            if (startWord < 0) {
                flushRun(out, run, runCharset);
                out.append(value, i, value.length());
                return out.toString();
            }
            int q1 = value.indexOf('?', startWord + 2);
            int q2 = q1 < 0 ? -1 : value.indexOf('?', q1 + 1);
            int close = q2 < 0 ? -1 : value.indexOf("?=", q2 + 1);
            if (close < 0) {
                // No "?=" after this point means none after any later start either;
                // rescanning from each "=?" would be quadratic on a hostile header.
                flushRun(out, run, runCharset);
                out.append(value, i, value.length());
                return out.toString();
            }
            byte[] raw = q2 != q1 + 2 ? null
                    : wordBytes(value.charAt(q1 + 1), value.substring(q2 + 1, close));
            if (raw == null) {
                flushRun(out, run, runCharset);
                runCharset = null;
                out.append(value, i, startWord + 2);
                i = startWord + 2;
                lastWasWord = false;
                continue;
            }
            String charset = value.substring(startWord + 2, q1);
            int star = charset.indexOf('*');
            if (star >= 0) {
                charset = charset.substring(0, star);
            }
            char encoding = value.charAt(q1 + 1);
            boolean adjacent = lastWasWord && blank(value, i, startWord);
            if (!adjacent || !charset.equalsIgnoreCase(runCharset)
                    || (encoding | 0x20) != (runEncoding | 0x20)) {
                flushRun(out, run, runCharset);
                if (!adjacent) {
                    out.append(value, i, startWord);
                }
                runCharset = charset;
                runEncoding = encoding;
            }
            run.put(raw, 0, raw.length);
            lastWasWord = true;
            i = close + 2;
        }
    }

    private static boolean blank(String s, int from, int to) {
        for (int k = from; k < to; k++) {
            char c = s.charAt(k);
            if (c != ' ' && c != '\t' && c != '\r' && c != '\n') {
                return false;
            }
        }
        return true;
    }

    private static void flushRun(StringBuilder out, ByteSink run, String charset) {
        if (run.length() > 0) {
            out.append(decodeText(run.bytes(), 0, run.length(), charset));
            run.reset();
        }
    }

    /// The bytes of one encoded word's text, or null for an unknown encoding.
    private static byte[] wordBytes(char encoding, String data) {
        byte[] bytes = ascii(data);
        if (encoding == 'B' || encoding == 'b') {
            return base64(bytes, 0, bytes.length);
        }
        if (encoding == 'Q' || encoding == 'q') {
            return quotedPrintable(bytes, 0, bytes.length, true);
        }
        return null;
    }

    /// `data` in `charset`. Only UTF-8 and ISO-8859-1 (with US-ASCII) are
    /// supported; any other charset is read as UTF-8.
    static String decodeText(byte[] data, int start, int end, String charset) {
        String cs = charset == null ? "" : asciiLower(charset.trim());
        if ("iso-8859-1".equals(cs) || "latin1".equals(cs) || "iso8859-1".equals(cs)
                || "latin-1".equals(cs) || "us-ascii".equals(cs) || "ascii".equals(cs)) {
            StringBuilder sb = new StringBuilder(end - start);
            for (int i = start; i < end; i++) {
                sb.append((char) (data[i] & 0xff));
            }
            return sb.toString();
        }
        return utf8(data, start, end - start);
    }

    private static String utf8(byte[] b, int off, int len) {
        try {
            return new String(b, off, len, "UTF-8");
        } catch (UnsupportedEncodingException err) {
            throw new IllegalStateException(err.getMessage(), err);
        }
    }

    private static byte[] ascii(String s) {
        byte[] out = new byte[s.length()];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) s.charAt(i);
        }
        return out;
    }

    /// A structured header split at its semicolons: element 0 is the value
    /// before the first, then name and value pairs with names in lower case.
    /// Quoted values are unquoted; RFC 2231 `name*=charset''text` values are
    /// decoded and stored under `name`.
    static String[] parameters(String header) {
        List<String> out = new ArrayList<String>();
        if (header == null) {
            out.add("");
            return out.toArray(new String[0]);
        }
        int semi = header.indexOf(';');
        out.add((semi < 0 ? header : header.substring(0, semi)).trim());
        int i = semi < 0 ? header.length() : semi + 1;
        while (i < header.length()) {
            int eq = header.indexOf('=', i);
            if (eq < 0) {
                break;
            }
            String name = asciiLower(header.substring(i, eq).trim());
            int v = eq + 1;
            while (v < header.length() && (header.charAt(v) == ' ' || header.charAt(v) == '\t')) {
                v++;
            }
            StringBuilder value = new StringBuilder();
            if (v < header.length() && header.charAt(v) == '"') {
                v++;
                while (v < header.length() && header.charAt(v) != '"') {
                    char c = header.charAt(v);
                    if (c == '\\' && v + 1 < header.length()) {
                        v++;
                        c = header.charAt(v);
                    }
                    value.append(c);
                    v++;
                }
                int next = header.indexOf(';', v);
                i = next < 0 ? header.length() : next + 1;
            } else {
                int next = header.indexOf(';', v);
                int stop = next < 0 ? header.length() : next;
                value.append(header.substring(v, stop).trim());
                i = next < 0 ? header.length() : next + 1;
            }
            String val = value.toString();
            if (name.endsWith("*")) {
                name = name.substring(0, name.length() - 1);
                int a = val.indexOf('\'');
                int b = a < 0 ? -1 : val.indexOf('\'', a + 1);
                if (b > 0) {
                    byte[] bytes = percent(val.substring(b + 1));
                    val = decodeText(bytes, 0, bytes.length, val.substring(0, a));
                }
            }
            out.add(name);
            out.add(val);
        }
        return out.toArray(new String[0]);
    }

    private static byte[] percent(String s) {
        ByteSink out = new ByteSink(Math.max(16, s.length()));
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length()) {
                int hi = hex((byte) s.charAt(i + 1));
                int lo = hex((byte) s.charAt(i + 2));
                if (hi >= 0 && lo >= 0) {
                    out.put(hi << 4 | lo);
                    i += 2;
                    continue;
                }
            }
            out.put((byte) c);
        }
        byte[] exact = new byte[out.length()];
        System.arraycopy(out.bytes(), 0, exact, 0, exact.length);
        return exact;
    }

    static String param(String[] params, String name) {
        for (int i = 1; i + 1 < params.length; i += 2) {
            if (params[i].equals(name)) {
                return params[i + 1];
            }
        }
        return null;
    }

    // Locale independent: String.toLowerCase folds the I of a MIME token to a
    // dotless i on a Turkish device, and the comparison against a constant fails.
    static String asciiLower(String s) {
        int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                char[] out = s.toCharArray();
                for (int j = i; j < n; j++) {
                    char d = out[j];
                    if (d >= 'A' && d <= 'Z') {
                        out[j] = (char) (d + 32);
                    }
                }
                return new String(out);
            }
        }
        return s;
    }
}
