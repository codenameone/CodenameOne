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

import com.codename1.backend.Base64;

import com.codename1.backend.ByteSink;

import java.util.Date;
import java.util.concurrent.atomic.AtomicReference;

/// What the JSON codecs the build generates call: typed reads that refuse a
/// value with a message naming where it was, and the date form.
///
/// A controller that returns or accepts one of the application's own classes --
/// an entity, a DTO -- gets a codec written for that class at build time, the way
/// Jackson would map it at run time: its fields by name, `@JsonProperty` renaming
/// one and `@JsonIgnore` leaving one out. The codec calls these methods, so
/// nothing here is looked up by name or reflected on, and a server with no such
/// route never links this class.
///
/// A refused value is an `IllegalArgumentException` whose message says where in
/// the body it was and what was expected -- `$.items[2].due: expected a number or
/// an ISO-8601 date, got true` -- which the generated router answers with 400.
public final class JsonCodec {
    /// How deep a codec follows one object into another before it refuses: past
    /// any real document, and short of the stack a cycle between two objects
    /// would otherwise exhaust.
    public static final int MAX_DEPTH = 64;

    /// The setting that replaces [#MAX_DEPTH] for this server.
    public static final String MAX_DEPTH_SETTING = "cn1.json.maxDepth";

    private static int maxDepth = MAX_DEPTH;

    private JsonCodec() {
    }

    private static final AtomicReference<Registry> REGISTRY = new AtomicReference<Registry>();

    /// The codecs `Json.read(String, Class)` and `Json.write(Object)` reach a
    /// class of the application's through. The build generates the one
    /// implementation, `cn1app.JsonCodecs`, over every class it wrote a codec
    /// for, and the generated entry point installs it: nothing is found by name.
    public interface Registry {
        /// `json`, a parsed document, read into `type`. Throws
        /// `IllegalArgumentException` naming where the document does not fit,
        /// and `IllegalStateException` when the build wrote no codec for `type`.
        Object read(Class type, Object json);

        /// Writes `value` when the build wrote a codec for its class, and
        /// answers whether it did.
        boolean write(Object value, ByteSink out);
    }

    /// Installs the build's registry; the generated entry point calls it once,
    /// before the server starts.
    public static void install(Registry registry) {
        REGISTRY.set(registry);
    }

    /// The installed registry, or null in a binary whose build wrote none.
    public static Registry registry() {
        Registry installed = REGISTRY.get();
        if (installed == null && !DEFAULT_LOOKED.get()) {
            // Only where nothing installed one -- a JVM unit test that started no
            // context. Looked up once; ParparVM's default answers null.
            // The flag goes up only after the registry is in place, so a
            // second thread never reads "looked" beside a null registry; two
            // racing lookups find the same class and the first one wins.
            Registry found = JsonCodecDefault.find();
            if (found != null) {
                REGISTRY.compareAndSet(null, found);
            }
            DEFAULT_LOOKED.set(true);
            installed = REGISTRY.get();
        }
        return installed;
    }

    private static final java.util.concurrent.atomic.AtomicBoolean DEFAULT_LOOKED =
            new java.util.concurrent.atomic.AtomicBoolean();

    /// How deep the codecs follow one object into another: [#MAX_DEPTH] unless
    /// `cn1.json.maxDepth` says otherwise.
    public static int maxDepth() {
        return maxDepth;
    }

    /// Sets [#maxDepth()]; the server calls it once, from its configuration,
    /// before it serves anything.
    public static void setMaxDepth(int depth) {
        if (depth < 1) {
            throw new IllegalArgumentException(MAX_DEPTH_SETTING + " is " + depth
                    + "; it has to be at least 1");
        }
        maxDepth = depth;
    }

    /// Where a value sits in a body, turned into text only for a message.
    ///
    /// A read enters one level per nested object or array, and a body of thirty
    /// order lines used to allocate thirty-odd of these per request for a
    /// message nothing ever asked for. So a level below the root is a reusable
    /// slot: each Path keeps the one child [#enter(Path, String, int)] last
    /// handed out and re-points it at the next member or element. That is
    /// sound because a read is depth first and synchronous: a child's subtree
    /// is finished before its next sibling is entered, and a message is
    /// formatted at the moment of the refusal, never from a Path kept for
    /// later. [#ROOT] is shared by every thread, so its children are always
    /// fresh objects and each request owns the slots below them.
    public static final class Path {
        /// The document itself, `$`.
        public static final Path ROOT = new Path(null, null, -1);

        private final Path parent;
        private String name;
        private int index;
        private Path next;

        private Path(Path parent, String name, int index) {
            this.parent = parent;
            this.name = name;
            this.index = index;
        }

