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
package com.codename1.impl.backend;

import com.codename1.io.JSONParser;
import java.io.IOException;

/// A pull reader over a JSON document's UTF-8 bytes, used by the generated
/// codecs to read a request body straight into a class, with no `Map`/`List`
/// tree in between. Generated code only; not an API.
///
/// What it reads fast is what bodies are made of: objects, arrays, plain
/// strings and numbers. Everything else -- a string with an escape, a number
/// with more digits than a double holds exactly, a member whose type the codec
/// reads from a tree -- is handed to [JSONParser#parseStrict(String)] for just
/// that value, so every value is read to exactly what the tree reader makes of
/// it. Structure is checked here; a malformed document throws `IOException`.
public final class JsonStream {
    private static final double[] POW10 = {1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9,
        1e10, 1e11, 1e12, 1e13, 1e14, 1e15, 1e16, 1e17, 1e18, 1e19, 1e20, 1e21, 1e22};
    private static final int NESTING = 512;

    private final byte[] buf;
    private final int end;
    private int pos;
    private int nameStart;
    private int nameEnd;
    private boolean nameEscaped;
    /// An escaped name, decoded once when it is read; null for a plain one.
    private String escapedName;
    private int nesting;
    private long integer;
    private double decimal;

    /// Reads `length` bytes of `bytes` from `offset`.
    ///
    /// @param bytes the document, UTF-8
    /// @param offset where it starts
    /// @param length how many bytes it has
    public JsonStream(byte[] bytes, int offset, int length) {
        this.buf = bytes;
        this.pos = offset;
        this.end = offset + length;
    }

    private IOException error(String what) {
        return new IOException("Malformed JSON at byte " + pos + ": " + what);
    }

    private int skipSpace() {
        while (pos < end) {
            int c = buf[pos];
            if (c != ' ' && c != '\n' && c != '\r' && c != '\t') {
                return c;
            }
            pos++;
        }
        return -1;
    }

    /// Fails unless nothing but white space follows the value read.
    ///
    /// @throws IOException when something does
    public void finish() throws IOException {
        if (skipSpace() != -1) {
            throw error("unexpected content after the document");
        }
    }

    /// Consumes a `null` if one is next.
    ///
    /// @return whether it was
    /// @throws IOException at the end of the document
    public boolean nullNext() throws IOException {
        int c = skipSpace();
        if (c == -1) {
            throw error("unexpected end");
        }
        if (c == 'n' && pos + 4 <= end && buf[pos + 1] == 'u' && buf[pos + 2] == 'l'
                && buf[pos + 3] == 'l' && delimited(pos + 4)) {
            pos += 4;
            return true;
        }
        return false;
    }

    private boolean delimited(int at) {
        if (at >= end) {
            return true;
        }
        int c = buf[at];
        return c == ',' || c == '}' || c == ']' || c == ' ' || c == '\n' || c == '\r' || c == '\t';
    }

    /// Whether an object is next; when it is, consumes its `{`.
    ///
    /// @return false for anything else, which is left unread
    /// @throws IOException at the end of the document or past the nesting limit
    public boolean beginObject() throws IOException {
        return begin('{');
    }

    /// Whether an array is next; when it is, consumes its `[`.
    ///
    /// @return false for anything else, which is left unread
    /// @throws IOException at the end of the document or past the nesting limit
    public boolean beginArray() throws IOException {
        return begin('[');
    }

    private boolean begin(int open) throws IOException {
        int c = skipSpace();
        if (c == -1) {
            throw error("unexpected end");
        }
        if (c != open) {
            return false;
        }
        nesting++;
        if (nesting > NESTING) {
            throw error("nested too deeply");
        }
        pos++;
        return true;
    }

    /// Moves to the next member of the object being read and consumes its name
    /// and colon; see [#nameIs].
    ///
    /// @param first true for the object's first member
    /// @return false at the closing brace, which is consumed
    /// @throws IOException when the object is malformed
    public boolean nextMember(boolean first) throws IOException {
        int c = skipSpace();
        if (c == '}') {
            pos++;
            nesting--;
            return false;
        }
        if (!first) {
            if (c != ',') {
                throw error("expected ',' or '}'");
            }
            pos++;
            c = skipSpace();
        }
        if (c != '"') {
            throw error("expected a member name");
        }
        int start = ++pos;
        boolean escaped = false;
        // A name is nearly always plain ASCII, and then its end is one scan.
        // Anything else -- an escape, a control character, text outside ASCII,
        // no closing quote -- is found by the loop below, from the byte the
        // scan stopped at.
        pos = JsonScan.plainEnd(buf, start, end);
        while (true) {
            if (pos >= end) {
                throw error("unterminated string");
            }
            int b = buf[pos];
            if (b == '"') {
                break;
            }
            if (b == '\\') {
                escaped = true;
                pos++;
            } else if (b >= 0 && b < 0x20) {
                throw error("control character in a string");
            }
            pos++;
        }
        nameStart = start;
        nameEnd = pos;
        nameEscaped = escaped;
        // An escaped name is decoded here, once, so a malformed escape fails the
        // document whether or not the codec knows the member -- the tree reader
        // rejected it either way.
        escapedName = escaped ? decodeEscapedName() : null;
        pos++;
        if (skipSpace() != ':') {
            throw error("expected ':'");
        }
        pos++;
        return true;
    }

    /// Moves to the next element of the array being read.
    ///
    /// @param first true for the array's first element
    /// @return false at the closing bracket, which is consumed
    /// @throws IOException when the array is malformed
    public boolean nextElement(boolean first) throws IOException {
        int c = skipSpace();
        if (c == ']') {
            pos++;
            nesting--;
            return false;
        }
        if (!first) {
            if (c != ',') {
                throw error("expected ',' or ']'");
            }
            pos++;
        }
        return true;
    }

    /// Whether the current member's name is `text`.
    ///
    /// @param utf8 the name's UTF-8 bytes
    /// @param text the name
    /// @return whether it is
    public boolean nameIs(byte[] utf8, String text) {
        if (nameEscaped) {
            return name().equals(text);
        }
        byte[] ascii = utf8;
        int n = ascii.length;
        if (nameEnd - nameStart != n) {
            return false;
        }
        for (int i = 0; i < n; i++) {
            if (buf[nameStart + i] != ascii[i]) {
                return false;
            }
        }
        return true;
    }

    /// The current member's name, decoded.
    ///
    /// @return the name
    public String name() {
        if (!nameEscaped) {
            return utf8(nameStart, nameEnd);
        }
        return escapedName;
    }

    private String decodeEscapedName() throws IOException {
        Object parsed;
        try {
            parsed = JSONParser.parseStrict(utf8(nameStart - 1, nameEnd + 1));
        } catch (IOException err) {
            IOException e = error("malformed escape in a member name");
            e.initCause(err);
            throw e;
        }
        return String.valueOf(parsed);
    }

    private String latin1(int from, int to) {
        try {
            return new String(buf, from, to - from, "ISO-8859-1");
        } catch (java.io.UnsupportedEncodingException err) {
            throw new IllegalStateException(err.toString(), err);
        }
    }

    private String utf8(int from, int to) {
        boolean ascii = true;
        for (int i = from; i < to; i++) {
            if (buf[i] < 0) {
                ascii = false;
                break;
            }
        }
        try {
            // ASCII is Latin-1, and ParparVM's Latin-1 constructor is one
            // arraycopy into a compact String. The char-by-char StringBuilder this
            // replaces was the largest item of a POST /orders request's own work.
            return new String(buf, from, to - from, ascii ? "ISO-8859-1" : "UTF-8");
        } catch (java.io.UnsupportedEncodingException err) {
            throw new IllegalStateException(err.toString(), err);
        }
    }

    /// The next value as the tree reader makes it: a `Map`, `List`, `String`,
    /// `Long`, `Double`, `Boolean` or null.
    ///
    /// @return the value
    /// @throws IOException when it is malformed
    public Object value() throws IOException {
        int start = skipEnd();
        return JSONParser.parseStrict(utf8(start, pos));
    }