        /// The member `name` of this object, as a new Path that is never reused.
        public Path child(String name) {
            return new Path(this, name, -1);
        }

        /// The element `index` of this array, as a new Path that is never reused.
        public Path child(int index) {
            return new Path(this, null, index);
        }

        private Path slot(String name, int index) {
            if (parent == null) {
                return new Path(this, name, index);
            }
            Path p = next;
            if (p == null) {
                p = new Path(this, name, index);
                next = p;
                return p;
            }
            p.name = name;
            p.index = index;
            return p;
        }

        @Override
        public String toString() {
            StringBuilder out = new StringBuilder();
            append(out);
            return out.toString();
        }

        private void append(StringBuilder out) {
            if (parent == null) {
                out.append('$');
                return;
            }
            parent.append(out);
            segment(out, name, index);
        }
    }

    /// The path of member `name` or element `index` of `at`, or `at` itself when
    /// neither is given -- where a codec is when it starts reading an object or
    /// an array. The result is valid until the next call with the same `at`;
    /// see [Path].
    public static Path enter(Path at, String name, int index) {
        if (name != null) {
            return at.slot(name, -1);
        }
        return index >= 0 ? at.slot(null, index) : at;
    }

    private static void segment(StringBuilder out, String name, int index) {
        if (name != null) {
            out.append('.').append(name);
        } else if (index >= 0) {
            out.append('[').append(index).append(']');
        }
    }

    /// The refusal of `got` at member `name` or element `index` of `at`; pass
    /// null and -1 for `at` itself.
    public static IllegalArgumentException mismatch(Path at, String name, int index,
                                                    String expected, Object got) {
        StringBuilder out = new StringBuilder();
        at.append(out);
        segment(out, name, index);
        out.append(": expected ").append(expected).append(", got ").append(describe(got));
        return new IllegalArgumentException(out.toString());
    }

    /// Refuses an object nested past [#maxDepth()], which in a response means a
    /// cycle: two objects that reach each other through their fields.
    public static IllegalStateException tooDeep(String type) {
        return new IllegalStateException("A " + type + " nests more than " + maxDepth
                + " objects deep while being written as JSON, which is a cycle between "
                + "objects that refer to each other. Mark the field that points back "
                + "with @JsonIgnore.");
    }

    /// The refusal of member `name` of `at`, which the body leaves out although
    /// the class marks it `@JsonProperty(required = true)`.
    public static IllegalArgumentException missing(Path at, String name) {
        return located(at, name, -1, "required member is missing");
    }

    /// The refusal of member `name` of `at`, which a `@JsonStrict` class does
    /// not declare.
    public static IllegalArgumentException unknown(Path at, String name) {
        return located(at, name, -1, "unknown member");
    }

    /// The refusal a `JsonTypeAdapter` made of the value at member `name` or
    /// element `index` of `at`, with where it was put in front of its message.
    public static IllegalArgumentException refused(Path at, String name, int index,
                                                   IllegalArgumentException cause) {
        String why = cause.getMessage();
        return located(at, name, index, why == null || why.length() == 0
                ? "refused by its JSON adapter" : why);
    }

    private static IllegalArgumentException located(Path at, String name, int index,
                                                    String message) {
        StringBuilder out = new StringBuilder();
        at.append(out);
        segment(out, name, index);
        out.append(": ").append(message);
        return new IllegalArgumentException(out.toString());
    }

    /// `json` for a number field marked `@JsonFormat(STRING)`, which reads its
    /// own digits in quotes as well as a JSON number: a numeric string becomes
    /// the Long or Double the parser would have made of it, anything else is
    /// passed on for the typed read to refuse.
    public static Object numberText(Object json) {
        if (!(json instanceof String)) {
            return json;
        }
        String s = ((String) json).trim();
        if (s.length() == 0 || s.length() > 64) {
            return json;
        }
        boolean whole = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '.' || c == 'e' || c == 'E' || c == '+' || (c == '-' && i > 0)) {
                whole = false;
            } else if (c < '0' || c > '9') {
                if (i != 0 || c != '-') {
                    return json;
                }
            }
        }
        try {
            if (whole) {
                return Long.valueOf(Long.parseLong(s));
            }
            return Double.valueOf(Double.parseDouble(s));
        } catch (NumberFormatException e) {
            return json;
        }
    }

    /// A date as an ISO-8601 instant in UTC, `2026-10-25T08:30:00.000Z`, for a
    /// field marked `@JsonFormat(STRING)`. [#readDate] reads it back.
    public static void writeIsoDate(Date value, ByteSink out) {
        writeIso(value, out, "Z\"");
    }

    /// A date exactly as Jackson writes one in a Spring Boot application
    /// (`write-dates-as-timestamps=false`, its default): `2026-10-25T08:30:00.000+00:00`.
    /// The same instant as [#writeIsoDate], but a client that compares the text,
    /// or a test diffing a port against the Spring original, sees the difference.
    public static void writeJacksonDate(Date value, ByteSink out) {
        writeIso(value, out, "+00:00\"");
    }

    private static void writeIso(Date value, ByteSink out, String suffix) {
        if (value == null) {
            out.putAscii("null");
            return;
        }
        long millis = value.getTime();
        long days = CivilTime.floorDiv(millis, 86400000L);
        long ms = millis - days * 86400000L;
        StringBuilder sb = new StringBuilder(24);
        sb.append('"');
        CivilTime.appendDate(sb, days, '-').append('T');
        CivilTime.pad(sb, ms / 3600000L, 2).append(':');
        CivilTime.pad(sb, ms / 60000L % 60, 2).append(':');
        CivilTime.pad(sb, ms / 1000L % 60, 2).append('.');
        CivilTime.pad(sb, ms % 1000L, 3).append(suffix);
        out.putAscii(sb.toString());
    }

    private static String describe(Object got) {
        if (got == null) {
            return "null";
        }
        if (got instanceof String) {
            return "a string";
        }
        if (got instanceof Boolean) {
            return String.valueOf(got);
        }
        if (got instanceof Number) {
            return "the number " + got;
        }
        if (got instanceof java.util.Map) {
            return "an object";
        }
        if (got instanceof java.util.List) {
            return "an array";
        }
        return "a value";
    }

    /// A whole number between `min` and `max`. A number with a fraction is
    /// refused rather than cut short.
    public static long readLong(Object json, Path at, String name, int index,
                                long min, long max) {
        if (json instanceof Long) {
            long v = ((Long) json).longValue();
            if (v >= min && v <= max) {
                return v;
            }
        } else if (json instanceof Double) {
            double d = ((Double) json).doubleValue();
            // Bounded by 2^63 BEFORE the conversion, and compared as a long after
            // it. As a double, Long.MAX_VALUE rounds up to 2^63, so a direct
            // "d <= max" passed 9223372036854775808.0 and the cast clamped it.
            if (d == Math.floor(d) && d >= -9.223372036854775808E18
                    && d < 9.223372036854775808E18) {
                long v = (long) d;
                if (v >= min && v <= max) {
                    return v;
                }
            }
        }
        throw mismatch(at, name, index, "a whole number from " + min + " to " + max, json);
    }

    /// Any number.
    public static double readDouble(Object json, Path at, String name, int index) {
        if (json instanceof Number) {
            return ((Number) json).doubleValue();
        }
        throw mismatch(at, name, index, "a number", json);
    }

    /// A number a float can hold. One past Float.MAX_VALUE would become
    /// infinity and one below the smallest float would become zero -- a
    /// different number from the one sent -- so both are refused, as an MCP
    /// tool's float argument is.
    public static float readFloat(Object json, Path at, String name, int index) {
        double d = readDouble(json, at, name, index);
        float f = (float) d;
        if (Double.isNaN(d) || Double.isInfinite(d) || Math.abs(d) > Float.MAX_VALUE
                || (f == 0 && d != 0)) {
            throw mismatch(at, name, index, "a number within the range of a float", json);
        }
        return f;
    }

    /// `true` or `false`.
    public static boolean readBoolean(Object json, Path at, String name, int index) {
        if (json instanceof Boolean) {
            return ((Boolean) json).booleanValue();
        }
        throw mismatch(at, name, index, "true or false", json);
    }

    /// A string of one character.
    public static char readChar(Object json, Path at, String name, int index) {
        if (json instanceof String && ((String) json).length() == 1) {
            return ((String) json).charAt(0);
        }
        throw mismatch(at, name, index, "a one-character string", json);
    }

    /// A string, or null.
    public static String readString(Object json, Path at, String name, int index) {
        if (json == null || json instanceof String) {
            return (String) json;
        }
        throw mismatch(at, name, index, "a string", json);
    }

    /// Base64 text, or null.
    public static byte[] readBytes(Object json, Path at, String name, int index) {
        if (json == null) {
            return null;
        }
        if (json instanceof String) {
            byte[] out = Base64.decode(withoutLineBreaks((String) json));
            if (out != null) {
                return out;
            }
        }
        throw mismatch(at, name, index, "base64 text", json);
    }

    /// `text` with CR and LF removed, or `text` itself when it has neither.
    ///
    /// Generated client mappers used to break the lines of a byte array's Base64
    /// every 76 characters, MIME style, and applications built that way are
    /// installed on devices: their fields of 57 bytes or more were refused with a
    /// 400 (issue 6524). Only the line breaks are forgiven; anything else that is
    /// not Base64 is still refused.
    private static String withoutLineBreaks(String text) {
        if (text.indexOf('\n') < 0 && text.indexOf('\r') < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0 ; i < text.length() ; i++) {
            char c = text.charAt(i);
            if (c != '\n' && c != '\r') {
                out.append(c);
            }
        }
        return out.toString();
    }

    /// Milliseconds since the epoch -- the form [#writeDate] writes and the
    /// app's mapper reads -- or an ISO-8601 date, with or without a time and an
    /// offset; one without an offset is UTC. Null stays null.
    public static Date readDate(Object json, Path at, String name, int index) {
        if (json == null) {
            return null;
        }
        if (json instanceof Long) {
            return new Date(((Long) json).longValue());
        }
        if (json instanceof String) {
            long millis = parseIso8601((String) json);
            if (millis != Long.MIN_VALUE) {
                return new Date(millis);
            }
        }
        throw mismatch(at, name, index, "a number or an ISO-8601 date", json);
    }

    /// A date as milliseconds since the epoch, as Jackson writes one by default
    /// and as the app's generated mapper reads it back.
    public static void writeDate(Date value, ByteSink out) {
        if (value == null) {
            out.putAscii("null");
        } else {
            out.putNumber(value.getTime());
        }
    }

    /// Milliseconds since the epoch, or Long.MIN_VALUE when `s` isn't one of
    /// `yyyy-MM-dd`, `yyyy-MM-ddTHH:mm`, `yyyy-MM-ddTHH:mm:ss` and the last with
    /// a fraction, each optionally followed by `Z` or an offset such as
    /// `+02:00` or `+0200`.
    static long parseIso8601(String s) {
        int n = s.length();
        if (n < 10 || s.charAt(4) != '-' || s.charAt(7) != '-') {
            return Long.MIN_VALUE;
        }
        int year = digits(s, 0, 4);
        int month = digits(s, 5, 2);
        int day = digits(s, 8, 2);
        if (year < 0 || month < 1 || month > 12 || day < 1 || day > CivilTime.daysInMonth(year, month)) {
            return Long.MIN_VALUE;
        }
        int hour = 0;
        int minute = 0;
        int second = 0;
        int millis = 0;
        int pos = 10;
        if (pos < n && (s.charAt(pos) == 'T' || s.charAt(pos) == 't' || s.charAt(pos) == ' ')) {
            if (pos + 6 > n || s.charAt(pos + 3) != ':') {
                return Long.MIN_VALUE;
            }
            hour = digits(s, pos + 1, 2);
            minute = digits(s, pos + 4, 2);
            pos += 6;
            if (pos < n && s.charAt(pos) == ':') {
                second = digits(s, pos + 1, 2);
                pos += 3;
                if (pos < n && s.charAt(pos) == '.') {
                    pos++;
                    int start = pos;
                    int scale = 100;
                    while (pos < n && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') {
                        millis += (s.charAt(pos) - '0') * scale;
                        scale /= 10;
                        pos++;
                    }
                    if (pos == start) {
                        return Long.MIN_VALUE;
                    }
                }
            }
            if (hour < 0 || hour > 23 || minute < 0 || minute > 59 || second < 0
                    || second > 59) {
                return Long.MIN_VALUE;
            }
        }
        int offsetMinutes = 0;
        if (pos < n) {
            char c = s.charAt(pos);
            if ((c == 'Z' || c == 'z') && pos + 1 == n) {
                offsetMinutes = 0;
            } else if (c == '+' || c == '-') {
                int oh = digits(s, pos + 1, 2);
                int om;
                if (pos + 6 == n && s.charAt(pos + 3) == ':') {
                    om = digits(s, pos + 4, 2);
                } else if (pos + 5 == n) {
                    om = digits(s, pos + 3, 2);
                } else if (pos + 3 == n) {
                    om = 0;
                } else {
                    return Long.MIN_VALUE;
                }
                if (oh < 0 || oh > 23 || om < 0 || om > 59) {
                    return Long.MIN_VALUE;
                }
                offsetMinutes = (c == '+' ? 1 : -1) * (oh * 60 + om);
            } else {
                return Long.MIN_VALUE;
            }
        }
        long days = CivilTime.daysFromCivil(year, month, day);
        return ((days * 24 + hour) * 60 + minute - offsetMinutes) * 60000L
                + second * 1000L + millis;
    }

    /// The decimal value of `count` digits at `from`, or -1.
    private static int digits(String s, int from, int count) {
        if (from < 0 || from + count > s.length()) {
            return -1;
        }
        int v = 0;
        for (int iter = from ; iter < from + count ; iter++) {
            char c = s.charAt(iter);
            if (c < '0' || c > '9') {
                return -1;
            }
            v = v * 10 + (c - '0');
        }
        return v;
    }

}