    /// Skips the next value, checking only that it is well formed.
    ///
    /// @throws IOException when it is not
    public void skip() throws IOException {
        value();
    }

    /// Moves past the next value, returning where it started.
    private int skipEnd() throws IOException {
        int c = skipSpace();
        if (c == -1) {
            throw error("unexpected end");
        }
        int start = pos;
        int depth = 0;
        while (pos < end) {
            int b = buf[pos];
            if (b == '"') {
                pos++;
                while (pos < end && buf[pos] != '"') {
                    if (buf[pos] == '\\') {
                        pos++;
                    }
                    pos++;
                }
                if (pos >= end) {
                    throw error("unterminated string");
                }
                pos++;
                if (depth == 0) {
                    return start;
                }
                continue;
            }
            if (b == '{' || b == '[') {
                depth++;
                // What is handed on from here is read by a recursive parser, on
                // a virtual thread's stack: an unknown member a hundred arrays
                // deep overflowed it, and that is a crash of the whole server,
                // not an exception. So a value this reader skips or reads whole
                // may nest no deeper than the codecs themselves follow one -- or
                // than the default, MAX_DEPTH, when cn1.json.maxDepth was LOWERED:
                // that setting limits how deep a DTO is followed, and the tree
                // reader never applied it to a member it was skipping. 64 is well
                // inside the stack; the overflow took about a hundred.
                if (nesting + depth > Math.max(JsonCodec.maxDepth(), JsonCodec.MAX_DEPTH)) {
                    throw error("nested too deeply");
                }
            } else if (b == '}' || b == ']') {
                if (depth == 0) {
                    break;
                }
                depth--;
                if (depth == 0) {
                    pos++;
                    return start;
                }
            } else if (depth == 0 && (b == ',' || b == ' ' || b == '\n' || b == '\r'
                    || b == '\t')) {
                break;
            }
            pos++;
        }
        if (depth != 0 || pos == start) {
            throw error("unexpected end");
        }
        return start;
    }

    /// Reads a plain number token, leaving it in `integer` (answer 1) or
    /// `decimal` (answer 2); answers 0, reading nothing, when the token is not a
    /// number the tree reader would make exactly this way.
    private int number() {
        int p = pos;
        boolean negative = false;
        if (p < end && buf[p] == '-') {
            negative = true;
            p++;
        }
        int digitsStart = p;
        long acc = 0;
        while (p < end && buf[p] >= '0' && buf[p] <= '9') {
            acc = acc * 10 + (buf[p] - '0');
            p++;
        }
        int intDigits = p - digitsStart;
        if (intDigits == 0 || intDigits > 15 || (intDigits > 1 && buf[digitsStart] == '0')) {
            return 0;
        }
        int sig = acc == 0 ? 0 : intDigits;
        int scale = 0;
        boolean floating = false;
        if (p < end && buf[p] == '.') {
            floating = true;
            p++;
            int fracStart = p;
            while (p < end && buf[p] >= '0' && buf[p] <= '9') {
                if (sig >= 15) {
                    return 0;
                }
                acc = acc * 10 + (buf[p] - '0');
                scale--;
                if (acc != 0) {
                    sig++;
                }
                p++;
            }
            if (p == fracStart || scale < -22) {
                return 0;
            }
        }
        if (p < end && (buf[p] == 'e' || buf[p] == 'E')) {
            return 0;
        }
        if (!delimited(p)) {
            return 0;
        }
        pos = p;
        if (!floating) {
            integer = negative ? -acc : acc;
            return 1;
        }
        double v = (double) acc;
        if (scale < 0) {
            v /= POW10[-scale];
        }
        decimal = negative ? -v : v;
        return 2;
    }

    /// As [JsonCodec#readLong], from the next value.
    ///
    /// @param at the enclosing path
    /// @param name the member, or null
    /// @param index the element, or -1
    /// @param min the smallest value accepted
    /// @param max the largest value accepted
    /// @return the value
    /// @throws IOException when the value is malformed
    public long readLong(JsonCodec.Path at, String name, int index, long min, long max)
            throws IOException {
        skipSpace();
        int kind = number();
        if (kind == 1 && integer >= min && integer <= max) {
            return integer;
        }
        Object json = kind == 1 ? Long.valueOf(integer)
                : kind == 2 ? Double.valueOf(decimal) : value();
        return JsonCodec.readLong(json, at, name, index, min, max);
    }

    /// As [JsonCodec#readDouble], from the next value.
    ///
    /// @param at the enclosing path
    /// @param name the member, or null
    /// @param index the element, or -1
    /// @return the value
    /// @throws IOException when the value is malformed
    public double readDouble(JsonCodec.Path at, String name, int index) throws IOException {
        skipSpace();
        int kind = number();
        if (kind == 1) {
            return (double) integer;
        }
        if (kind == 2) {
            return decimal;
        }
        return JsonCodec.readDouble(value(), at, name, index);
    }

    /// As [JsonCodec#readFloat], from the next value.
    ///
    /// @param at the enclosing path
    /// @param name the member, or null
    /// @param index the element, or -1
    /// @return the value
    /// @throws IOException when the value is malformed
    public float readFloat(JsonCodec.Path at, String name, int index) throws IOException {
        return JsonCodec.readFloat(value(), at, name, index);
    }

    /// As [JsonCodec#readBoolean], from the next value.
    ///
    /// @param at the enclosing path
    /// @param name the member, or null
    /// @param index the element, or -1
    /// @return the value
    /// @throws IOException when the value is malformed
    public boolean readBoolean(JsonCodec.Path at, String name, int index) throws IOException {
        int c = skipSpace();
        if (c == 't' && pos + 4 <= end && buf[pos + 1] == 'r' && buf[pos + 2] == 'u'
                && buf[pos + 3] == 'e' && delimited(pos + 4)) {
            pos += 4;
            return true;
        }
        if (c == 'f' && pos + 5 <= end && buf[pos + 1] == 'a' && buf[pos + 2] == 'l'
                && buf[pos + 3] == 's' && buf[pos + 4] == 'e' && delimited(pos + 5)) {
            pos += 5;
            return false;
        }
        return JsonCodec.readBoolean(value(), at, name, index);
    }

    /// As [JsonCodec#readChar], from the next value.
    ///
    /// @param at the enclosing path
    /// @param name the member, or null
    /// @param index the element, or -1
    /// @return the value
    /// @throws IOException when the value is malformed
    public char readChar(JsonCodec.Path at, String name, int index) throws IOException {
        return JsonCodec.readChar(value(), at, name, index);
    }

    /// As [JsonCodec#readString], from the next value.
    ///
    /// @param at the enclosing path
    /// @param name the member, or null
    /// @param index the element, or -1
    /// @return the value, or null
    /// @throws IOException when the value is malformed
    public String readString(JsonCodec.Path at, String name, int index) throws IOException {
        int c = skipSpace();
        if (c == '"') {
            // One scan finds the closing quote of a plain ASCII string, and
            // says in passing that it is ASCII, so the String is one Latin-1
            // copy with nothing read twice. Text outside ASCII carries on from
            // where the scan stopped, a run at a time, and is decoded.
            int from = pos + 1;
            int p = JsonScan.plainEnd(buf, from, end);
            boolean ascii = true;
            while (p < end) {
                int b = buf[p];
                if (b == '"') {
                    if (delimitedAfter(p + 1)) {
                        String s = ascii ? latin1(from, p) : utf8(from, p);
                        pos = p + 1;
                        return s;
                    }
                    break;
                }
                if (b == '\\' || (b >= 0 && b < 0x20)) {
                    break;
                }
                ascii = false;
                p++;
                while (p < end && buf[p] < 0) {
                    p++;
                }
                p = JsonScan.plainEnd(buf, p, end);
            }
        }
        return JsonCodec.readString(value(), at, name, index);
    }

    private boolean delimitedAfter(int at) {
        int p = at;
        while (p < end && (buf[p] == ' ' || buf[p] == '\n' || buf[p] == '\r' || buf[p] == '\t')) {
            p++;
        }
        return p >= end || buf[p] == ',' || buf[p] == '}' || buf[p] == ']';
    }
}
